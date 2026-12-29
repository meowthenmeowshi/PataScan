package com.patascan.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AccessTimeFilled
import androidx.compose.material.icons.rounded.AccountBox
import androidx.compose.material.icons.rounded.Approval
import androidx.compose.material.icons.rounded.AutoFixNormal
import androidx.compose.material.icons.rounded.CoPresent
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContactEmergency
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.FileCopy
import androidx.compose.material.icons.rounded.FormatColorReset
import androidx.compose.material.icons.rounded.HistoryEdu
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.VerticalAlignCenter
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class Section(val label: String) { SCAN("Scan"), IMPORT("Import"), CONVERT("Convert"), EDIT("Edit"), UTILITIES("Utilities") }

private val Teal = Color(0xFF45B394)
private val Blue = Color(0xFF4F7DF0)
private val Sky = Color(0xFF45A5CF)
private val Coral = Color(0xFFEB6F52)
private val Leaf = Color(0xFF55B567)

/** Everything the app can do, in the order of the Tools tab. A tool shows an icon or a letter. */
enum class Tool(
    val label: String,
    val section: Section,
    val tint: Color,
    val icon: ImageVector? = null,
    val letter: String? = null,
    /** What it does, for the help page and the search box. */
    val about: String,
) {
    SMART_SCAN("Smart Scan", Section.SCAN, Teal, Icons.Rounded.DocumentScanner, about = "Finds the page by itself, straightens it and cleans it up"),
    ID_CARDS("ID Cards", Section.SCAN, Teal, Icons.Rounded.ContactEmergency, about = "Puts both sides of a card on one A4 page"),
    EXTRACT_TEXT("Extract Text", Section.SCAN, Teal, letter = "T", about = "Turns Bangla and English print into text you can copy"),
    ID_PHOTO("ID Photo Maker", Section.SCAN, Blue, Icons.Rounded.AccountBox, about = "Passport and stamp size photos, ready to print"),
    BOOK("Book", Section.SCAN, Sky, Icons.AutoMirrored.Rounded.MenuBook, about = "Cuts an open book into its two pages"),
    SLIDES("Slides", Section.SCAN, Coral, Icons.Rounded.Slideshow, about = "Straightens a projected slide and keeps its colours"),
    WHITEBOARD("Whiteboard", Section.SCAN, Sky, Icons.Rounded.CoPresent, about = "Makes the board white and the writing strong"),
    TIMESTAMP("Timestamp", Section.SCAN, Blue, Icons.Rounded.AccessTimeFilled, about = "Prints date, time and a note on a photo"),

    IMPORT_IMAGES("Import Images", Section.IMPORT, Teal, Icons.Rounded.Image, about = "Makes a document from photos on the phone"),
    IMPORT_FILES("Import Files", Section.IMPORT, Blue, Icons.AutoMirrored.Rounded.DriveFileMove, about = "Opens PDF files and pictures"),

    TO_WORD("To Word", Section.CONVERT, Blue, letter = "W", about = "Makes a Word file with the text and tables of the pages"),
    TO_EXCEL("To Excel", Section.CONVERT, Leaf, letter = "X", about = "Makes a spreadsheet from printed tables"),
    TO_PPT("To PPT", Section.CONVERT, Coral, letter = "P", about = "Makes a presentation with one page per slide"),
    PDF_TO_IMAGES("PDF to Images", Section.CONVERT, Teal, Icons.Rounded.PhotoLibrary, about = "Saves every page as a picture"),
    LONG_IMAGE("PDF to Long Image", Section.CONVERT, Sky, Icons.Rounded.VerticalAlignCenter, about = "Joins all pages into one tall picture"),

    SIGN("Sign", Section.EDIT, Teal, Icons.Rounded.HistoryEdu, about = "Draw your signature and place it on a page"),
    WATERMARK("Add Watermark", Section.EDIT, Blue, Icons.Rounded.Approval, about = "Writes faint text across the pages"),
    SMART_ERASE("Smart Erase", Section.EDIT, Leaf, Icons.Rounded.AutoFixNormal, about = "Wipe over anything to make it disappear"),
    ERASE_MARKS("Erase Marks", Section.EDIT, Blue, Icons.Rounded.FormatColorReset, about = "Takes away handwriting in blue, red or green ink"),
    MERGE("Merge Files", Section.EDIT, Sky, Icons.Rounded.Merge, about = "Joins several documents into one"),
    EXTRACT_PAGES("Extract PDF Pages", Section.EDIT, Blue, Icons.Rounded.FileCopy, about = "Copies chosen pages into a new document"),
    REORDER("Reorder Pages", Section.EDIT, Blue, Icons.Rounded.SwapVert, about = "Drag pages into another order"),
    LOCK("Lock", Section.EDIT, Leaf, Icons.Rounded.Lock, about = "Makes a PDF that opens only with a password"),
    COMPRESS("Compress", Section.EDIT, Blue, Icons.Rounded.Compress, about = "Makes a smaller PDF"),

    PRINT("Print", Section.UTILITIES, Teal, Icons.Rounded.Print, about = "Sends the pages to a printer"),
    SCAN_CODE("Scan Code", Section.UTILITIES, Teal, Icons.Rounded.QrCodeScanner, about = "Reads QR codes and barcodes"),
}

/** The sign of a tool by itself: its icon, or its letter on a small sheet. */
@Composable
fun ToolSign(tool: Tool, size: Dp, tint: Color = tool.tint) {
    if (tool.icon != null) {
        Icon(tool.icon, null, Modifier.size(size), tint = tint)
    } else {
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            Box(Modifier.size(size * 0.82f, size * 0.9f).clip(RoundedCornerShape(size * 0.14f)).background(tint), contentAlignment = Alignment.Center) {
                Text(tool.letter.orEmpty(), color = Color.White, fontSize = (size.value * 0.58f).sp, fontWeight = FontWeight.Bold, lineHeight = (size.value * 0.62f).sp)
            }
        }
    }
}

/** A tool as it appears on Home and in the Tools tab. */
@Composable
fun ToolButton(
    tool: Tool?,
    label: String,
    modifier: Modifier = Modifier,
    circle: Dp = 44.dp,
    outlined: Boolean = false,
    icon: @Composable (Dp) -> Unit = { if (tool != null) ToolSign(tool, it) },
    tint: Color = tool?.tint ?: Pata.colors.accent,
    onClick: () -> Unit,
) {
    val c = Pata.colors
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 2.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(circle).clip(CircleShape).background(if (outlined) c.sheet.copy(alpha = if (c.dark) 0.35f else 1f) else tint.copy(alpha = if (c.dark) 0.15f else 0.12f))
                .then(if (outlined) Modifier.border(1.dp, c.line, CircleShape) else Modifier),
            contentAlignment = Alignment.Center,
        ) { icon(circle * 0.52f) }
        Label(label, Modifier.padding(top = 7.dp), size = 13.sp, align = TextAlign.Center, lines = if (' ' in label) 2 else 1, lineHeight = 15.5.sp, fit = true)
    }
}
