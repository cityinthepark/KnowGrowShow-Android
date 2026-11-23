package com.stoneofhope.stoneofhope.data.subscription

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.stoneofhope.stoneofhope.data.sync.FakeKeyVault
import com.stoneofhope.stoneofhope.data.sync.FakeRemoteStore
import com.stoneofhope.stoneofhope.data.sync.TestDevice
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** The "your subscription has ended" system notification that replaced the in-app banner. */
@RunWith(AndroidJUnit4::class)
class SubscriptionNotifierTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val device = TestDevice("n", FakeRemoteStore(), FakeKeyVault())
    private val t = Instant.parse("2026-11-01T00:00:00Z")
    private val active = SubscriptionEntitlement.Subscription(SubscriptionState(SubscriptionState.Status.Active, expiresAt = t, willRenew = true))
    private val expired = SubscriptionEntitlement.Subscription(SubscriptionState(SubscriptionState.Status.Expired, expiredAt = t, purgeAfter = t.plusSeconds(86_400 * 30)))
    private val purged = SubscriptionEntitlement.Subscription(SubscriptionState(SubscriptionState.Status.Expired, expiredAt = t, purgedAt = t))
    private lateinit var notifier: SubscriptionNotifier

    @Before fun setUp() {
        app.getSharedPreferences("subscription_notice", 0).edit().clear().commit()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notifier = SubscriptionNotifier(app, device.subscriptions, CoroutineScope(SupervisorJob() + Dispatchers.Unconfined))
    }

    @After fun tearDown() = device.close()

    private fun shown() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications

    @Test fun onlyAnEndedSubscriptionNotifies() {
        assertNull(SubscriptionNotifier.kindOf(SubscriptionEntitlement.Unknown))
        assertNull(SubscriptionNotifier.kindOf(SubscriptionEntitlement.None))
        assertNull(SubscriptionNotifier.kindOf(active))
        assertEquals(SubscriptionNotifier.Kind.Expired, SubscriptionNotifier.kindOf(expired))
        assertEquals(SubscriptionNotifier.Kind.Purged, SubscriptionNotifier.kindOf(purged))
    }

    @Test fun anExpiryPostsOneNotificationAndNotAgainForTheSameNotice() {
        notifier.onEntitlement(expired)
        assertEquals(1, shown().size)
        // Dismissed by the user, then the app sees the same state again: it does not come back.
        app.getSystemService(NotificationManager::class.java).cancelAll()
        notifier.onEntitlement(expired)
        assertTrue(shown().isEmpty())
    }

    @Test fun anAccountWithoutASubscriptionDocumentIsNotToldItExpired() {
        notifier.onEntitlement(SubscriptionEntitlement.None)
        assertTrue(shown().isEmpty())
    }

    @Test fun unknownChangesNothingAndActiveClearsIt() {
        notifier.onEntitlement(expired)
        notifier.onEntitlement(SubscriptionEntitlement.Unknown) // offline: keep what is shown
        assertEquals(1, shown().size)
        notifier.onEntitlement(active)
        assertTrue(shown().isEmpty())
        notifier.onEntitlement(expired) // it ends again later: a new notice
        assertEquals(1, shown().size)
    }

    @Test fun clearingTheBackupIsAnotherNotice() {
        notifier.onEntitlement(expired)
        notifier.onEntitlement(purged)
        assertEquals("same notification slot, replaced", 1, shown().size)
    }

    @Test fun withoutPermissionItAsksOnceAndPostsAfterTheAnswer() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notifier.onEntitlement(expired)
        assertTrue(shown().isEmpty())
        assertTrue(notifier.wantsPermission.value)

        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notifier.permissionAsked()
        assertFalse(notifier.wantsPermission.value)
        assertEquals(1, shown().size)
    }

    @Test fun aRefusedPermissionIsNotAskedAgain() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notifier.onEntitlement(expired)
        notifier.permissionAsked() // the user said no
        assertTrue(shown().isEmpty())
        notifier.onEntitlement(purged)
        assertFalse("no second dialog", notifier.wantsPermission.value)
    }
}
