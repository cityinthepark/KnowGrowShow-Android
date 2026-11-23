package com.stoneofhope.stoneofhope.data.subscription

import android.app.Activity
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.firebase.auth.AuthCredential
import com.google.firebase.auth.GoogleAuthProvider
import com.stoneofhope.stoneofhope.data.account.AccountDeleter
import com.stoneofhope.stoneofhope.data.account.AuthPort
import com.stoneofhope.stoneofhope.data.account.DeletionAuth
import com.stoneofhope.stoneofhope.data.settings.OnboardingPreferences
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric

/**
 * "Subscribe" for someone without an account: sign in (creating the account), pay, and take the account
 * away again only when the payment certainly did not happen.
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

    /** Firebase sign-in: always lands on [uid]; [createsAccount] says whether that account is brand new. */
    private class FakeAuthPort(val device: TestDevice, val uid: String, var createsAccount: Boolean) : AuthPort {
        var signIns = 0
        override val hasCurrentUser get() = device.identity.uid != null
        override suspend fun signIn(credential: AuthCredential): Boolean { signIns++; device.identity.uid = uid; return createsAccount }
        override suspend fun link(credential: AuthCredential) = Unit
    }

    private class FakeDeletionAuth(val device: TestDevice) : DeletionAuth {
        var deletes = 0
        override val currentUid: String? get() = device.identity.sessionUid
        override suspend fun reauthenticate(credential: AuthCredential) = DeletionAuth.AuthStep.Ok
        override suspend fun signIn(credential: AuthCredential): String = error("not used")
        override suspend fun deleteUser(): DeletionAuth.AuthStep {
            deletes++
            device.identity.uid = null
            return DeletionAuth.AuthStep.Ok
        }
    }

    private val remote = FakeRemoteStore()
    private val billing = FakeBilling()
    private val activity: Activity = Robolectric.buildActivity(Activity::class.java).get()
    private val credential: AuthCredential = GoogleAuthProvider.getCredential("token", null)
    private val clock = Clock.fixed(Instant.parse("2026-11-22T00:00:00Z"), ZoneOffset.UTC)
    private val active = SubscriptionState(SubscriptionState.Status.Active, expiresAt = Instant.parse("2026-12-20T00:00:00Z"), willRenew = true, store = "google_play")
    private val device = TestDevice("a", remote, FakeKeyVault())
    private val auth = FakeAuthPort(device, "new-uid", createsAccount = true)
    private val deletion = FakeDeletionAuth(device)
    private var credentialAsked = 0

    init {
        device.identity.uid = null // the test device starts signed in; the person here has no account yet
        device.account.authPort = auth
    }

    @After fun tearDown() = device.close()

    private fun flow(): SubscribeFlow {
        val context: Context = ApplicationProvider.getApplicationContext()
        val onboarding = OnboardingPreferences(context.getSharedPreferences("onboarding_subscribe_flow", Context.MODE_PRIVATE).also { it.edit().clear().commit() }, device.flags)
        val deleter = AccountDeleter(deletion, device.flags, device.cloudSync, device.session, remote, remote.images, device.network, device.identity, device.state, device.db, onboarding)
        val store = SubscriptionStore(billing, device.subscriptions, device.identity, CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)).also { it.pollDelayMs = 0 }
        return SubscribeFlow(device.account, store, device.subscriptions, deleter, device.identity, clock)
    }

    private suspend fun run(flow: SubscribeFlow = flow()) = flow.run(activity) { credentialAsked++; credential }

    @Test fun aNewAccountThatPaysStaysAndIsCreditedByTheBackend() = runTest {
        billing.outcome = PurchaseOutcome.Purchased(StorePurchase("tok", isPending = false, acknowledged = false))
        remote.subscription.doc = active
        assertEquals(SubscribeFlow.Result.Subscribed, run())
        assertEquals("the payment carries the new account's uid", listOf("new-uid"), billing.accountIds)
        assertEquals(0, deletion.deletes)
        assertEquals("new-uid", device.identity.uid)
    }

    @Test fun cancellingThePaymentRemovesTheAccountThisCallCreated() = runTest {
        billing.outcome = PurchaseOutcome.Cancelled
        assertEquals(SubscribeFlow.Result.Declined(accountRemoved = true), run())
        assertEquals(1, deletion.deletes)
        assertNull(device.identity.uid)
    }

    @Test fun aRefusedPaymentOfAnAccountThatOwnsNothingRemovesTheAccount() = runTest {
        billing.outcome = PurchaseOutcome.Failed
        assertEquals(SubscribeFlow.Result.Declined(accountRemoved = true), run())
        assertEquals(1, deletion.deletes)
    }

    @Test fun aFailureWhileGooglePlayAlreadyHoldsAPurchaseKeepsTheAccount() = runTest {
        billing.outcome = PurchaseOutcome.Failed
        billing.owned = listOf(StorePurchase("tok", isPending = false, acknowledged = true))
        assertEquals(SubscribeFlow.Result.InProgress, run())
        assertEquals(0, deletion.deletes)
        assertEquals("new-uid", device.identity.uid)
    }

    @Test fun aPaymentWaitingForApprovalKeepsTheAccount() = runTest {
        billing.outcome = PurchaseOutcome.Pending
        assertEquals(SubscribeFlow.Result.InProgress, run())
        assertEquals(0, deletion.deletes)
    }

    @Test fun paidButNotYetActiveKeepsTheAccountSoTheBackendCanCreditIt() = runTest {
        billing.outcome = PurchaseOutcome.Purchased(StorePurchase("tok", isPending = false, acknowledged = false))
        // The backend has not written the document within the polling time.
        assertEquals(SubscribeFlow.Result.InProgress, run())
        assertEquals(0, deletion.deletes)
        assertEquals("new-uid", device.identity.uid)
    }

    @Test fun anExistingAccountIsNeverDeletedWhenThePaymentIsCancelled() = runTest {
        auth.createsAccount = false
        billing.outcome = PurchaseOutcome.Cancelled
        assertEquals(SubscribeFlow.Result.Declined(accountRemoved = false), run())
        assertEquals(0, deletion.deletes)
        assertEquals("new-uid", device.identity.uid)
    }

    @Test fun anExistingActiveSubscriberJustSignsIn() = runTest {
        auth.createsAccount = false
        remote.subscription.doc = active
        assertEquals(SubscribeFlow.Result.SignedIn, run())
        assertTrue("no payment sheet", billing.accountIds.isEmpty())
    }

    @Test fun withoutAProductNothingIsSignedInOrCreated() = runTest {
        billing.product = null
        assertEquals(SubscribeFlow.Result.NotAvailable, run())
        assertEquals("the Google account picker is not even shown", 0, credentialAsked)
        assertEquals(0, auth.signIns)
        assertFalse(device.flags.hasLinkedCloudAccount)
    }

    @Test fun ifTheNewAccountCannotBeRemovedItStaysAndTheUserIsToldSo() = runTest {
        billing.outcome = PurchaseOutcome.Cancelled
        device.network.isOnline.value = false
        assertEquals(SubscribeFlow.Result.Declined(accountRemoved = false), run())
        assertEquals(0, deletion.deletes)
        assertNotNull(device.identity.uid)
    }
}
