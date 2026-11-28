package com.stoneofhope.stoneofhope.data.subscription

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/** Remembers what the app last reported for an account, and the purchase it last saw on the device. */
@Singleton
class ReconcileLog(private val prefs: SharedPreferences) {
    @Inject constructor(@ApplicationContext context: Context) :
        this(context.getSharedPreferences("subscription_reconcile", Context.MODE_PRIVATE))

    fun lastToken(uid: String): String? = prefs.getString("token_$uid", null)
    fun rememberToken(uid: String, token: String) = prefs.edit().putString("token_$uid", token).apply()

    fun reportedRecently(uid: String, difference: String, now: Instant): Boolean =
        prefs.getString("difference_$uid", null) == difference &&
            now.epochSecond - prefs.getLong("at_$uid", 0) < REPEAT_SECONDS

    fun markReported(uid: String, difference: String, now: Instant) =
        prefs.edit().putString("difference_$uid", difference).putLong("at_$uid", now.epochSecond).apply()

    private companion object {
        const val REPEAT_SECONDS = 3_600L
    }
}

/**
 * At launch and on return to the app: when Google Play on the device and the cloud record disagree (a
 * subscription the cloud does not show, one cancelled or turned back on, or one past its end), hand the
 * purchase to the backend to check with Google, without waiting for its notification. Reading the device is
 * local; the backend is only called on a difference, the same one at most once an hour. Play only lists
 * subscriptions that are still valid, so for an expiry the last purchase seen is reported. An account that
 * never had a purchase never makes the call.
 */
@Singleton
class SubscriptionReconciler @Inject constructor(
    private val billing: BillingPort,
    private val service: SubscriptionService,
    private val reporter: SubscriptionReporter,
    private val log: ReconcileLog,
) {
    suspend fun reconcile(uid: String, now: Instant = Instant.now()) {
        val owned = billing.ownedPurchases().filter { !it.isPending }
        owned.firstOrNull()?.let { log.rememberToken(uid, it.token) }
        val remembered = log.lastToken(uid)
        if (owned.isEmpty() && remembered == null) return

        service.refreshFromServer(uid)
        val entitlement = service.entitlement.value
        if (entitlement == SubscriptionEntitlement.Unknown) return // could not read the cloud: decide nothing
        val state = entitlement.subscription
        val active = state?.status == SubscriptionState.Status.Active
        val lapsed = active && state?.expiresAt?.let { !it.isAfter(now) } == true
        val fromPlay = state?.store == null || state.store == "google_play"

        val tokens = when {
            owned.isEmpty() -> if (lapsed && fromPlay) listOfNotNull(remembered) else emptyList()
            !active || lapsed -> owned.map { it.token }
            fromPlay -> owned.filter { it.autoRenewing != null && it.autoRenewing != state?.willRenew }.map { it.token }
            else -> emptyList()
        }
        if (tokens.isEmpty()) return

        val difference = "$tokens ${state?.status} ${state?.expiresAt} ${state?.willRenew} ${owned.map { it.autoRenewing }}"
        if (log.reportedRecently(uid, difference, now)) return

        var reached = false
        for (token in tokens) if (reporter.report(token) != ReportResult.Failed) reached = true
        // A failed call (offline) is not counted, so the next launch tries again.
        if (reached) {
            log.markReported(uid, difference, now)
            service.refreshFromServer(uid)
        }
    }
}
