package com.jsontextfield.dtc.ui.views

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.jsontextfield.dtc.core.data.gtfs.GtfsUpdateState
import com.jsontextfield.dtc.core.ui.ContrastMode
import com.jsontextfield.dtc.core.ui.ThemeMode
import com.jsontextfield.dtc.core.ui.TimeFormat
import com.jsontextfield.dtc.core.ui.components.BackButton
import com.jsontextfield.dtc.core.ui.theme.isDynamicThemeEnabled
import com.jsontextfield.dtc.core.ui.viewmodels.SettingsViewModel
import dtc.composeapp.generated.resources.Res
import dtc.composeapp.generated.resources.appearance
import dtc.composeapp.generated.resources.check_for_updates
import dtc.composeapp.generated.resources.contrast
import dtc.composeapp.generated.resources.dynamic_theme
import dtc.composeapp.generated.resources.schedule_checking
import dtc.composeapp.generated.resources.schedule_database
import dtc.composeapp.generated.resources.schedule_downloading
import dtc.composeapp.generated.resources.schedule_up_to_date
import dtc.composeapp.generated.resources.schedule_updated
import dtc.composeapp.generated.resources.schedule_version_bundled
import dtc.composeapp.generated.resources.schedule_version_value
import dtc.composeapp.generated.resources.settings
import dtc.composeapp.generated.resources.theme
import dtc.composeapp.generated.resources.time_format
import dtc.composeapp.generated.resources.transit_data
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel


@Composable
fun SettingsScreen(
    settingsViewModel: SettingsViewModel = koinViewModel<SettingsViewModel>(),
    onBackPressed: () -> Unit = {},
) {
    val uiState by settingsViewModel.uiState.collectAsState()
    SettingsScreenContent(
        themeMode = uiState.themeMode,
        contrastMode = uiState.contrastMode,
        useDynamicTheme = uiState.useDynamicTheme,
        timeFormat = uiState.timeFormat,
        gtfsVersion = uiState.gtfsVersion,
        gtfsUpdateState = uiState.gtfsUpdateState,
        onBackPressed = onBackPressed,
        onThemeChanged = settingsViewModel::onThemeModeChange,
        onContrastChanged = settingsViewModel::onContrastModeChange,
        onDynamicThemeChanged = settingsViewModel::onDynamicThemeChange,
        onTimeFormatChanged = settingsViewModel::onTimeFormatChange,
        onCheckForGtfsUpdate = settingsViewModel::onCheckForGtfsUpdate,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreenContent(
    themeMode: ThemeMode = ThemeMode.DEFAULT,
    contrastMode: ContrastMode = ContrastMode.NORMAL,
    useDynamicTheme: Boolean = false,
    timeFormat: TimeFormat = TimeFormat.RELATIVE,
    gtfsVersion: String? = null,
    gtfsUpdateState: GtfsUpdateState = GtfsUpdateState.Idle,
    onBackPressed: () -> Unit = {},
    onThemeChanged: (ThemeMode) -> Unit = {},
    onContrastChanged: (ContrastMode) -> Unit = {},
    onDynamicThemeChanged: (Boolean) -> Unit = {},
    onTimeFormatChanged: (TimeFormat) -> Unit = {},
    onCheckForGtfsUpdate: () -> Unit = {},
) {
    Scaffold(topBar = {
        TopAppBar(
            title = {
                Text(stringResource(Res.string.settings))
            },
            navigationIcon = {
                BackButton(onBackPressed)
            },
            modifier = Modifier.shadow(4.dp),
        )
    }) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .padding(it)
                .verticalScroll(rememberScrollState())
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 400.dp)
                    .padding(vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    stringResource(Res.string.appearance),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                ThemeSetting(
                    themeMode,
                    onThemeChanged = onThemeChanged,
                    modifier = Modifier.fillMaxWidth(),
                )
                ContrastSetting(
                    contrastMode,
                    onContrastChanged = onContrastChanged,
                    isEnabled = !useDynamicTheme,
                    modifier = Modifier.fillMaxWidth()
                )
                if (isDynamicThemeEnabled()) {
                    SettingsSwitchItem(
                        text = stringResource(Res.string.dynamic_theme),
                        checked = useDynamicTheme,
                        onCheckedChange = onDynamicThemeChanged,
                    )
                }
                TimeSetting(
                    timeFormat,
                    onTimeFormatChanged = onTimeFormatChanged,
                    modifier = Modifier.fillMaxWidth(),
                )
                HorizontalDivider()
                Text(
                    stringResource(Res.string.transit_data),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                GtfsUpdateSetting(
                    version = gtfsVersion,
                    updateState = gtfsUpdateState,
                    onCheckForUpdate = onCheckForGtfsUpdate,
                )
            }
        }
    }
}

@Composable
private fun GtfsUpdateSetting(
    version: String?,
    updateState: GtfsUpdateState,
    onCheckForUpdate: () -> Unit,
) {
    val isBusy = updateState is GtfsUpdateState.Checking || updateState is GtfsUpdateState.Downloading
    val statusText = when (updateState) {
        GtfsUpdateState.Idle -> {
            if (version != null) {
                stringResource(Res.string.schedule_version_value, version)
            } else {
                stringResource(Res.string.schedule_version_bundled)
            }
        }
        GtfsUpdateState.Checking -> stringResource(Res.string.schedule_checking)
        GtfsUpdateState.Downloading -> stringResource(Res.string.schedule_downloading)
        is GtfsUpdateState.UpToDate -> {
            val v = updateState.version ?: version
            if (v != null) {
                "${stringResource(Res.string.schedule_up_to_date)} ($v)"
            } else {
                stringResource(Res.string.schedule_up_to_date)
            }
        }
        is GtfsUpdateState.Updated -> stringResource(Res.string.schedule_updated, updateState.version)
        is GtfsUpdateState.Error -> updateState.message
    }

    ListItem(
        headlineContent = { Text(stringResource(Res.string.schedule_database)) },
        supportingContent = {
            Text(
                text = statusText,
                color = if (updateState is GtfsUpdateState.Error) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        },
        trailingContent = {
            if (isBusy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.dp,
                )
            } else {
                FilledTonalButton(onClick = onCheckForUpdate) {
                    Text(stringResource(Res.string.check_for_updates))
                }
            }
        },
    )
}

@Composable
private fun ThemeSetting(
    themeMode: ThemeMode,
    modifier: Modifier = Modifier,
    onThemeChanged: (ThemeMode) -> Unit = {}
) {
    Column(modifier = modifier) {
        Text(stringResource(Res.string.theme))
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            ThemeMode.entries.forEach {
                SegmentedButton(
                    selected = themeMode == it,
                    onClick = { onThemeChanged(it) },
                    shape = SegmentedButtonDefaults.itemShape(it.ordinal, ThemeMode.entries.size),
                    label = {
                        Text(stringResource(it.key))
                    },
                )
            }
        }
    }
}

@Composable
private fun ContrastSetting(
    contrastMode: ContrastMode,
    modifier: Modifier = Modifier,
    isEnabled: Boolean = true,
    onContrastChanged: (ContrastMode) -> Unit = {}
) {
    Column(modifier = modifier) {
        Text(stringResource(Res.string.contrast))
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            ContrastMode.entries.forEach {
                SegmentedButton(
                    selected = contrastMode == it,
                    onClick = { onContrastChanged(it) },
                    shape = SegmentedButtonDefaults.itemShape(it.ordinal, ContrastMode.entries.size),
                    label = {
                        Text(stringResource(it.key))
                    },
                    enabled = isEnabled,
                )
            }
        }
    }
}

@Composable
private fun TimeSetting(
    timeFormat: TimeFormat,
    modifier: Modifier = Modifier,
    onTimeFormatChanged: (TimeFormat) -> Unit = {},
) {
    Column(modifier = modifier) {
        Text(stringResource(Res.string.time_format))
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            TimeFormat.entries.forEach {
                SegmentedButton(
                    selected = timeFormat == it,
                    onClick = { onTimeFormatChanged(it) },
                    shape = SegmentedButtonDefaults.itemShape(it.ordinal, TimeFormat.entries.size),
                    label = {
                        Text(stringResource(it.key))
                    }
                )
            }
        }
    }
}

@Composable
private fun RadioListItem(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        RadioButton(false, onClick = {})
        Text(text)
    }
}

@Composable
private fun SettingsSwitchItem(
    text: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    ListItem(
        headlineContent = { Text(text) },
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange
            )
        },
        modifier = Modifier.clickable { onCheckedChange(!checked) }
    )
}


@Preview
@Composable
fun SettingsScreenPreview() {
    SettingsScreenContent()
}