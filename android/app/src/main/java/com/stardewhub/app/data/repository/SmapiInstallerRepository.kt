package com.stardewhub.app.data.repository

import android.content.Intent
import android.net.Uri
import com.stardewhub.app.core.apk.ApkCompatReport
import com.stardewhub.app.core.apk.ApkCompatibilityInspector
import com.stardewhub.app.core.apk.GameDetector
import com.stardewhub.app.core.apk.SmapiPatcherEngine
import com.stardewhub.app.core.common.AppConstants
import com.stardewhub.app.data.remote.GitHubReleasesApi
import com.stardewhub.app.domain.model.DiscoveredGameCandidate
import com.stardewhub.app.domain.model.GameInstallStatus
import com.stardewhub.app.domain.model.GameSourceSelectionResult
import com.stardewhub.app.domain.model.PatchProgress
import com.stardewhub.app.domain.model.SmapiReleaseAsset
import com.stardewhub.app.domain.model.SmapiReleaseInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SmapiInstallerRepository @Inject constructor(
    private val gameDetector: GameDetector,
    private val compatibilityInspector: ApkCompatibilityInspector,
    private val patcherEngine: SmapiPatcherEngine,
    private val gitHubReleasesApi: GitHubReleasesApi
) {
    suspend fun detectGameStatus(includeStorageScan: Boolean = true): GameInstallStatus =
        gameDetector.detectAll(includeStorageScan = includeStorageScan)

    suspend fun inspectGameCompatibility(candidate: DiscoveredGameCandidate): ApkCompatReport =
        compatibilityInspector.inspectCandidate(candidate)

    suspend fun registerCustomGameUri(uri: Uri): GameSourceSelectionResult =
        gameDetector.registerCustomGameUri(uri)

    suspend fun selectGameCandidate(candidate: DiscoveredGameCandidate) {
        gameDetector.selectCandidate(candidate)
    }

    suspend fun clearCustomGameSource() {
        gameDetector.clearCustomGameSource()
    }

    fun buildOpenGameFileIntent(): Intent = gameDetector.buildOpenGameFileIntent()

    suspend fun fetchSmapiApiReleases(
        owner: String = AppConstants.SMAPI_API_GITHUB_OWNER,
        repo: String = AppConstants.SMAPI_API_GITHUB_REPO
    ): Result<List<SmapiReleaseInfo>> = withContext(Dispatchers.IO) {
        runCatching {
            val dtos = gitHubReleasesApi.getReleases(owner = owner, repo = repo, perPage = 10)
            dtos.filter { it.tagName.isNotBlank() }.map { dto ->
                val assets = dto.assets.map { a ->
                    SmapiReleaseAsset(
                        name = a.name,
                        downloadUrl = a.browserDownloadUrl,
                        sizeBytes = a.size,
                        contentType = a.contentType
                    )
                }
                val primaryZip = assets.firstOrNull {
                    it.name.endsWith(".zip", ignoreCase = true)
                }
                SmapiReleaseInfo(
                    tagName = dto.tagName,
                    releaseName = dto.name?.takeIf { it.isNotBlank() } ?: dto.tagName,
                    body = dto.body.orEmpty(),
                    htmlUrl = dto.htmlUrl.ifBlank { AppConstants.SMAPI_API_RELEASES_URL },
                    publishedAt = dto.publishedAt.orEmpty(),
                    primaryAssetName = primaryZip?.name,
                    primaryAssetUrl = primaryZip?.downloadUrl,
                    primaryAssetSizeBytes = primaryZip?.sizeBytes ?: 0L,
                    assets = assets
                )
            }
        }
    }

    fun buildAndInstallMiniDewApk(cleanWorkspaceFirst: Boolean): Flow<PatchProgress> {
        return patcherEngine.buildAndInstallMiniDewApk(cleanWorkspaceFirst)
    }

    fun installBundledSmapiZip(): Flow<PatchProgress> {
        return patcherEngine.installBundledSmapiZip()
    }

    fun downloadSmapiApiZip(release: SmapiReleaseInfo): Flow<PatchProgress> {
        return patcherEngine.downloadSmapiApiZip(release)
    }

    fun stageLocalSmapiZip(zipUri: Uri): Flow<PatchProgress> {
        return patcherEngine.stageLocalSmapiZip(zipUri)
    }

    fun installLocalMiniDewApk(apkUri: Uri): Flow<PatchProgress> {
        return patcherEngine.installLocalSmapiApk(apkUri)
    }

    fun clearPatchCache() {
        patcherEngine.clearPatchCache()
    }
}
