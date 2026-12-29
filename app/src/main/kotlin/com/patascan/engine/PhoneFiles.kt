package com.patascan.engine

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.patascan.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import kotlin.concurrent.thread
import kotlin.math.max

/** Handing files over: to the phone's own folders, to other apps, or to a printer. */
class PhoneFiles(private val context: Context) {

    /** Android 9 and older want permission before an app may write into Download. */
    val needsPermission: Boolean get() = Build.VERSION.SDK_INT < 29

    /** Copies the files into the phone's Download (or Pictures) folder and says where they are. */
    suspend fun saveToPhone(outcome: Outcome): String = withContext(Dispatchers.IO) {
        val pictures = outcome.mime.startsWith("image/")
        for (f in outcome.files) store(f.name, outcome.mime, pictures) { out -> f.inputStream().use { it.copyTo(out) } }
        if (pictures) "Pictures/$FOLDER" else "Download/$FOLDER"
    }

    suspend fun store(name: String, mime: String, picture: Boolean = false, write: suspend (OutputStream) -> Unit) = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= 29) storeModern(name, mime, picture, write) else storeOld(name, mime, picture, write)
    }

    @androidx.annotation.RequiresApi(29)
    private suspend fun storeModern(name: String, mime: String, picture: Boolean, write: suspend (OutputStream) -> Unit) {
        val resolver = context.contentResolver
        val place = if (picture) MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        else MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${if (picture) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_DOWNLOADS}/$FOLDER")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(place, values) ?: throw UserError("The phone did not allow the file to be saved.")
        try {
            (resolver.openOutputStream(uri) ?: throw UserError("The phone did not allow the file to be saved.")).use { write(it) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Throwable) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun storeOld(name: String, mime: String, picture: Boolean, write: suspend (OutputStream) -> Unit) {
        val base = Environment.getExternalStoragePublicDirectory(if (picture) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_DOWNLOADS)
        val dir = File(base, FOLDER).apply { mkdirs() }
        var file = File(dir, name)
        var n = 1
        while (file.exists()) file = File(dir, "${name.substringBeforeLast('.')} (${n++}).${name.substringAfterLast('.')}")
        try {
            file.outputStream().use { write(it) }
        } catch (e: Throwable) {
            file.delete()
            throw e
        }
        MediaScannerConnection.scanFile(context, arrayOf(file.path), arrayOf(mime), null)
    }

    private fun uri(f: File): Uri = FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.files", f)

    fun share(from: Activity, outcome: Outcome) {
        val uris = outcome.files.map(::uri)
        val intent = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        intent.type = outcome.mime
        intent.putExtra(Intent.EXTRA_SUBJECT, outcome.files[0].nameWithoutExtension)
        intent.clipData = ClipData.newRawUri("", uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        from.startActivity(chooser(from, intent))
    }

    fun shareText(from: Activity, text: String) {
        from.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
    }

    /** PataScan takes in pictures and PDF files itself. Offered here, it would only make a second copy of the document. */
    private fun chooser(from: Activity, intent: Intent): Intent =
        Intent.createChooser(intent, null).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(from.componentName))

    /** Shows the file in another app: the usual one, the only one, or the one that is chosen. */
    fun open(from: Activity, outcome: Outcome) {
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri(outcome.files[0]), outcome.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val phone = from.packageManager
        val others = phone.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).map { it.activityInfo }.filter { it.packageName != from.packageName }
        val usual = phone.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        try {
            when {
                others.isEmpty() -> throw ActivityNotFoundException()
                others.any { it.packageName == usual } -> from.startActivity(intent)
                others.size == 1 -> from.startActivity(intent.setClassName(others[0].packageName, others[0].name))
                else -> from.startActivity(chooser(from, intent))
            }
        } catch (e: ActivityNotFoundException) {
            throw UserError("No app on this phone can open this kind of file. You can still save or share it.", e)
        }
    }

    fun print(from: Activity, title: String, pdf: File, pages: Int) {
        val manager = from.getSystemService(PrintManager::class.java) ?: throw UserError("This phone cannot print.")
        manager.print(title, PdfPrint(title, pdf, pages), PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build())
    }

    private class PdfPrint(private val title: String, private val pdf: File, private val pages: Int) : PrintDocumentAdapter() {
        override fun onLayout(old: PrintAttributes?, new: PrintAttributes?, cancel: CancellationSignal?, callback: LayoutResultCallback, extras: Bundle?) {
            if (cancel?.isCanceled == true) return callback.onLayoutCancelled()
            val info = PrintDocumentInfo.Builder("$title.pdf").setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(pages).build()
            callback.onLayoutFinished(info, old != new)
        }

        override fun onWrite(range: Array<out PageRange>?, target: ParcelFileDescriptor, cancel: CancellationSignal?, callback: WriteResultCallback) {
            // This arrives on the main thread, and copying a long document takes a moment.
            thread(name = "print") {
                try {
                    pdf.inputStream().use { from -> ParcelFileDescriptor.AutoCloseOutputStream(target).use { from.copyTo(it) } }
                    if (cancel?.isCanceled == true) callback.onWriteCancelled() else callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (e: Exception) {
                    callback.onWriteFailed(e.message)
                }
            }
        }
    }

    // ---- picked files ----------------------------------------------------------------------

    class Picked(val uri: Uri, val name: String, val mime: String) {
        val isPdf get() = mime == PDF || name.endsWith(".pdf", ignoreCase = true)
        val title get() = name.substringBeforeLast('.').ifBlank { name }
    }

    suspend fun describe(uri: Uri): Picked = withContext(Dispatchers.IO) {
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
        val said = runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty()
        val known = said == PDF || said.startsWith("image/") || name?.endsWith(".pdf", ignoreCase = true) == true
        Picked(uri, name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "File", if (known) said else kind(uri) ?: said)
    }

    /** Some apps do not say what they hand over, so the beginning of the file has to tell. */
    private fun kind(uri: Uri): String? {
        val head = read(uri).use { from -> ByteArray(1024).let { it.copyOf(max(0, from.read(it))) } }
        if (String(head, Charsets.ISO_8859_1).contains("%PDF-")) return PDF
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        read(uri).use { BitmapFactory.decodeStream(it, null, o) }
        return o.outMimeType
    }

    fun read(uri: Uri): InputStream = try {
        context.contentResolver.openInputStream(uri) ?: throw UserError("This file could not be opened.")
    } catch (e: SecurityException) {
        throw UserError("The other app did not allow PataScan to read this file.", e)
    }

    companion object {
        const val FOLDER = "PataScan"
        private const val PDF = "application/pdf"
    }
}
