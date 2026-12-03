package com.stoneofhope.stoneofhope.ui.help

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.stoneofhope.stoneofhope.ui.theme.AppTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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

/** iOS `HelpView`: two-column cards, a picture on top and the guide title below. */
@Composable
fun FeatureGuideScreen(onBack: () -> Unit, onOpen: (DemoVideo) -> Unit) {
    Column(Modifier.fillMaxSize().background(AppTheme.colors.pageBackground).safeDrawingPadding().testTag("featureGuide")) {
        GuideTopBar(onBack) { Text(stringResource(R.string.feature_guide)) }
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize().testTag("featureGuideList"),
        ) {
            items(DemoVideo.entries, key = { it.id }) { video -> GuideCard(video) { onOpen(video) } }
        }
    }
}

@Composable
private fun GuideCard(video: DemoVideo, onClick: () -> Unit) {
    val colors = AppTheme.colors
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier.clip(shape).background(colors.surface0).border(1.dp, colors.neutral20, shape)
            .clickable(onClick = onClick).testTag("guide_${video.id}"),
    ) {
        GuideCardArt(video, Modifier.fillMaxWidth().aspectRatio(4f / 3f))
        Text(
            stringResource(video.guideTitle),
            style = MaterialTheme.typography.titleSmall,
            color = colors.neutral100,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            minLines = 2,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }
}

/** A tinted tile with a small piece of the real screen and the feature's own icon, ringed like the button the clip taps. */
@Composable
private fun GuideCardArt(video: DemoVideo, modifier: Modifier) {
    val colors = AppTheme.colors
    val tint = (video.icon as? DemoIcon.Symbol)?.tint?.invoke(colors) ?: colors.blue100
    Box(modifier.background(tint.copy(alpha = 0.14f)).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        val pictureShape = RoundedCornerShape(10.dp)
        Box(
            Modifier.offset(x = (-8).dp, y = (-6).dp).size(112.dp, 75.dp)
                .shadow(3.dp, pictureShape).clip(pictureShape).background(colors.surface0),
        ) {
            val card = video.cardImage
            if (card != null) {
                Image(painterResource(card), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    val bar = Modifier.height(6.dp).clip(CircleShape).background(colors.neutral20)
                    Box(bar.width(44.dp))
                    Box(bar.fillMaxWidth())
                    Box(bar.width(70.dp))
                }
            }
        }
        DemoIconView(
            video, size = 30.dp * (if (video.icon is DemoIcon.Symbol) 0.75f else 1f),
            modifier = Modifier.offset(x = 40.dp, y = 24.dp).shadow(3.dp, CircleShape)
                .background(colors.surface0, CircleShape).border(2.dp, tint, CircleShape).size(52.dp)
                .wrapContentSize(),
        )
    }
}

/** Short description on top, the clip below at the full available height, played once. */
@Composable
fun FeatureGuideDetailScreen(video: DemoVideo, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().testTag("featureGuideDetail")) {
        GuideTopBar(onBack) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DemoIconView(video, size = 18.dp)
                Text(stringResource(video.guideTitle), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
