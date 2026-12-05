package com.stardewhub.app.core.apk

import android.content.Context
import android.net.Uri
import android.os.Build
import com.stardewhub.app.BuildConfig
import com.stardewhub.app.core.common.AppConstants
import com.stardewhub.app.core.preferences.AppPreferences
import com.stardewhub.app.core.storage.DirectModStorageHelper
import com.stardewhub.app.domain.model.PatchProgress
import com.stardewhub.app.domain.model.PatchStage
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.CRC32
import java.util.zip.ZipFile
import javax.inject.Inject
import javax.inject.Singleton

/**
 * End-to-end **MiniDew APK Builder** powered exclusively by our own **MinimalModLoader v2.1.0**
 * (zero SMAPI dependency!):
 *
 * 1. Verifies Stardew Valley (Installed / Storage / SAF) & runs 16KB / Xiaomi POCO HyperOS compatibility diagnostics
 * 2. Scans active mods in /storage/emulated/0/DewM/Mods
 * 3. Extracts embedded MiniDew base APK (Black & Mint Chicken Logo, com.nomedesu.minidew) + MinimalModLoader C# runtime DLLs
 * 4. Stamps `assets/minidew/minidew_config.json` with active mod snapshot & device binding
 * 5. Packs output APK with strict 16KB `.so` ZIP alignment (`AlignedApkZipWriter`)
 * 6. Re-signs with persistent local RSA-2048 certificate via Google apksig (v1 + v2 + v3)
 * 7. Exports a copy to `/storage/emulated/0/DewM/Builds/MiniDew-v1.0.0.apk` and commits Android PackageInstaller
 */
@Singleton
class SmapiPatcherEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val gameDetector: GameDetector,
    private val compatibilityInspector: ApkCompatibilityInspector,
    private val directModStorageHelper: DirectModStorageHelper,
    private val appPreferences: AppPreferences,
    private val apkSignerHelper: ApkSignerHelper,
    private val apkInstallerHelper: ApkInstallerHelper
) {
    private val json = Json { prettyPrint = true }

    @Serializable
    private data class MiniDewStampedConfigDto(
        val builder: String,
        val developer: String,
        val loaderVersion: String,
        val modsRelativePath: String,
        val logsRelativePath: String,
        val targetGamePackage: String,
        val targetGameVersion: String,
        val builtAtUtc: String,
        val activeModCountAtBuild: Int
    )

    fun buildAndInstallMiniDewApk(cleanWorkspaceFirst: Boolean = false): Flow<PatchProgress> = flow {
        val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)
        val logs = mutableListOf<String>()
        fun log(msg: String): List<String> {
            logs += "[${timeFormat.format(Date())}] $msg"
            return logs.toList()
        }

        val workDir = File(context.cacheDir, "minidew/build")

        try {
            if (cleanWorkspaceFirst && workDir.exists()) {
                workDir.deleteRecursively()
                log("Cleaned previous MiniDew build workspace.")
            }
            workDir.mkdirs()

            // Stage 1: Detect Stardew Valley + 16KB / POCO X8 Pro Compatibility Check
            emit(
                PatchProgress(
                    stage = PatchStage.CHECKING_GAME,
                    progressPercent = 10,
                    currentDetail = "Checking Stardew Valley & 16KB device compatibility…",
                    logs = log("MiniDew APK Builder (MinimalModLoader v${AppConstants.MINIDEW_ENGINE_VERSION} by ${AppConstants.DEVELOPER_NAME})")
                )
            )

            val gameStatus = gameDetector.detectAll(includeStorageScan = true)
            val candidate = gameStatus.selectedCandidate
            val targetPackage = candidate?.packageName ?: AppConstants.STARDEW_PACKAGE
            val targetVersion = candidate?.versionName ?: "unverified"

            if (candidate != null) {
                log("Game detected: ${candidate.displayName} v$targetVersion (${candidate.packageName})")
                val compat = compatibilityInspector.inspectCandidate(candidate)
                val pageKb = compat.devicePageSizeBytes / 1024L
                log("Device: ${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) | Page Size: ${pageKb} KB")
                log("Game APK arm64 .so: ${compat.arm64LibCount} | ELF <16KB: ${compat.elfUnder16KbLibs.size} | Compressed .so: ${compat.compressedNativeLibs.size} | Unaligned 16KB ZIP: ${compat.unaligned16KbZipCount}")
                compat.criticalIssues.forEach { log("WARNING [Compat]: $it") }
                compat.warnings.forEach { log("INFO [Compat]: $it") }
            } else {
                log("No local Stardew Valley detected yet — building standalone MiniDew APK targeting $targetPackage.")
            }

            // Stage 2: Extract embedded MiniDew base APK & scan active DewM/Mods
            emit(
                PatchProgress(
                    stage = PatchStage.EXTRACTING_GAME_APK,
                    progressPercent = 30,
                    currentDetail = "Preparing MiniDew runtime template & scanning DewM/Mods…",
                    logs = log("Extracting embedded MiniDew base APK (${AppConstants.MINIDEW_BASE_APK_ASSET})…")
                )
            )

            val baseTemplateApk = File(workDir, "minidew_template.apk")
            context.assets.open(AppConstants.MINIDEW_BASE_APK_ASSET).use { input ->
                FileOutputStream(baseTemplateApk).use { out ->
                    input.copyTo(out, 64 * 1024)
                }
            }
            log("Loaded MiniDew template (${baseTemplateApk.length() / 1024} KB, Black & Mint Chicken icon).")

            val settings = appPreferences.getCurrentSettings()
            val modsRelPath = settings.directModsRelativePath.ifBlank { AppConstants.DEFAULT_MODS_RELATIVE_PATH }
            val activeMods = if (directModStorageHelper.hasDirectAccess()) {
                directModStorageHelper.ensureDewMDirectories(modsRelPath)
                directModStorageHelper.scanInstalledMods(modsRelPath).filter { it.isEnabled }
            } else {
                emptyList()
            }
            log("Active mods in /$modsRelPath: ${activeMods.size} mod(s).")

            // Stage 3: Stamp minidew_config.json + embed MinimalModLoader C# runtime DLLs + 16KB-align ZIP
            emit(
                PatchProgress(
                    stage = PatchStage.PATCHING_SMAPI,
                    progressPercent = 58,
                    currentDetail = "Packaging MiniDew APK with MinimalModLoader & 16KB alignment…",
                    logs = log("Stamping assets/minidew/minidew_config.json & embedding MinimalModLoader runtime DLLs…")
                )
            )

            val utcFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            val configJsonBytes = json.encodeToString(
                MiniDewStampedConfigDto(
                    builder = "${AppConstants.APP_NAME} v${BuildConfig.VERSION_NAME}",
                    developer = AppConstants.DEVELOPER_NAME,
                    loaderVersion = AppConstants.MINIDEW_ENGINE_VERSION,
                    modsRelativePath = modsRelPath,
                    logsRelativePath = AppConstants.DEFAULT_LOGS_RELATIVE_PATH,
                    targetGamePackage = targetPackage,
                    targetGameVersion = targetVersion,
                    builtAtUtc = utcFmt.format(Date()),
                    activeModCountAtBuild = activeMods.size
                )
            ).toByteArray(Charsets.UTF_8)

            val unsignedMiniDewApk = File(workDir, "minidew_unsigned_16kb.apk")
            if (unsignedMiniDewApk.exists()) unsignedMiniDewApk.delete()

            val writtenNames = HashSet<String>()
            val crcBuf = ByteArray(64 * 1024)
            AlignedApkZipWriter(unsignedMiniDewApk).use { writer ->
                // 3a. Copy all base MiniDew APK entries (stripping old signature & config) with 16KB alignment
                ZipFile(baseTemplateApk).use { zip ->
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        if (entry.isDirectory) continue
                        val name = entry.name
                        if (shouldStripSignatureEntry(name) || name == "assets/minidew/minidew_config.json") {
                            continue
                        }
                        if (!writtenNames.add(name)) continue

                        if (AlignedApkZipWriter.mustStoreUncompressed(name)) {
                            val (size, crc) = if (entry.size >= 0 && entry.crc >= 0) {
                                entry.size to entry.crc
                            } else {
                                val crc32 = CRC32()
                                var total = 0L
                                zip.getInputStream(entry).use { ins ->
                                    var r: Int
                                    while (ins.read(crcBuf).also { r = it } != -1) {
                                        crc32.update(crcBuf, 0, r)
                                        total += r
                                    }
                                }
                                total to crc32.value
                            }
                            zip.getInputStream(entry).use { ins ->
                                writer.writeStoredStream(name, size, crc, ins, AlignedApkZipWriter.alignmentFor(name))
                            }
                        } else {
                            zip.getInputStream(entry).use { ins ->
                                writer.writeDeflatedStream(name, ins)
                            }
                        }
                    }
                }

                // 3b. Write freshly stamped minidew_config.json
                writer.writeDeflatedBytes("assets/minidew/minidew_config.json", configJsonBytes)
                writtenNames += "assets/minidew/minidew_config.json"

                // 3c. Ensure compiled C# MinimalModLoader DLLs are embedded inside assets/minidew/runtime/
                val dllFiles = runCatching {
                    context.assets.list(AppConstants.MINIDEW_RUNTIME_ASSET_DIR).orEmpty()
                }.getOrDefault(emptyArray())
                for (dll in dllFiles) {
                    val assetPath = "${AppConstants.MINIDEW_RUNTIME_ASSET_DIR}/$dll"
                    val apkEntryPath = "assets/$assetPath"
                    if (writtenNames.add(apkEntryPath)) {
                        val bytes = context.assets.open(assetPath).use { it.readBytes() }
                        writer.writeDeflatedBytes(apkEntryPath, bytes)
                        log("Bundled MinimalModLoader engine: $dll (${bytes.size / 1024} KB)")
                    }
                }
            }
            log("Built 16KB-aligned MiniDew APK (${unsignedMiniDewApk.length() / 1024} KB, ${writtenNames.size} entries).")

            // Stage 4: Sign MiniDew APK with persistent DewM RSA-2048 keystore (v1 + v2 + v3)
            emit(
                PatchProgress(
                    stage = PatchStage.SIGNING_APK,
                    progressPercent = 80,
                    currentDetail = "Signing MiniDew APK (v1 + v2 + v3)…",
                    logs = log("Signing MiniDew APK via Google apksig (persistent NomeDesu keystore)…")
                )
            )
            val signedMiniDewApk = File(workDir, "MiniDew-v${AppConstants.MINIDEW_VERSION_NAME}.apk")
            apkSignerHelper.signApk(unsignedMiniDewApk, signedMiniDewApk)
            log("Signed MiniDew APK successfully (${signedMiniDewApk.length() / 1024} KB).")

            // Export signed MiniDew APK into /storage/emulated/0/DewM/Builds/ if accessible
            if (directModStorageHelper.hasDirectAccess()) {
                runCatching {
                    val buildsDir = directModStorageHelper.resolveBuildsDir().apply { mkdirs() }
                    val exported = File(buildsDir, "MiniDew-v${AppConstants.MINIDEW_VERSION_NAME}.apk")
                    signedMiniDewApk.copyTo(exported, overwrite = true)
                    log("Saved copy to ${exported.absolutePath}")
                }
            }

            // Stage 5: Commit Android PackageInstaller session
            emit(
                PatchProgress(
                    stage = PatchStage.INSTALLING_APK,
                    progressPercent = 94,
                    currentDetail = "Launching Android PackageInstaller for MiniDew…",
                    logs = log("Handing MiniDew (${AppConstants.MINIDEW_PACKAGE}) to PackageInstaller…"),
                    outputApkPath = signedMiniDewApk.absolutePath
                )
            )
            apkInstallerHelper.installSignedApk(signedMiniDewApk)

            emit(
                PatchProgress(
                    stage = PatchStage.INSTALLING_APK,
                    progressPercent = 98,
                    currentDetail = "Confirm MiniDew installation in the Android system dialog.",
                    logs = log("PackageInstaller session committed — awaiting user confirmation."),
                    outputApkPath = signedMiniDewApk.absolutePath
                )
            )
        } catch (t: Throwable) {
            val errMsg = t.message ?: t.javaClass.simpleName
            emit(
                PatchProgress(
                    stage = PatchStage.FAILED,
                    progressPercent = 0,
                    currentDetail = "MiniDew build failed",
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

    private fun shouldStripSignatureEntry(name: String): Boolean {
        val upper = name.uppercase(Locale.US)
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
}
