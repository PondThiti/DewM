package com.stardewhub.app.ui.setup

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stardewhub.app.core.apk.ApkInstallerHelper
import com.stardewhub.app.core.apk.GameDetector
import com.stardewhub.app.core.preferences.AppPreferences
import com.stardewhub.app.core.storage.SafStorageHelper
import com.stardewhub.app.core.storage.ShizukuHelper
import com.stardewhub.app.core.storage.StoragePermissionManager
import com.stardewhub.app.domain.model.DeviceDiagnostics
import com.stardewhub.app.domain.model.GameSourceSelectionResult
import com.stardewhub.app.domain.model.PermissionChecklistState
import com.stardewhub.app.domain.usecase.CheckDeviceCompatibilityUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku
import javax.inject.Inject

data class GameSetupUiState(
    val permissions: PermissionChecklistState = PermissionChecklistState(
        safModsGranted = false,
        safModsUriDisplay = null,
        installUnknownAppsGranted = false,
        notificationsGranted = true,
        shizukuInstalled = false,
        shizukuRunning = false,
        shizukuGranted = false
    ),
    val diagnostics: DeviceDiagnostics? = null,
    val isScanningGame: Boolean = false,
    val gameLocatorFeedback: String? = null,
    val gameLocatorError: Boolean = false
)

@HiltViewModel
class GameSetupViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appPreferences: AppPreferences,
    private val safStorageHelper: SafStorageHelper,
    private val apkInstallerHelper: ApkInstallerHelper,
    private val shizukuHelper: ShizukuHelper,
    private val gameDetector: GameDetector,
    private val checkDeviceCompatibility: CheckDeviceCompatibilityUseCase
) : ViewModel() {

    private val _uiState = MutableStateFlow(GameSetupUiState())
    val uiState: StateFlow<GameSetupUiState> = _uiState.asStateFlow()

    private val shizukuListener = Shizuku.OnRequestPermissionResultListener { _, _ ->
        refreshAll()
    }

    init {
        shizukuHelper.addPermissionListener(shizukuListener)
        refreshAll()
    }

    override fun onCleared() {
        shizukuHelper.removePermissionListener(shizukuListener)
        super.onCleared()
    }

    fun refreshAll() {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanningGame = true) }
            val settings = appPreferences.getCurrentSettings()
            val allFilesGranted = StoragePermissionManager.hasAllFilesAccess(context)
            val safGranted = safStorageHelper.hasPersistedPermission(settings.modsTreeUri)
            val installGranted = apkInstallerHelper.canRequestPackageInstalls()
            val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
            val shizukuStatus = shizukuHelper.getStatus()
            val diagnostics = checkDeviceCompatibility()

            _uiState.update { prev ->
                prev.copy(
                    permissions = PermissionChecklistState(
                        allFilesAccessGranted = allFilesGranted,
                        safModsGranted = safGranted,
                        safModsUriDisplay = settings.modsTreeUri,
                        installUnknownAppsGranted = installGranted,
                        notificationsGranted = notifGranted,
                        shizukuInstalled = shizukuStatus.isInstalled,
                        shizukuRunning = shizukuStatus.isBinderRunning,
                        shizukuGranted = shizukuStatus.isPermissionGranted
                    ),
                    diagnostics = diagnostics,
                    isScanningGame = false
                )
            }
        }
    }

    fun buildOpenModsTreeIntent(): Intent = safStorageHelper.buildOpenModsTreeIntent()

    fun buildOpenGameFileIntent(): Intent = gameDetector.buildOpenGameFileIntent()

    fun buildUnknownSourcesIntent(): Intent = apkInstallerHelper.buildUnknownSourcesSettingsIntent()

    fun onGameFileSelected(uri: Uri) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(isScanningGame = true, gameLocatorFeedback = null, gameLocatorError = false)
            }
            when (val result = gameDetector.registerCustomGameUri(uri)) {
                is GameSourceSelectionResult.Success -> {
                    _uiState.update {
                        it.copy(
                            gameLocatorFeedback = "Verified ${result.candidate.displayName} (v${result.candidate.versionName ?: "unknown"})",
                            gameLocatorError = false
                        )
                    }
                    refreshAll()
                }

                is GameSourceSelectionResult.InvalidFile -> {
                    _uiState.update {
                        it.copy(
                            isScanningGame = false,
                            gameLocatorFeedback = result.reason,
                            gameLocatorError = true
                        )
                    }
                }
            }
        }
    }

    fun onModsFolderGranted(uri: Uri) {
        viewModelScope.launch {
            safStorageHelper.persistTreePermission(uri)
            appPreferences.setModsTreeUri(uri.toString())
            refreshAll()
        }
    }

    fun requestShizukuPermission() {
        shizukuHelper.requestPermission()
        refreshAll()
    }
}
