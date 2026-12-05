package com.stardewhub.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

sealed interface ApkInstallEvent {
    data class PendingUserAction(val confirmIntent: Intent) : ApkInstallEvent
    data class Success(val packageName: String?) : ApkInstallEvent
    data class Failure(val status: Int, val message: String) : ApkInstallEvent
}

object InstallEventBus {
    private val _events = MutableSharedFlow<ApkInstallEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<ApkInstallEvent> = _events.asSharedFlow()

    fun emit(event: ApkInstallEvent) {
        _events.tryEmit(event)
    }
}

class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""
        val pkgName = intent.getStringExtra(PackageInstaller.EXTRA_PACKAGE_NAME)

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirmIntent != null) {
                    InstallEventBus.emit(ApkInstallEvent.PendingUserAction(confirmIntent))
                } else {
                    InstallEventBus.emit(
                        ApkInstallEvent.Failure(status, "System did not provide confirmation intent.")
                    )
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                InstallEventBus.emit(ApkInstallEvent.Success(pkgName))
            }

            else -> {
                val readable = when (status) {
                    PackageInstaller.STATUS_FAILURE_ABORTED -> "Installation cancelled by user."
                    PackageInstaller.STATUS_FAILURE_BLOCKED -> "Installation blocked by device policy."
                    PackageInstaller.STATUS_FAILURE_CONFLICT ->
                        "Package conflict — uninstall any existing SMAPI build signed with another key first."
                    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                        "Incompatible APK (check device ABI or Android version)."
                    PackageInstaller.STATUS_FAILURE_INVALID -> "Invalid or corrupted APK file."
                    PackageInstaller.STATUS_FAILURE_STORAGE -> "Insufficient storage space to install APK."
                    else -> message.ifBlank { "PackageInstaller failed with status $status." }
                }
                InstallEventBus.emit(ApkInstallEvent.Failure(status, readable))
            }
        }
    }
}
