package com.patascan

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.patascan.engine.Images
import com.patascan.engine.Jobs
import com.patascan.engine.Outcome
import com.patascan.engine.Squeeze
import com.patascan.engine.UserError
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream

/** The files that leave the app and the ones that come back. Copies are kept in build/files. */
@RunWith(AndroidJUnit4::class)
class FilesTest {

    private val app = ApplicationProvider.getApplicationContext<PataScanApp>()
    private val graph = Graph(app)
    private val kept = File("build/files").apply { mkdirs() }

    @Test
    fun backup() = runBlocking {
        val l = graph.library
        val s = graph.studio
        val folder = l.createFolder("Office letters")
        val first = l.createDoc("Notice", listOf(s.pageFrom(Samples.letter("Notice")), s.pageFrom(Samples.table())), folder = folder.id)
        val second = l.createDoc("হাজিরা খাতা", listOf(s.pageFrom(Samples.table())))
        val stays = l.createDoc("Stays here", listOf(s.pageFrom(Samples.letter("Stays"))))
        val gone = l.createDoc("Thrown away", listOf(s.pageFrom(Samples.letter("Gone"))))
        l.toTrash(setOf(gone.id))
        val picture = l.picture(first.pages[1]).readBytes()

        val zip = ByteArrayOutputStream().also { out -> graph.backup.write(out) {} }.toByteArray()
        val names = ZipInputStream(ByteArrayInputStream(zip)).use { z -> generateSequence { z.nextEntry }.map { it.name }.toList() }
        assertTrue(names.none { gone.pages[0].id in it })

        // The phone is lost: only one document is on the new one.
        l.deleteForever(setOf(first.id, second.id, gone.id))
        l.deleteFolder(folder.id)
        l.rename(stays.id, "Renamed since")
        assertEquals(2, graph.backup.read(ByteArrayInputStream(zip), File(app.cacheDir, "restore")))

        val now = l.ready()
        assertEquals(setOf("Notice", "হাজিরা খাতা", "Renamed since"), now.live.map { it.title }.toSet())
        assertEquals(listOf("Office letters"), now.folders.map { it.name })
        val back = now.doc(first.id)!!
        assertEquals(folder.id, back.folder)
        assertEquals(first.pages, back.pages)
        assertArrayEquals(picture, l.picture(back.pages[1]).readBytes())
        assertNull(now.doc(gone.id))
        // A second time there is nothing left to add.
        assertEquals(0, graph.backup.read(ByteArrayInputStream(zip), File(app.cacheDir, "restore")))
    }

    @Test
    fun anythingElseIsNoBackup() = runBlocking {
        val before = graph.library.ready()
        val wrong = runCatching { graph.backup.read(ByteArrayInputStream("not a zip".toByteArray()), File(app.cacheDir, "restore")) }.exceptionOrNull()
        assertNotNull(wrong)
        assertEquals(before, graph.library.ready())
    }

    /** An app on the phone that shows PDF files. */
    private fun install(name: String) = ComponentName(name, "$name.Viewer").also { c ->
        shadowOf(app.packageManager).apply {
            addActivityIfNotPresent(c)
            addIntentFilterForActivity(c, IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataType("application/pdf")
            })
        }
    }

    @Test
    fun openingNeverComesBackToPataScan() {
        Samples.forgetFolders()
        // Like a phone on which no app was chosen for good yet.
        shadowOf(app.packageManager).setShouldShowActivityChooser(true)
        val from = Robolectric.buildActivity(MainActivity::class.java).get()
        val outcome = Outcome("PDF is ready", listOf(File(app.cacheDir, "exports/a.pdf").apply { parentFile!!.mkdirs(); writeText("%PDF-1.7") }), "application/pdf")
        val alone = runCatching { graph.phone.open(from, outcome) }.exceptionOrNull()
        assertTrue(alone.toString(), alone is UserError)
        assertNull(shadowOf(from).nextStartedActivity)

        val viewer = install("com.example.viewer")
        graph.phone.open(from, outcome)
        assertEquals(viewer, shadowOf(from).nextStartedActivity.component)

        install("com.example.reader")
        graph.phone.open(from, outcome)
        val asked = shadowOf(from).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, asked.action)
        assertEquals(listOf(from.componentName), asked.getParcelableArrayExtra(Intent.EXTRA_EXCLUDE_COMPONENTS)!!.toList())
    }

    @Test
    fun filesTellWhatTheyAre() = runBlocking {
        val resolver = shadowOf(app.contentResolver)
        val pdf = Uri.parse("content://com.example/1")
        resolver.registerInputStreamSupplier(pdf) { "%PDF-1.4 and so on".byteInputStream() }
        assertTrue(graph.phone.describe(pdf).isPdf)

        val picture = Uri.parse("content://com.example/2")
        val bytes = ByteArrayOutputStream().also { Samples.table().compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
        resolver.registerInputStreamSupplier(picture) { bytes.inputStream() }
        assertEquals("image/jpeg", graph.phone.describe(picture).mime)

        val other = Uri.parse("content://com.example/3")
        resolver.registerInputStreamSupplier(other) { "just some words".byteInputStream() }
        assertEquals("", graph.phone.describe(other).mime)

        val shut = Uri.parse("content://com.example/4")
        resolver.registerInputStreamSupplier(shut) { throw SecurityException("no") }
        val why = runCatching { graph.phone.describe(shut) }.exceptionOrNull()
        assertTrue(why.toString(), why is UserError && "did not allow" in why.message!!)
    }

    @Test
    fun exports() = runBlocking {
        val s = graph.studio
        val pages = listOf(s.pageFrom(Samples.letter("Office order")), s.pageFrom(Samples.table()), s.pageFrom(Samples.letter("Wide", 6, w = 1754, h = 1240)))
        graph.library.createDoc("Files", pages)
        val title = "মাসিক সভা: 1/2"

        val pdf = made("PDF") { graph.exporter.pdf(title, pages, it) }.single()
        assertEquals("মাসিক সভা_ 1_2.pdf", pdf.name)
        assertEquals("%PDF-1.", pdf.readBytes().decodeToString(0, 7))
        val small = made("Small PDF") { graph.exporter.pdf("Small", pages, it, squeeze = Squeeze.STRONG) }.single()
        assertTrue("${small.length()} is not less than ${pdf.length()}", small.length() < pdf.length())
        val locked = made("Locked PDF") { graph.exporter.pdf("Locked", pages, it, password = "1234") }.single()
        assertTrue("/Encrypt" in locked.readBytes().toString(Charsets.ISO_8859_1))
        // The phone's printing service ends the app when it is handed a PDF with a password.
        assertTrue(graph.exporter.pdf("Open", pages.take(1), graph.jobs.Step("PDF")).printable)
        assertFalse(graph.exporter.pdf("Locked", pages.take(1), graph.jobs.Step("PDF"), password = "1234").printable)

        val images = made("Images") { graph.exporter.images("Pictures", pages, it) }
        assertEquals(listOf("Pictures 01.jpg", "Pictures 02.jpg", "Pictures 03.jpg"), images.map { it.name })
        val long = made("Long image") { graph.exporter.longImage("All", pages, it) }.single()
        val (w, h) = Images.sizeOf(long)
        assertEquals(1240, w)
        assertEquals(1754 * 2 + 877, h)
        assertTrue(made("Slides") { graph.exporter.slides("Slides", pages, it) }.single().length() > 50_000)

        val sheet = Bitmap.createBitmap(1200, 1800, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFFFFFFF.toInt()) }
        val photo = graph.exporter.picture("ID sheet", sheet, 300).files.single().also { it.copyTo(File(kept, it.name), overwrite = true) }.readBytes()
        assertArrayEquals(byteArrayOf(1, 1, 44, 1, 44), photo.copyOfRange(13, 18))
        graph.exporter.printSheet("ID sheet", sheet, 300).files.single().let { it.copyTo(File(kept, it.name), overwrite = true) }
        Unit
    }

    private suspend fun made(what: String, make: suspend (Jobs.Step) -> Outcome): List<File> =
        make(graph.jobs.Step(what)).files.onEach { it.copyTo(File(kept, it.name), overwrite = true) }
}
