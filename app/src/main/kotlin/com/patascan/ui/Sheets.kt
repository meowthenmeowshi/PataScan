package com.patascan.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VerticalAlignCenter
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.patascan.LocalGraph
import com.patascan.data.Doc
import com.patascan.data.Page
import com.patascan.engine.Outcome
import com.patascan.engine.Sizes
import com.patascan.engine.Squeeze
import kotlinx.coroutines.delay

@Composable
fun Modifier.navigationBarHeight(): Modifier = windowInsetsBottomHeight(WindowInsets.navigationBars)

/** Questions and results that can come up on any screen. */
@Composable
fun Overlays() {
    val go = LocalGo.current
    val jobs = LocalGraph.current.jobs
    val running by jobs.running.collectAsStateWithLifecycle()
    val outcome by jobs.outcome.collectAsStateWithLifecycle()

    go.ask?.let { AskSheet(it) { go.ask = null } }
    go.locked?.let { l ->
        AskText(
            "This PDF is locked", detail = if (l.wrong) "That password did not fit. Try again." else "Type the password of ${l.picked.name} to open it.", hint = "Password", yes = "Open", secret = true,
            onClose = { go.locked = null }, onCancel = { go.leaveLocked(l) },
        ) { go.unlock(l, it) }
    }
    go.unfinished?.let { route ->
        val pages = go.graph.library.shelf.value?.draft?.pages.orEmpty().size
        Confirm(
            "You have an unsaved scan", "${pagesText(pages)} from the last time ${if (pages == 1) "is" else "are"} still waiting to be saved.", "Continue it", no = "Save it, start new",
            onNo = {
                go.graph.jobs.start("Saving the last scan") {
                    go.graph.studio.saveDraft()
                    go.show(route)
                }
            },
            onClose = { go.unfinished = null },
        ) { go.resume() }
    }
    outcome?.let { OutcomeSheet(it) { jobs.outcome.value = null } }
    running?.let { r ->
        // Very short jobs come and go without a window flashing up.
        var show by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            delay(300)
            show = true
        }
        if (show) Dialog({}, DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) {
            Column(Modifier.widthIn(max = 340.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Pata.colors.sheet).padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 10.dp)) {
                Label(r.title, size = 17.sp, weight = FontWeight.Medium)
                Label(r.note ?: " ", Modifier.padding(top = 4.dp, bottom = 14.dp), size = 14.sp, color = Pata.colors.soft, lines = 1)
                val f = r.fraction
                if (f == null) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Pata.colors.accent, trackColor = Pata.colors.raised)
                else LinearProgressIndicator({ f }, Modifier.fillMaxWidth(), color = Pata.colors.accent, trackColor = Pata.colors.raised, drawStopIndicator = {})
                TextButton(jobs::cancel, Modifier.align(Alignment.End).padding(top = 6.dp)) { Label("Cancel", color = Pata.colors.soft) }
            }
        }
    }
}

@Composable
private fun AskSheet(ask: Ask, onClose: () -> Unit) {
    val go = LocalGo.current
    val doc = ask.doc
    val pages = ask.pages
    when (ask.kind) {
        Ask.Kind.SHARE -> ShareSheet(doc, pages, onClose)
        Ask.Kind.WORD -> Sheet(onClose, "To Word", "Bangla and English print become text you can edit") {
            MenuRow(null, "Text and tables", detail = "Only what was read from the pages") {
                onClose()
                go.graph.jobs.start("Making a Word file") { go.graph.jobs.outcome.value = go.graph.exporter.word(doc.title, pages, withPicture = false, step = this) }
            }
            MenuRow(null, "Pages with text below", detail = "Each scan as a picture, followed by its text") {
                onClose()
                go.graph.jobs.start("Making a Word file") { go.graph.jobs.outcome.value = go.graph.exporter.word(doc.title, pages, withPicture = true, step = this) }
            }
        }
        Ask.Kind.LOCK -> AskText(
            "Lock with a password", hint = "Password", yes = "Make PDF", secret = true, onClose = onClose,
            detail = "The PDF opens only with this password. It cannot be recovered, so keep it somewhere safe.",
        ) { word -> go.graph.jobs.start("Making a locked PDF") { go.graph.jobs.outcome.value = go.graph.exporter.pdf(doc.title, pages, this, password = word) } }
        Ask.Kind.COMPRESS -> Sheet(onClose, "Compress", "The document itself stays as it is. A smaller PDF is made from it.") {
            for (s in listOf(Squeeze.LIGHT, Squeeze.MEDIUM, Squeeze.STRONG)) MenuRow(null, s.label, detail = s.detail) {
                onClose()
                go.graph.jobs.start("Making a smaller PDF") { go.graph.jobs.outcome.value = go.graph.exporter.pdf(doc.title, pages, this, squeeze = s) }
            }
        }
        Ask.Kind.PRINT -> LaunchedEffect(ask) {
            onClose()
            go.print(doc, pages)
        }
    }
}

@Composable
private fun ShareSheet(doc: Doc, pages: List<Page>, onClose: () -> Unit) {
    val go = LocalGo.current
    val jobs = go.graph.jobs
    val x = go.graph.exporter
    val library = go.graph.library
    val size = remember(pages) { pages.sumOf { library.picture(it).length() } }

    fun use(tool: Tool) {
        onClose()
        go.use(tool, doc, pages)
    }

    Sheet(onClose, doc.title, "${pagesText(pages.size)} · ${Sizes.text(size)}") {
        MenuRow(Icons.Rounded.PictureAsPdf, "PDF", detail = "All pages in one file") {
            onClose()
            jobs.start("Making a PDF") { jobs.outcome.value = x.pdf(doc.title, pages, this) }
        }
        MenuRow(Icons.Rounded.Search, "Searchable PDF", detail = "Text on the pages can be searched and copied") {
            onClose()
            jobs.start("Making a searchable PDF") { jobs.outcome.value = x.pdf(doc.title, pages, this, searchable = true) }
        }
        MenuRow(Icons.Rounded.Image, if (pages.size == 1) "Image (JPG)" else "Images (JPG)", detail = if (pages.size == 1) null else "One picture for each page") { use(Tool.PDF_TO_IMAGES) }
        if (pages.size > 1) MenuRow(Icons.Rounded.VerticalAlignCenter, "Long image", detail = "All pages below each other") { use(Tool.LONG_IMAGE) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            for (t in listOf(Tool.TO_WORD, Tool.TO_EXCEL, Tool.TO_PPT)) ToolButton(t, t.label.removePrefix("To "), Modifier.weight(1f)) { use(t) }
            ToolButton(Tool.EXTRACT_TEXT, "Text", Modifier.weight(1f)) { use(Tool.EXTRACT_TEXT) }
        }
        MenuRow(Icons.Rounded.Lock, "PDF with a password") { use(Tool.LOCK) }
        MenuRow(Icons.Rounded.Compress, "Smaller PDF") { use(Tool.COMPRESS) }
        MenuRow(Icons.Rounded.Print, "Print") { use(Tool.PRINT) }
    }
}

/** What to do with files that were just made. */
@Composable
private fun OutcomeSheet(outcome: Outcome, onClose: () -> Unit) {
    val c = Pata.colors
    val go = LocalGo.current
    val phone = go.graph.phone
    var saved by remember(outcome) { mutableStateOf<String?>(null) }

    fun save() = go.graph.jobs.start("Saving") { saved = phone.saveToPhone(outcome) }
    val askWrite = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) save() else go.say("Without this permission the file cannot be saved on the phone") }

    Sheet(onClose) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Rounded.CheckCircle, null, Modifier.size(46.dp), tint = c.accent)
            Label(outcome.title, Modifier.padding(top = 8.dp), size = 19.sp, weight = FontWeight.Medium)
            Label(if (outcome.files.size == 1) outcome.files[0].name else "${outcome.files[0].name} and ${outcome.files.size - 1} more", Modifier.padding(top = 4.dp), size = 14.5.sp, color = c.soft, lines = 2, align = TextAlign.Center)
            Label(outcome.note ?: Sizes.text(outcome.bytes), Modifier.padding(top = 2.dp), size = 14.sp, color = c.soft, align = TextAlign.Center)
            Row(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 6.dp)) {
                Round(Icons.Rounded.Share, "Share") { go.quietly { phone.share(go.activity, outcome) } }
                Round(if (saved != null) Icons.Rounded.CheckCircle else Icons.Rounded.SaveAlt, if (saved != null) "Saved" else "Save to phone", 1.25f) {
                    if (saved == null) if (phone.needsPermission) askWrite.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) else save()
                }
                Round(Icons.AutoMirrored.Rounded.OpenInNew, "Open") { go.quietly { phone.open(go.activity, outcome) } }
                if (outcome.printable) Round(Icons.Rounded.Print, "Print") {
                    go.quietly { phone.print(go.activity, outcome.files[0].nameWithoutExtension, outcome.files[0], android.print.PrintDocumentInfo.PAGE_COUNT_UNKNOWN) }
                }
            }
            saved?.let { Hint("Saved in $it", Modifier.padding(top = 8.dp, bottom = 6.dp)) }
        }
    }
}

@Composable
private fun RowScope.Round(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, share: Float = 1f, onClick: () -> Unit) =
    ToolButton(null, label, Modifier.weight(share), circle = 52.dp, icon = { Icon(icon, null, Modifier.size(25.dp), tint = Pata.colors.accentText) }, onClick = onClick)
