package com.stardewhub.app.data.repository

import android.net.Uri
import com.stardewhub.app.core.apk.GameDetector
import com.stardewhub.app.core.common.AppConstants
import com.stardewhub.app.core.common.SemVer
import java.io.File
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

data class ThaiModPackStatus(
    val totalCount: Int = AppConstants.BUNDLED_THAI_MOD_PACK.size,
    val installedCount: Int = 0,
    val enabledCount: Int = 0,
    val disabledCount: Int = 0,
    val missingNames: List<String> = AppConstants.BUNDLED_THAI_MOD_PACK.map { it.displayName }
) {
    val allInstalled: Boolean get() = installedCount == totalCount
    val allReady: Boolean get() = enabledCount == totalCount
}

data class ThaiModPackInstallSummary(
    val installedModCount: Int,
    val extractedFiles: Int,
    val targetDisplayPath: String
)

data class LoadedModsResult(
    val mods: List<InstalledMod>,
    val cleanedInvalidFolders: List<String> = emptyList()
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

    suspend fun loadInstalledMods(): List<InstalledMod> = loadInstalledModsWithCleanup().mods

    suspend fun loadInstalledModsWithCleanup(): LoadedModsResult {
        val settings = appPreferences.getCurrentSettings()
        val cleaned: List<String>
        val rawMods = when (settings.modStorageMode) {
            ModStorageMode.DIRECT_SHARED -> {
                if (!directStorageHelper.hasDirectAccess()) return LoadedModsResult(emptyList())
                directStorageHelper.ensureDewMDirectories(settings.directModsRelativePath)
                cleaned = directStorageHelper.cleanupInvalidNonModFolders(settings.directModsRelativePath)
                directStorageHelper.scanInstalledMods(settings.directModsRelativePath)
            }

            ModStorageMode.CUSTOM_SAF -> {
                val uri = settings.modsTreeUri ?: return LoadedModsResult(emptyList())
                if (!safStorageHelper.hasPersistedPermission(uri)) return LoadedModsResult(emptyList())
                cleaned = safStorageHelper.cleanupInvalidNonModFolders(uri)
                safStorageHelper.scanInstalledMods(uri)
            }
        }
        return LoadedModsResult(
            mods = analyzeDependencies(rawMods),
            cleanedInvalidFolders = cleaned
        )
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
            val inspection = zipExtractor.inspectModZipUri(zipUri)
            if (!inspection.isValidMod) {
                throw IllegalArgumentException(
                    inspection.errorMessage ?: "Selected ZIP is not a valid SMAPI mod (missing manifest.json)."
                )
            }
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

    fun inspectThaiModPackStatus(installedMods: List<InstalledMod>): ThaiModPackStatus {
        val byId = HashMap<String, InstalledMod>()
        for (mod in installedMods) {
            val key = mod.uniqueId.lowercase()
            val prev = byId[key]
            if (prev == null || (!prev.isEnabled && mod.isEnabled)) {
                byId[key] = mod
            }
        }

        var installed = 0
        var enabled = 0
        var disabled = 0
        val missing = mutableListOf<String>()
        for (spec in AppConstants.BUNDLED_THAI_MOD_PACK) {
            val hit = byId[spec.uniqueId.lowercase()]
            if (hit != null) {
                installed++
                if (hit.isEnabled) enabled++ else disabled++
            } else {
                missing += spec.displayName
            }
        }
        return ThaiModPackStatus(
            totalCount = AppConstants.BUNDLED_THAI_MOD_PACK.size,
            installedCount = installed,
            enabledCount = enabled,
            disabledCount = disabled,
            missingNames = missing
        )
    }

    suspend fun installBundledThaiModPack(): Result<ThaiModPackInstallSummary> =
        withContext(Dispatchers.IO) {
            runCatching {
                val settings = appPreferences.getCurrentSettings()
                val packIds = AppConstants.BUNDLED_THAI_MOD_PACK.map { it.uniqueId.lowercase() }.toSet()

                // Remove any disabled duplicate copies of the 3 bundled mods before extracting fresh enabled copies
                runCatching {
                    val existing = loadInstalledMods()
                    for (mod in existing) {
                        if (!mod.isEnabled && mod.uniqueId.lowercase() in packIds) {
                            deleteMod(mod)
                        }
                    }
                }

                var totalExtractedFiles = 0
                val targetDisplay: String

                when (settings.modStorageMode) {
                    ModStorageMode.DIRECT_SHARED -> {
                        val targetDir = directStorageHelper.ensureDewMDirectories(settings.directModsRelativePath)
                            ?: throw IllegalStateException("Please grant All Files Access for /storage/emulated/0/DewM/Mods first.")
                        targetDisplay = targetDir.absolutePath
                        for (spec in AppConstants.BUNDLED_THAI_MOD_PACK) {
                            File(targetDir, ".${spec.expectedFolderName}").takeIf { it.exists() }?.deleteRecursively()
                            File(targetDir, spec.expectedFolderName).takeIf { it.isFile }?.delete()
                            val res = zipExtractor.extractAssetZipToDirectory(
                                assetPath = spec.assetPath,
                                targetDir = targetDir,
                                fallbackFolderName = spec.expectedFolderName
                            )
                            totalExtractedFiles += res.extractedFiles
                        }
                    }

                    ModStorageMode.CUSTOM_SAF -> {
                        val modsUri = settings.modsTreeUri
                            ?: throw IllegalStateException("SAF Mods folder is not configured.")
                        targetDisplay = modsUri
                        for (spec in AppConstants.BUNDLED_THAI_MOD_PACK) {
                            val res = zipExtractor.extractAssetZipToSafTree(
                                assetPath = spec.assetPath,
                                targetTreeUriString = modsUri
                            )
                            totalExtractedFiles += res.extractedFiles
                        }
                    }
                }

                ThaiModPackInstallSummary(
                    installedModCount = AppConstants.BUNDLED_THAI_MOD_PACK.size,
                    extractedFiles = totalExtractedFiles,
                    targetDisplayPath = targetDisplay
                )
            }
        }

    suspend fun enableAllInstalledThaiMods(): Int {
        val packIds = AppConstants.BUNDLED_THAI_MOD_PACK.map { it.uniqueId.lowercase() }.toSet()
        val mods = loadInstalledMods()
        var enabledCount = 0
        for (mod in mods) {
            if (!mod.isEnabled && mod.uniqueId.lowercase() in packIds) {
                if (toggleModEnabled(mod, true)) {
                    enabledCount++
                }
            }
        }
        return enabledCount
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
