package com.patascan.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FilterVintage
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import com.patascan.LocalGraph
import com.patascan.data.ScanMode
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** Pages that were just captured, before they are saved as a document. */
@Composable
fun ReviewScreen() {
    val go = LocalGo.current
    val graph = LocalGraph.current
    val shelf by graph.library.shelf.collectAsStateWithLifecycle()
    val settings by graph.prefs.settings.collectAsStateWithLifecycle()
    val draft = shelf?.draft
    if (shelf == null) return
    if (draft == null || draft.pages.isEmpty()) {
        // The last page was deleted, or the scan has just been saved.
        LaunchedEffect(Unit) { if (go.nav.currentDestination?.hasRoute<ReviewRoute>() == true) go.home() }
        return
    }
    val c = Pata.colors
    val scope = rememberCoroutineScope()
    var order by remember(draft.pages) { mutableStateOf(draft.pages) }
    val pager = rememberPagerState { order.size }
    val at = pager.currentPage.coerceIn(0, order.lastIndex)
    val page = order[at]
    val strip = rememberLazyListState()
    var renaming by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val reorder = rememberReorderableLazyListState(strip) { from, to ->
        val a = order.indexOfFirst { it.id == from.key }
        val b = order.indexOfFirst { it.id == to.key }
        if (a >= 0 && b >= 0) order = order.toMutableList().apply { add(b, removeAt(a)) }
    }
    val target = shelf?.doc(draft.into)
    BackHandler { leaving = true }

    fun save() = graph.jobs.start(if (draft.mode == ScanMode.ID_CARD) "Placing the card on a page" else "Saving") {
        graph.studio.settled { done, all -> if (done < all) at(done.toFloat() / all, "Page ${done + 1} of $all") }
        val doc = graph.studio.saveDraft() ?: return@start
        go.home()
        go.open(doc.id)
        if (draft.mode == ScanMode.TEXT) go.show(TextRoute(doc.id))
    }

    Screen(
        target?.title ?: draft.title, { leaving = true }, closeIcon = true, subtitle = if (target != null) "Adding ${pagesText(order.size)}" else "Page ${at + 1} of ${order.size}",
        onTitle = if (target == null) ({ renaming = true }) else null,
        actions = {
            MainButton(if (draft.mode == ScanMode.TEXT) "Read text" else "Save", Modifier.padding(end = 12.dp), Icons.Rounded.Check, onClick = ::save)
        },
        bottom = {
            BottomBar {
                BarItem(Icons.Rounded.Replay, "Retake") { go.show(CameraRoute(draft.mode.name, draft.into, draft.folder, replace = page.id)) }
                BarItem(Icons.Rounded.Crop, "Crop", enabled = page.ready) { go.show(EditRoute(page.id, 0)) }
                BarItem(Icons.Rounded.FilterVintage, "Filter", enabled = page.ready) { go.show(EditRoute(page.id, 1)) }
                BarItem(Icons.Rounded.RotateRight, "Rotate", enabled = page.ready) { graph.jobs.start("Turning the page") { graph.studio.turn(page) } }
                BarItem(Icons.Rounded.Delete, "Delete", tint = c.danger) { deleting = true }
            }
        },
    ) {
        if (draft.mode == ScanMode.ID_CARD) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Label("On one A4 page:", size = 14.sp, color = c.soft)
            Chip("Real size", !settings.wideCards) { graph.prefs.change { it.copy(wideCards = false) } }
            Chip("Large", settings.wideCards) { graph.prefs.change { it.copy(wideCards = true) } }
        }
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), key = { order.getOrNull(it)?.id ?: it }) { i ->
            order.getOrNull(i)?.let { ZoomPicture(it, Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 10.dp)) }
        }
        LazyRow(Modifier.fillMaxWidth().padding(vertical = 8.dp), strip, PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(order, key = { it.id }) { p ->
                ReorderableItem(reorder, key = p.id) {
                    val i = order.indexOf(p)
                    Box(
                        Modifier.size(52.dp, 68.dp).clip(RoundedCornerShape(6.dp)).border(if (i == at) 2.dp else 1.dp, if (i == at) c.accent else c.line, RoundedCornerShape(6.dp))
                            .longPressDraggableHandle(onDragStopped = {
                                val ids = order.map { it.id }
                                go.quietly { graph.library.edit { s -> s.copy(draft = s.draft?.let { d -> d.copy(pages = d.pages.sortedBy { x -> ids.indexOf(x.id).let { n -> if (n < 0) Int.MAX_VALUE else n } }) }) } }
                            })
                            .clickable(role = Role.Tab) { scope.launch { pager.animateScrollToPage(i) } },
                    ) {
                        Thumb(p, Modifier.fillMaxSize())
                        Box(Modifier.align(Alignment.BottomEnd).background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(topStart = 5.dp)).padding(horizontal = 5.dp, vertical = 1.dp)) {
                            Label("${i + 1}", size = 11.sp, color = Color.White)
                        }
                    }
                }
            }
            item(key = "add") {
                Box(
                    Modifier.size(52.dp, 68.dp).clip(RoundedCornerShape(6.dp)).background(c.raised).clickable(role = Role.Button, onClickLabel = "Scan another page") { go.show(CameraRoute(draft.mode.name, draft.into, draft.folder)) },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Add, "Add a page", tint = c.accentText) }
            }
        }
    }

    if (renaming) AskText("Name of the document", draft.title, onClose = { renaming = false }) { name -> go.quietly { graph.library.edit { s -> s.copy(draft = s.draft?.copy(title = name)) } } }
    if (deleting) Confirm("Delete this page?", "The photo is removed from this scan.", "Delete", danger = true, onClose = { deleting = false }) {
        go.quietly {
            graph.library.edit { s -> s.copy(draft = s.draft?.let { d -> d.copy(pages = d.pages.filterNot { it.id == page.id }) }) }
            graph.library.dropFiles(listOf(page.id))
        }
    }
    if (leaving) Confirm(
        "Save this scan?", "It has ${pagesText(order.size)} that you have not saved yet.", "Save", no = "Discard",
        onNo = {
            go.quietly {
                graph.library.discardDraft()
                go.home()
            }
        },
        onClose = { leaving = false }, onYes = ::save,
    )
}
