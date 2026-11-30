package com.stoneofhope.stoneofhope.ui.common

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext

/**
 * iOS `OrientationLock`: a phone stays in portrait except on screens that call [AllowLandscape];
 * tablets (600dp and wider) rotate freely.
 */
object OrientationLock {
    private var landscapeScreens = 0

    fun requested(smallestWidthDp: Int, landscapeScreens: Int): Int =
        if (smallestWidthDp >= 600 || landscapeScreens > 0) ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT

    /** Call again when the configuration changes: a foldable changes size. */
    fun apply(activity: Activity) {
        activity.requestedOrientation = requested(activity.resources.configuration.smallestScreenWidthDp, landscapeScreens)
    }

    internal fun landscapeScreen(activity: Activity?, shown: Boolean) {
        landscapeScreens = (landscapeScreens + if (shown) 1 else -1).coerceAtLeast(0)
        activity?.let(::apply)
    }
}

/** The screen this is on may turn to landscape while it is shown. */
@Composable
fun AllowLandscape() {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val activity = context.hostActivity()
        OrientationLock.landscapeScreen(activity, shown = true)
        onDispose { OrientationLock.landscapeScreen(activity, shown = false) }
    }
}

private tailrec fun Context.hostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.hostActivity()
    else -> null
}
