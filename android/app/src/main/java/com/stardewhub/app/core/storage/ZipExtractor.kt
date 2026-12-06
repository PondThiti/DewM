package com.stardewhub.app.core.storage

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton

data class ZipExtractResult(
    val extractedFiles: Int,
    val topLevelFolders: Set<String>
)

enum class ModArchiveKind {
    VALID_MOD,
    PC_SMAPI_INSTALLER,
    ANDROID_SMAPI_API,
    SOURCE_CODE,
    ANDROID_APK,
    NO_MANIFEST,
    INVALID_ZIP
}

data class ModArchiveInspection(
    val kind: ModArchiveKind,
    val manifestCount: Int = 0,
    val errorMessage: String? = null
) {
    val isValidMod: Boolean get() = kind == ModArchiveKind.VALID_MOD
}

@Singleton
class ZipExtractor @Inject constructor(
    @ApplicationContext private val context: Context
) {
    /**
     * Inspects a mod ZIP file before extraction to prevent accidentally extracting PC SMAPI installers
     * (e.g. "SMAPI 4.5.2 installer"), Android SMAPI API packages, source archives, APKs, or non-mod ZIPs
     * into /storage/emulated/0/DewM/Mods.
     */
    suspend fun inspectModZipFile(file: File): ModArchiveInspection = withContext(Dispatchers.IO) {
        if (!file.exists() || file.length() < 4L) {
            return@withContext ModArchiveInspection(
                kind = ModArchiveKind.INVALID_ZIP,
                errorMessage = "Selected file is empty or unreadable."
            )
        }
        runCatching {
            FileInputStream(file).use { stream -> inspectModZipStream(stream) }
        }.getOrElse { err ->
            ModArchiveInspection(
                kind = ModArchiveKind.INVALID_ZIP,
                errorMessage = "Invalid or corrupted ZIP archive (${err.message ?: err.javaClass.simpleName})."
            )
        }
    }

    suspend fun inspectModZipUri(zipUri: Uri): ModArchiveInspection = withContext(Dispatchers.IO) {
        runCatching {
            val stream = context.contentResolver.openInputStream(zipUri)
                ?: return@withContext ModArchiveInspection(
                    kind = ModArchiveKind.INVALID_ZIP,
                    errorMessage = "Unable to open selected ZIP archive."
                )
            stream.use { inspectModZipStream(it) }
        }.getOrElse { err ->
            ModArchiveInspection(
                kind = ModArchiveKind.INVALID_ZIP,
                errorMessage = "Invalid or corrupted ZIP archive (${err.message ?: err.javaClass.simpleName})."
            )
        }
    }

    private fun inspectModZipStream(inputStream: InputStream): ModArchiveInspection {
        var totalEntries = 0
        var manifestCount = 0
        var isPcSmapiInstaller = false
        var hasSmapiDll = false
        var isSourceCode = false
        var hasAndroidManifest = false
        var hasClassesDex = false

        ZipInputStream(BufferedInputStream(inputStream)).use { zis ->
            var entry: ZipEntry? = zis.nextEntry
            while (entry != null) {
                val cleanPath = sanitizeZipPath(entry.name)
                    ?: return ModArchiveInspection(
                        kind = ModArchiveKind.INVALID_ZIP,
                        errorMessage = "Blocked unsafe ZIP entry path: ${entry.name}"
                    )
                if (cleanPath.isNotEmpty() && !cleanPath.startsWith("__MACOSX/", ignoreCase = true) && !entry.isDirectory) {
                    totalEntries++
                    val fileName = cleanPath.substringAfterLast('/')
                    if (fileName.equals("manifest.json", ignoreCase = true)) {
                        manifestCount++
                    }
                    if (fileName.equals("install on Windows.bat", ignoreCase = true) ||
                        fileName.equals("install on Linux.sh", ignoreCase = true) ||
                        fileName.equals("install on macOS.command", ignoreCase = true) ||
                        fileName.equals("install.dat", ignoreCase = true) ||
                        fileName.equals("SMAPI.Installer.dll", ignoreCase = true) ||
                        fileName.equals("SMAPI.Installer.exe", ignoreCase = true)
                    ) {
                        isPcSmapiInstaller = true
                    }
                    if (fileName.equals("StardewModdingAPI.dll", ignoreCase = true)) {
                        hasSmapiDll = true
                    }
                    if (fileName.equals("StardewModdingAPI.csproj", ignoreCase = true) ||
                        cleanPath.contains("/src/SMAPI/", ignoreCase = true)
                    ) {
                        isSourceCode = true
                    }
                    if (cleanPath.equals("AndroidManifest.xml", ignoreCase = true)) {
                        hasAndroidManifest = true
                    }
                    if (cleanPath.equals("classes.dex", ignoreCase = true)) {
                        hasClassesDex = true
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        if (totalEntries == 0) {
            return ModArchiveInspection(
                kind = ModArchiveKind.INVALID_ZIP,
                errorMessage = "ZIP archive contains no files."
            )
        }

        if (isPcSmapiInstaller && manifestCount == 0) {
            return ModArchiveInspection(
                kind = ModArchiveKind.PC_SMAPI_INSTALLER,
                errorMessage = "This is the PC SMAPI Installer (not a mod) and cannot run on Android. MiniDew already includes SMAPI Android 4.5.2.1 built-in — do NOT put SMAPI in the Mods folder."
            )
        }

        if (hasSmapiDll && manifestCount == 0) {
            return ModArchiveInspection(
                kind = ModArchiveKind.ANDROID_SMAPI_API,
                errorMessage = "This is SMAPI Android API (not a mod). Install it from the SMAPI tab instead (or use MiniDew's built-in SMAPI 4.5.2.1)."
            )
        }

        if (isSourceCode && manifestCount == 0) {
            return ModArchiveInspection(
                kind = ModArchiveKind.SOURCE_CODE,
                errorMessage = "This archive contains source code, not an installable mod (missing manifest.json)."
            )
        }

        if (hasAndroidManifest && hasClassesDex && manifestCount == 0) {
            return ModArchiveInspection(
                kind = ModArchiveKind.ANDROID_APK,
                errorMessage = "This is an Android APK file, not a Stardew Valley mod ZIP."
            )
        }

        if (manifestCount == 0) {
            return ModArchiveInspection(
                kind = ModArchiveKind.NO_MANIFEST,
                errorMessage = "No manifest.json found in this ZIP — it is not a valid SMAPI mod."
            )
        }

        return ModArchiveInspection(
            kind = ModArchiveKind.VALID_MOD,
            manifestCount = manifestCount
        )
    }
    /**
     * Verifies ZIP magic header and checks that all entries have safe relative paths.
     */
    suspend fun verifyZipFile(file: File): Boolean = withContext(Dispatchers.IO) {
        if (!file.exists() || file.length() < 4L) return@withContext false
        val header = ByteArray(4)
        FileInputStream(file).use { input ->
            if (input.read(header) != 4) return@withContext false
        }
        val isZipHeader = header[0] == 0x50.toByte() &&
            header[1] == 0x4B.toByte() &&
            (header[2] == 0x03.toByte() || header[2] == 0x05.toByte())
        if (!isZipHeader) return@withContext false

        runCatching {
            var count = 0
            ZipInputStream(BufferedInputStream(FileInputStream(file))).use { zis ->
                var entry: ZipEntry? = zis.nextEntry
                while (entry != null) {
                    val normalized = sanitizeZipPath(entry.name)
                        ?: return@withContext false
                    if (normalized.isNotEmpty()) count++
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
            count > 0
        }.getOrDefault(false)
    }

    /**
     * Fast direct java.io.File extraction into Android 11+ shared storage (e.g. /storage/emulated/0/DewM/Mods).
     */
    suspend fun extractZipFileToDirectory(
        zipFile: File,
        targetDir: File,
        fallbackFolderName: String? = null,
        onProgress: (Int) -> Unit = {}
    ): ZipExtractResult = withContext(Dispatchers.IO) {
        FileInputStream(zipFile).use { stream ->
            extractStreamToDirectory(stream, targetDir, fallbackFolderName, onProgress)
        }
    }

    suspend fun extractZipUriToDirectory(
        zipUri: Uri,
        targetDir: File,
        fallbackFolderName: String? = null,
        onProgress: (Int) -> Unit = {}
    ): ZipExtractResult = withContext(Dispatchers.IO) {
        val stream = context.contentResolver.openInputStream(zipUri)
            ?: throw IllegalStateException("Unable to open selected ZIP archive.")
        stream.use {
            extractStreamToDirectory(it, targetDir, fallbackFolderName, onProgress)
        }
    }

    suspend fun extractAssetZipToDirectory(
        assetPath: String,
        targetDir: File,
        fallbackFolderName: String? = null,
        onProgress: (Int) -> Unit = {}
    ): ZipExtractResult = withContext(Dispatchers.IO) {
        context.assets.open(assetPath).use { stream ->
            extractStreamToDirectory(stream, targetDir, fallbackFolderName, onProgress)
        }
    }

    private fun extractStreamToDirectory(
        inputStream: InputStream,
        targetDir: File,
        fallbackFolderName: String?,
        onProgress: (Int) -> Unit
    ): ZipExtractResult {
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            throw IllegalStateException("Cannot create target Mods directory: ${targetDir.absolutePath}")
        }
        val canonicalTarget = targetDir.canonicalFile
        val canonicalTargetPrefix = canonicalTarget.path + File.separator

        val topFolders = LinkedHashSet<String>()
        var extractedFiles = 0
        val buffer = ByteArray(32 * 1024)
        val safeFallback = fallbackFolderName
            ?.substringBeforeLast('.')
            ?.replace(Regex("""[^a-zA-Z0-9._\-\s]"""), "_")
            ?.trim()
            ?.takeIf { it.isNotBlank() }

        ZipInputStream(BufferedInputStream(inputStream)).use { zis ->
            var entry: ZipEntry? = zis.nextEntry
            while (entry != null) {
                val cleanPath = sanitizeZipPath(entry.name)
                    ?: throw SecurityException("Blocked unsafe ZIP entry path: ${entry.name}")
                if (cleanPath.isEmpty() || cleanPath.startsWith("__MACOSX/")) {
                    zis.closeEntry()
                    entry = zis.nextEntry
                    continue
                }

                val segments = cleanPath.split('/').filter { it.isNotEmpty() }
                if (segments.isEmpty()) {
                    zis.closeEntry()
                    entry = zis.nextEntry
                    continue
                }

                // If archive puts manifest.json directly at root with no wrapping folder, wrap under fallbackFolderName
                val effectiveSegments = if (segments.size == 1 && !entry.isDirectory && safeFallback != null) {
                    listOf(safeFallback, segments.first())
                } else {
                    segments
                }

                if (effectiveSegments.size > 1 || entry.isDirectory) {
                    topFolders += effectiveSegments.first()
                }

                val outFile = File(canonicalTarget, effectiveSegments.joinToString(File.separator))
                val canonicalOut = outFile.canonicalFile
                if (!canonicalOut.path.startsWith(canonicalTargetPrefix) && canonicalOut != canonicalTarget) {
                    throw SecurityException("Blocked Zip-Slip target: ${entry.name}")
                }

                if (entry.isDirectory) {
                    canonicalOut.mkdirs()
                } else {
                    canonicalOut.parentFile?.mkdirs()
                    BufferedOutputStream(FileOutputStream(canonicalOut)).use { out ->
                        var read: Int
                        while (zis.read(buffer).also { read = it } != -1) {
                            out.write(buffer, 0, read)
                        }
                    }
                    extractedFiles++
                    onProgress(extractedFiles)
                }

                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        return ZipExtractResult(
            extractedFiles = extractedFiles,
            topLevelFolders = topFolders
        )
    }

    suspend fun extractZipFileToSafTree(
        zipFile: File,
        targetTreeUriString: String,
        onProgress: (Int) -> Unit = {}
    ): ZipExtractResult = withContext(Dispatchers.IO) {
        FileInputStream(zipFile).use { stream ->
            extractStreamToSafTree(stream, targetTreeUriString, onProgress)
        }
    }

    suspend fun extractZipUriToSafTree(
        zipUri: Uri,
        targetTreeUriString: String,
        onProgress: (Int) -> Unit = {}
    ): ZipExtractResult = withContext(Dispatchers.IO) {
        val stream = context.contentResolver.openInputStream(zipUri)
            ?: throw IllegalStateException("Unable to open selected ZIP archive.")
        stream.use {
            extractStreamToSafTree(it, targetTreeUriString, onProgress)
        }
    }

    suspend fun extractAssetZipToSafTree(
        assetPath: String,
        targetTreeUriString: String,
        onProgress: (Int) -> Unit = {}
    ): ZipExtractResult = withContext(Dispatchers.IO) {
        context.assets.open(assetPath).use { stream ->
            extractStreamToSafTree(stream, targetTreeUriString, onProgress)
        }
    }

    private fun extractStreamToSafTree(
        inputStream: InputStream,
        targetTreeUriString: String,
        onProgress: (Int) -> Unit
    ): ZipExtractResult {
        val rootDir = DocumentFile.fromTreeUri(context, Uri.parse(targetTreeUriString))
            ?: throw IllegalStateException("Mods folder SAF permission is missing or expired.")
        if (!rootDir.canWrite()) {
            throw IllegalStateException("Cannot write to the selected SAF folder.")
        }

        val dirCache = HashMap<String, DocumentFile>()
        dirCache[""] = rootDir
        val topFolders = LinkedHashSet<String>()
        var extractedFiles = 0
        val buffer = ByteArray(16 * 1024)

        ZipInputStream(BufferedInputStream(inputStream)).use { zis ->
            var entry: ZipEntry? = zis.nextEntry
            while (entry != null) {
                val cleanPath = sanitizeZipPath(entry.name)
                if (cleanPath == null) {
                    throw SecurityException("Blocked unsafe ZIP entry path: ${entry.name}")
                }
                if (cleanPath.isEmpty() || cleanPath.startsWith("__MACOSX/")) {
                    zis.closeEntry()
                    entry = zis.nextEntry
                    continue
                }

                val segments = cleanPath.split('/').filter { it.isNotEmpty() }
                if (segments.isEmpty()) {
                    zis.closeEntry()
                    entry = zis.nextEntry
                    continue
                }

                if (segments.size > 1 || entry.isDirectory) {
                    topFolders += segments.first()
                }

                if (entry.isDirectory) {
                    ensureDirectory(segments, dirCache)
                } else {
                    val parentSegments = segments.dropLast(1)
                    val fileName = segments.last()
                    val parentDoc = ensureDirectory(parentSegments, dirCache)

                    // Overwrite existing file cleanly if updating a mod
                    parentDoc.findFile(fileName)?.delete()

                    val mimeType = guessMimeType(fileName)
                    val targetFile = parentDoc.createFile(mimeType, fileName)
                        ?: throw IllegalStateException("Failed to create file: $cleanPath")

                    context.contentResolver.openOutputStream(targetFile.uri, "w")?.use { out ->
                        var read: Int
                        while (zis.read(buffer).also { read = it } != -1) {
                            out.write(buffer, 0, read)
                        }
                    } ?: throw IllegalStateException("Failed to open output stream for $cleanPath")

                    extractedFiles++
                    onProgress(extractedFiles)
                }

                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        return ZipExtractResult(
            extractedFiles = extractedFiles,
            topLevelFolders = topFolders
        )
    }

    private fun ensureDirectory(
        segments: List<String>,
        cache: MutableMap<String, DocumentFile>
    ): DocumentFile {
        var currentKey = ""
        var currentDir = cache.getValue("")
        for (segment in segments) {
            val nextKey = if (currentKey.isEmpty()) segment else "$currentKey/$segment"
            val cached = cache[nextKey]
            if (cached != null) {
                currentDir = cached
            } else {
                val existing = currentDir.findFile(segment)
                val nextDir = if (existing != null && existing.isDirectory) {
                    existing
                } else {
                    currentDir.createDirectory(segment)
                        ?: throw IllegalStateException("Failed to create directory: $nextKey")
                }
                cache[nextKey] = nextDir
                currentDir = nextDir
            }
            currentKey = nextKey
        }
        return currentDir
    }

    private fun sanitizeZipPath(rawName: String): String? {
        val normalized = rawName.replace('\\', '/').trimStart('/')
        val parts = normalized.split('/')
        for (part in parts) {
            if (part == "..") return null
        }
        return normalized.trimEnd('/')
    }

    private fun guessMimeType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext.isEmpty()) return "application/octet-stream"
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: "application/octet-stream"
    }
}
