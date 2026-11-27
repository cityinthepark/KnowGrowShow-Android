package com.stoneofhope.stoneofhope.ui.account

import com.stoneofhope.stoneofhope.data.account.AccountService
import com.stoneofhope.stoneofhope.data.subscription.SubscriptionEntitlement
import com.stoneofhope.stoneofhope.data.subscription.SubscriptionState
import java.time.Instant

/** What the Account page decides from plain data, kept free of Compose so it can be unit tested. */
object AccountPresentation {
    /** The line under "Subscription active": when it renews or ends. */
    sealed interface Detail {
        data object None : Detail

        /** [priceShown]: this store's price applies (not bought in another store). */
        data class Renews(val on: Instant, val priceShown: Boolean) : Detail
        data class Ends(val on: Instant) : Detail
    }

    fun detail(entitlement: SubscriptionEntitlement): Detail {
        val s = entitlement.subscription ?: return Detail.None
        if (s.status != SubscriptionState.Status.Active) return Detail.None
        val end = s.expiresAt ?: return Detail.None
        return if (s.willRenew) Detail.Renews(end, priceShown = s.store == null || s.store == "google_play") else Detail.Ends(end)
    }

    fun billingIssue(entitlement: SubscriptionEntitlement): Boolean =
        entitlement.subscription?.let { it.status == SubscriptionState.Status.Active && it.billingIssue } == true

    /** The sign-in the account page and the chooser name: Google or Apple when linked, else whatever there is. */
    fun provider(user: AccountService.SignedInUser): String =
        user.providerIds.firstOrNull { it == "google.com" || it == "apple.com" } ?: user.providerIds.firstOrNull().orEmpty()
}
