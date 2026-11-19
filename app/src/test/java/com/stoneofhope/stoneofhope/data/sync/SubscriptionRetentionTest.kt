package com.stoneofhope.stoneofhope.data.sync

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.stoneofhope.stoneofhope.R
import com.stoneofhope.stoneofhope.data.local.entity.NoteEntity
import com.stoneofhope.stoneofhope.data.model.NoteType
import com.stoneofhope.stoneofhope.data.remote.wire.FirestoreSchema
import com.stoneofhope.stoneofhope.data.subscription.ServerRead
import com.stoneofhope.stoneofhope.data.subscription.SubscriptionEntitlement
import com.stoneofhope.stoneofhope.data.subscription.SubscriptionState
import com.stoneofhope.stoneofhope.data.subscription.SubscriptionSyncPolicy
import com.stoneofhope.stoneofhope.data.subscription.SubscriptionSyncPolicy.Change
import com.stoneofhope.stoneofhope.ui.subscription.SubscriptionBannerText
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** docs/SUBSCRIPTION_RETENTION_PLAN.md client side; mirrors iOS `SubscriptionRetentionTests`. */
@RunWith(AndroidJUnit4::class)
class SubscriptionRetentionTest {
    private val remote = FakeRemoteStore()
    private val vault = FakeKeyVault()
    private val devices = mutableListOf<TestDevice>()
    private val now = Instant.parse("2026-11-12T00:00:00Z")
    private val t0 = Instant.parse("2026-03-01T10:00:00.123456Z")
    private val noteId = "64a0000000000000000000c1"
    private val Pause = CloudAccountFlags.SyncPauseReason.SubscriptionExpired

    private fun device(name: String) = TestDevice(name, remote, vault).also { devices += it }

    @After
    fun tearDown() = devices.forEach { it.close() }

    private val active = SubscriptionState(SubscriptionState.Status.Active, willRenew = true)
    private val expired = SubscriptionState(SubscriptionState.Status.Expired, purgeAfter = now.plusSeconds((20.5 * 86_400).toLong()))
    private val purged = SubscriptionState(SubscriptionState.Status.Expired, purgedAt = now, lastPurgedAt = now)
    private val Unknown = SubscriptionEntitlement.Unknown
    private val NoDoc = SubscriptionEntitlement.None
    private fun e(state: SubscriptionState) = SubscriptionEntitlement.of(state)

    private suspend fun TestDevice.addNote() {
        db.noteDao().upsert(NoteEntity(id = noteId, noteType = NoteType.Note, content = "hello", createdAt = t0, updatedAt = t0, needsSync = true))
    }

    // MARK: reading the document

    @Test fun phasesAndCountdown() {
        assertEquals(SubscriptionState.Phase.Active, active.phase)
        assertFalse(active.blocksSync)
        assertNull(active.daysUntilPurge(now))
        assertTrue(expired.blocksSync)
        assertEquals(21, expired.daysUntilPurge(now))
        assertEquals(0, expired.daysUntilPurge(expired.purgeAfter!!.plusSeconds(5)))
        assertEquals(SubscriptionState.Phase.ExpiredPurged, purged.phase)
        assertNull(purged.daysUntilPurge(now))
        assertEquals(SubscriptionState.Phase.Active, SubscriptionState(SubscriptionState.Status.Active, lastPurgedAt = now).phase)
    }

    @Test fun parsesTheWireDocumentAndIgnoresAnUnknownStatus() {
        val state = SubscriptionState.fromWire(mapOf("status" to "expired", "purgeAfter" to now, "willRenew" to false))
        assertEquals(expired.copy(purgeAfter = now), state)
        assertNull(SubscriptionState.fromWire(emptyMap()))
        assertNull(SubscriptionState.fromWire(mapOf("status" to "grace")))
    }

    @Test fun cachedStateRoundTrips() {
        for (s in listOf(active, expired, purged)) assertEquals(s.copy(purgeAfter = s.purgeAfter?.let { Instant.ofEpochMilli(it.toEpochMilli()) }), SubscriptionState.fromJson(s.toJson()))
        assertNull(SubscriptionState.fromJson("not json"))
    }

    @Test fun bannerTextPerPhase() {
        assertNull(SubscriptionBannerText.messageRes(Unknown))
        assertNull(SubscriptionBannerText.messageRes(e(active)))
        assertEquals(R.string.subscription_banner_expired, SubscriptionBannerText.messageRes(NoDoc))
        assertEquals(R.string.subscription_banner_expired, SubscriptionBannerText.messageRes(e(expired)))
        assertEquals(R.string.subscription_banner_expired, SubscriptionBannerText.messageRes(e(SubscriptionState(SubscriptionState.Status.Expired))))
        assertEquals(R.string.subscription_banner_purged, SubscriptionBannerText.messageRes(e(purged)))
    }

    // MARK: sync pause

    @Test fun onlyActiveSyncsAndUnknownChangesNothing() {
        val a = device("a")
        assertEquals(Change.None, SubscriptionSyncPolicy.apply(Unknown, a.flags))
        assertEquals(Change.None, SubscriptionSyncPolicy.apply(e(active), a.flags))
        assertFalse(a.flags.isCloudSyncPaused)
        SubscriptionSyncPolicy.apply(e(expired), a.flags)
        assertEquals("unknown does not lift a pause", Change.None, SubscriptionSyncPolicy.apply(Unknown, a.flags))
        assertTrue(a.flags.isCloudSyncPaused)
    }

    @Test fun expiredAndNoDocumentPauseWithTheirOwnReasonAndSilenceSync() {
        val a = device("a")
        assertEquals(Change.Paused, SubscriptionSyncPolicy.apply(e(expired), a.flags))
        assertEquals(Pause, a.flags.syncPauseReason)
        assertNull(a.identity.currentAuthUid)
        assertEquals(Change.None, SubscriptionSyncPolicy.apply(e(expired), a.flags))

        val b = device("b")
        assertEquals(Change.Paused, SubscriptionSyncPolicy.apply(NoDoc, b.flags))
        assertEquals(Pause, b.flags.syncPauseReason)
    }

    @Test fun onlyRenewalResumes() {
        val a = device("a")
        SubscriptionSyncPolicy.apply(e(expired), a.flags)
        assertEquals(Change.Resumed, SubscriptionSyncPolicy.apply(e(active), a.flags))
        assertFalse(a.flags.isCloudSyncPaused)
        assertNull(a.flags.syncPauseReason)
        SubscriptionSyncPolicy.apply(e(purged), a.flags)
        assertEquals("a missing document does not resume", Change.None, SubscriptionSyncPolicy.apply(NoDoc, a.flags))
        assertTrue(a.flags.isCloudSyncPaused)
    }

    @Test fun aUserSignOutPauseIsNeverTouchedBySubscriptionChanges() {
        val a = device("a")
        a.flags.pauseSync(CloudAccountFlags.SyncPauseReason.UserSignOut)
        assertEquals(Change.None, SubscriptionSyncPolicy.apply(e(expired), a.flags))
        assertEquals(CloudAccountFlags.SyncPauseReason.UserSignOut, a.flags.syncPauseReason)
        assertEquals(Change.None, SubscriptionSyncPolicy.apply(e(active), a.flags))
        assertTrue(a.flags.isCloudSyncPaused)
    }

    @Test fun aPauseWithoutARecordedReasonCountsAsUserSignOut() {
        val a = device("a")
        a.flags.isCloudSyncPaused = true
        assertEquals(CloudAccountFlags.SyncPauseReason.UserSignOut, a.flags.syncPauseReason)
    }

    @Test fun anExpiredPauseDoesNotMakeTheAccountLookSignedOut() {
        val a = device("a")
        SubscriptionSyncPolicy.apply(e(expired), a.flags)
        assertFalse(a.account.isSyncPaused)
        a.flags.pauseSync(CloudAccountFlags.SyncPauseReason.UserSignOut)
        assertTrue(a.account.isSyncPaused)
    }

    // MARK: the service

    @Test fun expiryStopsSyncAndRenewalResumesItWithoutSigningInAgain() = runTest {
        val a = device("a")
        a.addNote()
        a.subscriptions.follow(a.uid)
        assertEquals(1, remote.subscription.listenerCount)

        remote.subscription.publish(expired)
        a.subscriptions.runEffect(a.subscriptions.receive(expired, a.uid, true), a.uid) // what the effect queue does
        assertTrue(a.flags.isCloudSyncPaused)
        assertEquals(e(expired), a.subscriptions.entitlement.value)
        a.cloudSync.fullSync(a.uid)
        assertEquals("nothing uploads while expired", 0, remote.server.count(FirestoreSchema.NOTES))

        val change = a.subscriptions.receive(active, a.uid, true)
        assertEquals(Change.Resumed, change)
        a.subscriptions.runEffect(change, a.uid)
        assertFalse(a.flags.isCloudSyncPaused)
        assertNotNull("the pending note went up after renewal", remote.server.get(FirestoreSchema.NOTES, noteId))
    }

    @Test fun aCacheOnlyNoDocumentSaysNothingAboutTheServer() {
        val a = device("a")
        a.subscriptions.follow(a.uid)
        a.subscriptions.receive(expired, a.uid, true)
        assertTrue(a.flags.isCloudSyncPaused)
        // Offline restart: the listener answers from an empty cache.
        assertEquals(Change.None, a.subscriptions.receive(null, a.uid, authoritative = false))
        assertEquals(e(expired), a.subscriptions.entitlement.value)

        // A not-yet-known state is not turned into "no subscription" by an empty cache either.
        val b = device("b")
        b.subscriptions.follow(b.uid)
        assertEquals(Change.None, b.subscriptions.receive(null, b.uid, authoritative = false))
        assertEquals(Unknown, b.subscriptions.entitlement.value)
        assertFalse(b.flags.isCloudSyncPaused)

        // A cache that does hold the document counts.
        assertEquals(Change.Paused, b.subscriptions.receive(expired, b.uid, authoritative = false))
    }

    @Test fun aConfirmedMissingDocumentPausesAndIsRememberedAcrossARestart() {
        val a = device("a")
        a.subscriptions.follow(a.uid)
        assertEquals(Change.Paused, a.subscriptions.receive(null, a.uid, authoritative = true))
        assertEquals(NoDoc, a.subscriptions.entitlement.value)
        a.subscriptions.follow(null)
        a.subscriptions.follow(a.uid)
        assertEquals("cached as confirmed none", NoDoc, a.subscriptions.entitlement.value)
    }

    @Test fun theLastKnownStateIsCachedAndShownAfterARestart() {
        val a = device("a")
        a.subscriptions.follow(a.uid)
        a.subscriptions.receive(expired, a.uid, true)
        a.subscriptions.follow(null)
        assertEquals(Unknown, a.subscriptions.entitlement.value)
        a.subscriptions.follow(a.uid)
        assertEquals(e(expired), a.subscriptions.entitlement.value)
    }

    @Test fun theListenerFollowsTheAccountAndStopsOnSignOut() {
        val a = device("a")
        a.subscriptions.follow("user-1")
        a.subscriptions.follow("user-1")
        assertEquals(1, remote.subscription.listenerCount)
        a.subscriptions.follow("user-2")
        assertEquals(1, remote.subscription.listenerCount)
        a.subscriptions.follow(null)
        assertEquals(0, remote.subscription.listenerCount)
        assertEquals(Unknown, a.subscriptions.entitlement.value)
    }

    @Test fun anEventForAnotherAccountIsIgnored() {
        val a = device("a")
        a.subscriptions.follow("user-1")
        assertEquals(Change.None, a.subscriptions.receive(expired, "user-2", true))
        assertFalse(a.flags.isCloudSyncPaused)
    }

    @Test fun signInReadsTheServerBeforeTheFirstSyncSoAnExpiredAccountUploadsNothing() = runTest {
        val a = device("a")
        a.addNote()
        remote.subscription.doc = expired
        a.subscriptions.fullSyncWhenAllowed(a.uid)
        assertEquals(1, remote.subscription.reads.get())
        assertTrue(a.flags.isCloudSyncPaused)
        assertEquals(0, remote.server.count(FirestoreSchema.NOTES))
        assertEquals(0, remote.commits.get())
    }

    @Test fun signInWithoutADocumentUploadsNothing() = runTest {
        val a = device("a")
        a.addNote()
        a.subscriptions.fullSyncWhenAllowed(a.uid)
        assertTrue(a.flags.isCloudSyncPaused)
        assertEquals(NoDoc, a.subscriptions.entitlement.value)
        assertEquals(0, remote.commits.get())
    }

    @Test fun signInWithAnActiveSubscriptionSyncsAsUsual() = runTest {
        val a = device("a")
        a.addNote()
        remote.subscription.doc = active
        a.subscriptions.fullSyncWhenAllowed(a.uid)
        assertFalse(a.flags.isCloudSyncPaused)
        assertNotNull(remote.server.get(FirestoreSchema.NOTES, noteId))
    }

    @Test fun anUnreadableServerDecidesNothingAndWaitsForTheListener() = runTest {
        val a = device("a")
        a.addNote()
        a.subscriptions.follow(a.uid)
        remote.subscription.unreachable = true
        a.subscriptions.fullSyncWhenAllowed(a.uid)
        assertFalse("no pause either", a.flags.isCloudSyncPaused)
        assertEquals(0, remote.commits.get())

        // The listener finally answers `active` while nothing was paused: sync starts now.
        val change = a.subscriptions.receive(active, a.uid, true)
        assertEquals(Change.Resumed, change)
        a.subscriptions.runEffect(change, a.uid)
        assertNotNull(remote.server.get(FirestoreSchema.NOTES, noteId))
    }

    @Test fun anUnreadableServerLeavesTheKnownStateAlone() = runTest {
        val a = device("a")
        a.subscriptions.follow(a.uid)
        a.subscriptions.receive(expired, a.uid, true)
        remote.subscription.unreachable = true
        a.subscriptions.refreshFromServer(a.uid)
        assertTrue(a.flags.isCloudSyncPaused)
        assertEquals(e(expired), a.subscriptions.entitlement.value)
    }

    // MARK: cloud reset

    @Test fun onlyAnActiveSubscriptionResyncsInPlace() {
        val a = device("a")
        assertEquals(CloudSync.ResetResponse.ResyncInPlace, a.cloudSync.resetResponse(ServerRead.Found(active)))
        assertEquals(CloudSync.ResetResponse.SignOutLocally, a.cloudSync.resetResponse(ServerRead.Found(expired)))
        assertEquals(CloudSync.ResetResponse.SignOutLocally, a.cloudSync.resetResponse(ServerRead.Found(null)))
        assertEquals(CloudSync.ResetResponse.SignOutLocally, a.cloudSync.resetResponse(ServerRead.Unknown))
    }

    private suspend fun syncedPair(): Pair<TestDevice, TestDevice> {
        val a = device("a")
        a.addNote()
        a.cloudSync.fullSync(a.uid)
        val b = device("b")
        b.cloudSync.fullSync(b.uid)
        return a to b
    }

    @Test fun retentionClearedTheCloudAndTheSubscriptionIsActiveSoDevicesReuploadInPlace() = runTest {
        val (a, b) = syncedPair()
        val deleted = "64a0000000000000000000c9"
        a.db.noteDao().upsert(NoteEntity(id = deleted, noteType = NoteType.Note, content = "bye", createdAt = t0, updatedAt = t0, deletedAt = t0, needsSync = false))
        remote.wipe() // the cleanup job deletes everything, epoch included
        remote.subscription.doc = active

        a.cloudSync.fullSync(a.uid)

        assertNotNull("still signed in", a.identity.uid)
        assertFalse(a.flags.showCloudResetNotice)
        assertNull("deletion records of a cleared cloud are dropped", a.db.noteDao().getById(deleted))
        assertNotNull(remote.server.get(FirestoreSchema.NOTES, noteId))
        assertEquals(1, remote.server.count(FirestoreSchema.NOTES))
        assertNotNull(a.state.accountEpoch(a.uid))

        // The second device does the same: the same ids overwrite each other, no duplicates.
        b.cloudSync.fullSync(b.uid)
        assertNotNull(b.identity.uid)
        assertEquals(1, remote.server.count(FirestoreSchema.NOTES))
    }

    @Test fun resyncResetsThePullCursorAndPeerWatermarkAndQueuesEverything() = runTest {
        val (_, b) = syncedPair()
        assertNotNull(b.state.lastPullAt(b.uid))
        assertNotNull(b.state.lastKnownPeerUpdate(b.uid))
        b.cloudSync.resyncAfterCloudClear(b.uid)
        assertNull(b.state.lastPullAt(b.uid))
        assertNull(b.state.lastKnownPeerUpdate(b.uid))
        assertTrue(b.db.noteDao().getById(noteId)!!.needsSync)
    }

    @Test fun aResetWithoutAnActiveSubscriptionStillSignsOutLocally() = runTest {
        for (case in listOf<Pair<String, (FakeRemoteStore) -> Unit>>(
            "no document" to { it.subscription.doc = null },
            "expired" to { it.subscription.doc = expired },
            "unreadable" to { it.subscription.unreachable = true },
        )) {
            val store = FakeRemoteStore()
            val a = TestDevice("r${case.first.length}", store, FakeKeyVault()).also { devices += it }
            a.addNote()
            a.cloudSync.fullSync(a.uid)
            store.wipe()
            case.second(store)
            a.cloudSync.fullSync(a.uid)
            assertNull(case.first, a.identity.uid)
            assertTrue(case.first, a.flags.showCloudResetNotice)
            assertTrue(case.first, a.db.noteDao().getById(noteId)!!.needsSync)
        }
    }
}
