package com.stardewhub.app.ui.smapi

import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stardewhub.app.core.apk.ApkCompatReport
import com.stardewhub.app.core.apk.ApkInstallerHelper
import com.stardewhub.app.core.common.AppConstants
import com.stardewhub.app.core.preferences.AppPreferences
import com.stardewhub.app.core.storage.DirectModStorageHelper
import com.stardewhub.app.core.storage.SafStorageHelper
import com.stardewhub.app.data.repository.ModManagerRepository
import com.stardewhub.app.data.repository.SmapiInstallerRepository
import com.stardewhub.app.data.repository.ThaiModPackStatus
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
    val compatReport: ApkCompatReport? = null,
    val isInspectingCompat: Boolean = false,
    val isScanningGame: Boolean = false,
    val gameSelectionFeedback: String? = null,
    val gameSelectionError: Boolean = false,
    val canInstallUnknownApps: Boolean = false,
    val activeModsCount: Int = 0,
    val hasModsStorageAccess: Boolean = false,
    val thaiPackStatus: ThaiModPackStatus = ThaiModPackStatus(),
    val isInstallingThaiPack: Boolean = false,
    val thaiPackFeedback: String? = null,
    val thaiPackError: Boolean = false,
    val smapiReleases: List<SmapiReleaseInfo> = emptyList(),
    val selectedSmapiRelease: SmapiReleaseInfo? = null,
    val isLoadingReleases: Boolean = false,
    val releasesError: String? = null,
    val stagedSmapiZipPaths: List<String> = emptyList(),
    val patchProgress: PatchProgress = PatchProgress(),
    val smapiLogText: String? = null,
    val isLoadingLog: Boolean = false
)

@HiltViewModel
class SmapiInstallerViewModel @Inject constructor(
    private val repository: SmapiInstallerRepository,
    private val modManagerRepository: ModManagerRepository,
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
    private var releaseJob: Job? = null

    init {
        refreshStatus()
        fetchSmapiApiReleases()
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
            val storageInfo = modManagerRepository.getActiveStorageInfo()
            val installedMods = if (storageInfo.isReady) {
                modManagerRepository.loadInstalledMods()
            } else {
                emptyList()
            }
            val activeMods = installedMods.count { it.isEnabled }
            val thaiStatus = modManagerRepository.inspectThaiModPackStatus(installedMods)
            val stagedZips = directStorageHelper.listStagedSmapiZips().map { it.absolutePath }

            _uiState.update { state ->
                state.copy(
                    gameStatus = status,
                    isScanningGame = false,
                    canInstallUnknownApps = canInstall,
                    activeModsCount = activeMods,
                    hasModsStorageAccess = storageInfo.isReady,
                    thaiPackStatus = thaiStatus,
                    stagedSmapiZipPaths = stagedZips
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

    fun fetchSmapiApiReleases() {
        releaseJob?.cancel()
        releaseJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingReleases = true, releasesError = null) }
            val result = repository.fetchSmapiApiReleases()
            result.fold(
                onSuccess = { list ->
                    val defaultSelected = list.firstOrNull { !it.primaryAssetUrl.isNullOrBlank() }
                        ?: list.firstOrNull()
                    _uiState.update { state ->
                        state.copy(
                            smapiReleases = list,
                            selectedSmapiRelease = state.selectedSmapiRelease?.let { prev ->
                                list.firstOrNull { it.tagName == prev.tagName }
                            } ?: defaultSelected,
                            isLoadingReleases = false,
                            releasesError = null
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isLoadingReleases = false,
                            releasesError = err.message ?: "Failed to load SMAPI API releases from GitHub."
                        )
                    }
                }
            )
        }
    }

    fun selectSmapiRelease(release: SmapiReleaseInfo) {
        _uiState.update { it.copy(selectedSmapiRelease = release) }
    }

    fun installBundledThaiModPack() {
        if (_uiState.value.isInstallingThaiPack) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isInstallingThaiPack = true,
                    thaiPackFeedback = null,
                    thaiPackError = false
                )
            }
            modManagerRepository.installBundledThaiModPack()
                .onSuccess { summary ->
                    val mods = modManagerRepository.loadInstalledMods()
                    val thaiStatus = modManagerRepository.inspectThaiModPackStatus(mods)
                    _uiState.update {
                        it.copy(
                            isInstallingThaiPack = false,
                            activeModsCount = mods.count { m -> m.isEnabled },
                            thaiPackStatus = thaiStatus,
                            thaiPackFeedback = "Installed ${summary.installedModCount} Thai mods (${summary.extractedFiles} files) into ${summary.targetDisplayPath}. In game: Language icon → ภาษาไทย",
                            thaiPackError = false
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isInstallingThaiPack = false,
                            thaiPackFeedback = err.message ?: "Failed to install Thai Mod Pack.",
                            thaiPackError = true
                        )
                    }
                }
        }
    }

    fun enableAllThaiMods() {
        viewModelScope.launch {
            _uiState.update { it.copy(isInstallingThaiPack = true) }
            val changed = modManagerRepository.enableAllInstalledThaiMods()
            val mods = modManagerRepository.loadInstalledMods()
            val thaiStatus = modManagerRepository.inspectThaiModPackStatus(mods)
            _uiState.update {
                it.copy(
                    isInstallingThaiPack = false,
                    activeModsCount = mods.count { m -> m.isEnabled },
                    thaiPackStatus = thaiStatus,
                    thaiPackFeedback = "Enabled $changed Thai mod(s)!",
                    thaiPackError = false
                )
            }
        }
    }

    fun installBundledSmapiAndSendToMiniDew() {
        patchJob?.cancel()
        patchJob = viewModelScope.launch {
            repository.installBundledSmapiZip().collect { progress ->
                _uiState.update { it.copy(patchProgress = progress) }
                if (progress.stage == PatchStage.COMPLETED && !progress.outputApkPath.isNullOrBlank()) {
                    val stagedZips = directStorageHelper.listStagedSmapiZips().map { it.absolutePath }
                    _uiState.update { it.copy(stagedSmapiZipPaths = stagedZips) }
                    buildSendSmapiZipToMiniDewIntent(progress.outputApkPath)?.let { intent ->
                        _confirmInstallIntent.tryEmit(intent)
                    }
                }
            }
        }
    }

    fun downloadSmapiApiAndSendToMiniDew() {
        val release = _uiState.value.selectedSmapiRelease ?: return
        patchJob?.cancel()
        patchJob = viewModelScope.launch {
            repository.downloadSmapiApiZip(release).collect { progress ->
                _uiState.update { it.copy(patchProgress = progress) }
                if (progress.stage == PatchStage.COMPLETED && !progress.outputApkPath.isNullOrBlank()) {
                    val stagedZips = directStorageHelper.listStagedSmapiZips().map { it.absolutePath }
                    _uiState.update { it.copy(stagedSmapiZipPaths = stagedZips) }
                    buildSendSmapiZipToMiniDewIntent(progress.outputApkPath)?.let { intent ->
                        _confirmInstallIntent.tryEmit(intent)
                    }
                }
            }
        }
    }

    fun stageLocalSmapiZipAndSendToMiniDew(uri: Uri) {
        patchJob?.cancel()
        patchJob = viewModelScope.launch {
            repository.stageLocalSmapiZip(uri).collect { progress ->
                _uiState.update { it.copy(patchProgress = progress) }
                if (progress.stage == PatchStage.COMPLETED && !progress.outputApkPath.isNullOrBlank()) {
                    val stagedZips = directStorageHelper.listStagedSmapiZips().map { it.absolutePath }
                    _uiState.update { it.copy(stagedSmapiZipPaths = stagedZips) }
                    buildSendSmapiZipToMiniDewIntent(progress.outputApkPath)?.let { intent ->
                        _confirmInstallIntent.tryEmit(intent)
                    }
                }
            }
        }
    }

    fun buildSendSmapiZipToMiniDewIntent(zipPath: String): Intent? {
        val pkg = _uiState.value.gameStatus.smapiPackageName ?: AppConstants.MINIDEW_PACKAGE
        return apkInstallerHelper.buildSendSmapiZipIntent(pkg, java.io.File(zipPath))
    }

    fun buildOpenSmapiWebUrlIntent(url: String = AppConstants.SMAPI_API_RELEASES_URL): Intent {
        return Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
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
