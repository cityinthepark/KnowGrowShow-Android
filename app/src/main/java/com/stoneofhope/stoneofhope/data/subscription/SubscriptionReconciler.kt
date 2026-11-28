package com.stoneofhope.stoneofhope.data.subscription

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/** Remembers on which day the app last reported a purchase for an account. */
@Singleton
class ReconcileLog(private val prefs: SharedPreferences) {
    @Inject constructor(@ApplicationContext context: Context) :
        this(context.getSharedPreferences("subscription_reconcile", Context.MODE_PRIVATE))

    fun lastReportDay(uid: String): String? = prefs.getString("day_$uid", null)
    fun markReported(uid: String, day: String) = prefs.edit().putString("day_$uid", day).apply()
}

/**
 * Once a day, at most: if this Google account owns a subscription on the device but the cloud does not show
 * an active one (a notification from Google was lost or late), hand the purchase to the backend to verify
 * and write. Google Play only lists subscriptions that are still valid on the device, so "nothing owned" says
 * nothing about an expiry and is skipped; an expiry is left to Google's notification and the web app's own
 * grace rule. An account with no subscription never makes the call.
 */
@Singleton
class SubscriptionReconciler @Inject constructor(
    private val billing: BillingPort,
    private val service: SubscriptionService,
    private val reporter: SubscriptionReporter,
    private val log: ReconcileLog,
) {
    suspend fun reconcile(uid: String, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()) {
        val owned = billing.ownedPurchases().filter { !it.isPending }
        if (owned.isEmpty()) return

        service.refreshFromServer(uid)
        val entitlement = service.entitlement.value
        if (entitlement == SubscriptionEntitlement.Unknown) return // could not read the cloud: decide nothing
        if (entitlement.subscription?.status == SubscriptionState.Status.Active) return

        val today = LocalDate.ofInstant(now, zone).toString()
        if (log.lastReportDay(uid) == today) return

        var reached = false
        for (purchase in owned) if (reporter.report(purchase.token) != ReportResult.Failed) reached = true
        // A failed call (offline) is not counted, so the next launch tries again.
        if (reached) {
            log.markReported(uid, today)
            service.refreshFromServer(uid)
        }
    }
}
