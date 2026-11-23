package com.stoneofhope.stoneofhope.ui.subscription

import androidx.annotation.StringRes
import com.stoneofhope.stoneofhope.R
import com.stoneofhope.stoneofhope.data.subscription.SubscriptionEntitlement
import com.stoneofhope.stoneofhope.data.subscription.SubscriptionState

/**
 * Which notice an expired subscription gets on the Account page (iOS `SubscriptionBannerText`); null = none needed.
 * The in-app banner that used to show this above every page is gone: an expiry is announced by a system
 * notification instead (`SubscriptionNotifier`), and the Account page keeps the text.
 */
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
