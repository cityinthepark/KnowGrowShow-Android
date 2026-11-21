package com.stoneofhope.stoneofhope.data.subscription

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Source
import com.stoneofhope.stoneofhope.data.remote.firestore.FirebaseBootstrap
import com.stoneofhope.stoneofhope.data.remote.firestore.FirestoreWireAdapter
import com.stoneofhope.stoneofhope.data.sync.NetworkMonitor
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/** What a one-shot server read of `subscriptions/{uid}` found. */
sealed interface ServerRead {
    /** The server answered; null state = no document (or one we do not recognise). */
    data class Found(val state: SubscriptionState?) : ServerRead

    /** Offline, timed out, or an error: says nothing about the subscription. */
    data object Unknown : ServerRead
}

/** `subscriptions/{uid}` (written only by Cloud Functions; rules let the owner read). Tests use a fake. */
interface SubscriptionSource {
    suspend fun readFromServer(uid: String): ServerRead

    /**
     * Calls [onEvent] for every snapshot. [authoritative] is false when the snapshot came from the local
     * cache, where "no document" says nothing about the server.
     */
    fun listen(uid: String, onEvent: (state: SubscriptionState?, authoritative: Boolean) -> Unit): AutoCloseable
}

@Singleton
class FirestoreSubscriptionSource @Inject constructor(
    private val bootstrap: FirebaseBootstrap,
    private val network: NetworkMonitor,
) : SubscriptionSource {

    private fun ref(uid: String) = bootstrap.firestore.collection(COLLECTION).document(uid)

    override suspend fun readFromServer(uid: String): ServerRead {
        if (!network.isOnline.value) return ServerRead.Unknown
        return try {
            withTimeoutOrNull(READ_TIMEOUT_MS) {
                val snap = ref(uid).get(Source.SERVER).await()
                ServerRead.Found(if (snap.exists()) SubscriptionState.fromWire(FirestoreWireAdapter.fromFirestore(snap.data.orEmpty())) else null)
            } ?: ServerRead.Unknown
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "read failed", e)
            ServerRead.Unknown
        }
    }

    /**
     * A Firestore listener that fails (permission change, expired token, long outage) is ended for good, so
     * the subscription would stay unknown until the app restarted. Re-attach after a growing delay instead,
     * until the caller closes it.
     */
    override fun listen(uid: String, onEvent: (SubscriptionState?, Boolean) -> Unit): AutoCloseable {
        val handler = Handler(Looper.getMainLooper())
        var registration: ListenerRegistration? = null
        var closed = false
        var failures = 0
        lateinit var attach: () -> Unit
        attach = {
            if (!closed) {
                registration = ref(uid).addSnapshotListener { snapshot, error ->
                    if (closed) return@addSnapshotListener
                    if (snapshot == null || error != null) {
                        Log.w(TAG, "listener error", error)
                        registration?.remove()
                        val delay = retryDelayMs(failures++)
                        handler.postDelayed({ attach() }, delay)
                        return@addSnapshotListener
                    }
                    failures = 0
                    val parsed = if (snapshot.exists()) SubscriptionState.fromWire(FirestoreWireAdapter.fromFirestore(snapshot.data.orEmpty())) else null
                    onEvent(parsed, !snapshot.metadata.isFromCache)
                }
            }
        }
        attach()
        return AutoCloseable {
            closed = true
            handler.removeCallbacksAndMessages(null)
            registration?.remove()
        }
    }

    private companion object {
        const val TAG = "SubscriptionSource"
        const val COLLECTION = "subscriptions"
        const val READ_TIMEOUT_MS = 3_000L

        /** 5 s, 10 s, 20 s ... capped at 5 min. */
        fun retryDelayMs(failures: Int): Long = minOf(5_000L shl minOf(failures, 6), 300_000L)
    }
}
