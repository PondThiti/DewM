package com.stardewhub.app.ui.settings

import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stardewhub.app.core.common.AppConstants
import com.stardewhub.app.core.preferences.AppLanguage
import com.stardewhub.app.core.preferences.AppPreferences
import com.stardewhub.app.core.preferences.AppThemeMode
import com.stardewhub.app.core.preferences.ModStorageMode
import com.stardewhub.app.core.preferences.UserSettings
import com.stardewhub.app.core.storage.DirectModStorageHelper
import com.stardewhub.app.data.repository.ModStoreRepository
import com.stardewhub.app.data.repository.SmapiInstallerRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val settings: UserSettings = UserSettings(),
    val smapiRepoDraft: String = AppConstants.DEFAULT_SMAPI_GITHUB_REPO,
    val activeModsFullPath: String = "/storage/emulated/0/${AppConstants.DEFAULT_MODS_RELATIVE_PATH}",
    val feedbackMessage: String? = null
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val appPreferences: AppPreferences,
    private val directStorageHelper: DirectModStorageHelper,
    private val modStoreRepository: ModStoreRepository,
    private val smapiInstallerRepository: SmapiInstallerRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    private var draftsInitialized = false

    init {
        viewModelScope.launch {
            appPreferences.settingsFlow.collect { loaded ->
                val activePath = when (loaded.modStorageMode) {
                    ModStorageMode.DIRECT_SHARED ->
                        directStorageHelper.resolveModsDir(loaded.directModsRelativePath).absolutePath
                    ModStorageMode.CUSTOM_SAF ->
                        loaded.modsTreeUri ?: "SAF (Not selected)"
                }
                _uiState.update { current ->
                    val shouldPopulate = !draftsInitialized
                    draftsInitialized = true
                    current.copy(
                        settings = loaded,
                        smapiRepoDraft = if (shouldPopulate) loaded.smapiRepoUrl else current.smapiRepoDraft,
                        activeModsFullPath = activePath
                    )
                }
            }
        }
    }

    fun setTheme(mode: AppThemeMode) {
        viewModelScope.launch { appPreferences.setThemeMode(mode) }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch { appPreferences.setLanguage(language) }
    }

    fun selectDirectModsFolder(relativePath: String) {
        viewModelScope.launch {
            appPreferences.setDirectModsRelativePath(relativePath)
            appPreferences.setModStorageMode(ModStorageMode.DIRECT_SHARED)
            if (directStorageHelper.hasDirectAccess()) {
                directStorageHelper.ensureDewMDirectories(relativePath)
            }
            _uiState.update {
                it.copy(feedbackMessage = "Mods folder switched to /storage/emulated/0/$relativePath")
            }
        }
    }

    fun clearBrowserSession() {
        runCatching {
            val cm = CookieManager.getInstance()
            cm.removeAllCookies(null)
            cm.flush()
            WebStorage.getInstance().deleteAllData()
        }
        _uiState.update {
            it.copy(feedbackMessage = "Cleared Mod Browser cookies & login session.")
        }
    }

    fun onSmapiRepoChanged(value: String) {
        _uiState.update { it.copy(smapiRepoDraft = value) }
    }

    fun saveSmapiRepoUrl() {
        viewModelScope.launch {
            appPreferences.setSmapiRepoUrl(_uiState.value.smapiRepoDraft)
            _uiState.update { it.copy(feedbackMessage = "SMAPI GitHub repository URL saved.") }
        }
    }

    fun clearStoreCache() {
        viewModelScope.launch {
            modStoreRepository.clearCache()
            smapiInstallerRepository.clearPatchCache()
            _uiState.update { it.copy(feedbackMessage = "Cleared DewM download & patch caches.") }
        }
    }

    fun replayOnboarding() {
        viewModelScope.launch {
            appPreferences.setOnboardingCompleted(false)
        }
    }

    fun clearFeedback() {
        _uiState.update { it.copy(feedbackMessage = null) }
    }
}
