package com.stoneofhope.stoneofhope.data.subscription

import android.content.Context
import android.content.SharedPreferences
import com.stoneofhope.stoneofhope.data.account.AccountService
import com.stoneofhope.stoneofhope.data.remote.firestore.FirebaseBootstrap
import com.stoneofhope.stoneofhope.data.sync.ApplicationScope
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** [providerId] is Firebase's: `google.com`, `apple.com`, … */
data class SubscribedAccount(val email: String, val providerId: String)

/**
 * Which account this device last subscribed with, so the account chooser can say so (iOS
 * `SubscriptionAccountMemory`, Keychain there). Ordinary preferences here: Android's auto backup restores
 * them after a reinstall. Cleared when the account is deleted.
 */
@Singleton
class SubscribedAccountMemory(private val prefs: SharedPreferences) {
    @Inject constructor(@ApplicationContext context: Context) :
        this(context.getSharedPreferences("subscribed_account", Context.MODE_PRIVATE))

    fun load(): SubscribedAccount? {
        val email = prefs.getString(EMAIL, null) ?: return null
        return SubscribedAccount(email, prefs.getString(PROVIDER, null).orEmpty())
    }

    fun save(account: SubscribedAccount) {
        if (account.email.isEmpty()) return
        prefs.edit().putString(EMAIL, account.email).putString(PROVIDER, account.providerId).apply()
    }

    fun clear() = prefs.edit().clear().apply()

    private companion object {
        const val EMAIL = "email"
        const val PROVIDER = "provider"
    }
}

/** Remembers the signed-in account whenever its subscription is active. */
@Singleton
class SubscribedAccountRecorder @Inject constructor(
    private val account: AccountService,
    private val service: SubscriptionService,
    private val memory: SubscribedAccountMemory,
    private val bootstrap: FirebaseBootstrap,
    @param:ApplicationScope private val scope: CoroutineScope,
) {
    private var started = false

    fun start() {
        if (started) return
        started = true
        scope.launch {
            bootstrap.configured.first { it }
            account.observe()
        }
        scope.launch {
            combine(account.user, service.entitlement) { user, entitlement -> user to entitlement }.collect { (user, entitlement) ->
                if (user == null || entitlement.subscription?.status != SubscriptionState.Status.Active) return@collect
                memory.save(SubscribedAccount(user.emails.firstOrNull().orEmpty(), user.providerIds.firstOrNull().orEmpty()))
            }
        }
    }
}
