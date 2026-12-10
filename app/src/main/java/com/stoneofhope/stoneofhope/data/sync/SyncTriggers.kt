package com.stoneofhope.stoneofhope.data.sync

import android.content.Context
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.room.withTransaction
import com.google.firebase.auth.FirebaseAuth
import com.stoneofhope.stoneofhope.data.crypto.CryptoSession
import com.stoneofhope.stoneofhope.data.local.AppDatabase
import com.stoneofhope.stoneofhope.data.remote.firestore.FirebaseBootstrap
import com.stoneofhope.stoneofhope.data.subscription.SubscriptionService
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Wires app events to [CloudSync] the way iOS `AppLaunchController` / `AppRootView` /
 * `SyncNetworkMonitor` / `CryptoGateController` do. Started once from the Application.
 */
@Singleton
class SyncTriggers @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:ApplicationScope private val scope: CoroutineScope,
    private val bootstrap: FirebaseBootstrap,
    private val identity: SyncIdentity,
    private val cloudSync: CloudSync,
    private val subscription: SubscriptionService,
    private val reconciler: com.stoneofhope.stoneofhope.data.subscription.SubscriptionReconciler,
    private val session: CryptoSession,
    private val network: NetworkMonitor,
    private val ops: LocalSyncOps,
    private val db: AppDatabase,
    private val clock: Clock,
    private val sessionGuard: com.stoneofhope.stoneofhope.data.account.SessionGuard,
    private val churchImporter: com.stoneofhope.stoneofhope.data.church.ChurchSermonImporter,
) {
    private var started = false
    private var coldStart = true
    private var lastAuthUid: String? = null

    fun start() {
        if (started) return
        started = true
        lastAuthUid = identity.currentAuthUid

        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                val full = coldStart
                coldStart = false
                // New sermons of the linked churches come in by themselves (limited to once per six hours).
                scope.launch {
                    try {
                        churchImporter.autoImportUpdates()
                    } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        android.util.Log.w("SyncTriggers", "church auto import failed", e)
                    }
                }
                scope.launch {
                    // Local and account-independent: a pinned note logs each day the app is opened.
                    db.withTransaction { ops.refreshTodayLedgerForPinnedNotes(clock.instant(), ZoneId.systemDefault()) }
                    if (sessionGuard.signOutIfDead()) return@launch
                    identity.currentAuthUid?.let { if (full) subscription.fullSyncWhenAllowed(it) else cloudSync.autoSync(it) }
                    // Also while sync is paused for an expired subscription.
                    identity.sessionUid?.let { reconcileSubscription(it) }
                }
            }

            override fun onStop(owner: LifecycleOwner) {
                if (identity.currentAuthUid != null) PushWorker.enqueue(context)
            }
        })

        scope.launch {
            network.isOnline.drop(1).filter { it }.collect {
                identity.currentAuthUid?.let { uid -> cloudSync.autoSync(uid) }
            }
        }

        // Upload shortly after an edit instead of waiting for the app to go to the background.
        EditPushTrigger.start(
            scope,
            combine(db.noteDao().observeDirtyCount(), db.noteCommentDao().observeDirtyCount()) { notes, comments -> notes + comments },
            currentUid = { identity.currentAuthUid },
            push = cloudSync::push,
        )

        // Firebase may come up later (welcome "Register", or turning sync on from the account screen).
        scope.launch {
            bootstrap.configured.first { it }
            bootstrap.auth.addAuthStateListener(FirebaseAuth.AuthStateListener { onAuthChanged() })
        }
    }

    /** Sign-in → full sync (pull this account's data, upload local rows). Switch / sign-out → drop the key. */
    private fun onAuthChanged() {
        // The SDK can sign out on its own while refreshing a token; the guard finishes that off.
        if (identity.sessionUid == null) scope.launch { sessionGuard.signOutIfDead() }
        val uid = identity.currentAuthUid
        val previous = lastAuthUid
        if (uid == previous) return
        lastAuthUid = uid
        if (previous != null) session.lock(clearCache = true)
        if (uid != null) scope.launch { subscription.fullSyncWhenAllowed(uid); reconcileSubscription(uid) }
    }

    /** Never lets a billing hiccup get in the way of syncing. */
    private suspend fun reconcileSubscription(uid: String) {
        try {
            reconciler.reconcile(uid)
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("SyncTriggers", "subscription reconcile failed", e)
        }
    }
}
