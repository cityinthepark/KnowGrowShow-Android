package com.stoneofhope.stoneofhope.data.subscription

import android.util.Log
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

    override fun listen(uid: String, onEvent: (SubscriptionState?, Boolean) -> Unit): AutoCloseable {
        val registration = ref(uid).addSnapshotListener { snapshot, error ->
            if (snapshot == null || error != null) {
                if (error != null) Log.w(TAG, "listener error", error)
                return@addSnapshotListener
            }
            val parsed = if (snapshot.exists()) SubscriptionState.fromWire(FirestoreWireAdapter.fromFirestore(snapshot.data.orEmpty())) else null
            onEvent(parsed, !snapshot.metadata.isFromCache)
        }
        return AutoCloseable { registration.remove() }
    }

    private companion object {
        const val TAG = "SubscriptionSource"
        const val COLLECTION = "subscriptions"
        const val READ_TIMEOUT_MS = 3_000L
    }
}
