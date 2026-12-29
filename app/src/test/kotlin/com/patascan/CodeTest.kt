package com.patascan

import com.google.zxing.BarcodeFormat
import com.google.zxing.Result
import com.patascan.camera.CodeText
import com.patascan.camera.Once
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What is made of the QR codes and barcodes that the camera reads. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class CodeTest {

    private fun read(text: String, format: BarcodeFormat = BarcodeFormat.QR_CODE) = CodeText(Result(text, null, null, format))

    @Test
    fun aCodeIsShownOnce() {
        val once = Once()
        assertTrue(once.isNew("a", 0))
        assertFalse(once.isNew("a", 200))
        // The sheet was open for a while, and the phone still points at the code.
        assertFalse(once.isNew("a", 9000))
        // Missing it in a picture or two is not yet looking away.
        assertFalse(once.isNew(null, 9100))
        assertFalse(once.isNew(null, 9200))
        assertFalse(once.isNew("a", 9300))
        for (i in 1..6) assertFalse(once.isNew(null, 9300L + i * 400))
        assertTrue(once.isNew("a", 12000))
        assertTrue(once.isNew("b", 12100))
    }

    @Test
    fun kinds() {
        assertEquals("Web address", read("https://example.com/a?b=1").kind)
        assertEquals("example.com", read("https://example.com/a?b=1").link?.host)
        assertNull(read("https://example.com and more").link)
        assertEquals("Phone number", read("tel:+8801700000000").kind)
        assertEquals("Text", read("নমুনা").kind)
        assertEquals("Barcode EAN-13", read("9789840000000", BarcodeFormat.EAN_13).kind)
        val wifi = read("WIFI:T:WPA;S:Office\\;2;P:a\\:b\\\\c;;")
        assertEquals("Wi-Fi network", wifi.kind)
        assertEquals("Office;2" to "a:b\\c", wifi.wifi)
        assertEquals("Open" to "", read("WIFI:S:Open;T:nopass;;").wifi)
    }
}
