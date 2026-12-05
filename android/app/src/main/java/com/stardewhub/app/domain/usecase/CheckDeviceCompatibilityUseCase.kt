package com.stardewhub.app.domain.usecase

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import com.stardewhub.app.core.apk.GameDetector
import com.stardewhub.app.core.common.AppConstants
import com.stardewhub.app.domain.model.CheckSeverity
import com.stardewhub.app.domain.model.DeviceDiagnostics
import com.stardewhub.app.domain.model.DiagnosticItem
import com.stardewhub.app.domain.model.GameSourceType
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject

class CheckDeviceCompatibilityUseCase @Inject constructor(
    @ApplicationContext private val context: Context,
    private val gameDetector: GameDetector
) {
    suspend operator fun invoke(): DeviceDiagnostics {
        val sdk = Build.VERSION.SDK_INT
        val androidItem = DiagnosticItem(
            title = "Android",
            value = "Android ${Build.VERSION.RELEASE} (API $sdk)",
            detail = if (sdk >= 26) "Supported (min API 26)" else "Unsupported",
            severity = if (sdk >= 26) CheckSeverity.OK else CheckSeverity.ERROR
        )

        val abis = Build.SUPPORTED_ABIS.toList()
        val hasArm64 = abis.contains("arm64-v8a")
        val hasArm32 = abis.contains("armeabi-v7a")
        val abiItem = DiagnosticItem(
            title = "CPU ABI",
            value = abis.joinToString(", "),
            detail = when {
                hasArm64 -> "64-bit ARM supported (recommended for MiniDew & Stardew 1.6)"
                hasArm32 -> "32-bit ARM only — heavy modpacks may run out of memory"
                else -> "Non-ARM ABI — native Stardew Valley libraries may fail"
            },
            severity = when {
                hasArm64 -> CheckSeverity.OK
                hasArm32 -> CheckSeverity.WARNING
                else -> CheckSeverity.ERROR
            }
        )

        val statFs = StatFs(Environment.getDataDirectory().path)
        val freeBytes = statFs.availableBytes
        val freeGb = freeBytes / (1024.0 * 1024.0 * 1024.0)
        val storageItem = DiagnosticItem(
            title = "Storage",
            value = String.format(Locale.US, "%.2f GB free", freeGb),
            detail = if (freeBytes >= AppConstants.MIN_RECOMMENDED_FREE_BYTES) {
                "Sufficient space for APK patching and mods"
            } else {
                "At least 1.5 GB free is recommended for APK merging and mod extraction"
            },
            severity = if (freeBytes >= AppConstants.MIN_RECOMMENDED_FREE_BYTES) {
                CheckSeverity.OK
            } else {
                CheckSeverity.WARNING
            }
        )

        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        val totalRamGb = memInfo.totalMem / (1024.0 * 1024.0 * 1024.0)
        val ramItem = DiagnosticItem(
            title = "RAM",
            value = String.format(Locale.US, "%.1f GB total", totalRamGb),
            detail = if (memInfo.totalMem >= AppConstants.MIN_RECOMMENDED_RAM_BYTES) {
                "Good for large expansions (e.g., Stardew Valley Expanded)"
            } else {
                "Under 4 GB RAM — keep mod lists lightweight"
            },
            severity = if (memInfo.totalMem >= AppConstants.MIN_RECOMMENDED_RAM_BYTES) {
                CheckSeverity.OK
            } else {
                CheckSeverity.WARNING
            }
        )

        val game = gameDetector.detectAll(includeStorageScan = true)
        val sourceLabel = when (game.sourceType) {
            GameSourceType.INSTALLED_PACKAGE -> "Installed App"
            GameSourceType.LOCAL_ARCHIVE -> "Storage Scan"
            GameSourceType.SAF_DOCUMENT -> "SAF File"
            GameSourceType.NONE -> "Not Found"
        }
        val gameItem = DiagnosticItem(
            title = "Stardew Valley",
            value = if (game.hasGameSource) {
                "v${game.gameVersionName ?: "Unknown"} • $sourceLabel (${game.totalApkCount} APK)"
            } else {
                "Not Found"
            },
            detail = if (game.hasGameSource) {
                val baseDetail = buildString {
                    append(game.sourceLocationDisplay ?: sourceLabel)
                    if (game.isSmapiInstalled) {
                        append(" • MiniDew ${game.smapiVersionName ?: ""} installed")
                    } else {
                        append(" • Ready to build & install MiniDew APK")
                    }
                }
                baseDetail
            } else if (game.storageScanPermissionMissing) {
                "Not installed. Grant All Files Access to scan storage/SD card, or pick a game APK/APKS/XAPK via SAF."
            } else {
                "Not found in installed apps or accessible storage. Install from Google Play or select a game file via SAF."
            },
            severity = if (game.hasGameSource) CheckSeverity.OK else CheckSeverity.ERROR
        )

        return DeviceDiagnostics(
            androidVersion = androidItem,
            cpuAbi = abiItem,
            freeStorage = storageItem,
            deviceRam = ramItem,
            gameStatus = gameItem
        )
    }
}
