package com.stoneofhope.stoneofhope

import android.content.Intent
import android.content.res.Configuration
import com.stoneofhope.stoneofhope.ui.common.OrientationLock
import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.stoneofhope.stoneofhope.data.subscription.OpenAccountRequest
import com.stoneofhope.stoneofhope.data.subscription.SubscriptionNotifier
import kotlinx.coroutines.launch
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.stoneofhope.stoneofhope.ui.sermon.IncomingShare
import com.stoneofhope.stoneofhope.ui.theme.KnowGrowShowTheme
import dagger.hilt.android.AndroidEntryPoint
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import com.stoneofhope.stoneofhope.ui.effects.LocalTransformEffects
import com.stoneofhope.stoneofhope.ui.effects.TransformEffectController
import com.stoneofhope.stoneofhope.ui.effects.TransformEffectOverlay
import com.stoneofhope.stoneofhope.ui.effects.animationsOff
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stoneofhope.stoneofhope.data.settings.AppearancePreferences
import com.stoneofhope.stoneofhope.data.settings.ThemePreference
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var appearance: AppearancePreferences
    @Inject lateinit var subscriptionNotifier: SubscriptionNotifier

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        subscriptionNotifier.permissionAsked()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        OrientationLock.apply(this)
        IncomingShare.offer(intent)
        OpenAccountRequest.offer(intent)
        // The "subscription ended" notice needs the Android 13+ notification permission; ask once, only when a notice is due.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                subscriptionNotifier.wantsPermission.collect { wants ->
                    if (wants && Build.VERSION.SDK_INT >= 33) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
        setContent {
            val theme by appearance.theme.collectAsStateWithLifecycle()
            val fontSize by appearance.fontSize.collectAsStateWithLifecycle()
            val dark = when (theme) {
                ThemePreference.System -> isSystemInDarkTheme()
                ThemePreference.Light -> false
                ThemePreference.Dark -> true
            }
            // iOS sets a Dynamic Type size on the root; here the app's text scale multiplies the system one.
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale * fontSize.scale)) {
                KnowGrowShowTheme(darkTheme = dark) {
                    val context = LocalContext.current
                    val scope = rememberCoroutineScope()
                    val haptics = LocalHapticFeedback.current
                    val effects = remember {
                        TransformEffectController(
                            scope, reduceMotion = { animationsOff(context) },
                            onThump = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
                            onSettled = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                        )
                    }
                    val presetEffects = remember {
                        com.stoneofhope.stoneofhope.ui.effects.PresetEffectController(
                            scope, reduceMotion = { animationsOff(context) },
                            haptic = { strength ->
                                haptics.performHapticFeedback(
                                    if (strength == com.stoneofhope.stoneofhope.ui.effects.PresetHaptic.Light) HapticFeedbackType.TextHandleMove else HapticFeedbackType.LongPress,
                                )
                            },
                        )
                    }
                    CompositionLocalProvider(
                        LocalTransformEffects provides effects,
                        com.stoneofhope.stoneofhope.ui.effects.LocalPresetEffects provides presetEffects,
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            KnowGrowShowApp()
                            TransformEffectOverlay(effects)
                            com.stoneofhope.stoneofhope.ui.effects.PresetEffectOverlay(presetEffects)
                        }
                    }
                }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        OrientationLock.apply(this)
    }

    /** A link shared from YouTube while the app is open (single-task activity). */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        IncomingShare.offer(intent)
        OpenAccountRequest.offer(intent)
    }
}
