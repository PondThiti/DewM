package com.stardewhub.app.core.apk

import android.content.Context
import android.net.Uri
import com.stardewhub.app.BuildConfig
import com.stardewhub.app.core.common.AppConstants
import com.stardewhub.app.domain.model.GameSourceType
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
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * End-to-end SMAPI Android patch/inject pipeline:
 * 1. Verifies legitimate installed com.chucklefish.stardewvalley on device
 * 2. Copies base + split APKs into isolated app cache workspace
 * 3. Merges split APKs into a single universal APK
 * 4. Downloads the chosen SMAPI release asset from GitHub Releases
 * 5. Injects SMAPI overlay (or stages runtime ZIP / loader APK depending on release format)
 * 6. Re-signs with persistent local RSA-2048 key via Google apksig (v1+v2+v3)
 * 7. Hands off to PackageInstaller
 */
@Singleton
class SmapiPatcherEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val gameDetector: GameDetector,
    private val splitApkMerger: SplitApkMerger,
    private val apkSignerHelper: ApkSignerHelper,
    private val apkInstallerHelper: ApkInstallerHelper
) {
    fun runPatchPipeline(
        release: SmapiReleaseInfo,
        cleanWorkspaceFirst: Boolean = false
    ): Flow<PatchProgress> = flow {
        val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)
        val logs = mutableListOf<String>()
        fun log(msg: String): List<String> {
            logs += "[${timeFormat.format(Date())}] $msg"
            return logs.toList()
        }

        val workDir = File(context.cacheDir, "smapi/work")
        val stagedDir = File(context.filesDir, "smapi/staged")

        try {
            if (cleanWorkspaceFirst && workDir.exists()) {
                workDir.deleteRecursively()
                log("Cleaned previous patch workspace for repair.")
            }
            workDir.mkdirs()
            stagedDir.mkdirs()

            // Stage 1: Locate & verify Stardew Valley from Installed Package, Storage Scan, or SAF
            emit(
                PatchProgress(
                    stage = PatchStage.CHECKING_GAME,
                    progressPercent = 5,
                    currentDetail = "Locating Stardew Valley (Installed / Storage / SAF)…",
                    logs = log("Locating ${AppConstants.STARDEW_PACKAGE} across installed packages, storage, and SAF selection…")
                )
            )

            val gameStatus = gameDetector.detectAll(includeStorageScan = true)
            val candidate = gameStatus.selectedCandidate
            if (!gameStatus.hasGameSource || candidate == null) {
                throw IllegalStateException(
                    "Stardew Valley (${AppConstants.STARDEW_PACKAGE}) was not found. Install it from Google Play, scan storage, or pick your game APK/APKS/XAPK via SAF."
                )
            }
            log(
                "Using game source [${candidate.sourceType.name}]: ${candidate.displayName} " +
                    "v${candidate.versionName ?: "unknown"} (${candidate.apkCount} APK file(s)) @ ${candidate.locationDisplay}"
            )

            // Version mismatch advisory check
            val gameVer = candidate.versionName.orEmpty()
            val releaseTag = release.tagName
            if (gameVer.startsWith("1.5") && releaseTag.contains("4.", ignoreCase = true)) {
                log("WARNING: Stardew 1.5.x detected with SMAPI 4.x release ($releaseTag). Compatibility issues likely.")
            } else if (gameVer.startsWith("1.6") && releaseTag.contains("3.", ignoreCase = true)) {
                log("WARNING: Stardew 1.6.x detected with SMAPI 3.x release ($releaseTag). SMAPI 4.x is required for 1.6.")
            }

            val downloadUrl = release.primaryAssetUrl
                ?: throw IllegalStateException("No downloadable .apk or .zip asset found in release ${release.tagName}.")
            val assetName = release.primaryAssetName ?: "smapi_release.zip"
            val isStandaloneLoaderApk = assetName.endsWith(".apk", ignoreCase = true)

            // Stage 2: Prepare base + split APKs only when patching/merging is required
            val copiedApks: List<File> = if (isStandaloneLoaderApk) {
                log("Standalone SMAPI Loader APK selected ($assetName) — skipping full game APK copy.")
                emptyList()
            } else {
                emit(
                    PatchProgress(
                        stage = PatchStage.EXTRACTING_GAME_APK,
                        progressPercent = 18,
                        currentDetail = "Preparing game APK(s) from ${candidate.sourceType.name.lowercase().replace('_', ' ')}…",
                        logs = log("Staging game APK(s) into patch workspace…")
                    )
                )
                val extractedDir = File(workDir, "extracted_game").apply {
                    if (exists()) deleteRecursively()
                    mkdirs()
                }
                val prepared = when (candidate.sourceType) {
                    GameSourceType.INSTALLED_PACKAGE -> {
                        val basePath = candidate.filePath
                            ?: throw IllegalStateException("Installed base APK path is missing.")
                        splitApkMerger.copyInstalledApksToWorkspace(
                            baseApkPath = basePath,
                            splitApkPaths = candidate.splitApkPaths,
                            workDir = extractedDir,
                            onLog = { log(it) }
                        )
                    }

                    GameSourceType.LOCAL_ARCHIVE -> {
                        val localPath = candidate.filePath
                            ?: throw IllegalStateException("Selected local game archive path is missing.")
                        splitApkMerger.prepareLocalArchiveToWorkspace(
                            archiveFile = File(localPath),
                            workDir = extractedDir,
                            onLog = { log(it) }
                        )
                    }

                    GameSourceType.SAF_DOCUMENT -> {
                        val uriStr = candidate.documentUri
                            ?: throw IllegalStateException("Selected SAF game document URI is missing.")
                        splitApkMerger.prepareSafDocumentToWorkspace(
                            context = context,
                            uri = Uri.parse(uriStr),
                            displayName = candidate.displayName,
                            workDir = extractedDir,
                            onLog = { log(it) }
                        )
                    }

                    GameSourceType.NONE -> throw IllegalStateException("No game source available.")
                }

                val primaryApk = prepared.firstOrNull()
                    ?: throw IllegalStateException("Failed to prepare any APK from selected game source.")
                val verifiedInfo = gameDetector.verifyApkPackageFile(primaryApk)
                    ?: throw IllegalStateException(
                        "Prepared base APK (${primaryApk.name}) failed package verification for ${AppConstants.STARDEW_PACKAGE}."
                    )
                log("Verified staged base APK: ${verifiedInfo.packageName} v${verifiedInfo.versionName ?: "unknown"}.")
                prepared
            }

            // Stage 3: Download SMAPI release asset from GitHub
            val downloadedAsset = File(workDir, assetName)

            emit(
                PatchProgress(
                    stage = PatchStage.DOWNLOADING_SMAPI,
                    progressPercent = 30,
                    currentDetail = "Downloading $assetName…",
                    logs = log("Downloading SMAPI asset from GitHub: $assetName")
                )
            )

            downloadFileWithProgress(downloadUrl, downloadedAsset) { downloaded, total ->
                if (total > 0) {
                    val pct = 30 + ((downloaded * 25) / total).toInt().coerceIn(0, 25)
                    emit(
                        PatchProgress(
                            stage = PatchStage.DOWNLOADING_SMAPI,
                            progressPercent = pct,
                            currentDetail = "Downloading $assetName (${downloaded / 1024} KB / ${total / 1024} KB)",
                            logs = logs.toList()
                        )
                    )
                }
            }
            log("Downloaded $assetName (${downloadedAsset.length() / 1024} KB).")

            // Stage 4 & 5: Merge splits + Patch/Inject SMAPI depending on release asset format
            val unsignedOutputApk = File(workDir, "stardew_smapi_unsigned.apk")

            if (assetName.endsWith(".apk", ignoreCase = true)) {
                // Case A: Release provides a standalone SMAPI Loader APK (e.g., NRTnarathip/SMAPILoader)
                emit(
                    PatchProgress(
                        stage = PatchStage.PATCHING_SMAPI,
                        progressPercent = 72,
                        currentDetail = "Preparing standalone SMAPI Loader APK…",
                        logs = log("Release asset is a standalone SMAPI Loader APK ($assetName). Ready to install directly.")
                    )
                )
                downloadedAsset.copyTo(unsignedOutputApk, overwrite = true)
            } else if (assetName.endsWith(".apks", ignoreCase = true) || assetName.endsWith(".xapk", ignoreCase = true)) {
                // Case B: Split APK bundle release
                emit(
                    PatchProgress(
                        stage = PatchStage.MERGING_SPLIT_APKS,
                        progressPercent = 62,
                        currentDetail = "Unpacking and merging split SMAPI bundle…",
                        logs = log("Unpacking bundle $assetName…")
                    )
                )
                val unpacked = splitApkMerger.unpackApksBundleIfNeeded(
                    bundleFile = downloadedAsset,
                    extractDir = File(workDir, "unpacked_release"),
                    onLog = { log(it) }
                )
                splitApkMerger.mergeApks(
                    apkFiles = unpacked.ifEmpty { copiedApks },
                    overlayZip = null,
                    outputApk = unsignedOutputApk,
                    onLog = { log(it) }
                )
            } else {
                // Case C: SMAPI .zip release (either APK overlay patch OR SMAPI runtime zip)
                emit(
                    PatchProgress(
                        stage = PatchStage.MERGING_SPLIT_APKS,
                        progressPercent = 60,
                        currentDetail = "Merging game APKs and injecting SMAPI payload…",
                        logs = log("Inspecting SMAPI ZIP archive structure…")
                    )
                )

                val isApkOverlay = inspectIsApkOverlayZip(downloadedAsset)
                if (isApkOverlay) {
                    log("Detected APK overlay layout (dex/lib/assets). Merging directly into game APK…")
                    splitApkMerger.mergeApks(
                        apkFiles = copiedApks,
                        overlayZip = downloadedAsset,
                        outputApk = unsignedOutputApk,
                        onLog = { log(it) }
                    )
                } else {
                    log("Detected SMAPI runtime archive (e.g. NRTnarathip SMAPI-4.x.zip). Bundling into assets/smapi-runtime and staging zip…")
                    val stagedRuntime = File(stagedDir, assetName)
                    downloadedAsset.copyTo(stagedRuntime, overwrite = true)

                    val wrappedOverlay = File(workDir, "runtime_overlay.zip")
                    wrapRuntimeZipIntoOverlay(downloadedAsset, wrappedOverlay)

                    splitApkMerger.mergeApks(
                        apkFiles = copiedApks,
                        overlayZip = wrappedOverlay,
                        outputApk = unsignedOutputApk,
                        onLog = { log(it) }
                    )
                    log("Staged SMAPI runtime ZIP at ${stagedRuntime.absolutePath}")
                }
            }

            // Stage 6: Re-sign APK with persistent local RSA-2048 certificate (v1/v2/v3)
            // Keep original signature if it's an unmodified standalone SMAPI Launcher APK
            val finalApk: File = if (assetName.endsWith(".apk", ignoreCase = true)) {
                emit(
                    PatchProgress(
                        stage = PatchStage.SIGNING_APK,
                        progressPercent = 85,
                        currentDetail = "Verifying standalone SMAPI Loader APK…",
                        logs = log("Preserving official SMAPI Loader APK signature (${unsignedOutputApk.length() / (1024 * 1024)} MB).")
                    )
                )
                unsignedOutputApk
            } else {
                emit(
                    PatchProgress(
                        stage = PatchStage.SIGNING_APK,
                        progressPercent = 82,
                        currentDetail = "Re-signing patched APK (v1/v2/v3)…",
                        logs = log("Signing patched APK using apksig with persistent DewM (NomeDesu) keystore…")
                    )
                )
                val signedApk = File(workDir, "dewm_smapi_signed.apk")
                apkSignerHelper.signApk(unsignedOutputApk, signedApk)
                log("APK signed successfully (${signedApk.length() / (1024 * 1024)} MB).")
                signedApk
            }

            // Stage 7: Commit PackageInstaller session
            emit(
                PatchProgress(
                    stage = PatchStage.INSTALLING_APK,
                    progressPercent = 94,
                    currentDetail = "Launching Android PackageInstaller…",
                    logs = log("Handing APK to PackageInstaller…"),
                    outputApkPath = finalApk.absolutePath
                )
            )
            apkInstallerHelper.installSignedApk(finalApk)
            log("PackageInstaller session committed — awaiting user confirmation.")

            emit(
                PatchProgress(
                    stage = PatchStage.INSTALLING_APK,
                    progressPercent = 98,
                    currentDetail = "Confirm installation in the Android system dialog.",
                    logs = logs.toList(),
                    outputApkPath = finalApk.absolutePath
                )
            )
        } catch (t: Throwable) {
            val errMsg = t.message ?: t.javaClass.simpleName
            emit(
                PatchProgress(
                    stage = PatchStage.FAILED,
                    progressPercent = 0,
                    currentDetail = "Patching failed",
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

        val workDir = File(context.cacheDir, "smapi/local_install").apply { mkdirs() }
        val stagedApk = File(workDir, "local_smapi_loader.apk")

        try {
            emit(
                PatchProgress(
                    stage = PatchStage.EXTRACTING_GAME_APK,
                    progressPercent = 25,
                    currentDetail = "Copying selected SMAPI Launcher APK…",
                    logs = log("Reading local SMAPI APK from selected file…")
                )
            )
            context.contentResolver.openInputStream(apkUri)?.use { input ->
                FileOutputStream(stagedApk).use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            } ?: throw IllegalStateException("Cannot open selected APK file.")

            val meta = ApkManifestInspector.inspectApkFile(stagedApk)
                ?: throw IllegalStateException("Selected file is not a valid Android APK.")
            log("Verified local APK: ${meta.packageName} v${meta.versionName ?: "unknown"} (${stagedApk.length() / (1024 * 1024)} MB).")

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
        File(context.cacheDir, "smapi").deleteRecursively()
    }

    private suspend fun downloadFileWithProgress(
        url: String,
        target: File,
        onProgress: suspend (Long, Long) -> Unit
    ) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "DewM-Android/${BuildConfig.VERSION_NAME}")
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("GitHub download failed with HTTP ${response.code}")
            }
            val body = response.body ?: throw IllegalStateException("Empty response body from GitHub.")
            val total = body.contentLength()
            var downloaded = 0L
            var lastReportedBytes = 0L
            val buffer = ByteArray(32 * 1024)

            body.byteStream().use { input ->
                FileOutputStream(target).use { output ->
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (downloaded - lastReportedBytes >= 256 * 1024 || downloaded == total) {
                            lastReportedBytes = downloaded
                            onProgress(downloaded, total)
                        }
                    }
                }
            }
        }
    }

    private fun inspectIsApkOverlayZip(zipFile: File): Boolean {
        return runCatching {
            ZipFile(zipFile).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val name = entries.nextElement().name
                    if (name == "AndroidManifest.xml" ||
                        name == "classes.dex" ||
                        name.startsWith("lib/arm64-v8a/") ||
                        name.startsWith("lib/armeabi-v7a/")
                    ) {
                        return@use true
                    }
                }
                false
            }
        }.getOrDefault(false)
    }

    /**
     * Wraps a SMAPI runtime archive into `assets/smapi-runtime/<entry>` so it merges cleanly
     * into the universal APK without colliding with Stardew Valley's Content assets.
     */
    private fun wrapRuntimeZipIntoOverlay(runtimeZip: File, overlayZip: File) {
        val buffer = ByteArray(32 * 1024)
        ZipFile(runtimeZip).use { src ->
            ZipOutputStream(BufferedOutputStream(FileOutputStream(overlayZip))).use { zos ->
                val entries = src.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    val clean = entry.name.replace('\\', '/').trimStart('/')
                    if (clean.contains("..")) continue
                    zos.putNextEntry(ZipEntry("assets/smapi-runtime/$clean"))
                    src.getInputStream(entry).use { input ->
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            zos.write(buffer, 0, read)
                        }
                    }
                    zos.closeEntry()
                }
            }
        }
    }
}
