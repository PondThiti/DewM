package com.stardewhub.app.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.stardewhub.app.BuildConfig
import com.stardewhub.app.R
import com.stardewhub.app.core.common.AppConstants
import com.stardewhub.app.core.preferences.AppPreferences
import com.stardewhub.app.core.preferences.ModStorageMode
import com.stardewhub.app.core.storage.DirectModStorageHelper
import com.stardewhub.app.core.storage.ModArchiveKind
import com.stardewhub.app.core.storage.SafStorageHelper
import com.stardewhub.app.core.storage.ZipExtractor
import com.stardewhub.app.data.local.dao.DownloadRecordDao
import com.stardewhub.app.data.local.entity.DownloadRecordEntity
import com.stardewhub.app.domain.model.ModIssueType
import com.stardewhub.app.domain.usecase.AnalyzeModDependenciesUseCase
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

@HiltWorker
class ModDownloadWorker @AssistedInject constructor(
    @Assisted private val appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val okHttpClient: OkHttpClient,
    private val zipExtractor: ZipExtractor,
    private val appPreferences: AppPreferences,
    private val downloadRecordDao: DownloadRecordDao,
    private val directStorageHelper: DirectModStorageHelper,
    private val safStorageHelper: SafStorageHelper,
    private val analyzeDependencies: AnalyzeModDependenciesUseCase
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val modId = inputData.getString(KEY_MOD_ID) ?: return Result.failure()
        val modName = inputData.getString(KEY_MOD_NAME) ?: "Mod"
        val fileName = inputData.getString(KEY_FILE_NAME) ?: "mod.zip"
        val downloadUrl = inputData.getString(KEY_DOWNLOAD_URL) ?: return Result.failure()
        val cookieHeader = inputData.getString(KEY_COOKIE)
        val userAgentHeader = inputData.getString(KEY_USER_AGENT)
        val refererHeader = inputData.getString(KEY_REFERER)

        val settings = appPreferences.getCurrentSettings()
        val useDirect = when (settings.modStorageMode) {
            ModStorageMode.DIRECT_SHARED -> directStorageHelper.hasDirectAccess()
            ModStorageMode.CUSTOM_SAF -> false
        }
        val modsTreeUri = settings.modsTreeUri
        val useSaf = !useDirect && !modsTreeUri.isNullOrBlank() && safStorageHelper.hasPersistedPermission(modsTreeUri)

        if (!useDirect && !useSaf) {
            return Result.failure(
                workDataOf(
                    KEY_ERROR to "Please grant All Files Access (for /storage/emulated/0/${settings.directModsRelativePath}) or select a SAF Mods folder in Mod Manager first."
                )
            )
        }

        val workIdStr = id.toString()
        downloadRecordDao.upsert(
            DownloadRecordEntity(
                workId = workIdStr,
                modId = modId,
                modName = modName,
                fileName = fileName,
                status = STAGE_DOWNLOADING,
                progress = 0,
                errorMessage = null,
                updatedAtMillis = System.currentTimeMillis()
            )
        )

        ensureNotificationChannel()
        runCatching { setForeground(createForegroundInfo(modName, 0)) }

        val tempDir = File(appContext.cacheDir, "mod_downloads").apply { mkdirs() }
        val safeFileName = fileName.replace(Regex("""[^a-zA-Z0-9._-]"""), "_").ifBlank { "mod.zip" }
        val tempFile = File(tempDir, "${workIdStr}_$safeFileName")

        return try {
            // 1. Download archive using WebView cookies / headers if available
            val reqBuilder = Request.Builder()
                .url(downloadUrl)
                .header(
                    "User-Agent",
                    userAgentHeader?.takeIf { it.isNotBlank() } ?: "DewM-Android/${BuildConfig.VERSION_NAME}"
                )
            if (!cookieHeader.isNullOrBlank()) {
                reqBuilder.header("Cookie", cookieHeader)
            }
            if (!refererHeader.isNullOrBlank()) {
                reqBuilder.header("Referer", refererHeader)
            }

            okHttpClient.newCall(reqBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Download failed (HTTP ${response.code}).")
                }
                val body = response.body ?: throw IllegalStateException("Empty download response.")
                val totalBytes = body.contentLength()
                var downloadedBytes = 0L
                var lastPct = -1
                val buffer = ByteArray(32 * 1024)

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            output.write(buffer, 0, read)
                            downloadedBytes += read
                            if (totalBytes > 0L) {
                                val pct = ((downloadedBytes * 75L) / totalBytes).toInt().coerceIn(0, 75)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    setProgress(workDataOf(KEY_PROGRESS to pct, KEY_STAGE to STAGE_DOWNLOADING))
                                    downloadRecordDao.updateStatus(workIdStr, STAGE_DOWNLOADING, pct, null)
                                    runCatching { setForeground(createForegroundInfo(modName, pct)) }
                                }
                            }
                        }
                    }
                }
            }

            // 2. Verify ZIP integrity and Zip-Slip safety
            setProgress(workDataOf(KEY_PROGRESS to 80, KEY_STAGE to STAGE_VERIFYING))
            downloadRecordDao.updateStatus(workIdStr, STAGE_VERIFYING, 80, null)
            runCatching { setForeground(createForegroundInfo(modName, 80)) }

            val isValidZip = zipExtractor.verifyZipFile(tempFile)
            if (!isValidZip) {
                // Non-ZIP archive (e.g. .7z / .rar) or other download: save into DewM/Downloads if direct access exists
                if (directStorageHelper.hasDirectAccess()) {
                    directStorageHelper.ensureDewMDirectories(settings.directModsRelativePath)
                    val savedFile = File(directStorageHelper.resolveDownloadsDir(), safeFileName)
                    tempFile.copyTo(savedFile, overwrite = true)
                    downloadRecordDao.updateStatus(workIdStr, STAGE_COMPLETED, 100, null)
                    return Result.success(
                        workDataOf(
                            KEY_PROGRESS to 100,
                            KEY_STAGE to STAGE_SAVED_ARCHIVE,
                            KEY_SAVED_PATH to savedFile.absolutePath,
                            KEY_EXTRACTED_COUNT to 0
                        )
                    )
                }
                throw IllegalStateException("Downloaded file ($safeFileName) is not a standard .zip archive.")
            }

            // 2b. Validate mod archive contents before extracting into Mods/ (blocks PC SMAPI Installer, etc.)
            val inspection = zipExtractor.inspectModZipFile(tempFile)
            if (!inspection.isValidMod) {
                if (inspection.kind == ModArchiveKind.ANDROID_SMAPI_API && directStorageHelper.hasDirectAccess()) {
                    directStorageHelper.ensureDewMDirectories(settings.directModsRelativePath)
                    val savedSmapi = File(directStorageHelper.resolveSmapiDir(), safeFileName)
                    tempFile.copyTo(savedSmapi, overwrite = true)
                    downloadRecordDao.updateStatus(workIdStr, STAGE_COMPLETED, 100, null)
                    return Result.success(
                        workDataOf(
                            KEY_PROGRESS to 100,
                            KEY_STAGE to STAGE_SAVED_ARCHIVE,
                            KEY_SAVED_PATH to savedSmapi.absolutePath,
                            KEY_EXTRACTED_COUNT to 0
                        )
                    )
                }
                throw IllegalArgumentException(
                    inspection.errorMessage ?: "Downloaded ZIP ($safeFileName) does not contain a valid mod manifest.json."
                )
            }

            // 3. Auto-extract directly into Android 11+ DewM/Mods (or SAF fallback)
            setProgress(workDataOf(KEY_PROGRESS to 88, KEY_STAGE to STAGE_EXTRACTING))
            downloadRecordDao.updateStatus(workIdStr, STAGE_EXTRACTING, 88, null)
            runCatching { setForeground(createForegroundInfo(modName, 88)) }

            val extractResult = if (useDirect) {
                val targetDir = directStorageHelper.ensureDewMDirectories(settings.directModsRelativePath)
                    ?: throw IllegalStateException("Cannot access /storage/emulated/0/${settings.directModsRelativePath}")
                zipExtractor.extractZipFileToDirectory(
                    zipFile = tempFile,
                    targetDir = targetDir,
                    fallbackFolderName = safeFileName
                )
            } else {
                zipExtractor.extractZipFileToSafTree(tempFile, modsTreeUri!!)
            }

            // 4. Resolve dependencies for newly installed mod(s)
            val scannedRaw = if (useDirect) {
                directStorageHelper.scanInstalledMods(settings.directModsRelativePath)
            } else {
                safStorageHelper.scanInstalledMods(modsTreeUri!!)
            }
            val scanned = analyzeDependencies(scannedRaw)
            val missingDeps = scanned
                .filter { mod ->
                    extractResult.topLevelFolders.any { folder ->
                        mod.folderName.equals(folder, ignoreCase = true)
                    }
                }
                .flatMap { it.issues }
                .filter { it.type == ModIssueType.MISSING_DEPENDENCY }
                .map { it.targetUniqueId }
                .distinct()

            val installedTarget = if (useDirect) {
                directStorageHelper.resolveModsDir(settings.directModsRelativePath).absolutePath
            } else {
                "SAF Mods"
            }

            downloadRecordDao.updateStatus(workIdStr, STAGE_COMPLETED, 100, null)
            Result.success(
                workDataOf(
                    KEY_PROGRESS to 100,
                    KEY_STAGE to STAGE_COMPLETED,
                    KEY_EXTRACTED_COUNT to extractResult.extractedFiles,
                    KEY_MISSING_DEPS to missingDeps.joinToString(", "),
                    KEY_SAVED_PATH to installedTarget
                )
            )
        } catch (t: Throwable) {
            val msg = t.message ?: "Download or extraction failed."
            downloadRecordDao.updateStatus(workIdStr, STAGE_FAILED, 0, msg)
            Result.failure(workDataOf(KEY_ERROR to msg))
        } finally {
            tempFile.delete()
        }
    }

    private fun createForegroundInfo(modName: String, progress: Int): ForegroundInfo {
        val notification = NotificationCompat.Builder(
            appContext,
            AppConstants.DOWNLOAD_NOTIFICATION_CHANNEL_ID
        )
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(appContext.getString(R.string.notif_download_title, modName))
            .setProgress(100, progress, progress == 0)
            .setOngoing(true)
            .setSilent(true)
            .build()

        val notifId = (id.hashCode() and 0x7FFFFFFF).coerceAtLeast(1)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                notifId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(notifId, notification)
        }
    }

    private fun ensureNotificationChannel() {
        val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(AppConstants.DOWNLOAD_NOTIFICATION_CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                AppConstants.DOWNLOAD_NOTIFICATION_CHANNEL_ID,
                appContext.getString(R.string.notif_channel_downloads),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = appContext.getString(R.string.notif_channel_downloads_desc)
            }
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val KEY_MOD_ID = "mod_id"
        const val KEY_MOD_NAME = "mod_name"
        const val KEY_FILE_NAME = "file_name"
        const val KEY_DOWNLOAD_URL = "download_url"
        const val KEY_COOKIE = "cookie"
        const val KEY_USER_AGENT = "user_agent"
        const val KEY_REFERER = "referer"
        const val KEY_PROGRESS = "progress"
        const val KEY_STAGE = "stage"
        const val KEY_ERROR = "error"
        const val KEY_EXTRACTED_COUNT = "extracted_count"
        const val KEY_MISSING_DEPS = "missing_deps"
        const val KEY_SAVED_PATH = "saved_path"

        const val STAGE_DOWNLOADING = "DOWNLOADING"
        const val STAGE_VERIFYING = "VERIFYING"
        const val STAGE_EXTRACTING = "EXTRACTING"
        const val STAGE_COMPLETED = "COMPLETED"
        const val STAGE_SAVED_ARCHIVE = "SAVED_ARCHIVE"
        const val STAGE_FAILED = "FAILED"
    }
}
