package com.stoneofhope.stoneofhope.data.subscription

import android.app.Activity
import android.content.Context
import android.util.Log
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.acknowledgePurchase
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/** The one monthly subscription (a Play Console subscription with this id and one base plan). */
const val SUBSCRIPTION_PRODUCT_ID = "stoneofhope.subscription.monthly"

/** What the purchase page shows (iOS reads `Product`). [handle] is the store's own object, opaque to callers. */
data class SubscriptionProduct(
    val id: String,
    val name: String,
    val displayPrice: String,
    val trialDays: Int?,
    internal val handle: Any? = null,
    internal val offerToken: String? = null,
)

/** A purchase as the store reports it. */
data class StorePurchase(
    val token: String,
    val isPending: Boolean,
    val acknowledged: Boolean,
    /** False once cancelled; null when unknown. */
    val autoRenewing: Boolean? = null,
)

sealed interface PurchaseOutcome {
    data class Purchased(val purchase: StorePurchase) : PurchaseOutcome
    data object Pending : PurchaseOutcome

    /** This Google account already owns the subscription. */
    data object AlreadyOwned : PurchaseOutcome
    data object Cancelled : PurchaseOutcome
    data object Failed : PurchaseOutcome

    /** Failed for a reason Google Play named. */
    data class Refused(val reason: Reason) : PurchaseOutcome

    enum class Reason { Offline, NotAllowed, NotForSale }
}

/** A card problem is shown by Play's own sheet and comes back as a cancel, so it has no reason here. */
fun refusal(responseCode: Int): PurchaseOutcome = when (responseCode) {
    BillingClient.BillingResponseCode.SERVICE_DISCONNECTED,
    BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE,
    BillingClient.BillingResponseCode.NETWORK_ERROR,
    -> PurchaseOutcome.Refused(PurchaseOutcome.Reason.Offline)
    BillingClient.BillingResponseCode.BILLING_UNAVAILABLE -> PurchaseOutcome.Refused(PurchaseOutcome.Reason.NotAllowed)
    BillingClient.BillingResponseCode.ITEM_UNAVAILABLE -> PurchaseOutcome.Refused(PurchaseOutcome.Reason.NotForSale)
    else -> PurchaseOutcome.Failed
}

/** What `SubscriptionStore` needs from Google Play Billing, so its flow can be tested without the Play Store. */
interface BillingPort {
    /** Null when the store does not know the product (not created, not available in this country, Play Store missing). */
    suspend fun loadProduct(productId: String): SubscriptionProduct?

    /** Opens Google Play's purchase sheet. [accountId] becomes `obfuscatedAccountId` (the Firebase uid, so the backend can find the account). */
    suspend fun purchase(activity: Activity, product: SubscriptionProduct, accountId: String): PurchaseOutcome

    /** Subscriptions this Google account already owns (restore). Empty when the store cannot be reached. */
    suspend fun ownedPurchases(): List<StorePurchase>

    /** Google refunds a purchase that is not acknowledged within 3 days. */
    suspend fun acknowledge(token: String): Boolean

    /** Purchases completed outside a purchase flow (a pending one approved later, another device). */
    fun setExternalPurchaseListener(listener: (StorePurchase) -> Unit)
}

/** ISO-8601 billing period (`P7D`, `P1W`, `P1M`, `P1Y`, `P1M3D`) as days; months count 30, years 365. */
fun billingPeriodDays(iso: String): Int? {
    val m = Regex("""^P(?:(\d+)Y)?(?:(\d+)M)?(?:(\d+)W)?(?:(\d+)D)?$""").matchEntire(iso) ?: return null
    if (m.groupValues.drop(1).all { it.isEmpty() }) return null
    fun n(i: Int) = m.groupValues[i].toIntOrNull() ?: 0
    return n(1) * 365 + n(2) * 30 + n(3) * 7 + n(4)
}

@Singleton
class PlayBillingPort @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : BillingPort {
    private var pendingPurchase: CompletableDeferred<PurchaseOutcome>? = null
    private var external: (StorePurchase) -> Unit = {}

    private val listener = PurchasesUpdatedListener { result, purchases ->
        val flow = pendingPurchase
        if (flow != null) {
            pendingPurchase = null
            flow.complete(outcome(result, purchases))
        } else if (result.responseCode == BillingClient.BillingResponseCode.OK) {
            purchases?.forEach { external(it.toStore()) }
        }
    }

    private val client: BillingClient by lazy {
        BillingClient.newBuilder(context)
            .setListener(listener)
            .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
            .enableAutoServiceReconnection()
            .build()
    }

    override fun setExternalPurchaseListener(listener: (StorePurchase) -> Unit) {
        external = listener
    }

    private suspend fun ready(): Boolean {
        if (client.isReady) return true
        return suspendCancellableCoroutine { cont ->
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (cont.isActive) cont.resume(result.responseCode == BillingClient.BillingResponseCode.OK)
                }

                override fun onBillingServiceDisconnected() = Unit
            })
        }
    }

    /** Bounded: a device without a working Play Store can leave the connection attempt hanging for a long time. */
    override suspend fun loadProduct(productId: String): SubscriptionProduct? =
        withTimeoutOrNull(LOAD_TIMEOUT_MS) { queryProduct(productId) }

    private suspend fun queryProduct(productId: String): SubscriptionProduct? {
        if (!ready()) return null
        val params = QueryProductDetailsParams.newBuilder().setProductList(
            listOf(QueryProductDetailsParams.Product.newBuilder().setProductId(productId).setProductType(BillingClient.ProductType.SUBS).build()),
        ).build()
        val details = client.queryProductDetails(params).productDetailsList?.firstOrNull() ?: return null
        // Play lists only the offers this user may use: one with a free first phase means they are eligible for the trial.
        val offers = details.subscriptionOfferDetails.orEmpty()
        val offer = offers.firstOrNull { it.pricingPhases.pricingPhaseList.firstOrNull()?.priceAmountMicros == 0L }
            ?: offers.firstOrNull() ?: return null
        val phases = offer.pricingPhases.pricingPhaseList
        val paid = phases.lastOrNull { it.priceAmountMicros > 0 } ?: phases.lastOrNull() ?: return null
        val trial = phases.firstOrNull()?.takeIf { it.priceAmountMicros == 0L }?.let { billingPeriodDays(it.billingPeriod) }
        return SubscriptionProduct(productId, details.name, paid.formattedPrice, trial, handle = details, offerToken = offer.offerToken)
    }

    override suspend fun purchase(activity: Activity, product: SubscriptionProduct, accountId: String): PurchaseOutcome {
        val details = product.handle as? ProductDetails ?: return PurchaseOutcome.Failed
        if (!ready()) return PurchaseOutcome.Failed
        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(
                listOf(
                    BillingFlowParams.ProductDetailsParams.newBuilder()
                        .setProductDetails(details)
                        .apply { product.offerToken?.let(::setOfferToken) }
                        .build(),
                ),
            )
            .setObfuscatedAccountId(accountId)
            .build()
        val outcome = CompletableDeferred<PurchaseOutcome>()
        pendingPurchase = outcome
        val launched = client.launchBillingFlow(activity, flowParams)
        if (launched.responseCode != BillingClient.BillingResponseCode.OK) {
            pendingPurchase = null
            return refusal(launched.responseCode)
        }
        return try {
            outcome.await()
        } catch (e: CancellationException) {
            pendingPurchase = null
            throw e
        }
    }

    override suspend fun ownedPurchases(): List<StorePurchase> {
        if (!ready()) return emptyList()
        val result = client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build())
        return result.purchasesList.map { it.toStore() }
    }

    override suspend fun acknowledge(token: String): Boolean {
        if (!ready()) return false
        val result = client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(token).build())
        val ok = result.responseCode == BillingClient.BillingResponseCode.OK
        if (!ok) Log.w(TAG, "acknowledge failed: ${result.debugMessage}")
        return ok
    }

    private fun outcome(result: BillingResult, purchases: List<Purchase>?): PurchaseOutcome = when (result.responseCode) {
        BillingClient.BillingResponseCode.OK -> {
            val purchase = purchases?.firstOrNull { it.products.contains(SUBSCRIPTION_PRODUCT_ID) } ?: purchases?.firstOrNull()
            when {
                purchase == null -> PurchaseOutcome.Failed
                purchase.purchaseState == Purchase.PurchaseState.PENDING -> PurchaseOutcome.Pending
                else -> PurchaseOutcome.Purchased(purchase.toStore())
            }
        }
        BillingClient.BillingResponseCode.USER_CANCELED -> PurchaseOutcome.Cancelled
        BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> PurchaseOutcome.AlreadyOwned
        else -> refusal(result.responseCode)
    }

    private fun Purchase.toStore() = StorePurchase(
        token = purchaseToken,
        isPending = purchaseState == Purchase.PurchaseState.PENDING,
        acknowledged = isAcknowledged,
        autoRenewing = isAutoRenewing,
    )

    private companion object {
        const val TAG = "PlayBillingPort"
        const val LOAD_TIMEOUT_MS = 10_000L
    }
}
