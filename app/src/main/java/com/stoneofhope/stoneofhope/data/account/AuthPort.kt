package com.stoneofhope.stoneofhope.data.account

import android.app.Activity
import com.google.firebase.auth.AuthCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWebException
import com.google.firebase.auth.OAuthProvider
import com.stoneofhope.stoneofhope.data.remote.firestore.FirebaseBootstrap
import kotlinx.coroutines.tasks.await

/** The three Firebase Auth calls `linkOrSignIn` needs, so its branching can be tested without Firebase. */
interface AuthPort {
    val hasCurrentUser: Boolean
    /** Returns true when this sign-in created the Firebase account. */
    suspend fun signIn(credential: AuthCredential): Boolean
    suspend fun link(credential: AuthCredential)
    suspend fun signInWithApple(activity: Activity): Unit = throw SocialSignInException(SocialSignInException.Kind.MissingConfig)
}

class FirebaseAuthPort(private val bootstrap: FirebaseBootstrap) : AuthPort {
    private val auth: FirebaseAuth get() = bootstrap.auth
    override val hasCurrentUser: Boolean get() = auth.currentUser != null
    override suspend fun signIn(credential: AuthCredential): Boolean =
        auth.signInWithCredential(credential).await().additionalUserInfo?.isNewUser == true
    override suspend fun signInWithApple(activity: Activity) {
        appleWebFlow { auth.startActivityForSignInWithProvider(activity, appleProvider()).await() }
    }
    override suspend fun link(credential: AuthCredential) {
        val user = auth.currentUser ?: throw SocialSignInException(SocialSignInException.Kind.NoUser)
        user.linkWithCredential(credential).await()
    }
}

internal fun appleProvider(): OAuthProvider = OAuthProvider.newBuilder("apple.com").setScopes(listOf("email", "name")).build()

/** Runs one of Firebase's browser flows, reporting a closed browser tab as a cancelled sign-in. */
internal suspend fun <T> appleWebFlow(flow: suspend () -> T): T = try {
    flow()
} catch (e: FirebaseAuthWebException) {
    if (e.errorCode == "ERROR_WEB_CONTEXT_CANCELED") throw SocialSignInException(SocialSignInException.Kind.Cancelled, e)
    throw e
}

internal const val ERROR_CREDENTIAL_ALREADY_IN_USE = "ERROR_CREDENTIAL_ALREADY_IN_USE"
internal const val ERROR_EMAIL_ALREADY_IN_USE = "ERROR_EMAIL_ALREADY_IN_USE"
internal const val ERROR_PROVIDER_ALREADY_LINKED = "ERROR_PROVIDER_ALREADY_LINKED"
internal const val ERROR_ACCOUNT_EXISTS_WITH_DIFFERENT_CREDENTIAL = "ERROR_ACCOUNT_EXISTS_WITH_DIFFERENT_CREDENTIAL"

internal val Exception.authErrorCode: String? get() = (this as? FirebaseAuthException)?.errorCode
internal val Exception.updatedCredential: AuthCredential? get() = (this as? FirebaseAuthUserCollisionException)?.updatedCredential
