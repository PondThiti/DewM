package com.stardewhub.app.ui.smapi

import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stardewhub.app.core.apk.ApkInstallerHelper
import com.stardewhub.app.core.common.AppConstants
import com.stardewhub.app.core.preferences.AppPreferences
import com.stardewhub.app.core.storage.DirectModStorageHelper
import com.stardewhub.app.core.storage.SafStorageHelper
import com.stardewhub.app.data.repository.SmapiInstallerRepository
import com.stardewhub.app.domain.model.DiscoveredGameCandidate
import com.stardewhub.app.domain.model.GameInstallStatus
import com.stardewhub.app.domain.model.GameSourceSelectionResult
import com.stardewhub.app.domain.model.PatchProgress
import com.stardewhub.app.domain.model.PatchStage
import com.stardewhub.app.domain.model.SmapiReleaseInfo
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
    val isScanningGame: Boolean = false,
    val gameSelectionFeedback: String? = null,
    val gameSelectionError: Boolean = false,
    val canInstallUnknownApps: Boolean = false,
    val repoUrl: String = AppConstants.DEFAULT_SMAPI_GITHUB_REPO,
    val isLoadingRelease: Boolean = false,
    val latestRelease: SmapiReleaseInfo? = null,
    val releaseError: String? = null,
    val versionMismatchWarning: Boolean = false,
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
    private var repoInitialized = false

    init {
        refreshStatus()
        viewModelScope.launch {
            appPreferences.settingsFlow.collect { settings ->
                if (!repoInitialized) {
                    repoInitialized = true
                    _uiState.update { it.copy(repoUrl = settings.smapiRepoUrl) }
                }
            }
        }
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
                                    currentDetail = "SMAPI installed successfully!",
                                    logs = state.patchProgress.logs + "[DONE] PackageInstaller completed (${event.packageName ?: "SMAPI"})."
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
            _uiState.update { state ->
                val mismatch = computeVersionMismatch(status.gameVersionName, state.latestRelease?.tagName)
                state.copy(
                    gameStatus = status,
                    isScanningGame = false,
                    canInstallUnknownApps = canInstall,
                    versionMismatchWarning = mismatch
                )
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
                        val mismatch = computeVersionMismatch(status.gameVersionName, state.latestRelease?.tagName)
                        state.copy(
                            gameStatus = status,
                            isScanningGame = false,
                            versionMismatchWarning = mismatch,
                            gameSelectionFeedback = "Verified ${result.candidate.displayName} (v${result.candidate.versionName ?: "unknown"})",
                            gameSelectionError = false
                        )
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

    fun updateRepoUrl(newUrl: String) {
        _uiState.update { it.copy(repoUrl = newUrl) }
    }

    fun saveAndFetchLatestRelease() {
        val targetRepo = _uiState.value.repoUrl.trim()
        viewModelScope.launch {
            appPreferences.setSmapiRepoUrl(targetRepo)
            _uiState.update { it.copy(isLoadingRelease = true, releaseError = null) }
            repository.fetchLatestSmapiRelease(targetRepo)
                .onSuccess { release ->
                    _uiState.update { state ->
                        state.copy(
                            isLoadingRelease = false,
                            latestRelease = release,
                            versionMismatchWarning = computeVersionMismatch(
                                state.gameStatus.gameVersionName,
                                release.tagName
                            )
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLoadingRelease = false,
                            releaseError = err.message ?: "Failed to fetch GitHub release."
                        )
                    }
                }
        }
    }

    fun startPatchAndInstall(isRepair: Boolean = false) {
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
            var release = _uiState.value.latestRelease
            if (release == null) {
                _uiState.update { it.copy(isLoadingRelease = true, releaseError = null) }
                val fetched = repository.fetchLatestSmapiRelease(_uiState.value.repoUrl)
                release = fetched.getOrNull()
                if (release == null) {
                    val err = fetched.exceptionOrNull()?.message ?: "Could not fetch SMAPI release."
                    _uiState.update {
                        it.copy(
                            isLoadingRelease = false,
                            releaseError = err,
                            patchProgress = PatchProgress(
                                stage = PatchStage.FAILED,
                                errorMessage = err
                            )
                        )
                    }
                    return@launch
                }
                _uiState.update { it.copy(isLoadingRelease = false, latestRelease = release) }
            }

            repository.startPatchAndInstall(release, cleanWorkspaceFirst = isRepair)
                .collect { progress ->
                    _uiState.update { it.copy(patchProgress = progress) }
                }
        }
    }

    fun installLocalSmapiApk(uri: Uri) {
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
            repository.installLocalSmapiApk(uri).collect { progress ->
                _uiState.update { it.copy(patchProgress = progress) }
            }
        }
    }

    fun selectPresetRepo(url: String) {
        _uiState.update { it.copy(repoUrl = url) }
        saveAndFetchLatestRelease()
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

    fun buildUninstallSmapiIntent(): Intent? {
        val pkg = _uiState.value.gameStatus.smapiPackageName ?: return null
        return apkInstallerHelper.buildUninstallIntent(pkg)
    }

    fun buildLaunchSmapiIntent(): Intent? {
        val pkg = _uiState.value.gameStatus.smapiPackageName ?: return null
        return apkInstallerHelper.buildLaunchAppIntent(pkg)
    }

    private fun computeVersionMismatch(gameVersion: String?, releaseTag: String?): Boolean {
        if (gameVersion.isNullOrBlank() || releaseTag.isNullOrBlank()) return false
        val isGame16 = gameVersion.startsWith("1.6")
        val isGame15 = gameVersion.startsWith("1.5")
        val isSmapi4 = releaseTag.contains("4.")
        val isSmapi3 = releaseTag.contains("3.")
        return (isGame16 && isSmapi3) || (isGame15 && isSmapi4)
    }
}
