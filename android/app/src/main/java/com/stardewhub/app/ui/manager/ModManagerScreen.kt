package com.stardewhub.app.ui.manager

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stardewhub.app.R
import com.stardewhub.app.core.common.AppConstants
import com.stardewhub.app.core.preferences.ModStorageMode
import com.stardewhub.app.core.storage.StoragePermissionManager
import com.stardewhub.app.domain.model.CheckSeverity
import com.stardewhub.app.domain.model.InstalledMod
import com.stardewhub.app.domain.model.ModIssueType
import com.stardewhub.app.ui.components.StardewCard
import com.stardewhub.app.ui.components.StatusPill

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModManagerScreen(
    viewModel: ModManagerViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var modToDelete by remember { mutableStateOf<InstalledMod?>(null) }
    var showProfilesDialog by remember { mutableStateOf(false) }
    var showBackupDialog by remember { mutableStateOf(false) }
    var showFolderDialog by remember { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshPermissionsAndMods()
    }

    val openModsTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.data?.let { viewModel.onModsFolderSelected(it) }
        }
    }

    val syncToSmapiTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.data?.let { viewModel.onSyncTargetFolderSelected(it) }
        }
    }

    val openSavesTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.data?.let { viewModel.onSavesFolderSelected(it) }
        }
    }

    val importZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importZip(uri)
    }

    val backupModsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) viewModel.backupMods(uri)
    }

    val exportSmapiPackLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) viewModel.exportEnabledPackForSmapi(uri)
    }

    val restoreModsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.restoreMods(uri)
    }

    val backupSavesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) viewModel.backupSaves(uri)
    }

    val restoreSavesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.restoreSaves(uri)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (!state.hasModsPermission) {
            StardewCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.manager_android11_title),
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                Text(
                    text = stringResource(R.string.manager_android11_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = state.activeModsPath,
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.primary
                )
                Button(
                    onClick = { StoragePermissionManager.openSettings(context) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.manager_grant_direct_access))
                }
                OutlinedButton(
                    onClick = { openModsTreeLauncher.launch(viewModel.buildOpenModsTreeIntent()) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.manager_select_mods_folder))
                }
            }
            return@Column
        }

        // Active Android 11+ Mods Folder Card
        StardewCard(containerColor = MaterialTheme.colorScheme.surfaceVariant) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (state.storageMode == ModStorageMode.DIRECT_SHARED) {
                            stringResource(R.string.manager_direct_path_label)
                        } else {
                            stringResource(R.string.manager_saf_path_label)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = state.activeModsPath,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = { viewModel.refreshMods() }) {
                    Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.action_refresh))
                }
                TextButton(onClick = { showFolderDialog = true }) {
                    Text(stringResource(R.string.manager_change_folder))
                }
            }
        }

        // Built-in Offline Thai Mod Pack Card (Content Patcher 2.8.1 + Thai Font Adjuster 1.0.2 + Stardew Valley - THAI 2.5.3)
        run {
            val pack = state.thaiPackStatus
            val badgeText = when {
                pack.allReady -> "READY ${pack.enabledCount}/${pack.totalCount}"
                pack.allInstalled && pack.disabledCount > 0 -> "DISABLED (${pack.disabledCount})"
                pack.installedCount > 0 -> "${pack.installedCount}/${pack.totalCount}"
                else -> "OFFLINE 3 MODS"
            }
            val badgeSeverity = when {
                pack.allReady -> CheckSeverity.OK
                pack.installedCount > 0 -> CheckSeverity.WARNING
                else -> CheckSeverity.WARNING
            }
            StardewCard(containerColor = MaterialTheme.colorScheme.secondaryContainer) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Translate,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.thai_pack_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    StatusPill(text = badgeText, severity = badgeSeverity)
                }

                Text(
                    text = stringResource(R.string.thai_pack_mods_list),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Text(
                    text = stringResource(R.string.thai_pack_in_game_tip),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (pack.allReady) {
                    OutlinedButton(
                        onClick = { viewModel.installBundledThaiModPack() },
                        enabled = !state.isInstallingThaiPack && !state.isLoading,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (state.isInstallingThaiPack) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.thai_pack_installing))
                        } else {
                            Icon(Icons.Default.Translate, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.thai_pack_reinstall_btn))
                        }
                    }
                } else if (pack.allInstalled && pack.disabledCount > 0) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { viewModel.enableAllThaiMods() },
                            enabled = !state.isInstallingThaiPack && !state.isLoading,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF0E1316),
                                contentColor = Color(0xFF4FFFB0)
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.thai_pack_enable_all_btn), fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { viewModel.installBundledThaiModPack() },
                            enabled = !state.isInstallingThaiPack && !state.isLoading
                        ) {
                            Text(stringResource(R.string.smapi_repair))
                        }
                    }
                } else {
                    Button(
                        onClick = { viewModel.installBundledThaiModPack() },
                        enabled = !state.isInstallingThaiPack && !state.isLoading,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF0E1316),
                            contentColor = Color(0xFF4FFFB0)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (state.isInstallingThaiPack) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = Color(0xFF4FFFB0)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.thai_pack_installing), fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.Default.Translate, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.thai_pack_install_btn), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Action Chips Bar
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AssistChip(
                onClick = { importZipLauncher.launch(arrayOf("application/zip", "application/octet-stream")) },
                label = { Text(stringResource(R.string.manager_import_zip)) },
                leadingIcon = { Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp)) }
            )
            AssistChip(
                onClick = { viewModel.checkUpdates() },
                enabled = !state.isCheckingUpdates,
                label = { Text(stringResource(R.string.manager_check_updates)) },
                leadingIcon = {
                    if (state.isCheckingUpdates) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.SystemUpdate, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                }
            )
            AssistChip(
                onClick = { showProfilesDialog = true },
                label = { Text(stringResource(R.string.manager_profiles)) },
                leadingIcon = { Icon(Icons.Default.CollectionsBookmark, contentDescription = null, modifier = Modifier.size(18.dp)) }
            )
            AssistChip(
                onClick = { showBackupDialog = true },
                label = { Text(stringResource(R.string.manager_backup_restore)) },
                leadingIcon = { Icon(Icons.Default.Backup, contentDescription = null, modifier = Modifier.size(18.dp)) }
            )
            if (state.storageMode == ModStorageMode.DIRECT_SHARED) {
                AssistChip(
                    onClick = { exportSmapiPackLauncher.launch("DewM-EnabledMods-ForSMAPI.zip") },
                    label = { Text(stringResource(R.string.manager_export_smapi_pack)) },
                    leadingIcon = { Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(18.dp)) }
                )
            }
        }

        // Status Feedback Banner
        state.statusMessage?.let { msg ->
            StardewCard(containerColor = MaterialTheme.colorScheme.primaryContainer) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { viewModel.clearStatusMessage() }) {
                        Text(stringResource(R.string.action_close))
                    }
                }
            }
        }

        // Search + Count Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = viewModel::updateSearchQuery,
                placeholder = { Text(stringResource(R.string.manager_search_hint)) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = stringResource(R.string.manager_enabled_count, state.enabledCount, state.mods.size),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (state.isLoading) {
            CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
        } else if (state.filteredMods.isEmpty()) {
            StardewCard {
                Text(
                    text = stringResource(R.string.manager_empty_mods),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(state.filteredMods, key = { it.folderUri }) { mod ->
                    InstalledModCard(
                        mod = mod,
                        onToggle = { enabled -> viewModel.toggleMod(mod, enabled) },
                        onDeleteClick = { modToDelete = mod },
                        onOpenUpdateUrl = { url ->
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            }
                        }
                    )
                }
            }
        }
    }

    // Folder Location Switcher Dialog
    if (showFolderDialog) {
        AlertDialog(
            onDismissRequest = { showFolderDialog = false },
            title = { Text(stringResource(R.string.manager_folder_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.manager_folder_dialog_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = {
                            showFolderDialog = false
                            viewModel.switchToDirectSharedFolder(AppConstants.DEFAULT_MODS_RELATIVE_PATH)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("/storage/emulated/0/${AppConstants.DEFAULT_MODS_RELATIVE_PATH} (Recommended)")
                    }
                    OutlinedButton(
                        onClick = {
                            showFolderDialog = false
                            viewModel.switchToDirectSharedFolder(AppConstants.LEGACY_MODS_RELATIVE_PATH)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("/storage/emulated/0/${AppConstants.LEGACY_MODS_RELATIVE_PATH}")
                    }
                    OutlinedButton(
                        onClick = {
                            showFolderDialog = false
                            openModsTreeLauncher.launch(viewModel.buildOpenModsTreeIntent())
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.manager_select_mods_folder))
                    }
                    if (state.hasDirectPermission) {
                        HorizontalDivider()
                        OutlinedButton(
                            onClick = {
                                showFolderDialog = false
                                syncToSmapiTreeLauncher.launch(viewModel.buildOpenModsTreeIntent())
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.manager_sync_to_smapi_saf))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showFolderDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }

    // Delete Confirmation Dialog
    modToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { modToDelete = null },
            title = { Text(stringResource(R.string.manager_delete_confirm_title)) },
            text = { Text(stringResource(R.string.manager_delete_confirm_body, target.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteMod(target)
                        modToDelete = null
                    }
                ) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { modToDelete = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    // Profiles Dialog
    if (showProfilesDialog) {
        var newProfileName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showProfilesDialog = false },
            title = { Text(stringResource(R.string.manager_profiles)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = newProfileName,
                        onValueChange = { newProfileName = it },
                        label = { Text(stringResource(R.string.manager_profile_name_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            if (newProfileName.isNotBlank()) {
                                viewModel.saveProfile(newProfileName)
                                newProfileName = ""
                            }
                        },
                        enabled = newProfileName.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.manager_profile_create))
                    }
                    HorizontalDivider()
                    state.profiles.forEach { profile ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(profile.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${profile.enabledUniqueIds.size} enabled mods",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = {
                                viewModel.applyProfile(profile)
                                showProfilesDialog = false
                            }) {
                                Text(stringResource(R.string.manager_profile_apply))
                            }
                            IconButton(onClick = { viewModel.deleteProfile(profile) }) {
                                Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showProfilesDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }

    // Backup & Restore Dialog
    if (showBackupDialog) {
        AlertDialog(
            onDismissRequest = { showBackupDialog = false },
            title = { Text(stringResource(R.string.manager_backup_restore)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            showBackupDialog = false
                            backupModsLauncher.launch("DewM-Mods-Backup.zip")
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.manager_backup_mods))
                    }
                    OutlinedButton(
                        onClick = {
                            showBackupDialog = false
                            restoreModsLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.manager_restore_mods))
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    if (!state.hasSavesPermission) {
                        OutlinedButton(
                            onClick = {
                                openSavesTreeLauncher.launch(viewModel.buildOpenSavesTreeIntent())
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.manager_select_saves_folder))
                        }
                    } else {
                        Button(
                            onClick = {
                                showBackupDialog = false
                                backupSavesLauncher.launch("DewM-Saves-Backup.zip")
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.manager_backup_saves))
                        }
                        OutlinedButton(
                            onClick = {
                                showBackupDialog = false
                                restoreSavesLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.manager_restore_saves))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBackupDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }
}

@Composable
private fun InstalledModCard(
    mod: InstalledMod,
    onToggle: (Boolean) -> Unit,
    onDeleteClick: () -> Unit,
    onOpenUpdateUrl: (String) -> Unit
) {
    StardewCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = mod.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (mod.isEnabled) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                Text(
                    text = "v${mod.version} • ${mod.author}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = mod.uniqueId,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = mod.isEnabled,
                onCheckedChange = onToggle
            )
            IconButton(onClick = onDeleteClick) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = stringResource(R.string.action_delete),
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }

        if (mod.description.isNotBlank()) {
            Text(
                text = mod.description,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        mod.availableUpdate?.let { update ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatusPill(
                    text = stringResource(R.string.manager_update_available, update.suggestedVersion),
                    severity = CheckSeverity.OK
                )
                if (!update.updateUrl.isNullOrBlank()) {
                    TextButton(onClick = { onOpenUpdateUrl(update.updateUrl) }) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.store_open_in_browser))
                    }
                }
            }
        }

        if (mod.issues.isNotEmpty()) {
            Spacer(modifier = Modifier.height(2.dp))
            mod.issues.forEach { issue ->
                val warningText = when (issue.type) {
                    ModIssueType.MISSING_DEPENDENCY ->
                        stringResource(R.string.manager_missing_dep, issue.targetUniqueId)
                    ModIssueType.DISABLED_DEPENDENCY ->
                        stringResource(R.string.manager_disabled_dep, issue.targetUniqueId)
                    ModIssueType.OUTDATED_DEPENDENCY ->
                        stringResource(
                            R.string.manager_outdated_dep,
                            issue.targetUniqueId,
                            issue.requiredVersion ?: ""
                        )
                    ModIssueType.DUPLICATE_UNIQUE_ID ->
                        stringResource(
                            R.string.manager_conflict_warning,
                            issue.relatedFolderName ?: issue.targetUniqueId
                        )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = warningText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}
