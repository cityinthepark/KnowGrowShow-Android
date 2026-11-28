package com.stoneofhope.stoneofhope.data.subscription

import com.stoneofhope.stoneofhope.data.remote.firestore.FirebaseBootstrap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.tasks.await

/** Tells the backend which Google Play purchase this account owns, so it can check it and fix `subscriptions/{uid}`. */
interface SubscriptionReporter {
    suspend fun report(purchaseToken: String): ReportResult
}

/** What the backend answered to a reported purchase. */
enum class ReportResult {
    /** The server record is up to date for this account: read it. */
    Recorded,

    /** The subscription is in use by another account that still exists. */
    OtherAccount,

    /** Answered, but nothing was activated (ended, unknown). */
    NotRecorded,

    /** The call failed. */
    Failed;

    companion object {
        /** Response `{ applied, reason? }`. */
        fun of(response: Any?): ReportResult {
            val map = response as? Map<*, *> ?: return NotRecorded
            if (map["applied"] == true) return Recorded
            return when (map["reason"]) {
                "up_to_date" -> Recorded
                "other_account" -> OtherAccount
                else -> NotRecorded
            }
        }
    }
}

/**
 * The `syncPlaySubscription` Cloud Function. The app only hands over the purchase token: the backend asks
 * Google Play for the real state and never activates a second account for a subscription another existing
 * account holds, so nothing the device says is trusted (same rule as the purchase flow itself).
 */
@Singleton
class CallableSubscriptionReporter @Inject constructor(
    private val bootstrap: FirebaseBootstrap,
) : SubscriptionReporter {
    override suspend fun report(purchaseToken: String): ReportResult = try {
        val result = bootstrap.functions.getHttpsCallable(FUNCTION_NAME).call(mapOf("purchaseToken" to purchaseToken)).await()
        ReportResult.of(result.getData())
    } catch (e: kotlin.coroutines.cancellation.CancellationException) {
        throw e
    } catch (e: Exception) {
        ReportResult.Failed
    }

    private companion object {
        const val FUNCTION_NAME = "syncPlaySubscription"
    }
}
