package com.patascan.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.FilterVintage
import androidx.compose.material.icons.rounded.RotateLeft
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.patascan.LocalGraph
import com.patascan.core.imaging.Filters
import com.patascan.core.imaging.Pt
import com.patascan.core.imaging.Quad
import com.patascan.core.imaging.ScanFilter
import com.patascan.core.imaging.Tuning
import com.patascan.data.Page
import com.patascan.engine.Images
import com.patascan.engine.PageFinder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

/** Crop, filter and fine tuning of a single page. Always starts again from the original photo. */
@Composable
fun EditScreen(pageId: String, startTab: Int) {
    val go = LocalGo.current
    val graph = LocalGraph.current
    val shelf = graph.library.shelf.value
    val page = remember(pageId) { shelf?.page(pageId) }
    if (page == null) {
        LaunchedEffect(Unit) { go.back() }
        return
    }
    val siblings = remember(pageId) { (shelf?.draft?.pages?.takeIf { l -> l.any { it.id == pageId } } ?: shelf?.docs?.firstOrNull { d -> d.pages.any { it.id == pageId } }?.pages).orEmpty().filter { it.id != pageId } }
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(startTab) }

    // The outline is edited as it appears on screen, that is after turning.
    var turns by remember { mutableIntStateOf(page.rotation / 90) }
    var quad by remember { mutableStateOf((page.quad ?: Quad.full(1f, 1f)).turned(page.rotation / 90)) }
    var filter by remember { mutableStateOf(page.filter) }
    var tuning by remember { mutableStateOf(page.tuning) }
    var everywhere by remember { mutableStateOf(false) }

    val photo by produceState<Bitmap?>(null, pageId) {
        value = withContext(Dispatchers.IO) { runCatching { Images.loadOwn(graph.library.photo(pageId), 2000) }.getOrNull() }
        if (value == null) {
            go.say("The original photo of this page is missing")
            go.back()
        }
    }

    fun result(): Page {
        val q = quad.turned(-turns)
        val whole = q.corners.zip(Quad.full(1f, 1f).corners).all { (a, b) -> a.distanceTo(b) < 0.002f }
        return page.copy(quad = if (whole) null else q, rotation = (turns % 4) * 90, filter = filter, tuning = tuning)
    }

    val changed = result().let { it.quad != page.quad || it.rotation != page.rotation || it.filter != page.filter || it.tuning != page.tuning } || (everywhere && siblings.isNotEmpty())
    var warning by remember { mutableStateOf(false) }

    fun apply() = graph.jobs.start("Updating the page") {
        val next = result()
        graph.studio.remake(next)
        if (everywhere) {
            val shelfNow = graph.library.ready()
            // Pages with a signature or other marks keep them.
            val others = siblings.mapNotNull { shelfNow.page(it.id) }.filter { it.ready && !it.marked && (it.filter != filter || it.tuning != tuning) }
            others.forEachIndexed { i, p ->
                at((i + 1f) / (others.size + 1), "Page ${i + 2} of ${others.size + 1}")
                graph.studio.remake(p.copy(filter = filter, tuning = tuning))
            }
        }
        go.back()
    }

    val leave = rememberLeave(changed, "Discard the changes?", "The page stays as it was before.", onLeave = go::back)
    if (warning) Confirm("Start again from the photo?", "This page has a signature, watermark or erased parts. Changing the crop or filter removes them.", "Continue", danger = true, onClose = { warning = false }, onYes = ::apply)

    Screen(
        "Edit page", leave, closeIcon = true,
        actions = { MainButton("Done", Modifier.padding(end = 12.dp), Icons.Rounded.Check) { if (!changed) go.back() else if (page.marked) warning = true else apply() } },
        bottom = {
            BottomBar {
                for ((i, t) in listOf(Icons.Rounded.Crop to "Crop", Icons.Rounded.FilterVintage to "Filter", Icons.Rounded.Tune to "Adjust").withIndex()) {
                    BarItem(t.first, t.second, Modifier.weight(1f), tint = if (tab == i) Pata.colors.accentText else Pata.colors.text) { tab = i }
                }
            }
        },
    ) {
        val p = photo
        if (p == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Spinner(size = 36.dp) }
        } else if (tab == 0) {
            val shown = remember(p, turns) { Images.turn(p, turns * 90).asImageBitmap() }
            CropBoard(shown, quad, Modifier.weight(1f).fillMaxWidth()) { quad = it }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), Arrangement.SpaceEvenly) {
                BarItem(Icons.Rounded.RotateLeft, "Left") {
                    turns = (turns + 3) % 4
                    quad = quad.turned(3)
                }
                BarItem(Icons.Rounded.RotateRight, "Right") {
                    turns = (turns + 1) % 4
                    quad = quad.turned(1)
                }
                BarItem(Icons.Rounded.AutoAwesome, "Find edges") {
                    scope.launch {
                        val found = withContext(Dispatchers.Default) { PageFinder.find(p) }
                        if (found != null) quad = found.turned(turns) else go.say("No clear page edges in this photo. Drag the corners by hand.")
                    }
                }
                BarItem(Icons.Rounded.CropFree, "Whole photo") { quad = Quad.full(1f, 1f) }
            }
        } else {
            // Flattened copies at two sizes: one for the large picture, one for the row of filters.
            val flat by produceState<Bitmap?>(null, p, quad, turns) {
                value = withContext(Dispatchers.Default) { Images.turn(Images.straighten(p, quad.turned(-turns), 1300), turns * 90) }
            }
            val preview by produceState<ImageBitmap?>(null, flat, filter, tuning) {
                val b = flat ?: return@produceState
                if (value != null) delay(50)
                value = withContext(Dispatchers.Default) { filtered(b, filter, tuning) }
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                preview?.let { Image(it, "Preview", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) } ?: Spinner(size = 36.dp)
            }
            if (tab == 1) {
                val small = remember(flat) { flat?.let { Images.shrink(it, 260) } }
                LazyRow(Modifier.fillMaxWidth().padding(top = 4.dp), contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(ScanFilter.entries) { f -> FilterTile(f, small, f == filter) { filter = f } }
                }
                if (siblings.isNotEmpty()) Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(8.dp)).clickable(role = Role.Checkbox) { everywhere = !everywhere }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CheckMark(everywhere)
                    Label("Use this filter on all ${siblings.size + 1} pages", Modifier.padding(start = 10.dp), size = 14.5.sp)
                } else Box(Modifier.height(10.dp))
            } else {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
                    Knob("Brightness", tuning.brightness) { tuning = tuning.copy(brightness = it) }
                    Knob("Contrast", tuning.contrast) { tuning = tuning.copy(contrast = it) }
                    Knob("Sharpness", tuning.sharpness) { tuning = tuning.copy(sharpness = it) }
                    SoftButton("Reset", Modifier.align(Alignment.End).padding(bottom = 6.dp), enabled = !tuning.isNeutral) { tuning = Tuning() }
                }
            }
        }
    }
}

private fun filtered(b: Bitmap, filter: ScanFilter, tuning: Tuning): ImageBitmap {
    if (filter == ScanFilter.ORIGINAL && tuning.isNeutral) return b.asImageBitmap()
    return Images.repaint(b.copy(Bitmap.Config.ARGB_8888, true)) { px, w, h -> Filters.apply(px, w, h, filter, tuning) }.asImageBitmap()
}

@Composable
private fun FilterTile(f: ScanFilter, small: Bitmap?, on: Boolean, onPick: () -> Unit) {
    val c = Pata.colors
    val picture by produceState<ImageBitmap?>(null, small) { value = small?.let { b -> withContext(Dispatchers.Default) { filtered(b, f, Tuning()) } } }
    Column(Modifier.width(74.dp).clip(RoundedCornerShape(8.dp)).clickable(role = Role.RadioButton, onClick = onPick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(74.dp, 90.dp).clip(RoundedCornerShape(8.dp)).background(c.raised).border(if (on) 2.4.dp else 0.dp, if (on) c.accent else Color.Transparent, RoundedCornerShape(8.dp))) {
            picture?.let { Image(it, null, Modifier.fillMaxSize(), alignment = Alignment.TopCenter, contentScale = ContentScale.Crop) }
        }
        Label(f.label, Modifier.padding(vertical = 5.dp), size = 12.5.sp, color = if (on) c.accentText else c.soft, lines = 1)
    }
}

@Composable
fun Knob(label: String, value: Float, range: ClosedFloatingPointRange<Float> = -1f..1f, show: (Float) -> String = { "${(it * 100).roundToInt()}" }, onChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Label(label, Modifier.width(88.dp), size = 14.5.sp)
        Slider(
            value, { v -> onChange(if (range.start < 0 && kotlin.math.abs(v) < 0.04f) 0f else v) }, Modifier.weight(1f).semantics { contentDescription = label }, valueRange = range,
            colors = SliderDefaults.colors(thumbColor = Pata.colors.accent, activeTrackColor = Pata.colors.accent, inactiveTrackColor = Pata.colors.raised),
        )
        Label(show(value), Modifier.width(44.dp).padding(start = 8.dp), size = 13.sp, color = Pata.colors.soft, lines = 1)
    }
}

/** The photo with an outline whose corners and sides can be dragged. A lens shows the spot under the finger. */
@Composable
fun CropBoard(photo: ImageBitmap, quad: Quad, modifier: Modifier = Modifier, onChange: (Quad) -> Unit) {
    val now by rememberUpdatedState(quad)
    val change by rememberUpdatedState(onChange)
    var held by remember { mutableStateOf<Int?>(null) }
    val accent = Pata.colors.accent
    val density = LocalDensity.current

    BoxWithConstraints(modifier) {
        val margin = with(density) { 26.dp.toPx() }
        val areaW = constraints.maxWidth.toFloat()
        val areaH = constraints.maxHeight.toFloat()
        val k = min((areaW - margin * 2) / photo.width, (areaH - margin * 2) / photo.height)
        val w = photo.width * k
        val h = photo.height * k
        val x0 = (areaW - w) / 2
        val y0 = (areaH - h) / 2
        fun screen(p: Pt) = Offset(x0 + p.x * w, y0 + p.y * h)

        Canvas(
            Modifier.fillMaxSize().semantics { contentDescription = "Page outline. Drag the corners to fit the paper." }.pointerInput(photo, w, h) {
                val reach = 44.dp.toPx()
                detectDragGestures(
                    onDragStart = { at ->
                        val spots = now.corners.map(::screen)
                        val sides = (0..3).map { (spots[it] + spots[(it + 1) % 4]) / 2f }
                        val corner = spots.indices.minBy { (spots[it] - at).getDistance() }
                        val side = sides.indices.minBy { (sides[it] - at).getDistance() }
                        held = when {
                            (spots[corner] - at).getDistance() < reach -> corner
                            (sides[side] - at).getDistance() < reach -> 4 + side
                            else -> null
                        }
                    },
                    onDragEnd = { held = null }, onDragCancel = { held = null },
                ) { event, by ->
                    val i = held ?: return@detectDragGestures
                    event.consume()
                    val d = Pt(by.x / w, by.y / h)
                    fun moved(p: Pt) = Pt((p.x + d.x).coerceIn(0f, 1f), (p.y + d.y).coerceIn(0f, 1f))
                    val c = now.corners
                    val next = if (i < 4) now.with(i, moved(c[i])) else {
                        val a = i - 4
                        val b = (a + 1) % 4
                        now.with(a, moved(c[a])).with(b, moved(c[b]))
                    }
                    if (next.isConvex() && next.area() > 0.01f) change(next)
                }
            },
        ) {
            drawImage(photo, dstOffset = IntOffset(x0.roundToInt(), y0.roundToInt()), dstSize = IntSize(w.roundToInt(), h.roundToInt()))
            val c = now.corners.map(::screen)
            val shape = Path().apply {
                moveTo(c[0].x, c[0].y)
                for (i in 1..3) lineTo(c[i].x, c[i].y)
                close()
            }
            val rest = Path().apply { addRect(androidx.compose.ui.geometry.Rect(x0, y0, x0 + w, y0 + h)) }
            drawPath(Path().apply { op(rest, shape, PathOperation.Difference) }, Color.Black.copy(alpha = 0.45f))
            drawPath(shape, accent, style = Stroke(2.dp.toPx()))
            for (i in 0..3) {
                val a = c[i]
                val b = c[(i + 1) % 4]
                val m = (a + b) / 2f
                val along = (b - a).let { it / it.getDistance().coerceAtLeast(1f) } * 13.dp.toPx()
                drawLine(Color.White, m - along, m + along, 7.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
                drawLine(accent, m - along, m + along, 4.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
            }
            c.forEachIndexed { i, p ->
                drawCircle(Color.White, (if (held == i) 13 else 11).dp.toPx(), p)
                drawCircle(accent, (if (held == i) 10 else 8).dp.toPx(), p)
            }
            held?.takeIf { it < 4 }?.let { lens(photo, now.corners[it], c, x0, y0, w, h, it, accent) }
        }
    }
}

private fun DrawScope.lens(photo: ImageBitmap, corner: Pt, c: List<Offset>, x0: Float, y0: Float, w: Float, h: Float, index: Int, accent: Color) {
    val r = 58.dp.toPx()
    val zoom = 2.2f
    val p = c[index]
    // Out of the way of the finger, on the other side of the screen.
    val centre = Offset(if (p.x < size.width / 2) size.width - r - 10.dp.toPx() else r + 10.dp.toPx(), r + 10.dp.toPx())
    val circle = Path().apply { addOval(androidx.compose.ui.geometry.Rect(centre, r)) }
    clipPath(circle) {
        drawRect(Color.Black, centre - Offset(r, r), Size(r * 2, r * 2))
        val left = centre.x - corner.x * w * zoom
        val top = centre.y - corner.y * h * zoom
        drawImage(photo, dstOffset = IntOffset(left.roundToInt(), top.roundToInt()), dstSize = IntSize((w * zoom).roundToInt(), (h * zoom).roundToInt()))
        for (other in listOf(c[(index + 1) % 4], c[(index + 3) % 4])) drawLine(accent, centre, centre + (other - p) * zoom, 2.dp.toPx())
        drawCircle(accent, 3.dp.toPx(), centre)
    }
    drawCircle(Color.White, r, centre, style = Stroke(2.5.dp.toPx()))
}
