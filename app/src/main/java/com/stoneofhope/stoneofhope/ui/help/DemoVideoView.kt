package com.stoneofhope.stoneofhope.ui.help

import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import com.stoneofhope.stoneofhope.R
import com.stoneofhope.stoneofhope.ui.theme.AppTheme
import kotlinx.coroutines.delay

/** A feature's icon, with symbols scaled down to look the same size as the emoji ones. */
@Composable
fun DemoIconView(video: DemoVideo, size: Dp = 20.dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size * 1.2f).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        when (val icon = video.icon) {
            is DemoIcon.Emoji -> Text(icon.text, fontSize = with(LocalDensity.current) { (size * 0.9f).toSp() })
            is DemoIcon.Symbol -> Icon(icon.image, null, Modifier.size(size), tint = icon.tint(AppTheme.colors))
        }
    }
}

/** A clip to play: its file name and where to read it ("asset:///..." in the app, or a web address). */
data class DemoClip(val file: String, val uri: String)

/**
 * The clip for the UI language: the one in the app first (Welcome page, offline), else the one on the web
 * ([DemoCatalog]), else null (the entry shows its icon).
 */
@Composable
fun demoVideoClip(video: DemoVideo, full: Boolean): DemoClip? {
    val assets = LocalContext.current.assets
    val suffix = stringResource(R.string.demo_video_suffix)
    val bundled = remember(video, full, suffix) {
        DemoVideo.fileName(video, full, suffix, assets.list(DemoVideo.DIRECTORY).orEmpty().toSet())
    }
    if (bundled != null) return DemoClip(bundled, "asset:///${DemoVideo.DIRECTORY}/$bundled")
    val remote by produceState<String?>(null, video, full, suffix) { value = DemoCatalog.url(video, full, suffix) }
    return remote?.let { DemoClip(it.substringAfterLast('/'), it) }
}

/**
 * Muted inline clip, sized to the video's own shape inside [modifier]'s space. With [onFinish] it plays once and then
 * offers Replay / Finish; without, it loops. With [playOnce] it waits a moment on the first frame, plays once and
 * leaves a small Replay button. While not [isActive] (off screen in a pager) it is paused, and it starts
 * over each time it becomes active.
 */
@Composable
fun DemoVideoView(
    file: String,
    modifier: Modifier = Modifier,
    isActive: Boolean = true,
    corner: Dp = 16.dp,
    onFinish: (() -> Unit)? = null,
    playOnce: Boolean = false,
    uri: String = "asset:///${DemoVideo.DIRECTORY}/$file",
) {
    val context = LocalContext.current
    var finished by remember(file) { mutableStateOf(false) }
    // Both clip shapes are known up front, so the layout does not jump when the first frame arrives.
    var ratio by remember(file) { mutableFloatStateOf(if ("_full" in file) 780f / 1732f else 390f / 520f) }
    val player = remember(uri) {
        ExoPlayer.Builder(context).build().apply {
            volume = 0f
            repeatMode = if (onFinish == null && !playOnce) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            setMediaItem(MediaItem.fromUri(uri))
            prepare()
        }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) finished = true
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) ratio = videoSize.width.toFloat() / videoSize.height
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    fun restart() {
        finished = false
        player.seekTo(0)
        player.play()
    }
    LaunchedEffect(player, isActive) {
        if (isActive) {
            finished = false
            player.seekTo(0)
            // A pause on the first frame so the caption can be read before the clip moves.
            if (playOnce) delay(800)
            player.play()
        } else {
            player.pause()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { if (isActive && !finished) player.play() }

    Box(
        modifier
            .aspectRatio(ratio)
            .clip(RoundedCornerShape(corner))
            .background(AppTheme.colors.neutral20)
            .testTag("demoVideo_$file"),
    ) {
        AndroidView(
            factory = { TextureView(it) },
            update = { player.setVideoTextureView(it) },
            modifier = Modifier.matchParentSize().clearAndSetSemantics {},
        )
        if (playOnce && finished) {
            OutlinedButton(
                onClick = ::restart,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)),
                modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp).testTag("demoReplay"),
            ) {
                Icon(Icons.Filled.Replay, null, Modifier.padding(end = 6.dp).size(18.dp))
                Text(stringResource(R.string.demo_replay))
            }
        }
        if (onFinish != null && finished) {
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.35f)), contentAlignment = Alignment.TopCenter) {
                // Near the top: the clips' captions and highlights sit in the middle and lower part.
                Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f), modifier = Modifier.padding(top = 56.dp)) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = ::restart, modifier = Modifier.width(180.dp).testTag("demoReplay")) {
                            Icon(Icons.Filled.Replay, null, Modifier.padding(end = 8.dp).size(18.dp))
                            Text(stringResource(R.string.demo_replay))
                        }
                        Button(onClick = onFinish, modifier = Modifier.width(180.dp).testTag("demoFinish")) {
                            Text(stringResource(R.string.demo_finish))
                        }
                    }
                }
            }
        }
    }
}
