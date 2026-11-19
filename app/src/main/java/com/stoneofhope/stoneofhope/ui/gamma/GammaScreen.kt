package com.stoneofhope.stoneofhope.ui.gamma

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.stoneofhope.stoneofhope.R
import com.stoneofhope.stoneofhope.data.audio.GammaMode
import com.stoneofhope.stoneofhope.data.audio.GammaTonePlayer

/** A simple 40 Hz sound player. Plays only while this page is open; leaving the page stops it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GammaScreen(onBack: () -> Unit) {
    val player = remember { GammaTonePlayer() }
    var playing by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(GammaMode.Isochronic) }
    DisposableEffect(Unit) { onDispose { player.stop() } }

    Column(Modifier.fillMaxSize().safeDrawingPadding().testTag("gamma")) {
        TopAppBar(
            title = { Text(stringResource(R.string.gamma_title)) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) } },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            windowInsets = WindowInsets(0),
        )
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
        ) {
            Text("40 Hz", style = MaterialTheme.typography.displayMedium)
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = mode == GammaMode.Isochronic,
                    onClick = { mode = GammaMode.Isochronic; player.mode = mode },
                    label = { Text(stringResource(R.string.gamma_mode_pulse)) },
                    modifier = Modifier.fillMaxWidth().testTag("gammaPulse"),
                )
                FilterChip(
                    selected = mode == GammaMode.Pure,
                    onClick = { mode = GammaMode.Pure; player.mode = mode },
                    label = { Text(stringResource(R.string.gamma_mode_pure)) },
                    modifier = Modifier.fillMaxWidth().testTag("gammaPure"),
                )
            }
            FilledIconButton(
                onClick = {
                    if (playing) player.stop() else { player.mode = mode; player.start() }
                    playing = player.isPlaying
                },
                modifier = Modifier.size(88.dp).testTag("gammaToggle"),
            ) {
                Icon(
                    if (playing) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                    stringResource(if (playing) R.string.gamma_stop else R.string.gamma_play),
                    Modifier.size(44.dp),
                )
            }
            Text(
                stringResource(R.string.gamma_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
