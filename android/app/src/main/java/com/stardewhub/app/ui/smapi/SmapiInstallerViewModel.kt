package com.stardewhub.app.ui.smapi

import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stardewhub.app.core.apk.ApkCompatReport
import com.stardewhub.app.core.apk.ApkInstallerHelper
import com.stardewhub.app.core.preferences.AppPreferences
import com.stardewhub.app.core.storage.DirectModStorageHelper
import com.stardewhub.app.core.storage.SafStorageHelper
import com.stardewhub.app.data.repository.SmapiInstallerRepository
import com.stardewhub.app.domain.model.DiscoveredGameCandidate
import com.stardewhub.app.domain.model.GameInstallStatus
import com.stardewhub.app.domain.model.GameSourceSelectionResult
import com.stardewhub.app.domain.model.PatchProgress
import com.stardewhub.app.domain.model.PatchStage
import com.stardewhub.app.receiver.ApkInstallEvent
import com.stardewhub.app.receiver.InstallEventBus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SmapiInstallerUiState(
    val gameStatus: GameInstallStatus = GameInstallStatus(isGameInstalled = false),
    val compatReport: ApkCompatReport? = null,
    val isInspectingCompat: Boolean = false,
    val isScanningGame: Boolean = false,
    val gameSelectionFeedback: String? = null,
    val gameSelectionError: Boolean = false,
    val canInstallUnknownApps: Boolean = false,
    val activeModsCount: Int = 0,
    val patchProgress: PatchProgress = PatchProgress(),
    val smapiLogText: String? = null,
    val isLoadingLog: Boolean = false
)

@HiltViewModel
class SmapiInstallerViewModel @Inject constructor(
    private val repository: SmapiInstallerRepository,
    private val apkInstallerHelper: ApkInstallerHelper,
    private val appPreferences: AppPreferences,
    private val directStorageHelper: DirectModStorageHelper,
    private val safStorageHelper: SafStorageHelper
) : ViewModel() {

    private val _uiState = MutableStateFlow(SmapiInstallerUiState())
    val uiState: StateFlow<SmapiInstallerUiState> = _uiState.asStateFlow()

    private val _confirmInstallIntent = MutableSharedFlow<Intent>(extraBufferCapacity = 4)
    val confirmInstallIntent: SharedFlow<Intent> = _confirmInstallIntent.asSharedFlow()

    private var patchJob: Job? = null
    private var scanJob: Job? = null

    init {
        refreshStatus()
        viewModelScope.launch {
            InstallEventBus.events.collect { event ->
                when (event) {
                    is ApkInstallEvent.PendingUserAction -> {
                        _confirmInstallIntent.tryEmit(event.confirmIntent)
                    }

                    is ApkInstallEvent.Success -> {
                        refreshStatus()
                        _uiState.update { state ->
                            state.copy(
                                patchProgress = state.patchProgress.copy(
                                    stage = PatchStage.COMPLETED,
                                    progressPercent = 100,
                                    currentDetail = "MiniDew installed successfully!",
                                    logs = state.patchProgress.logs + "[DONE] PackageInstaller completed (${event.packageName ?: "MiniDew"})."
                                )
                            )
                        }
                    }

                    is ApkInstallEvent.Failure -> {
                        _uiState.update { state ->
                            state.copy(
                                patchProgress = state.patchProgress.copy(
                                    stage = PatchStage.FAILED,
                                    currentDetail = "Install failed",
                                    errorMessage = event.message,
                                    logs = state.patchProgress.logs + "[INSTALL ERROR] ${event.message}"
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    fun refreshStatus(includeStorageScan: Boolean = true) {
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            _uiState.update { it.copy(isScanningGame = true) }
            val status = repository.detectGameStatus(includeStorageScan = includeStorageScan)
            val canInstall = apkInstallerHelper.canRequestPackageInstalls()
            val settings = appPreferences.getCurrentSettings()
            val activeMods = if (directStorageHelper.hasDirectAccess()) {
                directStorageHelper.scanInstalledMods(settings.directModsRelativePath).count { it.isEnabled }
            } else {
                0
            }

            _uiState.update { state ->
                state.copy(
                    gameStatus = status,
                    isScanningGame = false,
                    canInstallUnknownApps = canInstall,
                    activeModsCount = activeMods
                )
            }

            val cand = status.selectedCandidate
            if (cand != null) {
                _uiState.update { it.copy(isInspectingCompat = true) }
                val report = repository.inspectGameCompatibility(cand)
                _uiState.update { it.copy(compatReport = report, isInspectingCompat = false) }
            } else {
                _uiState.update { it.copy(compatReport = null, isInspectingCompat = false) }
            }
        }
    }

    fun scanStorageForGame() {
        _uiState.update { it.copy(gameSelectionFeedback = null, gameSelectionError = false) }
        refreshStatus(includeStorageScan = true)
    }

    fun onGameFilePicked(uri: Uri) {
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isScanningGame = true,
                    gameSelectionFeedback = null,
                    gameSelectionError = false
                )
            }
            when (val result = repository.registerCustomGameUri(uri)) {
                is GameSourceSelectionResult.Success -> {
                    val status = repository.detectGameStatus(includeStorageScan = true)
                    _uiState.update { state ->
                        state.copy(
                            gameStatus = status,
                            isScanningGame = false,
                            gameSelectionFeedback = "Verified ${result.candidate.displayName} (v${result.candidate.versionName ?: "unknown"})",
                            gameSelectionError = false
                        )
                    }
                    status.selectedCandidate?.let { cand ->
                        _uiState.update { it.copy(isInspectingCompat = true) }
                        val report = repository.inspectGameCompatibility(cand)
                        _uiState.update { it.copy(compatReport = report, isInspectingCompat = false) }
                    }
                }

                is GameSourceSelectionResult.InvalidFile -> {
                    _uiState.update {
                        it.copy(
                            isScanningGame = false,
                            gameSelectionFeedback = result.reason,
                            gameSelectionError = true
                        )
                    }
                }
            }
        }
    }

    fun selectGameCandidate(candidate: DiscoveredGameCandidate) {
        viewModelScope.launch {
            repository.selectGameCandidate(candidate)
            _uiState.update { it.copy(gameSelectionFeedback = null, gameSelectionError = false) }
            refreshStatus(includeStorageScan = true)
        }
    }

    fun clearCustomGameSource() {
        viewModelScope.launch {
            repository.clearCustomGameSource()
            _uiState.update { it.copy(gameSelectionFeedback = null, gameSelectionError = false) }
            refreshStatus(includeStorageScan = true)
        }
    }

    fun buildOpenGameFileIntent(): Intent = repository.buildOpenGameFileIntent()

    fun startBuildAndInstallMiniDew(isRepair: Boolean = false) {
        val canInstall = apkInstallerHelper.canRequestPackageInstalls()
        if (!canInstall) {
            _uiState.update {
                it.copy(
                    canInstallUnknownApps = false,
                    patchProgress = it.patchProgress.copy(
                        stage = PatchStage.FAILED,
                        errorMessage = "Please enable \"Install unknown apps\" permission for DewM first."
                    )
                )
            }
            return
        }
        _uiState.update { it.copy(canInstallUnknownApps = true) }

        patchJob?.cancel()
        patchJob = viewModelScope.launch {
            repository.buildAndInstallMiniDewApk(cleanWorkspaceFirst = isRepair)
                .collect { progress ->
                    _uiState.update { it.copy(patchProgress = progress) }
                }
        }
    }

    fun installLocalMiniDewApk(uri: Uri) {
        val canInstall = apkInstallerHelper.canRequestPackageInstalls()
        if (!canInstall) {
            _uiState.update {
                it.copy(
                    canInstallUnknownApps = false,
                    patchProgress = it.patchProgress.copy(
                        stage = PatchStage.FAILED,
                        errorMessage = "Please enable \"Install unknown apps\" permission for DewM first."
                    )
                )
            }
            return
        }
        patchJob?.cancel()
        patchJob = viewModelScope.launch {
            repository.installLocalMiniDewApk(uri).collect { progress ->
                _uiState.update { it.copy(patchProgress = progress) }
            }
        }
    }

    fun resetPatchProgress() {
        patchJob?.cancel()
        _uiState.update { it.copy(patchProgress = PatchProgress()) }
    }

    fun loadSmapiLogFromSaf() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingLog = true) }
            val directLog = directStorageHelper.readSmapiLogFromSharedStorage()
            val text = directLog ?: run {
                val uri = appPreferences.getCurrentSettings().modsTreeUri
                if (!uri.isNullOrBlank()) safStorageHelper.readSmapiLogFromTree(uri) else null
            }
            _uiState.update { it.copy(isLoadingLog = false, smapiLogText = text) }
        }
    }

    fun loadSmapiLogFromUri(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingLog = true) }
            val text = safStorageHelper.readTextFromUri(uri)
            _uiState.update { it.copy(isLoadingLog = false, smapiLogText = text) }
        }
    }

    fun buildPlayStoreIntent(): Intent = apkInstallerHelper.buildPlayStoreIntent()

    fun buildUnknownSourcesIntent(): Intent = apkInstallerHelper.buildUnknownSourcesSettingsIntent()

    fun buildUninstallMiniDewIntent(): Intent? {
        val pkg = _uiState.value.gameStatus.smapiPackageName ?: return null
        return apkInstallerHelper.buildUninstallIntent(pkg)
    }

    fun buildLaunchMiniDewIntent(): Intent? {
        val pkg = _uiState.value.gameStatus.smapiPackageName ?: return null
        return apkInstallerHelper.buildLaunchAppIntent(pkg)
    }
}
