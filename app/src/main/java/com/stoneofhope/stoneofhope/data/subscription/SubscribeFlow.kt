package com.stoneofhope.stoneofhope.data.subscription

import android.app.Activity
import android.util.Log
import com.stoneofhope.stoneofhope.data.account.AccountService
import com.stoneofhope.stoneofhope.data.account.SocialSignInException
import com.stoneofhope.stoneofhope.data.sync.SyncIdentity
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException

/**
 * "Subscribe" as one step (iOS `SubscribeFlow`): pick a sign-in account (only when signed out), then, unless
 * that account is already subscribed, Google Play's payment sheet. There is no separate "register": the
 * Firebase account is created by the sign-in because the purchase has to carry its uid.
 *
 * When it certainly did not end in a subscription, an account this very flow signed in is signed out again
 * (never disabled or deleted). A user who was already signed in stays signed in, and so does anyone whose
 * payment may have gone through or is waiting for approval.
 */
@Singleton
class SubscribeFlow @Inject constructor(
    private val account: AccountService,
    private val store: SubscriptionStore,
    private val service: SubscriptionService,
    private val identity: SyncIdentity,
    private val clock: Clock,
) {
    enum class Kind { Purchase, Restore }

    enum class Outcome {
        Subscribed,

        /** The user closed the Google / Apple sign-in: nothing to say. */
        SignInCancelled,
        SignInFailed,
        NotCompleted,
        Unavailable,
        Offline,
        NotAllowed,
        NotForSale,
        Pending,
        Activating,
        NothingToRestore,
        OtherAccount,
    }

    /** [signIn] runs only when nobody is signed in. */
    suspend fun run(activity: Activity, kind: Kind = Kind.Purchase, signIn: (suspend () -> Unit)? = null): Outcome {
        var signedInHere = false
        if (identity.sessionUid == null) {
            if (signIn == null) return Outcome.SignInFailed
            try {
                signIn()
            } catch (e: CancellationException) {
                throw e
            } catch (e: SocialSignInException) {
                if (e.kind == SocialSignInException.Kind.Cancelled) return Outcome.SignInCancelled
                return failedSignIn(e)
            } catch (e: Exception) {
                return failedSignIn(e)
            }
            signedInHere = true
        }
        val uid = identity.sessionUid ?: return Outcome.SignInFailed

        val outcome = try {
            afterSignIn(activity, kind, uid)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "subscribe failed", e)
            Outcome.Unavailable // nothing past the payment sheet throws: the store reports its own failures
        }
        if (signedInHere && outcome in SIGN_OUT_AFTER) account.signOutKeepingLocalData()
        return outcome
    }

    private suspend fun failedSignIn(e: Exception): Outcome {
        Log.w(TAG, "sign-in failed", e)
        if (identity.sessionUid != null) account.signOutKeepingLocalData()
        return Outcome.SignInFailed
    }

    private suspend fun afterSignIn(activity: Activity, kind: Kind, uid: String): Outcome {
        // Never open a payment sheet without knowing whether this account is already subscribed.
        val read = service.readFromServer(uid) as? ServerRead.Found ?: return Outcome.Offline
        val entitlement = SubscriptionEntitlement.of(read.state)
        if (!SubscriptionPurchaseRules.canPurchase(entitlement, clock.instant())) return Outcome.Subscribed

        val result = when (kind) {
            Kind.Purchase -> {
                store.load()
                if (store.product.value == null) return Outcome.Unavailable
                store.purchase(activity, uid)
            }
            Kind.Restore -> {
                // An active but not renewing subscription has nothing to restore: it is already there.
                if (read.state?.status == SubscriptionState.Status.Active) return Outcome.Subscribed
                store.restore(uid).also { if (it == SubscriptionStore.PurchaseResult.Declined) return Outcome.NothingToRestore }
            }
        }
        return when (result) {
            SubscriptionStore.PurchaseResult.Active -> Outcome.Subscribed
            SubscriptionStore.PurchaseResult.Pending -> Outcome.Pending
            SubscriptionStore.PurchaseResult.Activating -> Outcome.Activating
            SubscriptionStore.PurchaseResult.Declined -> Outcome.NotCompleted
            SubscriptionStore.PurchaseResult.Unavailable -> Outcome.Unavailable
            SubscriptionStore.PurchaseResult.Offline -> Outcome.Offline
            SubscriptionStore.PurchaseResult.NotAllowed -> Outcome.NotAllowed
            SubscriptionStore.PurchaseResult.NotForSale -> Outcome.NotForSale
            SubscriptionStore.PurchaseResult.OtherAccount -> Outcome.OtherAccount
        }
    }

    private companion object {
        const val TAG = "SubscribeFlow"
        // OtherAccount too: the user has to be able to choose the original account.
        val SIGN_OUT_AFTER = setOf(
            Outcome.NotCompleted, Outcome.Unavailable, Outcome.Offline, Outcome.NotAllowed, Outcome.NotForSale,
            Outcome.NothingToRestore, Outcome.OtherAccount,
        )
    }
}
