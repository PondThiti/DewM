package com.stardewhub.app.domain.model

enum class ModStoreSort {
    POPULAR,
    LATEST,
    UPDATED
}

enum class ModCategory(val displayTag: String) {
    ALL("All"),
    FRAMEWORKS("Frameworks"),
    EXPANSIONS("Expansions"),
    GAMEPLAY("Gameplay"),
    VISUALS("Visuals"),
    UI("UI"),
    UTILITIES("Utilities")
}

enum class ModSource {
    NEXUS_MODS,
    GITHUB_OFFICIAL
}

data class ModStoreFile(
    val fileId: Int,
    val name: String,
    val version: String,
    val fileName: String,
    val sizeKb: Long,
    val categoryName: String,
    val changelog: String,
    val directDownloadUrl: String? = null
)

data class ModStoreItem(
    val id: String,
    val source: ModSource,
    val nexusModId: Int?,
    val uniqueId: String?,
    val name: String,
    val summary: String,
    val description: String,
    val author: String,
    val version: String,
    val category: ModCategory,
    val pictureUrl: String?,
    val screenshots: List<String>,
    val endorsements: Int,
    val downloads: Int,
    val updatedTimestamp: Long,
    val webPageUrl: String,
    val changelog: String,
    val dependencies: List<String>,
    val files: List<ModStoreFile> = emptyList()
)
