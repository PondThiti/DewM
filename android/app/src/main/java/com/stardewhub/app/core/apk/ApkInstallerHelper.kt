package com.stardewhub.app.core.apk

import android.app.PendingIntent
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.stardewhub.app.core.common.AppConstants
import com.stardewhub.app.receiver.InstallResultReceiver
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ApkInstallerHelper @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun canRequestPackageInstalls(): Boolean {
        return context.packageManager.canRequestPackageInstalls()
    }

    fun buildUnknownSourcesSettingsIntent(): Intent {
        return Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun buildUninstallIntent(packageName: String): Intent {
        return Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun buildPlayStoreIntent(): Intent {
        val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse(AppConstants.PLAY_STORE_MARKET_URI))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val canResolve = marketIntent.resolveActivity(context.packageManager) != null
        return if (canResolve) {
            marketIntent
        } else {
            Intent(Intent.ACTION_VIEW, Uri.parse(AppConstants.PLAY_STORE_WEB_URI))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildLaunchAppIntent(packageName: String): Intent? {
        return context.packageManager.getLaunchIntentForPackage(packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /**
     * Launches MiniDew with both a FileProvider content:// URI (works even when MiniDew does not yet
     * have All Files Access or when the zip is in DewM's cache) and the legacy file path extra.
     */
    fun buildSendSmapiZipIntent(packageName: String, zipFile: File): Intent? {
        val intent = buildLaunchAppIntent(packageName) ?: return null
        intent.putExtra(AppConstants.MINIDEW_EXTRA_SMAPI_ZIP_PATH, zipFile.absolutePath)
        runCatching {
            if (zipFile.exists()) {
                val authority = "${context.packageName}.fileprovider"
                val contentUri = FileProvider.getUriForFile(context, authority, zipFile)
                intent.putExtra(AppConstants.MINIDEW_EXTRA_SMAPI_ZIP_URI, contentUri.toString())
                intent.clipData = ClipData.newRawUri("smapi_zip", contentUri)
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                context.grantUriPermission(packageName, contentUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        return intent
    }

    /**
     * Streams a signed APK into Android's PackageInstaller session and commits it.
     * Results arrive asynchronously through InstallResultReceiver -> InstallEventBus.
     */
    suspend fun installSignedApk(signedApk: File) = withContext(Dispatchers.IO) {
        require(signedApk.exists() && signedApk.length() > 0L) {
            "Signed APK is missing or empty."
        }
        if (!canRequestPackageInstalls()) {
            throw SecurityException("Install unknown apps permission is not granted.")
        }

        val packageInstaller = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setSize(signedApk.length())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }

        val sessionId = packageInstaller.createSession(params)
        packageInstaller.openSession(sessionId).use { session ->
            session.openWrite("minidew_signed.apk", 0, signedApk.length()).use { out ->
                FileInputStream(signedApk).use { input ->
                    input.copyTo(out, bufferSize = 64 * 1024)
                }
                session.fsync(out)
            }

            // Explicit intent is mandatory with FLAG_MUTABLE on Android 14 (targetSdk 34)
            val callbackIntent = Intent(context, InstallResultReceiver::class.java).apply {
                action = AppConstants.ACTION_INSTALL_RESULT
            }
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                sessionId,
                callbackIntent,
                flags
            )
            session.commit(pendingIntent.intentSender)
        }
    }
}
