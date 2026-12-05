package com.stardewhub.app.core.storage

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.stardewhub.app.core.common.AppConstants
import dagger.hilt.android.qualifiers.ApplicationContext
import rikka.shizuku.Shizuku
import javax.inject.Inject
import javax.inject.Singleton

data class ShizukuStatus(
    val isInstalled: Boolean,
    val isBinderRunning: Boolean,
    val isPermissionGranted: Boolean
)

@Singleton
class ShizukuHelper @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun getStatus(): ShizukuStatus {
        val installed = isShizukuAppInstalled()
        val binderAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val granted = if (binderAlive) {
            runCatching {
                !Shizuku.isPreV11() &&
                    Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            }.getOrDefault(false)
        } else {
            false
        }
        return ShizukuStatus(
            isInstalled = installed,
            isBinderRunning = binderAlive,
            isPermissionGranted = granted
        )
    }

    fun requestPermission(requestCode: Int = SHIZUKU_PERMISSION_REQUEST_CODE): Boolean {
        val binderAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!binderAlive) return false
        return runCatching {
            if (Shizuku.isPreV11()) return false
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) return true
            Shizuku.requestPermission(requestCode)
            true
        }.getOrDefault(false)
    }

    fun addPermissionListener(listener: Shizuku.OnRequestPermissionResultListener) {
        runCatching { Shizuku.addRequestPermissionResultListener(listener) }
    }

    fun removePermissionListener(listener: Shizuku.OnRequestPermissionResultListener) {
        runCatching { Shizuku.removeRequestPermissionResultListener(listener) }
    }

    private fun isShizukuAppInstalled(): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    AppConstants.SHIZUKU_PACKAGE,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(AppConstants.SHIZUKU_PACKAGE, 0)
            }
            true
        }.getOrDefault(false)
    }

    companion object {
        const val SHIZUKU_PERMISSION_REQUEST_CODE = 4096
    }
}
