package com.patascan.ui

import android.graphics.Bitmap
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.patascan.LocalGraph
import com.patascan.core.imaging.Filters
import com.patascan.core.imaging.InkColor
import com.patascan.engine.Images
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// ---- watermark -----------------------------------------------------------------------------

private data class Watermark(val text: String, val size: Float, val strength: Float, val color: Color, val tiled: Boolean) {

    /** The same drawing for the preview and for the page itself. */
    fun draw(canvas: android.graphics.Canvas, w: Float, h: Float) {
        if (text.isBlank()) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = this@Watermark.color.copy(alpha = strength).toArgb()
            textSize = min(w, h) * size
        }
        val long = paint.measureText(text)
        val tall = paint.descent() - paint.ascent()
        canvas.save()
        canvas.clipRect(0f, 0f, w, h)
        canvas.translate(w / 2, h / 2)
        canvas.rotate(-35f)
        if (tiled) {
            val stepX = long + textSpace(tall)
            val stepY = tall * 3.4f
            val reach = hypot(w, h) / 2
            val rows = (reach / stepY).toInt() + 1
            val cols = (reach / stepX).toInt() + 1
            for (r in -rows..rows) for (c in -cols - 1..cols) {
                canvas.drawText(text, c * stepX + (if (r % 2 == 0) 0f else stepX / 2) - long / 2, r * stepY - (paint.ascent() + paint.descent()) / 2, paint)
            }
        } else {
            // One line across the page never runs off its corners.
            val room = hypot(w, h) * 0.8f
            if (long > room) paint.textSize *= room / long
            canvas.drawText(text, -paint.measureText(text) / 2, -(paint.ascent() + paint.descent()) / 2, paint)
        }
        canvas.restore()
    }

    private fun textSpace(tall: Float) = tall * 2.2f
}

@Composable
fun WatermarkScreen(docId: String, pageId: String?) {
    val go = LocalGo.current
    val graph = LocalGraph.current
    val doc = remember(docId) { graph.library.shelf.value?.doc(docId) }
    val page = remember(docId) { doc?.pages?.firstOrNull { it.id == pageId } ?: doc?.pages?.firstOrNull() }
    if (doc == null || page == null) {
        LaunchedEffect(Unit) { go.back() }
        return
    }
    var text by rememberSaveable { mutableStateOf("") }
    var size by rememberSaveable { mutableFloatStateOf(0.07f) }
    var strength by rememberSaveable { mutableFloatStateOf(0.22f) }
    var color by remember { mutableStateOf(InkBlack) }
    var tiled by rememberSaveable { mutableStateOf(true) }
    var all by rememberSaveable { mutableStateOf(pageId == null) }
    val image = rememberPageImage(page, 1400)
    val mark = Watermark(text.trim(), size, strength, color, tiled)

    fun apply() = graph.jobs.start("Adding the watermark") {
        val pages = if (all) doc.pages else listOf(page)
        pages.forEachIndexed { i, p ->
            at(i.toFloat() / pages.size, if (pages.size > 1) "Page ${i + 1} of ${pages.size}" else null)
            val b = withContext(Dispatchers.Default) { Images.loadOwn(graph.library.picture(p)).also { mark.draw(android.graphics.Canvas(it), it.width.toFloat(), it.height.toFloat()) } }
            graph.studio.saveMarked(p, b)
        }
        go.back()
    }

    Screen(
        "Add Watermark", go::back, Modifier.imePadding(), closeIcon = true,
        actions = { MainButton("Done", Modifier.padding(end = 12.dp), Icons.Rounded.Check, enabled = text.isNotBlank(), onClick = ::apply) },
    ) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
            if (image == null) Spinner(size = 36.dp) else {
                val k = min(constraints.maxWidth.toFloat() / image.width, constraints.maxHeight.toFloat() / image.height)
                val density = LocalDensity.current
                Canvas(Modifier.size(with(density) { (image.width * k).toDp() }, with(density) { (image.height * k).toDp() }).semantics { contentDescription = "Preview" }) {
                    drawImage(image, dstSize = IntSize(this.size.width.roundToInt(), this.size.height.roundToInt()))
                    drawIntoCanvas { mark.draw(it.nativeCanvas, this.size.width, this.size.height) }
                }
            }
        }
        Tray {
            OutlinedTextField(
                text, { text = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Label("Text, for example your name or “Copy”", color = Pata.colors.faint) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Row(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) {
                    Chip("All over", tiled) { tiled = true }
                    Chip("Once", !tiled) { tiled = false }
                }
                ColorDots(listOf(InkBlack, InkBlue, InkRed), color) { color = it }
            }
            Knob("Size", size, 0.03f..0.18f, { "${(it * 100).roundToInt()}" }) { size = it }
            Knob("Strength", strength, 0.06f..0.8f, { "${(it * 100).roundToInt()}%" }) { strength = it }
            if (doc.pages.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("All ${doc.pages.size} pages", all) { all = true }
                Chip("Page ${doc.pages.indexOf(page) + 1} only", !all) { all = false }
            }
        }
    }
}

// ---- smart erase ---------------------------------------------------------------------------

/** Wipes with a finger; whatever was under it is filled in from the paper around it. */
@Composable
fun EraseScreen(pageId: String) {
    val go = LocalGo.current
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val page = remember(pageId) { graph.library.shelf.value?.page(pageId) }
    if (page == null) {
        LaunchedEffect(Unit) { go.back() }
        return
    }
    // Work happens on the full page; the screen shows a smaller copy that is kept in step.
    val full by produceState<Bitmap?>(null, pageId) {
        value = withContext(Dispatchers.IO) { runCatching { Images.loadOwn(graph.library.picture(page)) }.getOrNull() }
        if (value == null) go.back()
    }
    var shown by remember { mutableStateOf<ImageBitmap?>(null) }
    var version by remember { mutableIntStateOf(0) }
    var brush by rememberSaveable { mutableFloatStateOf(0.35f) }
    var busy by remember { mutableStateOf(false) }
    val stroke = remember { mutableStateListOf<Offset>() }
    val undo = remember { mutableStateListOf<Patch>() }
    LaunchedEffect(full, version) { full?.let { f -> shown = withContext(Dispatchers.Default) { Images.shrink(f, 1800).let { if (it === f) it.copy(Bitmap.Config.ARGB_8888, false) else it }.asImageBitmap() } } }

    /** [points] and [width] are in pixels of the full page. */
    fun wipe(points: List<Offset>, width: Float) {
        val f = full ?: return
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.Default) {
                    val pad = (width / 2 + 60).roundToInt()
                    val x0 = max(0, points.minOf { it.x }.toInt() - pad)
                    val y0 = max(0, points.minOf { it.y }.toInt() - pad)
                    val x1 = min(f.width, points.maxOf { it.x }.toInt() + pad)
                    val y1 = min(f.height, points.maxOf { it.y }.toInt() + pad)
                    if (x1 - x0 < 4 || y1 - y0 < 4) return@withContext
                    val patch = Patch.of(f, x0, y0, x1 - x0, y1 - y0)
                    val mask = Bitmap.createBitmap(patch.w, patch.h, Bitmap.Config.ARGB_8888)
                    val paint = Paint().apply {
                        style = Paint.Style.STROKE
                        strokeCap = Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                        strokeWidth = width
                        color = android.graphics.Color.WHITE
                    }
                    val path = android.graphics.Path().apply {
                        moveTo(points[0].x - x0, points[0].y - y0)
                        lineTo(points[0].x - x0 + 0.1f, points[0].y - y0)
                        for (p in points) lineTo(p.x - x0, p.y - y0)
                    }
                    android.graphics.Canvas(mask).drawPath(path, paint)
                    val marked = Images.pixels(mask)
                    val px = patch.pixels.copyOf()
                    Filters.fill(px, patch.w, patch.h, BooleanArray(px.size) { marked[it] != 0 })
                    f.setPixels(px, 0, patch.w, x0, y0, patch.w, patch.h)
                    withContext(Dispatchers.Main) {
                        undo += patch
                        // Old steps are forgotten before they fill the memory.
                        while (undo.size > 1 && undo.sumOf { it.pixels.size.toLong() } > 24_000_000) undo.removeAt(0)
                        version++
                    }
                }
            } finally {
                stroke.clear()
                busy = false
            }
        }
    }

    val leave = rememberLeave(undo.isNotEmpty(), "Leave without saving?", "What you erased comes back.", "Leave", onLeave = go::back)
    Screen(
        "Smart Erase", leave, closeIcon = true,
        actions = {
            IconAction(Icons.AutoMirrored.Rounded.Undo, "Undo", enabled = undo.isNotEmpty() && !busy) {
                full?.let { f ->
                    undo.removeAt(undo.lastIndex).putBack(f)
                    version++
                }
            }
            MainButton("Done", Modifier.padding(end = 12.dp), Icons.Rounded.Check, enabled = undo.isNotEmpty() && !busy) {
                graph.jobs.start("Saving the page") {
                    graph.studio.saveMarked(page, full!!)
                    go.back()
                }
            }
        },
    ) {
        val f = full
        val s = shown
        if (f == null || s == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Spinner(size = 36.dp) } else {
            WipeBoard(s, stroke, brush, !busy, Modifier.weight(1f).fillMaxWidth()) { points, width ->
                val k = f.width.toFloat() / s.width
                wipe(points.map { it * k }, width * k)
            }
        }
        Tray {
            Label("Wipe over stains, notes or stamps. Pinch with two fingers to zoom.", size = 13.5.sp, color = Pata.colors.soft)
            Knob("Brush", brush, 0.05f..1f) { brush = it }
        }
    }
}

/** A rectangle of the page as it was before it was wiped. */
private class Patch(val x: Int, val y: Int, val w: Int, val h: Int, val pixels: IntArray) {
    fun putBack(b: Bitmap) = b.setPixels(pixels, 0, w, x, y, w, h)

    companion object {
        fun of(b: Bitmap, x: Int, y: Int, w: Int, h: Int) = Patch(x, y, w, h, IntArray(w * h).also { b.getPixels(it, 0, w, x, y, w, h) })
    }
}

/** One finger wipes, two fingers move and zoom. Points and width are handed over in pixels of [image]. */
@Composable
private fun WipeBoard(image: ImageBitmap, stroke: MutableList<Offset>, brush: Float, enabled: Boolean, modifier: Modifier, onWipe: (List<Offset>, Float) -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var move by remember { mutableStateOf(Offset.Zero) }
    val on by rememberUpdatedState(enabled)
    val done by rememberUpdatedState(onWipe)
    val thick by rememberUpdatedState(brush)
    BoxWithConstraints(modifier.clipToBounds()) {
        val fit = min(constraints.maxWidth * 0.95f / image.width, constraints.maxHeight * 0.95f / image.height)
        val area = Offset(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        Canvas(
            Modifier.fillMaxSize().semantics { contentDescription = "The page. Wipe over what should go." }.pointerInput(image.width, image.height, fit) {
                fun k() = fit * scale
                fun origin() = Offset((area.x - image.width * k()) / 2 + move.x, (area.y - image.height * k()) / 2 + move.y)
                awaitEachGesture {
                    val down = awaitFirstDown()
                    if (!on) return@awaitEachGesture
                    var pinching = false
                    stroke.clear()
                    stroke += (down.position - origin()) / k()
                    do {
                        val e = awaitPointerEvent()
                        if (e.changes.count { it.pressed } > 1) {
                            pinching = true
                            stroke.clear()
                            val z = e.calculateZoom()
                            val c = e.calculateCentroid() - area / 2f
                            val next = (scale * z).coerceIn(1f, 8f)
                            if (c.x.isFinite()) move = (move - c) * (next / scale) + c + e.calculatePan()
                            scale = next
                            val mx = max(0f, (image.width * k() - area.x) / 2 + 40)
                            val my = max(0f, (image.height * k() - area.y) / 2 + 40)
                            move = Offset(move.x.coerceIn(-mx, mx), move.y.coerceIn(-my, my))
                        } else if (!pinching) {
                            for (h in e.changes[0].historical) stroke += (h.position - origin()) / k()
                            stroke += (e.changes[0].position - origin()) / k()
                        }
                        e.changes.forEach { it.consume() }
                    } while (e.changes.any { it.pressed })
                    if (!pinching && stroke.isNotEmpty()) done(stroke.toList(), (6 + 44 * thick).dp.toPx() / k())
                }
            },
        ) {
            val k = fit * scale
            val o = Offset((size.width - image.width * k) / 2 + move.x, (size.height - image.height * k) / 2 + move.y)
            translate(o.x, o.y) {
                scale(k, k, Offset.Zero) {
                    drawImage(image)
                    if (stroke.isNotEmpty()) {
                        val path = Path().apply {
                            moveTo(stroke[0].x, stroke[0].y)
                            lineTo(stroke[0].x + 0.1f, stroke[0].y)
                            for (p in stroke) lineTo(p.x, p.y)
                        }
                        drawPath(path, Color(0x80E8593C), style = Stroke((6 + 44 * brush).dp.toPx() / k, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }
            }
        }
    }
}

// ---- erase marks ---------------------------------------------------------------------------

private val InkColor.label: String
    get() = when (this) {
        InkColor.BLUE -> "Blue ink"
        InkColor.RED -> "Red ink"
        InkColor.GREEN -> "Green ink"
        InkColor.ANY -> "All colours"
    }

private fun withoutInk(b: Bitmap, ink: InkColor, strength: Float): Bitmap = Images.repaint(b) { px, w, h ->
    val mask = Filters.inkMask(px, w, h, ink, strength)
    // The soft rim of a pen stroke is wider on a larger picture.
    Filters.fill(px, w, h, Filters.grow(mask, w, h, max(1, (min(w, h) / 620f).roundToInt())))
}

/** Takes handwriting in coloured ink off a printed page. */
@Composable
fun InkScreen(pageId: String) {
    val go = LocalGo.current
    val graph = LocalGraph.current
    val page = remember(pageId) { graph.library.shelf.value?.page(pageId) }
    if (page == null) {
        LaunchedEffect(Unit) { go.back() }
        return
    }
    var ink by rememberSaveable { mutableStateOf(InkColor.BLUE) }
    var strength by rememberSaveable { mutableFloatStateOf(0.5f) }
    var before by remember { mutableStateOf(false) }
    val source = graph.library.picture(page)
    val small by produceState<Bitmap?>(null, page) { value = withContext(Dispatchers.IO) { runCatching { Images.loadOwn(source, 1500) }.getOrNull() } }
    val after by produceState<ImageBitmap?>(null, small, ink, strength) {
        val b = small ?: return@produceState
        if (value != null) delay(120)
        value = withContext(Dispatchers.Default) { withoutInk(b.copy(Bitmap.Config.ARGB_8888, true), ink, strength).asImageBitmap() }
    }

    fun apply() = graph.jobs.start("Erasing the marks") {
        val b = withContext(Dispatchers.Default) { withoutInk(Images.loadOwn(source), ink, strength) }
        graph.studio.saveMarked(page, b)
        go.back()
    }

    Screen(
        "Erase Marks", go::back, closeIcon = true,
        actions = { MainButton("Done", Modifier.padding(end = 12.dp), Icons.Rounded.Check, enabled = after != null, onClick = ::apply) },
    ) {
        Box(Modifier.weight(1f).fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
            val image = if (before) small?.asImageBitmap() else after
            if (image == null) Spinner(size = 36.dp) else Image(image, if (before) "Before" else "After", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
        Tray {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                for (i in InkColor.entries) Chip(i.label, i == ink) { ink = i }
            }
            Knob("Strength", strength, 0f..1f) { strength = it }
            SoftButton(if (before) "Show the result" else "Show the original") { before = !before }
        }
    }
}
