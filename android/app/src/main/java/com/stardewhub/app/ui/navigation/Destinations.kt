package com.stardewhub.app.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Language
import androidx.compose.ui.graphics.vector.ImageVector
import com.stardewhub.app.R

enum class BottomTab(
    val route: String,
    @StringRes val labelRes: Int,
    val icon: ImageVector
) {
    MOD_STORE("store", R.string.nav_store, Icons.Default.Language),
    MOD_MANAGER("manager", R.string.nav_manager, Icons.Default.Extension),
    SMAPI_INSTALLER("smapi", R.string.nav_smapi, Icons.Default.Build),
    GAME_SETUP("setup", R.string.nav_setup, Icons.Default.HealthAndSafety)
}

object Routes {
    const val SETTINGS = "settings"
    const val SMAPI_LOG = "smapi_log"
    const val FILE_DEMO = "file_demo"
}
