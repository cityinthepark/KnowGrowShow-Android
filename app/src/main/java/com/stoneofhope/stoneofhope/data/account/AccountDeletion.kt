package com.stoneofhope.stoneofhope.data.account

import android.app.Activity
import android.util.Log
import com.google.firebase.auth.AuthCredential
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.stoneofhope.stoneofhope.data.crypto.CryptoSession
import com.stoneofhope.stoneofhope.data.local.AppDatabase
import com.stoneofhope.stoneofhope.data.remote.NoteImageCloud
import com.stoneofhope.stoneofhope.data.remote.RemoteStore
import com.stoneofhope.stoneofhope.data.remote.firestore.FirebaseBootstrap
import com.stoneofhope.stoneofhope.data.remote.wire.FirestoreSchema
import com.stoneofhope.stoneofhope.data.settings.OnboardingPreferences
import com.stoneofhope.stoneofhope.data.subscription.SubscribedAccountMemory
import com.stoneofhope.stoneofhope.data.sync.CloudAccountFlags
import com.stoneofhope.stoneofhope.data.sync.CloudSync
import com.stoneofhope.stoneofhope.data.sync.NetworkMonitor
import com.stoneofhope.stoneofhope.data.sync.SyncIdentity
import com.stoneofhope.stoneofhope.data.sync.SyncStateStore
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/** What the Firebase Auth side of an account deletion needs, so the order of steps can be tested. */
interface DeletionAuth {
    val currentUid: String?

    /** Fresh credential on the current session. */
    suspend fun reauthenticate(credential: AuthCredential): AuthStep

    /** Signs in with [credential] when the session is gone (a retry); returns the uid. */
    suspend fun signIn(credential: AuthCredential): String

    /** [reauthenticate] / [signIn] through Apple's browser flow. */
    suspend fun reauthenticateWithApple(activity: Activity): AuthStep = throw SocialSignInException(SocialSignInException.Kind.MissingConfig)
    suspend fun signInWithApple(activity: Activity): String = throw SocialSignInException(SocialSignInException.Kind.MissingConfig)

    suspend fun deleteUser(): AuthStep

    enum class AuthStep { Ok, WrongAccount, RequiresRecentLogin, UserGone }
}

@Singleton
class FirebaseDeletionAuth @Inject constructor(private val bootstrap: FirebaseBootstrap) : DeletionAuth {
    override val currentUid: String? get() = if (bootstrap.configured.value) bootstrap.auth.currentUser?.uid else null

    override suspend fun reauthenticate(credential: AuthCredential): DeletionAuth.AuthStep {
        val user = bootstrap.auth.currentUser ?: throw SocialSignInException(SocialSignInException.Kind.NoUser)
        return try {
            user.reauthenticate(credential).await()
            DeletionAuth.AuthStep.Ok
        } catch (e: Exception) {
            // The credential belongs to another account than the signed-in one (wrong Google account picked).
            if (e is FirebaseAuthUserCollisionException || e.authErrorCode == "ERROR_USER_MISMATCH") DeletionAuth.AuthStep.WrongAccount else throw e
        }
    }

    override suspend fun signIn(credential: AuthCredential): String =
        bootstrap.auth.signInWithCredential(credential).await().user?.uid ?: throw SocialSignInException(SocialSignInException.Kind.NoUser)

    override suspend fun reauthenticateWithApple(activity: Activity): DeletionAuth.AuthStep {
        val user = bootstrap.auth.currentUser ?: throw SocialSignInException(SocialSignInException.Kind.NoUser)
        return try {
            appleWebFlow { user.startActivityForReauthenticateWithProvider(activity, appleProvider()).await() }
            DeletionAuth.AuthStep.Ok
        } catch (e: Exception) {
            if (e is FirebaseAuthUserCollisionException || e.authErrorCode == "ERROR_USER_MISMATCH") DeletionAuth.AuthStep.WrongAccount else throw e
        }
    }

    override suspend fun signInWithApple(activity: Activity): String =
        appleWebFlow { bootstrap.auth.startActivityForSignInWithProvider(activity, appleProvider()).await() }.user?.uid
            ?: throw SocialSignInException(SocialSignInException.Kind.NoUser)

    override suspend fun deleteUser(): DeletionAuth.AuthStep {
        val user = bootstrap.auth.currentUser ?: return DeletionAuth.AuthStep.UserGone
        return try {
            user.delete().await()
            DeletionAuth.AuthStep.Ok
        } catch (e: FirebaseAuthRecentLoginRequiredException) {
            DeletionAuth.AuthStep.RequiresRecentLogin
        } catch (e: FirebaseAuthInvalidUserException) {
            DeletionAuth.AuthStep.UserGone
        }
    }
}

sealed interface DeleteAccountResult {
    data object Success : DeleteAccountResult

    /** Nothing was deleted: it needs a connection. */
    data object NeedsNetwork : DeleteAccountResult

    /** Nothing was deleted: the credential belongs to a different account than the signed-in one. */
    data object WrongAccount : DeleteAccountResult

    /** The fresh sign-in failed; nothing was deleted. */
    data class ReauthFailed(val message: String?) : DeleteAccountResult

    /** Cloud data could not be fully deleted; the account is still there. Retry. */
    data object Incomplete : DeleteAccountResult

    /** Cloud data is gone but Firebase wants a fresh sign-in before it deletes the account. */
    data object RequiresReauth : DeleteAccountResult

    data class DeleteFailed(val message: String?) : DeleteAccountResult
}

/**
 * Permanently deletes the account (iOS `CloudAccountService.deleteAccount`): cloud data → Firebase user.
 * This device's notes and other data STAY (like a sign-out): they are marked for upload, so registering
 * again uploads them to the new account. Safe order: re-authenticate → persist the "wipe in progress"
 * marker, pause and stop syncing → wipe the cloud and confirm it empty by server reads → mark local data
 * for re-upload → delete the Auth user → sign out locally. Nothing irreversible runs before the cloud wipe
 * was verified, and a failure anywhere leaves the marker so the user can retry.
 *
 * Not touched (the client may not, per the security rules): `private/{uid}/secureKeys/noteKey` and
 * `subscriptions/{uid}`; the planned `deleteAccount` Cloud Function removes them. The store subscription
 * is not cancelled either: the user does that in Google Play (the dialog says so).
 */
@Singleton
class AccountDeleter @Inject constructor(
    private val auth: DeletionAuth,
    private val flags: CloudAccountFlags,
    private val cloudSync: CloudSync,
    private val session: CryptoSession,
    private val remote: RemoteStore,
    private val images: NoteImageCloud,
    private val network: NetworkMonitor,
    private val identity: SyncIdentity,
    private val state: SyncStateStore,
    private val db: AppDatabase,
    private val onboarding: OnboardingPreferences,
    private val subscribedAccount: SubscribedAccountMemory,
) {
    /** An account deletion that did not finish and can be retried. */
    val hasPendingDeletion: Boolean get() = flags.pendingWipeUid != null && flags.pendingWipeIsAccountDeletion

    suspend fun deleteAccount(credential: AuthCredential): DeleteAccountResult =
        delete(reauthenticate = { auth.reauthenticate(credential) }, signIn = { auth.signIn(credential) })

    suspend fun deleteAccountWithApple(activity: Activity): DeleteAccountResult =
        delete(reauthenticate = { auth.reauthenticateWithApple(activity) }, signIn = { auth.signInWithApple(activity) })

    private suspend fun delete(
        reauthenticate: suspend () -> DeletionAuth.AuthStep,
        signIn: suspend () -> String,
    ): DeleteAccountResult {
        if (!network.isOnline.value) return DeleteAccountResult.NeedsNetwork

        val uid: String
        try {
            val current = auth.currentUid
            val pending = flags.pendingWipeUid
            if (current != null) {
                if (reauthenticate() == DeletionAuth.AuthStep.WrongAccount) return DeleteAccountResult.WrongAccount
                uid = current
            } else if (pending != null && flags.pendingWipeIsAccountDeletion) {
                // Retrying an interrupted deletion whose session expired: same account only.
                if (signIn() != pending) {
                    identity.signOut()
                    return DeleteAccountResult.WrongAccount
                }
                uid = pending
            } else {
                return DeleteAccountResult.ReauthFailed(null)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocialSignInException) {
            if (e.kind == SocialSignInException.Kind.Cancelled) throw e
            return DeleteAccountResult.ReauthFailed(e.message)
        } catch (e: Exception) {
            return DeleteAccountResult.ReauthFailed(e.message)
        }

        flags.pendingWipeUid = uid
        flags.pendingWipeIsAccountDeletion = true
        flags.pauseSync(CloudAccountFlags.SyncPauseReason.UserSignOut)
        cloudSync.cancelAndWait()
        return continueDeletion(uid)
    }

    private suspend fun continueDeletion(uid: String): DeleteAccountResult {
        if (auth.currentUid != uid) return DeleteAccountResult.RequiresReauth
        if (!network.isOnline.value) return DeleteAccountResult.NeedsNetwork
        if (!wipeCloud(uid)) return DeleteAccountResult.Incomplete
        // The cloud is empty: from now on every local row is "not uploaded yet" (also if the app is killed
        // before the account is gone), so a new account gets this phone's data.
        cloudSync.resyncAfterCloudClear(uid)

        try {
            when (auth.deleteUser()) {
                DeletionAuth.AuthStep.RequiresRecentLogin -> return DeleteAccountResult.RequiresReauth
                else -> Unit // Ok, or already gone: carry on with the local clean-up
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return DeleteAccountResult.DeleteFailed(e.message)
        }

        // The account is gone: leave this device signed out, keeping its data, and back to the Welcome page.
        session.lock(clearCache = true)
        state.clearAccountEpoch(uid)
        state.resetPullCursor(uid)
        state.resetPeerWatermark(uid)
        flags.hasLinkedCloudAccount = false
        identity.signOut()
        flags.pendingWipeUid = null
        flags.resumeSync()
        subscribedAccount.clear()
        onboarding.resetToWelcome()
        return DeleteAccountResult.Success
    }

    /** Every collection (checked empty by a server read), then every thumbnail. */
    private suspend fun wipeCloud(uid: String): Boolean = coroutineScope {
        val collections = WIPED_COLLECTIONS.map { async { remote.deleteAllDocuments(uid, it) } }
        val thumbnails = async { images.deleteAllThumbnails(uid, db.noteDao().imageNoteIds()) }
        collections.awaitAll().all { it } && thumbnails.await()
    }

    companion object {
        /** Every `users/{uid}/…` collection the app writes, plus the device registry, `settings/preferences` (iOS M9) and the account epoch. */
        val WIPED_COLLECTIONS = FirestoreSchema.pullOrder + listOf("devices", "settings", "meta")
    }
}
