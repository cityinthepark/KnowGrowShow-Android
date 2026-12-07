package com.stoneofhope.stoneofhope.data.sync

import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Only an answer that can never change signs the device out. */
@RunWith(RobolectricTestRunner::class)
class DeadSessionTest {

    @Test
    fun `a deleted account is gone, other invalid users are expired`() {
        assertEquals(DeadSession.AccountGone, DeadSession.from(FirebaseAuthInvalidUserException("ERROR_USER_NOT_FOUND", "gone")))
        assertEquals(DeadSession.Expired, DeadSession.from(FirebaseAuthInvalidUserException("ERROR_USER_TOKEN_EXPIRED", "expired")))
        assertEquals(DeadSession.Expired, DeadSession.from(FirebaseAuthInvalidUserException("ERROR_USER_DISABLED", "disabled")))
    }

    @Test
    fun `a refused refresh token is expired`() {
        assertEquals(
            DeadSession.Expired,
            DeadSession.from(FirebaseException("An internal error has occurred. [ INVALID_REFRESH_TOKEN ]")),
        )
    }

    @Test
    fun `being offline or a server fault keeps the session`() {
        assertNull(DeadSession.from(FirebaseNetworkException("offline")))
        assertNull(DeadSession.from(FirebaseException("An internal error has occurred.")))
        assertNull(DeadSession.from(java.io.IOException("timeout")))
    }
}
