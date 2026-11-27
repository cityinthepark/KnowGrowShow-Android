package com.stoneofhope.stoneofhope.data.account

import android.app.Activity
import android.util.Log
import com.google.firebase.auth.AuthCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseUser
import com.stoneofhope.stoneofhope.data.crypto.CryptoSession
import com.stoneofhope.stoneofhope.data.remote.RemoteStore
import com.stoneofhope.stoneofhope.data.remote.firestore.FirebaseBootstrap
import com.stoneofhope.stoneofhope.data.sync.CloudAccountFlags
import com.stoneofhope.stoneofhope.data.sync.CloudSync
import com.stoneofhope.stoneofhope.data.sync.NetworkMonitor
import com.stoneofhope.stoneofhope.data.sync.SyncIdentity
import com.stoneofhope.stoneofhope.data.sync.SyncStateStore
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await

/**
 * Sign-in / sign-out (iOS `SocialRegistrationService` + parts of `CloudAccountService`).
 *
 * Signing in leaves sync paused until the subscription is confirmed active; `SyncTriggers` sees the auth
 * change, reads the subscription and then runs the full sync (pull this account, then upload local rows —
 * local-first data is merged by stable ids).
 *
 * Email/password is the debug demo sign-in (iOS `linkOrSignInDemoFromSchemeEnvironment`); Google goes
 * through [linkOrSignIn] with a credential from `GoogleCredentialProvider`. Apple is iOS/Web only.
 */
@Singleton
class AccountService @Inject constructor(
    private val bootstrap: FirebaseBootstrap,
    private val flags: CloudAccountFlags,
    private val cloudSync: CloudSync,
    private val session: CryptoSession,
    private val remote: RemoteStore,
    private val network: NetworkMonitor,
    private val identity: SyncIdentity,
    private val state: SyncStateStore,
) {
    /** [providerIds] are Firebase's, e.g. `password`, `google.com`; [emails] every distinct address it knows. */
    data class SignedInUser(
        val uid: String,
        val email: String?,
        val providerIds: List<String> = emptyList(),
        val emails: List<String> = listOfNotNull(email),
    )

    private val _user = MutableStateFlow<SignedInUser?>(null)
    val user: StateFlow<SignedInUser?> = _user.asStateFlow()

    private var listening = false

    /** Firebase Auth calls used by [linkOrSignIn]; tests swap in a fake. */
    internal var authPort: AuthPort = FirebaseAuthPort(bootstrap)

    /** Starts mirroring Firebase's current user into [user]. Safe to call repeatedly. */
    fun observe() {
        if (listening || !bootstrap.configured.value) return
        listening = true
        bootstrap.auth.addAuthStateListener(FirebaseAuth.AuthStateListener { auth ->
            _user.value = auth.currentUser?.let(::signedInUser)
        })
    }

    private fun signedInUser(user: FirebaseUser): SignedInUser {
        val own = user.email?.trim().orEmpty()
        val all = (listOf(own) + user.providerData.map { it.email?.trim().orEmpty() }).filter { it.isNotEmpty() }
        return SignedInUser(
            uid = user.uid,
            email = user.email,
            providerIds = user.providerData.map { it.providerId }.filter { it != FIREBASE_PROVIDER },
            emails = all.distinctBy { it.lowercase() },
        )
    }

    /**
     * True while sync is paused by a sign-out that did not finish: the Account page then looks signed out.
     * A pause for an expired subscription does not count: the user is still signed in.
     */
    val isSyncPaused: Boolean get() = flags.syncPauseReason == CloudAccountFlags.SyncPauseReason.UserSignOut

    /** A wipe that an older build started and did not finish; settled locally at the next sign-in. */
    val hasPendingWipe: Boolean get() = flags.pendingWipeUid != null

    /**
     * Email/password sign-in. With [createIfMissing] (Firebase emulator only) a missing account is
     * created, so a fresh emulator needs no manual setup.
     */
    suspend fun signInWithEmail(email: String, password: String, createIfMissing: Boolean) {
        settlePendingWipeBeforeSignIn()
        val auth = bootstrap.auth
        if (auth.currentUser == null) flags.pauseSync(CloudAccountFlags.SyncPauseReason.SubscriptionExpired)
        try {
            auth.signInWithEmailAndPassword(email, password).await()
        } catch (e: Exception) {
            // Missing user surfaces as InvalidUser, or as InvalidCredentials when email
            // enumeration protection is on.
            val maybeMissing = e is FirebaseAuthInvalidUserException || e is FirebaseAuthInvalidCredentialsException
            if (!createIfMissing || !maybeMissing) throw e
            try {
                auth.createUserWithEmailAndPassword(email, password).await()
            } catch (collision: FirebaseAuthUserCollisionException) {
                throw e // the account exists: the original error (wrong password) is the real one
            }
        }
        completeSignIn()
    }

    /**
     * iOS `linkOrSignIn(credential:)` for Google: sign in when there is no session, otherwise link the
     * credential to the current user. A credential that already belongs to another account signs into
     * that account instead (this device's local data then merges in by stable ids).
     * Returns true when this call created a brand-new Firebase account (the subscribe flow may remove such an
     * account again if the purchase does not happen).
     */
    suspend fun linkOrSignIn(credential: AuthCredential): Boolean {
        settlePendingWipeBeforeSignIn() // L4: never link into a half signed-out session
        if (!authPort.hasCurrentUser) {
            val created = signingIn { authPort.signIn(credential) }
            completeSignIn()
            return created
        }
        var created = false
        try {
            authPort.link(credential)
        } catch (e: Exception) {
            when (e.authErrorCode) {
                ERROR_CREDENTIAL_ALREADY_IN_USE, ERROR_EMAIL_ALREADY_IN_USE -> created = authPort.signIn(credential)
                ERROR_ACCOUNT_EXISTS_WITH_DIFFERENT_CREDENTIAL -> created = authPort.signIn(e.updatedCredential ?: throw e)
                ERROR_PROVIDER_ALREADY_LINKED -> Unit // already linked to this user: just finish
                else -> throw e
            }
        }
        completeSignIn()
        return created
    }

    /** Apple has no native sign-in on Android: Firebase runs it in a browser tab on top of [activity]. */
    suspend fun signInWithApple(activity: Activity) {
        settlePendingWipeBeforeSignIn()
        if (authPort.hasCurrentUser) return
        signingIn { authPort.signInWithApple(activity) }
        completeSignIn()
    }

    /**
     * Pauses sync before a new session exists, so no sync trigger can upload for an account that may not be
     * subscribed. An active subscription lifts the pause ([com.stoneofhope.stoneofhope.data.subscription.SubscriptionSyncPolicy]).
     */
    private suspend fun <T> signingIn(signIn: suspend () -> T): T {
        flags.pauseSync(CloudAccountFlags.SyncPauseReason.SubscriptionExpired)
        return try {
            signIn()
        } catch (e: Exception) {
            flags.resumeSync()
            throw e
        }
    }

    /**
     * Signs out of this device only (iOS `signOutThisDevice`). Nothing in the cloud is deleted and other
     * devices keep syncing. Sync bookkeeping (account epoch, pull cursor, peer watermark, soft-delete
     * records) is kept, so signing back in to the same account continues incrementally. This device's
     * `users/{uid}/devices/{id}` row is removed on a best-effort basis (skipped offline).
     */
    suspend fun signOutKeepingLocalData() {
        val uid = identity.sessionUid
        // Stop running syncs first: one in flight would re-create the device row we are about to delete.
        cloudSync.cancelAndWait()
        if (uid != null && network.isOnline.value) {
            try {
                withTimeoutOrNull(DEVICE_ROW_TIMEOUT_MS) { remote.deleteDevice(uid, state.deviceId) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "removing this device's row failed", e)
            }
        }
        session.lock(clearCache = true)
        flags.hasLinkedCloudAccount = false
        identity.signOut()
        flags.resumeSync()
    }

    /**
     * iOS L4: before any sign-in, finish or settle an unfinished sign-out so the new credential is a
     * clean sign-in and can never be linked into the previous account.
     */
    internal suspend fun settlePendingWipeBeforeSignIn() {
        val pending = flags.pendingWipeUid
        if (pending == null && flags.syncPauseReason != CloudAccountFlags.SyncPauseReason.UserSignOut) return
        val uid = pending ?: identity.sessionUid
        if (uid != null) cloudSync.finishLocalSignOut(uid) else flags.resumeSync()
    }

    private fun completeSignIn() {
        flags.hasLinkedCloudAccount = true
        // Also settles a pause an older build left behind: only the subscription decides from here on.
        flags.pauseSync(CloudAccountFlags.SyncPauseReason.SubscriptionExpired)
    }

    private companion object {
        const val FIREBASE_PROVIDER = "firebase"

        const val TAG = "AccountService"
        const val DEVICE_ROW_TIMEOUT_MS = 5_000L
    }
}
