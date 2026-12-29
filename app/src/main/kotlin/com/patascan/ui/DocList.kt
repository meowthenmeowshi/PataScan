package com.patascan.ui

import android.text.format.DateFormat
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesomeMotion
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.HistoryEdu
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.patascan.data.Doc
import com.patascan.data.Folder
import com.patascan.data.Shelf
import com.patascan.data.SortBy
import java.util.Date

fun List<Doc>.sortedFor(by: SortBy): List<Doc> = when (by) {
    SortBy.NEWEST -> sortedByDescending { it.created }
    SortBy.OLDEST -> sortedBy { it.created }
    SortBy.CHANGED -> sortedByDescending { it.modified }
    SortBy.NAME -> sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
}

/** The time that belongs to an order: of the last change, or of the making. */
fun Doc.timeFor(by: SortBy) = if (by == SortBy.CHANGED) modified else created

/** Date and time the way this phone writes them. */
@Composable
fun whenText(time: Long): String {
    val context = LocalContext.current
    return remember(time) {
        val d = Date(time)
        "${DateFormat.getDateFormat(context).format(d)} ${DateFormat.getTimeFormat(context).format(d)}"
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DocRow(doc: Doc, picked: Boolean, picking: Boolean, onPick: () -> Unit, onOpen: () -> Unit, modifier: Modifier = Modifier, checkbox: Boolean = true, time: Long = doc.modified) {
    val c = Pata.colors
    Row(
        modifier.fillMaxWidth()
            .combinedClickable(onClick = { if (picking) onPick() else onOpen() }, onLongClick = onPick, onLongClickLabel = "Select")
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DocThumb(doc, Modifier.size(62.dp))
        Column(Modifier.weight(1f).padding(start = 13.dp)) {
            Label(doc.title, size = 16.5.sp, lines = 1)
            Row(Modifier.padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Label(whenText(time), size = 13.sp, color = c.soft, lines = 1)
                Box(Modifier.padding(horizontal = 9.dp).size(1.dp, 11.dp).background(c.faint))
                Icon(Icons.Rounded.AutoAwesomeMotion, null, Modifier.size(13.dp), tint = c.soft)
                Label("${doc.pages.size}", Modifier.padding(start = 3.dp).semantics { contentDescription = pagesText(doc.pages.size) }, size = 13.sp, color = c.soft)
                if (doc.signed) Icon(Icons.Rounded.HistoryEdu, "Signed", Modifier.padding(start = 9.dp).size(15.dp), tint = c.accentText)
            }
        }
        if (checkbox) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(22.dp)).clickable(role = Role.Checkbox, onClickLabel = "Select ${doc.title}", onClick = onPick),
                contentAlignment = Alignment.Center,
            ) { CheckMark(picked, size = 17.dp) }
        } else {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.padding(end = 12.dp).size(20.dp), tint = c.faint)
        }
    }
}

fun pagesText(n: Int) = if (n == 1) "1 page" else "$n pages"
fun docsText(n: Int) = if (n == 1) "1 document" else "$n documents"

/** First page of a document, with a red sign for those that came from a PDF. */
@Composable
fun DocThumb(doc: Doc, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(4.dp)).border(0.6.dp, Pata.colors.line, RoundedCornerShape(4.dp))) {
        doc.pages.firstOrNull()?.let { Thumb(it, Modifier.fillMaxSize()) }
        if (doc.pdf) {
            Box(Modifier.padding(3.dp).size(17.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFFE8593C)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.PictureAsPdf, "From a PDF", Modifier.size(13.dp), tint = Color.White)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DocTile(doc: Doc, picked: Boolean, picking: Boolean, onPick: () -> Unit, onOpen: () -> Unit, modifier: Modifier = Modifier, time: Long = doc.modified) {
    val c = Pata.colors
    Column(modifier.clip(RoundedCornerShape(8.dp)).combinedClickable(onClick = { if (picking) onPick() else onOpen() }, onLongClick = onPick, onLongClickLabel = "Select").padding(6.dp)) {
        Box {
            DocThumb(doc, Modifier.fillMaxWidth().aspectRatio(0.76f))
            Box(
                Modifier.align(Alignment.TopEnd).size(38.dp).clickable(role = Role.Checkbox, onClickLabel = "Select ${doc.title}", onClick = onPick),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.clip(RoundedCornerShape(4.dp)).background(if (picked) Color.Transparent else c.sheet.copy(alpha = 0.7f))) { CheckMark(picked, size = 18.dp) }
            }
        }
        Label(doc.title, Modifier.padding(top = 6.dp), size = 14.sp, lines = 1)
        Label("${whenText(time).substringBefore(' ')} · ${pagesText(doc.pages.size)}", size = 12.sp, color = c.soft, lines = 1)
    }
}

/** A folder, drawn as a wide button like the one for signed documents. */
@Composable
fun FolderRow(name: String, detail: String?, icon: ImageVector = Icons.Rounded.Folder, strong: Boolean = false, onClick: () -> Unit) {
    val c = Pata.colors
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 5.dp).fillMaxWidth().clip(RoundedCornerShape(5.dp))
            .background(if (strong) c.raised else c.raised.copy(alpha = if (c.dark) 0.45f else 0.55f))
            .clickable(role = Role.Button, onClick = onClick).heightIn(min = 58.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(33.dp), tint = Color(0xFF52B599))
        Label(name, Modifier.weight(1f).padding(start = 14.dp), size = 16.5.sp, lines = 1)
        if (detail != null) Label(detail, size = 13.sp, color = c.soft)
    }
}

/** Replaces the navigation bar while documents are ticked. */
@Composable
fun PickedBar(shelf: Shelf, picked: Set<String>, onDone: () -> Unit) {
    val go = LocalGo.current
    val docs = picked.mapNotNull { id -> shelf.live.firstOrNull { it.id == id } }
    var renaming by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    BottomBar {
        BarItem(Icons.Rounded.Share, "Share", enabled = docs.isNotEmpty()) {
            if (docs.size == 1) go.ask = Ask(Ask.Kind.SHARE, docs[0], docs[0].pages) else shareSeveral(go, docs)
            onDone()
        }
        BarItem(Icons.Rounded.Merge, "Merge", enabled = docs.size > 1) {
            go.merge(docs)
            onDone()
        }
        BarItem(Icons.AutoMirrored.Rounded.DriveFileMove, "Move", enabled = docs.isNotEmpty()) { moving = true }
        BarItem(Icons.Rounded.DriveFileRenameOutline, "Rename", enabled = docs.size == 1) { renaming = true }
        BarItem(Icons.Rounded.Delete, "Delete", tint = Pata.colors.danger, enabled = docs.isNotEmpty()) { go.trash(docs.mapTo(HashSet()) { it.id }, onDone) }
    }
    if (renaming && docs.size == 1) AskText("Rename", docs[0].title, onClose = { renaming = false }) { name ->
        go.quietly { go.graph.library.rename(docs[0].id, name) }
        onDone()
    }
    if (moving) MoveSheet(shelf, docs, onClose = { moving = false }, onDone)
}

/** Every document as a PDF of its own, handed over together. */
private fun shareSeveral(go: Go, docs: List<Doc>) = go.graph.jobs.start("Making PDF files") {
    val files = docs.mapIndexed { i, d ->
        at(i.toFloat() / docs.size, d.title)
        go.graph.exporter.pdf(d.title, d.pages, this).files[0]
    }
    go.graph.jobs.outcome.value = com.patascan.engine.Outcome("${files.size} PDF files are ready", files, "application/pdf")
}

@Composable
fun MoveSheet(shelf: Shelf, docs: List<Doc>, onClose: () -> Unit, onDone: () -> Unit) {
    val go = LocalGo.current
    var naming by remember { mutableStateOf(false) }
    val ids = docs.mapTo(HashSet()) { it.id }
    fun move(folder: Folder?) {
        go.quietly {
            go.graph.library.move(ids, folder?.id)
            go.say(if (folder == null) "Moved to the main list" else "Moved to ${folder.name}")
        }
        onClose()
        onDone()
    }
    Sheet(onClose, "Move to") {
        MenuRow(Icons.Rounded.CreateNewFolder, "New folder", tint = Pata.colors.accentText) { naming = true }
        if (docs.any { it.folder != null }) MenuRow(Icons.Rounded.Home, "Main list") { move(null) }
        for (f in shelf.folders.sortedBy { it.name.lowercase() }) {
            MenuRow(Icons.Rounded.Folder, f.name, value = "${shelf.live.count { it.folder == f.id }}") { move(f) }
        }
    }
    if (naming) AskText("New folder", hint = "Folder name", yes = "Create", onClose = { naming = false }) { name ->
        go.quietly { move(go.graph.library.createFolder(name)) }
    }
}

/** The header shown while documents are ticked. */
@Composable
fun PickedHeader(count: Int, all: Int, onAll: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier, height: Dp = 56.dp, more: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().background(Pata.colors.ground).statusBarsPadding().heightIn(min = height).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconAction(Icons.Rounded.Close, "Stop selecting", onClick = onClose)
        Label("$count selected", Modifier.weight(1f).padding(start = 4.dp), size = 18.sp, weight = FontWeight.Medium)
        more()
        TextButton(onAll) { Label(if (count == all) "Select none" else "Select all", color = Pata.colors.accentText) }
    }
}

/** Ticked documents, kept while the screen is turned or left for a moment. */
class Ticks(initial: Set<String>, choosing: Boolean = false) {
    var ids by mutableStateOf(initial)

    /** Set while choosing was asked for, even before anything is ticked. */
    var choosing by mutableStateOf(choosing)
    val active get() = choosing || ids.isNotEmpty()
    fun flip(id: String) { ids = if (id in ids) ids - id else ids + id }
    fun clear() {
        choosing = false
        ids = emptySet()
    }

    companion object {
        val Saver = androidx.compose.runtime.saveable.listSaver<Ticks, String>({ listOf(it.choosing.toString()) + it.ids }, { Ticks(it.drop(1).toSet(), it[0].toBoolean()) })
    }
}

@Composable
fun rememberTicks(): Ticks = rememberSaveable(saver = Ticks.Saver) { Ticks(emptySet()) }

@Composable
fun SpreadRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) =
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically, content = content)

@Composable
fun GapW(w: Int) = Spacer(Modifier.width(w.dp))
