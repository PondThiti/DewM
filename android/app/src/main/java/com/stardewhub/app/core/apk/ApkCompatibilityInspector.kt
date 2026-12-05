package com.stardewhub.app.core.apk

import android.content.Context
import android.net.Uri
import android.os.Build
import android.system.Os
import android.system.OsConstants
import com.stardewhub.app.domain.model.DiscoveredGameCandidate
import com.stardewhub.app.domain.model.GameSourceType
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import javax.inject.Inject
import javax.inject.Singleton

data class ApkCompatReport(
    val sourceName: String,
    val arm64LibCount: Int,
    val elfUnder16KbLibs: List<String>,
    val compressedNativeLibs: List<String>,
    val unaligned16KbZipCount: Int,
    val detectedInjectors: List<String>,
    val devicePageSizeBytes: Long,
    val isXiaomiOrPoco: Boolean,
    val criticalIssues: List<String>,
    val warnings: List<String>
) {
    val isUniversal16KbReady: Boolean
        get() = criticalIssues.isEmpty() && unaligned16KbZipCount == 0
}

/**
 * Inspects a Stardew Valley APK for universal Android 14–16 & 16KB memory-page compatibility
 * (including Xiaomi POCO X8 Pro / HyperOS / Snapdragon 8 / Dimensity 8400+):
 * - ELF64 PT_LOAD p_align >= 0x4000 (16KB) on arm64-v8a native .so libraries
 * - ZIP uncompressed data offset alignment (offset % 16384 == 0)
 * - Compressed .so libraries that break when extractNativeLibs=false
 * - Known crash-inducing third-party native injectors (libAPKVISION.so, libstub.so, AVConfig.json)
 */
@Singleton
class ApkCompatibilityInspector @Inject constructor(
    @ApplicationContext private val context: Context
) {
    suspend fun inspectCandidate(candidate: DiscoveredGameCandidate): ApkCompatReport =
        withContext(Dispatchers.IO) {
            val pageSize = runCatching { Os.sysconf(OsConstants._SC_PAGESIZE) }.getOrDefault(4096L)
            val isXiaomiOrPoco = listOf(Build.MANUFACTURER, Build.BRAND, Build.MODEL).any { v ->
                v.orEmpty().let {
                    it.contains("xiaomi", ignoreCase = true) ||
                        it.contains("poco", ignoreCase = true) ||
                        it.contains("redmi", ignoreCase = true)
                }
            }

            val apkFilesToInspect = mutableListOf<File>()
            var tempCopy: File? = null

            when (candidate.sourceType) {
                GameSourceType.INSTALLED_PACKAGE -> {
                    candidate.filePath?.let { File(it) }?.takeIf { it.exists() && it.canRead() }
                        ?.let { apkFilesToInspect += it }
                    candidate.splitApkPaths.forEach { sp ->
                        File(sp).takeIf { it.exists() && it.canRead() }?.let { apkFilesToInspect += it }
                    }
                }

                GameSourceType.LOCAL_ARCHIVE -> {
                    val f = candidate.filePath?.let { File(it) }
                    if (f != null && f.exists() && f.canRead() && f.name.endsWith(".apk", ignoreCase = true)) {
                        apkFilesToInspect += f
                    }
                }

                GameSourceType.SAF_DOCUMENT -> {
                    val uriStr = candidate.documentUri
                    if (!uriStr.isNullOrBlank() && candidate.displayName.endsWith(".apk", ignoreCase = true)) {
                        val tmp = File(context.cacheDir, "compat_inspect_tmp.apk")
                        runCatching {
                            context.contentResolver.openInputStream(Uri.parse(uriStr))?.use { input ->
                                FileOutputStream(tmp).use { out -> input.copyTo(out, 64 * 1024) }
                            }
                            if (tmp.exists() && tmp.length() > 0L) {
                                tempCopy = tmp
                                apkFilesToInspect += tmp
                            }
                        }
                    }
                }

                GameSourceType.NONE -> Unit
            }

            try {
                if (apkFilesToInspect.isEmpty()) {
                    return@withContext ApkCompatReport(
                        sourceName = candidate.displayName,
                        arm64LibCount = 0,
                        elfUnder16KbLibs = emptyList(),
                        compressedNativeLibs = emptyList(),
                        unaligned16KbZipCount = 0,
                        detectedInjectors = emptyList(),
                        devicePageSizeBytes = pageSize,
                        isXiaomiOrPoco = isXiaomiOrPoco,
                        criticalIssues = emptyList(),
                        warnings = listOf("APK binary inspection skipped for bundle/unreadable source (${candidate.displayName}).")
                    )
                }

                val elfUnder16Kb = mutableListOf<String>()
                val compressedLibs = mutableListOf<String>()
                val detectedInjectors = mutableListOf<String>()
                var arm64Count = 0
                var unaligned16KbZipCount = 0

                for (apkFile in apkFilesToInspect) {
                    val offsets = readZipNativeOffsets(apkFile)
                    runCatching {
                        ZipFile(apkFile).use { zip ->
                            val entries = zip.entries()
                            while (entries.hasMoreElements()) {
                                val entry = entries.nextElement()
                                val name = entry.name

                                for ((pattern, label) in KNOWN_INJECTORS) {
                                    if (name.endsWith(pattern, ignoreCase = true) && label !in detectedInjectors) {
                                        detectedInjectors += label
                                    }
                                }

                                if (!name.startsWith("lib/", ignoreCase = true) ||
                                    !name.endsWith(".so", ignoreCase = true)
                                ) {
                                    continue
                                }

                                val zipMeta = offsets[name]
                                if (zipMeta != null) {
                                    if (zipMeta.first != 0) {
                                        compressedLibs += name
                                    } else if (name.startsWith("lib/arm64-v8a/", ignoreCase = true) &&
                                        zipMeta.second % PAGE_16KB != 0L
                                    ) {
                                        unaligned16KbZipCount++
                                    }
                                }

                                if (name.startsWith("lib/arm64-v8a/", ignoreCase = true)) {
                                    arm64Count++
                                    val minAlign = readMinElf64PtLoadAlign(zip, entry)
                                    if (minAlign != null && minAlign in 1L until PAGE_16KB) {
                                        elfUnder16Kb += "${name.substringAfterLast('/')} (0x${minAlign.toString(16)})"
                                    }
                                }
                            }
                        }
                    }
                }

                val critical = mutableListOf<String>()
                val warnings = mutableListOf<String>()

                if (detectedInjectors.isNotEmpty()) {
                    critical += "Detected 3rd-party native hook/stub: ${detectedInjectors.joinToString(", ")}. DobbyHook/Dex2C injections crash on Xiaomi/POCO HyperOS & Android 14–16 — use the clean Google Play APK."
                }
                if (elfUnder16Kb.isNotEmpty()) {
                    critical += "4KB ELF alignment in ${elfUnder16Kb.joinToString(", ")} (requires 16KB / 0x4000 for modern Android 15/16 devices)."
                }
                if (compressedLibs.isNotEmpty()) {
                    critical += "${compressedLibs.size} compressed native .so file(s) (${compressedLibs.take(3).joinToString(", ")}) fail when extractNativeLibs=false."
                }
                if (unaligned16KbZipCount > 0) {
                    warnings += "$unaligned16KbZipCount arm64-v8a .so file(s) are not 16KB ZIP-aligned (zipalign -P 16). MiniDew APK builds apply automatic 16KB alignment."
                }
                if (isXiaomiOrPoco) {
                    warnings += "Xiaomi/POCO (${Build.MODEL}) HyperOS tip: Set Battery Saver to 'No restrictions' for MiniDew & Stardew Valley."
                }

                ApkCompatReport(
                    sourceName = candidate.displayName,
                    arm64LibCount = arm64Count,
                    elfUnder16KbLibs = elfUnder16Kb,
                    compressedNativeLibs = compressedLibs,
                    unaligned16KbZipCount = unaligned16KbZipCount,
                    detectedInjectors = detectedInjectors,
                    devicePageSizeBytes = pageSize,
                    isXiaomiOrPoco = isXiaomiOrPoco,
                    criticalIssues = critical,
                    warnings = warnings
                )
            } finally {
                tempCopy?.delete()
            }
        }

    private fun readMinElf64PtLoadAlign(zip: ZipFile, entry: ZipEntry): Long? {
        return runCatching {
            zip.getInputStream(entry).use { input ->
                val header = ByteArray(64)
                if (!readFully(input, header, 64)) return null
                if (header[0] != 0x7F.toByte() || header[1] != 'E'.code.toByte() ||
                    header[2] != 'L'.code.toByte() || header[3] != 'F'.code.toByte()
                ) return null
                if (header[4].toInt() != 2 || header[5].toInt() != 1) return null

                val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
                val phoff = bb.getLong(32)
                val phentsize = bb.getShort(54).toInt() and 0xFFFF
                val phnum = bb.getShort(56).toInt() and 0xFFFF
                if (phentsize < 56 || phnum == 0 || phoff < 64 || phoff > 1024 * 1024) return null

                val toSkip = phoff - 64
                if (toSkip > 0 && !skipExact(input, toSkip)) return null

                val tableLen = phentsize * phnum
                if (tableLen > 256 * 1024) return null
                val table = ByteArray(tableLen)
                if (!readFully(input, table, tableLen)) return null

                val tb = ByteBuffer.wrap(table).order(ByteOrder.LITTLE_ENDIAN)
                var minAlign: Long? = null
                for (i in 0 until phnum) {
                    val off = i * phentsize
                    val pType = tb.getInt(off)
                    if (pType != 1) continue
                    val pAlign = tb.getLong(off + 48)
                    if (minAlign == null || pAlign < minAlign) minAlign = pAlign
                }
                minAlign
            }
        }.getOrNull()
    }

    private fun readZipNativeOffsets(file: File): Map<String, Pair<Int, Long>> {
        val map = HashMap<String, Pair<Int, Long>>()
        runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val len = raf.length()
                if (len < 22L) return map
                val searchLen = minOf(len, 65557L).toInt()
                val tail = ByteArray(searchLen)
                raf.seek(len - searchLen)
                raf.readFully(tail)

                var eocd = -1
                for (i in (searchLen - 22) downTo 0) {
                    if (tail[i] == 0x50.toByte() && tail[i + 1] == 0x4B.toByte() &&
                        tail[i + 2] == 0x05.toByte() && tail[i + 3] == 0x06.toByte()
                    ) {
                        eocd = i
                        break
                    }
                }
                if (eocd < 0) return map

                val tbb = ByteBuffer.wrap(tail).order(ByteOrder.LITTLE_ENDIAN)
                val cdSize = tbb.getInt(eocd + 12).toLong() and 0xFFFFFFFFL
                val cdOffset = tbb.getInt(eocd + 16).toLong() and 0xFFFFFFFFL
                if (cdSize > 32 * 1024 * 1024 || cdOffset + cdSize > len) return map

                val cd = ByteArray(cdSize.toInt())
                raf.seek(cdOffset)
                raf.readFully(cd)
                val cbb = ByteBuffer.wrap(cd).order(ByteOrder.LITTLE_ENDIAN)
                val lh = ByteArray(30)
                val lbb = ByteBuffer.wrap(lh).order(ByteOrder.LITTLE_ENDIAN)

                var pos = 0
                while (pos + 46 <= cd.size) {
                    if (cd[pos] != 0x50.toByte() || cd[pos + 1] != 0x4B.toByte() ||
                        cd[pos + 2] != 0x01.toByte() || cd[pos + 3] != 0x02.toByte()
                    ) break

                    val method = cbb.getShort(pos + 10).toInt() and 0xFFFF
                    val nameLen = cbb.getShort(pos + 28).toInt() and 0xFFFF
                    val extraLen = cbb.getShort(pos + 30).toInt() and 0xFFFF
                    val commentLen = cbb.getShort(pos + 32).toInt() and 0xFFFF
                    val localOffset = cbb.getInt(pos + 42).toLong() and 0xFFFFFFFFL
                    if (pos + 46 + nameLen > cd.size) break

                    val entryName = String(cd, pos + 46, nameLen, Charsets.UTF_8)
                    if (entryName.startsWith("lib/", ignoreCase = true) &&
                        entryName.endsWith(".so", ignoreCase = true) &&
                        localOffset + 30L <= len
                    ) {
                        raf.seek(localOffset)
                        raf.readFully(lh)
                        val lhNameLen = lbb.getShort(26).toInt() and 0xFFFF
                        val lhExtraLen = lbb.getShort(28).toInt() and 0xFFFF
                        val dataOffset = localOffset + 30L + lhNameLen + lhExtraLen
                        map[entryName] = method to dataOffset
                    }
                    pos += 46 + nameLen + extraLen + commentLen
                }
            }
        }
        return map
    }

    private fun readFully(input: InputStream, buf: ByteArray, count: Int): Boolean {
        var off = 0
        while (off < count) {
            val r = input.read(buf, off, count - off)
            if (r <= 0) return false
            off += r
        }
        return true
    }

    private fun skipExact(input: InputStream, count: Long): Boolean {
        val sink = ByteArray(4096)
        var rem = count
        while (rem > 0L) {
            val r = input.read(sink, 0, minOf(sink.size.toLong(), rem).toInt())
            if (r <= 0) return false
            rem -= r
        }
        return true
    }

    companion object {
        private const val PAGE_16KB = 16384L

        private val KNOWN_INJECTORS = listOf(
            "libAPKVISION.so" to "APKVision DobbyHook (libAPKVISION.so)",
            "libstub.so" to "NP Manager Dex2C Stub (libstub.so)",
            "assets/AVConfig.json" to "APKVision Overlay Font (assets/AVConfig.json)"
        )
    }
}
