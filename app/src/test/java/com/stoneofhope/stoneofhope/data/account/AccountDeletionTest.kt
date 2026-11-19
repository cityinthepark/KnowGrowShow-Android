package com.stoneofhope.stoneofhope.data.account

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.firebase.auth.AuthCredential
import com.google.firebase.auth.GoogleAuthProvider
import com.stoneofhope.stoneofhope.data.local.entity.DownloadedVerseEntity
import com.stoneofhope.stoneofhope.data.local.entity.NoteEntity
import com.stoneofhope.stoneofhope.data.local.entity.SermonEntity
import com.stoneofhope.stoneofhope.data.local.entity.TagEntity
import com.stoneofhope.stoneofhope.data.model.NoteType
import com.stoneofhope.stoneofhope.data.remote.wire.FirestoreSchema
import com.stoneofhope.stoneofhope.data.settings.OnboardingPreferences
import com.stoneofhope.stoneofhope.data.sync.CloudAccountFlags
import com.stoneofhope.stoneofhope.data.sync.FakeKeyVault
import com.stoneofhope.stoneofhope.data.sync.FakeRemoteStore
import com.stoneofhope.stoneofhope.data.sync.TestDevice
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

/** iOS `CloudAccountService.deleteAccount`: the order of steps, and what a failure at each one leaves behind. */
@RunWith(AndroidJUnit4::class)
class AccountDeletionTest {
    private val remote = FakeRemoteStore()
    private val vault = FakeKeyVault()
    private val devices = mutableListOf<TestDevice>()
    private val t0 = Instant.parse("2026-03-01T10:00:00.123456Z")
    private val credential: AuthCredential = GoogleAuthProvider.getCredential("token", null)

    /** The Firebase Auth side, recording what happened and in which order relative to the cloud wipe. */
    private class FakeAuth(val device: TestDevice, val remote: FakeRemoteStore) : DeletionAuth {
        var reauth = DeletionAuth.AuthStep.Ok
        var reauthError: Exception? = null
        var delete = DeletionAuth.AuthStep.Ok
        var signInUid: String? = null
        var cloudNotesWhenDeleted: Int? = null
        var deletes = 0
        override val currentUid: String? get() = device.identity.sessionUid
        override suspend fun reauthenticate(credential: AuthCredential): DeletionAuth.AuthStep {
            reauthError?.let { throw it }
            return reauth
        }
        override suspend fun signIn(credential: AuthCredential): String {
            val uid = signInUid ?: error("no sign in")
            device.identity.uid = uid
            return uid
        }
        override suspend fun deleteUser(): DeletionAuth.AuthStep {
            deletes++
            cloudNotesWhenDeleted = remote.server.count(FirestoreSchema.NOTES)
            if (delete == DeletionAuth.AuthStep.Ok) device.identity.uid = null
            return delete
        }
    }

    private class Setup(val device: TestDevice, val auth: FakeAuth, val onboarding: OnboardingPreferences, val deleter: AccountDeleter)

    @After fun tearDown() = devices.forEach { it.close() }

    private suspend fun setup(): Setup {
        val a = TestDevice("a", remote, vault).also { devices += it }
        a.db.noteDao().upsert(NoteEntity(id = "64a0000000000000000000c1", noteType = NoteType.Note, content = "hello", createdAt = t0, updatedAt = t0, needsSync = true))
        a.db.noteDao().upsert(NoteEntity(id = "64a0000000000000000000c2", noteType = NoteType.Image, content = "", createdAt = t0, updatedAt = t0, imagePath = "F.jpg", thumbnailPath = "T.jpg", needsSync = true))
        a.imageStore.file("F.jpg").writeBytes(byteArrayOf(1))
        a.imageStore.file("T.jpg").writeBytes(byteArrayOf(2))
        a.db.tagDao().upsert(TagEntity("64a0000000000000000000d1", "prayer", t0, needsSync = true))
        // Not personal data: a church-imported sermon and a downloaded Bible verse stay.
        a.db.sermonDao().upsert(SermonEntity(id = "64a0000000000000000000e1", title = "Imported", createdAt = t0, churchKey = "riverside", isUserData = false))
        a.db.sermonDao().upsert(SermonEntity(id = "64a0000000000000000000e2", title = "Mine", createdAt = t0, needsSync = true))
        a.db.bibleCacheDao().upsertVerses(listOf(DownloadedVerseEntity("niv-1-1-1", "NIV", 1, 1, 1, "In the beginning")))
        a.flags.hasLinkedCloudAccount = true
        a.cloudSync.fullSync(a.uid)
        val context: Context = ApplicationProvider.getApplicationContext()
        val prefs = context.getSharedPreferences("onboarding_a", Context.MODE_PRIVATE).also { it.edit().clear().commit() }
        val onboarding = OnboardingPreferences(prefs, a.flags)
        onboarding.completeWithCloud()
        val auth = FakeAuth(a, remote)
        val deleter = AccountDeleter(auth, a.flags, a.cloudSync, a.session, remote, remote.images, a.network, a.identity, a.state, a.db, a.imageStore, onboarding)
        return Setup(a, auth, onboarding, deleter)
    }

    @Test fun deletingWipesTheCloudThenTheAccountThenThePersonalDataOnThisPhone() = runTest {
        val s = setup()
        assertEquals(2, remote.server.count(FirestoreSchema.NOTES))
        assertEquals(1, remote.images.objects.size)
        val uid = s.device.uid

        assertEquals(DeleteAccountResult.Success, s.deleter.deleteAccount(credential))

        // The cloud was already empty when the account was deleted (nothing irreversible before the wipe was verified).
        assertEquals(0, s.auth.cloudNotesWhenDeleted)
        assertEquals(1, s.auth.deletes)
        for (collection in AccountDeleter.WIPED_COLLECTIONS) assertEquals(collection, 0, remote.server.count(collection))
        assertTrue(remote.images.objects.isEmpty())
        assertEquals("the thumbnail of the photo note was named", listOf("64a0000000000000000000c2"), remote.images.wipedKnownIds.toList())

        // This phone: personal data gone, files gone, the rest stays.
        val db = s.device.db
        assertNull(db.noteDao().getById("64a0000000000000000000c1"))
        assertNull(db.noteDao().getById("64a0000000000000000000c2"))
        assertNull(db.tagDao().getById("64a0000000000000000000d1"))
        assertNull(db.sermonDao().getById("64a0000000000000000000e2"))
        assertNotNull("church-imported sermons are not personal", db.sermonDao().getById("64a0000000000000000000e1"))
        assertFalse(s.device.imageStore.exists("F.jpg"))
        assertFalse(s.device.imageStore.exists("T.jpg"))

        // Session and flags: signed out, nothing pending, back to the Welcome page.
        assertNull(s.device.identity.uid)
        assertFalse(s.device.flags.hasLinkedCloudAccount)
        assertNull(s.device.flags.pendingWipeUid)
        assertFalse(s.device.flags.isCloudSyncPaused)
        assertFalse(s.device.flags.pendingLocalErase)
        assertFalse(s.deleter.hasPendingDeletion)
        assertFalse(s.onboarding.hasCompletedWelcomeOnboarding)
        assertFalse(s.onboarding.welcomeWantsCrossDeviceRegistration)
        assertNull(s.device.state.accountEpoch(uid))
        assertNull(s.device.session.unlockedUid.value)
    }

    @Test fun offlineChangesNothing() = runTest {
        val s = setup()
        s.device.network.isOnline.value = false
        assertEquals(DeleteAccountResult.NeedsNetwork, s.deleter.deleteAccount(credential))
        assertEquals(0, s.auth.deletes)
        assertEquals(2, remote.server.count(FirestoreSchema.NOTES))
        assertNull(s.device.flags.pendingWipeUid)
        assertFalse(s.device.flags.isCloudSyncPaused)
    }

    @Test fun theWrongGoogleAccountDeletesNothing() = runTest {
        val s = setup()
        s.auth.reauth = DeletionAuth.AuthStep.WrongAccount
        assertEquals(DeleteAccountResult.WrongAccount, s.deleter.deleteAccount(credential))
        assertEquals(2, remote.server.count(FirestoreSchema.NOTES))
        assertNull(s.device.flags.pendingWipeUid)
        assertNotNull(s.device.db.noteDao().getById("64a0000000000000000000c1"))
    }

    @Test fun aFailedFreshSignInDeletesNothing() = runTest {
        val s = setup()
        s.auth.reauthError = IllegalStateException("bad token")
        assertEquals(DeleteAccountResult.ReauthFailed("bad token"), s.deleter.deleteAccount(credential))
        assertEquals(2, remote.server.count(FirestoreSchema.NOTES))
        assertNull(s.device.flags.pendingWipeUid)
    }

    @Test fun anIncompleteWipeKeepsTheAccountAndTheMarkerSoItCanBeRetried() = runTest {
        val s = setup()
        remote.failingWipes += FirestoreSchema.TAGS
        assertEquals(DeleteAccountResult.Incomplete, s.deleter.deleteAccount(credential))
        assertEquals("the account is not deleted before the cloud is verified empty", 0, s.auth.deletes)
        assertTrue(s.deleter.hasPendingDeletion)
        assertEquals(s.device.uid, s.device.flags.pendingWipeUid)
        assertEquals("sync stays paused so nothing re-uploads", CloudAccountFlags.SyncPauseReason.UserSignOut, s.device.flags.syncPauseReason)
        assertNotNull("local data untouched", s.device.db.noteDao().getById("64a0000000000000000000c1"))

        remote.failingWipes.clear()
        assertEquals(DeleteAccountResult.Success, s.deleter.deleteAccount(credential))
        assertFalse(s.deleter.hasPendingDeletion)
        assertNull(s.device.db.noteDao().getById("64a0000000000000000000c1"))
    }

    @Test fun whenFirebaseWantsARecentSignInTheCloudIsGoneButTheAccountAndLocalDataStay() = runTest {
        val s = setup()
        s.auth.delete = DeletionAuth.AuthStep.RequiresRecentLogin
        assertEquals(DeleteAccountResult.RequiresReauth, s.deleter.deleteAccount(credential))
        assertEquals(0, remote.server.count(FirestoreSchema.NOTES))
        assertTrue(s.deleter.hasPendingDeletion)
        assertNotNull(s.device.db.noteDao().getById("64a0000000000000000000c1"))

        s.auth.delete = DeletionAuth.AuthStep.Ok
        assertEquals(DeleteAccountResult.Success, s.deleter.deleteAccount(credential))
    }

    @Test fun retryingAfterTheSessionExpiredSignsInAgainButOnlyToTheSameAccount() = runTest {
        val s = setup()
        s.auth.delete = DeletionAuth.AuthStep.RequiresRecentLogin
        s.deleter.deleteAccount(credential)
        val uid = s.device.uid
        s.device.identity.uid = null // the session is gone, the marker is not

        s.auth.signInUid = "someone-else"
        assertEquals(DeleteAccountResult.WrongAccount, s.deleter.deleteAccount(credential))
        assertNull("the other account is signed out again", s.device.identity.uid)
        assertTrue(s.deleter.hasPendingDeletion)

        s.auth.signInUid = uid
        s.auth.delete = DeletionAuth.AuthStep.Ok
        assertEquals(DeleteAccountResult.Success, s.deleter.deleteAccount(credential))
    }

    @Test fun withNoSessionAndNothingPendingThereIsNothingToDelete() = runTest {
        val s = setup()
        s.device.identity.uid = null
        assertEquals(DeleteAccountResult.ReauthFailed(null), s.deleter.deleteAccount(credential))
    }

    @Test fun aKillBetweenAccountDeletedAndDataErasedIsFinishedAtTheNextLaunch() = runTest {
        val s = setup()
        s.device.flags.pendingLocalErase = true
        s.deleter.finishPendingLocalEraseIfNeeded()
        assertNull(s.device.db.noteDao().getById("64a0000000000000000000c1"))
        assertFalse(s.device.flags.pendingLocalErase)
        assertFalse(s.onboarding.hasCompletedWelcomeOnboarding)
        // And when nothing is pending, nothing is touched.
        s.device.db.noteDao().upsert(NoteEntity(id = "64a0000000000000000000c9", noteType = NoteType.Note, content = "new", createdAt = t0, updatedAt = t0))
        s.deleter.finishPendingLocalEraseIfNeeded()
        assertNotNull(s.device.db.noteDao().getById("64a0000000000000000000c9"))
    }

    @Test fun signingInAgainSettlesAnUnfinishedDeletionAndForgetsTheMarker() = runTest {
        val s = setup()
        remote.failingWipes += FirestoreSchema.TAGS
        s.deleter.deleteAccount(credential)
        assertTrue(s.deleter.hasPendingDeletion)
        s.device.account.settlePendingWipeBeforeSignIn()
        assertFalse(s.deleter.hasPendingDeletion)
        assertNull(s.device.flags.pendingWipeUid)
        assertFalse(s.device.flags.pendingWipeIsAccountDeletion)
        assertFalse(s.device.flags.isCloudSyncPaused)
    }
}
