package com.stoneofhope.stoneofhope.ui.settings

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.stoneofhope.stoneofhope.R
import com.stoneofhope.stoneofhope.data.church.ChurchCatalog
import com.stoneofhope.stoneofhope.data.church.ChurchFeed
import com.stoneofhope.stoneofhope.data.church.ChurchImportResult
import com.stoneofhope.stoneofhope.data.church.ChurchProfile
import com.stoneofhope.stoneofhope.data.church.ChurchProfileStore
import com.stoneofhope.stoneofhope.data.church.ChurchSermonImporter
import com.stoneofhope.stoneofhope.data.church.OnlineChurches
import com.stoneofhope.stoneofhope.data.local.AppDatabase
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** iOS `OnlineResourceDetailView`: button choice, overlay, and the result dialog (IOS_ISSUES M1, M3, M4). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class OnlineResourceViewModelTest {

    private class Feed : ChurchFeed {
        val files = mutableMapOf<String, String>()
        val requested = mutableListOf<String>()
        override suspend fun get(url: String): String? {
            requested += url
            return files[url]
        }
    }

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
    private val prefs = context.getSharedPreferences("online-vm-test", Context.MODE_PRIVATE).apply { edit().clear().commit() }
    private val base = "https://raw.example.com/sermons/"
    private val riverside = ChurchProfile(churchKey = "riverside", name = "Riverside Calvary Chapel", sermonImportRepoURL = base)
    private val store = ChurchProfileStore(object : ChurchCatalog { override suspend fun fetchChurches() = null }, prefs) { listOf(riverside) }
    private val feed = Feed()
    private val churches = OnlineChurches(db, Clock.fixed(Instant.parse("2026-10-30T08:00:00Z"), ZoneOffset.UTC))
    private val importer = ChurchSermonImporter(db, store, feed, prefs, churches)

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        db.close()
    }

    private fun viewModel() = OnlineResourceViewModel(SavedStateHandle(mapOf(OnlineResourceViewModel.ARG_KEY to "riverside")), store, importer, churches)

    private fun repo() {
        feed.files[base + "manifest.json"] = """{"latestVersion":"20260802","files":["series_20260802.json","20260701.json","20260802.json"]}"""
        feed.files[base + "20260701.json"] = "[]"
        feed.files[base + "series_20260802.json"] =
            """[{"id":"6a166ac5f315e27a81e5b126","churchKey":"riverside","title":"Romans","startedOn":"20260528","isFinished":false}]"""
        feed.files[base + "20260802.json"] =
            """[{"id":"6a78f9985811ac6f86be436e","churchKey":"riverside","preachedOn":"20260802","seriesId":"6a166ac5f315e27a81e5b126","title":"Romans 1"}]"""
    }

    private fun OnlineResourceViewModel.linked(): OnlineResourceState = runBlocking {
        withTimeout(10_000) { state.first { it.followed && !it.importing } }
    }

    @Test
    fun linkingFetchesTheSermonsAndFirstChurchIsPrimary() {
        repo()
        val vm = viewModel()
        assertEquals("Riverside Calvary Chapel", vm.state.value.profile?.name)
        assertFalse(vm.state.value.followed)

        vm.link(makePrimary = false) // the first church linked is primary whatever is asked
        val linked = vm.linked()
        assertTrue(linked.primary)
        assertNull(linked.message) // only a failed connection is reported
        assertTrue(runBlocking { importer.hasImported("riverside") })
        assertEquals("20260802", runBlocking { churches.followed() }.single().lastImportedVersion)
    }

    @Test
    fun linkingAnotherChurchLeavesPrimaryUnlessAsked() {
        repo()
        runBlocking { churches.link("zion", makePrimary = true) }
        val vm = viewModel()
        assertTrue(runBlocking { withTimeout(10_000) { vm.state.first { it.otherPrimary } } }.otherPrimary)

        vm.link(makePrimary = false)
        assertFalse(vm.linked().primary)
        assertEquals(listOf("zion"), runBlocking { churches.followed() }.filter { it.isPrimary }.map { it.churchKey })

        vm.setPrimary()
        runBlocking { withTimeout(10_000) { vm.state.first { it.primary } } }
        assertEquals(listOf("riverside"), runBlocking { churches.followed() }.filter { it.isPrimary }.map { it.churchKey })
    }

    @Test
    fun unlinkKeepsTheSermonsAndHandsPrimaryOn() {
        repo()
        runBlocking { churches.link("zion", makePrimary = false) }
        val vm = viewModel()
        vm.link(makePrimary = true)
        vm.linked()
        vm.unlink()
        runBlocking { withTimeout(10_000) { vm.state.first { !it.followed } } }
        assertEquals(listOf("zion"), runBlocking { churches.followed() }.map { it.churchKey })
        assertEquals(listOf("zion"), runBlocking { churches.followed() }.filter { it.isPrimary }.map { it.churchKey })
        assertTrue(runBlocking { importer.hasImported("riverside") })
        // Linking again brings it back as a new link.
        vm.link(makePrimary = false)
        assertTrue(vm.linked().followed)
    }

    @Test
    fun offlineLinkSaysSoAndStaysLinkedForTheNextTry() {
        val vm = viewModel() // nothing served
        vm.link(makePrimary = true)
        val state = runBlocking { withTimeout(10_000) { vm.state.first { !it.importing && it.message != null } } }
        assertEquals(ImportMessage(R.string.online_import_unreachable), state.message)
        assertTrue(state.followed)
        assertFalse(runBlocking { importer.hasImported("riverside") })
    }

    @Test
    fun linkedChurchesComeInByThemselvesAndNotMoreThanEverySixHours() = runBlocking {
        repo()
        churches.link("riverside", makePrimary = true)
        feed.files.remove(base + "manifest.json").let { repoManifest ->
            // Offline first: tries again at the next opportunity.
            assertTrue(importer.autoImportUpdates(nowMillis = 1_000L))
            assertEquals(0L, prefs.getLong(ChurchSermonImporter.AUTO_IMPORT_KEY, 0L))
            feed.files[base + "manifest.json"] = repoManifest!!
        }
        assertTrue(importer.autoImportUpdates(nowMillis = 2_000L))
        assertTrue(importer.hasImported("riverside"))

        feed.requested.clear()
        assertFalse(importer.autoImportUpdates(nowMillis = 3_000L))
        assertTrue(feed.requested.isEmpty())
        assertTrue(importer.autoImportUpdates(nowMillis = 2_000L + 6 * 3_600_000L + 1))
    }

    @Test
    fun messages() {
        assertEquals(ImportMessage(R.string.online_import_unavailable), ChurchImportResult.NotImportable.message())
        assertEquals(
            ImportMessage(R.string.online_import_done, 3 to 7),
            ChurchImportResult.Done(newSeries = 1, updatedSeries = 2, newSermons = 5, updatedSermons = 2).message(),
        )
        assertEquals(
            ImportMessage(R.string.online_import_done, 0 to 4, R.string.online_import_incomplete),
            ChurchImportResult.Done(newSermons = 4, incompleteFiles = listOf("20260802.json")).message(),
        )
        assertEquals(
            ImportMessage(R.string.online_import_nothing_new, retryHint = R.string.online_import_incomplete),
            ChurchImportResult.Done(incompleteFiles = listOf("20260802.json")).message(),
        )
    }
}
