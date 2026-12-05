package com.stardewhub.app.ui.storage

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ManageSearch
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.stardewhub.app.R
import com.stardewhub.app.core.storage.FileDemoRepository
import com.stardewhub.app.core.storage.FileOpResult
import com.stardewhub.app.domain.model.CheckSeverity
import com.stardewhub.app.ui.components.StardewCard
import com.stardewhub.app.ui.components.StatusPill
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject

data class FileDemoLogEntry(
    val id: Long,
    val timestamp: String,
    val action: String,
    val success: Boolean,
    val message: String,
    val detail: String? = null
)

data class FileDemoUiState(
    val pathsSummary: String = "",
    val isBusy: Boolean = false,
    val logs: List<FileDemoLogEntry> = emptyList()
)

@HiltViewModel
class FileDemoViewModel @Inject constructor(
    private val repository: FileDemoRepository
) : ViewModel() {

    private val idCounter = AtomicLong(1L)

    private val _uiState = MutableStateFlow(
        FileDemoUiState(pathsSummary = repository.previewPathsSummary())
    )
    val uiState: StateFlow<FileDemoUiState> = _uiState.asStateFlow()

    fun runCreateTestModFolder() = runAction("Create TestMod") {
        when (val result = repository.createTestModFolder()) {
            is FileOpResult.Success -> appendLog(
                action = "Create TestMod",
                success = true,
                message = result.message
            )
            is FileOpResult.Failure -> appendLog(
                action = "Create TestMod",
                success = false,
                message = result.message
            )
        }
    }

    fun runWriteAndReadManifest() = runAction("Write & Read manifest.json") {
        when (val result = repository.writeAndReadManifest()) {
            is FileOpResult.Success -> appendLog(
                action = "Write & Read manifest.json",
                success = true,
                message = result.message,
                detail = result.data.content
            )
            is FileOpResult.Failure -> appendLog(
                action = "Write & Read manifest.json",
                success = false,
                message = result.message
            )
        }
    }

    fun runBackupTestMod() = runAction("Copy Backup") {
        when (val result = repository.backupTestModToDownloads()) {
            is FileOpResult.Success -> appendLog(
                action = "Copy Backup",
                success = true,
                message = result.message,
                detail = "From: ${result.data.sourcePath}\nTo: ${result.data.destinationPath}"
            )
            is FileOpResult.Failure -> appendLog(
                action = "Copy Backup",
                success = false,
                message = result.message
            )
        }
    }

    fun runScanModsFolder() = runAction("Scan Mods") {
        when (val result = repository.scanModsFolder()) {
            is FileOpResult.Success -> {
                val detail = if (result.data.isEmpty()) {
                    "(No folders with manifest.json found)"
                } else {
                    result.data.joinToString("\n") { mod ->
                        val meta = listOfNotNull(
                            mod.modName,
                            mod.modVersion?.let { "v$it" },
                            mod.uniqueId?.let { "[$it]" }
                        ).joinToString(" ")
                        if (meta.isNotBlank()) {
                            "• ${mod.relativePath} — $meta"
                        } else {
                            "• ${mod.relativePath}"
                        }
                    }
                }
                appendLog(
                    action = "Scan Mods",
                    success = true,
                    message = result.message,
                    detail = detail
                )
            }
            is FileOpResult.Failure -> appendLog(
                action = "Scan Mods",
                success = false,
                message = result.message
            )
        }
    }

    fun clearLogs() {
        _uiState.update { it.copy(logs = emptyList()) }
    }

    private fun runAction(label: String, block: suspend () -> Unit) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            try {
                block()
            } catch (e: Exception) {
                appendLog(
                    action = label,
                    success = false,
                    message = "${e.javaClass.simpleName}: ${e.message}"
                )
            } finally {
                _uiState.update { it.copy(isBusy = false) }
            }
        }
    }

    private fun appendLog(
        action: String,
        success: Boolean,
        message: String,
        detail: String? = null
    ) {
        val timestamp = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
        val entry = FileDemoLogEntry(
            id = idCounter.getAndIncrement(),
            timestamp = timestamp,
            action = action,
            success = success,
            message = message,
            detail = detail
        )
        _uiState.update { it.copy(logs = it.logs + entry) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileDemoScreen(
    onBack: () -> Unit,
    storageViewModel: StorageViewModel = hiltViewModel(),
    demoViewModel: FileDemoViewModel = hiltViewModel()
) {
    val hasAccess by storageViewModel.hasAccess.collectAsStateWithLifecycle()
    val uiState by demoViewModel.uiState.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()

    LaunchedEffect(uiState.logs.size) {
        if (uiState.logs.isNotEmpty()) {
            // Scroll to the newest log entry at the bottom of the list
            val lastIndex = listState.layoutInfo.totalItemsCount - 1
            if (lastIndex >= 0) {
                listState.animateScrollToItem(lastIndex)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.file_demo_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_close)
                        )
                    }
                },
                actions = {
                    if (uiState.logs.isNotEmpty()) {
                        IconButton(onClick = demoViewModel::clearLogs) {
                            Icon(
                                imageVector = Icons.Default.DeleteSweep,
                                contentDescription = stringResource(R.string.file_demo_log_clear)
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        StorageAccessGate(
            viewModel = storageViewModel,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            onUseSafFallback = onBack
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    StardewCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.file_demo_paths_title),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f)
                            )
                            StatusPill(
                                text = if (hasAccess) {
                                    stringResource(R.string.status_ok)
                                } else {
                                    stringResource(R.string.status_missing)
                                },
                                severity = if (hasAccess) CheckSeverity.OK else CheckSeverity.WARNING
                            )
                        }
                        Text(
                            text = stringResource(
                                if (hasAccess) {
                                    R.string.file_demo_status_granted
                                } else {
                                    R.string.file_demo_status_denied
                                }
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (hasAccess) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        Text(
                            text = uiState.pathsSummary,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = stringResource(R.string.storage_gate_android_data_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                item {
                    StardewCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.file_demo_actions_title),
                                style = MaterialTheme.typography.titleMedium
                            )
                            if (uiState.isBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            }
                        }

                        Button(
                            onClick = demoViewModel::runCreateTestModFolder,
                            enabled = !uiState.isBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = stringResource(R.string.file_demo_action_create_dir))
                        }

                        Button(
                            onClick = demoViewModel::runWriteAndReadManifest,
                            enabled = !uiState.isBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = stringResource(R.string.file_demo_action_write_read))
                        }

                        OutlinedButton(
                            onClick = demoViewModel::runBackupTestMod,
                            enabled = !uiState.isBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.FolderCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = stringResource(R.string.file_demo_action_copy_backup))
                        }

                        OutlinedButton(
                            onClick = demoViewModel::runScanModsFolder,
                            enabled = !uiState.isBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ManageSearch, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = stringResource(R.string.file_demo_action_scan_mods))
                        }
                    }
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Backup,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.file_demo_log_title),
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        if (uiState.logs.isNotEmpty()) {
                            TextButton(onClick = demoViewModel::clearLogs) {
                                Text(text = stringResource(R.string.file_demo_log_clear))
                            }
                        }
                    }
                }

                if (uiState.logs.isEmpty()) {
                    item {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 96.dp),
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.file_demo_log_empty),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    items(uiState.logs, key = { it.id }) { entry ->
                        FileDemoLogCard(entry = entry)
                    }
                }
            }
        }
    }
}

@Composable
private fun FileDemoLogCard(entry: FileDemoLogEntry) {
    val containerColor = if (entry.success) {
        MaterialTheme.colorScheme.surface
    } else {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
    }
    val statusColor = if (entry.success) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.error
    }

    StardewCard(containerColor = containerColor) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "[${if (entry.success) "OK" else "FAIL"}] ${entry.action}",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = statusColor,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = entry.timestamp,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            text = entry.message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        if (!entry.detail.isNullOrBlank()) {
            HorizontalDivider()
            Text(
                text = entry.detail,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
