package com.stardewhub.app

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stardewhub.app.core.preferences.AppLanguage
import com.stardewhub.app.core.preferences.AppPreferences
import com.stardewhub.app.core.preferences.AppThemeMode
import com.stardewhub.app.core.preferences.UserSettings
import com.stardewhub.app.ui.navigation.StardewHubNavHost
import com.stardewhub.app.ui.onboarding.OnboardingScreen
import com.stardewhub.app.ui.theme.StardewHubTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    @Inject
    lateinit var appPreferences: AppPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val settings: UserSettings? by appPreferences.settingsFlow.collectAsStateWithLifecycle(
                initialValue = null
            )
            val scope = rememberCoroutineScope()

            LaunchedEffect(settings?.language) {
                val lang = settings?.language ?: return@LaunchedEffect
                val desiredLocales = when (lang) {
                    AppLanguage.SYSTEM -> LocaleListCompat.getEmptyLocaleList()
                    AppLanguage.ENGLISH -> LocaleListCompat.forLanguageTags("en")
                    AppLanguage.THAI -> LocaleListCompat.forLanguageTags("th")
                }
                if (AppCompatDelegate.getApplicationLocales().toLanguageTags() != desiredLocales.toLanguageTags()) {
                    AppCompatDelegate.setApplicationLocales(desiredLocales)
                }
            }

            StardewHubTheme(themeMode = settings?.themeMode ?: AppThemeMode.SYSTEM) {
                val loaded = settings
                when {
                    loaded == null -> {
                        Surface(modifier = Modifier.fillMaxSize()) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator()
                            }
                        }
                    }

                    !loaded.onboardingCompleted -> {
                        OnboardingScreen(
                            onFinished = {
                                scope.launch { appPreferences.setOnboardingCompleted(true) }
                            }
                        )
                    }

                    else -> {
                        StardewHubNavHost()
                    }
                }
            }
        }
    }
}
