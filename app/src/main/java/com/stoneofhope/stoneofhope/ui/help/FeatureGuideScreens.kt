package com.stoneofhope.stoneofhope.ui.help

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.stoneofhope.stoneofhope.R

/** iOS `HelpView`: every feature with its icon. */
@Composable
fun FeatureGuideScreen(onBack: () -> Unit, onOpen: (DemoVideo) -> Unit) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().testTag("featureGuide")) {
        GuideTopBar(onBack) { Text(stringResource(R.string.feature_guide)) }
        LazyColumn(Modifier.fillMaxSize().testTag("featureGuideList")) {
            items(DemoVideo.entries, key = { it.id }) { video ->
                ListItem(
                    leadingContent = { DemoIconView(video) },
                    headlineContent = { Text(stringResource(video.title)) },
                    trailingContent = { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null) },
                    modifier = Modifier.clickable { onOpen(video) }.testTag("guide_${video.id}"),
                )
                HorizontalDivider(Modifier.padding(horizontal = 20.dp))
            }
        }
    }
}

/** Short description on top, the clip below at the full available height, played once. */
@Composable
fun FeatureGuideDetailScreen(video: DemoVideo, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().testTag("featureGuideDetail")) {
        GuideTopBar(onBack) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DemoIconView(video, size = 18.dp)
                Text(stringResource(video.title), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Text(
            stringResource(video.description),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
        )
        Box(Modifier.weight(1f).fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
            val clip = demoVideoClip(video, full = true)
            if (clip != null) DemoVideoView(clip.file, onFinish = onBack, uri = clip.uri) else DemoIconView(video, size = 56.dp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GuideTopBar(onBack: () -> Unit, title: @Composable () -> Unit) {
    TopAppBar(
        title = title,
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) } },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        windowInsets = WindowInsets(0),
    )
}
