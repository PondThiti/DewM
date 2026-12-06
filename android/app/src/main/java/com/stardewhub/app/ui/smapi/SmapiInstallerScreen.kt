package com.stardewhub.app.ui.smapi

import android.app.Activity
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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
import java.io.File

private val MiniDewObsidian = Color(0xFF0E1316)
private val MiniDewMint = Color(0xFF4FFFB0)
private val MiniDewMintSoft = Color(0xFF98FFD4)
private val MiniDewBorder = Color(0xFF233B34)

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

    val pickLocalMiniDewLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.installLocalMiniDewApk(uri)
        }
    }

    val pickLocalSmapiZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.stageLocalSmapiZipAndSendToMiniDew(uri)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        viewModel.confirmInstallIntent.collect { confirmIntent ->
            confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(confirmIntent) }
        }
    }

    val isRunning = state.patchProgress.stage !in setOf(
        PatchStage.IDLE,
        PatchStage.COMPLETED,
        PatchStage.FAILED
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 0. MiniDew Brand Hero Card (Black & Mint Chicken — Standalone Mod Runner)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MiniDewObsidian),
                border = BorderStroke(1.2.dp, MiniDewBorder),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Image(
                            painter = painterResource(R.drawable.minidew_logo),
                            contentDescription = "MiniDew Black & Mint Chicken Logo",
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .border(1.5.dp, MiniDewMint, RoundedCornerShape(16.dp))
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = AppConstants.MINIDEW_APP_NAME,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MiniDewMint
                                )
                                StatusPill(
                                    text = if (state.gameStatus.isSmapiInstalled) "INSTALLED" else "READY",
                                    severity = if (state.gameStatus.isSmapiInstalled) CheckSeverity.OK else CheckSeverity.WARNING
                                )
                            }
                            Text(
                                text = stringResource(R.string.minidew_hero_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MiniDewMintSoft
                            )
                            Text(
                                text = "${AppConstants.MINIDEW_PACKAGE} • v${AppConstants.MINIDEW_VERSION_NAME} • ${state.activeModsCount} active mod(s)",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = Color(0xFF8AA89E)
                            )
                        }
                    }

                    Text(
                        text = stringResource(R.string.minidew_hero_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFCEE3DC)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (state.gameStatus.isSmapiInstalled) {
                            Button(
                                onClick = {
                                    viewModel.buildLaunchMiniDewIntent()?.let { runCatching { context.startActivity(it) } }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MiniDewMint,
                                    contentColor = MiniDewObsidian
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.smapi_launch_game), fontWeight = FontWeight.Bold)
                            }
                        }
                        OutlinedButton(
                            onClick = onOpenLogViewer,
                            border = BorderStroke(1.dp, MiniDewBorder),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(18.dp), tint = MiniDewMintSoft)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.smapi_view_log), color = MiniDewMintSoft)
                        }
                    }
                }
            }
        }

        // 1. Install Unknown Apps warning if missing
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

        // 2. STEP 1 — Install MiniDew Mod Runner APK
        item {
            StardewCard {
                SectionHeader(
                    title = stringResource(R.string.smapi_progress_title),
                    icon = Icons.Default.Build
                )

                Text(
                    text = stringResource(R.string.minidew_builder_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Button(
                    onClick = { viewModel.startBuildAndInstallMiniDew(isRepair = false) },
                    enabled = !isRunning,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MiniDewObsidian,
                        contentColor = MiniDewMint
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.smapi_install_patch), fontWeight = FontWeight.Bold)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { viewModel.startBuildAndInstallMiniDew(isRepair = true) },
                        enabled = !isRunning,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.smapi_repair), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = {
                            pickLocalMiniDewLauncher.launch(
                                arrayOf("application/vnd.android.package-archive", "application/octet-stream", "*/*")
                            )
                        },
                        enabled = !isRunning,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.smapi_install_local_apk), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                if (state.gameStatus.isSmapiInstalled) {
                    OutlinedButton(
                        onClick = {
                            viewModel.buildUninstallMiniDewIntent()?.let { runCatching { context.startActivity(it) } }
                        },
                        enabled = !isRunning,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.smapi_uninstall))
                    }
                }
            }
        }

        // 3. STEP 2 — Download SMAPI API (.zip) from Web & Send to MiniDew
        item {
            StardewCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SectionHeader(
                        title = stringResource(R.string.smapi_api_web_title),
                        icon = Icons.Default.CloudDownload
                    )
                    IconButton(
                        onClick = { viewModel.fetchSmapiApiReleases() },
                        enabled = !state.isLoadingReleases
                    ) {
                        if (state.isLoadingReleases) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.action_refresh))
                        }
                    }
                }

                Text(
                    text = stringResource(R.string.smapi_api_web_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Built-in offline SMAPI 4.5.2.1 (SDV 1.6.15.3 / Android 11+)
                Button(
                    onClick = { viewModel.installBundledSmapiAndSendToMiniDew() },
                    enabled = !isRunning,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MiniDewObsidian,
                        contentColor = MiniDewMint
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.smapi_api_install_bundled),
                        fontWeight = FontWeight.Bold
                    )
                }

                state.releasesError?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                if (state.smapiReleases.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        state.smapiReleases.forEach { rel ->
                            val selected = state.selectedSmapiRelease?.tagName == rel.tagName
                            val hasDirectZip = !rel.primaryAssetUrl.isNullOrBlank()
                            val labelText = if (hasDirectZip) {
                                "${rel.tagName} (${rel.primaryAssetSizeBytes / 1024} KB)"
                            } else {
                                "${rel.tagName} (Web)"
                            }
                            FilterChip(
                                selected = selected,
                                onClick = { viewModel.selectSmapiRelease(rel) },
                                label = {
                                    Text(
                                        text = labelText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            )
                        }
                    }
                }

                val selectedRel = state.selectedSmapiRelease
                val hasDirectDownload = !selectedRel?.primaryAssetUrl.isNullOrBlank()

                OutlinedButton(
                    onClick = {
                        if (hasDirectDownload) {
                            viewModel.downloadSmapiApiAndSendToMiniDew()
                        } else {
                            val url = selectedRel?.htmlUrl ?: AppConstants.SMAPI_API_RELEASES_URL
                            runCatching { context.startActivity(viewModel.buildOpenSmapiWebUrlIntent(url)) }
                        }
                    },
                    enabled = !isRunning && !state.isLoadingReleases,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = if (hasDirectDownload) Icons.Default.CloudDownload else Icons.Default.OpenInBrowser,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (hasDirectDownload) {
                            stringResource(R.string.smapi_api_download_send)
                        } else {
                            stringResource(R.string.smapi_api_open_web)
                        },
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(viewModel.buildOpenSmapiWebUrlIntent(AppConstants.SMAPI_API_RELEASES_URL))
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.smapi_api_open_web_short),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            pickLocalSmapiZipLauncher.launch(
                                arrayOf("application/zip", "application/octet-stream", "*/*")
                            )
                        },
                        enabled = !isRunning,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.smapi_api_pick_zip),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (state.stagedSmapiZipPaths.isNotEmpty()) {
                    val latestPath = state.stagedSmapiZipPaths.first()
                    val latestName = File(latestPath).name
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp))
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.smapi_api_staged_ready),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = latestName,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                val intent = viewModel.buildSendSmapiZipToMiniDewIntent(latestPath)
                                if (intent != null) {
                                    runCatching { context.startActivity(intent) }
                                } else {
                                    Toast.makeText(
                                        context,
                                        "Install MiniDew APK first (Step 1).",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.Send, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.smapi_api_send_minidew))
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
                        text = "${state.patchProgress.progressPercent}% — ${state.patchProgress.currentDetail}",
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

        // 3.5. STEP 3 — Built-in Offline Thai Mod Pack (Content Patcher + Thai Font Adjuster + Stardew Valley - THAI)
        item {
            val pack = state.thaiPackStatus
            StardewCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SectionHeader(
                        title = stringResource(R.string.thai_pack_step_title),
                        icon = Icons.Default.Translate
                    )
                    StatusPill(
                        text = when {
                            pack.allReady -> "READY ${pack.enabledCount}/${pack.totalCount}"
                            pack.allInstalled && pack.disabledCount > 0 -> "DISABLED"
                            pack.installedCount > 0 -> "${pack.installedCount}/${pack.totalCount}"
                            else -> "OFFLINE"
                        },
                        severity = if (pack.allReady) CheckSeverity.OK else CheckSeverity.WARNING
                    )
                }

                Text(
                    text = stringResource(R.string.thai_pack_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(R.string.thai_pack_in_game_tip),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )

                state.thaiPackFeedback?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.thaiPackError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )
                }

                if (!state.hasModsStorageAccess) {
                    Text(
                        text = stringResource(R.string.thai_pack_grant_storage_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = { StoragePermissionManager.openSettings(context) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.manager_grant_direct_access))
                    }
                } else if (pack.allReady) {
                    OutlinedButton(
                        onClick = { viewModel.installBundledThaiModPack() },
                        enabled = !state.isInstallingThaiPack && !isRunning,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (state.isInstallingThaiPack) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.thai_pack_installing))
                        } else {
                            Icon(Icons.Default.Translate, contentDescription = null, modifier = Modifier.size(18.dp))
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
                            enabled = !state.isInstallingThaiPack && !isRunning,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MiniDewObsidian,
                                contentColor = MiniDewMint
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.thai_pack_enable_all_btn), fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { viewModel.installBundledThaiModPack() },
                            enabled = !state.isInstallingThaiPack && !isRunning
                        ) {
                            Text(stringResource(R.string.smapi_repair))
                        }
                    }
                } else {
                    Button(
                        onClick = { viewModel.installBundledThaiModPack() },
                        enabled = !state.isInstallingThaiPack && !isRunning,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MiniDewObsidian,
                            contentColor = MiniDewMint
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (state.isInstallingThaiPack) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MiniDewMint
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

        // 4. 3-Tier Game Detection Card (Installed App / Storage Scan / SAF)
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
                            text = if (state.gameStatus.isSmapiInstalled) "MiniDew OK" else sourceLabel,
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
                                "v${state.gameStatus.smapiVersionName ?: AppConstants.MINIDEW_VERSION_NAME} (${state.gameStatus.smapiPackageName})"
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
                }
            }
        }

        // 5. Universal Device & 16KB APK Compatibility Report
        state.compatReport?.let { report ->
            item {
                val container = if (report.criticalIssues.isNotEmpty()) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                }
                StardewCard(containerColor = container) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SectionHeader(
                            title = stringResource(R.string.minidew_compat_title),
                            icon = Icons.Default.Shield
                        )
                        StatusPill(
                            text = when {
                                report.criticalIssues.isNotEmpty() -> "CRASH RISK"
                                report.warnings.isNotEmpty() -> "ADVISORY"
                                else -> "16KB SAFE"
                            },
                            severity = when {
                                report.criticalIssues.isNotEmpty() -> CheckSeverity.ERROR
                                report.warnings.isNotEmpty() -> CheckSeverity.WARNING
                                else -> CheckSeverity.OK
                            }
                        )
                    }
                    Text(
                        text = "arm64 .so: ${report.arm64LibCount} | ELF <16KB: ${report.elfUnder16KbLibs.size} | Compressed: ${report.compressedNativeLibs.size} | ZIP unaligned: ${report.unaligned16KbZipCount} | Page: ${report.devicePageSizeBytes / 1024}KB",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace
                    )
                    report.criticalIssues.forEach { issue ->
                        Text(
                            text = "• $issue",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    report.warnings.forEach { warn ->
                        Text(
                            text = "• $warn",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (report.criticalIssues.isEmpty() && report.warnings.isEmpty()) {
                        Text(
                            text = stringResource(R.string.minidew_compat_all_ok),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        // 6. Live Installer & SMAPI Download Logs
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
                            MiniDewObsidian,
                            RoundedCornerShape(8.dp)
                        )
                        .verticalScroll(logScroll)
                        .padding(10.dp)
                ) {
                    if (state.patchProgress.logs.isEmpty()) {
                        Text(
                            text = stringResource(R.string.smapi_no_logs),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFF8AA89E)
                        )
                    } else {
                        state.patchProgress.logs.forEach { line ->
                            Text(
                                text = line,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelMedium,
                                color = when {
                                    line.contains("ERROR", ignoreCase = true) -> Color(0xFFFF6B6B)
                                    line.contains("WARNING", ignoreCase = true) -> Color(0xFFFFD166)
                                    line.contains("DONE", ignoreCase = true) -> MiniDewMint
                                    else -> Color(0xFFDDEEE6)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
