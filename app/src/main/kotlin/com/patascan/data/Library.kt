package com.patascan.data

import android.content.Context
import android.util.Log
import com.patascan.core.imaging.ScanFilter
import com.patascan.core.text.Reading
import com.patascan.engine.Images
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * The scans on this phone. Everything sits in the app's private storage; nothing is ever sent
 * anywhere. A single index file lists the documents, and every page has a folder with its pictures.
 */
class Library(context: Context, private val scope: CoroutineScope) {

    val root = File(context.filesDir, "library")
    private val pagesDir = File(root, "pages")
    private val index = File(root, "index.json")
    private val spare = File(root, "index.bak")
    private val fresh = File(root, "index.tmp")

    private val current = MutableStateFlow<Shelf?>(null)

    /** Null until the index has been read. */
    val shelf: StateFlow<Shelf?> = current

    private val bytes = MutableStateFlow(0L)

    /** How much space the scans take up on the phone. */
    val storedBytes: StateFlow<Long> = bytes

    private val lock = Mutex()
    private val measure = Channel<Unit>(1, BufferOverflow.DROP_OLDEST)
    private val startedAt = System.currentTimeMillis()

    init {
        scope.launch(Dispatchers.IO) {
            lock.withLock {
                pagesDir.mkdirs()
                val shelf = tidy(read())
                current.value = shelf
                sweep(shelf, olderThan = startedAt)
            }
            measure.trySend(Unit)
            for (tick in measure) {
                bytes.value = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                delay(400)
            }
        }
    }

    suspend fun ready(): Shelf = current.filterNotNull().first()

    /** The only way anything in the index changes. The new state is on disk before this returns. */
    suspend fun edit(change: (Shelf) -> Shelf): Shelf {
        ready()
        return withContext(Dispatchers.IO) {
            lock.withLock {
                val before = current.value!!
                val after = change(before)
                if (after != before) {
                    write(after)
                    current.value = after
                }
                after
            }
        }.also { measure.trySend(Unit) }
    }

    // ---- files of a page -------------------------------------------------------------------

    private fun dir(pageId: String) = File(pagesDir, pageId)
    fun photo(pageId: String) = File(dir(pageId), "orig.jpg")
    fun finished(pageId: String) = File(dir(pageId), "page.jpg")
    fun thumb(pageId: String) = File(dir(pageId), "thumb.jpg")
    private fun textFile(pageId: String, table: Boolean) = File(dir(pageId), if (table) "table.json" else "text.json")

    /** The picture to show, share and print. */
    fun picture(page: Page): File = if (page.plain) photo(page.id) else finished(page.id)

    fun newPageId(): String = newId().also { dir(it).mkdirs() }

    /** Copies the files of a page under a new name, so the copy can be changed on its own. */
    suspend fun duplicate(page: Page): Page = withContext(Dispatchers.IO) {
        val id = newPageId()
        dir(page.id).listFiles()?.forEach { it.copyTo(File(dir(id), it.name), overwrite = true) }
        page.copy(id = id)
    }

    /** Text recognised earlier. With [table] set, only a reading that kept rows and columns apart will do. */
    fun reading(page: Page, table: Boolean = false): Reading? {
        fun saved(asTable: Boolean) = runCatching { JSON.decodeFromString<SavedReading>(textFile(page.id, asTable).readText()) }
            .getOrNull()?.takeIf { it.rev == page.rev }?.reading
        return saved(table) ?: if (table) saved(false)?.takeIf { it.grid != null } else null
    }

    fun keepReading(page: Page, reading: Reading, table: Boolean = false) {
        textFile(page.id, table).writeText(JSON.encodeToString(SavedReading.serializer(), SavedReading(page.rev, reading)))
        measure.trySend(Unit)
    }

    // ---- documents -------------------------------------------------------------------------

    suspend fun createDoc(title: String, pages: List<Page>, folder: String? = null, pdf: Boolean = false): Doc {
        val now = System.currentTimeMillis()
        val doc = Doc(newId(), title.trim().ifEmpty { "Untitled" }, now, now, pages, folder, pdf = pdf)
        edit { it.copy(docs = it.docs + doc) }
        return doc
    }

    suspend fun changeDoc(id: String, touch: Boolean = true, change: (Doc) -> Doc) = edit { s ->
        s.withDoc(id) { d -> change(d).let { if (touch && it != d) it.copy(modified = System.currentTimeMillis()) else it } }
    }

    suspend fun rename(id: String, title: String) {
        if (title.isNotBlank()) changeDoc(id, touch = false) { it.copy(title = title.trim()) }
    }

    suspend fun move(ids: Set<String>, folder: String?) = edit { s ->
        s.copy(docs = s.docs.map { if (it.id in ids) it.copy(folder = folder) else it })
    }

    suspend fun toTrash(ids: Set<String>) = mark(ids, System.currentTimeMillis())
    suspend fun fromTrash(ids: Set<String>) = mark(ids, null)

    private suspend fun mark(ids: Set<String>, at: Long?) = edit { s ->
        s.copy(docs = s.docs.map { if (it.id in ids) it.copy(deleted = at) else it })
    }

    suspend fun deleteForever(ids: Set<String>) {
        val pages = ready().docs.filter { it.id in ids }.flatMap { d -> d.pages.map { it.id } }
        edit { s -> s.copy(docs = s.docs.filterNot { it.id in ids }) }
        dropFiles(pages)
    }

    /** Takes pages out of a document. A document that loses its last page goes as well. */
    suspend fun deletePages(docId: String, pageIds: Set<String>) {
        edit { s ->
            val next = s.withDoc(docId) { d -> d.copy(pages = d.pages.filterNot { it.id in pageIds }, modified = System.currentTimeMillis()) }
            next.copy(docs = next.docs.filterNot { it.id == docId && it.pages.isEmpty() })
        }
        dropFiles(pageIds)
    }

    suspend fun createFolder(name: String): Folder {
        val folder = Folder(newId(), name.trim().ifEmpty { "New folder" }, System.currentTimeMillis())
        edit { it.copy(folders = it.folders + folder) }
        return folder
    }

    suspend fun renameFolder(id: String, name: String) {
        if (name.isNotBlank()) edit { s -> s.copy(folders = s.folders.map { if (it.id == id) it.copy(name = name.trim()) else it }) }
    }

    /** Removes the folder only. Its documents move back to the main list. */
    suspend fun deleteFolder(id: String) = edit { s ->
        s.copy(folders = s.folders.filterNot { it.id == id }, docs = s.docs.map { if (it.folder == id) it.copy(folder = null) else it })
    }

    // ---- the unsaved scan ------------------------------------------------------------------

    suspend fun discardDraft() {
        val pages = ready().draft?.pages?.map { it.id }.orEmpty()
        edit { it.copy(draft = null) }
        dropFiles(pages)
    }

    suspend fun dropFiles(pageIds: Collection<String>) = withContext(Dispatchers.IO) {
        val used = usedPages(ready())
        for (id in pageIds) if (id !in used) dir(id).deleteRecursively()
        Images.forget(pageIds)
        measure.trySend(Unit)
    }

    /** Words found in earlier text recognition, for the search box. */
    fun textContains(doc: Doc, query: String): Boolean = doc.pages.any { p ->
        (reading(p) ?: reading(p, table = true))?.text?.plain()?.contains(query, ignoreCase = true) == true
    }

    // ---- reading and writing the index -----------------------------------------------------

    private fun read(): Shelf {
        val files = listOf(index, fresh, spare).filter { it.exists() }
        for (f in files) {
            runCatching { return JSON.decodeFromString<Shelf>(f.readText()) }.onFailure { Log.e(TAG, "Cannot read ${f.name}", it) }
        }
        return rescue()
    }

    /** With every copy of the index gone, the pages themselves are still there: list them again. */
    private fun rescue(): Shelf {
        val found = pagesDir.listFiles().orEmpty().sortedBy { it.name }.mapNotNull { d ->
            val page = File(d, "page.jpg").takeIf { it.length() > 0 }
            val photo = File(d, "orig.jpg").takeIf { it.length() > 0 }
            val size = runCatching { Images.sizeOf(page ?: photo ?: return@mapNotNull null) }.getOrNull() ?: return@mapNotNull null
            Page(d.name, filter = ScanFilter.ORIGINAL, width = size.first, height = size.second, marked = page != null)
        }
        if (found.isEmpty()) return Shelf()
        val now = System.currentTimeMillis()
        return Shelf(docs = listOf(Doc(newId(), "Recovered pages", now, now, found))).also(::write)
    }

    private fun tidy(s: Shelf): Shelf {
        val limit = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(TRASH_DAYS)
        val kept = s.docs.filter { d -> d.pages.isNotEmpty() && (d.deleted == null || d.deleted > limit) }
        val draft = s.draft?.takeIf { it.pages.isNotEmpty() }
        return if (kept.size == s.docs.size && draft == s.draft) s else s.copy(docs = kept, draft = draft).also(::write)
    }

    private fun usedPages(s: Shelf): Set<String> =
        (s.docs.flatMap { it.pages } + s.draft?.pages.orEmpty()).mapTo(HashSet()) { it.id }

    private fun sweep(s: Shelf, olderThan: Long) {
        val used = usedPages(s)
        pagesDir.listFiles()?.forEach { if (it.name !in used && it.lastModified() < olderThan) it.deleteRecursively() }
    }

    private fun write(s: Shelf) {
        FileOutputStream(fresh).use { out ->
            out.write(JSON.encodeToString(Shelf.serializer(), s).toByteArray())
            out.fd.sync()
        }
        if (index.exists()) {
            spare.delete()
            index.renameTo(spare)
        }
        check(fresh.renameTo(index)) { "The list of documents could not be saved" }
    }

    @Serializable
    private class SavedReading(val rev: Int, val reading: Reading)

    companion object {
        private const val TAG = "Library"
        const val TRASH_DAYS = 30L

        val JSON = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            encodeDefaults = false
        }

        private val letters = ('0'..'9') + ('a'..'z')

        /** Sorts by time of creation. */
        fun newId(): String = System.currentTimeMillis().toString(36) + (1..5).map { letters[Random.nextInt(letters.size)] }.joinToString("")
    }
}
