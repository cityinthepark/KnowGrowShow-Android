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
    private var answer = ReportResult.NotRecorded
    private val reported = mutableListOf<String>()
    private val activity: Activity = Robolectric.buildActivity(Activity::class.java).get()
    private val active = SubscriptionState(SubscriptionState.Status.Active, expiresAt = Instant.parse("2026-12-20T00:00:00Z"), willRenew = true, store = "google_play")

    @After fun tearDown() = devices.forEach { it.close() }

    private fun store(): Pair<SubscriptionStore, TestDevice> {
        val a = TestDevice("a", remote, vault).also { devices += it }
        val reporter = object : SubscriptionReporter {
            override suspend fun report(purchaseToken: String): ReportResult { reported += purchaseToken; return answer }
        }
        val store = SubscriptionStore(billing, a.subscriptions, a.identity, reporter, CoroutineScope(SupervisorJob() + Dispatchers.Unconfined))
        store.pollDelayMs = 0
        return store to a
    }

    @Test fun loadsTheProductAgainEveryTimeBecauseTrialEligibilityChanges() = runTest {
        val (store, _) = store()
        store.load()
        assertEquals("Monthly", store.product.value?.name)
        assertEquals(7, store.product.value?.trialDays)
        billing.product = billing.product!!.copy(trialDays = null)
        store.load()
        assertNull(store.product.value?.trialDays)

        val (empty, _) = store().also { billing.product = null }
        empty.load()
        assertNull(empty.product.value)
    }

    @Test fun aPurchaseCarriesTheFirebaseUidAndIsAcknowledged() = runTest {
        val (store, a) = store()
        store.load()
        billing.outcome = PurchaseOutcome.Purchased(StorePurchase("tok-1", isPending = false, acknowledged = false))
        remote.subscription.doc = active // the backend has already written it
        assertEquals(SubscriptionStore.PurchaseResult.Active, store.purchase(activity, "user-1"))
        assertEquals(listOf("user-1"), billing.accountIds)
        assertEquals(listOf("tok-1"), billing.acknowledged)
        assertEquals(SubscriptionState.Status.Active, a.subscriptions.entitlement.value.subscription?.status)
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
        assertEquals(SubscriptionStore.PurchaseResult.Activating, store.purchase(activity, "user-1"))
        assertEquals(SubscriptionEntitlement.None, a.subscriptions.entitlement.value)
        assertEquals("polled 8 times", 8, remote.subscription.reads.get())
    }

    @Test fun theNotificationMayArriveWhileThePageIsWaiting() = runTest {
        val (store, a) = store()
        store.load()
        billing.outcome = PurchaseOutcome.Purchased(StorePurchase("tok-1", isPending = false, acknowledged = false))
        remote.subscription.onRead = { if (it == 3) remote.subscription.doc = active }
        assertEquals(SubscriptionStore.PurchaseResult.Active, store.purchase(activity, "user-1"))
        assertEquals(3, remote.subscription.reads.get())
        assertEquals("google_play", a.subscriptions.entitlement.value.subscription?.store)
    }

    @Test fun theResultSaysWhetherMoneyMayHaveMoved() = runTest {
        val (store, _) = store()
        store.load()
        suspend fun buy() = store.purchase(activity, "user-1")
        billing.outcome = PurchaseOutcome.Cancelled
        assertEquals(SubscriptionStore.PurchaseResult.Declined, buy())
        billing.outcome = PurchaseOutcome.Pending
        assertEquals(SubscriptionStore.PurchaseResult.Pending, buy())
        billing.outcome = PurchaseOutcome.Failed
        assertEquals("nothing owned: certainly not bought", SubscriptionStore.PurchaseResult.Unavailable, buy())
        billing.outcome = refusal(com.android.billingclient.api.BillingClient.BillingResponseCode.NETWORK_ERROR)
        assertEquals(SubscriptionStore.PurchaseResult.Offline, buy())
        billing.outcome = refusal(com.android.billingclient.api.BillingClient.BillingResponseCode.BILLING_UNAVAILABLE)
        assertEquals(SubscriptionStore.PurchaseResult.NotAllowed, buy())
        billing.outcome = refusal(com.android.billingclient.api.BillingClient.BillingResponseCode.ITEM_UNAVAILABLE)
        assertEquals(SubscriptionStore.PurchaseResult.NotForSale, buy())
        assertTrue(billing.acknowledged.isEmpty())
        billing.owned = listOf(StorePurchase("tok-9", isPending = false, acknowledged = true))
        assertEquals("a purchase exists: do not call it failed", SubscriptionStore.PurchaseResult.Activating, buy())
        billing.outcome = PurchaseOutcome.Purchased(StorePurchase("tok-1", isPending = false, acknowledged = false))
        assertEquals("paid, backend silent", SubscriptionStore.PurchaseResult.Activating, buy())
        remote.subscription.doc = active
        assertEquals(SubscriptionStore.PurchaseResult.Active, buy())
    }

    @Test fun alreadyOwnedRestoresInsteadOfSellingAgain() = runTest {
        val (store, _) = store()
        store.load()
        billing.outcome = PurchaseOutcome.AlreadyOwned
        assertEquals("Google says owned but lists nothing yet", SubscriptionStore.PurchaseResult.Activating, store.purchase(activity, "user-1"))
        billing.owned = listOf(StorePurchase("tok-2", isPending = false, acknowledged = false))
        remote.subscription.doc = active
        assertEquals(SubscriptionStore.PurchaseResult.Active, store.purchase(activity, "user-1"))
        assertEquals(listOf("tok-2"), billing.acknowledged)
    }

    @Test fun purchasingWithoutAProductIsUnavailable() = runTest {
        billing.product = null
        val (store, _) = store()
        store.load()
        assertEquals(SubscriptionStore.PurchaseResult.Unavailable, store.purchase(activity, "user-1"))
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
        assertEquals(SubscriptionStore.PurchaseResult.Active, store.restore("user-1"))
        assertEquals(listOf("owned"), billing.acknowledged)

        remote.subscription.doc = null
        remote.subscription.reads.set(0)
        val (second, _) = store()
        assertEquals(SubscriptionStore.PurchaseResult.Activating, second.restore("user-1"))
        assertEquals("restore polls 3 times", 3, remote.subscription.reads.get())

        billing.owned = emptyList()
        assertEquals(SubscriptionStore.PurchaseResult.Declined, second.restore("user-1"))
    }

    @Test fun anOwnedSubscriptionIsReportedAndOneOfAnotherAccountSaysSo() = runTest {
        val (store, _) = store()
        billing.owned = listOf(StorePurchase("owned", isPending = false, acknowledged = true))
        answer = ReportResult.OtherAccount
        assertEquals(SubscriptionStore.PurchaseResult.OtherAccount, store.restore("user-1"))
        assertEquals(listOf("owned"), reported)
        assertEquals(ReportResult.OtherAccount, ReportResult.of(mapOf("applied" to false, "reason" to "other_account")))
        assertEquals(ReportResult.Recorded, ReportResult.of(mapOf("applied" to false, "reason" to "up_to_date")))
        assertEquals(ReportResult.NotRecorded, ReportResult.of(null))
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
