package org.bibletranslationtools.bttrecorder2.ui.viewmodels

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.bibletranslationtools.otter.common.device.AudioConfig
import org.bibletranslationtools.shared.preferences.AppSettings
import org.bibletranslationtools.shared.preferences.AppSettings.Companion.DEFAULT_LANG_NAMES_URL
import org.bibletranslationtools.shared.preferences.IAppPreferences
import org.bibletranslationtools.shared.preferences.ThemeMode
import org.bibletranslationtools.otter.common.device.AudioDevice
import org.bibletranslationtools.otter.common.device.AudioDeviceSelector
import org.bibletranslationtools.otter.common.device.AudioSpec
import org.bibletranslationtools.otter.common.domain.languages.ImportLanguages
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

sealed interface LangNamesUpdateState {
    data object Idle : LangNamesUpdateState
    data object InProgress : LangNamesUpdateState
    data object Success : LangNamesUpdateState
    data class Error(val message: String?) : LangNamesUpdateState
}

data class SettingsUiState(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val outputDevices: List<AudioDevice> = emptyList(),
    val inputDevices: List<AudioDevice> = emptyList(),
    val selectedOutputId: String? = null,
    val selectedInputId: String? = null,
    val appLanguageTag: String? = null,
    val langNamesUrl: String = AppSettings.DEFAULT_LANG_NAMES_URL,
    val langNamesUpdateState: LangNamesUpdateState = LangNamesUpdateState.Idle
)

class SettingsViewModel : ViewModel(), KoinComponent {

    private val appPreferences: IAppPreferences by inject()
    private val deviceSelector: AudioDeviceSelector by inject()
    private val audioConfig: AudioConfig by inject()
    private val importLanguages: ImportLanguages by inject()


    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        loadDevices()
        launchLogged {
            appPreferences.appSettings.collect { settings: AppSettings ->
                _uiState.update {
                    it.copy(
                        themeMode = settings.themeMode,
                        selectedOutputId = settings.outputDeviceId,
                        selectedInputId = settings.inputDeviceId,
                        appLanguageTag = settings.appLanguageTag,
                        langNamesUrl = settings.langNamesUrl
                    )
                }
            }
        }
    }

    /** (Re)reads the currently-available hardware devices. Safe to call on resume. */
    fun loadDevices() {
        launchLogged(Dispatchers.IO) {
            val spec = audioConfig.spec
            val out = runCatching { deviceSelector.getOutputDevices(spec) }.getOrDefault(emptyList())
            val input = runCatching { deviceSelector.getInputDevices(spec) }.getOrDefault(emptyList())
            withContext(Dispatchers.Main) {
                _uiState.update { it.copy(outputDevices = out, inputDevices = input) }
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        launchLogged { appPreferences.setThemeMode(mode) }
    }

    fun selectOutputDevice(device: AudioDevice) {
        deviceSelector.selectOutputDevice(device)
        launchLogged { appPreferences.setOutputDeviceId(device.id) }
    }

    fun selectInputDevice(device: AudioDevice) {
        deviceSelector.selectInputDevice(device)
        launchLogged { appPreferences.setInputDeviceId(device.id) }
    }

    /** Persists the UI language; App applies it to the whole UI. A null tag follows the system. */
    fun setAppLanguage(tag: String?) {
        launchLogged { appPreferences.setAppLanguageTag(tag) }
    }

    fun setLangNamesUrl(url: String) {
        launchLogged { appPreferences.setLangNamesUrl(url) }
    }

    fun updateLanguageNames() {
        if (_uiState.value.langNamesUpdateState is LangNamesUpdateState.InProgress) return
        val url = _uiState.value.langNamesUrl.ifBlank { DEFAULT_LANG_NAMES_URL }
        launchLogged(Dispatchers.IO) {
            withContext(Dispatchers.Main) {
                _uiState.update { it.copy(langNamesUpdateState = LangNamesUpdateState.InProgress) }
            }
            val result = runCatching { importLanguages.update(url) }
                .onFailure { if (it is CancellationException) throw it }
            withContext(Dispatchers.Main) {
                _uiState.update {
                    it.copy(
                        langNamesUpdateState = if (result.isSuccess) {
                            LangNamesUpdateState.Success
                        } else {
                            LangNamesUpdateState.Error(result.exceptionOrNull()?.message)
                        }
                    )
                }
            }
        }
    }

    fun dismissLangNamesResult() {
        _uiState.update { it.copy(langNamesUpdateState = LangNamesUpdateState.Idle) }
    }
}
