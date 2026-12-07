package com.stoneofhope.stoneofhope.data.account

import android.util.Log
import com.stoneofhope.stoneofhope.data.settings.OnboardingPreferences
import com.stoneofhope.stoneofhope.data.sync.CloudAccountFlags
import com.stoneofhope.stoneofhope.data.sync.CloudSync
import com.stoneofhope.stoneofhope.data.sync.DeadSession
import com.stoneofhope.stoneofhope.data.sync.SyncIdentity
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * iOS `signOutIfSessionIsDead`: a session the server no longer accepts is signed out (local data kept)
 * and the app goes back to the Welcome page, instead of failing every sync without a word.
 */
@Singleton
class SessionGuard @Inject constructor(
    private val identity: SyncIdentity,
    private val cloudSync: CloudSync,
    private val accounts: AccountService,
    private val onboarding: OnboardingPreferences,
    private val flags: CloudAccountFlags,
) {
    private val mutex = Mutex()

    /** True when this device was signed out. */
    suspend fun signOutIfDead(): Boolean = mutex.withLock {
        if (flags.pendingWipeUid != null) return false
        val uid = identity.sessionUid // read first: the SDK may drop the user while refreshing
        val dead = identity.deadSession() ?: return false
        Log.i("SessionGuard", "Session is no longer valid — signing out, keeping local data")
        if (dead == DeadSession.AccountGone && uid != null) {
            cloudSync.cancelAndWait()
            cloudSync.finishLocalSignOut(uid)
        } else {
            accounts.signOutKeepingLocalData()
        }
        onboarding.resetToWelcome()
        flags.showSessionExpiredNotice = true
        true
    }
}
