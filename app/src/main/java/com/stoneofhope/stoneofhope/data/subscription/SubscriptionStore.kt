package com.stoneofhope.stoneofhope.data.subscription

import android.app.Activity
import android.util.Log
import com.stoneofhope.stoneofhope.data.sync.ApplicationScope
import com.stoneofhope.stoneofhope.data.sync.SyncIdentity
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The purchase side (iOS `SubscriptionStore`, StoreKit there; Google Play Billing here). A purchase carries
 * `obfuscatedAccountId` = the Firebase uid, so the backend can map Google's server notifications back to
 * the account (an arbitrary string up to 64 characters is allowed, unlike Apple's UUID `appAccountToken`).
 * The result is never trusted on the device: the entitlement only changes when the backend writes
 * `subscriptions/{uid}` (with `store: google_play`), which [SubscriptionService] watches. A purchase the
 * server does not show yet is reported to it ([SubscriptionReporter]).
 */
@Singleton
class SubscriptionStore @Inject constructor(
    private val billing: BillingPort,
    private val service: SubscriptionService,
    private val identity: SyncIdentity,
    private val reporter: SubscriptionReporter,
    @param:ApplicationScope private val scope: CoroutineScope,
) {
    private val _product = MutableStateFlow<SubscriptionProduct?>(null)
    val product: StateFlow<SubscriptionProduct?> = _product.asStateFlow()
    private var loading = false

    /** Pause between checks while waiting for the backend; tests set it to 0. */
    internal var pollDelayMs = 2_000L
    private var started = false

    /** Starts listening for purchases completed outside the app (a pending one approved later, another device). */
    fun start() {
        if (started) return
        started = true
        billing.setExternalPurchaseListener { purchase ->
            if (purchase.isPending) return@setExternalPurchaseListener
            scope.launch {
                finish(purchase)
                identity.sessionUid?.let { service.refreshFromServer(it) }
            }
        }
    }

    private val _ownsSubscription = MutableStateFlow(false)

    /** Whether this Google account has a subscription right now (Play does not tell about ended ones). */
    val ownsSubscription: StateFlow<Boolean> = _ownsSubscription.asStateFlow()

    /** Reads the product again every time: whether the free trial is still offered changes after a purchase. */
    suspend fun load() {
        if (loading) return
        loading = true
        try {
            billing.loadProduct(SUBSCRIPTION_PRODUCT_ID)?.let { _product.value = it }
            _ownsSubscription.value = try {
                billing.ownedPurchases().isNotEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
        } finally {
            loading = false
        }
    }

    /** How a purchase or restore ended. */
    enum class PurchaseResult {
        /** Active on the server. */
        Active,

        /** Waiting for approval: nothing charged yet. */
        Pending,

        /** Google Play has the subscription (or we cannot tell), the server does not show it yet. */
        Activating,

        /** Cancelled: certainly nothing charged. */
        Declined,

        /** The store could not sell it: nothing charged. */
        Unavailable,

        /** No connection to Google Play: nothing charged. */
        Offline,

        /** Google Play cannot take payments on this device or account: nothing charged. */
        NotAllowed,

        /** Not sold to this Play account (country / region): nothing charged. */
        NotForSale,

        /** This Google account's subscription is in use by another account. */
        OtherAccount,
    }

    suspend fun purchase(activity: Activity, uid: String): PurchaseResult {
        val product = _product.value ?: return PurchaseResult.Unavailable
        return try {
            when (val outcome = billing.purchase(activity, product, uid)) {
                is PurchaseOutcome.Purchased -> {
                    finish(outcome.purchase)
                    activate(uid, listOf(outcome.purchase))
                }
                PurchaseOutcome.AlreadyOwned -> restore(uid).let { if (it == PurchaseResult.Declined) PurchaseResult.Activating else it }
                PurchaseOutcome.Pending -> PurchaseResult.Pending
                PurchaseOutcome.Cancelled -> PurchaseResult.Declined
                // "Failed" is not proof that nothing was bought: only say so when this Google account owns nothing.
                PurchaseOutcome.Failed -> if (ownsNothing()) PurchaseResult.Unavailable else PurchaseResult.Activating
                is PurchaseOutcome.Refused -> if (!ownsNothing()) PurchaseResult.Activating else when (outcome.reason) {
                    PurchaseOutcome.Reason.Offline -> PurchaseResult.Offline
                    PurchaseOutcome.Reason.NotAllowed -> PurchaseResult.NotAllowed
                    PurchaseOutcome.Reason.NotForSale -> PurchaseResult.NotForSale
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "purchase failed", e)
            if (ownsNothing()) PurchaseResult.Unavailable else PurchaseResult.Activating
        }
    }

    private suspend fun ownsNothing(): Boolean = try {
        billing.ownedPurchases().isEmpty()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    /** Re-reads what this Google account already owns, acknowledges it, and waits for the backend. [PurchaseResult.Declined]: nothing to restore. */
    suspend fun restore(uid: String): PurchaseResult {
        val owned = billing.ownedPurchases()
        val paid = owned.filter { !it.isPending }
        paid.forEach { finish(it) }
        if (paid.isNotEmpty()) return activate(uid, paid, attempts = 3)
        return when {
            waitForActivation(uid, attempts = 1) -> PurchaseResult.Active
            owned.isNotEmpty() -> PurchaseResult.Pending
            else -> PurchaseResult.Declined
        }
    }

    /** Google Play has the subscription: tell the backend, then wait for the server record. */
    private suspend fun activate(uid: String, purchases: List<StorePurchase>, attempts: Int = 8): PurchaseResult {
        val answers = purchases.map { reporter.report(it.token) }
        if (ReportResult.OtherAccount in answers && ReportResult.Recorded !in answers) return PurchaseResult.OtherAccount
        return if (waitForActivation(uid, attempts)) PurchaseResult.Active else PurchaseResult.Activating
    }

    private suspend fun finish(purchase: StorePurchase) {
        if (!purchase.acknowledged) billing.acknowledge(purchase.token)
    }

    /** The record is written by the report or by Google's notification, so poll briefly. */
    private suspend fun waitForActivation(uid: String, attempts: Int): Boolean {
        for (attempt in 0 until attempts) {
            service.refreshFromServer(uid)
            if (service.entitlement.value.subscription?.status == SubscriptionState.Status.Active) return true
            if (attempt < attempts - 1) delay(pollDelayMs)
        }
        return false
    }

    private companion object {
        const val TAG = "SubscriptionStore"
    }
}
