package org.bibletranslationtools.bttrecorder2.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.flow.first
import org.bibletranslationtools.otter.common.device.AudioConfig
import org.bibletranslationtools.shared.preferences.AppSettings
import org.bibletranslationtools.shared.preferences.IAppPreferences
import org.bibletranslationtools.shared.preferences.ThemeMode
import org.bibletranslationtools.bttrecorder2.ui.navigation.Navigation
import org.bibletranslationtools.bttrecorder2.ui.theme.TranslationRecorderTheme
import org.bibletranslationtools.otter.common.device.AudioDeviceSelector
import org.bibletranslationtools.otter.common.device.AudioSpec
import org.koin.mp.KoinPlatform.getKoin

@Composable
fun App() {
    val navController = rememberNavController()
    val appPreferences = remember { getKoin().get<IAppPreferences>() }
    val settings by appPreferences.appSettings.collectAsState(initial = AppSettings())

    // Re-select the remembered audio devices once at startup (overriding any
    // default-first selection done during platform startup).
    LaunchedEffect(Unit) {
        val s = appPreferences.appSettings.first()
        runCatching {
            val selector = getKoin().get<AudioDeviceSelector>()
            val spec = getKoin().get<AudioConfig>().spec
            s.outputDeviceId?.let { id ->
                selector.getOutputDevices(spec).firstOrNull { it.id == id }
                    ?.let(selector::selectOutputDevice)
            }
            s.inputDeviceId?.let { id ->
                selector.getInputDevices(spec).firstOrNull { it.id == id }
                    ?.let(selector::selectInputDevice)
            }
        }
    }

    val systemDark = isSystemInDarkTheme()
    val dark = when (settings.themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colorScheme = if (dark) {
        TranslationRecorderTheme.DarkTranslationRecorderColorScheme
    } else {
        TranslationRecorderTheme.LightTranslationRecorderColorScheme
    }

    // The locale is set here, during composition and before the keyed tree below, so every
    // string under it resolves in the chosen language. stringResource() caches by locale, so the
    // tree is rebuilt when the language changes; the back stack lives in navController and stays.
    val languageTag = settings.appLanguageTag
    remember(languageTag) { AppLocale.apply(languageTag) }

    MaterialTheme(colorScheme = colorScheme) {
        key(languageTag) {
            CompositionLocalProvider(LocalLayoutDirection provides AppLocale.layoutDirection(languageTag)) {
                // Paint the app background under the system bars so the inset area
                // matches the app theme, then push the actual UI inside the safe
                // drawing area (status bar + 3-button nav bar + display cutouts).
                // On platforms without system bars (Desktop, iOS web) this is a no-op.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colorScheme.background)
                ) {
                    Box(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
                        Navigation(navController)
                    }
                }
            }
        }
    }
}
