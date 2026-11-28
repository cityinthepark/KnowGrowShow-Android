package com.stoneofhope.stoneofhope.data.subscription

import android.app.Activity
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.firebase.auth.AuthCredential
import com.google.firebase.auth.GoogleAuthProvider
import com.stoneofhope.stoneofhope.data.account.AuthPort
import com.stoneofhope.stoneofhope.data.account.SocialSignInException
import com.stoneofhope.stoneofhope.data.sync.CloudAccountFlags
import com.stoneofhope.stoneofhope.data.sync.FakeKeyVault
import com.stoneofhope.stoneofhope.data.sync.FakeRemoteStore
import com.stoneofhope.stoneofhope.data.sync.TestDevice
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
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

/**
 * "Subscribe" (iOS `SubscribeFlowTests`): sign in when signed out, pay unless already subscribed, and sign
 * out again only an account this flow signed in, only when nothing was certainly bought.
 */
@RunWith(AndroidJUnit4::class)
class SubscribeFlowTest {
    private class FakeBilling : BillingPort {
        var product: SubscriptionProduct? = SubscriptionProduct(SUBSCRIPTION_PRODUCT_ID, "Monthly", "$2.99", trialDays = 30)
        var outcome: PurchaseOutcome = PurchaseOutcome.Cancelled
        var owned: List<StorePurchase> = emptyList()
        val accountIds = mutableListOf<String>()
        override suspend fun loadProduct(productId: String) = product
        override suspend fun purchase(activity: Activity, product: SubscriptionProduct, accountId: String): PurchaseOutcome {
            accountIds += accountId
            return outcome
        }
        override suspend fun ownedPurchases() = owned
        override suspend fun acknowledge(token: String) = true
        override fun setExternalPurchaseListener(listener: (StorePurchase) -> Unit) = Unit
    }

    private class FakeAuthPort(val device: TestDevice, val uid: String) : AuthPort {
        override val hasCurrentUser get() = device.identity.uid != null
        override suspend fun signIn(credential: AuthCredential): Boolean { device.identity.uid = uid; return true }
        override suspend fun link(credential: AuthCredential) = Unit
    }

    private val remote = FakeRemoteStore()
    private val billing = FakeBilling()
    private val activity: Activity = Robolectric.buildActivity(Activity::class.java).get()
    private val credential: AuthCredential = GoogleAuthProvider.getCredential("token", null)
    private val clock = Clock.fixed(Instant.parse("2026-11-22T00:00:00Z"), ZoneOffset.UTC)
    private val active = SubscriptionState(SubscriptionState.Status.Active, expiresAt = Instant.parse("2026-12-20T00:00:00Z"), willRenew = true, store = "google_play")
    private val device = TestDevice("a", remote, FakeKeyVault())
    private var signIns = 0
    private var answer = ReportResult.NotRecorded

    init {
        device.identity.uid = null // the test device starts signed in; the person here is not
        device.account.authPort = FakeAuthPort(device, "new-uid")
    }

    @After fun tearDown() = device.close()

    private suspend fun run(
        kind: SubscribeFlow.Kind = SubscribeFlow.Kind.Purchase,
        signIn: suspend () -> Unit = { device.account.linkOrSignIn(credential) },
    ): SubscribeFlow.Outcome {
        val reporter = object : SubscriptionReporter {
            override suspend fun report(purchaseToken: String) = answer
        }
        val store = SubscriptionStore(billing, device.subscriptions, device.identity, reporter, CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)).also { it.pollDelayMs = 0 }
        return SubscribeFlow(device.account, store, device.subscriptions, device.identity, clock)
            .run(activity, kind) { signIns++; signIn() }
    }

    private fun assertSignedOut() {
        assertNull(device.identity.uid)
        assertFalse(device.flags.hasLinkedCloudAccount)
    }

    private fun paid() = PurchaseOutcome.Purchased(StorePurchase("tok", isPending = false, acknowledged = false))

    @Test fun payingStaysSignedInAndCarriesTheUid() = runTest {
        billing.outcome = paid()
        // The backend writes the document once Google's notification arrives.
        remote.subscription.onRead = { if (it == 2) remote.subscription.doc = active }
        assertEquals(SubscribeFlow.Outcome.Subscribed, run())
        assertEquals(listOf("new-uid"), billing.accountIds)
        assertEquals("new-uid", device.identity.uid)
    }

    @Test fun anAccountAlreadySubscribedSeesNoPaymentSheet() = runTest {
        remote.subscription.doc = active
        assertEquals(SubscribeFlow.Outcome.Subscribed, run())
        assertTrue(billing.accountIds.isEmpty())
        assertEquals("new-uid", device.identity.uid)
    }

    @Test fun closingTheSignInSaysNothing() = runTest {
        val outcome = run(signIn = { throw SocialSignInException(SocialSignInException.Kind.Cancelled) })
        assertEquals(SubscribeFlow.Outcome.SignInCancelled, outcome)
        assertTrue(billing.accountIds.isEmpty())
        assertSignedOut()
    }

    @Test fun aFailedSignInIsReported() = runTest {
        assertEquals(SubscribeFlow.Outcome.SignInFailed, run(signIn = { error("offline") }))
        assertTrue(billing.accountIds.isEmpty())
        assertSignedOut()
    }

    @Test fun cancellingThePaymentSignsOutAgain() = runTest {
        billing.outcome = PurchaseOutcome.Cancelled
        assertEquals(SubscribeFlow.Outcome.NotCompleted, run())
        assertSignedOut()
    }

    @Test fun aRefusedPaymentWithNothingOwnedSignsOutAgain() = runTest {
        billing.outcome = PurchaseOutcome.Failed
        assertEquals(SubscribeFlow.Outcome.Unavailable, run())
        assertSignedOut()
    }

    @Test fun withoutAProductItSignsOutAgain() = runTest {
        billing.product = null
        assertEquals(SubscribeFlow.Outcome.Unavailable, run())
        assertSignedOut()
    }

    @Test fun anUnreadableSubscriptionNeverOpensThePaymentSheet() = runTest {
        remote.subscription.unreachable = true
        assertEquals(SubscribeFlow.Outcome.Unavailable, run())
        assertTrue(billing.accountIds.isEmpty())
        assertSignedOut()
    }

    @Test fun aFailureWhileGooglePlayHoldsAPurchaseStaysSignedIn() = runTest {
        billing.outcome = PurchaseOutcome.Failed
        billing.owned = listOf(StorePurchase("tok", isPending = false, acknowledged = true))
        assertEquals(SubscribeFlow.Outcome.Activating, run())
        assertEquals("new-uid", device.identity.uid)
    }

    @Test fun waitingForApprovalStaysSignedIn() = runTest {
        billing.outcome = PurchaseOutcome.Pending
        assertEquals(SubscribeFlow.Outcome.Pending, run())
        assertEquals("new-uid", device.identity.uid)
    }

    @Test fun paidButNotYetActiveStaysSignedIn() = runTest {
        billing.outcome = paid()
        assertEquals(SubscribeFlow.Outcome.Activating, run())
        assertEquals("new-uid", device.identity.uid)
    }

    @Test fun someoneAlreadySignedInIsNeverSignedOut() = runTest {
        device.identity.uid = "old-uid"
        billing.outcome = PurchaseOutcome.Cancelled
        assertEquals(SubscribeFlow.Outcome.NotCompleted, run())
        assertEquals("no chooser for them", 0, signIns)
        assertEquals("old-uid", device.identity.uid)
    }

    @Test fun nothingToRestoreSignsOutAgain() = runTest {
        assertEquals(SubscribeFlow.Outcome.NothingToRestore, run(SubscribeFlow.Kind.Restore))
        assertTrue("restoring never sells", billing.accountIds.isEmpty())
        assertSignedOut()
    }

    @Test fun restoringAnOwnedSubscriptionStaysSignedIn() = runTest {
        billing.owned = listOf(StorePurchase("tok", isPending = false, acknowledged = false))
        remote.subscription.onRead = { if (it == 2) remote.subscription.doc = active }
        assertEquals(SubscribeFlow.Outcome.Subscribed, run(SubscribeFlow.Kind.Restore))
        assertEquals("new-uid", device.identity.uid)
    }

    @Test fun aSubscriptionOfAnotherAccountSignsOutSoTheUserCanChooseAgain() = runTest {
        billing.owned = listOf(StorePurchase("tok", isPending = false, acknowledged = true))
        answer = ReportResult.OtherAccount
        assertEquals(SubscribeFlow.Outcome.OtherAccount, run(SubscribeFlow.Kind.Restore))
        assertSignedOut()
    }

    @Test fun signingInWithoutPayingUploadsNothing() = runTest {
        billing.outcome = PurchaseOutcome.Cancelled
        run()
        assertEquals(0, remote.commits.get())
        assertEquals("signed out cleanly", null as CloudAccountFlags.SyncPauseReason?, device.flags.syncPauseReason)
    }
}
