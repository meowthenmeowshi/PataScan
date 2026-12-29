package com.patascan.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.FolderSpecial
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.patascan.LocalGraph
import com.patascan.data.Shelf
import com.patascan.data.SortBy
import com.patascan.engine.Sizes

/** What the list is narrowed down to. */
private enum class Show(val label: String) { ALL("All"), SIGNED("Signed Documents"), PDF("From PDF files") }

/** The id used for the list of signed documents, which is not a real folder. */
const val SIGNED = "signed"

@Composable
fun FilesTab(shelf: Shelf, folder: String?, ticks: Ticks, pickers: Pickers) {
    val c = Pata.colors
    val go = LocalGo.current
    val graph = LocalGraph.current
    val settings by graph.prefs.settings.collectAsStateWithLifecycle()
    var show by rememberSaveable { mutableStateOf(Show.ALL) }
    var menu by remember { mutableStateOf(false) }
    var sorting by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }

    val everything = when (folder) {
        null -> shelf.live
        SIGNED -> shelf.live.filter { it.signed }
        else -> shelf.live.filter { it.folder == folder }
    }
    val docs = when {
        folder != null -> everything
        show == Show.SIGNED -> everything.filter { it.signed }
        show == Show.PDF -> everything.filter { it.pdf }
        // Documents in a folder are found inside that folder.
        else -> everything.filter { d -> shelf.folders.none { it.id == d.folder } }
    }.sortedFor(settings.sort)
    val folders = if (folder == null && show == Show.ALL) shelf.folders.sortedBy { it.name.lowercase() } else emptyList()
    val active = ticks.active
    BackHandler(active) { ticks.clear() }

    Column(Modifier.fillMaxSize()) {
        if (active) {
            PickedHeader(ticks.ids.size, docs.size, { ticks.ids = if (ticks.ids.size == docs.size) emptySet() else docs.mapTo(HashSet()) { it.id } }, ticks::clear)
        } else if (folder == null) {
            val bytes by graph.library.storedBytes.collectAsStateWithLifecycle()
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(0.46f).clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = "Manage documents") { go.show(ManageRoute) }.padding(end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(34.dp).clip(CircleShape).background(c.accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.PhoneAndroid, null, Modifier.size(20.dp), tint = c.accentText)
                    }
                    Column(Modifier.padding(start = 9.dp)) {
                        Label(Sizes.text(bytes), size = 15.sp, weight = FontWeight.Medium, lines = 1)
                        Label("saved on phone", size = 11.5.sp, color = c.soft, lines = 1, fit = true)
                    }
                }
                SearchDoor(Modifier.weight(0.54f)) { go.show(SearchRoute) }
            }
        }
        // These stay, only paler, while documents are ticked: the list must not jump away under the finger.
        if (folder == null) Row(Modifier.fillMaxWidth().alpha(if (active) 0.35f else 1f).padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BigDoor(Icons.AutoMirrored.Rounded.DriveFileMove, "Import Files", Color(0xFF4F7DF0), !active, pickers.files)
            BigDoor(Icons.Rounded.Image, "Import Images", Color(0xFF45B394), !active, pickers.images)
            BigDoor(Icons.Rounded.CreateNewFolder, "Create Folder", Color(0xFF4F7DF0), !active) { naming = true }
        }

        LazyVerticalGrid(
            if (settings.grid) GridCells.Adaptive(150.dp) else GridCells.Fixed(1),
            Modifier.fillMaxSize().background(c.sheet),
            contentPadding = PaddingValues(start = if (settings.grid) 10.dp else 0.dp, end = if (settings.grid) 10.dp else 0.dp, bottom = 96.dp),
        ) {
            item(key = "bar", span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.fillMaxWidth().padding(start = if (settings.grid) 6.dp else 16.dp, end = 4.dp, top = 6.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = folder == null, onClickLabel = "Show other documents") { menu = true }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Label(if (folder == null) show.label else "Documents", size = 17.5.sp, weight = FontWeight.Medium, lines = 1)
                        Label("(${if (folder == null && show == Show.ALL) everything.size else docs.size})", Modifier.padding(start = 6.dp), size = 17.sp, color = c.soft)
                        if (folder == null) Icon(Icons.Rounded.ArrowDropDown, null, tint = c.text)
                    }
                    Box(Modifier.weight(1f))
                    IconAction(Icons.AutoMirrored.Rounded.Sort, "Sort", Modifier.size(42.dp), size = 22.dp) { sorting = true }
                    IconAction(if (settings.grid) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView, if (settings.grid) "Show as list" else "Show as grid", Modifier.size(42.dp), size = 21.dp) {
                        graph.prefs.change { it.copy(grid = !it.grid) }
                    }
                    IconAction(Icons.Rounded.Checklist, "Select documents", Modifier.size(42.dp), size = 22.dp, enabled = docs.isNotEmpty()) { if (active) ticks.clear() else ticks.choosing = true }
                }
            }
            if (folder == null && show == Show.ALL) item(key = SIGNED, span = { GridItemSpan(maxLineSpan) }) {
                FolderRow("Signed Documents", "${shelf.live.count { it.signed }}", Icons.Rounded.FolderSpecial, strong = true) { go.show(FolderRoute(SIGNED)) }
            }
            items(folders, key = { "f${it.id}" }, span = { GridItemSpan(maxLineSpan) }) { f ->
                FolderRow(f.name, "${shelf.live.count { it.folder == f.id }}") { go.show(FolderRoute(f.id)) }
            }
            if (docs.isEmpty()) item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                Empty(
                    Icons.Rounded.InsertDriveFile,
                    if (folder == SIGNED || show == Show.SIGNED) "Nothing signed yet" else if (folder != null) "This folder is empty" else "No documents here",
                    when {
                        folder == SIGNED || show == Show.SIGNED -> "Documents you sign appear here by themselves."
                        folder != null -> "Tick documents in the Files tab and choose Move to put them here."
                        else -> "Scan a page or import a file to begin."
                    },
                )
            }
            items(docs, key = { it.id }) { d ->
                if (settings.grid) DocTile(d, d.id in ticks.ids, active, { ticks.flip(d.id) }, { go.open(d.id) }, Modifier.animateItem(), time = d.timeFor(settings.sort))
                else DocRow(d, d.id in ticks.ids, active, { ticks.flip(d.id) }, { go.open(d.id) }, Modifier.animateItem(), time = d.timeFor(settings.sort))
            }
        }
    }

    if (menu) Choose("Show", Show.entries, show, { it.label }, onClose = { menu = false }) { show = it }
    if (sorting) Choose("Sort by", SortBy.entries, settings.sort, { it.label }, onClose = { sorting = false }) { by -> graph.prefs.change { it.copy(sort = by) } }
    if (naming) AskText("New folder", hint = "Folder name", yes = "Create", onClose = { naming = false }) { go.quietly { graph.library.createFolder(it) } }
}

@Composable
private fun RowScope.BigDoor(icon: ImageVector, label: String, tint: Color, enabled: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(Pata.colors.sheet).clickable(enabled, role = Role.Button, onClick = onClick).heightIn(min = 82.dp).padding(horizontal = 4.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(32.dp), tint = tint)
        Label(label, Modifier.padding(top = 6.dp), size = 13.5.sp, lines = 1, fit = true)
    }
}

/** One folder on a screen of its own. */
@Composable
fun FolderScreen(id: String) {
    val go = LocalGo.current
    val graph = LocalGraph.current
    val shelf by graph.library.shelf.collectAsStateWithLifecycle()
    val now = shelf ?: return
    val folder = now.folders.firstOrNull { it.id == id }
    if (folder == null && id != SIGNED) return
    val ticks = rememberTicks()
    val pickers = rememberPickers(folder = folder?.id)
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(Pata.colors.ground)) {
        Box(Modifier.weight(1f)) {
            Column {
                if (!ticks.active) Row(Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconAction(Icons.AutoMirrored.Rounded.ArrowBack, "Back") { go.back() }
                    Label(folder?.name ?: "Signed Documents", Modifier.weight(1f).padding(start = 4.dp), size = 19.sp, weight = FontWeight.Medium, lines = 1)
                    if (folder != null) {
                        IconAction(Icons.Rounded.DriveFileRenameOutline, "Rename folder", size = 22.dp) { renaming = true }
                        IconAction(Icons.Rounded.Delete, "Delete folder", size = 22.dp) { deleting = true }
                    }
                }
                FilesTab(now, id, ticks, pickers)
            }
            if (folder != null && !ticks.active) ScanButton(Modifier.align(Alignment.BottomEnd)) { go.scan(folder = folder.id) }
        }
        if (ticks.active) PickedBar(now, ticks.ids, ticks::clear)
    }
    if (renaming && folder != null) AskText("Rename folder", folder.name, onClose = { renaming = false }) { go.quietly { graph.library.renameFolder(id, it) } }
    if (deleting && folder != null) Confirm("Delete this folder?", "The documents in it are kept and move back to the main list.", "Delete folder", danger = true, onClose = { deleting = false }) {
        go.quietly {
            graph.library.deleteFolder(id)
            go.back()
        }
    }
}
