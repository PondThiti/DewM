package com.stardewhub.app.core.apk

import android.content.Context
import android.net.Uri
import android.os.Build
import com.stardewhub.app.core.common.AppConstants
import com.stardewhub.app.core.preferences.AppPreferences
import com.stardewhub.app.core.storage.DirectModStorageHelper
import com.stardewhub.app.domain.model.PatchProgress
import com.stardewhub.app.domain.model.PatchStage
import com.stardewhub.app.domain.model.SmapiReleaseInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipFile
import javax.inject.Inject
import javax.inject.Singleton

/**
 * DewM Installer & SMAPI API Bridge:
 *
 * 1. **MiniDew Mod Runner Installer**:
 *    Extracts the bundled, 16KB-aligned, release-signed .NET 9 Android **MiniDew** APK
 *    (`com.nomedesu.minidew`, Black & Mint Chicken logo — SMAPI-Launcher-style real mod runner),
 *    runs 16KB / POCO HyperOS compatibility checks on Stardew Valley, exports a backup copy to
 *    `/storage/emulated/0/DewM/Builds/MiniDew-v2.2.0.apk`, and hands it to Android PackageInstaller.
 *
 * 2. **SMAPI API Web Downloader**:
 *    Downloads official SMAPI Android `.zip` releases (`NRTnarathip/SMAPI-Android-1.6`) from the web
 *    into `/storage/emulated/0/DewM/SMAPI/`, validates `StardewModdingAPI.dll`, and returns the saved
 *    path so DewM can hand it directly to MiniDew for 1-tap installation.
 */
@Singleton
class SmapiPatcherEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val gameDetector: GameDetector,
    private val compatibilityInspector: ApkCompatibilityInspector,
    private val directModStorageHelper: DirectModStorageHelper,
    private val appPreferences: AppPreferences,
    private val apkInstallerHelper: ApkInstallerHelper
) {
    fun buildAndInstallMiniDewApk(cleanWorkspaceFirst: Boolean = false): Flow<PatchProgress> = flow {
        val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)
        val logs = mutableListOf<String>()
        fun log(msg: String): List<String> {
            logs += "[${timeFormat.format(Date())}] $msg"
            return logs.toList()
        }

        val workDir = File(context.cacheDir, "minidew/install")

        try {
            if (cleanWorkspaceFirst && workDir.exists()) {
                workDir.deleteRecursively()
                log("Cleaned previous MiniDew installer workspace.")
            }
            workDir.mkdirs()

            // Stage 1: Detect Stardew Valley + 16KB / POCO Compatibility Check
            emit(
                PatchProgress(
                    stage = PatchStage.CHECKING_GAME,
                    progressPercent = 15,
                    currentDetail = "Checking Stardew Valley & 16KB compatibility…",
                    logs = log("MiniDew Mod Runner Installer v${AppConstants.MINIDEW_VERSION_NAME} (by ${AppConstants.DEVELOPER_NAME})")
                )
            )

            val gameStatus = gameDetector.detectAll(includeStorageScan = true)
            val candidate = gameStatus.selectedCandidate
            if (candidate != null) {
                log("Game detected: ${candidate.displayName} v${candidate.versionName ?: "unknown"} (${candidate.packageName})")
                val compat = compatibilityInspector.inspectCandidate(candidate)
                val pageKb = compat.devicePageSizeBytes / 1024L
                log("Device: ${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) | Page: ${pageKb} KB")
                log("Game arm64 .so: ${compat.arm64LibCount} | ELF <16KB: ${compat.elfUnder16KbLibs.size} | Compressed: ${compat.compressedNativeLibs.size} | Unaligned 16KB ZIP: ${compat.unaligned16KbZipCount}")
                compat.criticalIssues.forEach { log("WARNING [Compat]: $it") }
                compat.warnings.forEach { log("INFO [Compat]: $it") }
            } else {
                log("Stardew Valley not found yet — installing standalone MiniDew Mod Runner APK anyway.")
            }

            // Stage 2: Extract bundled release-signed .NET 9 Android MiniDew APK (preserving Mono Assembly Store)
            emit(
                PatchProgress(
                    stage = PatchStage.EXTRACTING_GAME_APK,
                    progressPercent = 45,
                    currentDetail = "Preparing MiniDew Mod Runner APK (Black & Mint)…",
                    logs = log("Extracting bundled MiniDew APK (${AppConstants.MINIDEW_BASE_APK_ASSET})…")
                )
            )

            val stagedApk = File(workDir, "MiniDew-v${AppConstants.MINIDEW_VERSION_NAME}.apk")
            context.assets.open(AppConstants.MINIDEW_BASE_APK_ASSET).use { input ->
                FileOutputStream(stagedApk).use { out ->
                    input.copyTo(out, 128 * 1024)
                }
            }
            val meta = ApkManifestInspector.inspectApkFile(stagedApk)
                ?: throw IllegalStateException("Bundled MiniDew APK could not be verified.")
            log("Verified MiniDew Runner APK: ${meta.packageName} v${meta.versionName ?: AppConstants.MINIDEW_VERSION_NAME} (${stagedApk.length() / (1024 * 1024)} MB).")

            // Ensure DewM/Mods & DewM/SMAPI shared directories exist and export a backup copy
            val settings = appPreferences.getCurrentSettings()
            val modsRelPath = settings.directModsRelativePath.ifBlank { AppConstants.DEFAULT_MODS_RELATIVE_PATH }
            if (directModStorageHelper.hasDirectAccess()) {
                directModStorageHelper.ensureDewMDirectories(modsRelPath)
                runCatching {
                    val buildsDir = directModStorageHelper.resolveBuildsDir().apply { mkdirs() }
                    val exported = File(buildsDir, "MiniDew-v${AppConstants.MINIDEW_VERSION_NAME}.apk")
                    stagedApk.copyTo(exported, overwrite = true)
                    log("Saved copy to ${exported.absolutePath}")
                }
            }

            // Stage 3: Commit Android PackageInstaller session
            emit(
                PatchProgress(
                    stage = PatchStage.INSTALLING_APK,
                    progressPercent = 90,
                    currentDetail = "Launching Android PackageInstaller for MiniDew…",
                    logs = log("Handing ${meta.packageName} to PackageInstaller…"),
                    outputApkPath = stagedApk.absolutePath
                )
            )
            apkInstallerHelper.installSignedApk(stagedApk)

            emit(
                PatchProgress(
                    stage = PatchStage.INSTALLING_APK,
                    progressPercent = 98,
                    currentDetail = "Confirm MiniDew installation in the Android system dialog.",
                    logs = log("PackageInstaller session committed — awaiting user confirmation."),
                    outputApkPath = stagedApk.absolutePath
                )
            )
        } catch (t: Throwable) {
            val errMsg = t.message ?: t.javaClass.simpleName
            emit(
                PatchProgress(
                    stage = PatchStage.FAILED,
                    progressPercent = 0,
                    currentDetail = "MiniDew installation failed",
                    logs = log("ERROR: $errMsg"),
                    errorMessage = errMsg
                )
            )
        }
    }.flowOn(Dispatchers.IO)

    fun downloadSmapiApiZip(release: SmapiReleaseInfo): Flow<PatchProgress> = flow {
        val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)
        val logs = mutableListOf<String>()
        fun log(msg: String): List<String> {
            logs += "[${timeFormat.format(Date())}] $msg"
            return logs.toList()
        }

        try {
            val url = release.primaryAssetUrl
                ?: throw IllegalStateException(
                    "Release ${release.tagName} has no direct .zip asset on GitHub. Tap \"Open Web Releases\" to download it in browser, then tap \"Pick Local SMAPI .zip\"."
                )
            val assetName = (release.primaryAssetName ?: "SMAPI-Android-${release.tagName}.zip")
                .replace(Regex("[^A-Za-z0-9._()-]"), "_")

            emit(
                PatchProgress(
                    stage = PatchStage.DOWNLOADING_SMAPI,
                    progressPercent = 5,
                    currentDetail = "Connecting to GitHub for $assetName…",
                    logs = log("Downloading SMAPI API (${release.tagName}) from $url")
                )
            )

            val destDir = if (directModStorageHelper.hasDirectAccess()) {
                directModStorageHelper.ensureDewMDirectories()
                directModStorageHelper.resolveSmapiDir().apply { mkdirs() }
            } else {
                File(context.cacheDir, "minidew/smapi_zips").apply { mkdirs() }
            }
            val destFile = File(destDir, assetName)
            val tempFile = File(destDir, "$assetName.part")

            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "DewM/${AppConstants.MINIDEW_VERSION_NAME}")
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Download failed (HTTP ${response.code}).")
                }
                val body = response.body ?: throw IllegalStateException("Empty download response.")
                val totalBytes = body.contentLength().takeIf { it > 0L } ?: release.primaryAssetSizeBytes
                var downloaded = 0L
                var lastPct = 5

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { out ->
                        val buf = ByteArray(32 * 1024)
                        var read: Int
                        while (input.read(buf).also { read = it } != -1) {
                            out.write(buf, 0, read)
                            downloaded += read
                            if (totalBytes > 0L) {
                                val pct = (10 + ((downloaded * 75) / totalBytes).toInt()).coerceIn(10, 85)
                                if (pct >= lastPct + 5) {
                                    lastPct = pct
                                    emit(
                                        PatchProgress(
                                            stage = PatchStage.DOWNLOADING_SMAPI,
                                            progressPercent = pct,
                                            currentDetail = "Downloading $assetName (${downloaded / 1024} KB)…",
                                            logs = logs.toList()
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Verify zip contains StardewModdingAPI.dll
            emit(
                PatchProgress(
                    stage = PatchStage.PATCHING_SMAPI,
                    progressPercent = 92,
                    currentDetail = "Verifying StardewModdingAPI.dll inside archive…",
                    logs = log("Verifying downloaded SMAPI zip (${tempFile.length() / 1024} KB)…")
                )
            )
            if (!isValidSmapiAndroidZip(tempFile)) {
                tempFile.delete()
                throw IllegalStateException("Downloaded zip is missing StardewModdingAPI.dll.")
            }

            if (destFile.exists()) destFile.delete()
            if (!tempFile.renameTo(destFile)) {
                tempFile.copyTo(destFile, overwrite = true)
                tempFile.delete()
            }

            emit(
                PatchProgress(
                    stage = PatchStage.COMPLETED,
                    progressPercent = 100,
                    currentDetail = "SMAPI API saved! Sending to MiniDew…",
                    logs = log("DONE: Saved SMAPI API to ${destFile.absolutePath}"),
                    outputApkPath = destFile.absolutePath
                )
            )
        } catch (t: Throwable) {
            val errMsg = t.message ?: t.javaClass.simpleName
            emit(
                PatchProgress(
                    stage = PatchStage.FAILED,
                    progressPercent = 0,
                    currentDetail = "SMAPI API download failed",
                    logs = log("ERROR: $errMsg"),
                    errorMessage = errMsg
                )
            )
        }
    }.flowOn(Dispatchers.IO)

    fun stageLocalSmapiZip(zipUri: Uri): Flow<PatchProgress> = flow {
        val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)
        val logs = mutableListOf<String>()
        fun log(msg: String): List<String> {
            logs += "[${timeFormat.format(Date())}] $msg"
            return logs.toList()
        }

        try {
            emit(
                PatchProgress(
                    stage = PatchStage.DOWNLOADING_SMAPI,
                    progressPercent = 25,
                    currentDetail = "Importing selected SMAPI .zip…",
                    logs = log("Copying selected SMAPI Android .zip into DewM/SMAPI…")
                )
            )

            val destDir = if (directModStorageHelper.hasDirectAccess()) {
                directModStorageHelper.ensureDewMDirectories()
                directModStorageHelper.resolveSmapiDir().apply { mkdirs() }
            } else {
                File(context.cacheDir, "minidew/smapi_zips").apply { mkdirs() }
            }
            val destFile = File(destDir, "SMAPI-Android-imported-${System.currentTimeMillis()}.zip")
            context.contentResolver.openInputStream(zipUri)?.use { input ->
                FileOutputStream(destFile).use { out ->
                    input.copyTo(out, 64 * 1024)
                }
            } ?: throw IllegalStateException("Cannot open selected .zip file.")

            if (!isValidSmapiAndroidZip(destFile)) {
                destFile.delete()
                throw IllegalStateException("Selected .zip does not contain StardewModdingAPI.dll.")
            }

            emit(
                PatchProgress(
                    stage = PatchStage.COMPLETED,
                    progressPercent = 100,
                    currentDetail = "SMAPI API ready! Sending to MiniDew…",
                    logs = log("DONE: Staged ${destFile.name} (${destFile.length() / 1024} KB) at ${destFile.absolutePath}"),
                    outputApkPath = destFile.absolutePath
                )
            )
        } catch (t: Throwable) {
            val errMsg = t.message ?: t.javaClass.simpleName
            emit(
                PatchProgress(
                    stage = PatchStage.FAILED,
                    progressPercent = 0,
                    currentDetail = "SMAPI .zip import failed",
                    logs = log("ERROR: $errMsg"),
                    errorMessage = errMsg
                )
            )
        }
    }.flowOn(Dispatchers.IO)

    fun installLocalSmapiApk(apkUri: Uri): Flow<PatchProgress> = flow {
        val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)
        val logs = mutableListOf<String>()
        fun log(msg: String): List<String> {
            logs += "[${timeFormat.format(Date())}] $msg"
            return logs.toList()
        }

        val workDir = File(context.cacheDir, "minidew/local_install").apply { mkdirs() }
        val stagedApk = File(workDir, "local_minidew_loader.apk")

        try {
            emit(
                PatchProgress(
                    stage = PatchStage.EXTRACTING_GAME_APK,
                    progressPercent = 25,
                    currentDetail = "Copying selected MiniDew APK…",
                    logs = log("Reading local MiniDew APK from selected file…")
                )
            )
            context.contentResolver.openInputStream(apkUri)?.use { input ->
                FileOutputStream(stagedApk).use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            } ?: throw IllegalStateException("Cannot open selected APK file.")

            val meta = ApkManifestInspector.inspectApkFile(stagedApk)
                ?: throw IllegalStateException("Selected file is not a valid Android APK.")
            log("Verified local APK: ${meta.packageName} v${meta.versionName ?: "unknown"} (${stagedApk.length() / 1024} KB).")

            emit(
                PatchProgress(
                    stage = PatchStage.INSTALLING_APK,
                    progressPercent = 85,
                    currentDetail = "Launching Android PackageInstaller…",
                    logs = log("Handing ${meta.packageName} to PackageInstaller…"),
                    outputApkPath = stagedApk.absolutePath
                )
            )
            apkInstallerHelper.installSignedApk(stagedApk)
            emit(
                PatchProgress(
                    stage = PatchStage.INSTALLING_APK,
                    progressPercent = 98,
                    currentDetail = "Confirm installation in the Android system dialog.",
                    logs = log("PackageInstaller session committed — awaiting confirmation."),
                    outputApkPath = stagedApk.absolutePath
                )
            )
        } catch (t: Throwable) {
            val errMsg = t.message ?: t.javaClass.simpleName
            emit(
                PatchProgress(
                    stage = PatchStage.FAILED,
                    progressPercent = 0,
                    currentDetail = "Local APK install failed",
                    logs = log("ERROR: $errMsg"),
                    errorMessage = errMsg
                )
            )
        }
    }.flowOn(Dispatchers.IO)

    fun clearPatchCache() {
        File(context.cacheDir, "minidew").deleteRecursively()
        File(context.cacheDir, "smapi").deleteRecursively()
    }

    private fun isValidSmapiAndroidZip(file: File): Boolean {
        return runCatching {
            if (!file.exists() || file.length() <= 0L || file.length() > 25L * 1024 * 1024) return false
            ZipFile(file).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val name = entries.nextElement().name
                    if (name.equals("StardewModdingAPI.dll", ignoreCase = true) ||
                        name.endsWith("/StardewModdingAPI.dll", ignoreCase = true)
                    ) {
                        return true
                    }
                }
                false
            }
        }.getOrDefault(false)
    }
}
