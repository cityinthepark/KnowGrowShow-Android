package com.stoneofhope.stoneofhope.data.subscription

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.stoneofhope.stoneofhope.MainActivity
import com.stoneofhope.stoneofhope.R
import com.stoneofhope.stoneofhope.data.sync.ApplicationScope
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Tapping the notification opens the Account page: the activity reads this extra and the app navigates. */
object OpenAccountRequest {
    const val EXTRA = "openAccount"
    private val _pending = MutableStateFlow(false)
    val pending: StateFlow<Boolean> = _pending.asStateFlow()

    fun offer(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA, false) != true) return
        _pending.value = true
        intent.removeExtra(EXTRA) // handled: a configuration change must not offer it again
    }

    fun consume() { _pending.value = false }
}

/**
 * Tells the user, with a system notification, that the subscription has ended (replaces the banner that sat
 * above every page). It is a local notification: the app reads `subscriptions/{uid}` when it opens, so it appears
 * when the app next sees the expiry, once per kind of notice, and goes away when the subscription is active again.
 * "Never subscribed" does not notify (that is a new account that has not paid yet, not an expiry).
 */
@Singleton
class SubscriptionNotifier @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val service: SubscriptionService,
    @param:ApplicationScope private val scope: CoroutineScope,
) {
    enum class Kind { Expired, Purged }

    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _wantsPermission = MutableStateFlow(false)

    /** True when a notice is due but Android 13+ notifications are not allowed yet and the user was not asked. The activity then asks. */
    val wantsPermission: StateFlow<Boolean> = _wantsPermission.asStateFlow()

    private var started = false
    private var latest: SubscriptionEntitlement = SubscriptionEntitlement.Unknown

    fun start() {
        if (started) return
        started = true
        createChannel()
        scope.launch { service.entitlement.collect { onEntitlement(it) } }
    }

    /** The activity has shown the permission dialog (granted or not): never ask again, and post now if allowed. */
    fun permissionAsked() {
        prefs.edit().putBoolean(KEY_ASKED, true).apply()
        _wantsPermission.value = false
        onEntitlement(latest)
    }

    internal fun onEntitlement(entitlement: SubscriptionEntitlement) {
        // Unknown (offline, not read yet) says nothing: keep what is shown.
        if (entitlement == SubscriptionEntitlement.Unknown) return
        latest = entitlement
        val kind = kindOf(entitlement)
        if (kind == null) {
            prefs.edit().remove(KEY_SHOWN).apply()
            _wantsPermission.value = false
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
            return
        }
        if (prefs.getString(KEY_SHOWN, null) == kind.name) return
        if (!canPost()) {
            _wantsPermission.value = !prefs.getBoolean(KEY_ASKED, false) && Build.VERSION.SDK_INT >= 33
            return
        }
        _wantsPermission.value = false
        post(kind)
        prefs.edit().putString(KEY_SHOWN, kind.name).apply()
    }

    private fun canPost(): Boolean =
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val channel = NotificationChannel(CHANNEL_ID, context.getString(R.string.notice_channel_name), NotificationManager.IMPORTANCE_DEFAULT)
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    @SuppressLint("MissingPermission") // checked in canPost()
    private fun post(kind: Kind) {
        val open = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(OpenAccountRequest.EXTRA, true)
        val tap = PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val (title, body) = when (kind) {
            Kind.Expired -> R.string.notice_expired_title to R.string.notice_expired_body
            Kind.Purged -> R.string.notice_purged_title to R.string.notice_purged_body
        }
        val text = context.getString(body)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_subscription)
            .setContentTitle(context.getString(title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
    }

    companion object {
        private const val PREFS = "subscription_notice"
        private const val KEY_SHOWN = "shown"
        private const val KEY_ASKED = "permissionAsked"
        private const val CHANNEL_ID = "subscription"
        private const val NOTIFICATION_ID = 1001

        /** Only a subscription that has ended notifies; no document, unknown and active do not. */
        fun kindOf(entitlement: SubscriptionEntitlement): Kind? = when (entitlement.subscription?.phase) {
            is SubscriptionState.Phase.ExpiredPendingPurge -> Kind.Expired
            SubscriptionState.Phase.ExpiredPurged -> Kind.Purged
            SubscriptionState.Phase.Active, null -> null
        }
    }
}
