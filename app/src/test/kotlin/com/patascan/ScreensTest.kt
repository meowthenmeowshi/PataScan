package com.patascan

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.text.TextLayoutResult
import android.view.inspector.WindowInspector
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.patascan.data.ScanMode
import com.patascan.data.ThemeMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import java.io.File

/** Walks through the app the way a person would and keeps a picture of every screen in build/screens. */
@RunWith(AndroidJUnit4::class)
class ScreensTest {

    private val rule = createAndroidComposeRule<MainActivity>()

    /** The bar with the clock and the one with the back button have to be there before the app starts. */
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(object : TestWatcher() {
        override fun starting(d: Description) {
            PhoneBars.show(buttons = d.methodName != "dark")
            if (d.methodName == "small") {
                RuntimeEnvironment.setQualifiers("w320dp-h600dp-xhdpi")
                RuntimeEnvironment.setFontScale(1.3f)
            }
        }
    }).around(rule)

    private val graph get() = (rule.activity.application as PataScanApp).graph
    private val shots = File("build/screens").apply { mkdirs() }
    private var theme = "light"

    @Before
    fun fill() = runBlocking {
        Samples.forgetFolders()
        graph.library.ready()
        val s = graph.studio
        val l = graph.library
        val folder = l.createFolder("Office letters")
        l.createDoc("Notice for the monthly meeting", listOf(s.pageFrom(Samples.letter("Notice")), s.pageFrom(Samples.letter("Second page", 11)), s.pageFrom(Samples.table())))
        l.createDoc("Stock register", listOf(s.pageFrom(Samples.table())), folder = folder.id)
        l.createDoc("Tax receipt 2026", listOf(s.pageFrom(Samples.letter("Tax receipt", 9))), pdf = true)
        val gone = l.createDoc("Old draft", listOf(s.pageFrom(Samples.letter("Old", 4))))
        l.toTrash(setOf(gone.id))
        Unit
    }

    @Test
    fun light() = walk(ThemeMode.LIGHT)

    @Test
    fun dark() = walk(ThemeMode.DARK)

    /** A small phone on which the letters are set large. */
    @Test
    fun small() = walk(ThemeMode.LIGHT, "small")

    private fun walk(mode: ThemeMode, name: String = mode.name.lowercase()) {
        theme = name
        graph.prefs.change { it.copy(theme = mode) }
        val roomy = name != "small"
        see("Tax receipt 2026")
        shot("home")
        if (roomy) tick("Tax receipt 2026", watch = "Stock register")
        tab("Files")
        see("Office letters")
        shot("files")
        if (roomy) tick("Tax receipt 2026", watch = "Notice for the monthly meeting")
        tab("Tools")
        shot("tools")
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Scan Code"))
        shot("tools2")
        tab("Me")
        shot("me")
        // Only the space in use is shown, never a limit.
        for (never in listOf("used of", " GB", "Drive")) rule.onAllNodes(hasText(never, substring = true)).assertCountEquals(0)

        for ((row, name) in listOf("Credits" to "credits", "Scan" to "scan_settings", "Help" to "help", "About" to "about", "Manage Documents" to "manage")) {
            press(row)
            shot(name)
            if (name == "credits") {
                see("This app has been developed by:")
                see("Engr. Md. Mohaimenul Islam")
                see("Contact: mohaimenulislam@kgdcl.gov.bd")
            }
            if (name == "manage") {
                press("Recently deleted")
                shot("trash")
                back()
            }
            back()
        }

        tab("Home")
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Notice for the monthly meeting"))
        tap("Notice for the monthly meeting")
        shot("document")
        point("Share")
        shot("share")
        press("PDF")
        see("PDF is ready")
        shot("ready")
        // Only PataScan itself takes PDF files here. The message stands on the screen and also on the sheet, which hides the screen.
        press("Open")
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("No app on this phone", substring = true)).fetchSemanticsNodes().size == 2 }
        shot("no_viewer")
        // The message goes away by itself.
        rule.mainClock.advanceTimeBy(11_000)
        back()
        point("Select pages")
        shot("choosing")
        back()
        press("More")
        shot("more")
        // A tool for a single page first asks which one.
        press("Erase Marks")
        see("Erase Marks on this page")
        shot("which_page")
        press("Erase Marks on this page")
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Done") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        back()
        // The question has been answered. What is left is the page itself.
        see("Page 1 of 3")
        see("Rotate")
        rule.onAllNodesWithText("Erase Marks on this page").assertCountEquals(0)
        back()
        press("View")
        see("Page 1 of 3")
        shot("page")
        press("Crop")
        shot("crop")
        back()
        press("Filter")
        shot("filter")
        back()
        press("Sign")
        shot("sign_pad")
        rule.onNodeWithContentDescription("Signing area").performTouchInput {
            swipe(percentOffset(0.15f, 0.6f), percentOffset(0.45f, 0.25f), 300)
            swipe(percentOffset(0.45f, 0.25f), percentOffset(0.55f, 0.7f), 300)
            swipe(percentOffset(0.55f, 0.7f), percentOffset(0.88f, 0.35f), 300)
        }
        rule.waitForIdle()
        shot("sign_drawn")
        press("Use")
        press("Date")
        shot("sign")
        press("Done")
        gone("Done")
        see("Undo marks")
        shot("signed")
        press("Erase")
        rule.waitUntil(5_000) { rule.onAllNodes(hasContentDescription("The page. Wipe", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasContentDescription("The page. Wipe", substring = true)).performTouchInput { swipe(percentOffset(0.2f, 0.3f), percentOffset(0.8f, 0.3f), 300) }
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Done") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        shot("erase")
        press("Done")
        gone("Done")
        press("Marks")
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Done") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        shot("ink")
        back()
        press("Watermark")
        rule.onNode(hasSetTextAction()).performTextInput("Office copy")
        shot("watermark")
        press("Done")
        gone("Done")
        shot("page_marked")
        press("Undo marks")
        shot("undo_marks")
        press("Remove marks")
        gone("Undo marks")
        shot("page_clean")
    }

    /** A tool that was started without a document asks for one, and shows it when the work is done. */
    @Test
    fun toolEndsOnItsDocument() {
        theme = "tool"
        tab("Tools")
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Erase Marks"))
        press("Erase Marks")
        see("Choose a document")
        tap("Tax receipt 2026")
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Done") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        press("Done")
        see("Add pages")
        rule.onNode(hasText("Tax receipt 2026")).assertExists()
        shot("result")
    }

    /** An ID photo that was left halfway goes on where it is cut to size, not among scanned pages. */
    @Test
    fun idPhotoGoesOn() {
        theme = "idphoto"
        val photos = File(rule.activity.cacheDir, "in").apply { mkdirs() }
        runBlocking {
            graph.studio.openDraft(ScanMode.ID_PHOTO, null, null)
            graph.studio.addPhoto(Samples.file(Samples.photo(Samples.letter("Face")), photos, "a.jpg"))
            graph.studio.settled()
        }
        press("Continue")
        see("ID Photo Maker")
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Next") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        shot("place")
        press("Next")
        see("PDF to print")
        shot("sheet")
        back()
        back()
        rule.waitUntil(5_000) { graph.library.shelf.value!!.draft == null }
    }

    /** Another app hands over pictures: they must end up on the review page, ready to be saved. */
    @Test
    fun shared() {
        theme = "shared"
        val app = rule.activity
        val dir = File(app.cacheDir, "exports").apply { mkdirs() }
        val sent = listOf("a.jpg" to Samples.letter("Office order"), "b.jpg" to Samples.table()).map { (name, page) ->
            FileProvider.getUriForFile(app, "${app.packageName}.files", Samples.file(Samples.photo(page), dir, name))
        }
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/jpeg").putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(sent))
        rule.runOnUiThread { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(app, intent) }
        see("Crop")
        assertEquals(2, graph.library.shelf.value!!.draft!!.pages.size)
        shot("review")
        press("Save")
        see("Add pages")
        assertEquals(null, graph.library.shelf.value!!.draft)
    }

    /** A scan from the photo to the saved document, with the page found and straightened on the way. */
    @Test
    fun scan() {
        theme = "scan"
        val photos = File(rule.activity.cacheDir, "in").apply { mkdirs() }
        runBlocking {
            graph.studio.openDraft(ScanMode.DOCUMENT, null, null)
            graph.studio.addPhoto(Samples.file(Samples.photo(Samples.letter("Office order")), photos, "a.jpg"))
            graph.studio.addPhoto(Samples.file(Samples.photo(Samples.table()), photos, "b.jpg"))
            graph.studio.settled()
        }
        rule.onNode(hasText("Unsaved scan", substring = true)).assertExists()
        shot("notice")
        press("Continue")
        shot("review")
        val pages = graph.library.shelf.value!!.draft!!.pages
        assertEquals(2, pages.size)
        for (p in pages) {
            val real = Samples.corners()
            p.quad!!.corners.forEachIndexed { i, c ->
                assertEquals(real[i * 2] / 1500, c.x, 0.006f)
                assertEquals(real[i * 2 + 1] / 2000, c.y, 0.006f)
            }
            // Upright, and with the shape of a sheet of A4.
            assertEquals(1.414f, p.height.toFloat() / p.width, 0.04f)
        }
        press("Crop")
        shot("crop")
        back()
        press("Filter")
        rule.waitUntil(5_000) { rule.onAllNodes(hasScrollToNodeAction()).fetchSemanticsNodes().size == 1 && rule.onAllNodesWithText("Magic").fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("B&W"))
        press("B&W")
        Thread.sleep(600)
        shot("filter")
        press("Done")
        gone("Done")
        press("Save")
        see("Add pages")
        shot("saved")
        assertEquals(2, graph.library.shelf.value!!.docs.maxBy { it.created }.pages.size)
        assertEquals(null, graph.library.shelf.value!!.draft)
    }

    /** Ticks a document. The list has to stay where it is, or the next tick lands on another document. */
    private fun tick(title: String, watch: String) {
        fun place() = rule.onAllNodesWithText(watch).onFirst().fetchSemanticsNode().positionInRoot.y
        val before = place()
        rule.onNode(SemanticsMatcher("the box of $title") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Select $title" }).performClick()
        see("1 selected")
        rule.waitForIdle()
        assertEquals(before, place(), 1f)
        back()
    }

    private fun point(label: String) {
        rule.onAllNodes(hasContentDescription(label) and hasClickAction()).onFirst().performClick()
        rule.waitForIdle()
    }

    private fun gone(text: String) {
        rule.waitUntil(10_000) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }
        rule.waitForIdle()
    }

    private fun press(row: String) {
        rule.onAllNodes(hasText(row) and hasClickAction()).onFirst().let { runCatching { it.performScrollTo() }; it.performClick() }
        rule.waitForIdle()
    }

    private fun tab(name: String) {
        rule.onAllNodes(hasText(name) and hasClickAction()).onLast().performClick()
        rule.waitForIdle()
    }

    private fun tap(text: String) {
        rule.onAllNodesWithText(text).onFirst().performClick()
        rule.waitForIdle()
    }

    private fun back() {
        Espresso.pressBack()
        rule.waitForIdle()
    }

    private fun see(text: String) = rule.waitUntil(10_000) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    /** Draws the window, and any sheet or dialog lying over it, into one picture. */
    private fun shot(name: String) {
        Thread.sleep(250)
        rule.waitForIdle()
        clearOfBars(name)
        rule.runOnUiThread {
            val views = WindowInspector.getGlobalWindowViews()
            val first = views.first()
            val b = Bitmap.createBitmap(first.width, first.height, Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            for (v in views) if (v.width > 0) {
                val at = IntArray(2).also { v.getLocationOnScreen(it) }
                c.save()
                c.translate(at[0].toFloat(), at[1].toFloat())
                v.draw(c)
                c.restore()
            }
            PhoneBars.draw(c, rule.activity.window, first.width, first.height)
            File(shots, "${theme}_$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    /** A word that does not fit into its place may get smaller, but it must not go on in the next line. */
    private fun assertWhole(screen: String, n: SemanticsNode) {
        val laid = mutableListOf<TextLayoutResult>().also { n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(it) }
        for (r in laid) {
            val text = r.layoutInput.text.text
            for (line in 0 until r.lineCount - 1) {
                val end = r.getLineEnd(line)
                assertTrue("$theme $screen: a word is torn in \"$text\" after \"${text.take(end)}\"", end !in 1 until text.length || !text[end - 1].isLetterOrDigit() || !text[end].isLetterOrDigit())
            }
        }
    }

    /** Nothing that can be read or tapped may lie under the clock or under the buttons of the phone. */
    private fun clearOfBars(screen: String) {
        val decor = rule.activity.window.decorView
        val bars = ViewCompat.getRootWindowInsets(decor)!!.getInsets(WindowInsetsCompat.Type.systemBars())
        assertTrue("the phone shows its bars", bars.top > 0 && bars.bottom > 0)
        val low = decor.height - bars.bottom
        for (n in rule.onAllNodes(hasClickAction() or SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).fetchSemanticsNodes()) {
            val window = n.positionOnScreen - n.positionInWindow
            val b = n.boundsInWindow.translate(window)
            // What lies behind a sheet reaches over the whole screen.
            if (b.isEmpty || b.height > decor.height * 0.4f) continue
            val what = n.config.getOrNull(SemanticsProperties.Text)?.joinToString() ?: n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString() ?: "something"
            assertTrue("$theme $screen: \"$what\" at ${b.top}..${b.bottom} lies under a bar, free is ${bars.top}..$low", b.top >= bars.top && b.bottom <= low)
            assertWhole(screen, n)
        }
    }
}
