package com.stardewhub.app.core.apk

import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Writes Android APK ZIP entries with exact on-disk alignment (equivalent to `zipalign -P 16`):
 * - Every uncompressed `.so` native library is 16KB (16384-byte) aligned for Android 15/16 16KB-page devices
 *   (including Xiaomi POCO X8 Pro / HyperOS / Snapdragon 8 / Dimensity 8400+).
 * - `resources.arsc` and other STORED entries are 4-byte aligned.
 */
class AlignedApkZipWriter(outputFile: File) : Closeable {

    private class CountingOutputStream(out: OutputStream) : FilterOutputStream(out) {
        var bytesWritten: Long = 0L
            private set

        override fun write(b: Int) {
            out.write(b)
            bytesWritten++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
            bytesWritten += len
        }
    }

    private val countingOut = CountingOutputStream(BufferedOutputStream(FileOutputStream(outputFile), 64 * 1024))
    private val zos = ZipOutputStream(countingOut)
    private val buffer = ByteArray(64 * 1024)

    fun writeStoredBytes(name: String, data: ByteArray, alignmentBytes: Int = alignmentFor(name)) {
        val crc = CRC32().apply { update(data) }.value
        val entry = createAlignedStoredEntry(name, data.size.toLong(), crc, alignmentBytes)
        zos.putNextEntry(entry)
        zos.write(data)
        zos.closeEntry()
    }

    fun writeDeflatedBytes(name: String, data: ByteArray) {
        val entry = ZipEntry(name).apply {
            method = ZipEntry.DEFLATED
        }
        zos.putNextEntry(entry)
        zos.write(data)
        zos.closeEntry()
    }

    fun writeStoredStream(
        name: String,
        size: Long,
        crc: Long,
        inputStream: InputStream,
        alignmentBytes: Int = alignmentFor(name)
    ) {
        val entry = createAlignedStoredEntry(name, size, crc, alignmentBytes)
        zos.putNextEntry(entry)
        var read: Int
        while (inputStream.read(buffer).also { read = it } != -1) {
            zos.write(buffer, 0, read)
        }
        zos.closeEntry()
    }

    fun writeDeflatedStream(name: String, inputStream: InputStream) {
        val entry = ZipEntry(name).apply {
            method = ZipEntry.DEFLATED
        }
        zos.putNextEntry(entry)
        var read: Int
        while (inputStream.read(buffer).also { read = it } != -1) {
            zos.write(buffer, 0, read)
        }
        zos.closeEntry()
    }

    private fun createAlignedStoredEntry(
        name: String,
        size: Long,
        crc: Long,
        alignmentBytes: Int
    ): ZipEntry {
        zos.flush()
        val nameBytesLen = name.toByteArray(Charsets.UTF_8).size
        val localHeaderEndWithoutExtra = countingOut.bytesWritten + 30L + nameBytesLen
        val padding = if (alignmentBytes > 1) {
            val rem = (localHeaderEndWithoutExtra % alignmentBytes).toInt()
            if (rem == 0) 0 else (alignmentBytes - rem)
        } else {
            0
        }

        return ZipEntry(name).apply {
            method = ZipEntry.STORED
            this.size = size
            this.compressedSize = size
            this.crc = crc
            if (padding > 0) {
                extra = ByteArray(padding)
            }
        }
    }

    override fun close() {
        zos.close()
    }

    companion object {
        const val ALIGN_16KB = 16384
        const val ALIGN_4B = 4

        fun mustStoreUncompressed(name: String): Boolean {
            return name == "resources.arsc" || name.endsWith(".so", ignoreCase = true)
        }

        fun alignmentFor(name: String): Int {
            return when {
                name.endsWith(".so", ignoreCase = true) -> ALIGN_16KB
                name == "resources.arsc" -> ALIGN_4B
                else -> ALIGN_4B
            }
        }
    }
}
