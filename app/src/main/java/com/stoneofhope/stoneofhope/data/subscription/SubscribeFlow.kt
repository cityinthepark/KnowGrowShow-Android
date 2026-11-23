package com.stoneofhope.stoneofhope.data.subscription

import android.app.Activity
import com.google.firebase.auth.AuthCredential
import com.stoneofhope.stoneofhope.data.account.AccountDeleter
import com.stoneofhope.stoneofhope.data.account.AccountService
import com.stoneofhope.stoneofhope.data.account.DeleteAccountResult
import com.stoneofhope.stoneofhope.data.sync.SyncIdentity
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * "Subscribe" as one step for a person without an account: sign in with Google (which creates the Firebase
 * account), then straight to Google Play's payment sheet. The purchase has to carry the uid, so the account
 * is created first; the user just does not see a separate registration.
 *
 * If the purchase certainly did not happen, an account created by this very call is deleted again, so a
 * cancelled or refused payment leaves nothing behind. Never deleted: an account that already existed
 * (this is then an ordinary sign-in) and any account where money may have moved (paid but not active yet,
 * waiting for approval, outcome unknown), because the backend could not credit a payment to a deleted account.
 */
@Singleton
class SubscribeFlow @Inject constructor(
    private val account: AccountService,
    private val store: SubscriptionStore,
    private val service: SubscriptionService,
    private val deleter: AccountDeleter,
    private val identity: SyncIdentity,
    private val clock: Clock,
) {
    sealed interface Result {
        /** Active on the server. */
        data object Subscribed : Result

        /** The store has no product to sell; nothing was signed in. */
        data object NotAvailable : Result

        /** Signed in to an existing account that needs no purchase (already subscribed, or elsewhere). */
        data object SignedIn : Result

        /** Paid or waiting for approval, not active yet. The account stays; the backend activates it when it hears from the store. */
        data object InProgress : Result

        /** The purchase did not happen. [accountRemoved]: the account this call created was deleted again. */
        data class Declined(val accountRemoved: Boolean) : Result
    }

    /** [credential] shows the Google account picker; it runs only after the product is known to be for sale. */
    suspend fun run(activity: Activity, credential: suspend () -> AuthCredential): Result {
        store.load()
        if (store.product.value == null) return Result.NotAvailable

        val auth = credential()
        val created = account.linkOrSignIn(auth)
        val uid = identity.sessionUid ?: return Result.SignedIn

        if (!created) {
            service.refreshFromServer(uid)
            if (!SubscriptionPurchaseRules.canPurchase(service.entitlement.value, clock.instant())) return Result.SignedIn
        }
        return when (store.purchaseResult(activity, uid)) {
            SubscriptionStore.PurchaseResult.Active -> Result.Subscribed
            SubscriptionStore.PurchaseResult.NotActive -> Result.InProgress
            SubscriptionStore.PurchaseResult.Declined ->
                Result.Declined(accountRemoved = created && deleter.deleteAccount(auth, returnToWelcome = false) == DeleteAccountResult.Success)
        }
    }
}
