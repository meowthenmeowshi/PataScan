package com.patascan.ui

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TextSnippet
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.patascan.LocalGraph
import com.patascan.data.ReadLanguage
import com.patascan.engine.UserError

/** Android passes at most about a megabyte from one app to another; longer texts travel as a file. */
private const val HANDED_OVER = 150_000

/** The text of a document, or of one page, ready to be corrected, copied or passed on. */
@Composable
fun TextScreen(docId: String, pageId: String?) {
    val go = LocalGo.current
    val graph = LocalGraph.current
    val doc = remember(docId) { graph.library.shelf.value?.doc(docId) }
    val pages = remember(docId, pageId) { doc?.pages.orEmpty().filter { pageId == null || it.id == pageId } }
    if (doc == null || pages.isEmpty()) {
        LaunchedEffect(Unit) { go.back() }
        return
    }
    val settings by graph.prefs.settings.collectAsStateWithLifecycle()
    val running by graph.jobs.running.collectAsStateWithLifecycle()
    val clipboard = LocalClipboard.current
    val found = remember { mutableStateListOf<String>() }
    val texts = remember { mutableStateListOf<String>() }
    var languages by remember { mutableStateOf(false) }

    fun read(fresh: Boolean) = graph.jobs.start("Reading the text") {
        val n = pages.size
        val made = graph.reader.read(pages, fresh = fresh) { at(it, if (n == 1) null else "Page ${(it * n).toInt().coerceAtMost(n - 1) + 1} of $n") }.map { it.plain() }
        found.clear()
        found += made
        texts.clear()
        texts += made
    }
    LaunchedEffect(Unit) { if (texts.isEmpty()) read(false) }

    fun whole() = texts.filter { it.isNotBlank() }.joinToString("\n\n").trim()
    fun textFile(text: String) = graph.jobs.start("Making a text file") { graph.jobs.outcome.value = graph.exporter.text(doc.title, text) }
    val ready = texts.any { it.isNotBlank() }

    Screen(
        "Text", go::back, Modifier.imePadding(), subtitle = doc.title,
        bottom = {
            BottomBar {
                BarItem(Icons.Rounded.ContentCopy, "Copy", enabled = ready) {
                    go.quietly {
                        val text = whole()
                        if (text.length > HANDED_OVER) throw UserError("This text is too long to copy at once. Save it as Word or TXT instead.")
                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Text", text)))
                        go.say("Text copied")
                    }
                }
                BarItem(Icons.Rounded.Share, "Share", enabled = ready) {
                    val text = whole()
                    if (text.length > HANDED_OVER) textFile(text) else go.quietly { graph.phone.shareText(go.activity, text) }
                }
                BarItem(Icons.Rounded.Description, "Word", enabled = ready) {
                    graph.jobs.start("Making a Word file") {
                        // Untouched text keeps its headings and tables.
                        graph.jobs.outcome.value = if (texts.toList() == found.toList()) graph.exporter.word(doc.title, pages, withPicture = false, step = this)
                        else graph.exporter.wordFrom(doc.title, texts.toList())
                    }
                }
                BarItem(Icons.Rounded.TextSnippet, "TXT", enabled = ready) { textFile(whole()) }
                BarItem(Icons.Rounded.Translate, "Language") { languages = true }
            }
        },
    ) {
        if (texts.isEmpty()) {
            // The progress window lies over this while the pages are read.
            if (running == null) Empty(Icons.AutoMirrored.Rounded.Notes, "The text was not read", "Reading was stopped before it was finished.") { MainButton("Read the text") { read(false) } }
            return@Screen
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(pages, key = { _, p -> p.id }) { i, p ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Pata.colors.sheet).padding(14.dp)) {
                    if (pages.size > 1) Row(Modifier.padding(bottom = 10.dp), Arrangement.spacedBy(10.dp), androidx.compose.ui.Alignment.CenterVertically) {
                        Thumb(p, Modifier.size(34.dp, 44.dp).clip(RoundedCornerShape(4.dp)))
                        Label("Page ${i + 1}", size = 14.sp, color = Pata.colors.soft, weight = FontWeight.Medium)
                    }
                    Box {
                        if (texts[i].isEmpty()) Label("No text was found on this page.", color = Pata.colors.faint, size = 16.sp)
                        BasicTextField(
                            texts[i], { texts[i] = it }, Modifier.fillMaxWidth().semantics { contentDescription = "Text of page ${i + 1}" },
                            textStyle = TextStyle(color = Pata.colors.text, fontSize = 16.sp, lineHeight = 25.sp), cursorBrush = SolidColor(Pata.colors.accent),
                        )
                    }
                }
            }
            item { Label("You can correct the text here before you copy or save it. The page itself stays as it is.", Modifier.padding(horizontal = 4.dp), size = 13.sp, color = Pata.colors.soft) }
        }
    }
    if (languages) Choose("Language of the text", ReadLanguage.entries, settings.language, { it.label }, onClose = { languages = false }) { l ->
        graph.prefs.change { it.copy(language = l) }
        read(fresh = true)
    }
}
