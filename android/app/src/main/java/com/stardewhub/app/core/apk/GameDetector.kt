package com.stardewhub.app.core.apk

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import com.stardewhub.app.core.common.AppConstants
import com.stardewhub.app.core.preferences.AppPreferences
import com.stardewhub.app.core.storage.StoragePermissionManager
import com.stardewhub.app.domain.model.DiscoveredGameCandidate
import com.stardewhub.app.domain.model.GameArchiveFormat
import com.stardewhub.app.domain.model.GameInstallStatus
import com.stardewhub.app.domain.model.GameSourceSelectionResult
import com.stardewhub.app.domain.model.GameSourceType
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 3-tier Stardew Valley locator using sanctioned Android APIs:
 * 1. Installed package detection via [PackageManager] (covers internal, adopted storage, and split APKs)
 * 2. Multi-volume storage & SD card scan (when storage access is granted) verifying real package ID
 *    via [PackageManager.getPackageArchiveInfo] and [ApkManifestInspector]
 * 3. Manual document selection via Storage Access Framework (`ACTION_OPEN_DOCUMENT`)
 */
@Singleton
class GameDetector @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appPreferences: AppPreferences
) {
    private val safMetadataCache = ConcurrentHashMap<String, DiscoveredGameCandidate>()

    /**
     * Fast synchronous Tier-1 check (installed packages only) for lightweight callers.
     */
    fun detect(): GameInstallStatus {
        val installed = detectInstalledGameCandidate()
        val smapiInfoPair = detectSmapiPackage()
        return buildStatus(
            candidates = listOfNotNull(installed),
            preferredSourceId = null,
            smapiInfoPair = smapiInfoPair,
            storageScanPerformed = false,
            storageScanPermissionMissing = false
        )
    }

    /**
     * Full 3-tier discovery running on [Dispatchers.IO]:
     * Tier 1 (Installed Package) + Tier 3 (Saved SAF/Local selection) + Tier 2 (Storage/SD scan).
     */
    suspend fun detectAll(includeStorageScan: Boolean = true): GameInstallStatus =
        withContext(Dispatchers.IO) {
            val settings = appPreferences.getCurrentSettings()
            val smapiInfoPair = detectSmapiPackage()
            val candidates = linkedMapOf<String, DiscoveredGameCandidate>()

            // Tier 1: Installed app via PackageManager (works regardless of install volume / split APKs)
            detectInstalledGameCandidate()?.let { candidates[it.id] = it }

            // Tier 3a: Persisted SAF document URI (if user picked a file via ACTION_OPEN_DOCUMENT)
            settings.customGameSourceUri?.takeIf { it.isNotBlank() }?.let { uriStr ->
                inspectSavedSafUri(Uri.parse(uriStr))?.let { candidates[it.id] = it }
            }

            // Tier 3b: Persisted local archive path (if user picked a file discovered on storage)
            settings.customGameSourcePath?.takeIf { it.isNotBlank() }?.let { path ->
                val file = File(path)
                if (file.exists() && file.isFile && file.canRead()) {
                    inspectLocalArchiveFile(file)?.let { candidates[it.id] = it }
                }
            }

            // Tier 2: Multi-volume shared storage & SD card scan (only when permission is granted)
            var scanPerformed = false
            var permissionMissing = false
            if (includeStorageScan) {
                if (hasReadableStoragePermission()) {
                    scanPerformed = true
                    for (found in scanAccessibleStorageVolumes()) {
                        candidates.putIfAbsent(found.id, found)
                    }
                } else {
                    permissionMissing = true
                }
            }

            buildStatus(
                candidates = candidates.values.toList(),
                preferredSourceId = settings.preferredGameSourceId,
                smapiInfoPair = smapiInfoPair,
                storageScanPerformed = scanPerformed,
                storageScanPermissionMissing = permissionMissing
            )
        }

    /**
     * Verifies a user-selected SAF URI (`ACTION_OPEN_DOCUMENT`), persists read permission,
     * and stores it as the active game source if its manifest matches `com.chucklefish.stardewvalley`.
     */
    suspend fun registerCustomGameUri(uri: Uri): GameSourceSelectionResult =
        withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }

            val (displayName, sizeBytes) = queryUriNameAndSize(uri)
            val safeName = displayName?.takeIf { it.isNotBlank() }
                ?: uri.lastPathSegment?.substringAfterLast('/')
                ?: "selected_game.apk"

            val lower = safeName.lowercase()
            if (!lower.endsWith(".apk") && !lower.endsWith(".apks") && !lower.endsWith(".xapk")) {
                return@withContext GameSourceSelectionResult.InvalidFile(
                    "Unsupported file type: $safeName (expected .apk, .apks, or .xapk)"
                )
            }

            val meta = ApkManifestInspector.inspectSafUri(context, uri, safeName)
                ?: return@withContext GameSourceSelectionResult.InvalidFile(
                    "Could not read AndroidManifest.xml from $safeName. File may be corrupted or unsupported."
                )

            if (!meta.packageName.equals(AppConstants.STARDEW_PACKAGE, ignoreCase = true)) {
                return@withContext GameSourceSelectionResult.InvalidFile(
                    "Package mismatch: selected file is '${meta.packageName}', expected '${AppConstants.STARDEW_PACKAGE}'."
                )
            }

            val format = resolveArchiveFormat(safeName, meta.isBundle)
            val candidate = DiscoveredGameCandidate(
                id = "saf:$uri",
                sourceType = GameSourceType.SAF_DOCUMENT,
                format = format,
                packageName = meta.packageName,
                versionName = meta.versionName,
                versionCode = meta.versionCode,
                displayName = safeName,
                locationDisplay = "SAF: $safeName",
                filePath = null,
                splitApkPaths = emptyList(),
                documentUri = uri.toString(),
                fileSizeBytes = sizeBytes,
                apkCount = meta.innerApkCount.coerceAtLeast(1),
                isVerifiedPackage = true
            )

            safMetadataCache[cacheKeyForSaf(uri, safeName, sizeBytes)] = candidate
            appPreferences.setCustomGameSourceUri(uri.toString())
            appPreferences.setPreferredGameSourceId(candidate.id)
            GameSourceSelectionResult.Success(candidate)
        }

    suspend fun selectCandidate(candidate: DiscoveredGameCandidate) {
        appPreferences.setPreferredGameSourceId(candidate.id)
        when (candidate.sourceType) {
            GameSourceType.LOCAL_ARCHIVE -> {
                appPreferences.setCustomGameSourcePath(candidate.filePath)
            }

            GameSourceType.SAF_DOCUMENT -> {
                appPreferences.setCustomGameSourceUri(candidate.documentUri)
            }

            else -> Unit
        }
    }

    suspend fun clearCustomGameSource() {
        safMetadataCache.clear()
        appPreferences.clearCustomGameSource()
    }

    fun buildOpenGameFileIntent(): Intent {
        return Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(
                Intent.EXTRA_MIME_TYPES,
                arrayOf(
                    "application/vnd.android.package-archive",
                    "application/zip",
                    "application/octet-stream",
                    "*/*"
                )
            )
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            )
        }
    }

    /**
     * Verifies an unpacked/standalone APK file on disk using Android's official [PackageManager.getPackageArchiveInfo].
     */
    fun verifyApkPackageFile(apkFile: File): PackageInfo? {
        if (!apkFile.exists() || !apkFile.isFile || !apkFile.canRead()) return null
        val info = getPackageArchiveInfoOrNull(apkFile.absolutePath) ?: return null
        return info.takeIf { it.packageName.equals(AppConstants.STARDEW_PACKAGE, ignoreCase = true) }
    }

    private fun detectInstalledGameCandidate(): DiscoveredGameCandidate? {
        val gameInfo = getPackageInfoOrNull(AppConstants.STARDEW_PACKAGE) ?: return null
        val appInfo = gameInfo.applicationInfo ?: return null
        val baseApkPath = appInfo.sourceDir?.takeIf { it.isNotBlank() } ?: return null
        val splitApkPaths = appInfo.splitSourceDirs?.toList().orEmpty()
        val format = if (splitApkPaths.isNotEmpty()) {
            GameArchiveFormat.SPLIT_APK_SET
        } else {
            GameArchiveFormat.APK
        }
        val baseSize = runCatching { File(baseApkPath).length() }.getOrDefault(0L)
        val splitsSize = splitApkPaths.sumOf { p -> runCatching { File(p).length() }.getOrDefault(0L) }

        return DiscoveredGameCandidate(
            id = "pkg:${AppConstants.STARDEW_PACKAGE}",
            sourceType = GameSourceType.INSTALLED_PACKAGE,
            format = format,
            packageName = AppConstants.STARDEW_PACKAGE,
            versionName = gameInfo.versionName,
            versionCode = extractVersionCode(gameInfo),
            displayName = "Stardew Valley (Installed)",
            locationDisplay = baseApkPath,
            filePath = baseApkPath,
            splitApkPaths = splitApkPaths,
            documentUri = null,
            fileSizeBytes = baseSize + splitsSize,
            apkCount = 1 + splitApkPaths.size,
            isVerifiedPackage = true
        )
    }

    private fun detectSmapiPackage(): Pair<String, PackageInfo>? {
        return AppConstants.SMAPI_KNOWN_PACKAGES
            .firstNotNullOfOrNull { pkg -> getPackageInfoOrNull(pkg)?.let { pkg to it } }
    }

    private fun inspectSavedSafUri(uri: Uri): DiscoveredGameCandidate? {
        // Verify URI is still readable
        val (displayName, sizeBytes) = queryUriNameAndSize(uri)
        val safeName = displayName?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')
            ?: return null

        val key = cacheKeyForSaf(uri, safeName, sizeBytes)
        safMetadataCache[key]?.let { cached ->
            val canStillOpen = runCatching {
                context.contentResolver.openInputStream(uri)?.use { true } ?: false
            }.getOrDefault(false)
            if (canStillOpen) return cached
        }

        val meta = ApkManifestInspector.inspectSafUri(context, uri, safeName) ?: return null
        if (!meta.packageName.equals(AppConstants.STARDEW_PACKAGE, ignoreCase = true)) return null

        val candidate = DiscoveredGameCandidate(
            id = "saf:$uri",
            sourceType = GameSourceType.SAF_DOCUMENT,
            format = resolveArchiveFormat(safeName, meta.isBundle),
            packageName = meta.packageName,
            versionName = meta.versionName,
            versionCode = meta.versionCode,
            displayName = safeName,
            locationDisplay = "SAF: $safeName",
            filePath = null,
            splitApkPaths = emptyList(),
            documentUri = uri.toString(),
            fileSizeBytes = sizeBytes,
            apkCount = meta.innerApkCount.coerceAtLeast(1),
            isVerifiedPackage = true
        )
        safMetadataCache[key] = candidate
        return candidate
    }

    private fun scanAccessibleStorageVolumes(): List<DiscoveredGameCandidate> {
        val roots = discoverStorageVolumeRoots()
        if (roots.isEmpty()) return emptyList()

        val found = linkedMapOf<String, DiscoveredGameCandidate>()
        val visitedDirs = HashSet<String>()
        val queue = ArrayDeque<Pair<File, Int>>()

        // Enqueue high-probability user directories first so Download/Games/StardewValley are found fast
        for (root in roots) {
            for (prioritySub in PRIORITY_SUBFOLDERS) {
                val sub = File(root, prioritySub)
                if (sub.exists() && sub.isDirectory && sub.canRead()) {
                    queue.addLast(sub to 1)
                }
            }
            queue.addLast(root to 0)
        }

        while (queue.isNotEmpty() && visitedDirs.size < MAX_VISITED_DIRS && found.size < MAX_FOUND_CANDIDATES) {
            val (dir, depth) = queue.removeFirst()
            val canonical = runCatching { dir.canonicalPath }.getOrElse { dir.absolutePath }
            if (!visitedDirs.add(canonical)) continue

            val children = runCatching { dir.listFiles() }.getOrNull() ?: continue
            for (child in children) {
                if (child.isFile) {
                    val lower = child.name.lowercase()
                    if ((lower.endsWith(".apk") || lower.endsWith(".apks") || lower.endsWith(".xapk")) &&
                        child.length() >= MIN_CANDIDATE_ARCHIVE_BYTES
                    ) {
                        inspectLocalArchiveFile(child)?.let { candidate ->
                            found.putIfAbsent(candidate.id, candidate)
                        }
                    }
                } else if (child.isDirectory && depth < MAX_SCAN_DEPTH && shouldDescendInto(child)) {
                    queue.addLast(child to (depth + 1))
                }
            }
        }

        return found.values.toList()
    }

    private fun discoverStorageVolumeRoots(): List<File> {
        val rootsByCanonical = linkedMapOf<String, File>()

        fun addIfReadable(dir: File?) {
            if (dir == null || !dir.exists() || !dir.isDirectory || !dir.canRead()) return
            val key = runCatching { dir.canonicalPath }.getOrElse { dir.absolutePath }
            rootsByCanonical.putIfAbsent(key, dir)
        }

        // 1. Primary shared storage (/storage/emulated/0)
        @Suppress("DEPRECATION")
        addIfReadable(Environment.getExternalStorageDirectory())

        // 2. All mounted StorageVolumes on Android 11+ (internal + removable SD cards + USB OTG)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
            sm?.storageVolumes?.forEach { volume ->
                if (volume.state == Environment.MEDIA_MOUNTED || volume.state == Environment.MEDIA_MOUNTED_READ_ONLY) {
                    addIfReadable(volume.directory)
                }
            }
        }

        // 3. Derive volume roots from ContextCompat.getExternalFilesDirs on API 26–29 (sanctioned API)
        ContextCompat.getExternalFilesDirs(context, null).forEach { appExternalDir ->
            val path = appExternalDir?.absolutePath ?: return@forEach
            val marker = "${File.separator}Android${File.separator}data${File.separator}"
            val idx = path.indexOf(marker)
            if (idx > 0) {
                addIfReadable(File(path.substring(0, idx)))
            }
        }

        return rootsByCanonical.values.toList()
    }

    private fun shouldDescendInto(dir: File): Boolean {
        val name = dir.name
        if (name.isBlank() || name.startsWith(".")) return false
        if (SKIPPED_DIR_NAMES.contains(name.lowercase())) return false

        // Explicitly skip restricted /Android/data, /Android/obb, and /Android/media trees
        val parentName = dir.parentFile?.name
        if (parentName.equals("Android", ignoreCase = true) &&
            (name.equals("data", ignoreCase = true) ||
                name.equals("obb", ignoreCase = true) ||
                name.equals("media", ignoreCase = true))
        ) {
            return false
        }

        return dir.canRead()
    }

    private fun inspectLocalArchiveFile(file: File): DiscoveredGameCandidate? {
        val canonical = runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
        val lower = file.name.lowercase()

        return when {
            lower.endsWith(".apk") -> {
                // Primary verification via Android's official PackageManager.getPackageArchiveInfo()
                val pkgInfo = getPackageArchiveInfoOrNull(file.absolutePath)
                val packageName: String
                val versionName: String?
                val versionCode: Long

                if (pkgInfo != null) {
                    packageName = pkgInfo.packageName
                    versionName = pkgInfo.versionName
                    versionCode = extractVersionCode(pkgInfo)
                } else {
                    val fallback = ApkManifestInspector.inspectApkFile(file) ?: return null
                    packageName = fallback.packageName
                    versionName = fallback.versionName
                    versionCode = fallback.versionCode
                }

                if (!packageName.equals(AppConstants.STARDEW_PACKAGE, ignoreCase = true)) return null

                DiscoveredGameCandidate(
                    id = "file:$canonical",
                    sourceType = GameSourceType.LOCAL_ARCHIVE,
                    format = GameArchiveFormat.APK,
                    packageName = packageName,
                    versionName = versionName,
                    versionCode = versionCode,
                    displayName = file.name,
                    locationDisplay = canonical,
                    filePath = canonical,
                    splitApkPaths = emptyList(),
                    documentUri = null,
                    fileSizeBytes = file.length(),
                    apkCount = 1,
                    isVerifiedPackage = true
                )
            }

            lower.endsWith(".apks") || lower.endsWith(".xapk") -> {
                val meta = ApkManifestInspector.inspectBundleFile(file) ?: return null
                if (!meta.packageName.equals(AppConstants.STARDEW_PACKAGE, ignoreCase = true)) return null

                DiscoveredGameCandidate(
                    id = "file:$canonical",
                    sourceType = GameSourceType.LOCAL_ARCHIVE,
                    format = resolveArchiveFormat(file.name, isBundle = true),
                    packageName = meta.packageName,
                    versionName = meta.versionName,
                    versionCode = meta.versionCode,
                    displayName = file.name,
                    locationDisplay = canonical,
                    filePath = canonical,
                    splitApkPaths = emptyList(),
                    documentUri = null,
                    fileSizeBytes = file.length(),
                    apkCount = meta.innerApkCount.coerceAtLeast(1),
                    isVerifiedPackage = true
                )
            }

            else -> null
        }
    }

    private fun buildStatus(
        candidates: List<DiscoveredGameCandidate>,
        preferredSourceId: String?,
        smapiInfoPair: Pair<String, PackageInfo>?,
        storageScanPerformed: Boolean,
        storageScanPermissionMissing: Boolean
    ): GameInstallStatus {
        val sorted = candidates.sortedWith(
            compareBy<DiscoveredGameCandidate> { sourceRank(it.sourceType) }
                .thenByDescending { it.versionCode }
                .thenByDescending { it.fileSizeBytes }
        )

        val selected = preferredSourceId?.let { prefId ->
            sorted.firstOrNull { it.id == prefId }
        } ?: sorted.firstOrNull()

        val installedExists = sorted.any { it.sourceType == GameSourceType.INSTALLED_PACKAGE }

        return GameInstallStatus(
            isGameInstalled = installedExists,
            gameVersionName = selected?.versionName,
            gameVersionCode = selected?.versionCode ?: 0L,
            baseApkPath = selected?.filePath,
            splitApkPaths = selected?.splitApkPaths.orEmpty(),
            isSmapiInstalled = smapiInfoPair != null,
            smapiPackageName = smapiInfoPair?.first,
            smapiVersionName = smapiInfoPair?.second?.versionName,
            sourceType = selected?.sourceType ?: GameSourceType.NONE,
            archiveFormat = selected?.format ?: GameArchiveFormat.APK,
            selectedCandidate = selected,
            discoveredCandidates = sorted,
            sourceLocationDisplay = selected?.locationDisplay,
            storageScanPerformed = storageScanPerformed,
            storageScanPermissionMissing = storageScanPermissionMissing
        )
    }

    private fun hasReadableStoragePermission(): Boolean {
        if (StoragePermissionManager.hasAllFilesAccess(context)) return true
        return Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2 &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
    }

    private fun queryUriNameAndSize(uri: Uri): Pair<String?, Long> {
        var name: String? = null
        var size = 0L
        runCatching {
            val projection = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) name = cursor.getString(nameIdx)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                }
            }
        }
        return name to size
    }

    private fun resolveArchiveFormat(fileName: String, isBundle: Boolean): GameArchiveFormat {
        val lower = fileName.lowercase()
        return when {
            lower.endsWith(".xapk") -> GameArchiveFormat.BUNDLE_XAPK
            lower.endsWith(".apks") || isBundle -> GameArchiveFormat.BUNDLE_APKS
            else -> GameArchiveFormat.APK
        }
    }

    private fun sourceRank(type: GameSourceType): Int = when (type) {
        GameSourceType.INSTALLED_PACKAGE -> 0
        GameSourceType.SAF_DOCUMENT -> 1
        GameSourceType.LOCAL_ARCHIVE -> 2
        GameSourceType.NONE -> 99
    }

    private fun cacheKeyForSaf(uri: Uri, name: String, sizeBytes: Long): String = "$uri|$name|$sizeBytes"

    private fun getPackageInfoOrNull(packageName: String): PackageInfo? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, 0)
            }
        }.getOrNull()
    }

    private fun getPackageArchiveInfoOrNull(archivePath: String): PackageInfo? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageArchiveInfo(
                    archivePath,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageArchiveInfo(archivePath, 0)
            }
        }.getOrNull()
    }

    private fun extractVersionCode(info: PackageInfo): Long {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
    }

    companion object {
        private const val MAX_SCAN_DEPTH = 5
        private const val MAX_VISITED_DIRS = 1800
        private const val MAX_FOUND_CANDIDATES = 16
        private const val MIN_CANDIDATE_ARCHIVE_BYTES = 100L * 1024L // 100 KB sanity floor

        private val PRIORITY_SUBFOLDERS = listOf(
            "Download",
            "Downloads",
            "Documents",
            "Games",
            "StardewValley",
            "APK",
            "APKs",
            "Backup",
            "Backups"
        )

        private val SKIPPED_DIR_NAMES = setOf(
            "lost+found",
            "thumbnails",
            "cache",
            "ringtones",
            "alarms",
            "notifications",
            "podcasts",
            "audiobooks",
            "dcim"
        )
    }
}
