package com.stoneofhope.stoneofhope.data.subscription

import android.app.Activity
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.stoneofhope.stoneofhope.data.sync.FakeKeyVault
import com.stoneofhope.stoneofhope.data.sync.FakeRemoteStore
import com.stoneofhope.stoneofhope.data.sync.TestDevice
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The daily check that repairs a lost Google notification: only a purchase on the device and a cloud that disagrees. */
@RunWith(AndroidJUnit4::class)
class SubscriptionReconcilerTest {
    private class FakeBilling(var owned: List<StorePurchase> = emptyList()) : BillingPort {
        override suspend fun loadProduct(productId: String): SubscriptionProduct? = null
        override suspend fun purchase(activity: Activity, product: SubscriptionProduct, accountId: String) = PurchaseOutcome.Cancelled
        override suspend fun ownedPurchases() = owned
        override suspend fun acknowledge(token: String) = true
        override fun setExternalPurchaseListener(listener: (StorePurchase) -> Unit) = Unit
    }

    private class FakeReporter(var reachable: Boolean = true, val onReport: () -> Unit = {}) : SubscriptionReporter {
        val tokens = mutableListOf<String>()
        override suspend fun report(purchaseToken: String): ReportResult {
            tokens += purchaseToken
            if (!reachable) return ReportResult.Failed
            onReport()
            return ReportResult.Recorded
        }
    }

    private val remote = FakeRemoteStore()
    private val devices = mutableListOf<TestDevice>()
    private val billing = FakeBilling()
    private val now = Instant.parse("2026-11-25T10:00:00Z")
    private val active = SubscriptionState(SubscriptionState.Status.Active, expiresAt = Instant.parse("2026-12-20T00:00:00Z"), willRenew = true, store = "google_play")
    private val owned = StorePurchase("tok-1", isPending = false, acknowledged = true)

    @After fun tearDown() = devices.forEach { it.close() }

    private fun reconciler(reporter: SubscriptionReporter, name: String = "r"): Pair<SubscriptionReconciler, TestDevice> {
        val device = TestDevice(name, remote, FakeKeyVault()).also { devices += it }
        val prefs = ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences("reconcile_$name", Context.MODE_PRIVATE).also { it.edit().clear().commit() }
        return SubscriptionReconciler(billing, device.subscriptions, reporter, ReconcileLog(prefs)) to device
    }

    @Test fun aPurchaseOnTheDeviceThatTheCloudDoesNotShowIsReportedOnce() = runTest {
        billing.owned = listOf(owned)
        val reporter = FakeReporter(onReport = { remote.subscription.doc = active })
        val (reconciler, device) = reconciler(reporter)
        reconciler.reconcile("user-1", now)
        assertEquals(listOf("tok-1"), reporter.tokens)
        assertEquals(SubscriptionState.Status.Active, device.subscriptions.entitlement.value.subscription?.status)
        reconciler.reconcile("user-1", now.plusSeconds(3600))
        assertEquals("already active: nothing more to report", listOf("tok-1"), reporter.tokens)
    }

    @Test fun anAccountWithoutAPurchaseNeverCallsTheBackend() = runTest {
        val reporter = FakeReporter()
        val (reconciler, _) = reconciler(reporter)
        reconciler.reconcile("user-1", now)
        assertEquals(emptyList<String>(), reporter.tokens)
    }

    @Test fun aPendingPurchaseIsNotReported() = runTest {
        billing.owned = listOf(StorePurchase("tok-p", isPending = true, acknowledged = false))
        val reporter = FakeReporter()
        val (reconciler, _) = reconciler(reporter)
        reconciler.reconcile("user-1", now)
        assertEquals(emptyList<String>(), reporter.tokens)
    }

    @Test fun anActiveCloudSubscriptionNeedsNoReport() = runTest {
        billing.owned = listOf(owned)
        remote.subscription.doc = active
        val reporter = FakeReporter()
        val (reconciler, _) = reconciler(reporter)
        reconciler.reconcile("user-1", now)
        assertEquals(emptyList<String>(), reporter.tokens)
    }

    @Test fun theSameDifferenceIsReportedAtMostOnceAnHour() = runTest {
        billing.owned = listOf(owned)
        val reporter = FakeReporter() // answers, but the cloud stays without a subscription
        val (reconciler, _) = reconciler(reporter)
        reconciler.reconcile("user-1", now)
        reconciler.reconcile("user-1", now.plusSeconds(600))
        assertEquals(1, reporter.tokens.size)
        reconciler.reconcile("user-1", now.plusSeconds(3_600))
        assertEquals(2, reporter.tokens.size)
    }

    @Test fun aFailedCallIsRetriedOnTheNextLaunch() = runTest {
        billing.owned = listOf(owned)
        val reporter = FakeReporter(reachable = false)
        val (reconciler, _) = reconciler(reporter)
        reconciler.reconcile("user-1", now)
        reconciler.reconcile("user-1", now.plusSeconds(60))
        assertEquals(2, reporter.tokens.size)
    }

    @Test fun aCancellationOnTheDeviceIsReported() = runTest {
        billing.owned = listOf(owned.copy(autoRenewing = false))
        remote.subscription.doc = active
        val reporter = FakeReporter()
        val (reconciler, _) = reconciler(reporter)
        reconciler.reconcile("user-1", now)
        assertEquals(listOf("tok-1"), reporter.tokens)
    }

    @Test fun anExpiryReportsTheLastPurchaseSeen() = runTest {
        billing.owned = listOf(owned.copy(autoRenewing = true))
        remote.subscription.doc = active
        val reporter = FakeReporter()
        val (reconciler, _) = reconciler(reporter)
        reconciler.reconcile("user-1", now)
        billing.owned = emptyList()
        reconciler.reconcile("user-1", now.plusSeconds(60))
        assertEquals("still running in the cloud", emptyList<String>(), reporter.tokens)
        reconciler.reconcile("user-1", Instant.parse("2026-12-21T00:00:00Z"))
        assertEquals(listOf("tok-1"), reporter.tokens)
    }
}
