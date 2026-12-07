package com.stoneofhope.stoneofhope.data.sync

import com.stoneofhope.stoneofhope.data.remote.firestore.FirebaseBootstrap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.tasks.await

/**
 * iOS `SyncIdentity`: the single choke point every sync trigger reads. Null while signed out,
 * while Firebase isn't configured, or while cloud sync is paused ("登出云" in progress) even if
 * Firebase still has a cached user.
 */
interface SyncIdentity {
    val currentAuthUid: String?

    /** The Firebase session's uid even while sync is paused (a cloud sign-out needs to act as that account). */
    val sessionUid: String?

    /** Local sign-out of the Firebase session (data on device is untouched). */
    fun signOut()

    /** Asks the server for a fresh token. Null when the session works, or when that can't be told right now. */
    suspend fun deadSession(): DeadSession? = null
}

@Singleton
class FirebaseSyncIdentity @Inject constructor(
    private val bootstrap: FirebaseBootstrap,
    private val flags: CloudAccountFlags,
) : SyncIdentity {

    override val currentAuthUid: String?
        get() {
            if (!bootstrap.configured.value || flags.isCloudSyncPaused) return null
            return bootstrap.auth.currentUser?.uid?.takeIf { it.isNotEmpty() }
        }

    override val sessionUid: String?
        get() = if (bootstrap.configured.value) bootstrap.auth.currentUser?.uid?.takeIf { it.isNotEmpty() } else null

    override fun signOut() {
        if (bootstrap.configured.value) bootstrap.auth.signOut()
    }

    override suspend fun deadSession(): DeadSession? {
        if (!bootstrap.configured.value) return null
        // No user although this device is linked: the SDK signed out by itself (every sign-out of ours clears the flag first).
        val user = bootstrap.auth.currentUser ?: return DeadSession.Expired.takeIf { flags.hasLinkedCloudAccount }
        return try {
            user.getIdToken(true).await()
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DeadSession.from(e)
        }
    }
}
