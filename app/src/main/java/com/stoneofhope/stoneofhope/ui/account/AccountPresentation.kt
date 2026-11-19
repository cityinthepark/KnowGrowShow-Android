package com.stoneofhope.stoneofhope.ui.account

import androidx.annotation.StringRes
import com.stoneofhope.stoneofhope.R
import com.stoneofhope.stoneofhope.data.subscription.SubscriptionEntitlement
import com.stoneofhope.stoneofhope.data.subscription.SubscriptionState
import java.time.Instant

/** What the Account page decides from plain data, kept free of Compose so it can be unit tested. */
object AccountPresentation {
    const val APPLE_PROVIDER = "apple.com"
    const val APPLE_RELAY_DOMAIN = "@privaterelay.appleid.com"

    enum class EmailHint { None, AppleNoEmail, AppleRelay }

    /**
     * iOS shows [EmailHint.AppleNoEmail] when Apple is linked and no email is known at all. A private-relay
     * address ([EmailHint.AppleRelay]) is new on Android: every known address is Apple's relay, so the user
     * is told where mail to it goes (iOS says nothing there, docs/IOS_ISSUES.md Q1).
     */
    fun emailHint(providerIds: List<String>, emails: List<String>): EmailHint {
        if (APPLE_PROVIDER !in providerIds) return EmailHint.None
        if (emails.isEmpty()) return EmailHint.AppleNoEmail
        return if (emails.all { it.trim().lowercase().endsWith(APPLE_RELAY_DOMAIN) }) EmailHint.AppleRelay else EmailHint.None
    }

    @StringRes
    fun emailHintRes(hint: EmailHint): Int? = when (hint) {
        EmailHint.None -> null
        EmailHint.AppleNoEmail -> R.string.account_email_apple_hint
        EmailHint.AppleRelay -> R.string.account_email_apple_relay_hint
    }

    enum class Status { None, Active, Expired }

    /** The row's value: no document and unknown both read "None", like iOS. */
    fun status(entitlement: SubscriptionEntitlement): Status = when (val s = entitlement.subscription) {
        null -> Status.None
        else -> if (s.blocksSync) Status.Expired else Status.Active
    }

    @StringRes
    fun statusRes(status: Status): Int = when (status) {
        Status.None -> R.string.account_subscription_none
        Status.Active -> R.string.account_subscription_active
        Status.Expired -> R.string.account_subscription_expired
    }

    /** The line under the status: when an active subscription renews or ends. */
    sealed interface Detail {
        data object None : Detail
        data class Renews(val on: Instant) : Detail
        data class Ends(val on: Instant) : Detail
    }

    fun detail(entitlement: SubscriptionEntitlement): Detail {
        val s = entitlement.subscription ?: return Detail.None
        if (s.status != SubscriptionState.Status.Active) return Detail.None
        val end = s.expiresAt ?: return Detail.None
        return if (s.willRenew) Detail.Renews(end) else Detail.Ends(end)
    }

    fun billingIssue(entitlement: SubscriptionEntitlement): Boolean =
        entitlement.subscription?.let { it.status == SubscriptionState.Status.Active && it.billingIssue } == true
}
