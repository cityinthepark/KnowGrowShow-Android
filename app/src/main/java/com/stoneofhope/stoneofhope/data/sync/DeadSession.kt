package com.stoneofhope.stoneofhope.data.sync

import com.google.firebase.FirebaseException
import com.google.firebase.auth.FirebaseAuthInvalidUserException

/** Why the cached Firebase session can never work again (iOS `CloudAccountService.DeadSession`). */
enum class DeadSession {
    /** The account no longer exists (deleted elsewhere). */
    AccountGone,

    /** Revoked, disabled, expired, or issued by another backend (e.g. the local emulator). */
    Expired,
    ;

    companion object {
        /** Null for anything a retry can fix (offline, server trouble). */
        fun from(error: Exception): DeadSession? = when {
            error is FirebaseAuthInvalidUserException ->
                if (error.errorCode == "ERROR_USER_NOT_FOUND") AccountGone else Expired
            // The SDK has no exception type for this server answer, so it neither signs out nor says why.
            error is FirebaseException && error.message.orEmpty().contains("INVALID_REFRESH_TOKEN") -> Expired
            else -> null
        }
    }
}
