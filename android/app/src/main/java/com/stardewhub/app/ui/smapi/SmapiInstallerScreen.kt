package com.stardewhub.app.ui.smapi

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stardewhub.app.R
import com.stardewhub.app.core.common.AppConstants
import com.stardewhub.app.core.storage.StoragePermissionManager
import com.stardewhub.app.domain.model.CheckSeverity
import com.stardewhub.app.domain.model.GameArchiveFormat
import com.stardewhub.app.domain.model.GameSourceType
import com.stardewhub.app.domain.model.PatchStage
import com.stardewhub.app.ui.components.SectionHeader
import com.stardewhub.app.ui.components.StardewCard
import com.stardewhub.app.ui.components.StatusPill

@Composable
fun SmapiInstallerScreen(
    onOpenLogViewer: () -> Unit,
    viewModel: SmapiInstallerViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val pickGameFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.data?.let { viewModel.onGameFilePicked(it) }
        }
    }

    val pickLocalSmapiLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.installLocalSmapiApk(uri)
        }
    }

    // Refresh detection when returning from Google Play, Unknown Sources settings, or PackageInstaller
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Handle Android PackageInstaller user confirmation intent
    LaunchedEffect(Unit) {
        viewModel.confirmInstallIntent.collect { confirmIntent ->
            confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(confirmIntent) }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. 3-Tier Game Detection Card (Installed App / Storage Scan / SAF File — never bundles APK)
        item {
            if (!state.gameStatus.hasGameSource) {
                StardewCard(containerColor = MaterialTheme.colorScheme.errorContainer) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.smapi_game_not_installed_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                    Text(
                        text = stringResource(R.string.smapi_game_not_installed_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )

                    if (state.gameStatus.storageScanPermissionMissing) {
                        Text(
                            text = stringResource(R.string.smapi_scan_perm_hint),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }

                    state.gameSelectionFeedback?.let { feedback ->
                        Text(
                            text = feedback,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (state.gameSelectionError) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onErrorContainer
                            }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { viewModel.scanStorageForGame() },
                            enabled = !state.isScanningGame,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (state.isScanningGame) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (state.isScanningGame) {
                                    stringResource(R.string.smapi_scanning_storage)
                                } else {
                                    stringResource(R.string.smapi_scan_storage)
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = { pickGameFileLauncher.launch(viewModel.buildOpenGameFileIntent()) },
                            enabled = !state.isScanningGame,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.smapi_pick_game_file),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { runCatching { context.startActivity(viewModel.buildPlayStoreIntent()) } },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.ShoppingCart, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.smapi_buy_play_store),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (state.gameStatus.storageScanPermissionMissing) {
                            TextButton(
                                onClick = { StoragePermissionManager.openSettings(context) }
                            ) {
                                Text(stringResource(R.string.action_open_settings))
                            }
                        }
                    }
                }
            } else {
                val sourceLabel = when (state.gameStatus.sourceType) {
                    GameSourceType.INSTALLED_PACKAGE -> stringResource(R.string.smapi_game_source_installed)
                    GameSourceType.LOCAL_ARCHIVE -> stringResource(R.string.smapi_game_source_storage)
                    GameSourceType.SAF_DOCUMENT -> stringResource(R.string.smapi_game_source_saf)
                    GameSourceType.NONE -> ""
                }
                val layoutLabel = when (state.gameStatus.archiveFormat) {
                    GameArchiveFormat.SPLIT_APK_SET -> "Split APKs"
                    GameArchiveFormat.BUNDLE_APKS -> ".apks Bundle"
                    GameArchiveFormat.BUNDLE_XAPK -> ".xapk Bundle"
                    GameArchiveFormat.APK -> "Universal APK"
                }

                StardewCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.smapi_game_detected),
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        StatusPill(
                            text = if (state.gameStatus.isSmapiInstalled) "SMAPI OK" else sourceLabel,
                            severity = if (state.gameStatus.isSmapiInstalled) CheckSeverity.OK else CheckSeverity.WARNING
                        )
                    }

                    Text(
                        text = stringResource(
                            R.string.smapi_game_version,
                            state.gameStatus.gameVersionName ?: "Unknown",
                            state.gameStatus.gameVersionCode
                        ),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = stringResource(R.string.smapi_game_source_label, sourceLabel),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    state.gameStatus.sourceLocationDisplay?.let { loc ->
                        Text(
                            text = stringResource(R.string.smapi_game_location_label, loc),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = stringResource(
                            R.string.smapi_split_apks_info,
                            state.gameStatus.totalApkCount,
                            layoutLabel
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = if (state.gameStatus.isSmapiInstalled) {
                            stringResource(
                                R.string.smapi_installed_status,
                                "${state.gameStatus.smapiVersionName ?: ""} (${state.gameStatus.smapiPackageName})"
                            )
                        } else {
                            stringResource(R.string.smapi_not_installed_status)
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )

                    if (state.gameStatus.discoveredCandidates.size > 1) {
                        Text(
                            text = stringResource(
                                R.string.smapi_multiple_sources_title,
                                state.gameStatus.discoveredCandidates.size
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            state.gameStatus.discoveredCandidates.forEach { cand ->
                                val selected = state.gameStatus.selectedCandidate?.id == cand.id
                                val tag = when (cand.sourceType) {
                                    GameSourceType.INSTALLED_PACKAGE -> stringResource(R.string.smapi_game_source_installed)
                                    GameSourceType.LOCAL_ARCHIVE -> cand.displayName
                                    GameSourceType.SAF_DOCUMENT -> "SAF: ${cand.displayName}"
                                    GameSourceType.NONE -> cand.displayName
                                }
                                FilterChip(
                                    selected = selected,
                                    onClick = { viewModel.selectGameCandidate(cand) },
                                    label = {
                                        Text(
                                            text = "$tag (v${cand.versionName ?: "?"})",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                )
                            }
                        }
                    }

                    state.gameSelectionFeedback?.let { feedback ->
                        Text(
                            text = feedback,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (state.gameSelectionError) {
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
                            onClick = { viewModel.scanStorageForGame() },
                            enabled = !state.isScanningGame,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (state.isScanningGame) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.smapi_scan_storage),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = { pickGameFileLauncher.launch(viewModel.buildOpenGameFileIntent()) },
                            enabled = !state.isScanningGame,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.smapi_pick_game_file),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (state.gameStatus.isCustomSourceActive) {
                        TextButton(onClick = { viewModel.clearCustomGameSource() }) {
                            Text(stringResource(R.string.smapi_clear_custom_source))
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (state.gameStatus.isSmapiInstalled) {
                            Button(
                                onClick = {
                                    viewModel.buildLaunchSmapiIntent()?.let { runCatching { context.startActivity(it) } }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.smapi_launch_game))
                            }
                        }
                        OutlinedButton(
                            onClick = onOpenLogViewer,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.smapi_view_log))
                        }
                    }
                }
            }
        }

        // 2. Install Unknown Apps permission warning if missing
        if (!state.canInstallUnknownApps) {
            item {
                StardewCard(containerColor = MaterialTheme.colorScheme.tertiaryContainer) {
                    Text(
                        text = stringResource(R.string.smapi_install_perm_required),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                    Button(
                        onClick = { runCatching { context.startActivity(viewModel.buildUnknownSourcesIntent()) } }
                    ) {
                        Text(stringResource(R.string.action_grant))
                    }
                }
            }
        }

        // 3. GitHub Release Source & Check
        item {
            StardewCard {
                SectionHeader(
                    title = stringResource(R.string.smapi_latest_release),
                    icon = Icons.Default.Download
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = state.repoUrl.equals(AppConstants.DEFAULT_SMAPI_LOADER_REPO, ignoreCase = true),
                        onClick = { viewModel.selectPresetRepo(AppConstants.DEFAULT_SMAPI_LOADER_REPO) },
                        label = { Text("SMAPI Launcher APK") }
                    )
                    FilterChip(
                        selected = state.repoUrl.equals(AppConstants.DEFAULT_SMAPI_CORE_REPO, ignoreCase = true),
                        onClick = { viewModel.selectPresetRepo(AppConstants.DEFAULT_SMAPI_CORE_REPO) },
                        label = { Text("SMAPI 1.6 Core ZIP") }
                    )
                }
                OutlinedTextField(
                    value = state.repoUrl,
                    onValueChange = viewModel::updateRepoUrl,
                    label = { Text(stringResource(R.string.smapi_repo_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { viewModel.saveAndFetchLatestRelease() },
                        enabled = !state.isLoadingRelease,
                        modifier = Modifier.weight(1f)
                    ) {
                        if (state.isLoadingRelease) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.smapi_check_release))
                    }
                    OutlinedButton(
                        onClick = {
                            pickLocalSmapiLauncher.launch(
                                arrayOf("application/vnd.android.package-archive", "application/octet-stream", "*/*")
                            )
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.smapi_install_local_apk),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                state.releaseError?.let { error ->
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                state.latestRelease?.let { rel ->
                    Text(
                        text = "${rel.releaseName} (${rel.tagName})",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    rel.primaryAssetName?.let { asset ->
                        Text(
                            text = "Asset: $asset (${rel.primaryAssetSizeBytes / 1024} KB)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (rel.body.isNotBlank()) {
                        Text(
                            text = rel.body.take(360),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (state.versionMismatchWarning) {
                    Text(
                        text = stringResource(
                            R.string.smapi_version_mismatch,
                            state.gameStatus.gameVersionName ?: "?",
                            state.latestRelease?.tagName ?: "?"
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        // 4. Patch / Repair / Uninstall Actions & Progress
        item {
            val isRunning = state.patchProgress.stage !in setOf(
                PatchStage.IDLE,
                PatchStage.COMPLETED,
                PatchStage.FAILED
            )
            StardewCard {
                SectionHeader(
                    title = stringResource(R.string.smapi_progress_title),
                    icon = Icons.Default.Build
                )

                Button(
                    onClick = { viewModel.startPatchAndInstall(isRepair = false) },
                    enabled = state.gameStatus.hasGameSource && !isRunning,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.smapi_install_patch))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { viewModel.startPatchAndInstall(isRepair = true) },
                        enabled = state.gameStatus.hasGameSource && !isRunning,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.smapi_repair))
                    }
                    if (state.gameStatus.isSmapiInstalled) {
                        OutlinedButton(
                            onClick = {
                                viewModel.buildUninstallSmapiIntent()?.let { runCatching { context.startActivity(it) } }
                            },
                            enabled = !isRunning,
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.smapi_uninstall))
                        }
                    }
                }

                if (state.patchProgress.stage != PatchStage.IDLE) {
                    Spacer(modifier = Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { state.patchProgress.progressPercent / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "${state.patchProgress.stage.name}: ${state.patchProgress.currentDetail}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    state.patchProgress.errorMessage?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    if (state.patchProgress.stage == PatchStage.INSTALLING_APK) {
                        OutlinedButton(onClick = { viewModel.resetPatchProgress() }) {
                            Text(stringResource(R.string.action_cancel))
                        }
                    }
                }
            }
        }

        // 5. Step-by-step live installer logs
        item {
            StardewCard {
                SectionHeader(
                    title = stringResource(R.string.smapi_logs_title),
                    icon = Icons.Default.Terminal
                )
                val logScroll = rememberScrollState()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 260.dp)
                        .background(
                            MaterialTheme.colorScheme.surfaceVariant,
                            RoundedCornerShape(8.dp)
                        )
                        .verticalScroll(logScroll)
                        .padding(10.dp)
                ) {
                    if (state.patchProgress.logs.isEmpty()) {
                        Text(
                            text = stringResource(R.string.smapi_no_logs),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        state.patchProgress.logs.forEach { line ->
                            Text(
                                text = line,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (line.contains("ERROR", ignoreCase = true)) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
