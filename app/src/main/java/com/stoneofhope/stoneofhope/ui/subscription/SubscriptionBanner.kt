package com.stoneofhope.stoneofhope.ui.subscription

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stoneofhope.stoneofhope.R
import com.stoneofhope.stoneofhope.data.subscription.SubscriptionEntitlement
import com.stoneofhope.stoneofhope.data.subscription.SubscriptionService
import com.stoneofhope.stoneofhope.data.subscription.SubscriptionState
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** Which notice an expired subscription gets (iOS `SubscriptionBannerText`); null = none needed. */
object SubscriptionBannerText {
    @StringRes
    fun messageRes(entitlement: SubscriptionEntitlement): Int? = when (entitlement) {
        SubscriptionEntitlement.Unknown -> null
        SubscriptionEntitlement.None -> R.string.subscription_banner_expired
        is SubscriptionEntitlement.Subscription -> when (entitlement.state.phase) {
            SubscriptionState.Phase.Active -> null
            SubscriptionState.Phase.ExpiredPurged -> R.string.subscription_banner_purged
            is SubscriptionState.Phase.ExpiredPendingPurge -> R.string.subscription_banner_expired
        }
    }
}

@HiltViewModel
class SubscriptionBannerViewModel @Inject constructor(service: SubscriptionService) : ViewModel() {
    val entitlement = service.entitlement
}

/**
 * Shown when the app opens or the message changes; a tap closes it for good (until the message changes).
 * The page puts [SubscriptionBannerBar] above the navigation host and shrinks the host by its height, so
 * it never covers a top bar or back button.
 */
@Stable
class SubscriptionBannerState(@StringRes val messageRes: Int?, dismissed: Int?, val dismiss: () -> Unit) {
    val visibleRes: Int? = messageRes?.takeIf { it != dismissed }
    val visible: Boolean get() = visibleRes != null
}

@Composable
fun rememberSubscriptionBanner(viewModel: SubscriptionBannerViewModel = hiltViewModel()): SubscriptionBannerState {
    val entitlement by viewModel.entitlement.collectAsStateWithLifecycle()
    val res = SubscriptionBannerText.messageRes(entitlement)
    var dismissed by rememberSaveable { mutableStateOf<Int?>(null) }
    LaunchedEffect(res) { if (res == null) dismissed = null }
    return SubscriptionBannerState(res, dismissed) { dismissed = res }
}

@Composable
fun SubscriptionBannerBar(banner: SubscriptionBannerState) {
    val res = banner.visibleRes ?: return
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth().testTag("subscriptionBanner").clickable(onClick = banner.dismiss)) {
        Text(
            stringResource(res),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
}
