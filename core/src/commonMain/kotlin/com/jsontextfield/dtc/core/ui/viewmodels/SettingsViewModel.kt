package com.jsontextfield.dtc.core.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jsontextfield.dtc.core.data.IPreferencesRepository
import com.jsontextfield.dtc.core.data.gtfs.GtfsUpdateService
import com.jsontextfield.dtc.core.data.gtfs.GtfsUpdateState
import com.jsontextfield.dtc.core.ui.ContrastMode
import com.jsontextfield.dtc.core.ui.ThemeMode
import com.jsontextfield.dtc.core.ui.TimeFormat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val preferencesRepository: IPreferencesRepository,
    private val gtfsUpdateService: GtfsUpdateService? = null,
) : ViewModel() {

    private val _uiState: MutableStateFlow<SettingsUIState> = MutableStateFlow(SettingsUIState())
    val uiState: StateFlow<SettingsUIState> = _uiState.asStateFlow()

    init {
        combine(
            preferencesRepository.getTheme(),
            preferencesRepository.getContrast(),
            preferencesRepository.getDynamicTheme(),
            preferencesRepository.getTimeFormat(),
            preferencesRepository.getGtfsDbVersion(),
        ) { theme, contrast, dynamicTheme, timeFormat, gtfsVersion ->
            _uiState.update {
                it.copy(
                    themeMode = theme,
                    contrastMode = contrast,
                    useDynamicTheme = dynamicTheme,
                    timeFormat = timeFormat,
                    gtfsVersion = gtfsVersion,
                )
            }
        }.launchIn(viewModelScope)

        gtfsUpdateService?.state
            ?.onEach { updateState ->
                _uiState.update { it.copy(gtfsUpdateState = updateState) }
            }
            ?.launchIn(viewModelScope)
    }

    fun onTimeFormatChange(newTimeFormat: TimeFormat) {
        viewModelScope.launch {
            preferencesRepository.setTimeFormat(newTimeFormat)
        }
    }

    fun onThemeModeChange(newThemeMode: ThemeMode) {
        viewModelScope.launch {
            preferencesRepository.setTheme(newThemeMode)
        }
    }

    fun onContrastModeChange(newContrastMode: ContrastMode) {
        viewModelScope.launch {
            preferencesRepository.setContrast(newContrastMode)
        }
    }

    fun onDynamicThemeChange(useDynamicTheme: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setDynamicTheme(useDynamicTheme)
        }
    }

    fun onUseAlertsWithLinksChange(useAlertsWithLinks: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setUseAlertsWithLinks(useAlertsWithLinks)
        }
    }

    fun onCheckForGtfsUpdate() {
        viewModelScope.launch {
            gtfsUpdateService?.updateNow(force = false)
        }
    }
}

data class SettingsUIState(
    val themeMode: ThemeMode = ThemeMode.DEFAULT,
    val contrastMode: ContrastMode = ContrastMode.NORMAL,
    val useDynamicTheme: Boolean = false,
    val timeFormat: TimeFormat = TimeFormat.RELATIVE,
    val gtfsVersion: String? = null,
    val gtfsUpdateState: GtfsUpdateState = GtfsUpdateState.Idle,
)
