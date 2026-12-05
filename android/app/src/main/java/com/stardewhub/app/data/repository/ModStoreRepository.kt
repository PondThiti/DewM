package com.stardewhub.app.data.repository

import android.text.Html
import com.stardewhub.app.core.common.AppConstants
import com.stardewhub.app.core.preferences.AppPreferences
import com.stardewhub.app.data.local.dao.CachedModDao
import com.stardewhub.app.data.local.entity.CachedModEntity
import com.stardewhub.app.data.remote.GitHubReleasesApi
import com.stardewhub.app.data.remote.NexusModsApi
import com.stardewhub.app.data.remote.dto.NexusModDto
import com.stardewhub.app.data.remote.dto.NexusUserValidateDto
import com.stardewhub.app.domain.model.ModCategory
import com.stardewhub.app.domain.model.ModSource
import com.stardewhub.app.domain.model.ModStoreFile
import com.stardewhub.app.domain.model.ModStoreItem
import com.stardewhub.app.domain.model.ModStoreSort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

sealed interface DownloadResolution {
    data class DirectDownload(val downloadUrl: String, val fileName: String) : DownloadResolution
    data class OpenInBrowser(val webUrl: String, val reason: String) : DownloadResolution
}

data class StoreRefreshResult(
    val isOfflineFallback: Boolean,
    val errorMessage: String? = null
)

@Singleton
class ModStoreRepository @Inject constructor(
    private val nexusModsApi: NexusModsApi,
    private val gitHubReleasesApi: GitHubReleasesApi,
    private val cachedModDao: CachedModDao,
    private val appPreferences: AppPreferences
) {
    fun observeCachedMods(sort: ModStoreSort): Flow<List<ModStoreItem>> {
        val flow = when (sort) {
            ModStoreSort.POPULAR -> cachedModDao.observeAllByPopular()
            ModStoreSort.LATEST, ModStoreSort.UPDATED -> cachedModDao.observeAllByUpdated()
        }
        return flow.map { list -> list.map { it.toDomain() } }
    }

    suspend fun validateNexusApiKey(apiKey: String): Result<NexusUserValidateDto> =
        withContext(Dispatchers.IO) {
            runCatching {
                val trimmed = apiKey.trim()
                require(trimmed.isNotEmpty()) { "API key cannot be empty." }
                val user = nexusModsApi.validateApiKey(trimmed)
                appPreferences.setNexusCredentials(trimmed, user.name, user.isPremium)
                user
            }
        }

    suspend fun refreshCatalog(sort: ModStoreSort): StoreRefreshResult =
        withContext(Dispatchers.IO) {
            val settings = appPreferences.getCurrentSettings()
            val fetchedItems = mutableListOf<ModStoreItem>()
            var networkFailed = false
            var lastError: String? = null

            // 1. Fetch official Nexus Mods catalog if the user configured their API key
            if (settings.nexusApiKey.isNotBlank()) {
                runCatching {
                    val dtos = when (sort) {
                        ModStoreSort.POPULAR -> nexusModsApi.getTrendingMods(
                            AppConstants.NEXUS_GAME_DOMAIN,
                            settings.nexusApiKey
                        )
                        ModStoreSort.LATEST -> nexusModsApi.getLatestAddedMods(
                            AppConstants.NEXUS_GAME_DOMAIN,
                            settings.nexusApiKey
                        )
                        ModStoreSort.UPDATED -> nexusModsApi.getLatestUpdatedMods(
                            AppConstants.NEXUS_GAME_DOMAIN,
                            settings.nexusApiKey
                        )
                    }
                    dtos.filter { it.available && !it.name.isNullOrBlank() }
                        .map { it.toDomain() }
                }.onSuccess { nexusItems ->
                    fetchedItems += nexusItems
                }.onFailure { err ->
                    networkFailed = true
                    lastError = err.message
                }
            }

            // 2. Also fetch official open-source Stardew Valley mod releases via GitHub API
            //    (always available without Nexus API key and 100% ToS-compliant)
            val githubFetched = fetchCuratedOpenSourceMods()
            if (githubFetched.isNotEmpty()) {
                fetchedItems += githubFetched
                networkFailed = false
            } else if (fetchedItems.isEmpty()) {
                networkFailed = true
            }

            if (fetchedItems.isNotEmpty()) {
                cachedModDao.upsertAll(fetchedItems.map { CachedModEntity.fromDomain(it) })
                StoreRefreshResult(isOfflineFallback = false)
            } else {
                // Ensure offline mode still shows cached Room data (or seed offline catalog descriptions)
                if (cachedModDao.count() == 0) {
                    cachedModDao.upsertAll(buildOfflineSeedCatalog().map { CachedModEntity.fromDomain(it) })
                }
                StoreRefreshResult(
                    isOfflineFallback = networkFailed,
                    errorMessage = lastError
                )
            }
        }

    suspend fun getModDetail(modId: String): Result<ModStoreItem> = withContext(Dispatchers.IO) {
        runCatching {
            val cached = cachedModDao.getById(modId)?.toDomain()
                ?: throw IllegalStateException("Mod not found in catalog.")

            val settings = appPreferences.getCurrentSettings()
            if (cached.source == ModSource.NEXUS_MODS &&
                cached.nexusModId != null &&
                settings.nexusApiKey.isNotBlank()
            ) {
                val detailDto = runCatching {
                    nexusModsApi.getModDetails(
                        AppConstants.NEXUS_GAME_DOMAIN,
                        cached.nexusModId,
                        settings.nexusApiKey
                    )
                }.getOrNull()

                val filesResponse = runCatching {
                    nexusModsApi.getModFiles(
                        AppConstants.NEXUS_GAME_DOMAIN,
                        cached.nexusModId,
                        settings.nexusApiKey
                    )
                }.getOrNull()

                val files = filesResponse?.files
                    ?.filter { it.categoryId in listOf(1, 2, 3, 4) }
                    ?.sortedByDescending { it.isPrimary }
                    ?.map { file ->
                        ModStoreFile(
                            fileId = file.fileId,
                            name = file.name.ifBlank { file.fileName },
                            version = file.version.ifBlank { cached.version },
                            fileName = file.fileName,
                            sizeKb = file.sizeKb,
                            categoryName = file.categoryName ?: "Main",
                            changelog = stripHtml(file.changelogHtml.orEmpty())
                        )
                    }.orEmpty()

                val changelogText = files.firstOrNull { it.changelog.isNotBlank() }?.changelog
                    ?: cached.changelog

                val enriched = cached.copy(
                    description = detailDto?.description?.let(::stripHtml)?.ifBlank { cached.description }
                        ?: cached.description,
                    version = detailDto?.version ?: cached.version,
                    pictureUrl = detailDto?.pictureUrl ?: cached.pictureUrl,
                    endorsements = detailDto?.endorsementCount ?: cached.endorsements,
                    downloads = detailDto?.modDownloads ?: cached.downloads,
                    changelog = changelogText,
                    files = files
                )
                cachedModDao.upsert(CachedModEntity.fromDomain(enriched))
                enriched
            } else if (cached.source == ModSource.GITHUB_OFFICIAL) {
                enrichGitHubModFiles(cached)
            } else {
                cached
            }
        }
    }

    /**
     * Resolves a mod file download strictly respecting Nexus Mods ToS:
     * - GitHub official release assets -> DirectDownload
     * - Nexus Mods Premium user -> Calls official /download_link.json -> DirectDownload
     * - Nexus Mods Free user or no API key -> OpenInBrowser (never scrapes)
     */
    suspend fun resolveDownload(
        mod: ModStoreItem,
        file: ModStoreFile?
    ): Result<DownloadResolution> = withContext(Dispatchers.IO) {
        runCatching {
            if (mod.source == ModSource.GITHUB_OFFICIAL) {
                val direct = file?.directDownloadUrl
                if (!direct.isNullOrBlank()) {
                    return@runCatching DownloadResolution.DirectDownload(
                        downloadUrl = direct,
                        fileName = file.fileName
                    )
                }
                return@runCatching DownloadResolution.OpenInBrowser(
                    webUrl = mod.webPageUrl,
                    reason = "Open official GitHub releases page to choose an archive."
                )
            }

            // Nexus Mods ToS enforcement
            val settings = appPreferences.getCurrentSettings()
            if (settings.nexusApiKey.isBlank() || !settings.nexusIsPremium || mod.nexusModId == null || file == null) {
                return@runCatching DownloadResolution.OpenInBrowser(
                    webUrl = "${mod.webPageUrl}?tab=files",
                    reason = "Nexus Mods Free accounts require browser download per Nexus Terms of Service."
                )
            }

            val links = nexusModsApi.getDownloadLinks(
                gameDomain = AppConstants.NEXUS_GAME_DOMAIN,
                modId = mod.nexusModId,
                fileId = file.fileId,
                apiKey = settings.nexusApiKey
            )
            val cdnUrl = links.firstOrNull { it.uri.isNotBlank() }?.uri
                ?: return@runCatching DownloadResolution.OpenInBrowser(
                    webUrl = "${mod.webPageUrl}?tab=files",
                    reason = "No direct CDN mirror returned; opening Nexus Mods page."
                )

            DownloadResolution.DirectDownload(
                downloadUrl = cdnUrl,
                fileName = file.fileName.ifBlank { "${mod.name}.zip" }
            )
        }
    }

    suspend fun clearCache() {
        cachedModDao.clearAll()
    }

    private suspend fun fetchCuratedOpenSourceMods(): List<ModStoreItem> {
        val curatedSpecs = listOf(
            CuratedGitHubSpec(
                id = "gh_content_patcher",
                owner = "Pathoschild",
                repo = "StardewMods",
                assetKeyword = "ContentPatcher",
                uniqueId = "Pathoschild.ContentPatcher",
                name = "Content Patcher",
                author = "Pathoschild",
                category = ModCategory.FRAMEWORKS,
                summary = "Core framework that lets content packs edit game images, data, maps, and dialogue safely.",
                dependencies = emptyList()
            ),
            CuratedGitHubSpec(
                id = "gh_gmcm",
                owner = "spacechase0",
                repo = "StardewValleyMods",
                assetKeyword = "GenericModConfigMenu",
                uniqueId = "spacechase0.GenericModConfigMenu",
                name = "Generic Mod Config Menu",
                author = "spacechase0",
                category = ModCategory.UI,
                summary = "Adds an in-game configuration UI for installed SMAPI mods.",
                dependencies = emptyList()
            ),
            CuratedGitHubSpec(
                id = "gh_spacecore",
                owner = "spacechase0",
                repo = "StardewValleyMods",
                assetKeyword = "SpaceCore",
                uniqueId = "spacechase0.SpaceCore",
                name = "SpaceCore",
                author = "spacechase0",
                category = ModCategory.FRAMEWORKS,
                summary = "Shared framework library required by many custom NPC, crop, and expansion mods.",
                dependencies = emptyList()
            ),
            CuratedGitHubSpec(
                id = "gh_automate",
                owner = "Pathoschild",
                repo = "StardewMods",
                assetKeyword = "Automate",
                uniqueId = "Pathoschild.Automate",
                name = "Automate",
                author = "Pathoschild",
                category = ModCategory.GAMEPLAY,
                summary = "Place a chest next to machines (furnaces, kegs, preserves jars) to automate input and collection.",
                dependencies = emptyList()
            ),
            CuratedGitHubSpec(
                id = "gh_lookup_anything",
                owner = "Pathoschild",
                repo = "StardewMods",
                assetKeyword = "LookupAnything",
                uniqueId = "Pathoschild.LookupAnything",
                name = "Lookup Anything",
                author = "Pathoschild",
                category = ModCategory.UI,
                summary = "Inspect live metadata about villagers, crops, fish, bundles, and recipes directly in-game.",
                dependencies = emptyList()
            ),
            CuratedGitHubSpec(
                id = "gh_ftm",
                owner = "Esca-MMC",
                repo = "FarmTypeManager",
                assetKeyword = "FarmTypeManager",
                uniqueId = "Esca.FarmTypeManager",
                name = "Farm Type Manager",
                author = "Esca",
                category = ModCategory.FRAMEWORKS,
                summary = "Spawns custom forage, ore, and monsters — required by Stardew Valley Expanded and many map packs.",
                dependencies = emptyList()
            )
        )

        val repoReleaseCache = HashMap<String, List<com.stardewhub.app.data.remote.dto.GitHubReleaseDto>>()
        val results = mutableListOf<ModStoreItem>()

        for (spec in curatedSpecs) {
            val repoKey = "${spec.owner}/${spec.repo}"
            val releases = repoReleaseCache.getOrPut(repoKey) {
                runCatching {
                    gitHubReleasesApi.getReleases(spec.owner, spec.repo, perPage = 50)
                }.getOrDefault(emptyList())
            }
            val matchingRelease = releases.firstOrNull { release ->
                release.assets.any { it.name.contains(spec.assetKeyword, ignoreCase = true) && it.name.endsWith(".zip", ignoreCase = true) } ||
                    release.tagName.contains(spec.assetKeyword, ignoreCase = true)
            } ?: continue

            val zipAsset = matchingRelease.assets.firstOrNull {
                it.name.contains(spec.assetKeyword, ignoreCase = true) && it.name.endsWith(".zip", ignoreCase = true)
            } ?: matchingRelease.assets.firstOrNull { it.name.endsWith(".zip", ignoreCase = true) }

            val publishedEpoch = runCatching {
                Instant.parse(matchingRelease.publishedAt ?: "").epochSecond
            }.getOrDefault(System.currentTimeMillis() / 1000L)

            val files = if (zipAsset != null) {
                listOf(
                    ModStoreFile(
                        fileId = zipAsset.name.hashCode(),
                        name = zipAsset.name,
                        version = matchingRelease.tagName,
                        fileName = zipAsset.name,
                        sizeKb = (zipAsset.size / 1024L).coerceAtLeast(1L),
                        categoryName = "GitHub Release",
                        changelog = matchingRelease.body.orEmpty(),
                        directDownloadUrl = zipAsset.browserDownloadUrl
                    )
                )
            } else {
                emptyList()
            }

            results += ModStoreItem(
                id = spec.id,
                source = ModSource.GITHUB_OFFICIAL,
                nexusModId = null,
                uniqueId = spec.uniqueId,
                name = spec.name,
                summary = spec.summary,
                description = "${spec.summary}\n\nOfficial open-source release hosted on github.com/${spec.owner}/${spec.repo}.",
                author = spec.author,
                version = matchingRelease.tagName,
                category = spec.category,
                pictureUrl = null,
                screenshots = emptyList(),
                endorsements = 10000,
                downloads = 500000,
                updatedTimestamp = publishedEpoch,
                webPageUrl = matchingRelease.htmlUrl.ifBlank { "https://github.com/${spec.owner}/${spec.repo}/releases" },
                changelog = matchingRelease.body.orEmpty(),
                dependencies = spec.dependencies,
                files = files
            )
        }
        return results
    }

    private suspend fun enrichGitHubModFiles(item: ModStoreItem): ModStoreItem {
        val refreshed = fetchCuratedOpenSourceMods().firstOrNull { it.id == item.id }
        return refreshed ?: item
    }

    private fun buildOfflineSeedCatalog(): List<ModStoreItem> {
        val now = System.currentTimeMillis() / 1000L
        return listOf(
            ModStoreItem(
                id = "gh_content_patcher",
                source = ModSource.GITHUB_OFFICIAL,
                nexusModId = 1915,
                uniqueId = "Pathoschild.ContentPatcher",
                name = "Content Patcher",
                summary = "Core framework for data, image, map, and dialogue content packs.",
                description = "Required by thousands of Stardew Valley mods. Connect to the internet to fetch the latest official release.",
                author = "Pathoschild",
                version = "2.4.0",
                category = ModCategory.FRAMEWORKS,
                pictureUrl = null,
                screenshots = emptyList(),
                endorsements = 95000,
                downloads = 8000000,
                updatedTimestamp = now,
                webPageUrl = "https://github.com/Pathoschild/StardewMods/releases",
                changelog = "Cached entry — refresh online for latest release notes.",
                dependencies = emptyList()
            ),
            ModStoreItem(
                id = "gh_gmcm",
                source = ModSource.GITHUB_OFFICIAL,
                nexusModId = 5098,
                uniqueId = "spacechase0.GenericModConfigMenu",
                name = "Generic Mod Config Menu",
                summary = "In-game settings screen for configuring SMAPI mods on Android.",
                description = "Adds a gear button on the title screen and options tab to configure installed mods cleanly on mobile.",
                author = "spacechase0",
                version = "1.14.0",
                category = ModCategory.UI,
                pictureUrl = null,
                screenshots = emptyList(),
                endorsements = 65000,
                downloads = 5500000,
                updatedTimestamp = now - 3600,
                webPageUrl = "https://github.com/spacechase0/StardewValleyMods/releases",
                changelog = "Cached entry — refresh online for latest release notes.",
                dependencies = emptyList()
            ),
            ModStoreItem(
                id = "gh_ftm",
                source = ModSource.GITHUB_OFFICIAL,
                nexusModId = 3231,
                uniqueId = "Esca.FarmTypeManager",
                name = "Farm Type Manager",
                summary = "Framework for spawning custom forage, minerals, and monsters.",
                description = "Required by Stardew Valley Expanded and custom farm map mods.",
                author = "Esca",
                version = "1.24.0",
                category = ModCategory.FRAMEWORKS,
                pictureUrl = null,
                screenshots = emptyList(),
                endorsements = 42000,
                downloads = 4200000,
                updatedTimestamp = now - 7200,
                webPageUrl = "https://github.com/Esca-MMC/FarmTypeManager/releases",
                changelog = "Cached entry — refresh online for latest release notes.",
                dependencies = emptyList()
            )
        )
    }

    private fun NexusModDto.toDomain(): ModStoreItem {
        val cleanName = name?.trim().orEmpty().ifBlank { "Mod #$modId" }
        val cleanSummary = stripHtml(summary.orEmpty())
        val cleanDesc = stripHtml(description.orEmpty()).ifBlank { cleanSummary }
        return ModStoreItem(
            id = "nexus_$modId",
            source = ModSource.NEXUS_MODS,
            nexusModId = modId,
            uniqueId = null,
            name = cleanName,
            summary = cleanSummary,
            description = cleanDesc,
            author = author?.ifBlank { uploadedBy } ?: uploadedBy ?: "Unknown",
            version = version.orEmpty().ifBlank { "1.0.0" },
            category = mapNexusCategory(categoryId),
            pictureUrl = pictureUrl,
            screenshots = listOfNotNull(pictureUrl),
            endorsements = endorsementCount,
            downloads = modDownloads,
            updatedTimestamp = updatedTimestamp.takeIf { it > 0 } ?: createdTimestamp,
            webPageUrl = "https://www.nexusmods.com/${AppConstants.NEXUS_GAME_DOMAIN}/mods/$modId",
            changelog = "",
            dependencies = emptyList()
        )
    }

    private fun mapNexusCategory(categoryId: Int): ModCategory = when (categoryId) {
        24, 30 -> ModCategory.FRAMEWORKS
        22, 34 -> ModCategory.EXPANSIONS
        5, 7, 13, 14, 15, 21 -> ModCategory.VISUALS
        6, 20 -> ModCategory.UI
        2, 3, 4, 8, 9, 10, 11, 16, 17, 18, 19 -> ModCategory.GAMEPLAY
        else -> ModCategory.UTILITIES
    }

    private fun stripHtml(input: String): String {
        if (input.isBlank()) return ""
        val bbCleaned = input
            .replace(Regex("""\[/?[a-zA-Z0-9=#'"\s]+]"""), "")
            .replace("<br />", "\n")
            .replace("<br>", "\n")
        return Html.fromHtml(bbCleaned, Html.FROM_HTML_MODE_COMPACT).toString().trim()
    }

    private data class CuratedGitHubSpec(
        val id: String,
        val owner: String,
        val repo: String,
        val assetKeyword: String,
        val uniqueId: String,
        val name: String,
        val author: String,
        val category: ModCategory,
        val summary: String,
        val dependencies: List<String>
    )
}
