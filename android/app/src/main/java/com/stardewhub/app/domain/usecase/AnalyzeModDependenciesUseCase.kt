package com.stardewhub.app.domain.usecase

import com.stardewhub.app.core.common.SemVer
import com.stardewhub.app.domain.model.InstalledMod
import com.stardewhub.app.domain.model.ModIssue
import com.stardewhub.app.domain.model.ModIssueType
import javax.inject.Inject

/**
 * Evaluates missing dependencies, disabled dependencies, outdated dependency versions,
 * and duplicate UniqueID conflicts across installed SMAPI mods.
 */
class AnalyzeModDependenciesUseCase @Inject constructor() {

    operator fun invoke(mods: List<InstalledMod>): List<InstalledMod> {
        val byUniqueIdLower = mods.groupBy { it.uniqueId.lowercase() }

        return mods.map { mod ->
            val issues = mutableListOf<ModIssue>()

            // 1. UniqueID conflict detection (multiple folders sharing same UniqueID)
            val sameIdMods = byUniqueIdLower[mod.uniqueId.lowercase()].orEmpty()
            if (sameIdMods.size > 1) {
                sameIdMods
                    .filter { it.folderUri != mod.folderUri }
                    .forEach { conflicting ->
                        if (mod.isEnabled && conflicting.isEnabled) {
                            issues += ModIssue(
                                type = ModIssueType.DUPLICATE_UNIQUE_ID,
                                targetUniqueId = mod.uniqueId,
                                relatedFolderName = conflicting.folderName
                            )
                        }
                    }
            }

            // 2. Check dependencies + ContentPackFor when this mod is enabled
            if (mod.isEnabled) {
                val allDeps = buildList {
                    mod.contentPackFor?.let { add(it.copy(isRequired = true)) }
                    addAll(mod.dependencies)
                }

                for (dep in allDeps) {
                    if (!dep.isRequired) continue
                    val matches = byUniqueIdLower[dep.uniqueId.lowercase()].orEmpty()
                    if (matches.isEmpty()) {
                        issues += ModIssue(
                            type = ModIssueType.MISSING_DEPENDENCY,
                            targetUniqueId = dep.uniqueId,
                            requiredVersion = dep.minimumVersion
                        )
                    } else {
                        val enabledMatch = matches.firstOrNull { it.isEnabled }
                        if (enabledMatch == null) {
                            issues += ModIssue(
                                type = ModIssueType.DISABLED_DEPENDENCY,
                                targetUniqueId = dep.uniqueId,
                                requiredVersion = dep.minimumVersion
                            )
                        } else if (!dep.minimumVersion.isNullOrBlank()) {
                            val req = SemVer.parseOrNull(dep.minimumVersion)
                            val installed = SemVer.parseOrNull(enabledMatch.version)
                            if (req != null && installed != null && installed < req) {
                                issues += ModIssue(
                                    type = ModIssueType.OUTDATED_DEPENDENCY,
                                    targetUniqueId = dep.uniqueId,
                                    requiredVersion = dep.minimumVersion
                                )
                            }
                        }
                    }
                }
            }

            mod.copy(issues = issues)
        }
    }
}
