package com.stardewhub.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.stardewhub.app.core.preferences.AppThemeMode

private val StardewLightColors = lightColorScheme(
    primary = MeadowGreen,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD5EED1),
    onPrimaryContainer = DeepForestGreen,
    secondary = CedarWood,
    onSecondary = Color.White,
    secondaryContainer = ParchmentContainer,
    onSecondaryContainer = WarmBark,
    tertiary = HarvestGold,
    onTertiary = SoilInk,
    tertiaryContainer = Color(0xFFFFE7B3),
    onTertiaryContainer = WarmBark,
    background = ParchmentCream,
    onBackground = SoilInk,
    surface = ParchmentSurface,
    onSurface = SoilInk,
    surfaceVariant = ParchmentContainer,
    onSurfaceVariant = SoilMuted,
    error = BerryCrimson,
    onError = Color.White,
    errorContainer = BerryContainerLight,
    onErrorContainer = Color(0xFF5A150D),
    outline = Color(0xFFB79F7D)
)

private val StardewDarkColors = darkColorScheme(
    primary = SproutLightGreen,
    onPrimary = Color(0xFF103012),
    primaryContainer = DeepForestGreen,
    onPrimaryContainer = Color(0xFFD5EED1),
    secondary = StarfruitAmber,
    onSecondary = Color(0xFF332300),
    secondaryContainer = Color(0xFF4C3618),
    onSecondaryContainer = Color(0xFFFFE2A8),
    tertiary = HarvestGold,
    onTertiary = Color(0xFF2D1E00),
    background = TwilightBackground,
    onBackground = MoonlitCream,
    surface = TwilightSurface,
    onSurface = MoonlitCream,
    surfaceVariant = TwilightSurfaceVariant,
    onSurfaceVariant = MoonlitMuted,
    error = NightBerry,
    onError = Color(0xFF45100B),
    errorContainer = NightBerryContainer,
    onErrorContainer = Color(0xFFFFDAD4),
    outline = Color(0xFF4D5775)
)

@Composable
fun StardewHubTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !darkTheme
            insetsController.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = if (darkTheme) StardewDarkColors else StardewLightColors,
        typography = StardewTypography,
        content = content
    )
}
