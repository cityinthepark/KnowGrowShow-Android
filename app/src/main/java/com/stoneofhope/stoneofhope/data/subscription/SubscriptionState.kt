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
    /** `app_store` / `google_play`: where it was bought. Written by the backend, never by the client. */
    val store: String? = null,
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
        store?.let { put("store", it) }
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
                store = data.string("store"),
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
                    o.optString("store").takeIf { s -> s.isNotEmpty() },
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

/** When a purchase is offered (docs/SUBSCRIPTION_RETENTION_PLAN.md §6 paywall; iOS `SubscriptionEntitlement.canPurchase`). */
object SubscriptionPurchaseRules {
    /** A subscription that will not renew is offered again this many days before it ends (the renewal window). */
    const val RENEWAL_WINDOW_DAYS = 3
    const val STORE_GOOGLE_PLAY = "google_play"
    const val STORE_APP_STORE = "app_store"

    /**
     * No subscription, an expired one, or an active one that is NOT renewing and ends within the renewal
     * window. An auto-renewing one is never offered again (it would show for a whole month); an unknown
     * state offers nothing until it is read.
     */
    fun canPurchase(entitlement: SubscriptionEntitlement, now: Instant): Boolean = when (entitlement) {
        SubscriptionEntitlement.Unknown -> false
        SubscriptionEntitlement.None -> true
        is SubscriptionEntitlement.Subscription -> {
            val state = entitlement.state
            if (state.status == SubscriptionState.Status.Expired) {
                true
            } else {
                val end = state.expiresAt
                !state.willRenew && end != null && end.toEpochMilli() - now.toEpochMilli() <= RENEWAL_WINDOW_DAYS * 86_400_000L
            }
        }
    }

    /** How close to its end a subscription that will not renew is called "Expiring Soon". */
    const val EXPIRING_SOON_DAYS = 30

    /** Not renewing and ending within [EXPIRING_SOON_DAYS] (iOS `SubscriptionEntitlement.isExpiringSoon`). */
    fun isExpiringSoon(entitlement: SubscriptionEntitlement, now: Instant): Boolean {
        val state = entitlement.subscription ?: return false
        val end = state.expiresAt ?: return false
        return !state.willRenew && end.toEpochMilli() - now.toEpochMilli() <= EXPIRING_SOON_DAYS * 86_400_000L
    }

    /** The store name of an active subscription bought somewhere other than Google Play (null otherwise). */
    fun otherStore(entitlement: SubscriptionEntitlement): OtherStore? {
        val state = entitlement.subscription ?: return null
        if (state.status != SubscriptionState.Status.Active) return null
        return when (val store = state.store) {
            null, STORE_GOOGLE_PLAY -> null
            STORE_APP_STORE -> OtherStore.AppStore
            else -> OtherStore.Unknown(store)
        }
    }

    sealed interface OtherStore {
        data object AppStore : OtherStore
        data class Unknown(val raw: String) : OtherStore
    }
}
