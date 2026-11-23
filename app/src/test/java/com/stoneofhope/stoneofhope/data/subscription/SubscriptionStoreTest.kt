package com.stoneofhope.stoneofhope.data.subscription

import android.app.Activity
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.stoneofhope.stoneofhope.data.sync.FakeKeyVault
import com.stoneofhope.stoneofhope.data.sync.FakeRemoteStore
import com.stoneofhope.stoneofhope.data.sync.TestDevice
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric

/** The Google Play side of the purchase (iOS `SubscriptionStore`): what is asked of the store and what the device trusts afterwards. */
@RunWith(AndroidJUnit4::class)
class SubscriptionStoreTest {
    private class FakeBilling : BillingPort {
        var product: SubscriptionProduct? = SubscriptionProduct(SUBSCRIPTION_PRODUCT_ID, "Monthly", "$2.99", trialDays = 7)
        var outcome: PurchaseOutcome = PurchaseOutcome.Cancelled
        var owned: List<StorePurchase> = emptyList()
        var accountIds = mutableListOf<String>()
        var acknowledged = mutableListOf<String>()
        var external: (StorePurchase) -> Unit = {}
        var onPurchase: () -> Unit = {}
        override suspend fun loadProduct(productId: String) = product.takeIf { productId == SUBSCRIPTION_PRODUCT_ID }
        override suspend fun purchase(activity: Activity, product: SubscriptionProduct, accountId: String): PurchaseOutcome {
            accountIds += accountId
            onPurchase()
            return outcome
        }
        override suspend fun ownedPurchases() = owned
        override suspend fun acknowledge(token: String): Boolean { acknowledged += token; return true }
        override fun setExternalPurchaseListener(listener: (StorePurchase) -> Unit) { external = listener }
    }

    private val remote = FakeRemoteStore()
    private val vault = FakeKeyVault()
    private val devices = mutableListOf<TestDevice>()
    private val billing = FakeBilling()
    private val activity: Activity = Robolectric.buildActivity(Activity::class.java).get()
    private val active = SubscriptionState(SubscriptionState.Status.Active, expiresAt = Instant.parse("2026-12-20T00:00:00Z"), willRenew = true, store = "google_play")

    @After fun tearDown() = devices.forEach { it.close() }

    private fun store(): Pair<SubscriptionStore, TestDevice> {
        val a = TestDevice("a", remote, vault).also { devices += it }
        val store = SubscriptionStore(billing, a.subscriptions, a.identity, CoroutineScope(SupervisorJob() + Dispatchers.Unconfined))
        store.pollDelayMs = 0
        return store to a
    }

    @Test fun loadsTheProductOnceAndSaysSoWhenTheStoreHasNone() = runTest {
        val (store, _) = store()
        store.load()
        assertEquals("Monthly", store.product.value?.name)
        assertEquals(7, store.product.value?.trialDays)
        assertNull(store.notice.value)

        val (empty, _) = store().also { billing.product = null }
        empty.load()
        assertNull(empty.product.value)
        assertEquals(SubscriptionStore.Notice.Unavailable, empty.notice.value)
    }

    @Test fun aPurchaseCarriesTheFirebaseUidAndIsAcknowledged() = runTest {
        val (store, a) = store()
        store.load()
        billing.outcome = PurchaseOutcome.Purchased(StorePurchase("tok-1", isPending = false, acknowledged = false))
        remote.subscription.doc = active // the backend has already written it
        assertTrue(store.purchase(activity, "user-1"))
        assertEquals(listOf("user-1"), billing.accountIds)
        assertEquals(listOf("tok-1"), billing.acknowledged)
        assertEquals(SubscriptionState.Status.Active, a.subscriptions.entitlement.value.subscription?.status)
        assertFalse(store.isWorking.value)
    }

    @Test fun anAlreadyAcknowledgedPurchaseIsNotAcknowledgedAgain() = runTest {
        val (store, _) = store()
        store.load()
        billing.outcome = PurchaseOutcome.Purchased(StorePurchase("tok-1", isPending = false, acknowledged = true))
        remote.subscription.doc = active
        store.purchase(activity, "user-1")
        assertTrue(billing.acknowledged.isEmpty())
    }

    @Test fun thePurchaseOnlyCountsOnceTheBackendHasWrittenTheDocument() = runTest {
        val (store, a) = store()
        store.load()
        billing.outcome = PurchaseOutcome.Purchased(StorePurchase("tok-1", isPending = false, acknowledged = false))
        // Google took the money, but the backend never wrote `active`: the device does not trust the purchase.
        assertFalse(store.purchase(activity, "user-1"))
        assertEquals(SubscriptionEntitlement.None, a.subscriptions.entitlement.value)
        assertEquals("polled 8 times", 8, remote.subscription.reads.get())
    }

    @Test fun theNotificationMayArriveWhileThePageIsWaiting() = runTest {
        val (store, a) = store()
        store.load()
        billing.outcome = PurchaseOutcome.Purchased(StorePurchase("tok-1", isPending = false, acknowledged = false))
        remote.subscription.onRead = { if (it == 3) remote.subscription.doc = active }
        assertTrue(store.purchase(activity, "user-1"))
        assertEquals(3, remote.subscription.reads.get())
        assertEquals("google_play", a.subscriptions.entitlement.value.subscription?.store)
    }

    @Test fun pendingCancelledAndFailedPurchases() = runTest {
        val (store, _) = store()
        store.load()
        billing.outcome = PurchaseOutcome.Pending
        assertFalse(store.purchase(activity, "user-1"))
        assertEquals(SubscriptionStore.Notice.Pending, store.notice.value)
        store.clearNotice()

        billing.outcome = PurchaseOutcome.Cancelled
        assertFalse(store.purchase(activity, "user-1"))
        assertNull("cancelling is not an error", store.notice.value)

        billing.outcome = PurchaseOutcome.Failed
        assertFalse(store.purchase(activity, "user-1"))
        assertEquals(SubscriptionStore.Notice.Unavailable, store.notice.value)
        assertTrue(billing.acknowledged.isEmpty())
        assertFalse(store.isWorking.value)
    }

    @Test fun purchaseResultSaysWhetherMoneyMayHaveMoved() = runTest {
        val (store, _) = store()
        store.load()
        billing.outcome = PurchaseOutcome.Cancelled
        assertEquals(SubscriptionStore.PurchaseResult.Declined, store.purchaseResult(activity, "user-1"))
        billing.outcome = PurchaseOutcome.Pending
        assertEquals(SubscriptionStore.PurchaseResult.NotActive, store.purchaseResult(activity, "user-1"))
        billing.outcome = PurchaseOutcome.Failed
        assertEquals("nothing owned: certainly not bought", SubscriptionStore.PurchaseResult.Declined, store.purchaseResult(activity, "user-1"))
        billing.owned = listOf(StorePurchase("tok-9", isPending = false, acknowledged = true))
        assertEquals("a purchase exists: do not call it declined", SubscriptionStore.PurchaseResult.NotActive, store.purchaseResult(activity, "user-1"))
        billing.outcome = PurchaseOutcome.Purchased(StorePurchase("tok-1", isPending = false, acknowledged = false))
        assertEquals("paid, backend silent", SubscriptionStore.PurchaseResult.NotActive, store.purchaseResult(activity, "user-1"))
        remote.subscription.doc = active
        assertEquals(SubscriptionStore.PurchaseResult.Active, store.purchaseResult(activity, "user-1"))
    }

    @Test fun purchasingWithoutAProductSaysUnavailable() = runTest {
        billing.product = null
        val (store, _) = store()
        store.load()
        store.clearNotice()
        assertFalse(store.purchase(activity, "user-1"))
        assertEquals(SubscriptionStore.Notice.Unavailable, store.notice.value)
        assertTrue(billing.accountIds.isEmpty())
    }

    @Test fun restoreAcknowledgesWhatTheGoogleAccountOwnsAndSkipsPendingOnes() = runTest {
        val (store, _) = store()
        billing.owned = listOf(
            StorePurchase("owned", isPending = false, acknowledged = false),
            StorePurchase("pending", isPending = true, acknowledged = false),
            StorePurchase("done", isPending = false, acknowledged = true),
        )
        remote.subscription.doc = active
        assertTrue(store.restore("user-1"))
        assertEquals(listOf("owned"), billing.acknowledged)

        remote.subscription.doc = null
        remote.subscription.reads.set(0)
        val (second, _) = store()
        assertFalse(second.restore("user-1"))
        assertEquals("restore polls 3 times", 3, remote.subscription.reads.get())
    }

    @Test fun aPurchaseCompletedOutsideThePageIsAcknowledgedAndRefreshed() = runTest {
        val (store, a) = store()
        store.start()
        remote.subscription.doc = active
        billing.external(StorePurchase("late", isPending = false, acknowledged = false))
        assertEquals(listOf("late"), billing.acknowledged)
        assertEquals(SubscriptionState.Status.Active, a.subscriptions.entitlement.value.subscription?.status)

        billing.external(StorePurchase("still-pending", isPending = true, acknowledged = false))
        assertEquals("a pending purchase is left alone", listOf("late"), billing.acknowledged)
    }
}
