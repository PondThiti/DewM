package com.stardewhub.app.domain.model

enum class GameSourceType {
    NONE,
    INSTALLED_PACKAGE,
    LOCAL_ARCHIVE,
    SAF_DOCUMENT
}

enum class GameArchiveFormat {
    APK,
    SPLIT_APK_SET,
    BUNDLE_APKS,
    BUNDLE_XAPK
}

data class DiscoveredGameCandidate(
    val id: String,
    val sourceType: GameSourceType,
    val format: GameArchiveFormat,
    val packageName: String,
    val versionName: String? = null,
    val versionCode: Long = 0L,
    val displayName: String,
    val locationDisplay: String,
    val filePath: String? = null,
    val splitApkPaths: List<String> = emptyList(),
    val documentUri: String? = null,
    val fileSizeBytes: Long = 0L,
    val apkCount: Int = 1,
    val isVerifiedPackage: Boolean = true
) {
    val isSplitOrBundle: Boolean
        get() = format != GameArchiveFormat.APK || splitApkPaths.isNotEmpty() || apkCount > 1
}

sealed interface GameSourceSelectionResult {
    data class Success(val candidate: DiscoveredGameCandidate) : GameSourceSelectionResult
    data class InvalidFile(val reason: String) : GameSourceSelectionResult
}

data class GameInstallStatus(
    val isGameInstalled: Boolean = false,
    val gameVersionName: String? = null,
    val gameVersionCode: Long = 0L,
    val baseApkPath: String? = null,
    val splitApkPaths: List<String> = emptyList(),
    val isSmapiInstalled: Boolean = false,
    val smapiPackageName: String? = null,
    val smapiVersionName: String? = null,
    val sourceType: GameSourceType = GameSourceType.NONE,
    val archiveFormat: GameArchiveFormat = GameArchiveFormat.APK,
    val selectedCandidate: DiscoveredGameCandidate? = null,
    val discoveredCandidates: List<DiscoveredGameCandidate> = emptyList(),
    val sourceLocationDisplay: String? = null,
    val storageScanPerformed: Boolean = false,
    val storageScanPermissionMissing: Boolean = false
) {
    /** True when any verified game source (installed app, local storage archive, or SAF file) is ready. */
    val hasGameSource: Boolean
        get() = sourceType != GameSourceType.NONE && selectedCandidate != null

    val isCustomSourceActive: Boolean
        get() = sourceType == GameSourceType.SAF_DOCUMENT || sourceType == GameSourceType.LOCAL_ARCHIVE

    val totalApkCount: Int
        get() = selectedCandidate?.apkCount
            ?: ((if (baseApkPath != null) 1 else 0) + splitApkPaths.size)

    val isSplitApkBundle: Boolean
        get() = selectedCandidate?.isSplitOrBundle ?: splitApkPaths.isNotEmpty()
}
