package com.stardewhub.app.domain.model

enum class CheckSeverity {
    OK,
    WARNING,
    ERROR
}

data class DiagnosticItem(
    val title: String,
    val value: String,
    val detail: String,
    val severity: CheckSeverity
)

data class PermissionChecklistState(
    val allFilesAccessGranted: Boolean = false,
    val safModsGranted: Boolean,
    val safModsUriDisplay: String?,
    val installUnknownAppsGranted: Boolean,
    val notificationsGranted: Boolean,
    val shizukuInstalled: Boolean,
    val shizukuRunning: Boolean,
    val shizukuGranted: Boolean
)

data class DeviceDiagnostics(
    val androidVersion: DiagnosticItem,
    val cpuAbi: DiagnosticItem,
    val freeStorage: DiagnosticItem,
    val deviceRam: DiagnosticItem,
    val gameStatus: DiagnosticItem
)
