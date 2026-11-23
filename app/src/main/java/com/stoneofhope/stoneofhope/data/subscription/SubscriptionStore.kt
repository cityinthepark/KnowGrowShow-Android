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
 * `subscriptions/{uid}` (with `store: google_play`), which [SubscriptionService] watches.
 */
@Singleton
class SubscriptionStore @Inject constructor(
    private val billing: BillingPort,
    private val service: SubscriptionService,
    private val identity: SyncIdentity,
    @param:ApplicationScope private val scope: CoroutineScope,
) {
    enum class Notice { Unavailable, Pending }

    private val _product = MutableStateFlow<SubscriptionProduct?>(null)
    val product: StateFlow<SubscriptionProduct?> = _product.asStateFlow()
    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()
    private val _isWorking = MutableStateFlow(false)
    val isWorking: StateFlow<Boolean> = _isWorking.asStateFlow()
    private val _notice = MutableStateFlow<Notice?>(null)
    val notice: StateFlow<Notice?> = _notice.asStateFlow()

    /** Pause between checks while waiting for the backend; tests set it to 0. */
    internal var pollDelayMs = 2_000L
    private var started = false

    fun clearNotice() { _notice.value = null }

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

    suspend fun load() {
        if (_product.value != null || _isLoading.value) return
        _isLoading.value = true
        try {
            _product.value = billing.loadProduct(SUBSCRIPTION_PRODUCT_ID)
            if (_product.value == null) _notice.value = Notice.Unavailable
        } finally {
            _isLoading.value = false
        }
    }

    /** How a purchase attempt ended, for callers that must know whether money may have moved. */
    enum class PurchaseResult {
        /** Active on the server. */
        Active,

        /** Paid or waiting for approval, but not active yet (or unknown): never undo anything the user did. */
        NotActive,

        /** Certainly nothing was bought (cancelled, refused, no product). */
        Declined,
    }

    /** Returns true once the subscription is active on the server. */
    suspend fun purchase(activity: Activity, uid: String): Boolean = purchaseResult(activity, uid) == PurchaseResult.Active

    suspend fun purchaseResult(activity: Activity, uid: String): PurchaseResult {
        val product = _product.value
        if (product == null) {
            _notice.value = Notice.Unavailable
            return PurchaseResult.Declined
        }
        _isWorking.value = true
        return try {
            when (val outcome = billing.purchase(activity, product, uid)) {
                is PurchaseOutcome.Purchased -> {
                    finish(outcome.purchase)
                    if (waitForActivation(uid)) PurchaseResult.Active else PurchaseResult.NotActive
                }
                PurchaseOutcome.Pending -> { _notice.value = Notice.Pending; PurchaseResult.NotActive }
                PurchaseOutcome.Cancelled -> PurchaseResult.Declined
                PurchaseOutcome.Failed -> {
                    _notice.value = Notice.Unavailable
                    // "Failed" is not proof that nothing was bought: only call it declined when this account owns nothing.
                    if (ownsNothing()) PurchaseResult.Declined else PurchaseResult.NotActive
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "purchase failed", e)
            _notice.value = Notice.Unavailable
            PurchaseResult.NotActive // unknown whether the store charged: keep everything
        } finally {
            _isWorking.value = false
        }
    }

    private suspend fun ownsNothing(): Boolean = try {
        billing.ownedPurchases().isEmpty()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    /** Re-reads what this Google account already owns, acknowledges it, and waits for the backend. */
    suspend fun restore(uid: String): Boolean {
        _isWorking.value = true
        return try {
            billing.ownedPurchases().filter { !it.isPending }.forEach { finish(it) }
            waitForActivation(uid, attempts = 3)
        } finally {
            _isWorking.value = false
        }
    }

    private suspend fun finish(purchase: StorePurchase) {
        if (!purchase.acknowledged) billing.acknowledge(purchase.token)
    }

    /** The backend writes the subscription document after Google's notification arrives, so poll briefly. */
    private suspend fun waitForActivation(uid: String, attempts: Int = 8): Boolean {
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
