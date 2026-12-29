package com.patascan.data

import com.patascan.core.imaging.Quad
import com.patascan.core.imaging.ScanFilter
import com.patascan.core.imaging.Tuning
import kotlinx.serialization.Serializable

/**
 * One page. Its files live in a folder of their own: the untouched photo and, unless the page
 * looks exactly like that photo, the finished picture made from it with the values below.
 */
@Serializable
data class Page(
    val id: String,
    /** Corners of the paper on the photo, 0..1; null keeps the whole photo. */
    val quad: Quad? = null,
    /** Clockwise turn in degrees, applied after straightening. */
    val rotation: Int = 0,
    val filter: ScanFilter = ScanFilter.ORIGINAL,
    val tuning: Tuning = Tuning(),
    /** Text printed in the lower left corner, such as the date and time. */
    val stamp: String? = null,
    /** Size of the finished picture; 0 while it is still being made. */
    val width: Int = 0,
    val height: Int = 0,
    /** Something was drawn on the finished picture, so it can no longer be remade from the photo. */
    val marked: Boolean = false,
    /** Goes up whenever the finished picture changes. */
    val rev: Int = 0,
) {
    val ready: Boolean get() = width > 0

    /** The finished picture is the photo itself, so it is not stored twice. */
    val plain: Boolean
        get() = quad == null && rotation == 0 && filter == ScanFilter.ORIGINAL && tuning.isNeutral && stamp == null && !marked
}

@Serializable
data class Doc(
    val id: String,
    val title: String,
    val created: Long,
    val modified: Long,
    val pages: List<Page>,
    val folder: String? = null,
    /** Carries a signature, so it is listed under Signed Documents. */
    val signed: Boolean = false,
    /** Came from a PDF file. */
    val pdf: Boolean = false,
    /** When it was moved to Recently deleted. */
    val deleted: Long? = null,
)

@Serializable
data class Folder(val id: String, val name: String, val created: Long)

@Serializable
enum class ScanMode(val label: String) {
    DOCUMENT("Scan"),
    ID_CARD("ID Card"),
    TEXT("Extract Text"),
    BOOK("Book"),
    WHITEBOARD("Whiteboard"),
    SLIDES("Slides"),
    TIMESTAMP("Timestamp"),
    ID_PHOTO("ID Photo"),
}

/** Pages that were captured but not saved yet. Kept on disk, so a phone call cannot lose them. */
@Serializable
data class Draft(
    val mode: ScanMode,
    val pages: List<Page>,
    val title: String,
    /** Add the pages to this document instead of making a new one. */
    val into: String? = null,
    val folder: String? = null,
)

/** Everything PataScan knows, written to index.json as a whole. */
@Serializable
data class Shelf(
    val version: Int = 1,
    val docs: List<Doc> = emptyList(),
    val folders: List<Folder> = emptyList(),
    val draft: Draft? = null,
) {
    val live: List<Doc> get() = docs.filter { it.deleted == null }

    fun doc(id: String?): Doc? = docs.firstOrNull { it.id == id }

    fun page(id: String?): Page? = draft?.pages?.firstOrNull { it.id == id } ?: docs.firstNotNullOfOrNull { d -> d.pages.firstOrNull { it.id == id } }

    fun withDoc(id: String, change: (Doc) -> Doc) = copy(docs = docs.map { if (it.id == id) change(it) else it })

    /** Changes one page wherever it is, in a document or in the draft. */
    fun withPage(id: String, change: (Page) -> Page): Shelf = copy(
        docs = docs.map { d -> if (d.pages.any { it.id == id }) d.copy(pages = d.pages.map { if (it.id == id) change(it) else it }) else d },
        draft = draft?.let { d -> d.copy(pages = d.pages.map { if (it.id == id) change(it) else it }) },
    )
}
