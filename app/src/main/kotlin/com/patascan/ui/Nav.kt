package com.patascan.ui

import android.app.Activity
import android.net.Uri
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.navigation.NavController
import com.patascan.Graph
import com.patascan.data.Doc
import com.patascan.data.Page
import com.patascan.data.ScanMode
import com.patascan.engine.LockedPdf
import com.patascan.engine.PdfImport
import com.patascan.engine.PhoneFiles
import com.patascan.engine.UserError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.io.File

// Modes and tools travel by name, so the routes hold nothing but plain text and numbers.
@Serializable object MainRoute
@Serializable object SearchRoute
@Serializable class FolderRoute(val id: String)
@Serializable class CameraRoute(val mode: String, val into: String? = null, val folder: String? = null, val replace: String? = null)
@Serializable object ReviewRoute
@Serializable class DocRoute(val id: String, val choosing: Boolean = false)
@Serializable class PageRoute(val doc: String, val index: Int, val tool: String? = null)
@Serializable class EditRoute(val page: String, val tab: Int = 0)
@Serializable class TextRoute(val doc: String, val page: String? = null)
@Serializable class SignRoute(val page: String)
@Serializable class WatermarkRoute(val doc: String, val page: String? = null)
@Serializable class EraseRoute(val page: String)
@Serializable class InkRoute(val page: String)
@Serializable class PickRoute(val tool: String)
@Serializable class IdPhotoRoute(val page: String)
@Serializable object CodeRoute
@Serializable object ScanSettingsRoute
@Serializable object ManageRoute
@Serializable object TrashRoute
@Serializable object HelpRoute
@Serializable object CreditsRoute
@Serializable object AboutRoute

/** A question the app has to ask before it can run a tool on some pages. */
class Ask(val kind: Kind, val doc: Doc, val pages: List<Page>) {
    enum class Kind { SHARE, WORD, LOCK, COMPRESS, PRINT }
}

/** Everything a button can lead to. Lives as long as the main screen. */
class Go(val nav: NavController, val graph: Graph, val activity: Activity, val scope: CoroutineScope) {

    var ask by mutableStateOf<Ask?>(null)

    /** A locked PDF that is waiting for its password. */
    var locked by mutableStateOf<Locked?>(null)

    /** The scan that was asked for while another one is still unsaved. */
    var unfinished by mutableStateOf<CameraRoute?>(null)

    /** Says at the bottom of the screen, or of the sheet that lies over it, how something went. */
    val bar = SnackbarHostState()

    /** Counts the screens that are dark in either theme, such as the camera. */
    var darkScreens by mutableIntStateOf(0)

    /** A PDF that waits for its password. [then] gets the document, or null when it is left locked. */
    class Locked(val picked: PhoneFiles.Picked, val file: File, val folder: String?, val wrong: Boolean, val then: suspend (Doc?) -> Unit)

    fun show(route: Any) = nav.navigate(route) { launchSingleTop = true }

    fun back() {
        if (nav.previousBackStackEntry != null) nav.popBackStack()
    }

    fun home() = nav.popBackStack(MainRoute, inclusive = false)

    fun say(text: String) = graph.jobs.say(text)

    /** Opens a window of the phone itself, which a few phones do without. */
    fun safely(launch: () -> Unit) = try {
        launch()
    } catch (e: android.content.ActivityNotFoundException) {
        say("This phone has no app for choosing files")
    }

    /** Runs something short; a failure is shown at the bottom of the screen. */
    fun quietly(work: suspend () -> Unit) {
        scope.launch {
            try {
                work()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                android.util.Log.e("Go", "Failed", e)
                say(com.patascan.engine.Jobs.explain(e))
            }
        }
    }

    fun scan(mode: ScanMode = ScanMode.DOCUMENT, into: String? = null, folder: String? = null) {
        val route = CameraRoute(mode.name, into, folder)
        if (graph.library.shelf.value?.draft?.pages.isNullOrEmpty()) show(route) else unfinished = route
    }

    /** From the camera to the pages that were taken, leaving the camera behind. */
    fun review() {
        if (!nav.popBackStack(ReviewRoute, inclusive = false)) nav.navigate(ReviewRoute) { popUpTo<CameraRoute> { inclusive = true } }
    }

    /** Back to the unsaved scan. An ID photo goes on where it is cut to size. */
    fun resume() {
        val photo = graph.library.shelf.value?.draft?.takeIf { it.mode == ScanMode.ID_PHOTO }?.pages?.firstOrNull()
        show(if (photo != null) IdPhotoRoute(photo.id) else ReviewRoute)
    }

    fun open(doc: String) = show(DocRoute(doc))

    /** Starts a tool that was chosen without a document, asking for one where it needs it. */
    fun start(tool: Tool) {
        when (tool) {
            Tool.SMART_SCAN -> scan()
            Tool.ID_CARDS -> scan(ScanMode.ID_CARD)
            Tool.EXTRACT_TEXT -> scan(ScanMode.TEXT)
            Tool.ID_PHOTO -> scan(ScanMode.ID_PHOTO)
            Tool.BOOK -> scan(ScanMode.BOOK)
            Tool.SLIDES -> scan(ScanMode.SLIDES)
            Tool.WHITEBOARD -> scan(ScanMode.WHITEBOARD)
            Tool.TIMESTAMP -> scan(ScanMode.TIMESTAMP)
            Tool.SCAN_CODE -> show(CodeRoute)
            // Importing needs the system's own picker, which the calling screen opens.
            Tool.IMPORT_IMAGES, Tool.IMPORT_FILES -> Unit
            else -> show(PickRoute(tool.name))
        }
    }

    /** Runs a tool on a document, or on some of its pages. */
    fun use(tool: Tool, doc: Doc, pages: List<Page> = doc.pages) {
        val first = pages.firstOrNull() ?: return
        val x = graph.exporter
        val jobs = graph.jobs
        when (tool) {
            Tool.TO_WORD -> ask = Ask(Ask.Kind.WORD, doc, pages)
            Tool.TO_EXCEL -> jobs.start("Making an Excel file") { jobs.outcome.value = x.excel(doc.title, pages, this) }
            Tool.TO_PPT -> jobs.start("Making a presentation") { jobs.outcome.value = x.slides(doc.title, pages, this) }
            Tool.PDF_TO_IMAGES -> jobs.start("Saving pages as images") { jobs.outcome.value = x.images(doc.title, pages, this) }
            Tool.LONG_IMAGE -> jobs.start("Joining the pages") { jobs.outcome.value = x.longImage(doc.title, pages, this) }
            Tool.LOCK -> ask = Ask(Ask.Kind.LOCK, doc, pages)
            Tool.COMPRESS -> ask = Ask(Ask.Kind.COMPRESS, doc, pages)
            Tool.PRINT -> print(doc, pages)
            Tool.EXTRACT_TEXT -> show(TextRoute(doc.id, if (pages.size == 1 && doc.pages.size > 1) first.id else null))
            Tool.WATERMARK -> show(WatermarkRoute(doc.id, if (pages.size == 1 && doc.pages.size > 1) first.id else null))
            Tool.SIGN -> onOnePage(tool, doc, pages) { show(SignRoute(it.id)) }
            Tool.SMART_ERASE -> onOnePage(tool, doc, pages) { show(EraseRoute(it.id)) }
            Tool.ERASE_MARKS -> onOnePage(tool, doc, pages) { show(InkRoute(it.id)) }
            Tool.EXTRACT_PAGES -> show(DocRoute(doc.id, choosing = true))
            Tool.REORDER -> {
                open(doc.id)
                say("Hold a page, then drag it to its new place")
            }
            else -> open(doc.id)
        }
    }

    /** With a single page the tool opens straight away; otherwise the page is chosen first. */
    private fun onOnePage(tool: Tool, doc: Doc, pages: List<Page>, then: (Page) -> Unit) =
        if (pages.size == 1) then(pages[0]) else show(PageRoute(doc.id, 0, tool.name))

    fun print(doc: Doc, pages: List<Page>) = graph.jobs.start("Getting ready to print") {
        val made = graph.exporter.pdf(doc.title, pages, this, paper = com.patascan.core.export.Paper.A4)
        graph.phone.print(activity, doc.title, made.files[0], pages.size)
    }

    // ---- bringing files in -----------------------------------------------------------------

    /** Pictures become an unsaved scan that can be cropped and cleaned up before it is saved. */
    fun importImages(uris: List<Uri>, into: String? = null, folder: String? = null) {
        if (uris.isEmpty()) return
        graph.jobs.start("Opening pictures") {
            graph.studio.openDraft(ScanMode.DOCUMENT, into, folder, fresh = true)
            uris.forEachIndexed { i, uri ->
                at(i.toFloat() / uris.size, if (uris.size > 1) "${i + 1} of ${uris.size}" else null)
                graph.studio.addPhoto(graph.studio.fetch(uri), fromGallery = true)
            }
            show(ReviewRoute)
        }
    }

    /** PDF files become documents at once. Pictures among the files go the way of [importImages]. */
    fun importFiles(uris: List<Uri>, folder: String? = null, then: (suspend (Doc) -> Unit)? = null) {
        if (uris.isEmpty()) return
        quietly {
            val picked = uris.map { graph.phone.describe(it) }
            val (pdfs, others) = picked.partition { it.isPdf }
            val pictures = others.filter { it.mime.startsWith("image/") }
            when {
                pdfs.isNotEmpty() -> {
                    if (others.isNotEmpty()) say("Only the PDF files were opened. Import the pictures separately.")
                    openPdfs(pdfs, folder, then)
                }
                pictures.isNotEmpty() -> importImages(pictures.map { it.uri }, folder = folder)
                else -> say("PataScan can open PDF files and pictures.")
            }
        }
    }

    private fun openPdfs(pdfs: List<PhoneFiles.Picked>, folder: String?, then: (suspend (Doc) -> Unit)?) = graph.jobs.start("Opening the PDF") {
        val made = ArrayList<Doc>()
        val shut = ArrayList<Pair<PhoneFiles.Picked, File>>()
        for (p in pdfs) {
            val file = graph.studio.fetch(p.uri)
            try {
                val pages = graph.pdf.pages(file, null) { f, note -> at(f, if (pdfs.size > 1) "${p.title}: $note" else note) }
                made += graph.library.createDoc(p.title, pages, folder, pdf = true)
                file.delete()
            } catch (e: LockedPdf) {
                if (PdfImport.canUnlock) shut += Pair(p, file) else {
                    file.delete()
                    say("${p.name} is locked with a password, and this version of Android cannot unlock it. Save a copy without the password, then import that.")
                }
            }
        }
        welcome(made, shut, folder, then)
    }

    /** Asks for the missing passwords one after the other, then shows what came in. */
    private suspend fun welcome(made: List<Doc>, shut: List<Pair<PhoneFiles.Picked, File>>, folder: String?, then: (suspend (Doc) -> Unit)?) {
        val next = shut.firstOrNull()
        when {
            next != null -> locked = Locked(next.first, next.second, folder, wrong = false) { welcome(made + listOfNotNull(it), shut.drop(1), folder, then) }
            made.isEmpty() -> Unit
            then != null -> then(made.last())
            made.size == 1 -> open(made[0].id)
            else -> say("${made.size} documents added")
        }
    }

    fun unlock(l: Locked, password: String) = graph.jobs.start("Opening the PDF") {
        val doc = try {
            graph.library.createDoc(l.picked.title, graph.pdf.pages(l.file, password) { f, note -> at(f, note) }, l.folder, pdf = true)
        } catch (e: LockedPdf) {
            locked = Locked(l.picked, l.file, l.folder, wrong = true, l.then)
            return@start
        }
        l.file.delete()
        l.then(doc)
    }

    fun leaveLocked(l: Locked) {
        locked = null
        l.file.delete()
        quietly { l.then(null) }
    }

    // ---- documents -------------------------------------------------------------------------

    fun trash(ids: Set<String>, after: () -> Unit = {}) = quietly {
        graph.library.toTrash(ids)
        after()
        graph.jobs.say(if (ids.size == 1) "Moved to Recently deleted" else "${ids.size} documents moved to Recently deleted", "Undo") {
            quietly { graph.library.fromTrash(ids) }
        }
    }

    /** Copies the pages, so the documents that were joined stay as they are. */
    fun merge(docs: List<Doc>) = graph.jobs.start("Joining the documents") {
        val all = docs.flatMap { it.pages }
        val copies = all.mapIndexed { i, p ->
            at(i.toFloat() / all.size)
            graph.library.duplicate(p)
        }
        val doc = graph.library.createDoc("${docs[0].title} merged", copies, docs[0].folder)
        open(doc.id)
        say("Joined ${docs.size} documents. The originals are still there.")
    }

    fun extract(doc: Doc, pages: List<Page>) = graph.jobs.start("Copying the pages") {
        val copies = pages.mapIndexed { i, p ->
            at(i.toFloat() / pages.size)
            graph.library.duplicate(p)
        }
        val made = graph.library.createDoc("${doc.title} pages", copies, doc.folder)
        nav.popBackStack()
        open(made.id)
    }
}

val LocalGo = staticCompositionLocalOf<Go> { error("No navigation") }
