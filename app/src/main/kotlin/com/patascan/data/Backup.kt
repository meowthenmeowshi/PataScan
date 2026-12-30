package com.patascan.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Packs every document into one ordinary zip file and reads such a file back. */
class Backup(private val library: Library) {

    suspend fun write(out: OutputStream, progress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val shelf = library.ready().let { it.copy(docs = it.live, draft = null) }
        val pages = shelf.docs.flatMap { it.pages }
        ZipOutputStream(out.buffered()).use { zip ->
            // The pictures are JPEGs already; pressing them again only costs time.
            zip.setLevel(Deflater.NO_COMPRESSION)
            zip.putNextEntry(ZipEntry(INDEX))
            zip.write(Library.JSON.encodeToString(Shelf.serializer(), shelf).toByteArray())
            zip.closeEntry()
            pages.forEachIndexed { i, page ->
                currentCoroutineContext().ensureActive()
                library.photo(page.id).parentFile?.listFiles()?.filter { it.isFile && it.name in FILES }?.forEach { f ->
                    zip.putNextEntry(ZipEntry("pages/${page.id}/${f.name}"))
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
                progress((i + 1f) / pages.size)
            }
        }
    }

    /**
     * Adds the documents of a backup to those already here and returns how many were added.
     * A document that is still on the phone is left as it is.
     */
    suspend fun read(input: InputStream, work: File): Int = withContext(Dispatchers.IO) {
        work.deleteRecursively()
        work.mkdirs()
        try {
            var shelf: Shelf? = null
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val entry = zip.nextEntry ?: break
                    if (entry.name == INDEX) {
                        shelf = Library.JSON.decodeFromString<Shelf>(zip.readBytes().decodeToString())
                        continue
                    }
                    // Only files with exactly the expected names are unpacked.
                    val m = PAGE_FILE.matchEntire(entry.name) ?: continue
                    val target = File(work, m.groupValues[1]).apply { mkdirs() }
                    File(target, m.groupValues[2]).outputStream().use { zip.copyTo(it) }
                }
            }
            val incoming = requireNotNull(shelf) { "This file is not a PataScan backup" }
            val here = library.ready()
            val have = here.live.mapTo(HashSet()) { it.id }
            val usable = incoming.docs.filter { it.deleted == null && it.id !in have }.mapNotNull { doc ->
                val pages = doc.pages.filter { p -> File(work, "${p.id}/${if (p.plain) "orig.jpg" else "page.jpg"}").length() > 0 }
                if (pages.isEmpty()) null else doc.copy(pages = pages)
            }
            for (page in usable.flatMap { it.pages }) {
                val to = library.photo(page.id).parentFile!!
                to.deleteRecursively()
                File(work, page.id).copyRecursively(to)
            }
            library.edit { s ->
                val ids = usable.mapTo(HashSet()) { it.id }
                val folders = incoming.folders.filter { f -> s.folders.none { it.id == f.id } }
                val known = (s.folders + folders).mapTo(HashSet()) { it.id }
                s.copy(
                    docs = s.docs.filterNot { it.id in ids } + usable.map { if (it.folder in known) it else it.copy(folder = null) },
                    folders = s.folders + folders,
                )
            }
            usable.size
        } finally {
            work.deleteRecursively()
        }
    }

    private companion object {
        const val INDEX = "patascan.json"
        val FILES = setOf("orig.jpg", "page.jpg", "thumb.jpg", "text.json", "table.json")
        val PAGE_FILE = Regex("""pages/([a-z0-9]{6,24})/(orig\.jpg|page\.jpg|thumb\.jpg|text\.json|table\.json)""")
    }
}
