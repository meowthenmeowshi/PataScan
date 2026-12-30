package com.patascan.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.HistoryEdu
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.createBitmap
import com.patascan.LocalGraph
import com.patascan.data.Page
import com.patascan.data.Signs
import com.patascan.engine.Images
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

val InkBlack = Color(0xFF16181A)
val InkBlue = Color(0xFF1B3FA0)
val InkRed = Color(0xFFC42B1C)

/** A signature or a piece of text lying on the page. Places and sizes are shares of the page. */
private class Mark(val picture: Bitmap, val signature: Boolean, at: Offset, width: Float) {
    val image: ImageBitmap = picture.asImageBitmap()
    val ratio = picture.height.toFloat() / picture.width
    var at by mutableStateOf(at)
    var width by mutableFloatStateOf(width)
    var angle by mutableFloatStateOf(0f)
}

/** The picture of a page while something is being drawn on it. */
@Composable
fun rememberPageImage(page: Page, side: Int = 1700): ImageBitmap? {
    val library = LocalGraph.current.library
    val image by produceState<ImageBitmap?>(null, page.id, page.rev) { value = Images.forScreen(library.picture(page), page.rev, side) }
    return image
}

@Composable
fun SignScreen(pageId: String) {
    val go = LocalGo.current
    val graph = LocalGraph.current
    val context = LocalContext.current
    val page = remember(pageId) { graph.library.shelf.value?.page(pageId) }
    if (page == null) {
        LaunchedEffect(Unit) { go.back() }
        return
    }
    val marks = remember { mutableStateListOf<Mark>() }
    var chosen by remember { mutableStateOf<Mark?>(null) }
    var drawing by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(graph.signs.files.isNotEmpty()) }
    var typing by remember { mutableStateOf(false) }
    val image = rememberPageImage(page)

    LaunchedEffect(Unit) { if (graph.signs.files.isEmpty()) drawing = true }

    fun put(b: Bitmap, signature: Boolean, width: Float) {
        // Signatures usually belong near the foot of the page; the next one goes a little higher.
        val m = Mark(b, signature, Offset(if (signature) 0.7f else 0.5f, (0.8f - 0.12f * (marks.size % 5)).coerceAtLeast(0.2f)), width)
        marks += m
        chosen = m
    }

    val photo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) graph.jobs.start("Lifting the signature") {
            val file = graph.studio.fetch(uri)
            try {
                val sign = withContext(Dispatchers.Default) { Signs.lift(Images.load(file, 1800)) }
                graph.signs.add(sign)
                put(sign, true, 0.34f)
            } finally {
                file.delete()
            }
        }
    }

    fun done() = graph.jobs.start("Saving the page") {
        val out = withContext(Dispatchers.Default) {
            val b = Images.loadOwn(graph.library.picture(page))
            val canvas = android.graphics.Canvas(b)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            for (m in marks) {
                val w = m.width * b.width
                val h = w * m.ratio
                canvas.save()
                canvas.translate(m.at.x * b.width, m.at.y * b.height)
                canvas.rotate(m.angle)
                canvas.drawBitmap(m.picture, null, RectF(-w / 2, -h / 2, w / 2, h / 2), paint)
                canvas.restore()
            }
            b
        }
        graph.studio.saveMarked(page, out, signed = marks.any { it.signature })
        go.back()
    }

    val leave = rememberLeave(marks.isNotEmpty(), "Leave without saving?", "What you put on the page is not saved yet.", "Leave", onLeave = go::back)
    Screen(
        "Sign", leave, closeIcon = true,
        actions = { MainButton("Done", Modifier.padding(end = 12.dp), Icons.Rounded.Check, enabled = marks.isNotEmpty(), onClick = ::done) },
        bottom = {
            BottomBar {
                BarItem(Icons.Rounded.HistoryEdu, "Signature") { if (graph.signs.files.isEmpty()) drawing = true else picking = true }
                BarItem(Icons.Rounded.TextFields, "Text") { typing = true }
                BarItem(Icons.Rounded.CalendarToday, "Date") { put(textPicture(today(context), InkBlue), false, 0.2f) }
                BarItem(Icons.Rounded.Delete, "Remove", enabled = chosen != null) {
                    marks.remove(chosen)
                    chosen = marks.lastOrNull()
                }
            }
        },
    ) {
        if (marks.isNotEmpty()) Hint("Drag to move. Pull the corner to resize and turn.", Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        if (image == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Spinner(size = 36.dp) } else {
            MarkBoard(image, marks, chosen, Modifier.weight(1f).fillMaxWidth(), { chosen = it }) {
                marks.remove(it)
                chosen = null
            }
        }
    }

    if (typing) TypeText({ typing = false }) { text, color -> put(textPicture(text, color), false, min(0.8f, 0.03f * text.lines().maxOf { it.length } + 0.05f)) }
    if (picking) SavedSigns({ picking = false }, onDraw = { drawing = true }, onPhoto = { go.safely { photo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } }) { put(it, true, 0.34f) }
    if (drawing) SignPad({ drawing = false }) { b ->
        drawing = false
        go.quietly { graph.signs.add(b) }
        put(b, true, 0.34f)
    }
}

/** The page with everything that lies on it. One finger moves, two fingers resize and turn. */
@Composable
private fun MarkBoard(image: ImageBitmap, marks: List<Mark>, chosen: Mark?, modifier: Modifier, onChoose: (Mark?) -> Unit, onRemove: (Mark) -> Unit) {
    val accent = Pata.colors.accent
    val current = rememberUpdatedState(chosen)
    val choose = rememberUpdatedState(onChoose)
    val remove = rememberUpdatedState(onRemove)
    BoxWithConstraints(modifier.padding(12.dp), contentAlignment = Alignment.Center) {
        val k = min(constraints.maxWidth.toFloat() / image.width, constraints.maxHeight.toFloat() / image.height)
        val w = image.width * k
        val h = image.height * k
        val density = LocalDensity.current
        Canvas(
            Modifier.size(with(density) { w.toDp() }, with(density) { h.toDp() }).semantics { contentDescription = "The page with your marks" }
                .pointerInput(image, w) {
                    val reach = 26.dp.toPx()

                    fun half(m: Mark) = Offset(m.width * w / 2, m.width * w * m.ratio / 2)
                    fun centre(m: Mark) = Offset(m.at.x * w, m.at.y * h)
                    fun turned(p: Offset, degrees: Float): Offset {
                        val a = degrees * PI.toFloat() / 180
                        return Offset(p.x * cos(a) - p.y * sin(a), p.x * sin(a) + p.y * cos(a))
                    }
                    val rim = RIM.toPx()
                    fun corner(m: Mark, sx: Int, sy: Int): Offset = centre(m) + turned(Offset((half(m).x + rim) * sx, (half(m).y + rim) * sy), m.angle)
                    fun hits(m: Mark, p: Offset): Boolean {
                        val q = turned(p - centre(m), -m.angle)
                        val s = half(m)
                        return abs(q.x) < max(s.x, reach) && abs(q.y) < max(s.y, reach)
                    }

                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val now = current.value
                        if (now != null && (corner(now, 1, -1) - down.position).getDistance() < reach) {
                            down.consume()
                            remove.value(now)
                            return@awaitEachGesture
                        }
                        if (now != null && (corner(now, 1, 1) - down.position).getDistance() < reach) {
                            val s = half(now) + Offset(rim, rim)
                            val rest = atan2(s.y, s.x) * 180 / PI.toFloat()
                            val length = hypot(s.x, s.y)
                            val width = now.width
                            // Where the finger took hold, seen from the corner itself.
                            val slip = corner(now, 1, 1) - down.position
                            do {
                                val e = awaitPointerEvent()
                                val p = e.changes[0].position + slip - centre(now)
                                now.width = (width * p.getDistance() / length).coerceIn(0.04f, 1.6f)
                                now.angle = snap(atan2(p.y, p.x) * 180 / PI.toFloat() - rest)
                                e.changes.forEach { it.consume() }
                            } while (e.changes.any { it.pressed })
                            return@awaitEachGesture
                        }
                        val m = now?.takeIf { hits(it, down.position) } ?: marks.lastOrNull { hits(it, down.position) }
                        choose.value(m)
                        if (m == null) return@awaitEachGesture
                        do {
                            val e = awaitPointerEvent()
                            val pan = e.calculatePan()
                            m.at = Offset((m.at.x + pan.x / w).coerceIn(0f, 1f), (m.at.y + pan.y / h).coerceIn(0f, 1f))
                            if (e.changes.count { it.pressed } > 1) {
                                m.width = (m.width * e.calculateZoom()).coerceIn(0.04f, 1.6f)
                                m.angle += e.calculateRotation()
                            }
                            e.changes.forEach { it.consume() }
                        } while (e.changes.any { it.pressed })
                        m.angle = snap(m.angle)
                    }
                },
        ) {
            drawImage(image, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
            for (m in marks) {
                val mw = m.width * size.width
                val mh = mw * m.ratio
                translate(m.at.x * size.width, m.at.y * size.height) {
                    rotate(m.angle, Offset.Zero) {
                        drawImage(m.image, dstOffset = IntOffset((-mw / 2).roundToInt(), (-mh / 2).roundToInt()), dstSize = IntSize(max(1, mw.roundToInt()), max(1, mh.roundToInt())))
                        if (m === chosen) {
                            // The frame stays clear of the mark, so that small ones are not hidden by the handles.
                            val rim = RIM.toPx()
                            val fx = mw / 2 + rim
                            val fy = mh / 2 + rim
                            drawRect(accent, Offset(-fx, -fy), Size(fx * 2, fy * 2), style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 9f))))
                            for ((x, y) in listOf(fx to -fy, fx to fy)) {
                                drawCircle(Color.White, 13.dp.toPx(), Offset(x, y))
                                drawCircle(accent, 11.5.dp.toPx(), Offset(x, y))
                            }
                            val r = 4.5.dp.toPx()
                            val s = 2.dp.toPx()
                            val a = Offset(fx, -fy)
                            drawLine(Color.White, a + Offset(-r, -r), a + Offset(r, r), s, StrokeCap.Round)
                            drawLine(Color.White, a + Offset(-r, r), a + Offset(r, -r), s, StrokeCap.Round)
                            val b = Offset(fx, fy)
                            drawLine(Color.White, b + Offset(-r, -r), b + Offset(r, r), s, StrokeCap.Round)
                            for ((p, d) in listOf(b + Offset(-r, -r) to 1f, b + Offset(r, r) to -1f)) {
                                drawLine(Color.White, p, p + Offset(d * r, 0f), s, StrokeCap.Round)
                                drawLine(Color.White, p, p + Offset(0f, d * r), s, StrokeCap.Round)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Room between a mark and the frame around it. */
private val RIM = 13.dp

/** Straightens a mark that is almost level. */
private fun snap(degrees: Float): Float {
    val d = ((degrees % 360) + 540) % 360 - 180
    val near = (d / 90).roundToInt() * 90f
    return if (abs(d - near) < 4f) near else d
}

/** Draws text on a see-through picture, large enough to stay sharp on the page. */
private fun textPicture(text: String, color: Color): Bitmap {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color.toArgb()
        textSize = 150f
    }
    val lines = text.lines()
    val wide = lines.maxOf { paint.measureText(it) }
    // A long line must not ask for a picture larger than the phone can draw.
    if (wide > 2400) paint.textSize *= 2400 / wide
    val m = paint.fontMetrics
    val step = m.descent - m.ascent
    val b = createBitmap(max(8, (lines.maxOf { paint.measureText(it) } + 24).roundToInt()), max(8, (step * lines.size + 8).roundToInt()))
    val canvas = android.graphics.Canvas(b)
    lines.forEachIndexed { i, l -> canvas.drawText(l, 12f, 4 - m.ascent + step * i, paint) }
    return b
}

@Composable
private fun TypeText(onClose: () -> Unit, onDone: (String, Color) -> Unit) {
    var color by remember { mutableStateOf(InkBlack) }
    AskText("Text on the page", hint = "Name, place, amount…", yes = "Add", onClose = onClose, extra = { ColorDots(listOf(InkBlack, InkBlue, InkRed), color, Modifier.padding(top = 14.dp)) { color = it } }) { onDone(it, color) }
}

@Composable
fun ColorDots(colors: List<Color>, current: Color, modifier: Modifier = Modifier, onPick: (Color) -> Unit) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        for (c in colors) Box(
            Modifier.size(34.dp).clip(CircleShape).border(2.dp, if (c == current) Pata.colors.accent else Color.Transparent, CircleShape)
                .clickable(role = Role.RadioButton) { onPick(c) }.semantics { contentDescription = colorName(c) }.padding(5.dp).clip(CircleShape).background(c)
                .border(1.dp, Pata.colors.line, CircleShape),
        )
    }
}

private fun colorName(c: Color) = when (c) {
    InkBlack -> "Black"
    InkBlue -> "Blue"
    InkRed -> "Red"
    Color.White -> "White"
    else -> "Grey"
}

@Composable
private fun SavedSigns(onClose: () -> Unit, onDraw: () -> Unit, onPhoto: () -> Unit, onPick: (Bitmap) -> Unit) {
    val signs = LocalGraph.current.signs
    val go = LocalGo.current
    var removing by remember { mutableStateOf<File?>(null) }
    Sheet(onClose, "Your signatures") {
        for (row in signs.files.chunked(2)) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp), Arrangement.spacedBy(10.dp)) {
            for (f in row) {
                val picture by produceState<Bitmap?>(null, f) { value = withContext(Dispatchers.IO) { runCatching { android.graphics.BitmapFactory.decodeFile(f.path) }.getOrNull() } }
                Box(
                    Modifier.weight(1f).aspectRatio(1.9f).clip(RoundedCornerShape(10.dp)).background(Color.White).border(1.dp, Pata.colors.line, RoundedCornerShape(10.dp))
                        .clickable(role = Role.Button, onClickLabel = "Use this signature") {
                            picture?.let {
                                onClose()
                                onPick(it)
                            }
                        },
                ) {
                    picture?.let { Image(it.asImageBitmap(), "Signature", Modifier.fillMaxSize().padding(14.dp), contentScale = ContentScale.Fit) }
                    Icon(
                        Icons.Rounded.Close, "Delete this signature",
                        Modifier.align(Alignment.TopEnd).clip(CircleShape).clickable { removing = f }.padding(8.dp).size(18.dp), tint = Color(0xFF6B7075),
                    )
                }
            }
            if (row.size == 1) Box(Modifier.weight(1f))
        }
        MenuRow(Icons.Rounded.Draw, "Draw a new signature") {
            onClose()
            onDraw()
        }
        MenuRow(Icons.Rounded.Image, "Take it from a photo", detail = "A signature on white paper works best") {
            onClose()
            onPhoto()
        }
    }
    removing?.let { f -> Confirm("Delete this signature?", "Pages that carry it already are not changed.", "Delete", danger = true, onClose = { removing = null }) { go.graph.signs.remove(f) } }
}

private class Ink(val color: Color, val width: Float) {
    val points = mutableStateListOf<Offset>()

    /** Runs through the middle of every pair of points, which rounds off the corners. */
    fun path() = Path().apply {
        val p = points
        if (p.isEmpty()) return@apply
        moveTo(p[0].x, p[0].y)
        if (p.size == 1) lineTo(p[0].x + 0.1f, p[0].y)
        for (i in 1 until p.size) {
            val mid = (p[i - 1] + p[i]) / 2f
            quadraticTo(p[i - 1].x, p[i - 1].y, mid.x, mid.y)
        }
        lineTo(p.last().x, p.last().y)
    }
}

/** A white sheet to sign on with a finger. */
@Composable
private fun SignPad(onClose: () -> Unit, onDone: (Bitmap) -> Unit) {
    val c = Pata.colors
    val inks = remember { mutableStateListOf<Ink>() }
    var color by remember { mutableStateOf(InkBlack) }
    var width by remember { mutableFloatStateOf(0.5f) }
    var area by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    BackHandler(onBack = onClose)

    fun save() {
        if (inks.isEmpty() || area.width == 0) return
        val k = 1800f / area.width
        val b = createBitmap(1800, max(1, (area.height * k).roundToInt()))
        val canvas = android.graphics.Canvas(b)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        canvas.scale(k, k)
        for (i in inks) {
            paint.color = i.color.toArgb()
            paint.strokeWidth = i.width
            canvas.drawPath(i.path().asAndroidPath(), paint)
        }
        Signs.trim(b)?.let(onDone)
    }

    Box(Modifier.fillMaxSize().blockTouches()) {
        Screen(
            "Draw your signature", onClose, closeIcon = true,
            actions = { MainButton("Use", Modifier.padding(end = 12.dp), Icons.Rounded.Check, enabled = inks.isNotEmpty(), onClick = ::save) },
        ) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.fillMaxWidth().heightIn(max = 420.dp).aspectRatio(1f).clip(RoundedCornerShape(14.dp)).background(Color.White).border(1.dp, c.line, RoundedCornerShape(14.dp))) {
                    if (inks.isEmpty()) Label("Sign here with your finger", Modifier.align(Alignment.Center), color = Color(0xFF9AA0A6), size = 16.sp)
                    Canvas(
                        Modifier.fillMaxSize().onSizeChanged { area = it }.semantics { contentDescription = "Signing area" }.pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                val ink = Ink(color, with(density) { (2f + width * 6f).dp.toPx() })
                                ink.points += down.position
                                inks += ink
                                down.consume()
                                do {
                                    val e = awaitPointerEvent()
                                    val p = e.changes.firstOrNull { it.id == down.id } ?: break
                                    // Fast strokes arrive as bundles of points; all of them count.
                                    for (h in p.historical) ink.points += h.position
                                    if (p.positionChange() != Offset.Zero) ink.points += p.position
                                    p.consume()
                                } while (p.pressed)
                            }
                        },
                    ) {
                        drawLine(Color(0xFFD5D9DD), Offset(size.width * 0.08f, size.height * 0.72f), Offset(size.width * 0.92f, size.height * 0.72f), 1.5.dp.toPx())
                        for (i in inks) drawPath(i.path(), i.color, style = Stroke(i.width, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }
            }
            Tray {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    ColorDots(listOf(InkBlack, InkBlue, InkRed), color, Modifier.weight(1f)) { color = it }
                    IconAction(Icons.AutoMirrored.Rounded.Undo, "Undo the last stroke", enabled = inks.isNotEmpty()) { inks.removeAt(inks.lastIndex) }
                    IconAction(Icons.Rounded.Delete, "Clear", enabled = inks.isNotEmpty()) { inks.clear() }
                }
                Knob("Thickness", width, 0f..1f) { width = it }
            }
        }
    }
}

/** Today in the order the phone's language uses, with all four digits of the year, as on a signed paper. */
private fun today(context: Context): String {
    val locale = context.resources.configuration.locales[0]
    return SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "ddMMyyyy"), locale).format(Date())
}
