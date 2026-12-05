package com.stardewhub.app.domain.model

data class SmapiReleaseInfo(
    val tagName: String,
    val releaseName: String,
    val body: String,
    val htmlUrl: String,
    val publishedAt: String,
    val primaryAssetName: String?,
    val primaryAssetUrl: String?,
    val primaryAssetSizeBytes: Long,
    val assets: List<SmapiReleaseAsset>
)

data class SmapiReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val contentType: String
)

enum class PatchStage {
    IDLE,
    CHECKING_GAME,
    EXTRACTING_GAME_APK,
    MERGING_SPLIT_APKS,
    DOWNLOADING_SMAPI,
    PATCHING_SMAPI,
    SIGNING_APK,
    INSTALLING_APK,
    COMPLETED,
    FAILED
}

data class PatchProgress(
    val stage: PatchStage = PatchStage.IDLE,
    val progressPercent: Int = 0,
    val currentDetail: String = "",
    val logs: List<String> = emptyList(),
    val errorMessage: String? = null,
    val outputApkPath: String? = null
)
