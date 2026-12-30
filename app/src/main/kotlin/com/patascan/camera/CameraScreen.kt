package com.patascan.camera

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.MotionPhotosAuto
import androidx.compose.material.icons.rounded.NoPhotography
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import com.patascan.LocalGraph
import com.patascan.core.imaging.Quad
import com.patascan.core.imaging.QuadDetector
import com.patascan.core.imaging.QuadTracker
import com.patascan.data.FlashMode
import com.patascan.data.Library
import com.patascan.data.ScanMode
import com.patascan.ui.AskText
import com.patascan.ui.CameraRoute
import com.patascan.ui.Go
import com.patascan.ui.IconAction
import com.patascan.ui.IdPhotoRoute
import com.patascan.ui.Label
import com.patascan.ui.LocalGo
import com.patascan.ui.MainButton
import com.patascan.ui.PataTheme
import com.patascan.ui.SoftButton
import com.patascan.ui.Thumb
import com.patascan.ui.pagesText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt

private val Green = Color(0xFF52B599)

private fun Context.mayUseCamera() = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

/**
 * Asks for the camera and shows [content] once it may be used. Dark in either theme, as the
 * colours around a live picture should not outshine it.
 */
@Composable
fun CameraGate(onImport: () -> Unit, onClose: () -> Unit, content: @Composable () -> Unit) {
    val go = LocalGo.current
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(context.mayUseCamera()) }
    var refused by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        allowed = ok
        refused = !ok
    }
    LaunchedEffect(Unit) { if (!allowed && !refused) ask.launch(Manifest.permission.CAMERA) }
    // The permission may have been given in the phone's settings in the meantime.
    LifecycleResumeEffect(Unit) {
        allowed = context.mayUseCamera()
        onPauseOrDispose {}
    }
    DisposableEffect(Unit) {
        go.darkScreens++
        onDispose { go.darkScreens-- }
    }
    PataTheme(dark = true) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (allowed) content() else if (refused) {
                Column(Modifier.align(Alignment.Center).padding(36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.NoPhotography, null, Modifier.size(56.dp), tint = Green)
                    Label("PataScan needs the camera to scan", Modifier.padding(top = 16.dp), size = 18.sp, weight = FontWeight.Medium, align = TextAlign.Center)
                    Label("Photos are kept on this phone only. You can also work with pictures you already have.", Modifier.padding(top = 8.dp, bottom = 22.dp), size = 14.5.sp, color = Color(0xFFB9B9BD), align = TextAlign.Center)
                    MainButton("Allow the camera", Modifier.fillMaxWidth()) {
                        // After two refusals Android no longer shows its question, only its settings page.
                        if (go.activity.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) ask.launch(Manifest.permission.CAMERA)
                        else runCatching { go.activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) }
                    }
                    SoftButton("Choose a picture", Modifier.padding(top = 12.dp).fillMaxWidth(), Icons.Rounded.PhotoLibrary, onClick = onImport)
                }
            }
            if (!allowed) IconAction(Icons.Rounded.Close, "Close", Modifier.statusBarsPadding().padding(4.dp), tint = Color.White, onClick = onClose)
        }
    }
}

@Composable
fun CameraScreen(route: CameraRoute) {
    val go = LocalGo.current
    val graph = LocalGraph.current
    val start = remember { ScanMode.valueOf(route.mode) }
    LaunchedEffect(Unit) { go.quietly { graph.studio.openDraft(start, route.into, route.folder) } }
    val shelf by graph.library.shelf.collectAsStateWithLifecycle()
    val pages = shelf?.draft?.pages.orEmpty()

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(60)) { uris ->
        if (uris.isNotEmpty()) graph.jobs.start("Opening pictures") {
            val mode = graph.library.ready().draft?.mode ?: start
            var last: String? = null
            for ((i, uri) in uris.withIndex()) {
                at(i.toFloat() / uris.size, if (uris.size > 1) "${i + 1} of ${uris.size}" else null)
                last = graph.studio.addPhoto(graph.studio.fetch(uri), fromGallery = true, replacing = route.replace.takeIf { i == 0 })
                if (mode == ScanMode.ID_PHOTO) break
            }
            leaveWith(go, mode, last)
        }
    }

    fun close() {
        if (route.replace != null || pages.isNotEmpty()) go.review() else go.back()
    }
    fun choose() = go.safely { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    BackHandler { close() }
    CameraGate(::choose, ::close) { Finder(route, start, ::close, ::choose) }
}

private fun leaveWith(go: Go, mode: ScanMode, page: String?) {
    if (mode == ScanMode.ID_PHOTO && page != null) {
        go.back()
        go.show(IdPhotoRoute(page))
    } else {
        go.review()
    }
}

@Composable
private fun Finder(route: CameraRoute, start: ScanMode, onClose: () -> Unit, onGallery: () -> Unit) {
    val go = LocalGo.current
    val graph = LocalGraph.current
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val shelf by graph.library.shelf.collectAsStateWithLifecycle()
    val settings by graph.prefs.settings.collectAsStateWithLifecycle()
    val draft = shelf?.draft
    val pages = draft?.pages.orEmpty()
    val mode = draft?.mode ?: start
    // Retaking replaces one page, so the count of the others does not matter then.
    val taken = if (route.replace != null) 0 else pages.size

    val eye = remember { Eye(context) }
    val trouble by eye.trouble.collectAsStateWithLifecycle()
    val hasFlash by eye.hasFlash.collectAsStateWithLifecycle()
    val hasFront by eye.hasFront.collectAsStateWithLifecycle()
    val open by eye.isOpen.collectAsStateWithLifecycle()

    val tracker = remember { QuadTracker() }
    var seen by remember { mutableStateOf<QuadTracker.View?>(null) }
    var busy by remember { mutableStateOf(false) }
    var front by rememberSaveable { mutableStateOf(false) }
    var noting by remember { mutableStateOf(false) }
    var focusAt by remember { mutableStateOf<Offset?>(null) }
    var zoom by remember { mutableFloatStateOf(1f) }
    val flash = remember { Animatable(0f) }

    // What each way of scanning asks of the camera.
    val findsPages = settings.findEdges && mode != ScanMode.TIMESTAMP && mode != ScanMode.ID_PHOTO
    val auto = findsPages && settings.autoCapture

    fun shoot() {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val file = File(context.cacheDir, "incoming/${Library.newId()}.jpg")
                eye.shoot(file)
                tracker.captured()
                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                launch {
                    flash.snapTo(0.8f)
                    flash.animateTo(0f, tween(280))
                }
                val id = graph.studio.addPhoto(file, replacing = route.replace)
                when {
                    mode == ScanMode.ID_PHOTO -> leaveWith(go, mode, id)
                    route.replace != null -> go.review()
                    // Both sides of the card are there.
                    mode == ScanMode.ID_CARD && graph.library.ready().draft?.pages?.size == 2 -> go.review()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                go.say(com.patascan.engine.Jobs.explain(e))
            } finally {
                busy = false
            }
        }
    }

    // While the picture chooser or a question lies over the app, nothing may be taken behind it.
    val inFront = owner.lifecycle.currentStateAsState().value == Lifecycle.State.RESUMED
    val nowFinds by rememberUpdatedState(findsPages && inFront)
    val nowAuto by rememberUpdatedState(auto)
    val nowShoot by rememberUpdatedState(::shoot)
    LaunchedEffect(front) {
        eye.open(owner, front, photos = true, frameSize = 640) { image ->
            if (!nowFinds) {
                if (seen != null) seen = null
                return@open
            }
            val frame = image.toFrame()
            val hit = QuadDetector.detect(frame)?.quad?.scaled(1f / frame.w, 1f / frame.h)
            val view = tracker.update(hit, System.currentTimeMillis())
            eye.view.post {
                seen = view
                if (view.still && nowAuto && !busy) nowShoot()
            }
        }
    }
    LaunchedEffect(settings.flash, open, front) { if (open) eye.light(settings.flash) }
    DisposableEffect(Unit) { onDispose { eye.close() } }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 52.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconAction(Icons.Rounded.Close, "Close", tint = Color.White, onClick = onClose)
            Box(Modifier.weight(1f))
            if (hasFlash) IconAction(
                when (settings.flash) {
                    FlashMode.OFF -> Icons.Rounded.FlashOff
                    FlashMode.ON -> Icons.Rounded.FlashOn
                    FlashMode.AUTO -> Icons.Rounded.FlashAuto
                    FlashMode.TORCH -> Icons.Rounded.FlashlightOn
                },
                settings.flash.label, tint = if (settings.flash == FlashMode.OFF) Color.White else Green,
            ) {
                graph.prefs.change { it.copy(flash = FlashMode.entries[(it.flash.ordinal + 1) % FlashMode.entries.size]) }
                go.say(graph.prefs.now.flash.label)
            }
            if (hasFront) IconAction(Icons.Rounded.Cameraswitch, "Switch camera", tint = Color.White) { front = !front }
            if (findsPages) Row(
                Modifier.padding(start = 4.dp, end = 8.dp).clip(CircleShape).background(if (auto) Green.copy(alpha = 0.28f) else Color(0x33FFFFFF))
                    .clickable(role = Role.Switch) { graph.prefs.change { it.copy(autoCapture = !it.autoCapture) } }.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (auto) Icons.Rounded.MotionPhotosAuto else Icons.Rounded.TouchApp, null, Modifier.size(18.dp), tint = Color.White)
                Label(if (auto) "Auto" else "Manual", Modifier.padding(start = 6.dp), size = 13.5.sp, color = Color.White)
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(Modifier.aspectRatio(0.75f)) {
                AndroidView({ eye.view }, Modifier.fillMaxSize())
                Canvas(
                    Modifier.fillMaxSize().semantics { contentDescription = "Live picture. Tap to focus." }
                        .pointerInput(Unit) {
                            detectTapGestures { p ->
                                eye.focus(p.x, p.y)
                                focusAt = p
                            }
                        }
                        .pointerInput(Unit) { detectTransformGestures { _, _, z, _ -> if (z != 1f) zoom = eye.zoom(z) } },
                ) {}
                Guide(mode, if (route.replace == null) taken else pages.indexOfFirst { it.id == route.replace }, front)
                if (findsPages) Outline(seen)
                focusAt?.let { FocusRing(it) { focusAt = null } }
                if (mode == ScanMode.TIMESTAMP) StampPreview(settings.stampNote) { noting = true }
                if (zoom > 1.05f) Box(Modifier.align(Alignment.BottomCenter).padding(14.dp).clip(CircleShape).background(Color(0x99000000)).padding(horizontal = 12.dp, vertical = 5.dp)) {
                    Label("${(zoom * 10).roundToInt() / 10f}×", size = 13.sp, color = Color.White)
                }
                Advice(trouble, mode, taken, findsPages, auto, seen, route.replace != null)
                if (flash.value > 0f) Box(Modifier.fillMaxSize().alpha(flash.value).background(Color.White))
            }
        }

        // The way of scanning is settled with the first page.
        if (pages.isEmpty() && route.into == null && route.replace == null) {
            ModeStrip(mode) { m -> go.quietly { graph.studio.changeMode(m) } }
        } else {
            Label(mode.label, Modifier.fillMaxWidth().padding(vertical = 12.dp), size = 14.sp, color = Green, align = TextAlign.Center)
        }
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 22.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                Column(
                    Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onGallery).padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(Icons.Rounded.PhotoLibrary, null, Modifier.size(27.dp), tint = Color.White)
                    Label("Import", Modifier.padding(top = 3.dp), size = 12.sp, color = Color.White)
                }
            }
            Shutter(busy, enabled = open && trouble == null, progress = if (auto) seen?.progress ?: 0f else 0f, onClick = ::shoot)
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                val last = pages.lastOrNull()
                if (last != null && route.replace == null) Row(
                    Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClickLabel = "Go on") { go.review() }.padding(horizontal = 4.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box {
                        Thumb(last, Modifier.size(46.dp, 60.dp).clip(RoundedCornerShape(6.dp)).border(1.dp, Color.White, RoundedCornerShape(6.dp)))
                        Box(Modifier.align(Alignment.TopEnd).offset(7.dp, (-7).dp).size(22.dp).clip(CircleShape).background(Green), contentAlignment = Alignment.Center) {
                            Label("${pages.size}", Modifier.semantics { contentDescription = pagesText(pages.size) }, size = 12.sp, color = Color.White, weight = FontWeight.Medium)
                        }
                    }
                    Icon(Icons.Rounded.Check, "Finish", Modifier.padding(start = 10.dp).size(36.dp).clip(CircleShape).background(Green).padding(7.dp), tint = Color.White)
                }
            }
        }
    }

    if (noting) AskText("Note under the date", settings.stampNote, "Place, name or project", yes = "Save", allowEmpty = true, onClose = { noting = false }) { text -> graph.prefs.change { it.copy(stampNote = text) } }
}

@Composable
private fun Shutter(busy: Boolean, enabled: Boolean, progress: Float, onClick: () -> Unit) {
    val size by animateFloatAsState(if (busy) 0.86f else 1f, label = "shutter")
    Box(Modifier.size(78.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(Color.White.copy(alpha = 0.35f), style = Stroke(4.dp.toPx()), radius = this.size.minDimension / 2 - 3.dp.toPx())
            if (progress > 0f) {
                val inset = 3.dp.toPx()
                drawArc(Green, -90f, 360f * progress, false, Offset(inset, inset), Size(this.size.width - inset * 2, this.size.height - inset * 2), style = Stroke(5.dp.toPx(), cap = StrokeCap.Round))
            }
        }
        Box(
            Modifier.size(62.dp).scale(size).clip(CircleShape).background(if (enabled) Green else Color(0xFF55585A))
                .clickable(enabled = enabled && !busy, role = Role.Button, onClickLabel = "Take the photo", onClick = onClick).semantics { contentDescription = "Take the photo" },
        )
    }
}

@Composable
private fun ModeStrip(mode: ScanMode, onPick: (ScanMode) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val list = rememberLazyListState()
        val half = maxWidth / 2
        LaunchedEffect(mode) {
            // Two passes: far away items have no known width before they are on screen.
            repeat(2) {
                val there = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == mode.ordinal }
                list.animateScrollToItem(mode.ordinal, (there?.size ?: 200) / 2)
            }
        }
        LazyRow(Modifier.fillMaxWidth(), list, PaddingValues(horizontal = half)) {
            items(ScanMode.entries) { m ->
                val on = m == mode
                Column(Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Tab) { onPick(m) }.padding(horizontal = 13.dp, vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Label(m.label, size = 14.5.sp, color = if (on) Green else Color(0xFFD5D5D8), weight = if (on) FontWeight.Medium else FontWeight.Normal)
                    Box(Modifier.padding(top = 5.dp).size(5.dp).clip(CircleShape).background(if (on) Green else Color.Transparent))
                }
            }
        }
    }
}

/** The outline of the page that was found. It glides from one position to the next. */
@Composable
private fun Outline(seen: QuadTracker.View?) {
    var last by remember { mutableStateOf<Quad?>(null) }
    if (seen?.quad != null) last = seen.quad
    val shown by animateFloatAsState(if (seen?.quad != null) 1f else 0f, tween(160), label = "outline")
    val q = last ?: return
    val c = q.corners.map { p ->
        val o by animateOffsetAsState(Offset(p.x, p.y), tween(110), label = "corner")
        o
    }
    Canvas(Modifier.fillMaxSize().alpha(shown)) {
        val p = c.map { Offset(it.x * size.width, it.y * size.height) }
        val shape = Path().apply {
            moveTo(p[0].x, p[0].y)
            for (i in 1..3) lineTo(p[i].x, p[i].y)
            close()
        }
        drawPath(shape, Green.copy(alpha = 0.16f + 0.14f * (seen?.progress ?: 0f)))
        drawPath(shape, Green, style = Stroke(3.dp.toPx(), join = StrokeJoin.Round))
        for (i in 0..3) drawCircle(Color.White, 4.5.dp.toPx(), p[i])
    }
}

/** What to aim for: a card, the fold of a book, or a head. */
@Composable
private fun BoxScope.Guide(mode: ScanMode, index: Int, front: Boolean) {
    val dash = PathEffect.dashPathEffect(floatArrayOf(26f, 18f))
    when (mode) {
        ScanMode.ID_CARD -> {
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width * 0.86f
                val h = w / 1.586f
                val at = Offset((size.width - w) / 2, (size.height - h) / 2)
                drawRoundRect(Color.White.copy(alpha = 0.85f), at, Size(w, h), androidx.compose.ui.geometry.CornerRadius(14.dp.toPx()), Stroke(2.dp.toPx(), pathEffect = dash))
            }
            Label(if (index % 2 == 0) "Front side" else "Back side", Modifier.align(Alignment.Center), size = 19.sp, color = Color.White.copy(alpha = 0.9f), weight = FontWeight.Medium)
        }
        ScanMode.BOOK -> Canvas(Modifier.fillMaxSize()) {
            drawLine(Color.White.copy(alpha = 0.85f), Offset(size.width / 2, size.height * 0.08f), Offset(size.width / 2, size.height * 0.92f), 2.dp.toPx(), pathEffect = dash)
        }
        ScanMode.ID_PHOTO -> Canvas(Modifier.fillMaxSize()) {
            val w = size.width * 0.42f
            val h = w * 1.34f
            val top = size.height * 0.2f
            val stroke = Stroke(2.5.dp.toPx(), pathEffect = dash)
            drawOval(Color.White.copy(alpha = 0.9f), Offset((size.width - w) / 2, top), Size(w, h), style = stroke)
            val y = top + h * 1.12f
            val shoulders = Path().apply {
                moveTo(size.width * 0.12f, size.height * 0.9f)
                cubicTo(size.width * 0.14f, y + h * 0.18f, size.width * 0.34f, y + h * 0.05f, size.width * 0.41f, y)
                moveTo(size.width * 0.88f, size.height * 0.9f)
                cubicTo(size.width * 0.86f, y + h * 0.18f, size.width * 0.66f, y + h * 0.05f, size.width * 0.59f, y)
            }
            drawPath(shoulders, Color.White.copy(alpha = 0.9f), style = stroke)
        }
        else -> Unit
    }
}

@Composable
private fun BoxScope.Advice(trouble: String?, mode: ScanMode, taken: Int, finds: Boolean, auto: Boolean, seen: QuadTracker.View?, again: Boolean) {
    val next = when {
        mode != ScanMode.ID_CARD -> "Next page, or tick to finish"
        taken % 2 == 1 -> "Now turn the card over"
        else -> "Tick to finish, or go on with the next card"
    }
    val text = when {
        trouble != null -> trouble
        mode == ScanMode.ID_PHOTO -> "Plain background, face inside the oval"
        mode == ScanMode.TIMESTAMP -> null
        mode == ScanMode.BOOK && seen?.quad == null -> "Lay the book open, fold on the line"
        !finds -> null
        seen?.quad == null -> when {
            again -> if (mode == ScanMode.ID_CARD) "Take this side again" else "Take this page again"
            taken > 0 -> next
            mode == ScanMode.ID_CARD -> "Fit the front of the card in the frame"
            mode == ScanMode.WHITEBOARD -> "Point at the board"
            mode == ScanMode.SLIDES -> "Point at the slide"
            else -> "Point at a page"
        }
        auto && seen.progress > 0.12f -> "Hold still"
        auto && taken > 0 && !again && seen.progress == 0f -> next
        else -> null
    } ?: return
    Box(Modifier.align(Alignment.TopCenter).padding(top = 14.dp, start = 20.dp, end = 20.dp).clip(RoundedCornerShape(16.dp)).background(Color(0x99000000)).padding(horizontal = 14.dp, vertical = 7.dp)) {
        Label(text, size = 14.sp, color = Color.White, align = TextAlign.Center)
    }
}

@Composable
private fun FocusRing(at: Offset, onGone: () -> Unit) {
    val size = remember(at) { Animatable(1.5f) }
    LaunchedEffect(at) {
        size.animateTo(1f, tween(220))
        delay(700)
        onGone()
    }
    Canvas(Modifier.fillMaxSize()) { drawCircle(Color.White, 30.dp.toPx() * size.value, at, style = Stroke(1.6.dp.toPx())) }
}

/** The same date and time that will be printed on the photo, at the same place. */
@Composable
private fun BoxScope.StampPreview(note: String, onEdit: () -> Unit) {
    val studio = LocalGraph.current.studio
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            tick++
        }
    }
    val lines = remember(tick, note) { studio.stampNow().lines() }
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.matchParentSize()) {
        // One hundredth of the picture's width, as in the finished photo.
        val hundredth = constraints.maxWidth / 100f
        val unit = with(density) { hundredth.toDp() }
        fun sp(units: Float) = with(density) { (hundredth * units).toSp() }
        Row(
            Modifier.align(Alignment.BottomStart).padding(unit * 3).clip(RoundedCornerShape(unit * 2)).background(Color(0x73000000))
                .clickable(role = Role.Button, onClickLabel = "Change the note", onClick = onEdit).padding(unit * 1.6f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(unit * 0.6f, unit * (14 + 5 * (lines.size - 2))).clip(CircleShape).background(Green))
            Column(Modifier.padding(horizontal = unit * 2)) {
                Label(lines[0], size = sp(9f), color = Color.White, weight = FontWeight.Bold, lineHeight = sp(10f))
                for (l in lines.drop(1)) Label(l, size = sp(3.6f), color = Color.White, lineHeight = sp(5f))
            }
            Icon(Icons.Rounded.Edit, null, Modifier.size(20.dp), tint = Color.White)
        }
    }
}
