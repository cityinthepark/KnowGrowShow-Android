package com.stoneofhope.stoneofhope.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.Contrast
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stoneofhope.stoneofhope.R
import com.stoneofhope.stoneofhope.data.sermon.ScriptCaptureDuration
import com.stoneofhope.stoneofhope.data.settings.FontSizePreference
import com.stoneofhope.stoneofhope.data.settings.ThemePreference
import com.stoneofhope.stoneofhope.ui.theme.AppTheme

/** iOS `AppSettingsView`: theme, font size, launch verse and script length, one level under Settings. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSettingsScreen(onBack: () -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val colors = AppTheme.colors
    val theme by viewModel.theme.collectAsStateWithLifecycle()
    val fontSize by viewModel.fontSize.collectAsStateWithLifecycle()
    val showOnLaunch by viewModel.showOnLaunch.collectAsStateWithLifecycle()
    val seconds by viewModel.scriptSeconds.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().background(colors.pageBackground).safeDrawingPadding().testTag("appSettings")) {
        TopAppBar(
            title = { Text(stringResource(R.string.settings_app)) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) } },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.pageBackground),
            windowInsets = WindowInsets(0),
        )
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
            SettingsGroup(footer = stringResource(R.string.settings_script_footer)) {
                ChoiceRow(
                    Icons.Outlined.Contrast, colors.purple100, stringResource(R.string.settings_theme), "settingsTheme",
                    options = ThemePreference.entries.map { it to stringResource(it.title()) }, selected = theme, onSelect = viewModel::setTheme,
                )
                SettingsDivider()
                ChoiceRow(
                    Icons.Outlined.TextFields, colors.blue100, stringResource(R.string.settings_font_size), "settingsFontSize",
                    options = FontSizePreference.entries.map { it to stringResource(it.title()) }, selected = fontSize, onSelect = viewModel::setFontSize,
                )
                SettingsDivider()
                SettingsRow(Icons.Outlined.WbSunny, colors.yellow100, stringResource(R.string.settings_show_verse), trailing = {
                    Switch(checked = showOnLaunch, onCheckedChange = viewModel::setShowOnLaunch, modifier = Modifier.testTag("settingsShowVerse"))
                })
                SettingsDivider()
                SettingsRow(Icons.Outlined.Subtitles, colors.salmon100, stringResource(R.string.settings_script_duration), trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { viewModel.setScriptSeconds(seconds - 1) }, enabled = seconds > ScriptCaptureDuration.MIN, modifier = Modifier.testTag("scriptMinus")) { Icon(Icons.Filled.Remove, null) }
                        Text(pluralStringResource(R.plurals.settings_script_value, seconds, seconds), modifier = Modifier.testTag("scriptValue"))
                        IconButton(onClick = { viewModel.setScriptSeconds(seconds + 1) }, enabled = seconds < ScriptCaptureDuration.MAX, modifier = Modifier.testTag("scriptPlus")) { Icon(Icons.Filled.Add, null) }
                    }
                })
            }
        }
    }
}

/** A row that shows the current choice and opens a menu of the others (iOS `Picker`). */
@Composable
private fun <T> ChoiceRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: androidx.compose.ui.graphics.Color,
    title: String,
    tag: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        SettingsRow(icon, tint, title, modifier = Modifier.testTag(tag), onClick = { open = true }, trailing = {
            Text(options.firstOrNull { it.first == selected }?.second.orEmpty(), color = MaterialTheme.colorScheme.onSurfaceVariant)
        })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (value, label) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { open = false; onSelect(value) }, modifier = Modifier.testTag("${tag}_$label"))
            }
        }
    }
}

private fun ThemePreference.title() = when (this) {
    ThemePreference.System -> R.string.theme_system
    ThemePreference.Light -> R.string.theme_light
    ThemePreference.Dark -> R.string.theme_dark
}

private fun FontSizePreference.title() = when (this) {
    FontSizePreference.Small -> R.string.font_small
    FontSizePreference.Medium -> R.string.font_medium
    FontSizePreference.Large -> R.string.font_large
    FontSizePreference.ExtraLarge -> R.string.font_extra_large
}
