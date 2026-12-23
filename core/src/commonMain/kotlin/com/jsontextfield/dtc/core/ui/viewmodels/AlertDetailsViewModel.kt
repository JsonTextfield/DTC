package com.jsontextfield.dtc.core.ui.viewmodels

import androidx.compose.ui.graphics.Color
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jsontextfield.dtc.core.data.IPreferencesRepository
import com.jsontextfield.dtc.core.data.ITransitRepository
import com.jsontextfield.dtc.core.entities.Alert
import com.jsontextfield.dtc.core.network.isAdEnabled
import com.jsontextfield.dtc.core.ui.Status
import com.jsontextfield.dtc.core.ui.TimeFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AlertDetailsViewModel(
    private val transitRepository: ITransitRepository,
    private val preferencesRepository: IPreferencesRepository,
    private val alertId: String,
) : ViewModel() {

    private val _uiState: MutableStateFlow<AlertDetailsUIState> = MutableStateFlow(AlertDetailsUIState())
    val uiState: StateFlow<AlertDetailsUIState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val isAdEnabled = try {
                isAdEnabled()
            } catch (_: Exception) {
                false
            }
            _uiState.update {
                it.copy(
                    isAdEnabled = isAdEnabled
                )
            }
        }

        preferencesRepository.getTimeFormat().map { timeFormat ->
            _uiState.update {
                it.copy(timeFormat = timeFormat)
            }
        }.launchIn(viewModelScope)
    }

    fun loadAlert(language: String = "en") {
        _uiState.update {
            it.copy(
                status = Status.LOADING,
            )
        }
        transitRepository.getAllAlerts(language).map { alerts ->
            try {
                val alert = alerts.firstOrNull { it.id == alertId }
                if (alert != null) {
                    viewModelScope.launch {
                        val routeColors = mutableMapOf<String, Color>()
                        val routeTextColors = mutableMapOf<String, Color>()
                        for (line in alert.affectedLines) {
                            val color = withContext(Dispatchers.IO) {
                                transitRepository.getRouteColor(line)
                            }
                            val textColor = withContext(Dispatchers.IO) {
                                transitRepository.getRouteTextColor(line)
                            }
                            routeColors[line] = color
                            routeTextColors[line] = textColor
                        }
                        _uiState.update {
                            it.copy(
                                routeColors = routeColors,
                                routeTextColors = routeTextColors,
                            )
                        }
                    }
                }
                _uiState.update {
                    it.copy(
                        status = Status.LOADED,
                        alert = alert ?: throw Exception("Alert not found")
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        status = Status.ERROR
                    )
                }
            }
        }.launchIn(viewModelScope)
    }
}

data class AlertDetailsUIState(
    val status: Status = Status.LOADING,
    val timeFormat: TimeFormat = TimeFormat.RELATIVE,
    val alert: Alert? = null,
    val routeColors: Map<String, Color> = emptyMap(),
    val routeTextColors: Map<String, Color> = emptyMap(),
    val isAdEnabled: Boolean = false,
)