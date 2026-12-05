package com.stardewhub.app.ui.setup

import android.Manifest
import android.app.Activity
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.BuildCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stardewhub.app.R
import com.stardewhub.app.core.storage.StoragePermissionManager
import com.stardewhub.app.domain.model.CheckSeverity
import com.stardewhub.app.domain.model.DiagnosticItem
import com.stardewhub.app.ui.components.SectionHeader
import com.stardewhub.app.ui.components.StardewCard
import com.stardewhub.app.ui.components.StatusPill

private data class FaqEntry(val questionRes: Int, val answerRes: Int)

@Composable
fun GameSetupScreen(
    onOpenFileDemo: () -> Unit = {},
    viewModel: GameSetupViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var showAllFilesDialog by rememberSaveable { mutableStateOf(false) }
    var legacyStoragePermanentlyDenied by rememberSaveable { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshAll()
    }

    val openModsTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.data?.let { viewModel.onModsFolderGranted(it) }
        }
    }

    val openGameFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.data?.let { viewModel.onGameFileSelected(it) }
        }
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshAll()
    }

    val legacyStoragePermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshAll()
        val stillMissing = !StoragePermissionManager.hasAllFilesAccess(context)
        if (stillMissing && !StoragePermissionManager.shouldShowLegacyRationale(context)) {
            legacyStoragePermanentlyDenied = true
        }
    }

    val faqItems = remember {
        listOf(
            FaqEntry(R.string.faq_q1, R.string.faq_a1),
            FaqEntry(R.string.faq_q2, R.string.faq_a2),
            FaqEntry(R.string.faq_q3, R.string.faq_a3),
            FaqEntry(R.string.faq_q4, R.string.faq_a4),
            FaqEntry(R.string.faq_q5, R.string.faq_a5)
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. Permission Checklist
        item {
            SectionHeader(
                title = stringResource(R.string.setup_permissions_section),
                icon = Icons.Default.Security
            )
        }

        item {
            PermissionRowCard(
                title = stringResource(R.string.setup_perm_all_files),
                description = stringResource(R.string.setup_perm_all_files_desc),
                granted = state.permissions.allFilesAccessGranted,
                optional = false,
                grantButtonLabel = stringResource(R.string.storage_gate_btn_open_settings),
                onGrantClick = { showAllFilesDialog = true }
            )
        }

        item {
            PermissionRowCard(
                title = stringResource(R.string.setup_perm_saf),
                description = stringResource(R.string.setup_perm_saf_desc),
                granted = state.permissions.safModsGranted,
                optional = true,
                onGrantClick = { openModsTreeLauncher.launch(viewModel.buildOpenModsTreeIntent()) }
            )
        }

        item {
            PermissionRowCard(
                title = stringResource(R.string.setup_perm_install),
                description = stringResource(R.string.setup_perm_install_desc),
                granted = state.permissions.installUnknownAppsGranted,
                optional = false,
                onGrantClick = { runCatching { context.startActivity(viewModel.buildUnknownSourcesIntent()) } }
            )
        }

        item {
            PermissionRowCard(
                title = stringResource(R.string.setup_perm_notifications),
                description = stringResource(R.string.setup_perm_notifications_desc),
                granted = state.permissions.notificationsGranted,
                optional = true,
                onGrantClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            )
        }

        item {
            val shizukuSubtitle = buildString {
                append(stringResource(R.string.setup_perm_shizuku_desc))
                append("\nStatus: ")
                append(
                    when {
                        state.permissions.shizukuGranted -> "Connected & Authorized"
                        state.permissions.shizukuRunning -> "Running — tap Grant to authorize"
                        state.permissions.shizukuInstalled -> "Installed — start Shizuku service first"
                        else -> "Not installed (optional)"
                    }
                )
            }
            PermissionRowCard(
                title = stringResource(R.string.setup_perm_shizuku),
                description = shizukuSubtitle,
                granted = state.permissions.shizukuGranted,
                optional = true,
                actionEnabled = state.permissions.shizukuRunning && !state.permissions.shizukuGranted,
                onGrantClick = { viewModel.requestShizukuPermission() }
            )
        }

        // 2. Shared Storage Direct File I/O Demo
        item {
            SectionHeader(
                title = stringResource(R.string.setup_file_demo_section),
                icon = Icons.Default.Storage
            )
        }

        item {
            StardewCard {
                Text(
                    text = stringResource(R.string.setup_file_demo_title),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = stringResource(R.string.setup_file_demo_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = onOpenFileDemo,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = stringResource(R.string.setup_file_demo_open))
                }
            }
        }

        // 3. Device Compatibility Diagnostics
        state.diagnostics?.let { diag ->
            item {
                SectionHeader(
                    title = stringResource(R.string.setup_compat_section),
                    icon = Icons.Default.BuildCircle
                )
            }
            val itemsList = listOf(
                R.string.setup_compat_android to diag.androidVersion,
                R.string.setup_compat_abi to diag.cpuAbi,
                R.string.setup_compat_storage to diag.freeStorage,
                R.string.setup_compat_ram to diag.deviceRam,
                R.string.setup_compat_game to diag.gameStatus
            )
            items(itemsList) { (labelRes, diagnostic) ->
                DiagnosticCard(label = stringResource(labelRes), item = diagnostic)
            }
            item {
                StardewCard {
                    state.gameLocatorFeedback?.let { feedback ->
                        Text(
                            text = feedback,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (state.gameLocatorError) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.primary
                            }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.refreshAll() },
                            enabled = !state.isScanningGame,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (state.isScanningGame) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.smapi_scan_storage))
                        }
                        OutlinedButton(
                            onClick = { openGameFileLauncher.launch(viewModel.buildOpenGameFileIntent()) },
                            enabled = !state.isScanningGame,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.smapi_pick_game_file))
                        }
                    }
                }
            }
        }

        // 4. Troubleshooting FAQ
        item {
            SectionHeader(
                title = stringResource(R.string.setup_faq_section),
                icon = Icons.AutoMirrored.Filled.HelpOutline
            )
        }
        items(faqItems) { faq ->
            ExpandableFaqCard(
                question = stringResource(faq.questionRes),
                answer = stringResource(faq.answerRes)
            )
        }
    }

    if (showAllFilesDialog) {
        val isLegacyRuntime = StoragePermissionManager.usesLegacyRuntimePermissions()
        val bodyRes = when {
            !isLegacyRuntime -> R.string.storage_gate_dialog_body
            legacyStoragePermanentlyDenied -> R.string.storage_gate_dialog_body_legacy_settings
            else -> R.string.storage_gate_dialog_body_legacy
        }
        val confirmRes = when {
            !isLegacyRuntime || legacyStoragePermanentlyDenied -> R.string.storage_gate_dialog_confirm_settings
            else -> R.string.storage_gate_dialog_confirm_legacy
        }

        AlertDialog(
            onDismissRequest = { showAllFilesDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Default.FolderOpen,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = { Text(text = stringResource(R.string.storage_gate_dialog_title)) },
            text = { Text(text = stringResource(bodyRes)) },
            confirmButton = {
                Button(
                    onClick = {
                        showAllFilesDialog = false
                        if (isLegacyRuntime && !legacyStoragePermanentlyDenied) {
                            val perms = StoragePermissionManager.legacyStoragePermissions()
                            if (perms.isNotEmpty()) {
                                legacyStoragePermLauncher.launch(perms)
                            }
                        } else {
                            StoragePermissionManager.openSettings(context)
                        }
                    }
                ) {
                    Text(text = stringResource(confirmRes))
                }
            },
            dismissButton = {
                TextButton(onClick = { showAllFilesDialog = false }) {
                    Text(text = stringResource(R.string.storage_gate_btn_not_now))
                }
            }
        )
    }
}

@Composable
private fun PermissionRowCard(
    title: String,
    description: String,
    granted: Boolean,
    optional: Boolean,
    actionEnabled: Boolean = true,
    grantButtonLabel: String? = null,
    onGrantClick: () -> Unit
) {
    StardewCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            StatusPill(
                text = if (granted) {
                    stringResource(R.string.status_ok)
                } else {
                    stringResource(R.string.status_missing)
                },
                severity = when {
                    granted -> CheckSeverity.OK
                    optional -> CheckSeverity.WARNING
                    else -> CheckSeverity.ERROR
                }
            )
        }
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (!granted) {
            OutlinedButton(
                onClick = onGrantClick,
                enabled = actionEnabled
            ) {
                Text(grantButtonLabel ?: stringResource(R.string.action_grant))
            }
        }
    }
}

@Composable
private fun DiagnosticCard(
    label: String,
    item: DiagnosticItem
) {
    StardewCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.titleMedium)
                Text(item.value, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            StatusPill(
                text = when (item.severity) {
                    CheckSeverity.OK -> stringResource(R.string.status_ok)
                    CheckSeverity.WARNING -> stringResource(R.string.status_warning)
                    CheckSeverity.ERROR -> stringResource(R.string.status_missing)
                },
                severity = item.severity
            )
        }
        Text(
            text = item.detail,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ExpandableFaqCard(
    question: String,
    answer: String
) {
    var expanded by remember { mutableStateOf(false) }
    StardewCard(modifier = Modifier.clickable { expanded = !expanded }) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = question,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = null
            )
        }
        AnimatedVisibility(visible = expanded) {
            Text(
                text = answer,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
