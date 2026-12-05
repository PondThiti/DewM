package com.stardewhub.app.ui.storage

import android.annotation.SuppressLint
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stardewhub.app.R
import com.stardewhub.app.core.storage.StoragePermissionManager

/**
 * Material 3 Compose gate for shared-storage "All files access".
 *
 * - Re-checks permission state automatically on [Lifecycle.Event.ON_RESUME] via [LifecycleEventEffect]
 *   so returning from system Settings with Back updates the UI immediately.
 * - On SDK < 23 or when access is already granted, renders [content] directly with no banner.
 * - When access is missing, shows an explanatory Material 3 Card banner (with "Open settings" and
 *   "Not now") and an explanation [AlertDialog] before navigating to Settings (or requesting legacy
 *   READ/WRITE_EXTERNAL_STORAGE runtime permissions on SDK <= 29).
 * - Tapping "Not now" or returning without granting keeps the banner visible and keeps [content]
 *   (and SAF fallback) fully usable.
 */
@SuppressLint("ObsoleteSdkInt")
@Composable
fun StorageAccessGate(
    viewModel: StorageViewModel,
    modifier: Modifier = Modifier,
    onUseSafFallback: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val hasAccess by viewModel.hasAccess.collectAsStateWithLifecycle()

    var showExplanationDialog by rememberSaveable { mutableStateOf(false) }
    var deferredByUser by rememberSaveable { mutableStateOf(false) }
    var attemptedGrant by rememberSaveable { mutableStateOf(false) }
    var legacyPermanentlyDenied by rememberSaveable { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refresh()
    }

    val legacyPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refresh()
        val stillMissing = !StoragePermissionManager.hasAllFilesAccess(context)
        if (stillMissing && !StoragePermissionManager.shouldShowLegacyRationale(context)) {
            legacyPermanentlyDenied = true
        }
    }

    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || hasAccess) {
        if (modifier == Modifier) {
            content()
        } else {
            Box(modifier = modifier) {
                content()
            }
        }
        return
    }

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        StoragePermissionBanner(
            compact = deferredByUser,
            showReturnedStillMissing = attemptedGrant,
            onOpenSettingsClick = { showExplanationDialog = true },
            onNotNowClick = { deferredByUser = true },
            onExpandDetailsClick = { deferredByUser = false },
            onUseSafFallback = onUseSafFallback
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            content()
        }
    }

    if (showExplanationDialog) {
        val isLegacyRuntime = StoragePermissionManager.usesLegacyRuntimePermissions()
        val bodyRes = when {
            !isLegacyRuntime -> R.string.storage_gate_dialog_body
            legacyPermanentlyDenied -> R.string.storage_gate_dialog_body_legacy_settings
            else -> R.string.storage_gate_dialog_body_legacy
        }
        val confirmRes = when {
            !isLegacyRuntime || legacyPermanentlyDenied -> R.string.storage_gate_dialog_confirm_settings
            else -> R.string.storage_gate_dialog_confirm_legacy
        }

        AlertDialog(
            onDismissRequest = { showExplanationDialog = false },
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
                        showExplanationDialog = false
                        attemptedGrant = true
                        if (StoragePermissionManager.usesLegacyRuntimePermissions() && !legacyPermanentlyDenied) {
                            val permissions = StoragePermissionManager.legacyStoragePermissions()
                            if (permissions.isNotEmpty()) {
                                legacyPermissionLauncher.launch(permissions)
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
                TextButton(
                    onClick = {
                        showExplanationDialog = false
                        deferredByUser = true
                    }
                ) {
                    Text(text = stringResource(R.string.storage_gate_btn_not_now))
                }
            }
        )
    }
}

@Composable
private fun StoragePermissionBanner(
    compact: Boolean,
    showReturnedStillMissing: Boolean,
    onOpenSettingsClick: () -> Unit,
    onNotNowClick: () -> Unit,
    onExpandDetailsClick: () -> Unit,
    onUseSafFallback: (() -> Unit)?
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = stringResource(R.string.storage_gate_banner_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }

            if (compact) {
                Text(
                    text = stringResource(R.string.storage_gate_compact_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(onClick = onOpenSettingsClick) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(R.string.storage_gate_btn_open_settings))
                    }
                    TextButton(onClick = onExpandDetailsClick) {
                        Text(text = stringResource(R.string.storage_gate_btn_show_details))
                    }
                    if (onUseSafFallback != null) {
                        TextButton(onClick = onUseSafFallback) {
                            Text(text = stringResource(R.string.storage_gate_btn_use_saf))
                        }
                    }
                }
            } else {
                Text(
                    text = stringResource(R.string.storage_gate_banner_why),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Text(
                    text = stringResource(R.string.storage_gate_banner_without),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Text(
                    text = stringResource(R.string.storage_gate_android_data_note),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                if (showReturnedStillMissing) {
                    Text(
                        text = stringResource(R.string.storage_gate_still_missing),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(onClick = onOpenSettingsClick) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(R.string.storage_gate_btn_open_settings))
                    }
                    OutlinedButton(onClick = onNotNowClick) {
                        Text(text = stringResource(R.string.storage_gate_btn_not_now))
                    }
                }

                if (onUseSafFallback != null) {
                    TextButton(onClick = onUseSafFallback) {
                        Text(text = stringResource(R.string.storage_gate_btn_use_saf))
                    }
                }
            }
        }
    }
}
