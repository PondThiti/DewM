package com.stardewhub.app.core.storage

import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

sealed interface FileOpResult<out T> {
    data class Success<T>(val data: T, val message: String) : FileOpResult<T>
    data class Failure(val message: String, val cause: Throwable? = null) : FileOpResult<Nothing>
}

data class ManifestRoundTrip(
    val filePath: String,
    val content: String,
    val modName: String,
    val uniqueId: String,
    val version: String
)

data class BackupCopySummary(
    val sourcePath: String,
    val destinationPath: String,
    val filesCopied: Int
)

data class ScannedModFolder(
    val folderName: String,
    val relativePath: String,
    val absolutePath: String,
    val manifestPath: String,
    val modName: String?,
    val modVersion: String?,
    val uniqueId: String?
)

/**
 * Demonstrates direct java.io.File operations on shared external storage (/storage/emulated/0)
 * when All Files Access (or legacy storage permission on SDK <= 29) is granted.
 *
 * All I/O runs on [Dispatchers.IO] and catches errors into [FileOpResult].
 */
@Singleton
class FileDemoRepository @Inject constructor() {

    companion object {
        const val MODS_RELATIVE_PATH = "DewM/Mods"
        const val TEST_MOD_RELATIVE_PATH = "DewM/Mods/TestMod"
        const val BACKUP_RELATIVE_PATH = "DewM/Backups"
        private const val MANIFEST_FILE_NAME = "manifest.json"
    }

    @Suppress("DEPRECATION")
    private fun externalStorageRoot(): File = Environment.getExternalStorageDirectory()

    private fun checkExternalStorageMounted(): String? {
        val state = Environment.getExternalStorageState()
        return if (state == Environment.MEDIA_MOUNTED) {
            null
        } else {
            "External storage is not mounted (state=$state)."
        }
    }

    fun previewPathsSummary(): String {
        val rootPath = externalStorageRoot().absolutePath
        return "Mods: $rootPath/$MODS_RELATIVE_PATH\nBackup: $rootPath/$BACKUP_RELATIVE_PATH"
    }

    /**
     * (a) Creates /storage/emulated/0/StardewValley/Mods/TestMod if missing, checking mkdirs().
     */
    suspend fun createTestModFolder(): FileOpResult<File> = withContext(Dispatchers.IO) {
        try {
            checkExternalStorageMounted()?.let { return@withContext FileOpResult.Failure(it) }

            val targetDir = File(externalStorageRoot(), TEST_MOD_RELATIVE_PATH)
            if (targetDir.exists()) {
                return@withContext if (targetDir.isDirectory) {
                    FileOpResult.Success(
                        data = targetDir,
                        message = "Folder already exists: ${targetDir.absolutePath}"
                    )
                } else {
                    FileOpResult.Failure(
                        message = "Path exists but is a file, not a folder: ${targetDir.absolutePath}"
                    )
                }
            }

            val created = targetDir.mkdirs()
            if (created && targetDir.isDirectory) {
                FileOpResult.Success(
                    data = targetDir,
                    message = "Created folder: ${targetDir.absolutePath}"
                )
            } else {
                FileOpResult.Failure(
                    message = "mkdirs() returned false for ${targetDir.absolutePath}. " +
                        "All files access may not be granted."
                )
            }
        } catch (e: SecurityException) {
            FileOpResult.Failure("Permission denied creating TestMod folder: ${e.message}", e)
        } catch (e: Exception) {
            FileOpResult.Failure("Failed to create TestMod folder: ${e.javaClass.simpleName}: ${e.message}", e)
        }
    }

    /**
     * (b) Writes TestMod/manifest.json with org.json.JSONObject and reads it back for verification.
     */
    suspend fun writeAndReadManifest(): FileOpResult<ManifestRoundTrip> = withContext(Dispatchers.IO) {
        try {
            checkExternalStorageMounted()?.let { return@withContext FileOpResult.Failure(it) }

            val testModDir = File(externalStorageRoot(), TEST_MOD_RELATIVE_PATH)
            if (!testModDir.exists()) {
                val created = testModDir.mkdirs()
                if (!created && !testModDir.isDirectory) {
                    return@withContext FileOpResult.Failure(
                        "Parent folder missing and mkdirs() returned false: ${testModDir.absolutePath}"
                    )
                }
            } else if (!testModDir.isDirectory) {
                return@withContext FileOpResult.Failure(
                    "Target parent is not a directory: ${testModDir.absolutePath}"
                )
            }

            val manifestFile = File(testModDir, MANIFEST_FILE_NAME)
            val payload = JSONObject().apply {
                put("Name", "DewM Test Mod")
                put("Author", "NomeDesu")
                put("Version", "2.0.0")
                put("Description", "Sample manifest.json written and read back using direct Android 11+ shared storage access.")
                put("UniqueID", "NomeDesu.DewMTestMod")
                put("MinimumApiVersion", "4.0.0")
                put("UpdateKeys", JSONArray())
            }

            val jsonText = payload.toString(2)
            manifestFile.writeText(jsonText, Charsets.UTF_8)

            val readBack = manifestFile.readText(Charsets.UTF_8)
            val parsed = JSONObject(readBack)
            val roundTrip = ManifestRoundTrip(
                filePath = manifestFile.absolutePath,
                content = readBack,
                modName = parsed.optString("Name", "Unknown"),
                uniqueId = parsed.optString("UniqueID", "Unknown"),
                version = parsed.optString("Version", "0.0.0")
            )

            FileOpResult.Success(
                data = roundTrip,
                message = "Wrote & read back ${manifestFile.absolutePath} " +
                    "(${readBack.toByteArray(Charsets.UTF_8).size} bytes) — " +
                    "${roundTrip.modName} v${roundTrip.version} [${roundTrip.uniqueId}]"
            )
        } catch (e: SecurityException) {
            FileOpResult.Failure("Permission denied writing/reading manifest.json: ${e.message}", e)
        } catch (e: IOException) {
            FileOpResult.Failure("I/O error writing/reading manifest.json: ${e.message}", e)
        } catch (e: JSONException) {
            FileOpResult.Failure("JSON parse/serialize error: ${e.message}", e)
        } catch (e: Exception) {
            FileOpResult.Failure("Unexpected error: ${e.javaClass.simpleName}: ${e.message}", e)
        }
    }

    /**
     * (c) Copies StardewValley/Mods/TestMod into Download/StardewHubBackup/TestMod via File.copyRecursively.
     */
    suspend fun backupTestModToDownloads(): FileOpResult<BackupCopySummary> = withContext(Dispatchers.IO) {
        try {
            checkExternalStorageMounted()?.let { return@withContext FileOpResult.Failure(it) }

            val root = externalStorageRoot()
            val sourceDir = File(root, TEST_MOD_RELATIVE_PATH)
            if (!sourceDir.exists() || !sourceDir.isDirectory) {
                return@withContext FileOpResult.Failure(
                    "Source folder does not exist: ${sourceDir.absolutePath}. Create TestMod first."
                )
            }

            val backupRoot = File(root, BACKUP_RELATIVE_PATH)
            if (!backupRoot.exists()) {
                val created = backupRoot.mkdirs()
                if (!created && !backupRoot.isDirectory) {
                    return@withContext FileOpResult.Failure(
                        "Failed to create backup directory (mkdirs() returned false): ${backupRoot.absolutePath}"
                    )
                }
            } else if (!backupRoot.isDirectory) {
                return@withContext FileOpResult.Failure(
                    "Backup path exists but is not a directory: ${backupRoot.absolutePath}"
                )
            }

            val destinationDir = File(backupRoot, sourceDir.name)
            val copied = sourceDir.copyRecursively(
                target = destinationDir,
                overwrite = true,
                onError = { _, ioException -> throw ioException }
            )

            if (!copied || !destinationDir.isDirectory) {
                return@withContext FileOpResult.Failure(
                    "copyRecursively() returned false copying to ${destinationDir.absolutePath}"
                )
            }

            val filesCopied = destinationDir.walkTopDown().count { it.isFile }
            val summary = BackupCopySummary(
                sourcePath = sourceDir.absolutePath,
                destinationPath = destinationDir.absolutePath,
                filesCopied = filesCopied
            )

            FileOpResult.Success(
                data = summary,
                message = "Copied TestMod ($filesCopied file(s)) to ${destinationDir.absolutePath}"
            )
        } catch (e: SecurityException) {
            FileOpResult.Failure("Permission denied during backup copy: ${e.message}", e)
        } catch (e: IOException) {
            FileOpResult.Failure("I/O error during backup copy: ${e.message}", e)
        } catch (e: Exception) {
            FileOpResult.Failure("Backup copy failed: ${e.javaClass.simpleName}: ${e.message}", e)
        }
    }

    /**
     * (d) Scans StardewValley/Mods recursively with walkTopDown() and lists folders containing manifest.json.
     */
    suspend fun scanModsFolder(): FileOpResult<List<ScannedModFolder>> = withContext(Dispatchers.IO) {
        try {
            checkExternalStorageMounted()?.let { return@withContext FileOpResult.Failure(it) }

            val modsRoot = File(externalStorageRoot(), MODS_RELATIVE_PATH)
            if (!modsRoot.exists()) {
                return@withContext FileOpResult.Failure(
                    "Mods folder does not exist: ${modsRoot.absolutePath}"
                )
            }
            if (!modsRoot.isDirectory) {
                return@withContext FileOpResult.Failure(
                    "Mods path is not a directory: ${modsRoot.absolutePath}"
                )
            }

            val accessErrors = mutableListOf<String>()
            val discovered = linkedMapOf<String, ScannedModFolder>()

            modsRoot.walkTopDown()
                .onFail { file, ioException ->
                    accessErrors += "${file.absolutePath} (${ioException.message ?: ioException.javaClass.simpleName})"
                }
                .filter { it.isFile && it.name.equals(MANIFEST_FILE_NAME, ignoreCase = true) }
                .forEach { manifestFile ->
                    val folder = manifestFile.parentFile ?: return@forEach
                    val dedupeKey = runCatching { folder.canonicalPath }.getOrElse { folder.absolutePath }
                    if (!discovered.containsKey(dedupeKey)) {
                        val relPath = runCatching {
                            folder.relativeTo(modsRoot).path.ifBlank { folder.name }
                        }.getOrElse { folder.name }

                        val parsedMeta = runCatching {
                            val raw = manifestFile.readText(Charsets.UTF_8).removePrefix("\uFEFF")
                            val obj = JSONObject(raw)
                            Triple(
                                obj.optString("Name").takeIf { it.isNotBlank() },
                                obj.optString("Version").takeIf { it.isNotBlank() },
                                obj.optString("UniqueID").takeIf { it.isNotBlank() }
                            )
                        }.getOrNull()

                        discovered[dedupeKey] = ScannedModFolder(
                            folderName = folder.name,
                            relativePath = relPath,
                            absolutePath = folder.absolutePath,
                            manifestPath = manifestFile.absolutePath,
                            modName = parsedMeta?.first,
                            modVersion = parsedMeta?.second,
                            uniqueId = parsedMeta?.third
                        )
                    }
                }

            val sortedMods = discovered.values.sortedBy { it.relativePath.lowercase() }

            if (sortedMods.isEmpty() && accessErrors.isNotEmpty()) {
                return@withContext FileOpResult.Failure(
                    "Unable to read ${modsRoot.absolutePath} (permission denied?): ${accessErrors.first()}"
                )
            }

            val suffix = if (accessErrors.isNotEmpty()) {
                " (${accessErrors.size} unreadable subfolder(s) skipped)"
            } else {
                ""
            }

            FileOpResult.Success(
                data = sortedMods,
                message = "Scanned ${modsRoot.absolutePath}: found ${sortedMods.size} folder(s) with manifest.json$suffix"
            )
        } catch (e: SecurityException) {
            FileOpResult.Failure("Permission denied scanning Mods folder: ${e.message}", e)
        } catch (e: IOException) {
            FileOpResult.Failure("I/O error scanning Mods folder: ${e.message}", e)
        } catch (e: Exception) {
            FileOpResult.Failure("Failed scanning Mods folder: ${e.javaClass.simpleName}: ${e.message}", e)
        }
    }
}
