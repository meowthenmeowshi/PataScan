package com.patascan.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Approval
import androidx.compose.material.icons.rounded.AutoFixNormal
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.FileCopy
import androidx.compose.material.icons.rounded.FilterVintage
import androidx.compose.material.icons.rounded.FormatColorReset
import androidx.compose.material.icons.rounded.HistoryEdu
import androidx.compose.material.icons.rounded.LayersClear
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.patascan.LocalGraph
import com.patascan.data.Doc
import com.patascan.data.Page
import com.patascan.engine.Sizes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState

/** The pages of one document as a grid. Holding a page lets it be dragged to another place. */
@Composable
fun DocScreen(id: String, choosing: Boolean) {
    val go = LocalGo.current
    val graph = LocalGraph.current
    val shelf by graph.library.shelf.collectAsStateWithLifecycle()
    val now = shelf ?: return
    val doc = now.doc(id)
    if (doc == null || doc.deleted != null) {
        LaunchedEffect(Unit) { go.back() }
        return
    }
    val c = Pata.colors
    val ticks = rememberTicks()
    var picking by rememberSaveable { mutableStateOf(choosing) }
    var renaming by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var order by remember(doc.pages) { mutableStateOf(doc.pages) }
    val grid = rememberLazyGridState()
    val haptic = LocalHapticFeedback.current
    val reorder = rememberReorderableLazyGridState(grid) { from, to ->
        val a = order.indexOfFirst { it.id == from.key }
        val b = order.indexOfFirst { it.id == to.key }
        if (a >= 0 && b >= 0) order = order.toMutableList().apply { add(b, removeAt(a)) }
    }
    val pickers = rememberPickers(into = doc.id)
    val active = picking || ticks.active
    val chosen = order.filter { it.id in ticks.ids }

    fun stop() {
        picking = false
        ticks.clear()
    }
    BackHandler(active && !choosing) { stop() }

    val size by produceState(0L, doc) { value = withContext(Dispatchers.IO) { doc.pages.sumOf { graph.library.picture(it).length() } } }

    Column(Modifier.fillMaxSize().background(c.ground)) {
        if (active) {
            PickedHeader(ticks.ids.size, order.size, { ticks.ids = if (ticks.ids.size == order.size) emptySet() else order.mapTo(HashSet()) { it.id } }, { if (choosing) go.back() else stop() })
        }
        Screen(
            doc.title, go::back, Modifier.weight(1f),
            subtitle = "${pagesText(doc.pages.size)} · ${Sizes.text(size)}", onTitle = { renaming = true }, showBar = !active,
            actions = {
                IconAction(Icons.Rounded.Checklist, "Select pages") { picking = true }
                IconAction(Icons.Rounded.Share, "Share", size = 22.dp) { go.ask = Ask(Ask.Kind.SHARE, doc, doc.pages) }
            },
            bottom = {
                if (active) BottomBar {
                    BarItem(Icons.Rounded.Share, "Share", enabled = chosen.isNotEmpty()) { go.ask = Ask(Ask.Kind.SHARE, doc, chosen) }
                    BarItem(Icons.Rounded.FileCopy, "Extract", enabled = chosen.isNotEmpty()) { go.extract(doc, chosen) }
                    BarItem(Icons.Rounded.RotateRight, "Rotate", enabled = chosen.isNotEmpty()) {
                        go.graph.jobs.start("Turning the pages") {
                            chosen.forEachIndexed { i, p ->
                                at(i.toFloat() / chosen.size)
                                graph.studio.turn(p)
                            }
                        }
                    }
                    BarItem(Icons.Rounded.Delete, "Delete", enabled = chosen.isNotEmpty(), tint = c.danger) { deleting = true }
                } else BottomBar {
                    BarItem(Icons.Rounded.AddAPhoto, "Add") { adding = true }
                    BarItem(Icons.Rounded.Visibility, "View") { go.show(PageRoute(doc.id, 0)) }
                    BarItem(Icons.AutoMirrored.Rounded.Notes, "Text") { go.use(Tool.EXTRACT_TEXT, doc) }
                    BarItem(Icons.Rounded.HistoryEdu, "Sign") { go.use(Tool.SIGN, doc) }
                    BarItem(Icons.Rounded.MoreHoriz, "More") { more = true }
                }
            },
        ) {
            LazyVerticalGrid(
                GridCells.Adaptive(150.dp), Modifier.fillMaxSize(), grid, contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(order, key = { it.id }) { page ->
                    ReorderableItem(reorder, key = page.id) { dragging ->
                        val lift by animateDpAsState(if (dragging) 10.dp else 0.dp, label = "lift")
                        val index = order.indexOf(page)
                        val ticked = page.id in ticks.ids
                        Column(
                            Modifier.shadow(lift, RoundedCornerShape(8.dp)).clip(RoundedCornerShape(8.dp)).background(c.sheet)
                                .border(if (ticked) 2.dp else 0.dp, if (ticked) c.accent else Color.Transparent, RoundedCornerShape(8.dp))
                                .longPressDraggableHandle(
                                    onDragStarted = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                                    onDragStopped = {
                                        val ids = order.map { it.id }
                                        go.quietly { graph.library.changeDoc(doc.id) { d -> d.copy(pages = d.pages.sortedBy { p -> ids.indexOf(p.id).let { if (it < 0) Int.MAX_VALUE else it } }) } }
                                    },
                                )
                                .clickable(role = Role.Button, onClickLabel = if (active) "Select" else "Open") { if (active) ticks.flip(page.id) else go.show(PageRoute(doc.id, index)) },
                        ) {
                            Box {
                                Thumb(page, Modifier.fillMaxWidth().aspectRatio(0.75f).padding(8.dp), ContentScale.Fit)
                                if (active) CheckMark(ticked, Modifier.align(Alignment.TopEnd).padding(10.dp))
                            }
                            Label("${index + 1}", Modifier.align(Alignment.CenterHorizontally).padding(bottom = 7.dp), size = 13.sp, color = c.soft)
                        }
                    }
                }
                if (!active) item(key = "add") {
                    Column(
                        Modifier.clip(RoundedCornerShape(8.dp)).border(1.dp, c.line, RoundedCornerShape(8.dp)).clickable(role = Role.Button) { adding = true }.fillMaxWidth().aspectRatio(0.67f),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(Icons.Rounded.AddAPhoto, null, Modifier.size(30.dp), tint = c.accentText)
                        Label("Add pages", Modifier.padding(top = 8.dp), size = 14.sp, color = c.soft)
                    }
                }
            }
        }
    }

    if (renaming) AskText("Rename", doc.title, onClose = { renaming = false }) { go.quietly { graph.library.rename(doc.id, it) } }
    if (adding) Sheet({ adding = false }, "Add pages") {
        MenuRow(Icons.Rounded.CameraAlt, "Scan with the camera") {
            adding = false
            go.scan(into = doc.id)
        }
        MenuRow(Icons.Rounded.AddPhotoAlternate, "Pictures from the phone") {
            adding = false
            pickers.images()
        }
    }
    if (moving) MoveSheet(now, listOf(doc), { moving = false }) {}
    if (deleting) {
        val all = chosen.size == order.size
        Confirm(
            if (all) "Delete the whole document?" else if (chosen.size == 1) "Delete this page?" else "Delete ${chosen.size} pages?",
            if (all) "It moves to Recently deleted, where you can bring it back." else "Deleted pages cannot be brought back.", "Delete", danger = true, onClose = { deleting = false },
        ) {
            val ids = chosen.mapTo(HashSet()) { it.id }
            stop()
            if (all) go.trash(setOf(doc.id)) else go.quietly { graph.library.deletePages(doc.id, ids) }
        }
    }
    if (more) MoreSheet(doc, onClose = { more = false }, onRename = { renaming = true }, onMove = { moving = true })
}

@Composable
private fun MoreSheet(doc: Doc, onClose: () -> Unit, onRename: () -> Unit, onMove: () -> Unit) {
    val go = LocalGo.current
    Sheet(onClose, doc.title) {
        val tools = listOf(
            Tool.TO_WORD, Tool.TO_EXCEL, Tool.TO_PPT, Tool.EXTRACT_TEXT, Tool.PDF_TO_IMAGES, Tool.LONG_IMAGE, Tool.WATERMARK, Tool.SMART_ERASE,
            Tool.ERASE_MARKS, Tool.LOCK, Tool.COMPRESS, Tool.PRINT,
        )
        Column(Modifier.padding(horizontal = 8.dp)) {
            for (row in tools.chunked(4)) Row(Modifier.fillMaxWidth()) {
                for (t in row) ToolButton(t, t.label, Modifier.weight(1f)) {
                    onClose()
                    go.use(t, doc)
                }
            }
        }
        MenuRow(Icons.Rounded.DriveFileRenameOutline, "Rename") {
            onClose()
            onRename()
        }
        MenuRow(Icons.AutoMirrored.Rounded.DriveFileMove, "Move to a folder") {
            onClose()
            onMove()
        }
        MenuRow(Icons.Rounded.ContentCopy, "Make a copy") {
            onClose()
            go.graph.jobs.start("Copying the document") {
                val copies = doc.pages.mapIndexed { i, p ->
                    at(i.toFloat() / doc.pages.size)
                    go.graph.library.duplicate(p)
                }
                go.graph.library.createDoc("${doc.title} copy", copies, doc.folder, doc.pdf)
                go.say("Copy made")
            }
        }
        MenuRow(Icons.Rounded.Delete, "Delete", tint = Pata.colors.danger) {
            onClose()
            go.trash(setOf(doc.id))
        }
    }
}

// ---- one page at a time --------------------------------------------------------------------

/** When a tool that works on a single page was [asked] for, the page for it is chosen here. */
@Composable
fun PageScreen(docId: String, start: Int, asked: Tool? = null) {
    val go = LocalGo.current
    val graph = LocalGraph.current
    val shelf by graph.library.shelf.collectAsStateWithLifecycle()
    val doc = shelf?.doc(docId)
    if (shelf == null) return
    if (doc == null || doc.deleted != null || doc.pages.isEmpty()) {
        LaunchedEffect(Unit) { go.back() }
        return
    }
    val pager = rememberPagerState(start.coerceIn(0, doc.pages.lastIndex)) { doc.pages.size }
    val page = doc.pages[pager.currentPage.coerceIn(0, doc.pages.lastIndex)]
    var deleting by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    // Coming back from the tool, this is an ordinary page again and shows the result.
    var used by rememberSaveable { mutableStateOf(false) }
    val tool = remember { asked.takeUnless { used } }
    var zoomed by remember { mutableStateOf(false) }

    Screen(
        doc.title, go::back, subtitle = "Page ${pager.currentPage + 1} of ${doc.pages.size}",
        actions = { IconAction(Icons.Rounded.Share, "Share this page", size = 22.dp) { go.ask = Ask(Ask.Kind.SHARE, doc, listOf(page)) } },
        bottom = {
            if (tool != null) BottomBar {
                Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Label("Swipe to the page you want", size = 14.sp, color = Pata.colors.soft)
                    MainButton("${tool.label} on this page", Modifier.fillMaxWidth().padding(top = 8.dp), icon = tool.icon) {
                        used = true
                        go.use(tool, doc, listOf(page))
                    }
                }
            } else BottomBar {
                LongBar { each ->
                    BarItem(Icons.Rounded.Crop, "Crop", each) { go.show(EditRoute(page.id, 0)) }
                    BarItem(Icons.Rounded.FilterVintage, "Filter", each) { go.show(EditRoute(page.id, 1)) }
                    BarItem(Icons.Rounded.RotateRight, "Rotate", each) { go.graph.jobs.start("Turning the page") { graph.studio.turn(page) } }
                    BarItem(Icons.AutoMirrored.Rounded.Notes, "Text", each) { go.show(TextRoute(doc.id, page.id)) }
                    BarItem(Icons.Rounded.HistoryEdu, "Sign", each) { go.show(SignRoute(page.id)) }
                    BarItem(Icons.Rounded.AutoFixNormal, "Erase", each) { go.show(EraseRoute(page.id)) }
                    BarItem(Icons.Rounded.FormatColorReset, "Marks", each) { go.show(InkRoute(page.id)) }
                    BarItem(Icons.Rounded.Approval, "Watermark", each) { go.show(WatermarkRoute(doc.id, page.id)) }
                    if (page.marked) BarItem(Icons.Rounded.LayersClear, "Undo marks", each) { clearing = true }
                    BarItem(Icons.Rounded.Delete, "Delete", each, tint = Pata.colors.danger) { deleting = true }
                }
            }
        },
    ) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { doc.pages.getOrNull(it)?.id ?: it }, userScrollEnabled = !zoomed, beyondViewportPageCount = 1) { i ->
            doc.pages.getOrNull(i)?.let { p -> ZoomPicture(p, Modifier.fillMaxSize().padding(10.dp)) { if (i == pager.currentPage) zoomed = it } }
        }
    }
    if (clearing) Confirm(
        "Go back to the clean page?", "Signatures, text, watermarks and erased spots on this page are removed.", "Remove marks", danger = true, onClose = { clearing = false },
    ) { graph.jobs.start("Restoring the page") { graph.studio.remake(page) } }
    if (deleting) Confirm(
        if (doc.pages.size == 1) "Delete this document?" else "Delete this page?",
        if (doc.pages.size == 1) "It moves to Recently deleted, where you can bring it back." else "Deleted pages cannot be brought back.",
        "Delete", danger = true, onClose = { deleting = false },
    ) {
        if (doc.pages.size == 1) go.trash(setOf(doc.id)) else go.quietly { graph.library.deletePages(doc.id, setOf(page.id)) }
    }
}

/** A page that can be pinched and dragged. A sharper picture is loaded when it is enlarged. */
@Composable
fun ZoomPicture(page: Page, modifier: Modifier = Modifier, onZoomed: (Boolean) -> Unit = {}) {
    val library = LocalGraph.current.library
    var scale by remember(page.id) { mutableFloatStateOf(1f) }
    var offset by remember(page.id) { mutableStateOf(Offset.Zero) }
    var area by remember { mutableStateOf(IntSize.Zero) }

    fun place(s: Float, o: Offset) {
        scale = s.coerceIn(1f, 6f)
        val mx = area.width * (scale - 1) / 2
        val my = area.height * (scale - 1) / 2
        offset = Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my))
        onZoomed(scale > 1.01f)
    }

    Box(
        modifier.clipToBounds().onSizeChanged { area = it }
            .pointerInput(page.id) {
                detectTapGestures(onDoubleTap = { p ->
                    if (scale > 1.01f) place(1f, Offset.Zero)
                    else place(2.6f, (Offset(area.width / 2f, area.height / 2f) - p) * 1.6f)
                })
            }
            .pointerInput(page.id) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val e = awaitPointerEvent()
                        val fingers = e.changes.count { it.pressed }
                        if (fingers > 1 || scale > 1.01f) {
                            val z = e.calculateZoom()
                            val centre = e.calculateCentroid() - Offset(area.width / 2f, area.height / 2f)
                            val s = (scale * z).coerceIn(1f, 6f)
                            val moved = if (centre.x.isFinite()) (offset - centre) * (s / scale) + centre else offset
                            place(s, moved + e.calculatePan())
                            e.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (e.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (page.ready) {
            Picture(
                library.picture(page), page.rev, if (scale > 1.7f) 3600 else 1700,
                Modifier.fillMaxSize().graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
                label = "Page",
            )
        } else {
            Spinner(size = 36.dp)
        }
    }
}
