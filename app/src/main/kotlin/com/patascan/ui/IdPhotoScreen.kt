package com.patascan.ui

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.createBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.patascan.LocalGraph
import com.patascan.data.ScanMode
import com.patascan.engine.Images
import com.patascan.engine.Studio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val DPI = 300
private const val MM = DPI / 25.4f

enum class PhotoSize(val label: String, val w: Float, val h: Float) {
    PASSPORT("Passport 40 × 50 mm", 40f, 50f),
    PASSPORT_BD("Passport 45 × 55 mm", 45f, 55f),
    VISA("Visa 35 × 45 mm", 35f, 45f),
    STAMP("Stamp 20 × 25 mm", 20f, 25f),
    SQUARE("US 2 × 2 inch", 50.8f, 50.8f),
}

enum class PhotoSheet(val label: String, val w: Int, val h: Int) {
    CARD("4 × 6 inch sheet", 1800, 1200), A4("A4 sheet", Studio.A4_W, Studio.A4_H), ONE("One photo", 0, 0)
}

/** How many photos fit, and the sheet itself, turned whichever way holds more of them. */
private class Plan(size: PhotoSize, sheet: PhotoSheet) {
    val pw = (size.w * MM).roundToInt()
    val ph = (size.h * MM).roundToInt()
    private val margin = (4 * MM).roundToInt()
    private val gap = (2.5f * MM).roundToInt()

    private fun across(room: Int, one: Int) = (room - margin * 2 + gap) / (one + gap)
    private val flat = across(sheet.w, pw) * across(sheet.h, ph)
    private val upright = across(sheet.h, pw) * across(sheet.w, ph)
    // An A4 page stays upright, as printers expect it.
    private val turned = sheet == PhotoSheet.CARD && upright > flat
    val w = if (sheet == PhotoSheet.ONE) pw else if (turned) sheet.h else sheet.w
    val h = if (sheet == PhotoSheet.ONE) ph else if (turned) sheet.w else sheet.h
    val cols = if (sheet == PhotoSheet.ONE) 1 else across(w, pw)
    val rows = if (sheet == PhotoSheet.ONE) 1 else across(h, ph)
    val count get() = cols * rows

    fun draw(photo: Bitmap, crop: Rect): Bitmap {
        val one = createBitmap(pw, ph)
        // Halving first keeps skin and hair smooth when a large photo shrinks to stamp size.
        val cut = Images.shrink(Bitmap.createBitmap(photo, crop.left, crop.top, crop.width(), crop.height()), (max(pw, ph) * 1.5f).roundToInt())
        android.graphics.Canvas(one).drawBitmap(cut, null, RectF(0f, 0f, pw.toFloat(), ph.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        if (count == 1 && w == pw) return one
        val out = createBitmap(w, h)
        val canvas = android.graphics.Canvas(out).apply { drawColor(android.graphics.Color.WHITE) }
        val line = Paint().apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = 0xFFBFC4C8.toInt()
        }
        val x0 = (w - cols * pw - (cols - 1) * gap) / 2f
        val y0 = (h - rows * ph - (rows - 1) * gap) / 2f
        for (r in 0 until rows) for (c in 0 until cols) {
            val x = x0 + c * (pw + gap)
            val y = y0 + r * (ph + gap)
            canvas.drawBitmap(one, x, y, null)
            canvas.drawRect(x - 1, y - 1, x + pw + 1, y + ph + 1, line)
        }
        return out
    }
}

/** Passport and stamp size photos: first the face is placed, then the sheet is chosen. */
@Composable
fun IdPhotoScreen(pageId: String) {
    val go = LocalGo.current
    val graph = LocalGraph.current
    val shelf by graph.library.shelf.collectAsStateWithLifecycle()
    val page = shelf?.page(pageId)
    var size by rememberSaveable { mutableStateOf(PhotoSize.PASSPORT) }
    var sheet by rememberSaveable { mutableStateOf(PhotoSheet.CARD) }
    var placed by rememberSaveable { mutableStateOf(false) }
    var crop by remember { mutableStateOf(Rect()) }

    if (shelf != null && page == null) {
        LaunchedEffect(Unit) { go.back() }
        return
    }
    val photo by produceState<Bitmap?>(null, page?.ready) {
        if (page?.ready == true) value = withContext(Dispatchers.IO) { runCatching { Images.loadOwn(graph.library.photo(pageId), 2600) }.getOrNull() }
    }

    fun leave() {
        go.back()
        // The photo was only needed for this sheet.
        if (graph.library.shelf.value?.draft?.mode == ScanMode.ID_PHOTO) go.quietly { graph.library.discardDraft() }
    }
    BackHandler { if (placed) placed = false else leave() }

    val p = photo
    Screen(
        "ID Photo Maker", { if (placed) placed = false else leave() }, closeIcon = !placed,
        subtitle = if (placed) "Choose the sheet" else "Move and zoom until the face fits",
        actions = { if (!placed) MainButton("Next", Modifier.padding(end = 12.dp), enabled = p != null && !crop.isEmpty) { placed = true } },
    ) {
        if (p == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Spinner(size = 36.dp) } else if (!placed) {
            val image = remember(p) { p.asImageBitmap() }
            FaceBoard(image, size.w / size.h, Modifier.weight(1f).fillMaxWidth()) { crop = it }
            Tray {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { for (s in PhotoSize.entries) Chip(s.label, s == size) { size = s } }
            }
        } else {
            val plan = remember(size, sheet) { Plan(size, sheet) }
            val preview by produceState<Bitmap?>(null, plan, crop, p) { value = withContext(Dispatchers.Default) { plan.draw(p, crop) } }
            Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                val b = preview
                if (b == null) Spinner(size = 36.dp) else Image(b.asImageBitmap(), "The sheet", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            }
            Tray {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { for (s in PhotoSheet.entries) Chip(s.label, s == sheet) { sheet = s } }
                Label(
                    if (plan.count == 1) "${size.label}, ready to upload or print" else "${plan.count} photos, ${size.label}. Print it in full size, without fitting it to the page.",
                    Modifier.padding(vertical = 12.dp), size = 13.5.sp, color = Pata.colors.soft,
                )
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                    MainButton("Image", Modifier.weight(1f), Icons.Rounded.Image, enabled = preview != null) {
                        graph.jobs.start("Making the photo") { preview?.let { graph.jobs.outcome.value = graph.exporter.picture(Studio.titleFor(ScanMode.ID_PHOTO), it, DPI) } }
                    }
                    MainButton("PDF to print", Modifier.weight(1f), Icons.Rounded.PictureAsPdf, enabled = preview != null) {
                        graph.jobs.start("Making the PDF") { preview?.let { graph.jobs.outcome.value = graph.exporter.printSheet(Studio.titleFor(ScanMode.ID_PHOTO), it, DPI) } }
                    }
                }
            }
        }
    }
}

/** The photo can be moved and enlarged behind a window of the right shape. */
@Composable
private fun FaceBoard(photo: ImageBitmap, aspect: Float, modifier: Modifier, onCrop: (Rect) -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var move by remember { mutableStateOf(Offset.Zero) }
    BoxWithConstraints(modifier.clipToBounds()) {
        val area = Offset(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        val wh = min(area.y * 0.86f, area.x * 0.86f / aspect)
        val ww = wh * aspect
        // At this size the photo just covers the window.
        val cover = max(ww / photo.width, wh / photo.height)

        fun settle(s: Float, m: Offset) {
            scale = s.coerceIn(1f, 6f)
            val k = cover * scale
            val mx = (photo.width * k - ww) / 2
            val my = (photo.height * k - wh) / 2
            move = Offset(m.x.coerceIn(-mx, mx), m.y.coerceIn(-my, my))
            val left = ((mx - move.x) / k).coerceAtLeast(0f)
            val top = ((my - move.y) / k).coerceAtLeast(0f)
            onCrop(
                Rect(
                    left.roundToInt(), top.roundToInt(),
                    min(photo.width, (left + ww / k).roundToInt()), min(photo.height, (top + wh / k).roundToInt()),
                ),
            )
        }
        LaunchedEffect(aspect, cover) { settle(scale, move) }

        Canvas(
            Modifier.fillMaxSize().semantics { contentDescription = "The photo. Move it until the face fits the oval." }.pointerInput(aspect, cover) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val next = (scale * zoom).coerceIn(1f, 6f)
                    val c = centroid - area / 2f
                    settle(next, (move - c) * (next / scale) + c + pan)
                }
            },
        ) {
            val k = cover * scale
            val w = photo.width * k
            val h = photo.height * k
            drawImage(photo, dstOffset = IntOffset((area.x / 2 + move.x - w / 2).roundToInt(), (area.y / 2 + move.y - h / 2).roundToInt()), dstSize = IntSize(w.roundToInt(), h.roundToInt()))
            val window = androidx.compose.ui.geometry.Rect(Offset((area.x - ww) / 2, (area.y - wh) / 2), Size(ww, wh))
            val shade = Path().apply { op(Path().apply { addRect(androidx.compose.ui.geometry.Rect(Offset.Zero, size)) }, Path().apply { addRect(window) }, PathOperation.Difference) }
            drawPath(shade, Color.Black.copy(alpha = 0.55f))
            drawRect(Color.White, window.topLeft, window.size, style = Stroke(2.dp.toPx()))
            // Offices ask for a face that fills about seven tenths of the height.
            val oh = wh * 0.68f
            val ow = oh * 0.74f
            drawOval(
                Color.White.copy(alpha = 0.85f), Offset(area.x / 2 - ow / 2, window.top + wh * 0.1f), Size(ow, oh),
                style = Stroke(1.6.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(16f, 12f))),
            )
        }
    }
}
