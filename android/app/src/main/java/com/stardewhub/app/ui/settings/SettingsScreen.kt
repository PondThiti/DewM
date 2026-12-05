package com.stardewhub.app.ui.settings

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stardewhub.app.BuildConfig
import com.stardewhub.app.R
import com.stardewhub.app.core.common.AppConstants
import com.stardewhub.app.core.preferences.AppLanguage
import com.stardewhub.app.core.preferences.AppThemeMode
import com.stardewhub.app.core.preferences.ModStorageMode
import com.stardewhub.app.ui.components.SectionHeader
import com.stardewhub.app.ui.components.StardewCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.feedbackMessage) {
        val msg = state.feedbackMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearFeedback()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Appearance & Language
            item {
                StardewCard {
                    SectionHeader(
                        title = stringResource(R.string.settings_appearance),
                        icon = Icons.Default.Palette
                    )
                    Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = state.settings.themeMode == AppThemeMode.SYSTEM,
                            onClick = { viewModel.setTheme(AppThemeMode.SYSTEM) },
                            label = { Text(stringResource(R.string.settings_theme_system)) }
                        )
                        FilterChip(
                            selected = state.settings.themeMode == AppThemeMode.LIGHT,
                            onClick = { viewModel.setTheme(AppThemeMode.LIGHT) },
                            label = { Text(stringResource(R.string.settings_theme_light)) }
                        )
                        FilterChip(
                            selected = state.settings.themeMode == AppThemeMode.DARK,
                            onClick = { viewModel.setTheme(AppThemeMode.DARK) },
                            label = { Text(stringResource(R.string.settings_theme_dark)) }
                        )
                    }

                    Text(stringResource(R.string.settings_language), style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = state.settings.language == AppLanguage.SYSTEM,
                            onClick = { viewModel.setLanguage(AppLanguage.SYSTEM) },
                            label = { Text(stringResource(R.string.settings_lang_system)) }
                        )
                        FilterChip(
                            selected = state.settings.language == AppLanguage.ENGLISH,
                            onClick = { viewModel.setLanguage(AppLanguage.ENGLISH) },
                            label = { Text(stringResource(R.string.settings_lang_en)) }
                        )
                        FilterChip(
                            selected = state.settings.language == AppLanguage.THAI,
                            onClick = { viewModel.setLanguage(AppLanguage.THAI) },
                            label = { Text(stringResource(R.string.settings_lang_th)) }
                        )
                    }
                }
            }

            // 2. Android 11+ Mods Folder & Web Browser Session (No API Key Needed!)
            item {
                StardewCard {
                    SectionHeader(
                        title = stringResource(R.string.settings_mods_browser_section),
                        icon = Icons.Default.FolderOpen
                    )
                    Text(
                        text = stringResource(R.string.settings_mods_folder_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = state.activeModsFullPath,
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = state.settings.modStorageMode == ModStorageMode.DIRECT_SHARED &&
                                state.settings.directModsRelativePath == AppConstants.DEFAULT_MODS_RELATIVE_PATH,
                            onClick = { viewModel.selectDirectModsFolder(AppConstants.DEFAULT_MODS_RELATIVE_PATH) },
                            label = { Text("DewM/Mods") }
                        )
                        FilterChip(
                            selected = state.settings.modStorageMode == ModStorageMode.DIRECT_SHARED &&
                                state.settings.directModsRelativePath == AppConstants.LEGACY_MODS_RELATIVE_PATH,
                            onClick = { viewModel.selectDirectModsFolder(AppConstants.LEGACY_MODS_RELATIVE_PATH) },
                            label = { Text("StardewValley/Mods") }
                        )
                    }
                    OutlinedButton(
                        onClick = { viewModel.clearBrowserSession() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.settings_clear_browser_cookies))
                    }
                }
            }

            // 3. MiniDew Mod Loader Engine (No SMAPI required)
            item {
                StardewCard {
                    SectionHeader(
                        title = stringResource(R.string.settings_smapi_section),
                        icon = Icons.Default.Code
                    )
                    AboutInfoRow(
                        label = "Loader APK",
                        value = "${AppConstants.MINIDEW_APP_NAME} v${AppConstants.MINIDEW_VERSION_NAME}",
                        highlight = true
                    )
                    AboutInfoRow(
                        label = "Engine",
                        value = "MinimalModLoader v${AppConstants.MINIDEW_ENGINE_VERSION}",
                        monospace = true
                    )
                    AboutInfoRow(
                        label = "Package",
                        value = AppConstants.MINIDEW_PACKAGE,
                        monospace = true
                    )
                    AboutInfoRow(
                        label = "Builds Folder",
                        value = "/${AppConstants.DEFAULT_BUILDS_RELATIVE_PATH}",
                        monospace = true
                    )
                }
            }

            // 4. Storage & Onboarding
            item {
                StardewCard {
                    SectionHeader(
                        title = stringResource(R.string.settings_storage_section),
                        icon = Icons.Default.Storage
                    )
                    OutlinedButton(
                        onClick = { viewModel.clearStoreCache() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.settings_clear_cache))
                    }
                    OutlinedButton(
                        onClick = { viewModel.replayOnboarding() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.settings_replay_onboarding))
                    }
                }
            }

            // 5. About DewM (by NomeDesu)
            item {
                StardewCard {
                    SectionHeader(
                        title = stringResource(R.string.settings_about_section),
                        icon = Icons.Default.Info
                    )
                    AboutInfoRow(
                        label = stringResource(R.string.settings_app_name_label),
                        value = AppConstants.APP_NAME,
                        highlight = true
                    )
                    AboutInfoRow(
                        label = stringResource(R.string.settings_developer_label),
                        value = AppConstants.DEVELOPER_NAME,
                        highlight = true
                    )
                    AboutInfoRow(
                        label = stringResource(R.string.settings_app_version),
                        value = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                        highlight = true
                    )
                    AboutInfoRow(
                        label = stringResource(R.string.settings_package_id),
                        value = BuildConfig.APPLICATION_ID,
                        monospace = true
                    )
                    AboutInfoRow(
                        label = "GitHub",
                        value = "PondThiti/DewM",
                        monospace = true
                    )
                    AboutInfoRow(
                        label = stringResource(R.string.settings_build_type),
                        value = BuildConfig.BUILD_TYPE
                    )
                }
            }
        }
    }
}

@Composable
private fun AboutInfoRow(
    label: String,
    value: String,
    highlight: Boolean = false,
    monospace: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
            fontWeight = if (highlight) FontWeight.SemiBold else FontWeight.Normal,
            color = if (highlight) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurface
            }
        )
    }
}
