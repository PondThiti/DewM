package com.stardewhub.app.data.repository

import android.net.Uri
import com.stardewhub.app.core.apk.GameDetector
import com.stardewhub.app.core.common.SemVer
import com.stardewhub.app.core.preferences.AppPreferences
import com.stardewhub.app.core.preferences.ModStorageMode
import com.stardewhub.app.core.storage.DirectModStorageHelper
import com.stardewhub.app.core.storage.SafStorageHelper
import com.stardewhub.app.core.storage.ZipExtractResult
import com.stardewhub.app.core.storage.ZipExtractor
import com.stardewhub.app.data.local.dao.ModProfileDao
import com.stardewhub.app.data.local.entity.ModProfileEntity
import com.stardewhub.app.data.remote.SmapiWebApi
import com.stardewhub.app.data.remote.dto.SmapiModCheckRequestDto
import com.stardewhub.app.data.remote.dto.SmapiModQueryDto
import com.stardewhub.app.domain.model.InstalledMod
import com.stardewhub.app.domain.model.ModProfile
import com.stardewhub.app.domain.model.ModUpdateInfo
import com.stardewhub.app.domain.usecase.AnalyzeModDependenciesUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

data class ActiveModsStorageInfo(
    val mode: ModStorageMode,
    val isReady: Boolean,
    val displayPath: String,
    val hasDirectPermission: Boolean,
    val hasSafPermission: Boolean
)

@Singleton
class ModManagerRepository @Inject constructor(
    private val directStorageHelper: DirectModStorageHelper,
    private val safStorageHelper: SafStorageHelper,
    private val zipExtractor: ZipExtractor,
    private val appPreferences: AppPreferences,
    private val modProfileDao: ModProfileDao,
    private val smapiWebApi: SmapiWebApi,
    private val gameDetector: GameDetector,
    private val analyzeDependencies: AnalyzeModDependenciesUseCase
) {
    fun observeProfiles(): Flow<List<ModProfile>> {
        return modProfileDao.observeProfiles().map { list -> list.map { it.toDomain() } }
    }

    suspend fun getActiveStorageInfo(): ActiveModsStorageInfo {
        val settings = appPreferences.getCurrentSettings()
        val hasDirect = directStorageHelper.hasDirectAccess()
        val hasSaf = safStorageHelper.hasPersistedPermission(settings.modsTreeUri)
        val directPath = directStorageHelper.resolveModsDir(settings.directModsRelativePath).absolutePath

        return when (settings.modStorageMode) {
            ModStorageMode.DIRECT_SHARED -> ActiveModsStorageInfo(
                mode = ModStorageMode.DIRECT_SHARED,
                isReady = hasDirect,
                displayPath = directPath,
                hasDirectPermission = hasDirect,
                hasSafPermission = hasSaf
            )

            ModStorageMode.CUSTOM_SAF -> ActiveModsStorageInfo(
                mode = ModStorageMode.CUSTOM_SAF,
                isReady = hasSaf,
                displayPath = settings.modsTreeUri ?: "SAF (Not selected)",
                hasDirectPermission = hasDirect,
                hasSafPermission = hasSaf
            )
        }
    }

    suspend fun loadInstalledMods(): List<InstalledMod> {
        val settings = appPreferences.getCurrentSettings()
        val rawMods = when (settings.modStorageMode) {
            ModStorageMode.DIRECT_SHARED -> {
                if (!directStorageHelper.hasDirectAccess()) return emptyList()
                directStorageHelper.ensureDewMDirectories(settings.directModsRelativePath)
                directStorageHelper.scanInstalledMods(settings.directModsRelativePath)
            }

            ModStorageMode.CUSTOM_SAF -> {
                val uri = settings.modsTreeUri ?: return emptyList()
                if (!safStorageHelper.hasPersistedPermission(uri)) return emptyList()
                safStorageHelper.scanInstalledMods(uri)
            }
        }
        return analyzeDependencies(rawMods)
    }

    suspend fun toggleModEnabled(mod: InstalledMod, enable: Boolean): Boolean {
        return if (directStorageHelper.isDirectPathUri(mod.toggleFolderUri)) {
            directStorageHelper.setModEnabled(mod.toggleFolderUri, enable)
        } else {
            safStorageHelper.setModEnabled(mod.toggleFolderUri, enable)
        }
    }

    suspend fun deleteMod(mod: InstalledMod): Boolean {
        return if (directStorageHelper.isDirectPathUri(mod.folderUri)) {
            directStorageHelper.deleteModFolder(mod.folderUri)
        } else {
            safStorageHelper.deleteModFolder(mod.folderUri)
        }
    }

    suspend fun importModZip(zipUri: Uri, fallbackName: String? = null): Result<ZipExtractResult> {
        val settings = appPreferences.getCurrentSettings()
        return runCatching {
            when (settings.modStorageMode) {
                ModStorageMode.DIRECT_SHARED -> {
                    val targetDir = directStorageHelper.ensureDewMDirectories(settings.directModsRelativePath)
                        ?: throw IllegalStateException("Please grant All Files Access for Android 11+ Mods folder first.")
                    zipExtractor.extractZipUriToDirectory(zipUri, targetDir, fallbackFolderName = fallbackName)
                }

                ModStorageMode.CUSTOM_SAF -> {
                    val modsUri = settings.modsTreeUri
                        ?: throw IllegalStateException("SAF Mods folder is not configured.")
                    zipExtractor.extractZipUriToSafTree(zipUri, modsUri)
                }
            }
        }
    }

    suspend fun checkUpdatesForMods(mods: List<InstalledMod>): Result<Map<String, ModUpdateInfo>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val queryable = mods.filter { it.updateKeys.isNotEmpty() }
                if (queryable.isEmpty()) return@runCatching emptyMap()

                val gameStatus = gameDetector.detect()
                val request = SmapiModCheckRequestDto(
                    mods = queryable.map { mod ->
                        SmapiModQueryDto(
                            id = mod.uniqueId,
                            updateKeys = mod.updateKeys,
                            installedVersion = mod.version
                        )
                    },
                    apiVersion = gameStatus.smapiVersionName ?: "4.1.10",
                    gameVersion = gameStatus.gameVersionName ?: "1.6.15",
                    platform = "Android"
                )

                val responses = smapiWebApi.checkModUpdates(request)
                val map = HashMap<String, ModUpdateInfo>()
                for (resp in responses) {
                    val suggested = resp.suggestedUpdate ?: continue
                    val installedMod = mods.firstOrNull {
                        it.uniqueId.equals(resp.id, ignoreCase = true)
                    }
                    val currentVer = SemVer.parseOrNull(installedMod?.version)
                    val newVer = SemVer.parseOrNull(suggested.version)
                    val isNewer = if (currentVer != null && newVer != null) {
                        newVer > currentVer
                    } else {
                        suggested.version.isNotBlank() && suggested.version != installedMod?.version
                    }
                    if (isNewer) {
                        map[resp.id.lowercase()] = ModUpdateInfo(
                            suggestedVersion = suggested.version,
                            updateUrl = suggested.url
                        )
                    }
                }
                map
            }
        }

    suspend fun saveProfile(name: String, mods: List<InstalledMod>): Long {
        val enabledIds = mods.filter { it.isEnabled }.map { it.uniqueId }.toSet()
        val entity = ModProfileEntity.fromDomain(
            ModProfile(
                name = name.trim(),
                enabledUniqueIds = enabledIds,
                createdAtMillis = System.currentTimeMillis()
            )
        )
        return modProfileDao.insert(entity)
    }

    suspend fun deleteProfile(profileId: Long) {
        modProfileDao.deleteById(profileId)
    }

    suspend fun applyProfile(profile: ModProfile): Int {
        val mods = loadInstalledMods()
        var changed = 0
        val targetLower = profile.enabledUniqueIds.map { it.lowercase() }.toSet()
        for (mod in mods) {
            val shouldEnable = targetLower.contains(mod.uniqueId.lowercase())
            if (mod.isEnabled != shouldEnable) {
                if (toggleModEnabled(mod, shouldEnable)) {
                    changed++
                }
            }
        }
        return changed
    }

    suspend fun backupModsToZip(targetZipUri: Uri): Result<Int> {
        val settings = appPreferences.getCurrentSettings()
        return runCatching {
            when (settings.modStorageMode) {
                ModStorageMode.DIRECT_SHARED -> {
                    val dir = directStorageHelper.ensureDewMDirectories(settings.directModsRelativePath)
                        ?: throw IllegalStateException("All Files Access is required.")
                    directStorageHelper.backupDirectoryToZipUri(dir, targetZipUri, onlyEnabledTopLevel = false)
                }

                ModStorageMode.CUSTOM_SAF -> {
                    val modsUri = settings.modsTreeUri
                        ?: throw IllegalStateException("Mods folder is not configured.")
                    safStorageHelper.backupTreeToZip(modsUri, targetZipUri)
                }
            }
        }
    }

    suspend fun exportEnabledModsPackToZip(targetZipUri: Uri): Result<Int> {
        val settings = appPreferences.getCurrentSettings()
        return runCatching {
            when (settings.modStorageMode) {
                ModStorageMode.DIRECT_SHARED -> {
                    val dir = directStorageHelper.ensureDewMDirectories(settings.directModsRelativePath)
                        ?: throw IllegalStateException("All Files Access is required.")
                    directStorageHelper.backupDirectoryToZipUri(dir, targetZipUri, onlyEnabledTopLevel = true)
                }

                ModStorageMode.CUSTOM_SAF -> {
                    val modsUri = settings.modsTreeUri
                        ?: throw IllegalStateException("Mods folder is not configured.")
                    safStorageHelper.backupTreeToZip(modsUri, targetZipUri)
                }
            }
        }
    }

    suspend fun syncDirectModsToSaf(targetTreeUri: String): Result<Int> {
        val settings = appPreferences.getCurrentSettings()
        return runCatching {
            if (!directStorageHelper.hasDirectAccess()) {
                throw IllegalStateException("All Files Access is required to read DewM/Mods.")
            }
            directStorageHelper.syncEnabledModsToSafTree(settings.directModsRelativePath, targetTreeUri)
        }
    }

    suspend fun restoreModsFromZip(sourceZipUri: Uri): Result<ZipExtractResult> {
        return importModZip(sourceZipUri)
    }

    suspend fun backupSavesToZip(targetZipUri: Uri): Result<Int> {
        val settings = appPreferences.getCurrentSettings()
        return runCatching {
            val savesUri = settings.savesTreeUri
            if (!savesUri.isNullOrBlank() && safStorageHelper.hasPersistedPermission(savesUri)) {
                safStorageHelper.backupTreeToZip(savesUri, targetZipUri)
            } else if (directStorageHelper.hasDirectAccess()) {
                directStorageHelper.ensureDewMDirectories(settings.directModsRelativePath)
                directStorageHelper.backupDirectoryToZipUri(directStorageHelper.resolveSavesDir(), targetZipUri)
            } else {
                throw IllegalStateException("Saves folder is not configured.")
            }
        }
    }

    suspend fun restoreSavesFromZip(sourceZipUri: Uri): Result<ZipExtractResult> {
        val settings = appPreferences.getCurrentSettings()
        return runCatching {
            val savesUri = settings.savesTreeUri
            if (!savesUri.isNullOrBlank() && safStorageHelper.hasPersistedPermission(savesUri)) {
                zipExtractor.extractZipUriToSafTree(sourceZipUri, savesUri)
            } else if (directStorageHelper.hasDirectAccess()) {
                directStorageHelper.ensureDewMDirectories(settings.directModsRelativePath)
                zipExtractor.extractZipUriToDirectory(sourceZipUri, directStorageHelper.resolveSavesDir())
            } else {
                throw IllegalStateException("Saves folder is not configured.")
            }
        }
    }
}
