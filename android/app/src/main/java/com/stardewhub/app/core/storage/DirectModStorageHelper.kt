package com.stardewhub.app.core.storage

import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.documentfile.provider.DocumentFile
import com.stardewhub.app.core.common.AppConstants
import com.stardewhub.app.domain.model.InstalledMod
import com.stardewhub.app.domain.model.ModDependency
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Direct java.io.File mod storage engine for Android 11+ shared storage (default: /storage/emulated/0/DewM/Mods).
 *
 * Moves mod management out of the restricted /Android/data tree so Android 11–15 devices (including Xiaomi/HyperOS)
 * can install, enable, disable, delete, and back up mods directly without SAF picker restrictions.
 */
@Singleton
class DirectModStorageHelper @Inject constructor(
    @ApplicationContext private val context: Context
) {
    @OptIn(ExperimentalSerializationApi::class)
    private val lenientJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
        allowTrailingComma = true
    }

    @Suppress("DEPRECATION")
    fun externalStorageRoot(): File = Environment.getExternalStorageDirectory()

    fun hasDirectAccess(): Boolean = StoragePermissionManager.hasAllFilesAccess(context)

    fun resolveModsDir(relativePath: String = AppConstants.DEFAULT_MODS_RELATIVE_PATH): File {
        val clean = relativePath.trim().trim('/').ifBlank { AppConstants.DEFAULT_MODS_RELATIVE_PATH }
        return File(externalStorageRoot(), clean)
    }

    fun resolveSavesDir(): File = File(externalStorageRoot(), AppConstants.DEFAULT_SAVES_RELATIVE_PATH)

    fun resolveSmapiDir(): File = File(externalStorageRoot(), AppConstants.DEFAULT_SMAPI_RELATIVE_PATH)

    fun resolveBackupsDir(): File = File(externalStorageRoot(), AppConstants.DEFAULT_BACKUPS_RELATIVE_PATH)

    fun resolveLogsDir(): File = File(externalStorageRoot(), AppConstants.DEFAULT_LOGS_RELATIVE_PATH)

    fun resolveDownloadsDir(): File = File(externalStorageRoot(), AppConstants.DEFAULT_DOWNLOADS_RELATIVE_PATH)

    fun resolveBuildsDir(): File = File(externalStorageRoot(), AppConstants.DEFAULT_BUILDS_RELATIVE_PATH)

    suspend fun listStagedSmapiZips(): List<File> = withContext(Dispatchers.IO) {
        if (!hasDirectAccess()) return@withContext emptyList()
        val dir = resolveSmapiDir()
        if (!dir.exists() || !dir.isDirectory) return@withContext emptyList()
        dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".zip", ignoreCase = true) && it.length() > 0L }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()
    }

    suspend fun ensureDewMDirectories(
        modsRelativePath: String = AppConstants.DEFAULT_MODS_RELATIVE_PATH
    ): File? = withContext(Dispatchers.IO) {
        if (!hasDirectAccess()) return@withContext null
        val modsDir = resolveModsDir(modsRelativePath)
        runCatching {
            if (!modsDir.exists()) modsDir.mkdirs()
            resolveSmapiDir().mkdirs()
            resolveSavesDir().mkdirs()
            resolveBackupsDir().mkdirs()
            resolveLogsDir().mkdirs()
            resolveDownloadsDir().mkdirs()
            resolveBuildsDir().mkdirs()
        }
        modsDir.takeIf { it.exists() && it.isDirectory }
    }

    suspend fun scanInstalledMods(
        modsRelativePath: String = AppConstants.DEFAULT_MODS_RELATIVE_PATH
    ): List<InstalledMod> = withContext(Dispatchers.IO) {
        if (!hasDirectAccess()) return@withContext emptyList()
        val rootDir = resolveModsDir(modsRelativePath)
        if (!rootDir.exists()) {
            rootDir.mkdirs()
        }
        if (!rootDir.exists() || !rootDir.isDirectory) return@withContext emptyList()

        val results = mutableListOf<InstalledMod>()
        val children = rootDir.listFiles().orEmpty()
        for (child in children) {
            if (!child.isDirectory) continue
            val isChildDisabled = child.name.startsWith(".")
            collectModsRecursive(
                dir = child,
                parentDisabled = isChildDisabled,
                disabledAncestorPath = if (isChildDisabled) child.absolutePath else null,
                depth = 0,
                out = results
            )
        }
        results.sortedBy { it.name.lowercase() }
    }

    /**
     * Safely detects and removes stray non-mod SMAPI installer / SMAPI API folders inside Mods/
     * (e.g. "SMAPI 4.5.2 installer" accidentally extracted into /storage/emulated/0/DewM/Mods).
     * NEVER deletes any folder that contains a manifest.json anywhere inside it.
     */
    suspend fun cleanupInvalidNonModFolders(
        modsRelativePath: String = AppConstants.DEFAULT_MODS_RELATIVE_PATH
    ): List<String> = withContext(Dispatchers.IO) {
        if (!hasDirectAccess()) return@withContext emptyList()
        val rootDir = resolveModsDir(modsRelativePath)
        if (!rootDir.exists() || !rootDir.isDirectory) return@withContext emptyList()

        val removed = mutableListOf<String>()
        for (child in rootDir.listFiles().orEmpty()) {
            if (!child.isDirectory) continue
            if (!isConfirmedInvalidSmapiFolder(child)) continue
            if (runCatching { child.deleteRecursively() }.getOrDefault(false)) {
                removed += child.name
            }
        }
        removed
    }

    private fun isConfirmedInvalidSmapiFolder(dir: File): Boolean {
        // Hard safety guard: NEVER delete any folder containing a manifest.json anywhere inside
        if (containsManifestRecursive(dir, maxDepth = 4)) return false

        // 1. PC SMAPI Installer signature (e.g. "SMAPI 4.5.2 installer")
        if (File(dir, "install on Windows.bat").isFile ||
            File(dir, "install on Linux.sh").isFile ||
            File(dir, "install on macOS.command").isFile
        ) {
            return true
        }

        val internalDir = File(dir, "internal")
        if (internalDir.isDirectory) {
            for (plat in listOf("windows", "linux", "macos")) {
                val platDir = File(internalDir, plat)
                if (File(platDir, "install.dat").isFile ||
                    File(platDir, "SMAPI.Installer.dll").isFile ||
                    File(platDir, "SMAPI.Installer.exe").isFile
                ) {
                    return true
                }
            }
        }

        // 2. Misplaced Android SMAPI API folder
        if (File(dir, "StardewModdingAPI.dll").isFile &&
            (File(dir, "smapi-internal").isDirectory || File(dir, "SMAPI.Toolkit.dll").isFile)
        ) {
            return true
        }

        // 3. Misplaced SMAPI source code folder
        if (File(dir, "StardewModdingAPI.csproj").isFile ||
            File(dir, "src/SMAPI/StardewModdingAPI.csproj").isFile
        ) {
            return true
        }

        return false
    }

    private fun containsManifestRecursive(dir: File, maxDepth: Int, depth: Int = 0): Boolean {
        if (depth > maxDepth) return false
        val children = runCatching { dir.listFiles() }.getOrNull() ?: return true
        for (child in children) {
            if (child.isFile && child.name.equals("manifest.json", ignoreCase = true)) {
                return true
            }
        }
        if (depth == maxDepth) return false
        for (child in children) {
            if (child.isDirectory && containsManifestRecursive(child, maxDepth, depth + 1)) {
                return true
            }
        }
        return false
    }

    private fun collectModsRecursive(
        dir: File,
        parentDisabled: Boolean,
        disabledAncestorPath: String?,
        depth: Int,
        out: MutableList<InstalledMod>
    ) {
        if (depth > 3) return
        val dirName = dir.name
        val ownDisabled = dirName.startsWith(".")
        val isDisabled = parentDisabled || ownDisabled
        val effectiveDisabledAncestor = disabledAncestorPath ?: if (ownDisabled) dir.absolutePath else null

        val files = dir.listFiles().orEmpty()
        val manifestFile = files.firstOrNull {
            it.isFile && it.name.equals("manifest.json", ignoreCase = true)
        }

        if (manifestFile != null) {
            val togglePath = if (parentDisabled && !ownDisabled && disabledAncestorPath != null) {
                disabledAncestorPath
            } else {
                dir.absolutePath
            }
            val parsed = parseManifestFile(
                manifestFile = manifestFile,
                folderName = dirName,
                folderPath = dir.absolutePath,
                toggleFolderPath = togglePath,
                isEnabled = !isDisabled
            )
            if (parsed != null) {
                out += parsed
            }
            return
        }

        for (sub in files) {
            if (sub.isDirectory) {
                collectModsRecursive(
                    dir = sub,
                    parentDisabled = isDisabled,
                    disabledAncestorPath = effectiveDisabledAncestor,
                    depth = depth + 1,
                    out = out
                )
            }
        }
    }

    private fun parseManifestFile(
        manifestFile: File,
        folderName: String,
        folderPath: String,
        toggleFolderPath: String,
        isEnabled: Boolean
    ): InstalledMod? {
        return runCatching {
            val rawText = manifestFile.readText(Charsets.UTF_8)
            val sanitized = stripJsonCommentsAndBom(rawText)
            val obj = lenientJson.parseToJsonElement(sanitized).jsonObject

            val name = obj.stringCaseInsensitive("Name") ?: folderName.removePrefix(".")
            val author = obj.stringCaseInsensitive("Author") ?: "Unknown"
            val version = obj.stringCaseInsensitive("Version") ?: "0.0.0"
            val uniqueId = obj.stringCaseInsensitive("UniqueID")
                ?: "local.${folderName.removePrefix(".")}"
            val description = obj.stringCaseInsensitive("Description") ?: ""
            val minApi = obj.stringCaseInsensitive("MinimumApiVersion")
                ?: obj.stringCaseInsensitive("MinimumLoaderVersion")

            val contentPackFor = obj.objectCaseInsensitive("ContentPackFor")?.let { cp ->
                val cpId = cp.stringCaseInsensitive("UniqueID")
                if (!cpId.isNullOrBlank()) {
                    ModDependency(
                        uniqueId = cpId,
                        minimumVersion = cp.stringCaseInsensitive("MinimumVersion"),
                        isRequired = true
                    )
                } else null
            }

            val dependencies = obj.arrayCaseInsensitive("Dependencies")?.mapNotNull { elem ->
                val depObj = runCatching { elem.jsonObject }.getOrNull() ?: return@mapNotNull null
                val depId = depObj.stringCaseInsensitive("UniqueID") ?: return@mapNotNull null
                val required = depObj.booleanCaseInsensitive("IsRequired") ?: true
                ModDependency(
                    uniqueId = depId,
                    minimumVersion = depObj.stringCaseInsensitive("MinimumVersion"),
                    isRequired = required
                )
            }.orEmpty()

            val updateKeys = obj.arrayCaseInsensitive("UpdateKeys")?.mapNotNull {
                runCatching { it.jsonPrimitive.contentOrNull }.getOrNull()?.takeIf { s -> s.isNotBlank() }
            }.orEmpty()

            InstalledMod(
                folderName = folderName,
                folderUri = "$FILE_PATH_PREFIX$folderPath",
                toggleFolderUri = "$FILE_PATH_PREFIX$toggleFolderPath",
                isEnabled = isEnabled,
                name = name,
                author = author,
                version = version,
                uniqueId = uniqueId,
                description = description,
                minimumApiVersion = minApi,
                contentPackFor = contentPackFor,
                dependencies = dependencies,
                updateKeys = updateKeys
            )
        }.getOrNull()
    }

    fun isDirectPathUri(identifier: String): Boolean = identifier.startsWith(FILE_PATH_PREFIX)

    fun extractFileFromUri(identifier: String): File = File(identifier.removePrefix(FILE_PATH_PREFIX))

    suspend fun setModEnabled(folderIdentifier: String, enable: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val targetDir = extractFileFromUri(folderIdentifier)
                if (!targetDir.exists() || !targetDir.isDirectory) return@runCatching false
                val parent = targetDir.parentFile ?: return@runCatching false
                val currentName = targetDir.name
                val newName = if (enable) {
                    currentName.removePrefix(".")
                } else {
                    if (currentName.startsWith(".")) currentName else ".$currentName"
                }
                if (newName == currentName) return@runCatching true
                val renamedDir = File(parent, newName)
                if (renamedDir.exists()) return@runCatching false
                targetDir.renameTo(renamedDir)
            }.getOrDefault(false)
        }

    suspend fun deleteModFolder(folderIdentifier: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val targetDir = extractFileFromUri(folderIdentifier)
                if (!targetDir.exists()) return@runCatching false
                targetDir.deleteRecursively()
            }.getOrDefault(false)
        }

    suspend fun backupDirectoryToZipUri(
        sourceDir: File,
        targetZipUri: Uri,
        onlyEnabledTopLevel: Boolean = false
    ): Int = withContext(Dispatchers.IO) {
        if (!sourceDir.exists() || !sourceDir.isDirectory) {
            throw IllegalStateException("Source directory does not exist: ${sourceDir.absolutePath}")
        }
        var count = 0
        context.contentResolver.openOutputStream(targetZipUri, "w")?.use { rawOut ->
            ZipOutputStream(BufferedOutputStream(rawOut)).use { zos ->
                count = zipDirectoryRecursive(
                    dir = sourceDir,
                    prefix = "",
                    zos = zos,
                    skipDotPrefixedTopLevel = onlyEnabledTopLevel,
                    isRoot = true
                )
            }
        } ?: throw IllegalStateException("Cannot open destination backup file.")
        count
    }

    suspend fun exportEnabledModsBundleToFile(
        modsRelativePath: String,
        outputZipFile: File
    ): Int = withContext(Dispatchers.IO) {
        val sourceDir = resolveModsDir(modsRelativePath)
        if (!sourceDir.exists() || !sourceDir.isDirectory) {
            throw IllegalStateException("Mods folder not found: ${sourceDir.absolutePath}")
        }
        outputZipFile.parentFile?.mkdirs()
        var count = 0
        ZipOutputStream(BufferedOutputStream(FileOutputStream(outputZipFile))).use { zos ->
            count = zipDirectoryRecursive(
                dir = sourceDir,
                prefix = "",
                zos = zos,
                skipDotPrefixedTopLevel = true,
                isRoot = true
            )
        }
        count
    }

    /**
     * Copies all enabled mods from the Android 11+ shared DewM/Mods directory into a linked
     * SAF tree (for example, SMAPI Launcher's Mods folder when SAF access is granted).
     */
    suspend fun syncEnabledModsToSafTree(
        modsRelativePath: String,
        targetTreeUriString: String
    ): Int = withContext(Dispatchers.IO) {
        val sourceDir = resolveModsDir(modsRelativePath)
        if (!sourceDir.exists() || !sourceDir.isDirectory) return@withContext 0
        val rootDoc = DocumentFile.fromTreeUri(context, Uri.parse(targetTreeUriString))
            ?: throw IllegalStateException("Target SAF folder is not accessible.")
        if (!rootDoc.canWrite()) {
            throw IllegalStateException("Cannot write to target SAF folder.")
        }

        var copiedFiles = 0
        val buffer = ByteArray(16 * 1024)
        for (child in sourceDir.listFiles().orEmpty()) {
            if (child.name.startsWith(".")) continue
            copiedFiles += copyFileOrDirToDocument(child, rootDoc, buffer)
        }
        copiedFiles
    }

    private fun copyFileOrDirToDocument(
        src: File,
        parentDoc: DocumentFile,
        buffer: ByteArray
    ): Int {
        var count = 0
        if (src.isDirectory) {
            val existing = parentDoc.findFile(src.name)
            val targetDir = if (existing != null && existing.isDirectory) {
                existing
            } else {
                existing?.delete()
                parentDoc.createDirectory(src.name)
                    ?: throw IllegalStateException("Failed to create folder ${src.name} in SAF tree.")
            }
            for (child in src.listFiles().orEmpty()) {
                count += copyFileOrDirToDocument(child, targetDir, buffer)
            }
        } else if (src.isFile) {
            parentDoc.findFile(src.name)?.delete()
            val targetFile = parentDoc.createFile("application/octet-stream", src.name)
                ?: throw IllegalStateException("Failed to create file ${src.name} in SAF tree.")
            FileInputStream(src).use { input ->
                context.contentResolver.openOutputStream(targetFile.uri, "w")?.use { output ->
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                    }
                }
            }
            count++
        }
        return count
    }

    suspend fun readSmapiLogFromSharedStorage(): String? = withContext(Dispatchers.IO) {
        if (!hasDirectAccess()) return@withContext null
        val root = externalStorageRoot()
        val candidates = listOf(
            File(root, "${AppConstants.DEFAULT_LOGS_RELATIVE_PATH}/${AppConstants.MINIDEW_LOG_FILENAME}"),
            File(root, "${AppConstants.DEFAULT_LOGS_RELATIVE_PATH}/SMAPI-latest.txt"),
            File(root, "${AppConstants.DEFAULT_LOGS_RELATIVE_PATH}/SMAPI-crash.txt"),
            File(root, "DewM/ErrorLogs/${AppConstants.MINIDEW_LOG_FILENAME}")
        )
        val found = candidates.firstOrNull { it.exists() && it.isFile && it.canRead() }
            ?: return@withContext null
        runCatching { found.readText(Charsets.UTF_8) }.getOrNull()
    }

    private fun zipDirectoryRecursive(
        dir: File,
        prefix: String,
        zos: ZipOutputStream,
        skipDotPrefixedTopLevel: Boolean,
        isRoot: Boolean
    ): Int {
        var count = 0
        val buffer = ByteArray(16 * 1024)
        for (child in dir.listFiles().orEmpty()) {
            if (isRoot && skipDotPrefixedTopLevel && child.name.startsWith(".")) continue
            val entryPath = if (prefix.isEmpty()) child.name else "$prefix/${child.name}"
            if (child.isDirectory) {
                count += zipDirectoryRecursive(child, entryPath, zos, skipDotPrefixedTopLevel, isRoot = false)
            } else if (child.isFile) {
                zos.putNextEntry(ZipEntry(entryPath))
                BufferedInputStream(FileInputStream(child)).use { bis ->
                    var read: Int
                    while (bis.read(buffer).also { read = it } != -1) {
                        zos.write(buffer, 0, read)
                    }
                }
                zos.closeEntry()
                count++
            }
        }
        return count
    }

    private fun stripJsonCommentsAndBom(input: String): String {
        val text = input.removePrefix("\uFEFF")
        val sb = StringBuilder(text.length)
        var i = 0
        var inString = false
        var escaped = false

        while (i < text.length) {
            val c = text[i]
            if (inString) {
                sb.append(c)
                if (escaped) {
                    escaped = false
                } else if (c == '\\') {
                    escaped = true
                } else if (c == '"') {
                    inString = false
                }
                i++
                continue
            }

            if (c == '"') {
                inString = true
                sb.append(c)
                i++
            } else if (c == '/' && i + 1 < text.length && text[i + 1] == '/') {
                i += 2
                while (i < text.length && text[i] != '\n') i++
            } else if (c == '/' && i + 1 < text.length && text[i + 1] == '*') {
                i += 2
                while (i + 1 < text.length && !(text[i] == '*' && text[i + 1] == '/')) i++
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    private fun JsonObject.stringCaseInsensitive(key: String): String? =
        entries.firstOrNull { it.key.equals(key, ignoreCase = true) }
            ?.let { runCatching { it.value.jsonPrimitive.contentOrNull }.getOrNull() }

    private fun JsonObject.booleanCaseInsensitive(key: String): Boolean? =
        entries.firstOrNull { it.key.equals(key, ignoreCase = true) }
            ?.let { runCatching { it.value.jsonPrimitive.booleanOrNull }.getOrNull() }

    private fun JsonObject.objectCaseInsensitive(key: String): JsonObject? =
        entries.firstOrNull { it.key.equals(key, ignoreCase = true) }
            ?.let { runCatching { it.value.jsonObject }.getOrNull() }

    private fun JsonObject.arrayCaseInsensitive(key: String): JsonArray? =
        entries.firstOrNull { it.key.equals(key, ignoreCase = true) }
            ?.let { runCatching { it.value.jsonArray }.getOrNull() }

    companion object {
        const val FILE_PATH_PREFIX = "direct://"
    }
}
