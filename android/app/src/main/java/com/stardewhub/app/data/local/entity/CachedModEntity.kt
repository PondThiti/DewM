package com.stardewhub.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.stardewhub.app.domain.model.ModCategory
import com.stardewhub.app.domain.model.ModSource
import com.stardewhub.app.domain.model.ModStoreItem

@Entity(tableName = "cached_mods")
data class CachedModEntity(
    @PrimaryKey val id: String,
    val source: String,
    val nexusModId: Int?,
    val uniqueId: String?,
    val name: String,
    val summary: String,
    val description: String,
    val author: String,
    val version: String,
    val category: String,
    val pictureUrl: String?,
    val screenshotsJoined: String,
    val endorsements: Int,
    val downloads: Int,
    val updatedTimestamp: Long,
    val webPageUrl: String,
    val changelog: String,
    val dependenciesJoined: String,
    val cachedAtMillis: Long
) {
    fun toDomain(): ModStoreItem = ModStoreItem(
        id = id,
        source = runCatching { ModSource.valueOf(source) }.getOrDefault(ModSource.GITHUB_OFFICIAL),
        nexusModId = nexusModId,
        uniqueId = uniqueId,
        name = name,
        summary = summary,
        description = description,
        author = author,
        version = version,
        category = runCatching { ModCategory.valueOf(category) }.getOrDefault(ModCategory.UTILITIES),
        pictureUrl = pictureUrl,
        screenshots = screenshotsJoined.split('|').filter { it.isNotBlank() },
        endorsements = endorsements,
        downloads = downloads,
        updatedTimestamp = updatedTimestamp,
        webPageUrl = webPageUrl,
        changelog = changelog,
        dependencies = dependenciesJoined.split('|').filter { it.isNotBlank() }
    )

    companion object {
        fun fromDomain(item: ModStoreItem, nowMillis: Long = System.currentTimeMillis()): CachedModEntity =
            CachedModEntity(
                id = item.id,
                source = item.source.name,
                nexusModId = item.nexusModId,
                uniqueId = item.uniqueId,
                name = item.name,
                summary = item.summary,
                description = item.description,
                author = item.author,
                version = item.version,
                category = item.category.name,
                pictureUrl = item.pictureUrl,
                screenshotsJoined = item.screenshots.joinToString("|"),
                endorsements = item.endorsements,
                downloads = item.downloads,
                updatedTimestamp = item.updatedTimestamp,
                webPageUrl = item.webPageUrl,
                changelog = item.changelog,
                dependenciesJoined = item.dependencies.joinToString("|"),
                cachedAtMillis = nowMillis
            )
    }
}
