package com.stoneofhope.stoneofhope.data.subscription

import com.stoneofhope.stoneofhope.data.remote.firestore.FirebaseBootstrap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.tasks.await

/** Tells the backend which Google Play purchase this account owns, so it can check it and fix `subscriptions/{uid}`. */
interface SubscriptionReporter {
    /** True when the backend answered (whether or not it changed anything); false when the call failed. */
    suspend fun report(purchaseToken: String): Boolean
}

/**
 * The `syncPlaySubscription` Cloud Function. The app only hands over the purchase token: the backend asks
 * Google Play for the real state and refuses a purchase that was not made by this account, so nothing the
 * device says is trusted (same rule as the purchase flow itself).
 */
@Singleton
class CallableSubscriptionReporter @Inject constructor(
    private val bootstrap: FirebaseBootstrap,
) : SubscriptionReporter {
    override suspend fun report(purchaseToken: String): Boolean = try {
        bootstrap.functions.getHttpsCallable(FUNCTION_NAME).call(mapOf("purchaseToken" to purchaseToken)).await()
        true
    } catch (e: kotlin.coroutines.cancellation.CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    private companion object {
        const val FUNCTION_NAME = "syncPlaySubscription"
    }
}
