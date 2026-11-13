package com.stoneofhope.stoneofhope.data.subscription

import com.stoneofhope.stoneofhope.data.remote.wire.WireData
import com.stoneofhope.stoneofhope.data.remote.wire.bool
import com.stoneofhope.stoneofhope.data.remote.wire.instant
import com.stoneofhope.stoneofhope.data.remote.wire.string
import java.time.Instant
import org.json.JSONObject

/**
 * Client view of `subscriptions/{uid}` (docs/SUBSCRIPTION_RETENTION_PLAN.md §3; iOS `SubscriptionState`).
 * Only `active` (a free trial counts) syncs. `expired` → sync stops; `purgedAt == null` means the cloud
 * copy still exists until `purgeAfter`, otherwise it was already cleared.
 */
data class SubscriptionState(
    val status: Status,
    val expiresAt: Instant? = null,
    val willRenew: Boolean = false,
    val billingIssue: Boolean = false,
    val expiredAt: Instant? = null,
    val purgeAfter: Instant? = null,
    val purgedAt: Instant? = null,
    val lastPurgedAt: Instant? = null,
) {
    enum class Status(val wire: String) { Active("active"), Expired("expired") }

    sealed interface Phase {
        data object Active : Phase

        /** Expired, cloud copy still there until [purgeAfter]. */
        data class ExpiredPendingPurge(val purgeAfter: Instant?) : Phase

        /** Expired and the cloud copy was cleared. */
        data object ExpiredPurged : Phase
    }

    val blocksSync: Boolean get() = status == Status.Expired

    val phase: Phase
        get() = when {
            status != Status.Expired -> Phase.Active
            purgedAt == null -> Phase.ExpiredPendingPurge(purgeAfter)
            else -> Phase.ExpiredPurged
        }

    /** Whole days left before the cloud copy is cleared, rounded up; 0 once the time has passed. */
    fun daysUntilPurge(now: Instant): Int? {
        val purge = (phase as? Phase.ExpiredPendingPurge)?.purgeAfter ?: return null
        val ms = purge.toEpochMilli() - now.toEpochMilli()
        return if (ms <= 0) 0 else ((ms + MS_PER_DAY - 1) / MS_PER_DAY).toInt()
    }

    fun toJson(): String = JSONObject().apply {
        put("status", status.wire)
        put("willRenew", willRenew)
        put("billingIssue", billingIssue)
        expiresAt?.let { put("expiresAt", it.toEpochMilli()) }
        expiredAt?.let { put("expiredAt", it.toEpochMilli()) }
        purgeAfter?.let { put("purgeAfter", it.toEpochMilli()) }
        purgedAt?.let { put("purgedAt", it.toEpochMilli()) }
        lastPurgedAt?.let { put("lastPurgedAt", it.toEpochMilli()) }
    }.toString()

    companion object {
        private const val MS_PER_DAY = 86_400_000L

        /** Null for a missing or unrecognised `status`: callers treat it like "no subscription document". */
        fun fromWire(data: WireData): SubscriptionState? {
            val status = Status.entries.firstOrNull { it.wire == data.string("status") } ?: return null
            return SubscriptionState(
                status = status,
                expiresAt = data.instant("expiresAt"),
                willRenew = data.bool("willRenew") ?: false,
                billingIssue = data.bool("billingIssue") ?: false,
                expiredAt = data.instant("expiredAt"),
                purgeAfter = data.instant("purgeAfter"),
                purgedAt = data.instant("purgedAt"),
                lastPurgedAt = data.instant("lastPurgedAt"),
            )
        }

        fun fromJson(json: String): SubscriptionState? = try {
            val o = JSONObject(json)
            fun at(key: String) = if (o.has(key)) Instant.ofEpochMilli(o.getLong(key)) else null
            val status = Status.entries.firstOrNull { it.wire == o.optString("status") }
            status?.let {
                SubscriptionState(
                    it, at("expiresAt"), o.optBoolean("willRenew"), o.optBoolean("billingIssue"),
                    at("expiredAt"), at("purgeAfter"), at("purgedAt"), at("lastPurgedAt"),
                )
            }
        } catch (e: Exception) {
            null
        }
    }
}

/** What this device knows about the subscription (iOS `SubscriptionEntitlement`). */
sealed interface SubscriptionEntitlement {
    /** Not read yet, or the read failed / only a cache-only "no document" came back. Decides nothing. */
    data object Unknown : SubscriptionEntitlement

    /** The server confirmed there is no subscription document (never subscribed). */
    data object None : SubscriptionEntitlement

    data class Subscription(val state: SubscriptionState) : SubscriptionEntitlement

    val subscription: SubscriptionState? get() = (this as? Subscription)?.state

    /** Only an `active` subscription syncs; none and expired do not. Null = unknown, change nothing. */
    val blocksSync: Boolean?
        get() = when (this) {
            Unknown -> null
            None -> true
            is Subscription -> state.blocksSync
        }

    companion object {
        /** A server (or cached) answer: no document is [None]. */
        fun of(state: SubscriptionState?): SubscriptionEntitlement = state?.let(::Subscription) ?: None
    }
}
