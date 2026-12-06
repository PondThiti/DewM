package com.stardewhub.app.ui.manager

import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stardewhub.app.core.common.AppConstants
import com.stardewhub.app.core.preferences.AppPreferences
import com.stardewhub.app.core.preferences.ModStorageMode
import com.stardewhub.app.core.storage.DirectModStorageHelper
import com.stardewhub.app.core.storage.SafStorageHelper
import com.stardewhub.app.core.storage.ShizukuHelper
import com.stardewhub.app.data.repository.ModManagerRepository
import com.stardewhub.app.data.repository.ThaiModPackStatus
import com.stardewhub.app.domain.model.InstalledMod
import com.stardewhub.app.domain.model.ModProfile
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ModManagerUiState(
    val storageMode: ModStorageMode = ModStorageMode.DIRECT_SHARED,
    val directRelativePath: String = AppConstants.DEFAULT_MODS_RELATIVE_PATH,
    val activeModsPath: String = "/storage/emulated/0/${AppConstants.DEFAULT_MODS_RELATIVE_PATH}",
    val hasModsPermission: Boolean = false,
    val hasDirectPermission: Boolean = false,
    val hasSafModsPermission: Boolean = false,
    val hasSavesPermission: Boolean = false,
    val shizukuReady: Boolean = false,
    val isLoading: Boolean = false,
    val isCheckingUpdates: Boolean = false,
    val isInstallingThaiPack: Boolean = false,
    val thaiPackStatus: ThaiModPackStatus = ThaiModPackStatus(),
    val searchQuery: String = "",
    val mods: List<InstalledMod> = emptyList(),
    val profiles: List<ModProfile> = emptyList(),
    val statusMessage: String? = null
) {
    val filteredMods: List<InstalledMod>
        get() {
            if (searchQuery.isBlank()) return mods
            val q = searchQuery.trim()
            return mods.filter {
                it.name.contains(q, ignoreCase = true) ||
                    it.author.contains(q, ignoreCase = true) ||
                    it.uniqueId.contains(q, ignoreCase = true)
            }
        }

    val enabledCount: Int get() = mods.count { it.isEnabled }
}

@HiltViewModel
class ModManagerViewModel @Inject constructor(
    private val repository: ModManagerRepository,
    private val directStorageHelper: DirectModStorageHelper,
    private val safStorageHelper: SafStorageHelper,
    private val shizukuHelper: ShizukuHelper,
    private val appPreferences: AppPreferences
) : ViewModel() {

    private val _uiState = MutableStateFlow(ModManagerUiState())
    val uiState: StateFlow<ModManagerUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            repository.observeProfiles().collect { profiles ->
                _uiState.update { it.copy(profiles = profiles) }
            }
        }
        viewModelScope.launch {
            appPreferences.settingsFlow.collect {
                refreshPermissionsAndMods()
            }
        }
    }

    fun refreshPermissionsAndMods() {
        viewModelScope.launch {
            val settings = appPreferences.getCurrentSettings()
            val storageInfo = repository.getActiveStorageInfo()
            val savesOk = safStorageHelper.hasPersistedPermission(settings.savesTreeUri) || storageInfo.hasDirectPermission
            val shizuku = shizukuHelper.getStatus().isPermissionGranted
            _uiState.update {
                it.copy(
                    storageMode = storageInfo.mode,
                    directRelativePath = settings.directModsRelativePath,
                    activeModsPath = storageInfo.displayPath,
                    hasModsPermission = storageInfo.isReady,
                    hasDirectPermission = storageInfo.hasDirectPermission,
                    hasSafModsPermission = storageInfo.hasSafPermission,
                    hasSavesPermission = savesOk,
                    shizukuReady = shizuku
                )
            }
            if (storageInfo.isReady) {
                refreshMods()
            } else {
                _uiState.update { it.copy(mods = emptyList(), thaiPackStatus = ThaiModPackStatus()) }
            }
        }
    }

    fun switchToDirectSharedFolder(relativePath: String = AppConstants.DEFAULT_MODS_RELATIVE_PATH) {
        viewModelScope.launch {
            appPreferences.setDirectModsRelativePath(relativePath)
            appPreferences.setModStorageMode(ModStorageMode.DIRECT_SHARED)
            if (directStorageHelper.hasDirectAccess()) {
                directStorageHelper.ensureDewMDirectories(relativePath)
            }
            refreshPermissionsAndMods()
        }
    }

    fun buildOpenModsTreeIntent(): Intent = safStorageHelper.buildOpenModsTreeIntent()

    fun buildOpenSavesTreeIntent(): Intent = safStorageHelper.buildOpenSavesTreeIntent()

    fun onModsFolderSelected(uri: Uri) {
        viewModelScope.launch {
            safStorageHelper.persistTreePermission(uri)
            appPreferences.setModsTreeUri(uri.toString())
            appPreferences.setModStorageMode(ModStorageMode.CUSTOM_SAF)
            refreshPermissionsAndMods()
        }
    }

    fun onSyncTargetFolderSelected(uri: Uri) {
        viewModelScope.launch {
            safStorageHelper.persistTreePermission(uri)
            appPreferences.setModsTreeUri(uri.toString())
            _uiState.update { it.copy(isLoading = true) }
            repository.syncDirectModsToSaf(uri.toString())
                .onSuccess { count ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = "Synced $count enabled mod file(s) to selected SMAPI folder."
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = "Sync failed: ${err.message}"
                        )
                    }
                }
        }
    }

    fun onSavesFolderSelected(uri: Uri) {
        viewModelScope.launch {
            safStorageHelper.persistTreePermission(uri)
            appPreferences.setSavesTreeUri(uri.toString())
            _uiState.update {
                it.copy(
                    hasSavesPermission = true,
                    statusMessage = "Saves folder linked successfully."
                )
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun refreshMods() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val result = repository.loadInstalledModsWithCleanup()
            val thaiStatus = repository.inspectThaiModPackStatus(result.mods)
            val cleanupNote = if (result.cleanedInvalidFolders.isNotEmpty()) {
                "Auto-removed invalid non-mod folder(s) from Mods: ${result.cleanedInvalidFolders.joinToString(", ")}"
            } else {
                null
            }
            _uiState.update { current ->
                current.copy(
                    isLoading = false,
                    mods = result.mods,
                    thaiPackStatus = thaiStatus,
                    statusMessage = cleanupNote ?: current.statusMessage
                )
            }
        }
    }

    fun installBundledThaiModPack() {
        if (_uiState.value.isInstallingThaiPack) return
        viewModelScope.launch {
            _uiState.update { it.copy(isInstallingThaiPack = true, statusMessage = null) }
            repository.installBundledThaiModPack()
                .onSuccess { summary ->
                    val loaded = repository.loadInstalledMods()
                    val thaiStatus = repository.inspectThaiModPackStatus(loaded)
                    _uiState.update {
                        it.copy(
                            isInstallingThaiPack = false,
                            mods = loaded,
                            thaiPackStatus = thaiStatus,
                            statusMessage = "Installed Thai Mod Pack (${summary.installedModCount} mods, ${summary.extractedFiles} files) into ${summary.targetDisplayPath}. In game: tap Language icon → ภาษาไทย!"
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isInstallingThaiPack = false,
                            statusMessage = "Thai Mod Pack install failed: ${err.message}"
                        )
                    }
                }
        }
    }

    fun enableAllThaiMods() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val changed = repository.enableAllInstalledThaiMods()
            val loaded = repository.loadInstalledMods()
            val thaiStatus = repository.inspectThaiModPackStatus(loaded)
            _uiState.update {
                it.copy(
                    isLoading = false,
                    mods = loaded,
                    thaiPackStatus = thaiStatus,
                    statusMessage = "Enabled $changed Thai mod(s)!"
                )
            }
        }
    }

    fun toggleMod(mod: InstalledMod, enable: Boolean) {
        viewModelScope.launch {
            val ok = repository.toggleModEnabled(mod, enable)
            if (!ok) {
                _uiState.update {
                    it.copy(statusMessage = "Could not rename folder for ${mod.name}. Check folder permission.")
                }
            }
            refreshMods()
        }
    }

    fun deleteMod(mod: InstalledMod) {
        viewModelScope.launch {
            val ok = repository.deleteMod(mod)
            _uiState.update {
                it.copy(
                    statusMessage = if (ok) "Deleted ${mod.name}." else "Failed to delete ${mod.name}."
                )
            }
            refreshMods()
        }
    }

    fun importZip(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            repository.importModZip(uri)
                .onSuccess { result ->
                    _uiState.update {
                        it.copy(
                            statusMessage = "Imported ${result.extractedFiles} file(s) into ${_uiState.value.activeModsPath}."
                        )
                    }
                    refreshMods()
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = "Import failed: ${err.message}"
                        )
                    }
                }
        }
    }

    fun checkUpdates() {
        val currentMods = _uiState.value.mods
        if (currentMods.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isCheckingUpdates = true) }
            repository.checkUpdatesForMods(currentMods)
                .onSuccess { updatesMap ->
                    val updatedList = _uiState.value.mods.map { mod ->
                        mod.copy(availableUpdate = updatesMap[mod.uniqueId.lowercase()])
                    }
                    _uiState.update {
                        it.copy(
                            isCheckingUpdates = false,
                            mods = updatedList,
                            statusMessage = if (updatesMap.isEmpty()) {
                                "All mods with UpdateKeys are up to date!"
                            } else {
                                "${updatesMap.size} mod update(s) available."
                            }
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isCheckingUpdates = false,
                            statusMessage = "SMAPI update check failed: ${err.message}"
                        )
                    }
                }
        }
    }

    fun saveProfile(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            repository.saveProfile(name, _uiState.value.mods)
            _uiState.update { it.copy(statusMessage = "Saved profile \"$name\".") }
        }
    }

    fun applyProfile(profile: ModProfile) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val changed = repository.applyProfile(profile)
            _uiState.update {
                it.copy(statusMessage = "Applied profile \"${profile.name}\" ($changed mod(s) toggled).")
            }
            refreshMods()
        }
    }

    fun deleteProfile(profile: ModProfile) {
        viewModelScope.launch {
            repository.deleteProfile(profile.id)
        }
    }

    fun backupMods(targetUri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            repository.backupModsToZip(targetUri)
                .onSuccess { count ->
                    _uiState.update {
                        it.copy(isLoading = false, statusMessage = "Backed up $count file(s) from Mods.")
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(isLoading = false, statusMessage = "Mods backup failed: ${err.message}")
                    }
                }
        }
    }

    fun exportEnabledPackForSmapi(targetUri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            repository.exportEnabledModsPackToZip(targetUri)
                .onSuccess { count ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = "Exported $count enabled mod file(s) into a SMAPI-ready ZIP pack."
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(isLoading = false, statusMessage = "Export failed: ${err.message}")
                    }
                }
        }
    }

    fun restoreMods(sourceUri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            repository.restoreModsFromZip(sourceUri)
                .onSuccess { result ->
                    _uiState.update {
                        it.copy(statusMessage = "Restored ${result.extractedFiles} file(s) to Mods.")
                    }
                    refreshMods()
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(isLoading = false, statusMessage = "Mods restore failed: ${err.message}")
                    }
                }
        }
    }

    fun backupSaves(targetUri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            repository.backupSavesToZip(targetUri)
                .onSuccess { count ->
                    _uiState.update {
                        it.copy(isLoading = false, statusMessage = "Backed up $count save file(s).")
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(isLoading = false, statusMessage = "Saves backup failed: ${err.message}")
                    }
                }
        }
    }

    fun restoreSaves(sourceUri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            repository.restoreSavesFromZip(sourceUri)
                .onSuccess { result ->
                    _uiState.update {
                        it.copy(isLoading = false, statusMessage = "Restored ${result.extractedFiles} save file(s).")
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(isLoading = false, statusMessage = "Saves restore failed: ${err.message}")
                    }
                }
        }
    }
}
