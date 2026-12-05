package com.stardewhub.app.ui.store

import android.webkit.URLUtil
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.Constraints
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.stardewhub.app.core.common.AppConstants
import com.stardewhub.app.data.repository.ModManagerRepository
import com.stardewhub.app.worker.ModDownloadWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ActiveDownloadState(
    val modId: String,
    val fileName: String,
    val progress: Int,
    val stage: String,
    val error: String? = null,
    val missingDeps: String? = null,
    val savedPath: String? = null,
    val isFinished: Boolean = false
)

data class ModStoreUiState(
    val currentUrl: String = AppConstants.NEXUS_STARDEW_URL,
    val pageTitle: String = "Nexus Mods",
    val isPageLoading: Boolean = true,
    val loadProgress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val modsStorageReady: Boolean = false,
    val activeModsPath: String = "/storage/emulated/0/${AppConstants.DEFAULT_MODS_RELATIVE_PATH}",
    val activeDownload: ActiveDownloadState? = null,
    val message: String? = null
)

@HiltViewModel
class ModStoreViewModel @Inject constructor(
    private val modManagerRepository: ModManagerRepository,
    private val workManager: WorkManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(ModStoreUiState())
    val uiState: StateFlow<ModStoreUiState> = _uiState.asStateFlow()

    init {
        refreshStorageState()
    }

    fun refreshStorageState() {
        viewModelScope.launch {
            val info = modManagerRepository.getActiveStorageInfo()
            _uiState.update {
                it.copy(
                    modsStorageReady = info.isReady,
                    activeModsPath = info.displayPath
                )
            }
        }
    }

    fun onPageStateChanged(
        url: String?,
        title: String?,
        isLoading: Boolean,
        progress: Int,
        canGoBack: Boolean,
        canGoForward: Boolean
    ) {
        _uiState.update { prev ->
            prev.copy(
                currentUrl = url?.takeIf { it.isNotBlank() } ?: prev.currentUrl,
                pageTitle = title?.takeIf { it.isNotBlank() } ?: prev.pageTitle,
                isPageLoading = isLoading,
                loadProgress = progress.coerceIn(0, 100),
                canGoBack = canGoBack,
                canGoForward = canGoForward
            )
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null) }
    }

    fun dismissActiveDownload() {
        _uiState.update { it.copy(activeDownload = null) }
    }

    fun enqueueWebDownload(
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?,
        cookie: String?,
        referer: String?
    ) {
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            _uiState.update {
                it.copy(message = "Unsupported download link scheme. Try opening the link in your browser.")
            }
            return
        }

        val guessed = runCatching {
            URLUtil.guessFileName(url, contentDisposition, mimeType)
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "mod_download.zip"

        val displayName = guessed.substringBeforeLast('.').ifBlank { guessed }
        val modId = "web_${System.currentTimeMillis()}"

        viewModelScope.launch {
            val storageInfo = modManagerRepository.getActiveStorageInfo()
            _uiState.update {
                it.copy(
                    modsStorageReady = storageInfo.isReady,
                    activeModsPath = storageInfo.displayPath
                )
            }
            if (!storageInfo.isReady) {
                _uiState.update {
                    it.copy(
                        message = "Please grant All Files Access first so DewM can auto-extract $guessed into ${storageInfo.displayPath}."
                    )
                }
                return@launch
            }

            val request = OneTimeWorkRequestBuilder<ModDownloadWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .setInputData(
                    workDataOf(
                        ModDownloadWorker.KEY_MOD_ID to modId,
                        ModDownloadWorker.KEY_MOD_NAME to displayName,
                        ModDownloadWorker.KEY_FILE_NAME to guessed,
                        ModDownloadWorker.KEY_DOWNLOAD_URL to url,
                        ModDownloadWorker.KEY_COOKIE to (cookie ?: ""),
                        ModDownloadWorker.KEY_USER_AGENT to (userAgent ?: ""),
                        ModDownloadWorker.KEY_REFERER to (referer ?: "")
                    )
                )
                .build()

            workManager.enqueue(request)

            _uiState.update {
                it.copy(
                    activeDownload = ActiveDownloadState(
                        modId = modId,
                        fileName = guessed,
                        progress = 0,
                        stage = ModDownloadWorker.STAGE_DOWNLOADING
                    ),
                    message = null
                )
            }

            workManager.getWorkInfoByIdFlow(request.id).collect { info ->
                if (info == null) return@collect
                when (info.state) {
                    WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING -> {
                        val pct = info.progress.getInt(ModDownloadWorker.KEY_PROGRESS, 0)
                        val stage = info.progress.getString(ModDownloadWorker.KEY_STAGE)
                            ?: ModDownloadWorker.STAGE_DOWNLOADING
                        _uiState.update {
                            it.copy(
                                activeDownload = ActiveDownloadState(
                                    modId = modId,
                                    fileName = guessed,
                                    progress = pct,
                                    stage = stage
                                )
                            )
                        }
                    }

                    WorkInfo.State.SUCCEEDED -> {
                        val stage = info.outputData.getString(ModDownloadWorker.KEY_STAGE)
                            ?: ModDownloadWorker.STAGE_COMPLETED
                        val missingDeps = info.outputData.getString(ModDownloadWorker.KEY_MISSING_DEPS)
                            ?.takeIf { it.isNotBlank() }
                        val savedPath = info.outputData.getString(ModDownloadWorker.KEY_SAVED_PATH)
                        val extractedCount = info.outputData.getInt(ModDownloadWorker.KEY_EXTRACTED_COUNT, 0)

                        val summaryMsg = when {
                            stage == ModDownloadWorker.STAGE_SAVED_ARCHIVE ->
                                "Saved $guessed to ${savedPath ?: "DewM/Downloads"}."
                            missingDeps != null ->
                                "Installed $displayName ($extractedCount files) into ${savedPath ?: "DewM/Mods"}! Missing dependencies: $missingDeps"
                            else ->
                                "Installed $displayName ($extractedCount files) into ${savedPath ?: "DewM/Mods"}!"
                        }

                        _uiState.update {
                            it.copy(
                                activeDownload = ActiveDownloadState(
                                    modId = modId,
                                    fileName = guessed,
                                    progress = 100,
                                    stage = stage,
                                    missingDeps = missingDeps,
                                    savedPath = savedPath,
                                    isFinished = true
                                ),
                                message = summaryMsg
                            )
                        }
                    }

                    WorkInfo.State.FAILED, WorkInfo.State.CANCELLED -> {
                        val err = info.outputData.getString(ModDownloadWorker.KEY_ERROR)
                            ?: "Download failed."
                        _uiState.update {
                            it.copy(
                                activeDownload = ActiveDownloadState(
                                    modId = modId,
                                    fileName = guessed,
                                    progress = 0,
                                    stage = ModDownloadWorker.STAGE_FAILED,
                                    error = err,
                                    isFinished = true
                                ),
                                message = err
                            )
                        }
                    }

                    else -> Unit
                }
            }
        }
    }
}
