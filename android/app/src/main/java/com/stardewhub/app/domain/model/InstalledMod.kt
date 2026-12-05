package com.stardewhub.app.domain.model

data class ModDependency(
    val uniqueId: String,
    val minimumVersion: String? = null,
    val isRequired: Boolean = true
)

data class ModIssue(
    val type: ModIssueType,
    val targetUniqueId: String,
    val requiredVersion: String? = null,
    val relatedFolderName: String? = null
)

enum class ModIssueType {
    MISSING_DEPENDENCY,
    DISABLED_DEPENDENCY,
    OUTDATED_DEPENDENCY,
    DUPLICATE_UNIQUE_ID
}

data class ModUpdateInfo(
    val suggestedVersion: String,
    val updateUrl: String?
)

data class InstalledMod(
    val folderName: String,
    val folderUri: String,
    val toggleFolderUri: String = folderUri,
    val isEnabled: Boolean,
    val name: String,
    val author: String,
    val version: String,
    val uniqueId: String,
    val description: String,
    val minimumApiVersion: String?,
    val contentPackFor: ModDependency?,
    val dependencies: List<ModDependency>,
    val updateKeys: List<String>,
    val issues: List<ModIssue> = emptyList(),
    val availableUpdate: ModUpdateInfo? = null
) {
    val hasCriticalIssues: Boolean
        get() = issues.any {
            it.type == ModIssueType.MISSING_DEPENDENCY ||
                it.type == ModIssueType.DUPLICATE_UNIQUE_ID ||
                it.type == ModIssueType.OUTDATED_DEPENDENCY
        }
}

data class ModProfile(
    val id: Long = 0,
    val name: String,
    val enabledUniqueIds: Set<String>,
    val createdAtMillis: Long
)
