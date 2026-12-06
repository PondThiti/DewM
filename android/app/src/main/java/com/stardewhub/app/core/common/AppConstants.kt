package com.stardewhub.app.core.common

object AppConstants {
    const val APP_NAME = "DewM"
    const val DEVELOPER_NAME = "NomeDesu"
    const val DEWM_GITHUB_REPO = "https://github.com/PondThiti/DewM"

    // MiniDew — Standalone .NET 9 Android Mod Runner APK (SMAPI-Launcher-style, by NomeDesu)
    const val MINIDEW_APP_NAME = "MiniDew"
    const val MINIDEW_PACKAGE = "com.nomedesu.minidew"
    const val MINIDEW_VERSION_NAME = "2.4.0"
    const val MINIDEW_ENGINE_VERSION = "2.4.0"
    const val MINIDEW_BASE_APK_ASSET = "minidew/minidew-base.apk"
    const val MINIDEW_RUNTIME_ASSET_DIR = "minidew/runtime"
    const val MINIDEW_LOG_FILENAME = "MiniDew-latest.txt"
    const val MINIDEW_EXTRA_SMAPI_ZIP_PATH = "com.nomedesu.minidew.EXTRA_SMAPI_ZIP_PATH"
    const val MINIDEW_EXTRA_SMAPI_ZIP_URI = "com.nomedesu.minidew.EXTRA_SMAPI_ZIP_URI"

    // SMAPI Android API (built-in 4.5.2.1 for SDV 1.6.15.3 + optional web releases)
    const val BUNDLED_SMAPI_ASSET = "smapi/SMAPI-Android-4.5.2.1-(1796557080).zip"
    const val BUNDLED_SMAPI_FILENAME = "SMAPI-Android-4.5.2.1-(1796557080).zip"
    const val BUNDLED_SMAPI_VERSION = "4.5.2.1"
    const val BUNDLED_SMAPI_GAME_TARGET = "1.6.15.3"
    const val SMAPI_API_GITHUB_OWNER = "NRTnarathip"
    const val SMAPI_API_GITHUB_REPO = "SMAPI-Android-1.6"
    const val SMAPI_API_RELEASES_URL = "https://github.com/NRTnarathip/SMAPI-Android-1.6/releases"
    const val SMAPI_API_NEXUS_URL = "https://www.nexusmods.com/stardewvalley/mods/44436"

    // Built-in Offline Thai Mod Pack (Content Patcher 2.8.1 + Thai Font Adjuster 1.0.2 + Stardew Valley - THAI 2.5.3)
    data class BundledModAsset(
        val displayName: String,
        val uniqueId: String,
        val version: String,
        val expectedFolderName: String,
        val assetPath: String,
        val zipFileName: String
    )

    val BUNDLED_THAI_MOD_PACK: List<BundledModAsset> = listOf(
        BundledModAsset(
            displayName = "Content Patcher",
            uniqueId = "Pathoschild.ContentPatcher",
            version = "2.8.1",
            expectedFolderName = "ContentPatcher",
            assetPath = "mods/thai/Content Patcher 2.8.1-1915-2-8-1-1761499050.zip",
            zipFileName = "Content Patcher 2.8.1-1915-2-8-1-1761499050.zip"
        ),
        BundledModAsset(
            displayName = "Thai Font Adjuster",
            uniqueId = "ELL.ThaiFontAdjuster",
            version = "1.0.2",
            expectedFolderName = "ThaiFontAdjuster",
            assetPath = "mods/thai/Thai Font Adjuster-9586-1-0-2-1732461284.zip",
            zipFileName = "Thai Font Adjuster-9586-1-0-2-1732461284.zip"
        ),
        BundledModAsset(
            displayName = "Stardew Valley - THAI",
            uniqueId = "ELL.StardewValleyTHAI",
            version = "2.5.3",
            expectedFolderName = "Stardew Valley - THAI",
            assetPath = "mods/thai/Stardew Valley - THAI-7052-2-5-3-1734858986.zip",
            zipFileName = "Stardew Valley - THAI-7052-2-5-3-1734858986.zip"
        )
    )

    const val STARDEW_PACKAGE = "com.chucklefish.stardewvalley"
    val STARDEW_KNOWN_PACKAGES = listOf(
        "com.chucklefish.stardewvalley",
        "com.chucklefish.stardewvalleysamsung"
    )
    const val PLAY_STORE_MARKET_URI = "market://details?id=$STARDEW_PACKAGE"
    const val PLAY_STORE_WEB_URI = "https://play.google.com/store/apps/details?id=$STARDEW_PACKAGE"

    // Loader packages detected by DewM (primary: our MiniDew runner)
    val SMAPI_KNOWN_PACKAGES = listOf(MINIDEW_PACKAGE)
    const val PRIMARY_SMAPI_PACKAGE = MINIDEW_PACKAGE

    const val DEFAULT_SMAPI_GITHUB_REPO = "https://github.com/NRTnarathip/SMAPI-Android-1.6"

    // Android 11+ directly accessible shared storage paths (outside restricted Android/data)
    const val DEFAULT_MODS_RELATIVE_PATH = "DewM/Mods"
    const val LEGACY_MODS_RELATIVE_PATH = "StardewValley/Mods"
    const val DEFAULT_SMAPI_RELATIVE_PATH = "DewM/SMAPI"
    const val DEFAULT_SAVES_RELATIVE_PATH = "DewM/Saves"
    const val DEFAULT_BACKUPS_RELATIVE_PATH = "DewM/Backups"
    const val DEFAULT_LOGS_RELATIVE_PATH = "DewM/Logs"
    const val DEFAULT_DOWNLOADS_RELATIVE_PATH = "DewM/Downloads"
    const val DEFAULT_BUILDS_RELATIVE_PATH = "DewM/Builds"

    // Embedded WebView mod portals (user logs in natively — no API key required)
    const val NEXUS_STARDEW_URL = "https://www.nexusmods.com/games/stardewvalley/mods"
    const val NEXUS_LOGIN_URL = "https://users.nexusmods.com/auth/sign_in"
    const val MODDROP_STARDEW_URL = "https://www.moddrop.com/stardew-valley/mods"
    const val SMAPI_COMPAT_URL = "https://smapi.io/mods"

    const val GITHUB_API_BASE_URL = "https://api.github.com/"
    const val NEXUS_API_BASE_URL = "https://api.nexusmods.com/v1/"
    const val SMAPI_WEB_API_BASE_URL = "https://smapi.io/api/"
    const val NEXUS_GAME_DOMAIN = "stardewvalley"

    const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"

    const val DOWNLOAD_NOTIFICATION_CHANNEL_ID = "dewm_mod_downloads"
    const val ACTION_INSTALL_RESULT = "com.nomedesu.dewm.ACTION_INSTALL_RESULT"

    const val MIN_RECOMMENDED_FREE_BYTES = 1_500_000_000L // 1.5 GB
    const val MIN_RECOMMENDED_RAM_BYTES = 3_500_000_000L  // ~3.5 GB
}
