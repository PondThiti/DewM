package com.stardewhub.app.core.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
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
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SafStorageHelper @Inject constructor(
    @ApplicationContext private val context: Context
) {
    @OptIn(ExperimentalSerializationApi::class)
    private val lenientJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
        allowTrailingComma = true
    }

    fun persistTreePermission(treeUri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
        }
    }

    fun hasPersistedPermission(treeUriString: String?): Boolean {
        if (treeUriString.isNullOrBlank()) return false
        val target = Uri.parse(treeUriString)
        val hasPerm = context.contentResolver.persistedUriPermissions.any {
            it.uri == target && it.isReadPermission && it.isWritePermission
        }
        if (!hasPerm) return false
        val doc = DocumentFile.fromTreeUri(context, target)
        return doc != null && doc.exists() && doc.canRead()
    }

    fun buildOpenModsTreeIntent(): Intent {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val initialUri = DocumentsContract.buildDocumentUri(
                "com.android.externalstorage.documents",
                "primary:DewM/Mods"
            )
            intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, initialUri)
        }
        return intent
    }

    fun buildOpenSavesTreeIntent(): Intent {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val initialUri = DocumentsContract.buildDocumentUri(
                "com.android.externalstorage.documents",
                "primary:DewM/Saves"
            )
            intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, initialUri)
        }
        return intent
    }

    suspend fun scanInstalledMods(modsTreeUriString: String): List<InstalledMod> =
        withContext(Dispatchers.IO) {
            val treeUri = Uri.parse(modsTreeUriString)
            val rootDir = DocumentFile.fromTreeUri(context, treeUri)
                ?: return@withContext emptyList()
            if (!rootDir.exists() || !rootDir.isDirectory) return@withContext emptyList()

            val results = mutableListOf<InstalledMod>()
            for (child in rootDir.listFiles()) {
                if (!child.isDirectory) continue
                val childName = child.name ?: continue
                val isChildDisabled = childName.startsWith(".")
                collectModsRecursive(
                    dir = child,
                    topLevelFolderName = childName,
                    parentDisabled = isChildDisabled,
                    disabledAncestorUri = if (isChildDisabled) child.uri.toString() else null,
                    depth = 0,
                    out = results
                )
            }
            results.sortedBy { it.name.lowercase() }
        }

    suspend fun cleanupInvalidNonModFolders(modsTreeUriString: String): List<String> =
        withContext(Dispatchers.IO) {
            val rootDir = DocumentFile.fromTreeUri(context, Uri.parse(modsTreeUriString))
                ?: return@withContext emptyList()
            if (!rootDir.exists() || !rootDir.isDirectory || !rootDir.canWrite()) {
                return@withContext emptyList()
            }

            val removed = mutableListOf<String>()
            for (child in rootDir.listFiles()) {
                if (!child.isDirectory) continue
                val childName = child.name ?: continue
                if (!isConfirmedInvalidSmapiDocumentDir(child)) continue
                if (runCatching { child.delete() }.getOrDefault(false)) {
                    removed += childName
                }
            }
            removed
        }

    private fun isConfirmedInvalidSmapiDocumentDir(dir: DocumentFile): Boolean {
        if (containsManifestDocumentRecursive(dir, maxDepth = 3)) return false
        val entries = dir.listFiles()
        val fileNames = entries.filter { !it.isDirectory }.mapNotNull { it.name?.lowercase() }.toSet()
        val dirNames = entries.filter { it.isDirectory }.mapNotNull { it.name?.lowercase() }.toSet()

        if ("install on windows.bat" in fileNames ||
            "install on linux.sh" in fileNames ||
            "install on macos.command" in fileNames
        ) {
            return true
        }
        if ("stardewmoddingapi.dll" in fileNames &&
            ("smapi-internal" in dirNames || "smapi.toolkit.dll" in fileNames)
        ) {
            return true
        }
        if ("stardewmoddingapi.csproj" in fileNames) {
            return true
        }
        val internalDir = entries.firstOrNull { it.isDirectory && it.name.equals("internal", ignoreCase = true) }
        if (internalDir != null) {
            for (platDir in internalDir.listFiles().filter { it.isDirectory }) {
                val pName = platDir.name?.lowercase() ?: continue
                if (pName in setOf("windows", "linux", "macos")) {
                    val platFiles = platDir.listFiles().filter { !it.isDirectory }.mapNotNull { it.name?.lowercase() }.toSet()
                    if ("install.dat" in platFiles || "smapi.installer.dll" in platFiles || "smapi.installer.exe" in platFiles) {
                        return true
                    }
                }
            }
        }
        return false
    }

    private fun containsManifestDocumentRecursive(dir: DocumentFile, maxDepth: Int, depth: Int = 0): Boolean {
        if (depth > maxDepth) return false
        val files = runCatching { dir.listFiles() }.getOrNull() ?: return true
        if (files.any { !it.isDirectory && it.name.equals("manifest.json", ignoreCase = true) }) {
            return true
        }
        if (depth == maxDepth) return false
        return files.any { it.isDirectory && containsManifestDocumentRecursive(it, maxDepth, depth + 1) }
    }

    private fun collectModsRecursive(
        dir: DocumentFile,
        topLevelFolderName: String,
        parentDisabled: Boolean,
        disabledAncestorUri: String?,
        depth: Int,
        out: MutableList<InstalledMod>
    ) {
        if (depth > 3) return
        val dirName = dir.name ?: return
        val ownDisabled = dirName.startsWith(".")
        val isDisabled = parentDisabled || ownDisabled
        val effectiveDisabledAncestor = disabledAncestorUri ?: if (ownDisabled) dir.uri.toString() else null
        val manifestFile = dir.listFiles().firstOrNull {
            !it.isDirectory && it.name.equals("manifest.json", ignoreCase = true)
        }

        if (manifestFile != null) {
            val toggleUri = if (parentDisabled && !ownDisabled && disabledAncestorUri != null) {
                disabledAncestorUri
            } else {
                dir.uri.toString()
            }
            val parsed = parseManifestFile(
                manifestFile = manifestFile,
                folderName = dirName,
                folderUri = dir.uri.toString(),
                toggleFolderUri = toggleUri,
                isEnabled = !isDisabled
            )
            if (parsed != null) {
                out += parsed
            }
            return
        }

        // Look inside nested modpack folders (e.g., "[CP] Expanded/..." )
        for (sub in dir.listFiles()) {
            if (sub.isDirectory) {
                collectModsRecursive(
                    dir = sub,
                    topLevelFolderName = topLevelFolderName,
                    parentDisabled = isDisabled,
                    disabledAncestorUri = effectiveDisabledAncestor,
                    depth = depth + 1,
                    out = out
                )
            }
        }
    }

    private fun parseManifestFile(
        manifestFile: DocumentFile,
        folderName: String,
        folderUri: String,
        toggleFolderUri: String,
        isEnabled: Boolean
    ): InstalledMod? {
        return runCatching {
            val rawText = context.contentResolver.openInputStream(manifestFile.uri)?.use {
                it.bufferedReader(Charsets.UTF_8).readText()
            } ?: return null

            val sanitized = stripJsonCommentsAndBom(rawText)
            val obj = lenientJson.parseToJsonElement(sanitized).jsonObject

            val name = obj.stringCaseInsensitive("Name") ?: folderName.removePrefix(".")
            val author = obj.stringCaseInsensitive("Author") ?: "Unknown"
            val version = obj.stringCaseInsensitive("Version") ?: "0.0.0"
            val uniqueId = obj.stringCaseInsensitive("UniqueID")
                ?: "local.${folderName.removePrefix(".")}"
            val description = obj.stringCaseInsensitive("Description") ?: ""
            val minApi = obj.stringCaseInsensitive("MinimumApiVersion")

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
                folderUri = folderUri,
                toggleFolderUri = toggleFolderUri,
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

    suspend fun setModEnabled(folderUriString: String, enable: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val childUri = Uri.parse(folderUriString)
                val currentName = queryDisplayName(childUri) ?: return@runCatching false
                val newName = if (enable) {
                    currentName.removePrefix(".")
                } else {
                    if (currentName.startsWith(".")) currentName else ".$currentName"
                }
                if (newName == currentName) return@runCatching true
                DocumentsContract.renameDocument(context.contentResolver, childUri, newName) != null
            }.getOrDefault(false)
        }

    suspend fun deleteModFolder(folderUriString: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val childUri = Uri.parse(folderUriString)
                DocumentsContract.deleteDocument(context.contentResolver, childUri)
            }.getOrDefault(false)
        }

    private fun queryDisplayName(documentUri: Uri): String? {
        val projection = arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        return context.contentResolver.query(documentUri, projection, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }

    suspend fun readSmapiLogFromTree(treeUriString: String): String? =
        withContext(Dispatchers.IO) {
            val root = DocumentFile.fromTreeUri(context, Uri.parse(treeUriString)) ?: return@withContext null
            val candidate = findLogRecursive(root, depth = 0) ?: return@withContext null
            context.contentResolver.openInputStream(candidate.uri)?.use {
                it.bufferedReader(Charsets.UTF_8).readText()
            }
        }

    suspend fun readTextFromUri(uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openInputStream(uri)?.use {
                it.bufferedReader(Charsets.UTF_8).readText()
            }
        }.getOrNull()
    }

    private fun findLogRecursive(dir: DocumentFile, depth: Int): DocumentFile? {
        if (depth > 3) return null
        val files = dir.listFiles()
        files.firstOrNull {
            !it.isDirectory && (
                it.name.equals("SMAPI-latest.txt", ignoreCase = true) ||
                    it.name.equals("SMAPI-crash.txt", ignoreCase = true)
                )
        }?.let { return it }

        for (sub in files) {
            if (sub.isDirectory) {
                val found = findLogRecursive(sub, depth + 1)
                if (found != null) return found
            }
        }
        return null
    }

    suspend fun backupTreeToZip(sourceTreeUriString: String, targetZipUri: Uri): Int =
        withContext(Dispatchers.IO) {
            val root = DocumentFile.fromTreeUri(context, Uri.parse(sourceTreeUriString))
                ?: throw IllegalStateException("Cannot access source folder.")
            var filesCount = 0
            context.contentResolver.openOutputStream(targetZipUri, "w")?.use { rawOut ->
                ZipOutputStream(BufferedOutputStream(rawOut)).use { zos ->
                    filesCount = zipDocumentFolder(root, "", zos)
                }
            } ?: throw IllegalStateException("Cannot open destination backup file.")
            filesCount
        }

    private fun zipDocumentFolder(
        dir: DocumentFile,
        prefix: String,
        zos: ZipOutputStream
    ): Int {
        var count = 0
        val buffer = ByteArray(16 * 1024)
        for (child in dir.listFiles()) {
            val name = child.name ?: continue
            val entryPath = if (prefix.isEmpty()) name else "$prefix/$name"
            if (child.isDirectory) {
                count += zipDocumentFolder(child, entryPath, zos)
            } else {
                zos.putNextEntry(ZipEntry(entryPath))
                context.contentResolver.openInputStream(child.uri)?.use { input ->
                    BufferedInputStream(input).use { bis ->
                        var read: Int
                        while (bis.read(buffer).also { read = it } != -1) {
                            zos.write(buffer, 0, read)
                        }
                    }
                }
                zos.closeEntry()
                count++
            }
        }
        return count
    }

    /**
     * Strips UTF-8 BOM and C/C++ style comments (`//` and `/* ... */`) commonly used in
     * Stardew Valley SMAPI manifest.json files while preserving string literals (e.g. URLs).
     */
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
}
