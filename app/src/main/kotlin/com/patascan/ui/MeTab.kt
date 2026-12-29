package com.patascan.ui

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.AutoDelete
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.FilterVintage
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.InsertPageBreak
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.MailOutline
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.SettingsBackupRestore
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.patascan.BuildConfig
import com.patascan.LocalGraph
import com.patascan.R
import com.patascan.core.export.Paper
import com.patascan.core.imaging.ScanFilter
import com.patascan.data.Library
import com.patascan.data.ReadLanguage
import com.patascan.data.Shelf
import com.patascan.data.ThemeMode
import com.patascan.engine.Sizes
import com.patascan.engine.UserError
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MeTab(shelf: Shelf) {
    val c = Pata.colors
    val go = LocalGo.current
    val graph = LocalGraph.current
    val settings by graph.prefs.settings.collectAsStateWithLifecycle()
    var themes by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.logo), null, Modifier.size(58.dp))
            Column(Modifier.padding(start = 14.dp)) {
                Label("PataScan", size = 22.sp, weight = FontWeight.Medium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.WifiOff, null, Modifier.size(14.dp), tint = c.accentText)
                    Label("Works fully offline", Modifier.padding(start = 5.dp), size = 13.5.sp, color = c.accentText)
                }
            }
        }
        StoredCard(shelf)
        Card {
            MenuRow(Icons.Rounded.Palette, "Appearance", value = settings.theme.label, arrow = true) { themes = true }
            MenuRow(Icons.Rounded.DocumentScanner, "Scan", arrow = true) { go.show(ScanSettingsRoute) }
            MenuRow(Icons.Rounded.Inventory2, "Manage Documents", arrow = true) { go.show(ManageRoute) }
        }
        Card {
            MenuRow(Icons.Rounded.WorkspacePremium, "Credits", arrow = true) { go.show(CreditsRoute) }
            MenuRow(Icons.AutoMirrored.Rounded.HelpOutline, "Help", arrow = true) { go.show(HelpRoute) }
            MenuRow(Icons.Rounded.Info, "About", arrow = true) { go.show(AboutRoute) }
        }
        Box(Modifier.height(8.dp))
    }
    if (themes) Choose("Appearance", ThemeMode.entries, settings.theme, { it.label }, onClose = { themes = false }) { t -> graph.prefs.change { it.copy(theme = t) } }
}

/** How much is kept on the phone. Only what is there, never a limit. */
@Composable
private fun StoredCard(shelf: Shelf) {
    val bytes by LocalGraph.current.library.storedBytes.collectAsStateWithLifecycle()
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Pata.colors.sheet).padding(vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Figure("${shelf.live.size}", if (shelf.live.size == 1) "Document" else "Documents")
        val pages = shelf.live.sumOf { it.pages.size }
        Figure("$pages", if (pages == 1) "Page" else "Pages")
        Figure(Sizes.text(bytes), "Saved on phone")
    }
}

@Composable
private fun RowScope.Figure(value: String, label: String) = Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
    Label(value, size = 19.sp, weight = FontWeight.Medium, color = Pata.colors.accentText, lines = 1, fit = true)
    Label(label, Modifier.padding(horizontal = 4.dp).padding(top = 2.dp), size = 13.sp, color = Pata.colors.soft, lines = 1, fit = true)
}

// ---- Credits -------------------------------------------------------------------------------

@Composable
fun CreditsScreen() {
    val c = Pata.colors
    val go = LocalGo.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val contact = stringResource(R.string.credits_contact)
    Screen("Credits", go::back) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.sheet).padding(horizontal = 20.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Image(
                    painterResource(R.drawable.credit_photo), stringResource(R.string.credits_name),
                    Modifier.size(172.dp, 218.dp).clip(RoundedCornerShape(16.dp)).border(2.dp, c.accent, RoundedCornerShape(16.dp)),
                    contentScale = ContentScale.Crop,
                )
                Label(stringResource(R.string.credits_heading), Modifier.padding(top = 26.dp), size = 15.sp, color = c.soft, align = TextAlign.Center)
                Label(stringResource(R.string.credits_name), Modifier.padding(top = 6.dp), size = 22.sp, weight = FontWeight.SemiBold, align = TextAlign.Center)
                if (contact.isNotBlank()) {
                    Label("Contact: $contact", Modifier.padding(top = 12.dp), size = 15.sp, color = c.accentText, align = TextAlign.Center)
                    Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        SoftButton("Send email", icon = Icons.Rounded.MailOutline) {
                            runCatching { go.activity.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$contact"))) }
                                .onFailure { go.say("There is no email app on this phone") }
                        }
                        SoftButton("Copy address") {
                            scope.launch {
                                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Email", contact)))
                                go.say("Address copied")
                            }
                        }
                    }
                }
            }
            Image(painterResource(R.drawable.logo), null, Modifier.padding(top = 28.dp).size(44.dp))
            Label("PataScan ${BuildConfig.VERSION_NAME}", Modifier.padding(top = 8.dp, bottom = 16.dp), size = 13.sp, color = c.soft)
        }
    }
}

// ---- About and Help ------------------------------------------------------------------------

@Composable
fun AboutScreen() {
    val go = LocalGo.current
    val c = Pata.colors
    Screen("About", go::back) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Image(painterResource(R.drawable.logo), null, Modifier.size(84.dp))
                Label("PataScan", Modifier.padding(top = 12.dp), size = 22.sp, weight = FontWeight.Medium)
                Label("Version ${BuildConfig.VERSION_NAME}", size = 14.sp, color = c.soft)
            }
            Card(Modifier.padding(0.dp)) {
                MenuRow(Icons.Rounded.VerifiedUser, "Your scans stay on this phone", detail = "PataScan has no permission to use the internet. Nothing is sent to Google Drive or anywhere else.", tint = c.text, onClick = null)
                MenuRow(Icons.Rounded.WifiOff, "Every tool works offline", detail = "Scanning, reading Bangla and English text, and making PDF, Word, Excel and PowerPoint files all happen on the phone.", onClick = null)
            }
            Card {
                Label("Open source software used", Modifier.padding(start = 20.dp, top = 14.dp, bottom = 4.dp), size = 15.sp, weight = FontWeight.Medium)
                for ((name, licence) in listOf(
                    "Tesseract OCR and its Bangla and English data" to "Apache License 2.0",
                    "Tesseract4Android" to "Apache License 2.0",
                    "Leptonica" to "BSD 2-Clause License",
                    "ZXing" to "Apache License 2.0",
                    "Jetpack Compose and CameraX" to "Apache License 2.0",
                    "Kotlin and its libraries" to "Apache License 2.0",
                    "Reorderable by Calvin Liang" to "Apache License 2.0",
                )) MenuRow(null, name, detail = licence, onClick = null)
                Box(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
fun HelpScreen() {
    val go = LocalGo.current
    val c = Pata.colors
    val answers = listOf(
        "How do I scan a page?" to "Press the round camera button and point the phone at the page. When the green outline fits the paper, hold still and the photo is taken by itself, or press the shutter. Take as many pages as you like, then press Next and Save.",
        "The outline does not fit. What now?" to "Take the photo anyway. On the next screen press Crop and drag the corners. Dark tables under white paper work best.",
        "How do I make a PDF?" to "Open a document and press Share. Choose PDF, then share it or save it to the phone. Saved files are in Download, in the folder PataScan. Pictures are in the gallery.",
        "How do I turn a page into text?" to "Open the document, press More and choose Extract Text. Bangla and English are read together. For Word or Excel choose To Word or To Excel. Printed text is read well; handwriting is not.",
        "How do I sign a document?" to "Open the page, press Sign and draw your name with a finger. Drag the signature into place. Signed documents are also listed under Signed Documents in the Files tab.",
        "Where are my scans kept?" to "Only on this phone, inside PataScan. If you remove the app, the scans go with it, so make a backup first: Me, Manage Documents, Back up.",
        "How do I move everything to another phone?" to "Make a backup, copy the file to the new phone by cable or memory card, install PataScan there and choose Restore from a backup.",
        "I deleted something by mistake." to "Open Me, Manage Documents, Recently deleted. Documents stay there for ${Library.TRASH_DAYS} days.",
    )
    Screen("Help", go::back) {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(answers) { (q, a) ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.sheet).padding(16.dp)) {
                    Label(q, size = 16.sp, weight = FontWeight.Medium)
                    Label(a, Modifier.padding(top = 6.dp), size = 14.5.sp, color = c.soft)
                }
            }
            item { Label("What each tool does", Modifier.padding(top = 10.dp, start = 4.dp), size = 17.sp, weight = FontWeight.Medium) }
            items(Tool.entries) { t ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(38.dp).clip(CircleShape).background(t.tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) { ToolSign(t, 20.dp) }
                    Column(Modifier.padding(start = 12.dp)) {
                        Label(t.label, size = 15.sp)
                        Label(t.about, size = 13.sp, color = c.soft)
                    }
                }
            }
            item { Box(Modifier.height(20.dp)) }
        }
    }
}

// ---- Scan settings -------------------------------------------------------------------------

val ScanFilter.label: String
    get() = when (this) {
        ScanFilter.ORIGINAL -> "Original"
        ScanFilter.MAGIC -> "Magic"
        ScanFilter.NO_SHADOW -> "No Shadow"
        ScanFilter.LIGHTEN -> "Lighten"
        ScanFilter.GRAY -> "Gray"
        ScanFilter.BLACK_WHITE -> "B&W"
        ScanFilter.SAVE_INK -> "Save Ink"
    }

val Paper.label: String
    get() = when (this) {
        Paper.FIT -> "Shape of the page"
        Paper.LETTER -> "Letter"
        Paper.LEGAL -> "Legal"
        else -> name
    }

@Composable
fun ScanSettingsScreen() {
    val go = LocalGo.current
    val prefs = LocalGraph.current.prefs
    val s by prefs.settings.collectAsStateWithLifecycle()
    var filters by remember { mutableStateOf(false) }
    var languages by remember { mutableStateOf(false) }
    var papers by remember { mutableStateOf(false) }
    Screen("Scan settings", go::back) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card {
                SwitchRow(Icons.Rounded.AutoMode, "Take the photo by itself", "When the page is found and held still", s.autoCapture) { on -> prefs.change { it.copy(autoCapture = on) } }
                SwitchRow(Icons.Rounded.CropFree, "Find the page edges", "Crop and straighten every photo", s.findEdges) { on -> prefs.change { it.copy(findEdges = on) } }
                SwitchRow(Icons.Rounded.HighQuality, "Extra fine pages", "Sharper small print, but larger files", s.fine) { on -> prefs.change { it.copy(fine = on) } }
            }
            Card {
                MenuRow(Icons.Rounded.FilterVintage, "Filter for new scans", value = s.filter.label, arrow = true) { filters = true }
                MenuRow(Icons.Rounded.Translate, "Language of the text", value = s.language.label, arrow = true) { languages = true }
                MenuRow(Icons.Rounded.InsertPageBreak, "PDF page size", value = s.paper.label, arrow = true) { papers = true }
            }
        }
    }
    if (filters) Choose("Filter for new scans", ScanFilter.entries, s.filter, { it.label }, { filterAbout(it) }, { filters = false }) { f -> prefs.change { it.copy(filter = f) } }
    if (languages) Choose("Language of the text", ReadLanguage.entries, s.language, { it.label }, onClose = { languages = false }) { l -> prefs.change { it.copy(language = l) } }
    if (papers) Choose("PDF page size", Paper.entries, s.paper, { it.label }, onClose = { papers = false }) { p -> prefs.change { it.copy(paper = p) } }
}

fun filterAbout(f: ScanFilter) = when (f) {
    ScanFilter.ORIGINAL -> "The photo as it was taken"
    ScanFilter.MAGIC -> "White paper, strong ink, colours kept"
    ScanFilter.NO_SHADOW -> "Takes out shadows and keeps the rest natural"
    ScanFilter.LIGHTEN -> "Brighter, for dark or yellow pages"
    ScanFilter.GRAY -> "Clean page without colour"
    ScanFilter.BLACK_WHITE -> "Pure black and white, like a photocopy"
    ScanFilter.SAVE_INK -> "Light grey print that uses little toner"
}

// ---- Manage documents ----------------------------------------------------------------------

@Composable
fun ManageScreen() {
    val go = LocalGo.current
    val graph = LocalGraph.current
    val shelf by graph.library.shelf.collectAsStateWithLifecycle()
    val bytes by graph.library.storedBytes.collectAsStateWithLifecycle()
    val now = shelf ?: return
    val c = Pata.colors

    val askWrite = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) backUp(go) else go.say("Without this permission the backup cannot be saved on the phone")
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) graph.jobs.start("Restoring the backup") {
            val n = graph.backup.read(graph.phone.read(uri), File(go.activity.cacheDir, "restore"))
            graph.jobs.say(if (n == 0) "Everything in this backup is already on the phone" else "${docsText(n)} restored")
        }
    }

    Screen("Manage Documents", go::back) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.sheet).padding(20.dp)) {
                Label("Saved on this phone", size = 14.sp, color = c.soft)
                Label(Sizes.text(bytes), Modifier.padding(top = 2.dp), size = 32.sp, weight = FontWeight.Medium, color = c.accentText)
                Label("${docsText(now.live.size)}, ${pagesText(now.live.sumOf { it.pages.size })}", size = 14.sp, color = c.soft)
            }
            Card {
                MenuRow(Icons.Rounded.SaveAlt, "Back up", detail = "Saves all documents as one file in the phone's Download folder. Copy it to a computer or memory card to keep it safe.") {
                    if (now.docs.isEmpty()) go.say("There is nothing to back up yet")
                    else if (graph.phone.needsPermission) askWrite.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) else backUp(go)
                }
                MenuRow(Icons.Rounded.SettingsBackupRestore, "Restore from a backup", detail = "Adds the documents of a backup file to those on this phone") {
                    go.safely { open.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed")) }
                }
            }
            Card { MenuRow(Icons.Rounded.AutoDelete, "Recently deleted", value = "${now.docs.count { it.deleted != null }}", arrow = true) { go.show(TrashRoute) } }
        }
    }
}

private fun backUp(go: Go) = go.graph.jobs.start("Making a backup") {
    val name = "PataScan backup ${SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.ENGLISH).format(Date())}.zip"
    go.graph.phone.store(name, "application/zip") { out -> go.graph.backup.write(out) { at(it) } }
    go.say("Backup saved in Download/PataScan")
}

@Composable
fun TrashScreen() {
    val go = LocalGo.current
    val library = LocalGraph.current.library
    val shelf by library.shelf.collectAsStateWithLifecycle()
    val docs = shelf?.docs.orEmpty().filter { it.deleted != null }.sortedByDescending { it.deleted }
    var erasing by remember { mutableStateOf<Set<String>?>(null) }
    var asking by remember { mutableStateOf<com.patascan.data.Doc?>(null) }
    Screen("Recently deleted", go::back, actions = {
        if (docs.isNotEmpty()) SoftButton("Empty", Modifier.padding(end = 12.dp)) { erasing = docs.mapTo(HashSet()) { it.id } }
    }) {
        if (docs.isEmpty()) {
            Empty(Icons.Rounded.AutoDelete, "Nothing here", "Deleted documents are kept for ${Library.TRASH_DAYS} days before they are removed for good.")
        } else {
            Hint("Tap a document to bring it back. After ${Library.TRASH_DAYS} days documents are removed for good.", Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            LazyColumn(Modifier.fillMaxSize()) {
                items(docs, key = { it.id }) { d -> DocRow(d, picked = false, picking = false, onPick = { asking = d }, onOpen = { asking = d }, checkbox = false) }
            }
        }
    }
    asking?.let { d ->
        Confirm("Restore “${d.title}”?", "It moves back to your documents.", "Restore", no = "Delete for good", onNo = { erasing = setOf(d.id) }, onClose = { asking = null }) {
            go.quietly {
                library.fromTrash(setOf(d.id))
                go.say("Document restored")
            }
        }
    }
    erasing?.let { ids ->
        Confirm(if (ids.size == 1) "Delete for good?" else "Delete ${ids.size} documents for good?", "This cannot be undone.", "Delete", danger = true, onClose = { erasing = null }) {
            go.quietly { library.deleteForever(ids) }
        }
    }
}
