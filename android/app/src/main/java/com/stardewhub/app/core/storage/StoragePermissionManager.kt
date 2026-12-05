package com.stardewhub.app.core.storage

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

/**
 * Handles shared-storage "All files access" permission checks and Settings intents across Android versions.
 *
 * Important Android behavior:
 * - Android 11+ (API 30+): MANAGE_EXTERNAL_STORAGE grants plain java.io.File access to shared storage
 *   such as /storage/emulated/0/StardewValley/Mods, Download/, and Documents/, but does NOT unlock
 *   /Android/data or /Android/obb of other apps (those still require SAF or Shizuku).
 * - Android 6..10 (API 23..29): uses legacy READ/WRITE_EXTERNAL_STORAGE runtime permissions
 *   (with android:requestLegacyExternalStorage="true" on API 29).
 * - Below Android 6 (API < 23): permissions are granted at install time.
 */
object StoragePermissionManager {

    /**
     * Returns true when plain java.io.File access to shared external storage is available.
     */
    @SuppressLint("ObsoleteSdkInt")
    fun hasAllFilesAccess(context: Context): Boolean {
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> {
                Environment.isExternalStorageManager()
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M -> {
                val readGranted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.READ_EXTERNAL_STORAGE
                ) == PackageManager.PERMISSION_GRANTED
                val writeGranted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                ) == PackageManager.PERMISSION_GRANTED
                readGranted && writeGranted
            }
            else -> true
        }
    }

    /**
     * Returns true on Android 6..10 (API 23..29) where legacy runtime storage permissions apply.
     */
    @SuppressLint("ObsoleteSdkInt")
    fun usesLegacyRuntimePermissions(): Boolean {
        return Build.VERSION.SDK_INT in Build.VERSION_CODES.M..Build.VERSION_CODES.Q
    }

    /**
     * Legacy runtime permission array helper for SDK <= 29.
     * Returns an empty array on Android 11+ (API 30+) and below API 23.
     */
    fun legacyStoragePermissions(): Array<String> {
        return if (usesLegacyRuntimePermissions()) {
            arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            )
        } else {
            emptyArray()
        }
    }

    /**
     * Checks whether Android recommends showing a permission rationale on API 23..29.
     */
    fun shouldShowLegacyRationale(context: Context): Boolean {
        if (!usesLegacyRuntimePermissions()) return false
        val activity = context.findActivity() ?: return false
        return legacyStoragePermissions().any { permission ->
            ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
        }
    }

    /**
     * Builds the Settings Intent for granting All Files Access (API 30+) or App Details (< API 30).
     *
     * On API 30+, resolves ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION first; if unresolvable,
     * falls back to ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION, and finally APPLICATION_DETAILS_SETTINGS.
     * Adds FLAG_ACTIVITY_NEW_TASK only when [context] is not backed by an Activity.
     */
    fun buildSettingsIntent(context: Context): Intent {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val appSpecific = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.fromParts("package", context.packageName, null)
            )
            if (canResolveActivity(context, appSpecific)) {
                appSpecific
            } else {
                val allApps = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                if (canResolveActivity(context, allApps)) {
                    allApps
                } else {
                    buildAppDetailsIntent(context)
                }
            }
        } else {
            buildAppDetailsIntent(context)
        }

        if (context.findActivity() == null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return intent
    }

    /**
     * Opens the system Settings screen safely with ActivityNotFoundException handling and
     * a final fallback to ACTION_APPLICATION_DETAILS_SETTINGS.
     */
    fun openSettings(context: Context) {
        val isNonActivityContext = context.findActivity() == null
        val primary = buildSettingsIntent(context)
        try {
            context.startActivity(primary)
            return
        } catch (_: ActivityNotFoundException) {
            // Try fallback below
        } catch (_: SecurityException) {
            // Some OEM builds throw SecurityException for per-app All Files Settings
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            primary.action == Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION
        ) {
            val allAppsFallback = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).apply {
                if (isNonActivityContext) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(allAppsFallback)
                return
            } catch (_: ActivityNotFoundException) {
                // Fall through to app details
            } catch (_: SecurityException) {
                // Fall through to app details
            }
        }

        val appDetailsFallback = buildAppDetailsIntent(context).apply {
            if (isNonActivityContext) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(appDetailsFallback)
        } catch (_: ActivityNotFoundException) {
            // Avoid crashing if device has no Settings activity
        }
    }

    private fun buildAppDetailsIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        )
    }

    private fun canResolveActivity(context: Context, intent: Intent): Boolean {
        val pm = context.packageManager
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.resolveActivity(intent, 0)
        }
        return resolved != null
    }

    private fun Context.findActivity(): Activity? {
        var current: Context? = this
        while (current is ContextWrapper) {
            if (current is Activity) return current
            val next = current.baseContext
            if (next == null || next === current) return null
            current = next
        }
        return current as? Activity
    }
}
