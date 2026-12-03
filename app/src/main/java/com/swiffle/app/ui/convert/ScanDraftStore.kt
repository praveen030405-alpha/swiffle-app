package com.swiffle.app.ui.convert

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.UUID

internal data class ScanDraftPage(
    val id: Long,
    val fileName: String,
    val rotationDegrees: Float = 0f
)

internal class ScanDraftLimit(message: String) : IOException(message)
internal class ScanDraftMissingSource : IOException("The image could not be opened.")

/**
 * One local draft, outside backup and cache. Copy before publishing the manifest, delete
 * only unreferenced private copies after publishing, and never store provider URIs.
 *
 * All calls are serialized by the caller on an I/O dispatcher.
 */
internal class ScanDraftStore(
    private val directory: File,
    private val maxPages: Int = MAX_PAGES,
    private val maxPageBytes: Long = MAX_PAGE_BYTES,
    private val maxDraftBytes: Long = MAX_DRAFT_BYTES
) {
    private val manifest get() = File(directory, MANIFEST)
    private val workingManifest get() = File(directory, "$MANIFEST.part")

    fun read(): List<ScanDraftPage> {
        ensureDirectory()
        val pages = if (!manifest.exists()) {
            emptyList()
        } else {
            DataInputStream(manifest.inputStream().buffered()).use { input ->
                if (input.readInt() != MAGIC || input.readInt() != VERSION) throw IOException("Unknown draft format")
                val count = input.readInt()
                if (count !in 0..maxPages) throw IOException("Invalid draft page count")
                List(count) {
                    ScanDraftPage(input.readLong(), input.readUTF(), input.readFloat()).also(::validatePage)
                }.also { list ->
                    if (input.read() != -1 || list.map { it.id }.toSet().size != list.size ||
                        list.map { it.fileName }.toSet().size != list.size
                    ) throw IOException("Invalid draft manifest")
                }
            }
        }
        deleteUnreferenced(pages)
        return pages
    }

    fun append(pages: List<ScanDraftPage>, sources: List<() -> InputStream?>): List<ScanDraftPage> {
        if (sources.isEmpty()) return pages
        if (sources.size > maxPages - pages.size) throw ScanDraftLimit("A scan draft can hold up to $maxPages pages.")
        var remaining = maxDraftBytes - pages.sumOf { file(it).length() }
        val copies = ArrayList<ScanDraftPage>(sources.size)
        try {
            for (source in sources) {
                val page = copyImage(UUID.randomUUID().mostSignificantBits, remaining, source)
                copies += page
                remaining -= file(page).length()
            }
            return commit(pages + copies)
        } catch (e: Exception) {
            copies.forEach { file(it).delete() }
            throw e
        }
    }

    fun replace(pages: List<ScanDraftPage>, id: Long, source: () -> InputStream?): List<ScanDraftPage> {
        val target = pages.firstOrNull { it.id == id } ?: return pages
        val remaining = maxDraftBytes - pages.sumOf { file(it).length() } + file(target).length()
        val replacement = copyImage(id, remaining, source)
        return try {
            commit(pages.map { if (it.id == id) replacement else it })
        } catch (e: Exception) {
            file(replacement).delete()
            throw e
        }
    }

    fun commit(pages: List<ScanDraftPage>): List<ScanDraftPage> {
        ensureDirectory()
        if (pages.size > maxPages || pages.map { it.id }.toSet().size != pages.size ||
            pages.map { it.fileName }.toSet().size != pages.size
        ) throw IOException("Invalid draft pages")
        pages.forEach(::validatePage)
        try {
            FileOutputStream(workingManifest).use { stream ->
                val output = DataOutputStream(stream.buffered())
                output.writeInt(MAGIC)
                output.writeInt(VERSION)
                output.writeInt(pages.size)
                for (page in pages) {
                    output.writeLong(page.id)
                    output.writeUTF(page.fileName)
                    output.writeFloat(page.rotationDegrees)
                }
                output.flush()
                stream.fd.sync()
            }
            Files.move(workingManifest.toPath(), manifest.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            workingManifest.delete()
        }
        // This is cleanup, not part of the commit. A crash between the two is safe.
        runCatching { deleteUnreferenced(pages) }
        return pages
    }

    fun file(page: ScanDraftPage): File {
        if (!PAGE_NAME.matches(page.fileName)) throw IOException("Invalid image reference")
        return File(directory, page.fileName)
    }

    private fun validatePage(page: ScanDraftPage) {
        val image = file(page)
        if (!image.isFile || image.length() <= 0 || !page.rotationDegrees.isFinite() ||
            page.rotationDegrees !in 0f..270f || page.rotationDegrees % 90f != 0f
        ) throw IOException("Invalid draft image")
    }

    private fun copyImage(id: Long, remaining: Long, source: () -> InputStream?): ScanDraftPage {
        ensureDirectory()
        val final = File(directory, "${UUID.randomUUID()}.page")
        val temporary = File(directory, final.name + ".part")
        val budget = minOf(maxPageBytes, remaining)
        fun limit(): Nothing {
            if (remaining < maxPageBytes) throw ScanDraftLimit("This scan draft has reached its storage limit.")
            throw ScanDraftLimit("This image is larger than the 32 MB scan draft limit.")
        }
        var total = 0L
        try {
            (source() ?: throw ScanDraftMissingSource()).use { input ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        if (Thread.currentThread().isInterrupted) throw IOException("Image copy interrupted")
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        total += count
                        if (total > budget) limit()
                        output.write(buffer, 0, count)
                    }
                    if (total == 0L) throw EOFException("Empty image")
                    output.fd.sync()
                }
            }
            Files.move(temporary.toPath(), final.toPath(), ATOMIC_MOVE)
            return ScanDraftPage(id, final.name)
        } finally {
            temporary.delete()
        }
    }

    private fun ensureDirectory() {
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Could not create draft storage")
    }

    private fun deleteUnreferenced(pages: List<ScanDraftPage>) {
        val names = pages.mapTo(HashSet()) { it.fileName }
        directory.listFiles()?.forEach { file ->
            if (file.name == workingManifest.name ||
                PAGE_NAME.matches(file.name) && file.name !in names ||
                file.name.endsWith(".part") && PAGE_NAME.matches(file.name.removeSuffix(".part"))
            ) file.delete()
        }
    }

    private companion object {
        const val MANIFEST = "pages.bin"
        const val MAGIC = 0x53574446 // SWDF
        const val VERSION = 1
        const val MAX_PAGES = 100
        const val MAX_PAGE_BYTES = 32L * 1024 * 1024
        const val MAX_DRAFT_BYTES = 512L * 1024 * 1024
        val PAGE_NAME = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.page")
    }
}
