package com.stoneofhope.stoneofhope.data.subscription

import android.content.Context
import android.content.SharedPreferences
import com.google.firebase.auth.FirebaseAuth
import com.stoneofhope.stoneofhope.data.remote.firestore.FirebaseBootstrap
import com.stoneofhope.stoneofhope.data.sync.ApplicationScope
import com.stoneofhope.stoneofhope.data.sync.CloudAccountFlags
import com.stoneofhope.stoneofhope.data.sync.CloudSync
import com.stoneofhope.stoneofhope.data.sync.SyncIdentity
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Last known answer per account, so a restart (or being offline) still knows. "Confirmed no document" is cached too. */
@Singleton
class SubscriptionCache(private val prefs: SharedPreferences) {
    @Inject constructor(@ApplicationContext context: Context) :
        this(context.getSharedPreferences("subscription_state", Context.MODE_PRIVATE))

    fun load(uid: String): SubscriptionEntitlement {
        val raw = prefs.getString("state_$uid", null) ?: return SubscriptionEntitlement.Unknown
        if (raw == NONE_MARKER) return SubscriptionEntitlement.None
        return SubscriptionState.fromJson(raw)?.let(SubscriptionEntitlement::Subscription) ?: SubscriptionEntitlement.Unknown
    }

    fun save(uid: String, entitlement: SubscriptionEntitlement) {
        prefs.edit().apply {
            when (entitlement) {
                SubscriptionEntitlement.Unknown -> remove("state_$uid")
                SubscriptionEntitlement.None -> putString("state_$uid", NONE_MARKER)
                is SubscriptionEntitlement.Subscription -> putString("state_$uid", entitlement.state.toJson())
            }
        }.apply()
    }

    private companion object {
        const val NONE_MARKER = "none"
    }
}

/** Maps a subscription state onto the sync pause flag. */
object SubscriptionSyncPolicy {
    enum class Change { None, Paused, Resumed }

    /**
     * Anything but `active` (no document, `expired`) pauses sync (unless something else already paused it);
     * `active` lifts a pause this policy set; unknown changes nothing. A pause for another reason (the user
     * signed out) is never touched.
     */
    fun apply(entitlement: SubscriptionEntitlement, flags: CloudAccountFlags): Change {
        val blocks = entitlement.blocksSync ?: return Change.None
        if (blocks) {
            if (flags.isCloudSyncPaused) return Change.None
            flags.pauseSync(CloudAccountFlags.SyncPauseReason.SubscriptionExpired)
            return Change.Paused
        }
        if (flags.syncPauseReason != CloudAccountFlags.SyncPauseReason.SubscriptionExpired) return Change.None
        flags.resumeSync()
        return Change.Resumed
    }
}

/**
 * Watches `subscriptions/{uid}` and turns it into the state the Account page / banner show and the sync
 * pause (iOS `SubscriptionService`). Only `active` syncs; no document or `expired` → sync stops, local
 * data keeps working.
 */
@Singleton
class SubscriptionService @Inject constructor(
    private val bootstrap: FirebaseBootstrap,
    private val source: SubscriptionSource,
    private val cache: SubscriptionCache,
    private val flags: CloudAccountFlags,
    private val cloudSync: Provider<CloudSync>,
    private val identity: SyncIdentity,
    @param:ApplicationScope private val scope: CoroutineScope,
) {
    private val _entitlement = MutableStateFlow<SubscriptionEntitlement>(SubscriptionEntitlement.Unknown)
    val entitlement: StateFlow<SubscriptionEntitlement> = _entitlement.asStateFlow()

    private val _promptRequested = MutableStateFlow(false)

    /** Set after a sign-in; the app offers the purchase page once the subscription is known (iOS `promptRequested`). */
    val promptRequested: StateFlow<Boolean> = _promptRequested.asStateFlow()
    fun requestPurchasePrompt() { _promptRequested.value = true }
    fun consumePurchasePrompt() { _promptRequested.value = false }

    private var listener: AutoCloseable? = null
    private var listeningUid: String? = null
    private var started = false
    private val effects = Channel<Pair<SubscriptionSyncPolicy.Change, String>>(Channel.UNLIMITED)

    /** Idempotent. Follows sign-in / sign-out once Firebase is up. */
    fun start() {
        if (started) return
        started = true
        scope.launch { for ((change, uid) in effects) runEffect(change, uid) }
        scope.launch {
            bootstrap.configured.first { it }
            bootstrap.auth.addAuthStateListener(FirebaseAuth.AuthStateListener { follow(it.currentUser?.uid) })
        }
    }

    /** Switches the listener to [uid] (null = signed out). */
    @Synchronized
    fun follow(uid: String?) {
        if (uid == listeningUid) return
        listener?.close()
        listener = null
        listeningUid = uid
        if (uid == null) {
            _entitlement.value = SubscriptionEntitlement.Unknown
            return
        }
        _entitlement.value = cache.load(uid)
        listener = source.listen(uid) { state, authoritative ->
            val change = receive(state, uid, authoritative)
            if (change != SubscriptionSyncPolicy.Change.None) effects.trySend(change to uid)
        }
    }

    /**
     * Applies a snapshot: state, cache and the pause flag. The returned change still needs [runEffect]
     * (stop running syncs / start one). A cache-only "no document" is ignored: it says nothing about the server.
     */
    fun receive(new: SubscriptionState?, uid: String, authoritative: Boolean): SubscriptionSyncPolicy.Change {
        if (listeningUid != null && listeningUid != uid) return SubscriptionSyncPolicy.Change.None
        if (new == null && !authoritative) return SubscriptionSyncPolicy.Change.None
        val known = SubscriptionEntitlement.of(new)
        val wasActive = _entitlement.value.subscription?.status == SubscriptionState.Status.Active
        if (_entitlement.value != known) _entitlement.value = known
        cache.save(uid, known)
        val change = SubscriptionSyncPolicy.apply(known, flags)
        // Became active without a pause to lift (the first read after sign-in failed): start syncing now.
        if (change == SubscriptionSyncPolicy.Change.None && known.subscription?.status == SubscriptionState.Status.Active && !wasActive && identity.currentAuthUid != null) {
            return SubscriptionSyncPolicy.Change.Resumed
        }
        return change
    }

    suspend fun runEffect(change: SubscriptionSyncPolicy.Change, uid: String) {
        when (change) {
            SubscriptionSyncPolicy.Change.None -> Unit
            SubscriptionSyncPolicy.Change.Paused -> cloudSync.get().cancelAndWait()
            SubscriptionSyncPolicy.Change.Resumed -> cloudSync.get().fullSync(uid)
        }
    }

    /** Reads the server and applies it, so a sync about to start sees the current pause flag. */
    suspend fun refreshFromServer(uid: String) {
        val read = source.readFromServer(uid)
        if (read is ServerRead.Found) runEffect(receive(read.state, uid, authoritative = true), uid)
    }

    /**
     * Sign-in / cold start: know the subscription first (an account without one must not upload a round),
     * then full sync. When it could not be read, wait for the listener instead of syncing for a user who
     * may not have one.
     */
    suspend fun fullSyncWhenAllowed(uid: String) {
        refreshFromServer(uid)
        if (_entitlement.value == SubscriptionEntitlement.Unknown) return
        identity.currentAuthUid?.let { cloudSync.get().fullSync(it) }
    }
}
