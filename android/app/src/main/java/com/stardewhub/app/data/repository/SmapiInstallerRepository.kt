package com.stardewhub.app.data.repository

import android.content.Intent
import android.net.Uri
import com.stardewhub.app.core.apk.GameDetector
import com.stardewhub.app.core.apk.SmapiPatcherEngine
import com.stardewhub.app.data.remote.GitHubReleasesApi
import com.stardewhub.app.data.remote.dto.GitHubReleaseDto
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
    private val gitHubReleasesApi: GitHubReleasesApi,
    private val patcherEngine: SmapiPatcherEngine
) {
    suspend fun detectGameStatus(includeStorageScan: Boolean = true): GameInstallStatus =
        gameDetector.detectAll(includeStorageScan = includeStorageScan)

    suspend fun registerCustomGameUri(uri: Uri): GameSourceSelectionResult =
        gameDetector.registerCustomGameUri(uri)

    suspend fun selectGameCandidate(candidate: DiscoveredGameCandidate) {
        gameDetector.selectCandidate(candidate)
    }

    suspend fun clearCustomGameSource() {
        gameDetector.clearCustomGameSource()
    }

    fun buildOpenGameFileIntent(): Intent = gameDetector.buildOpenGameFileIntent()

    suspend fun fetchLatestSmapiRelease(repoUrl: String): Result<SmapiReleaseInfo> =
        withContext(Dispatchers.IO) {
            runCatching {
                val (owner, repo) = parseGitHubOwnerAndRepo(repoUrl)
                    ?: throw IllegalArgumentException(
                        "Invalid GitHub repository URL. Expected format: https://github.com/owner/repo"
                    )

                // Try /releases/latest first; fall back to /releases[0] if repo only publishes prereleases
                val dto: GitHubReleaseDto = runCatching {
                    gitHubReleasesApi.getLatestRelease(owner, repo)
                }.getOrElse {
                    gitHubReleasesApi.getReleases(owner, repo, perPage = 5).firstOrNull()
                        ?: throw IllegalStateException("No releases found in $owner/$repo.")
                }

                val assets = dto.assets.map { asset ->
                    SmapiReleaseAsset(
                        name = asset.name,
                        downloadUrl = asset.browserDownloadUrl,
                        sizeBytes = asset.size,
                        contentType = asset.contentType
                    )
                }

                // Prefer .apk, then .apks/.xapk, then SMAPI .zip archive
                val primaryAsset = assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }
                    ?: assets.firstOrNull {
                        it.name.endsWith(".apks", ignoreCase = true) ||
                            it.name.endsWith(".xapk", ignoreCase = true)
                    }
                    ?: assets.firstOrNull { it.name.endsWith(".zip", ignoreCase = true) }
                    ?: assets.firstOrNull()

                SmapiReleaseInfo(
                    tagName = dto.tagName,
                    releaseName = dto.name?.takeIf { it.isNotBlank() } ?: dto.tagName,
                    body = dto.body.orEmpty(),
                    htmlUrl = dto.htmlUrl,
                    publishedAt = dto.publishedAt.orEmpty(),
                    primaryAssetName = primaryAsset?.name,
                    primaryAssetUrl = primaryAsset?.downloadUrl,
                    primaryAssetSizeBytes = primaryAsset?.sizeBytes ?: 0L,
                    assets = assets
                )
            }
        }

    fun startPatchAndInstall(
        release: SmapiReleaseInfo,
        cleanWorkspaceFirst: Boolean
    ): Flow<PatchProgress> {
        return patcherEngine.runPatchPipeline(release, cleanWorkspaceFirst)
    }

    fun installLocalSmapiApk(apkUri: Uri): Flow<PatchProgress> {
        return patcherEngine.installLocalSmapiApk(apkUri)
    }

    fun clearPatchCache() {
        patcherEngine.clearPatchCache()
    }

    private fun parseGitHubOwnerAndRepo(url: String): Pair<String, String>? {
        val cleaned = url.trim().removeSuffix("/").removeSuffix(".git")
        val regex = Regex("""^(?:https?://)?(?:www\.)?github\.com/([^/\s]+)/([^/\s]+)(?:/.*)?$""")
        val match = regex.matchEntire(cleaned) ?: return null
        return match.groupValues[1] to match.groupValues[2]
    }
}
