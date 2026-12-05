package com.stardewhub.app.ui.storage

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.stardewhub.app.core.storage.StoragePermissionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

/**
 * Exposes live All Files Access permission state as a [StateFlow] and refreshes it on demand
 * (e.g. from Compose LifecycleEventEffect(ON_RESUME) after returning from system Settings).
 */
@HiltViewModel
class StorageViewModel @Inject constructor(
    application: Application
) : AndroidViewModel(application) {

    private val _hasAccess = MutableStateFlow(
        StoragePermissionManager.hasAllFilesAccess(application)
    )
    val hasAccess: StateFlow<Boolean> = _hasAccess.asStateFlow()

    fun refresh() {
        _hasAccess.value = StoragePermissionManager.hasAllFilesAccess(getApplication())
    }
}
