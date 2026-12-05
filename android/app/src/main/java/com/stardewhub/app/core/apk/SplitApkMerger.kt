package com.stardewhub.app.core.apk

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Copies the user's legitimately installed Stardew Valley base + split APKs
 * (or merges an .apks/.xapk archive) into a single unsigned universal APK
 * using low-memory streaming so large game assets never cause OOM.
 */
@Singleton
class SplitApkMerger @Inject constructor() {

    suspend fun copyInstalledApksToWorkspace(
        baseApkPath: String,
        splitApkPaths: List<String>,
        workDir: File,
        onLog: (String) -> Unit
    ): List<File> = withContext(Dispatchers.IO) {
        if (!workDir.exists()) workDir.mkdirs()
        val copied = mutableListOf<File>()

        val baseSrc = File(baseApkPath)
        require(baseSrc.exists() && baseSrc.canRead()) {
            "Cannot read installed base APK at $baseApkPath"
        }
        val baseDst = File(workDir, "base.apk")
        baseSrc.copyTo(baseDst, overwrite = true)
        copied += baseDst
        onLog("Copied base APK (${formatMb(baseDst.length())})")

        splitApkPaths.forEachIndexed { index, splitPath ->
            val src = File(splitPath)
            if (src.exists() && src.canRead()) {
                val dst = File(workDir, "split_${index}_${src.name}")
                src.copyTo(dst, overwrite = true)
                copied += dst
                onLog("Copied split APK ${src.name} (${formatMb(dst.length())})")
            }
        }
        copied
    }

    /**
     * Copies a verified local `.apk` or unpacks a local `.apks`/`.xapk` bundle into [workDir].
     */
    suspend fun prepareLocalArchiveToWorkspace(
        archiveFile: File,
        workDir: File,
        onLog: (String) -> Unit
    ): List<File> = withContext(Dispatchers.IO) {
        if (!workDir.exists()) workDir.mkdirs()
        require(archiveFile.exists() && archiveFile.canRead()) {
            "Cannot read game archive at ${archiveFile.absolutePath}"
        }
        val lower = archiveFile.name.lowercase()
        if (lower.endsWith(".apks") || lower.endsWith(".xapk")) {
            onLog("Unpacking local bundle ${archiveFile.name} (${formatMb(archiveFile.length())})…")
            val unpacked = unpackApksBundleIfNeeded(archiveFile, File(workDir, "unpacked_local"), onLog)
            require(unpacked.isNotEmpty()) { "No .apk entries found inside ${archiveFile.name}." }
            unpacked
        } else {
            val baseDst = File(workDir, "base.apk")
            archiveFile.copyTo(baseDst, overwrite = true)
            onLog("Copied local APK ${archiveFile.name} (${formatMb(baseDst.length())})")
            listOf(baseDst)
        }
    }

    /**
     * Streams a user-selected SAF document (`content://` URI for `.apk`, `.apks`, or `.xapk`)
     * into [workDir] using low-memory streaming and unpacks bundles if needed.
     */
    suspend fun prepareSafDocumentToWorkspace(
        context: Context,
        uri: Uri,
        displayName: String,
        workDir: File,
        onLog: (String) -> Unit
    ): List<File> = withContext(Dispatchers.IO) {
        if (!workDir.exists()) workDir.mkdirs()
        val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "selected_game.apk" }
        val lower = safeName.lowercase()
        val isBundle = lower.endsWith(".apks") || lower.endsWith(".xapk")
        val targetFile = File(workDir, if (isBundle) safeName else "base.apk")

        onLog("Streaming selected SAF file $displayName into workspace…")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(targetFile).use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        } ?: throw IllegalStateException("Cannot open selected SAF document ($displayName). Please re-select the file.")

        onLog("Copied SAF document (${formatMb(targetFile.length())})")
        if (isBundle) {
            val unpacked = unpackApksBundleIfNeeded(targetFile, File(workDir, "unpacked_saf"), onLog)
            require(unpacked.isNotEmpty()) { "No .apk entries found inside $displayName." }
            unpacked
        } else {
            listOf(targetFile)
        }
    }

    /**
     * Unpacks an .apks or .xapk container into individual .apk files if present.
     */
    suspend fun unpackApksBundleIfNeeded(
        bundleFile: File,
        extractDir: File,
        onLog: (String) -> Unit
    ): List<File> = withContext(Dispatchers.IO) {
        if (!extractDir.exists()) extractDir.mkdirs()
        val extractedApks = mutableListOf<File>()
        ZipFile(bundleFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (!entry.isDirectory && entry.name.endsWith(".apk", ignoreCase = true)) {
                    val outName = entry.name.substringAfterLast('/')
                    val outFile = File(extractDir, outName)
                    zip.getInputStream(entry).use { input ->
                        FileOutputStream(outFile).use { output ->
                            input.copyTo(output, bufferSize = 64 * 1024)
                        }
                    }
                    extractedApks += outFile
                    onLog("Extracted split from bundle: $outName")
                }
            }
        }
        // Ensure base.apk is first so its AndroidManifest.xml and resources.arsc take precedence
        extractedApks.sortedByDescending {
            it.name.equals("base.apk", ignoreCase = true) || !it.name.startsWith("split_")
        }
    }

    /**
     * Merges a base APK and any split APKs (and optional overlay ZIP) into one unsigned APK.
     * Strips old META-INF signatures, renumbers secondary DEX files cleanly, and keeps
     * resources.arsc and native .so files STORED (uncompressed) for Android 11+ compatibility.
     */
    suspend fun mergeApks(
        apkFiles: List<File>,
        overlayZip: File?,
        outputApk: File,
        onLog: (String) -> Unit
    ): File = withContext(Dispatchers.IO) {
        require(apkFiles.isNotEmpty()) { "No APK files provided for merging." }
        outputApk.parentFile?.mkdirs()
        if (outputApk.exists()) outputApk.delete()

        val writtenEntries = HashSet<String>()
        var nextDexIndex = 1
        val buffer = ByteArray(64 * 1024)

        ZipOutputStream(BufferedOutputStream(FileOutputStream(outputApk))).use { zos ->
            // 1. Write overlay entries first if present so SMAPI patches override matching base entries
            if (overlayZip != null && overlayZip.exists()) {
                onLog("Applying SMAPI overlay archive: ${overlayZip.name}")
                ZipFile(overlayZip).use { overlay ->
                    val entries = overlay.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        if (entry.isDirectory || shouldStripEntry(entry.name)) continue

                        val targetName = resolveTargetEntryName(
                            rawName = entry.name,
                            writtenEntries = writtenEntries,
                            nextDexProvider = {
                                val idx = nextDexIndex++
                                if (idx == 1) "classes.dex" else "classes$idx.dex"
                            }
                        ) ?: continue

                        copyZipEntry(overlay, entry, targetName, zos, buffer)
                        writtenEntries += targetName
                    }
                }
            }

            // 2. Write base APK + split APKs
            for (apk in apkFiles) {
                onLog("Merging entries from ${apk.name}…")
                ZipFile(apk).use { zip ->
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        if (entry.isDirectory || shouldStripEntry(entry.name)) continue

                        // Skip split-only manifests if base AndroidManifest.xml is already written
                        if (entry.name == "AndroidManifest.xml" && writtenEntries.contains("AndroidManifest.xml")) {
                            continue
                        }

                        val targetName = resolveTargetEntryName(
                            rawName = entry.name,
                            writtenEntries = writtenEntries,
                            nextDexProvider = {
                                while (writtenEntries.contains(if (nextDexIndex == 1) "classes.dex" else "classes$nextDexIndex.dex")) {
                                    nextDexIndex++
                                }
                                val idx = nextDexIndex++
                                if (idx == 1) "classes.dex" else "classes$idx.dex"
                            }
                        ) ?: continue

                        copyZipEntry(zip, entry, targetName, zos, buffer)
                        writtenEntries += targetName
                    }
                }
            }
        }

        onLog("Merged APK created (${formatMb(outputApk.length())}, ${writtenEntries.size} entries)")
        outputApk
    }

    private fun resolveTargetEntryName(
        rawName: String,
        writtenEntries: Set<String>,
        nextDexProvider: () -> String
    ): String? {
        if (DEX_REGEX.matches(rawName)) {
            return if (!writtenEntries.contains(rawName)) {
                rawName
            } else {
                nextDexProvider()
            }
        }
        if (writtenEntries.contains(rawName)) return null
        return rawName
    }

    private fun shouldStripEntry(name: String): Boolean {
        val upper = name.uppercase()
        if (upper.startsWith("META-INF/")) {
            return upper == "META-INF/MANIFEST.MF" ||
                upper.endsWith(".SF") ||
                upper.endsWith(".RSA") ||
                upper.endsWith(".DSA") ||
                upper.endsWith(".EC") ||
                upper.startsWith("META-INF/SIG-")
        }
        return name.equals("stamp-cert-sha256", ignoreCase = true)
    }

    private fun mustStoreUncompressed(name: String): Boolean {
        return name == "resources.arsc" || name.endsWith(".so", ignoreCase = true)
    }

    private fun copyZipEntry(
        sourceZip: ZipFile,
        sourceEntry: ZipEntry,
        targetName: String,
        zos: ZipOutputStream,
        buffer: ByteArray
    ) {
        val storeUncompressed = mustStoreUncompressed(targetName)
        val outEntry = ZipEntry(targetName)

        if (storeUncompressed) {
            outEntry.method = ZipEntry.STORED
            val (size, crc) = if (sourceEntry.size >= 0 && sourceEntry.crc >= 0) {
                sourceEntry.size to sourceEntry.crc
            } else {
                computeSizeAndCrc(sourceZip, sourceEntry, buffer)
            }
            outEntry.size = size
            outEntry.compressedSize = size
            outEntry.crc = crc
        } else {
            outEntry.method = ZipEntry.DEFLATED
        }

        zos.putNextEntry(outEntry)
        sourceZip.getInputStream(sourceEntry).use { input ->
            var read: Int
            while (input.read(buffer).also { read = it } != -1) {
                zos.write(buffer, 0, read)
            }
        }
        zos.closeEntry()
    }

    private fun computeSizeAndCrc(
        zipFile: ZipFile,
        entry: ZipEntry,
        buffer: ByteArray
    ): Pair<Long, Long> {
        val crc32 = CRC32()
        var total = 0L
        zipFile.getInputStream(entry).use { input ->
            var read: Int
            while (input.read(buffer).also { read = it } != -1) {
                crc32.update(buffer, 0, read)
                total += read
            }
        }
        return total to crc32.value
    }

    private fun formatMb(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return String.format(java.util.Locale.US, "%.1f MB", mb)
    }

    companion object {
        private val DEX_REGEX = Regex("""^classes\d*\.dex$""")
    }
}
