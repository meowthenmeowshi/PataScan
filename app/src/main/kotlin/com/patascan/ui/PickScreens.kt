package com.patascan.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.patascan.LocalGraph
import com.patascan.data.Doc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Finds documents by name, and by the words on pages whose text was read before. */
@Composable
fun SearchScreen() {
    val go = LocalGo.current
    val library = LocalGraph.current.library
    val shelf by library.shelf.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    val word = query.trim()
    val all = shelf?.live.orEmpty()
    val byName = all.filter { it.title.contains(word, ignoreCase = true) }.sortedByDescending { it.modified }
    val byText by produceState(emptyList<Doc>(), word, all) {
        value = emptyList()
        if (word.length >= 2) {
            delay(250)
            value = withContext(Dispatchers.IO) { all.filter { it !in byName && library.textContains(it, word) } }
        }
    }
    Column(Modifier.fillMaxSize().background(Pata.colors.ground).imePadding()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconAction(Icons.AutoMirrored.Rounded.ArrowBack, "Back") { go.back() }
            SearchBox(query, { query = it }, Modifier.weight(1f), "Search documents", focus = true)
        }
        LazyColumn(Modifier.fillMaxSize().background(Pata.colors.sheet)) {
            if (word.isEmpty()) {
                item { Label("Type part of a name, or a word that is on a page. Words are found on pages you used Extract Text or To Word on.", Modifier.padding(20.dp), size = 14.sp, color = Pata.colors.soft) }
            } else {
                items(byName, key = { it.id }) { DocRow(it, picked = false, picking = false, onPick = { go.open(it.id) }, onOpen = { go.open(it.id) }, checkbox = false) }
                if (byText.isNotEmpty()) item { Label("Found on a page", Modifier.padding(start = 16.dp, top = 14.dp, bottom = 4.dp), size = 14.sp, color = Pata.colors.soft) }
                items(byText, key = { it.id }) { DocRow(it, picked = false, picking = false, onPick = { go.open(it.id) }, onOpen = { go.open(it.id) }, checkbox = false) }
                if (byName.isEmpty() && byText.isEmpty()) item { Empty(Icons.Rounded.Search, "Nothing found", "No document has “$word” in its name or in text that was read before.") }
            }
        }
    }
}

/** Asks which document a tool should work on. Merging takes several, in the order they are ticked. */
@Composable
fun PickScreen(tool: Tool) {
    val go = LocalGo.current
    val graph = LocalGraph.current
    val shelf by graph.library.shelf.collectAsStateWithLifecycle()
    val settings by graph.prefs.settings.collectAsStateWithLifecycle()
    val several = tool == Tool.MERGE
    val order = remember { mutableStateListOf<String>() }
    var query by rememberSaveable { mutableStateOf("") }
    val all = shelf?.live.orEmpty().sortedFor(settings.sort)
    val docs = all.filter { it.title.contains(query.trim(), ignoreCase = true) }

    fun use(doc: Doc) {
        go.nav.popBackStack()
        // These change the document itself. It waits underneath, so that the result is seen afterwards.
        if (tool in setOf(Tool.SIGN, Tool.WATERMARK, Tool.SMART_ERASE, Tool.ERASE_MARKS)) go.open(doc.id)
        go.use(tool, doc)
    }

    val pickers = rememberPickers { doc -> if (several) order += doc.id else use(doc) }
    Screen(
        tool.label, go::back, subtitle = if (several) "Tick the documents in the order you want" else "Choose a document",
        bottom = if (!several) null else {
            {
                Tray {
                    MainButton(if (order.size < 2) "Tick at least two" else "Merge ${order.size} documents", Modifier.fillMaxWidth(), enabled = order.size >= 2) {
                        val picked = order.mapNotNull { id -> all.firstOrNull { it.id == id } }
                        go.nav.popBackStack()
                        go.merge(picked)
                    }
                    Box(Modifier.navigationBarHeight())
                }
            }
        },
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SoftButton("Open a PDF", Modifier.weight(1f), Icons.Rounded.PictureAsPdf, onClick = pickers.files)
            SoftButton("Scan now", Modifier.weight(1f), Icons.Rounded.CameraAlt) { go.scan() }
        }
        if (all.size > 6) SearchBox(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), "Search documents")
        LazyColumn(Modifier.fillMaxSize().padding(top = 6.dp).background(Pata.colors.sheet)) {
            if (docs.isEmpty()) item {
                Empty(Icons.Rounded.Search, if (all.isEmpty()) "No documents yet" else "Nothing found", if (all.isEmpty()) "Open a PDF from the phone, or scan a page first." else "Try another word.")
            }
            items(docs, key = { it.id }) { d ->
                if (several) {
                    val at = order.indexOf(d.id)
                    Box {
                        DocRow(d, at >= 0, picking = true, onPick = { if (at >= 0) order.remove(d.id) else order += d.id }, onOpen = {}, time = d.timeFor(settings.sort))
                        if (at >= 0) Label("${at + 1}", Modifier.align(Alignment.CenterEnd).padding(end = 48.dp), size = 15.sp, color = Pata.colors.accentText)
                    }
                } else {
                    DocRow(d, picked = false, picking = false, onPick = { use(d) }, onOpen = { use(d) }, checkbox = false, time = d.timeFor(settings.sort))
                }
            }
            item { Box(Modifier.height(24.dp)) }
        }
    }
}
