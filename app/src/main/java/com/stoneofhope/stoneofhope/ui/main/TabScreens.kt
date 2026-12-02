package com.stoneofhope.stoneofhope.ui.main

import android.content.Intent
import androidx.core.net.toUri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Sync
import com.stoneofhope.stoneofhope.ui.settings.SettingsChevron
import com.stoneofhope.stoneofhope.ui.settings.SettingsDivider
import com.stoneofhope.stoneofhope.ui.settings.SettingsGroup
import com.stoneofhope.stoneofhope.ui.settings.SettingsRow
import com.stoneofhope.stoneofhope.ui.theme.AppTheme
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stoneofhope.stoneofhope.data.sermon.ScriptCaptureDuration
import com.stoneofhope.stoneofhope.data.settings.FontSizePreference
import com.stoneofhope.stoneofhope.data.settings.ThemePreference
import com.stoneofhope.stoneofhope.ui.settings.OnlineResourcesViewModel
import com.stoneofhope.stoneofhope.ui.settings.SettingsViewModel
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.stoneofhope.stoneofhope.BuildConfig
import com.stoneofhope.stoneofhope.R

// Tab shells. Each tab's real content is ported from iOS in later steps; until then these show
// the tab title so the navigation can be tried end to end.

/** Large title like the iOS navigation title, with an optional trailing line (e.g. today's date). */
@Composable
private fun TabHeader(title: String, trailing: String? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, style = MaterialTheme.typography.headlineLarge)
        trailing?.let {
            Text(it, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ComingSoon() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            stringResource(R.string.tab_placeholder),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun PlaceholderTab(tab: MainTab) {
    Column(Modifier.fillMaxSize()) {
        TabHeader(stringResource(tab.title))
        ComingSoon()
    }
}

/** iOS `SettingsView`: names only; every row opens its own page. Sync conflicts shows only when there are some. */
@Composable
fun SettingsTab(
    onOpenChurch: (churchKey: String) -> Unit,
    onOpenSyncConflicts: () -> Unit,
    onOpenFeatureGuide: () -> Unit,
    onOpenVersions: () -> Unit,
    onOpenTags: () -> Unit,
    onOpenAppSettings: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
    online: OnlineResourcesViewModel = hiltViewModel(),
) {
    val colors = AppTheme.colors
    val churches by online.churches.collectAsStateWithLifecycle()
    val pendingConflicts by viewModel.pendingConflicts.collectAsStateWithLifecycle()
    val context = LocalContext.current
    fun open(url: String) = context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))

    Column(Modifier.fillMaxSize().background(colors.pageBackground).verticalScroll(rememberScrollState())) {
        TabHeader(stringResource(R.string.tab_settings))
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            if (pendingConflicts > 0) {
                SettingsGroup {
                    SettingsRow(
                        Icons.Outlined.Sync, colors.salmon100, stringResource(R.string.sync_conflicts),
                        modifier = Modifier.testTag("syncConflictsRow"), onClick = onOpenSyncConflicts,
                        trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("conflictBadge")) {
                                    Text(
                                        "$pendingConflicts",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onError,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                SettingsChevron()
                            }
                        },
                    )
                }
            }
            SettingsGroup {
                SettingsRow(
                    Icons.AutoMirrored.Outlined.MenuBook, colors.blue100, stringResource(R.string.profile_bible_version),
                    modifier = Modifier.testTag("settingsVersions"), onClick = onOpenVersions,
                )
            }
            // iOS shows one hard-coded Riverside row; here every enabled church in the catalog, one group each.
            churches.forEach { church ->
                SettingsGroup {
                    SettingsRow(
                        Icons.Outlined.AccountBalance, colors.red80, church.name,
                        modifier = Modifier.testTag("church_${church.churchKey}"), onClick = { onOpenChurch(church.churchKey) },
                    )
                }
            }
            SettingsGroup {
                SettingsRow(Icons.Outlined.Sell, colors.yellow100, stringResource(R.string.tags_my), modifier = Modifier.testTag("settingsTags"), onClick = onOpenTags)
            }
            SettingsGroup {
                SettingsRow(Icons.Outlined.Settings, colors.purple100, stringResource(R.string.settings_app), modifier = Modifier.testTag("settingsApp"), onClick = onOpenAppSettings)
                SettingsDivider()
                SettingsRow(Icons.Outlined.PlayCircle, colors.blue100, stringResource(R.string.feature_guide), modifier = Modifier.testTag("featureGuideRow"), onClick = onOpenFeatureGuide)
            }
            SettingsGroup {
                SettingsRow(Icons.Outlined.PrivacyTip, colors.neutral90, stringResource(R.string.settings_privacy), modifier = Modifier.testTag("settingsPrivacy"), onClick = { open(LegalUrls.PRIVACY) }, trailing = { LinkIcon() })
                SettingsDivider()
                SettingsRow(Icons.Outlined.Description, colors.neutral90, stringResource(R.string.settings_terms), modifier = Modifier.testTag("settingsTerms"), onClick = { open(LegalUrls.TERMS) }, trailing = { LinkIcon() })
            }
            Text(
                "${stringResource(R.string.settings_version)} ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                style = MaterialTheme.typography.bodySmall,
                color = colors.neutral50,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun LinkIcon() {
    Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, tint = AppTheme.colors.neutral50, modifier = Modifier.size(18.dp))
}

/** iOS `LegalURLs` (the non-China build). */
private object LegalUrls {
    const val PRIVACY = "https://stoneofhope.app/privacy.html"
    const val TERMS = "https://stoneofhope.app/terms.html"
}
