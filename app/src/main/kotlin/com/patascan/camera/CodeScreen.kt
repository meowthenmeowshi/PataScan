package com.patascan.camera

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Share
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import com.google.zxing.BarcodeFormat
import com.google.zxing.Result
import com.patascan.LocalGraph
import com.patascan.data.FlashMode
import com.patascan.engine.Images
import com.patascan.ui.IconAction
import com.patascan.ui.Label
import com.patascan.ui.LocalGo
import com.patascan.ui.MainButton
import com.patascan.ui.MenuRow
import com.patascan.ui.Pata
import com.patascan.ui.Sheet
import com.patascan.ui.SoftButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What a code says, sorted by kind. Nothing is ever opened without being asked for. */
class CodeText(result: Result) {
    val text: String = result.text.orEmpty()
    private val low = text.lowercase()

    /** Set when a tap can open it in another app. */
    val link: Uri? = text.trim().takeIf { t -> t.none { it.isWhitespace() } && listOf("http://", "https://", "tel:", "mailto:", "geo:", "sms:").any { low.startsWith(it) } }?.let(Uri::parse)

    /** Name and password of a wireless network. */
    val wifi: Pair<String, String>? = if (!low.startsWith("wifi:")) null else {
        val parts = Regex("""(?i)(?<=[:;])([STPH]):((?:\\.|[^;\\])*)""").findAll(text).associate { it.groupValues[1].uppercase() to it.groupValues[2].replace(Regex("""\\(.)"""), "$1") }
        parts["S"]?.let { it to parts["P"].orEmpty() }
    }

    val kind: String = when {
        wifi != null -> "Wi-Fi network"
        low.startsWith("http") && link != null -> "Web address"
        low.startsWith("tel:") -> "Phone number"
        low.startsWith("mailto:") || low.startsWith("matmsg:") -> "Email"
        low.startsWith("begin:vcard") || low.startsWith("mecard:") -> "Contact"
        result.barcodeFormat == BarcodeFormat.QR_CODE -> "Text"
        else -> "Barcode ${result.barcodeFormat.name.replace('_', '-')}"
    }
}

/** Lets a code be shown once. It has to go out of sight for a moment before it counts as new again. */
internal class Once {
    private var last: String? = null
    private var misses = 0
    private var at = 0L

    /** @param text what was read in this picture, or null when there was no code in it */
    fun isNew(text: String?, now: Long): Boolean {
        if (text == null) {
            if (++misses >= 3 && now - at > 1000) last = null
            return false
        }
        misses = 0
        at = now
        if (text == last) return false
        last = text
        return true
    }
}

@Composable
fun CodeScreen() {
    val go = LocalGo.current
    val graph = LocalGraph.current
    val haptic = LocalHapticFeedback.current
    var found by remember { mutableStateOf<CodeText?>(null) }
    val picture = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) graph.jobs.start("Looking for a code") {
            val file = graph.studio.fetch(uri)
            val hit = try {
                withContext(Dispatchers.Default) {
                    val b = Images.load(file, 1800)
                    CodeFinder().look(Images.pixels(b), b.width, b.height) ?: Images.shrink(b, 700).let { s -> CodeFinder().look(Images.pixels(s), s.width, s.height) }
                }
            } finally {
                file.delete()
            }
            if (hit == null) go.say("No code was found in this picture") else found = CodeText(hit)
        }
    }
    fun fromPicture() = go.safely { picture.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    CameraGate(::fromPicture, go::back) {
        CodeFinderView(active = found == null, onPicture = ::fromPicture) {
            if (found == null) {
                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                found = CodeText(it)
            }
        }
    }
    found?.let { CodeSheet(it) { found = null } }
}

@Composable
private fun CodeFinderView(active: Boolean, onPicture: () -> Unit, onFound: (Result) -> Unit) {
    val go = LocalGo.current
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val eye = remember { Eye(context) }
    val trouble by eye.trouble.collectAsStateWithLifecycle()
    val hasFlash by eye.hasFlash.collectAsStateWithLifecycle()
    var light by remember { mutableStateOf(false) }
    // Not behind the picture chooser either.
    val on by rememberUpdatedState(active && owner.lifecycle.currentStateAsState().value == Lifecycle.State.RESUMED)
    val tell by rememberUpdatedState(onFound)
    var again by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val finder = CodeFinder()
        val once = Once()
        eye.open(owner, front = false, photos = false, frameSize = 1280) { image ->
            if (!on) return@open
            val hit = finder.look(image)
            val fresh = once.isNew(hit?.text, SystemClock.elapsedRealtime())
            eye.view.post {
                again = hit != null && !fresh
                if (hit != null && fresh) tell(hit)
            }
        }
    }
    DisposableEffect(Unit) { onDispose { eye.close() } }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 52.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconAction(Icons.Rounded.Close, "Close", tint = Color.White) { go.back() }
            Label("Scan Code", Modifier.weight(1f), size = 18.sp, color = Color.White, align = TextAlign.Center)
            IconAction(if (light) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff, "Light", tint = Color.White, enabled = hasFlash) {
                light = !light
                eye.light(if (light) FlashMode.TORCH else FlashMode.OFF)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(Modifier.aspectRatio(0.75f)) {
                AndroidView({ eye.view }, Modifier.fillMaxSize())
                val glide = rememberInfiniteTransition(label = "line")
                val at by glide.animateFloat(0f, 1f, infiniteRepeatable(tween(1800), RepeatMode.Reverse), label = "line")
                Canvas(Modifier.fillMaxSize()) {
                    val side = size.width * 0.7f
                    val x = (size.width - side) / 2
                    val y = (size.height - side) / 2
                    val arm = side * 0.13f
                    val green = Color(0xFF52B599)
                    for ((cx, dx) in listOf(x to 1f, x + side to -1f)) for ((cy, dy) in listOf(y to 1f, y + side to -1f)) {
                        drawLine(green, Offset(cx, cy), Offset(cx + dx * arm, cy), 4.dp.toPx(), StrokeCap.Round)
                        drawLine(green, Offset(cx, cy), Offset(cx, cy + dy * arm), 4.dp.toPx(), StrokeCap.Round)
                    }
                    if (active) drawLine(green.copy(alpha = 0.8f), Offset(x + arm / 2, y + side * at), Offset(x + side - arm / 2, y + side * at), 2.dp.toPx(), StrokeCap.Round)
                }
                Label(
                    trouble ?: if (again && active) "This code was just read. To read it again, point away and back." else "Point at a QR code or barcode",
                    Modifier.align(Alignment.TopCenter).padding(top = 16.dp, start = 20.dp, end = 20.dp).clip(RoundedCornerShape(16.dp)).background(Color(0x99000000)).padding(horizontal = 14.dp, vertical = 7.dp),
                    size = 14.sp, color = Color.White, align = TextAlign.Center,
                )
            }
        }
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(24.dp), horizontalArrangement = Arrangement.Center) {
            SoftButton("From a picture", icon = Icons.Rounded.PhotoLibrary, onClick = onPicture)
        }
    }
}

@Composable
private fun CodeSheet(code: CodeText, onClose: () -> Unit) {
    val go = LocalGo.current
    val graph = LocalGraph.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    fun copy(text: String, said: String) = scope.launch {
        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Code", text)))
        go.say(said)
    }
    Sheet(onClose, code.kind) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).clip(RoundedCornerShape(10.dp)).background(Pata.colors.raised.copy(alpha = 0.6f)).heightIn(max = 260.dp).verticalScroll(rememberScrollState()).padding(14.dp)) {
            SelectionContainer {
                Column {
                    val wifi = code.wifi
                    if (wifi != null) {
                        Label("Name: ${wifi.first}", size = 16.sp, weight = FontWeight.Medium)
                        Label(if (wifi.second.isEmpty()) "No password" else "Password: ${wifi.second}", Modifier.padding(top = 4.dp), size = 16.sp)
                    } else {
                        Label(code.text, size = 16.sp)
                    }
                }
            }
        }
        code.link?.let { link ->
            MainButton("Open in another app", Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp), Icons.AutoMirrored.Rounded.OpenInNew) {
                runCatching { go.activity.startActivity(Intent(Intent.ACTION_VIEW, link)) }.onFailure { go.say("No app on this phone can open this") }
            }
        }
        code.wifi?.second?.takeIf { it.isNotEmpty() }?.let { word -> MenuRow(Icons.Rounded.ContentCopy, "Copy the password") { copy(word, "Password copied") } }
        MenuRow(Icons.Rounded.ContentCopy, "Copy") { copy(code.text, "Copied") }
        MenuRow(Icons.Rounded.Share, "Share") { go.quietly { graph.phone.shareText(go.activity, code.text) } }
    }
}
