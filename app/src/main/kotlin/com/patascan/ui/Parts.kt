package com.patascan.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.patascan.LocalGraph
import com.patascan.data.Page
import com.patascan.engine.Images
import java.io.File
import kotlin.math.floor

// Small building blocks shared by all screens.

/** True on narrow phones and where the letters are set large. Some words then have to be smaller to stay in one piece. */
@Composable
fun tight() = LocalDensity.current.fontScale > 1.05f || LocalConfiguration.current.screenWidthDp < 350

@Composable
fun Label(
    text: String,
    modifier: Modifier = Modifier,
    size: TextUnit = 15.sp,
    color: Color = Pata.colors.text,
    weight: FontWeight = FontWeight.Normal,
    lines: Int = Int.MAX_VALUE,
    align: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    /** Gets smaller where the place is too narrow, instead of losing its end. */
    fit: Boolean = false,
) = Text(
    text, modifier, color = color, autoSize = if (fit && tight()) TextAutoSize.StepBased(size * 0.6f, size, 0.5.sp) else null, fontSize = size, fontWeight = weight, letterSpacing = 0.sp, maxLines = lines, overflow = TextOverflow.Ellipsis,
    textAlign = align, lineHeight = if (lineHeight == TextUnit.Unspecified) size * 1.32f else lineHeight,
)

@Composable
fun IconAction(icon: ImageVector, label: String, modifier: Modifier = Modifier, tint: Color = Pata.colors.text, size: Dp = 24.dp, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick, modifier, enabled) {
        Icon(icon, label, Modifier.size(size), tint = if (enabled) tint else tint.copy(alpha = 0.35f))
    }
}

/** A screen with a title bar, scroll-free body and an optional bar at the bottom. */
@Composable
fun Screen(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    closeIcon: Boolean = false,
    onTitle: (() -> Unit)? = null,
    /** Off while another header, such as the one for ticked pages, takes its place. */
    showBar: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
    bottom: (@Composable () -> Unit)? = null,
    body: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxSize().background(Pata.colors.ground)) {
        if (showBar) Row(
            Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 56.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                IconAction(if (closeIcon) Icons.Rounded.Close else Icons.AutoMirrored.Rounded.ArrowBack, if (closeIcon) "Close" else "Back", onClick = onBack)
            } else {
                Spacer(Modifier.size(12.dp))
            }
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                    .then(if (onTitle != null) Modifier.clickable(onClickLabel = "Rename", onClick = onTitle) else Modifier)
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            ) {
                Label(title, size = 19.sp, weight = FontWeight.Medium, lines = 1, fit = subtitle == null)
                if (subtitle != null) Label(subtitle, size = 12.5.sp, color = Pata.colors.soft, lines = 1)
            }
            actions()
        }
        Column(Modifier.weight(1f).fillMaxWidth(), content = body)
        if (bottom != null) bottom() else Spacer(Modifier.windowInsetsPadding(WindowInsets.navigationBars))
    }
}

/** The bar at the bottom of a screen, clear of the system's own buttons. */
@Composable
fun BottomBar(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Column(modifier.fillMaxWidth().background(Pata.colors.sheet)) {
        Box(Modifier.fillMaxWidth().height(0.8.dp).background(Pata.colors.line))
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically, content = content,
        )
    }
}

/** Tools that together may be wider than the phone. The last one in sight is then cut in half, which shows that there are more. */
@Composable
fun LongBar(tools: @Composable (Modifier) -> Unit) = BoxWithConstraints {
    val inSight = floor(maxWidth / 62.dp - 0.5f) + 0.5f
    val each = Modifier.widthIn(min = maxWidth / inSight)
    Row(Modifier.horizontalScroll(rememberScrollState())) { tools(each) }
}

/** An icon with a word below it. */
@Composable
fun BarItem(icon: ImageVector, label: String, modifier: Modifier = Modifier, tint: Color = Pata.colors.text, enabled: Boolean = true, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(10.dp)).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .widthIn(min = 58.dp).padding(horizontal = 4.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val c = if (enabled) tint else tint.copy(alpha = 0.35f)
        Icon(icon, null, Modifier.size(24.dp), tint = c)
        Label(label, Modifier.padding(top = 3.dp), size = 12.sp, color = c, lines = 1)
    }
}

@Composable
fun MainButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, color: Color = Pata.colors.accent, onClick: () -> Unit) {
    Row(
        modifier.clip(RoundedCornerShape(10.dp)).background(if (enabled) color else Pata.colors.raised)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).heightIn(min = 46.dp).padding(horizontal = 18.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        val c = if (enabled) Color.White else Pata.colors.faint
        if (icon != null) Icon(icon, null, Modifier.padding(end = 8.dp).size(20.dp), tint = c)
        Label(text, size = 15.5.sp, color = c, weight = FontWeight.Medium, lines = 1)
    }
}

@Composable
fun SoftButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        modifier.clip(RoundedCornerShape(6.dp)).background(Pata.colors.raised)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).heightIn(min = 34.dp).padding(horizontal = if (tight()) 6.dp else 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.padding(end = 6.dp).size(18.dp), tint = Pata.colors.accentText)
        Label(text, size = 14.sp, lines = 1, fit = true, color = if (enabled) Pata.colors.text else Pata.colors.faint)
    }
}

@Composable
fun Chip(text: String, selected: Boolean, modifier: Modifier = Modifier, icon: ImageVector? = null, onClick: () -> Unit) {
    val c = Pata.colors
    Row(
        modifier.clip(CircleShape).background(if (selected) c.accent.copy(alpha = 0.18f) else c.raised.copy(alpha = if (c.dark) 0.6f else 1f))
            .border(BorderStroke(1.dp, if (selected) c.accent else Color.Transparent), CircleShape)
            .clickable(role = Role.RadioButton, onClick = onClick).padding(horizontal = if (tight()) 11.dp else 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.padding(end = 6.dp).size(17.dp), tint = if (selected) c.accentText else c.soft)
        Label(text, size = 13.5.sp, color = if (selected) c.accentText else c.text, lines = 1, fit = true)
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Pata.colors.sheet), content = content)
}

/** One line of a settings card or a bottom sheet. */
@Composable
fun MenuRow(
    icon: ImageVector?,
    label: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    value: String? = null,
    tint: Color = Pata.colors.text,
    arrow: Boolean = false,
    trailing: @Composable (() -> Unit)? = null,
    onClick: (() -> Unit)?,
) {
    Row(
        modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 50.dp).padding(horizontal = 20.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.padding(end = 20.dp).size(23.dp), tint = tint)
        Column(Modifier.weight(1f)) {
            Label(label, size = 16.sp, color = tint)
            if (detail != null) Label(detail, size = 13.sp, color = Pata.colors.soft)
        }
        if (value != null) Label(value, Modifier.padding(start = 10.dp), size = 14.sp, color = Pata.colors.soft, lines = 1)
        trailing?.invoke()
        if (arrow) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.padding(start = 2.dp).size(20.dp), tint = Pata.colors.faint)
    }
}

@Composable
fun SwitchRow(icon: ImageVector?, label: String, detail: String?, on: Boolean, onChange: (Boolean) -> Unit) {
    MenuRow(icon, label, detail = detail, trailing = {
        Switch(
            on, onChange, Modifier.padding(start = 12.dp),
            colors = SwitchDefaults.colors(
                checkedTrackColor = Pata.colors.accent, checkedThumbColor = Color.White,
                uncheckedTrackColor = Pata.colors.raised, uncheckedThumbColor = Pata.colors.faint, uncheckedBorderColor = Pata.colors.faint,
            ),
        )
    }, onClick = { onChange(!on) })
}

@Composable
fun SearchBox(text: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, hint: String = "Search", focus: Boolean = false) {
    val c = Pata.colors
    val requester = remember { FocusRequester() }
    Row(
        modifier.clip(RoundedCornerShape(8.dp)).background(c.field).heightIn(min = 42.dp).padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, Modifier.size(22.dp), tint = c.soft)
        Box(Modifier.weight(1f).padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
            if (text.isEmpty()) Label(hint, size = 16.sp, color = c.faint, lines = 1)
            BasicTextField(
                text, onChange, Modifier.fillMaxWidth().focusRequester(requester).semantics { contentDescription = hint },
                textStyle = TextStyle(color = c.text, fontSize = 16.sp), singleLine = true, cursorBrush = SolidColor(c.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            )
        }
        if (text.isNotEmpty()) IconAction(Icons.Rounded.Close, "Clear", Modifier.size(36.dp), tint = c.soft, size = 18.dp) { onChange("") }
    }
    if (focus) LaunchedEffect(Unit) { requester.requestFocus() }
}

/** Looks like [SearchBox] but only opens the search screen. */
@Composable
fun SearchDoor(modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = Pata.colors
    Row(
        modifier.clip(RoundedCornerShape(8.dp)).background(c.field).clickable(role = Role.Button, onClick = onClick).heightIn(min = 38.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, Modifier.size(21.dp), tint = c.soft)
        Label("Search", Modifier.padding(start = 10.dp), size = 16.sp, color = c.faint, lines = 1)
    }
}

@Composable
fun CheckMark(on: Boolean, modifier: Modifier = Modifier, size: Dp = 20.dp) {
    val c = Pata.colors
    Box(
        modifier.size(size).clip(RoundedCornerShape(4.dp)).background(if (on) c.accent else Color.Transparent)
            .border(1.4.dp, if (on) c.accent else c.faint, RoundedCornerShape(4.dp)),
        contentAlignment = Alignment.Center,
    ) { if (on) Icon(Icons.Rounded.Check, null, Modifier.size(size * 0.8f), tint = Color.White) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(onClose: () -> Unit, title: String? = null, detail: String? = null, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Pata.colors.sheet,
        contentColor = Pata.colors.text, shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
    ) {
        Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState())) {
            if (title != null) Label(title, Modifier.padding(horizontal = 20.dp), size = 18.sp, weight = FontWeight.Medium, lines = 2)
            if (detail != null) Label(detail, Modifier.padding(horizontal = 20.dp, vertical = 2.dp), size = 13.5.sp, color = Pata.colors.soft)
            if (title != null) Spacer(Modifier.height(8.dp))
            content()
        }
        // A message at the bottom of the screen would be hidden behind this sheet.
        SnackbarHost(LocalGo.current.bar)
        Spacer(Modifier.navigationBarsPadding().height(12.dp))
    }
}

@Composable
fun Confirm(title: String, text: String, yes: String, danger: Boolean = false, no: String = "Cancel", onNo: (() -> Unit)? = null, onClose: () -> Unit, onYes: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose, containerColor = Pata.colors.sheet, titleContentColor = Pata.colors.text, textContentColor = Pata.colors.soft,
        title = { Text(title, fontSize = 19.sp) }, text = { Text(text, fontSize = 15.sp, lineHeight = 21.sp) },
        confirmButton = {
            TextButton({ onClose(); onYes() }, colors = ButtonDefaults.textButtonColors(contentColor = if (danger) Pata.colors.danger else Pata.colors.accentText)) {
                Text(yes, fontSize = 15.sp)
            }
        },
        dismissButton = {
            TextButton({ onClose(); onNo?.invoke() }, colors = ButtonDefaults.textButtonColors(contentColor = Pata.colors.soft)) { Text(no, fontSize = 15.sp) }
        },
    )
}

/** Asks for a line of text, such as a new name or a password. */
@Composable
fun AskText(
    title: String,
    start: String = "",
    hint: String = "",
    detail: String? = null,
    yes: String = "Save",
    secret: Boolean = false,
    allowEmpty: Boolean = false,
    extra: @Composable () -> Unit = {},
    onClose: () -> Unit,
    onCancel: () -> Unit = onClose,
    onDone: (String) -> Unit,
) {
    var value by remember { mutableStateOf(TextFieldValue(start, TextRange(0, start.length))) }
    var visible by remember { mutableStateOf(!secret) }
    val requester = remember { FocusRequester() }
    val ok = allowEmpty || value.text.isNotBlank()
    fun done() {
        if (!ok) return
        onClose()
        onDone(if (secret) value.text else value.text.trim())
    }
    AlertDialog(
        onDismissRequest = onCancel, containerColor = Pata.colors.sheet, titleContentColor = Pata.colors.text, textContentColor = Pata.colors.soft,
        title = { Text(title, fontSize = 19.sp) },
        text = {
            Column {
                if (detail != null) Text(detail, Modifier.padding(bottom = 12.dp), fontSize = 14.sp, lineHeight = 20.sp)
                OutlinedTextField(
                    value, { value = it }, Modifier.fillMaxWidth().focusRequester(requester), singleLine = true,
                    placeholder = { Text(hint) },
                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        capitalization = if (secret) KeyboardCapitalization.None else KeyboardCapitalization.Sentences,
                        keyboardType = if (secret) KeyboardType.Password else KeyboardType.Text, imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { done() }),
                )
                if (secret) {
                    Row(
                        Modifier.padding(top = 8.dp).clip(RoundedCornerShape(6.dp)).clickable { visible = !visible }.padding(vertical = 6.dp, horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CheckMark(visible, size = 18.dp)
                        Label("Show the password", Modifier.padding(start = 10.dp), size = 14.sp)
                    }
                }
                extra()
            }
        },
        confirmButton = { TextButton(::done, enabled = ok, colors = ButtonDefaults.textButtonColors(contentColor = Pata.colors.accentText)) { Text(yes, fontSize = 15.sp) } },
        dismissButton = { TextButton(onCancel, colors = ButtonDefaults.textButtonColors(contentColor = Pata.colors.soft)) { Text("Cancel", fontSize = 15.sp) } },
    )
    LaunchedEffect(Unit) { requester.requestFocus() }
}

/** A list of choices with the current one marked. */
@Composable
fun <T> Choose(title: String, options: List<T>, current: T, name: (T) -> String, detail: (T) -> String? = { null }, onClose: () -> Unit, onPick: (T) -> Unit) {
    Sheet(onClose, title) {
        for (o in options) {
            MenuRow(null, name(o), detail = detail(o), tint = if (o == current) Pata.colors.accentText else Pata.colors.text, trailing = {
                if (o == current) Icon(Icons.Rounded.Check, "Chosen", Modifier.size(22.dp), tint = Pata.colors.accentText)
            }) {
                onClose()
                onPick(o)
            }
        }
    }
}

@Composable
fun Empty(icon: ImageVector, title: String, text: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) {
    Column(modifier.fillMaxWidth().padding(horizontal = 36.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(52.dp), tint = Pata.colors.faint)
        Label(title, Modifier.padding(top = 14.dp), size = 17.sp, weight = FontWeight.Medium, align = TextAlign.Center)
        Label(text, Modifier.padding(top = 6.dp, bottom = 18.dp), size = 14.sp, color = Pata.colors.soft, align = TextAlign.Center)
        action()
    }
}

/** A picture from a file. While a changed version loads, the previous one stays on screen. */
@Composable
fun Picture(file: File, rev: Int, maxSide: Int, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Fit, align: Alignment = Alignment.Center, label: String? = null) {
    var image by remember(file.path) { mutableStateOf(Images.cached(file, rev, maxSide)) }
    LaunchedEffect(file.path, rev, maxSide) { Images.forScreen(file, rev, maxSide)?.let { image = it } }
    val now = image
    if (now != null) Image(now, label, modifier, align, scale) else Box(modifier)
}

@Composable
fun Thumb(page: Page, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Crop) {
    val library = LocalGraph.current.library
    val whole = scale == ContentScale.Fit
    // A page that is shown whole seldom fills the frame, and grey strips beside it would look like a part of it.
    val ground = if (whole && page.ready) Color.Transparent else if (Pata.colors.dark) Color(0xFF3A3A3C) else Color(0xFFE9EBED)
    Box(modifier.background(ground)) {
        if (page.ready) Picture(library.thumb(page.id), page.rev, 640, Modifier.fillMaxSize(), scale, if (whole) Alignment.Center else Alignment.TopCenter)
        else Spinner(Modifier.align(Alignment.Center))
    }
}

@Composable
fun Spinner(modifier: Modifier = Modifier, size: Dp = 26.dp) =
    androidx.compose.material3.CircularProgressIndicator(modifier.size(size), color = Pata.colors.accent, strokeWidth = 2.6.dp)

/** Keeps taps from reaching whatever lies below: a layer that listens for touches hides the layers under it. */
fun Modifier.blockTouches(): Modifier = pointerInput(Unit) {}

/** A short line of advice at the top of a screen. */
@Composable
fun Hint(text: String, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxWidth(), color = Pata.colors.accent.copy(alpha = 0.14f), shape = RoundedCornerShape(10.dp)) {
        Label(text, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), size = 13.5.sp)
    }
}

@Composable
fun Tray(modifier: Modifier = Modifier, padding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 12.dp), content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().background(Pata.colors.sheet).padding(padding), content = content)
}

/** Returns what the close button should do. With unsaved work it asks first, as does the back gesture. */
@Composable
fun rememberLeave(unsaved: Boolean, title: String, text: String, yes: String = "Discard", onLeave: () -> Unit): () -> Unit {
    var asking by remember { mutableStateOf(false) }
    BackHandler(unsaved) { asking = true }
    if (asking) Confirm(title, text, yes, danger = true, no = "Keep editing", onClose = { asking = false }, onYes = onLeave)
    return { if (unsaved) asking = true else onLeave() }
}

@Composable
fun BoxScope.Veil(visible: Boolean) {
    if (visible) Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.35f)).blockTouches(), contentAlignment = Alignment.Center) { Spinner(size = 38.dp) }
}
