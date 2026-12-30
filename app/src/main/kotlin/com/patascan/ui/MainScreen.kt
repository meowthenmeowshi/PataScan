package com.patascan.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.patascan.LocalGraph
import com.patascan.data.Doc
import com.patascan.data.Shelf
import com.patascan.data.ThemeMode
import kotlinx.coroutines.launch

enum class Tab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Rounded.Home), FILES("Files", Icons.Rounded.Description), TOOLS("Tools", Icons.Rounded.Widgets), ME("Me", Icons.Rounded.Person),
}

/** The system's own pickers for pictures and files. They need no storage permission. */
class Pickers(val images: () -> Unit, val files: () -> Unit)

@Composable
fun rememberPickers(into: String? = null, folder: String? = null, thenDoc: (suspend (Doc) -> Unit)? = null): Pickers {
    val go = LocalGo.current
    val images = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(60)) { go.importImages(it, into, folder) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { go.importFiles(it, folder, thenDoc) }
    return remember(into, folder) {
        Pickers(
            { go.safely { images.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } },
            { go.safely { files.launch(arrayOf("application/pdf", "image/*")) } },
        )
    }
}

@Composable
fun MainScreen() {
    val go = LocalGo.current
    val graph = LocalGraph.current
    val shelf by graph.library.shelf.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    val ticks = rememberTicks()
    val pickers = rememberPickers()
    val toolsList = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // Another tab goes back to Home first, as in most apps.
    BackHandler(tab != Tab.HOME) { tab = Tab.HOME }
    BackHandler(ticks.active) { ticks.clear() }

    fun start(tool: Tool) = when (tool) {
        Tool.IMPORT_IMAGES -> pickers.images()
        Tool.IMPORT_FILES -> pickers.files()
        else -> go.start(tool)
    }

    val now = shelf
    Column(Modifier.fillMaxSize().background(Pata.colors.ground)) {
        Box(Modifier.weight(1f)) {
            when {
                now == null -> Unit
                tab == Tab.HOME -> HomeTab(now, ticks, ::start, onAll = { tab = Tab.TOOLS }, onFiles = { tab = Tab.FILES })
                tab == Tab.FILES -> FilesTab(now, null, ticks, pickers)
                tab == Tab.TOOLS -> ToolsTab(toolsList, ::start)
                else -> MeTab(now)
            }
            if ((tab == Tab.HOME || tab == Tab.FILES) && !ticks.active) ScanButton(Modifier.align(Alignment.BottomEnd)) { go.scan() }
        }
        if (ticks.active && now != null) PickedBar(now, ticks.ids, ticks::clear) else {
            BottomTabs(tab) {
                ticks.clear()
                if (it == Tab.TOOLS && tab == Tab.TOOLS) scope.launch { toolsList.animateScrollToItem(0) }
                tab = it
            }
        }
    }
}

@Composable
fun ScanButton(modifier: Modifier = Modifier, onClick: () -> Unit) {
    FloatingActionButton(
        onClick, modifier.padding(22.dp).size(58.dp), shape = CircleShape, containerColor = Pata.colors.accent, contentColor = Color.White,
        elevation = FloatingActionButtonDefaults.elevation(5.dp),
    ) { Icon(Icons.Rounded.CameraAlt, "Scan", Modifier.size(27.dp)) }
}

@Composable
private fun BottomTabs(current: Tab, onPick: (Tab) -> Unit) {
    val c = Pata.colors
    Column(Modifier.fillMaxWidth().background(c.sheet)) {
        Box(Modifier.fillMaxWidth().height(0.8.dp).background(c.line))
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 5.dp)) {
            for (t in Tab.entries) {
                val on = t == current
                val tint = if (on) c.accentText else if (c.dark) Color(0xFFC4C4C7) else c.soft
                Column(
                    Modifier.weight(1f).clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Tab) { onPick(t) }
                        .semantics { selected = on }.padding(vertical = 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(t.icon, null, Modifier.size(25.dp), tint = tint)
                    Label(t.label, Modifier.padding(top = 2.dp), size = 13.sp, color = if (on) c.accentText else c.soft)
                }
            }
        }
    }
}

// ---- Home ----------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeTab(shelf: Shelf, ticks: Ticks, start: (Tool) -> Unit, onAll: () -> Unit, onFiles: () -> Unit) {
    val c = Pata.colors
    val go = LocalGo.current
    val recents = remember(shelf) { shelf.live.sortedByDescending { it.modified }.take(30) }
    var pdfTools by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        if (ticks.active) {
            PickedHeader(ticks.ids.size, recents.size, { ticks.ids = if (ticks.ids.size == recents.size) emptySet() else recents.mapTo(HashSet()) { it.id } }, ticks::clear, height = 62.dp)
        } else {
            HomeBar()
        }
        LazyColumn(Modifier.fillMaxSize().background(c.sheet)) {
            item(key = "tools") {
                Column(
                    Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(c.ground, if (c.dark) Color(0xFF262628) else c.ground))).padding(horizontal = 8.dp).padding(bottom = 10.dp),
                ) {
                    val rows = listOf(
                        listOf(Tool.SMART_SCAN to "Smart Scan", null to "PDF Tools", Tool.IMPORT_IMAGES to "Import Images", Tool.IMPORT_FILES to "Import Files"),
                        listOf(Tool.ID_CARDS to "ID Cards", Tool.EXTRACT_TEXT to "Extract Text", Tool.SCAN_CODE to "Scan Code", null to "All"),
                    )
                    for (row in rows) Row(Modifier.fillMaxWidth()) {
                        for ((tool, name) in row) {
                            when {
                                tool != null -> ToolButton(tool, name, Modifier.weight(1f), outlined = true) { start(tool) }
                                name == "All" -> ToolButton(null, name, Modifier.weight(1f), outlined = true, icon = { Icon(Icons.Rounded.Widgets, null, Modifier.size(it), tint = Color(0xFF4F9DE0)) }, onClick = onAll)
                                else -> ToolButton(null, name, Modifier.weight(1f), outlined = true, icon = { Icon(Icons.Rounded.PictureAsPdf, null, Modifier.size(it), tint = Color(0xFFE8694C)) }) { pdfTools = true }
                            }
                        }
                    }
                }
            }
            item(key = "head") {
                Column(Modifier.fillMaxWidth().background(if (c.dark) Color(0xFF262628) else c.ground)) {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)).background(c.sheet)) {
                        shelf.draft?.takeIf { it.pages.isNotEmpty() }?.let { DraftNotice(it.pages.size) }
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Label("Recents", Modifier.weight(1f), size = 19.sp, weight = FontWeight.Medium)
                            if (recents.isNotEmpty()) Row(Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onFiles).padding(8.dp, 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Label("View All", size = 14.sp, color = c.soft)
                                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(18.dp), tint = c.soft)
                            }
                        }
                    }
                }
            }
            if (recents.isEmpty()) item(key = "empty") {
                Empty(Icons.Rounded.CameraAlt, "No documents yet", "Scan a page with the camera, or bring in photos and PDF files. Everything stays on this phone.") {
                    MainButton("Scan your first page") { go.scan() }
                }
            }
            items(recents, key = { it.id }) { doc ->
                val first = doc === recents.firstOrNull()
                Column(Modifier.animateItem()) {
                    DocRow(doc, doc.id in ticks.ids, ticks.active, { ticks.flip(doc.id) }, { go.open(doc.id) })
                    if (first) {
                        // Only paler while documents are ticked, so that the rows below stay where they are.
                        val free = !ticks.active
                        Row(Modifier.fillMaxWidth().alpha(if (free) 1f else 0.35f).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            SoftButton("Share", Modifier.weight(1f), enabled = free) { go.ask = Ask(Ask.Kind.SHARE, doc, doc.pages) }
                            SoftButton("To Word", Modifier.weight(1f), Icons.Rounded.AutoAwesome, free) { go.use(Tool.TO_WORD, doc) }
                            SoftButton("View", Modifier.weight(1f), enabled = free) { go.show(PageRoute(doc.id, 0)) }
                        }
                        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp).height(0.8.dp).background(c.line))
                    }
                }
            }
            item(key = "space") { Box(Modifier.height(96.dp)) }
        }
    }

    if (pdfTools) Sheet({ pdfTools = false }, "PDF Tools", "Open a PDF or pick one of your documents") {
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 8.dp), maxItemsInEachRow = 4) {
            val tools = listOf(
                Tool.IMPORT_FILES, Tool.TO_WORD, Tool.TO_EXCEL, Tool.TO_PPT, Tool.PDF_TO_IMAGES, Tool.LONG_IMAGE, Tool.MERGE, Tool.EXTRACT_PAGES,
                Tool.REORDER, Tool.SIGN, Tool.WATERMARK, Tool.LOCK, Tool.COMPRESS, Tool.PRINT,
            )
            for (t in tools) ToolButton(t, t.label, Modifier.weight(1f)) {
                pdfTools = false
                start(t)
            }
            repeat((4 - tools.size % 4) % 4) { Box(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun HomeBar() {
    val c = Pata.colors
    val go = LocalGo.current
    val prefs = LocalGraph.current.prefs
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SearchDoor(Modifier.weight(1f)) { go.show(SearchRoute) }
        IconAction(if (c.dark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode, if (c.dark) "Switch to light mode" else "Switch to dark mode", Modifier.padding(start = 6.dp), tint = if (c.dark) Color(0xFFF0B93A) else Color(0xFF4F6FD0)) {
            prefs.change { it.copy(theme = if (c.dark) ThemeMode.LIGHT else ThemeMode.DARK) }
        }
    }
}

/** Shown when a scan was interrupted before it was saved. */
@Composable
private fun DraftNotice(pages: Int) {
    val go = LocalGo.current
    Row(
        Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Pata.colors.accent.copy(alpha = 0.15f)).padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Label("Unsaved scan", size = 15.sp, weight = FontWeight.Medium)
            Label("${pagesText(pages)} waiting to be saved", size = 13.sp, color = Pata.colors.soft)
        }
        SoftButton("Continue", onClick = go::resume)
    }
}

// ---- Tools ---------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolsTab(list: LazyListState, start: (Tool) -> Unit) {
    val c = Pata.colors
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    var aimed by remember { mutableIntStateOf(-1) }
    val shown by remember { derivedStateOf { if (!list.canScrollForward && list.canScrollBackward) maxOf(aimed, list.firstVisibleItemIndex) else list.firstVisibleItemIndex } }

    BackHandler(searching) {
        searching = false
        query = ""
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 58.dp).padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (searching) SearchBox(query, { query = it }, Modifier.weight(1f), "Search tools", focus = true) else Label("Tools", Modifier.weight(1f), size = 23.sp, weight = FontWeight.Medium)
            IconAction(if (searching) Icons.Rounded.Widgets else Icons.Rounded.Search, if (searching) "Show all tools" else "Search tools") {
                searching = !searching
                query = ""
            }
        }
        Column(Modifier.fillMaxSize().clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)).background(c.sheet)) {
            val found = remember(query) { Tool.entries.filter { it.label.contains(query.trim(), true) || it.about.contains(query.trim(), true) } }
            if (query.isBlank()) {
                val tabs = rememberScrollState()
                LaunchedEffect(shown) { tabs.animateScrollTo(tabs.maxValue * shown / (Section.entries.size - 1)) }
                Row(Modifier.fillMaxWidth().horizontalScroll(tabs).padding(horizontal = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Section.entries.forEachIndexed { i, s ->
                        val on = i == shown
                        Column(
                            Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Tab) {
                                aimed = i
                                scope.launch { list.animateScrollToItem(i) }
                            }.semantics { selected = on }.padding(horizontal = 8.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Label(s.label, size = 16.sp, color = if (on) c.accentText else c.soft)
                            Box(Modifier.padding(top = 6.dp).size(24.dp, 3.dp).clip(CircleShape).background(if (on) c.accentText else Color.Transparent))
                        }
                    }
                }
                LazyColumn(Modifier.fillMaxSize(), list) {
                    items(Section.entries.size, key = { it }) { i ->
                        val s = Section.entries[i]
                        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                            Label(s.label, Modifier.padding(start = 12.dp, top = 12.dp, bottom = 6.dp), size = 15.5.sp, weight = FontWeight.Medium)
                            ToolGrid(Tool.entries.filter { it.section == s }, start)
                        }
                    }
                    item { Box(Modifier.height(28.dp)) }
                }
            } else if (found.isEmpty()) {
                Empty(Icons.Rounded.Search, "No such tool", "Try another word, for example PDF, photo or text.")
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(found, key = { it.name }) { t ->
                        Row(Modifier.fillMaxWidth().clickable { start(t) }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(44.dp).clip(CircleShape).background(t.tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) { ToolSign(t, 23.dp) }
                            Column(Modifier.padding(start = 14.dp)) {
                                Label(t.label, size = 16.sp)
                                Label(t.about, size = 13.sp, color = c.soft)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolGrid(tools: List<Tool>, start: (Tool) -> Unit) {
    for (row in tools.chunked(4)) Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        for (t in row) ToolButton(t, t.label, Modifier.weight(1f)) { start(t) }
        repeat(4 - row.size) { Box(Modifier.weight(1f)) }
    }
}
