package com.stardewhub.app.data.repository

import android.content.Intent
import android.net.Uri
import com.stardewhub.app.core.apk.ApkCompatReport
import com.stardewhub.app.core.apk.ApkCompatibilityInspector
import com.stardewhub.app.core.apk.GameDetector
import com.stardewhub.app.core.apk.SmapiPatcherEngine
import com.stardewhub.app.domain.model.DiscoveredGameCandidate
import com.stardewhub.app.domain.model.GameInstallStatus
import com.stardewhub.app.domain.model.GameSourceSelectionResult
import com.stardewhub.app.domain.model.PatchProgress
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SmapiInstallerRepository @Inject constructor(
    private val gameDetector: GameDetector,
    private val compatibilityInspector: ApkCompatibilityInspector,
    private val patcherEngine: SmapiPatcherEngine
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

    fun buildAndInstallMiniDewApk(cleanWorkspaceFirst: Boolean): Flow<PatchProgress> {
        return patcherEngine.buildAndInstallMiniDewApk(cleanWorkspaceFirst)
    }

    fun installLocalMiniDewApk(apkUri: Uri): Flow<PatchProgress> {
        return patcherEngine.installLocalSmapiApk(apkUri)
    }

    fun clearPatchCache() {
        patcherEngine.clearPatchCache()
    }
}
