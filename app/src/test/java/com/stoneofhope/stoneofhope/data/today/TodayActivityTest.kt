package com.stoneofhope.stoneofhope.data.today

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.stoneofhope.stoneofhope.data.bible.BibleLanguage
import com.stoneofhope.stoneofhope.data.bible.text.BibleTextDatabase
import com.stoneofhope.stoneofhope.data.bible.text.BibleVerseReader
import com.stoneofhope.stoneofhope.data.bible.text.UnavailableOnDemandVerseSource
import com.stoneofhope.stoneofhope.data.local.AppDatabase
import com.stoneofhope.stoneofhope.data.local.entity.NoteCommentEntity
import com.stoneofhope.stoneofhope.data.local.entity.NoteEntity
import com.stoneofhope.stoneofhope.data.local.entity.SermonEntity
import com.stoneofhope.stoneofhope.data.local.entity.TagEntity
import com.stoneofhope.stoneofhope.data.local.entity.YouTubeVideoEntity
import com.stoneofhope.stoneofhope.data.model.NoteType
import com.stoneofhope.stoneofhope.data.reading.ReadingRepository
import com.stoneofhope.stoneofhope.data.repository.NoteInputSaveResult
import com.stoneofhope.stoneofhope.data.repository.NoteRepository
import com.stoneofhope.stoneofhope.data.repository.UserVerseManager
import com.stoneofhope.stoneofhope.data.settings.BibleVersionPreferences
import com.stoneofhope.stoneofhope.data.sync.MutableClock
import com.stoneofhope.stoneofhope.data.today.TodayActivity.TileKind
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** iOS `TodayActivityBuilder` counting rules, end to end through Room. */
@RunWith(AndroidJUnit4::class)
class TodayActivityTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val clock = MutableClock(Instant.parse("2026-10-26T02:00:00Z")) // 10:00 local, Oct 26
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java).build()
    private val today = LocalDate.of(2026, 10, 26)
    private val repo = TodayRepository(db, ReadingRepository(db, clock))
    private val notes = NoteRepository(
        db, clock, UserVerseManager(db.userVerseDao()),
        BibleVerseReader(
            Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), BibleTextDatabase::class.java).build().verseDao(),
            db.bibleCacheDao(), UnavailableOnDemandVerseSource(),
        ),
        BibleVersionPreferences(ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("today-test", Context.MODE_PRIVATE)) { BibleLanguage.English },
    )
    private val inDay = Instant.parse("2026-10-26T03:00:00Z")
    private val yesterday = Instant.parse("2026-10-25T03:00:00Z")
    private var n = 0

    @After
    fun tearDown() = db.close()

    private fun id() = "64a0000000000000000%05x".format(++n)

    private fun note(type: NoteType, at: Instant = inDay, block: NoteEntity.() -> NoteEntity = { this }) =
        NoteEntity(id = id(), noteType = type, content = "x", createdAt = at, updatedAt = at).block()

    private suspend fun activity() = repo.observeActivity(today, zone, isToday = true).first()

    private fun TodayActivity.count(kind: TileKind) = tiles.firstOrNull { it.kind == kind }?.count ?: 0

    @Test
    fun emptyDayHidesTheSection() = runTest {
        db.noteDao().upsert(note(NoteType.Note, yesterday))
        assertTrue(activity().isEmpty)
    }

    @Test
    fun noteCategoriesMatchIos() = runTest {
        db.noteDao().upsertAll(
            listOf(
                note(NoteType.Note),
                note(NoteType.Note) { copy(bookOrd = 43, chapterOrd = 3) }, // chapter note → quick note and Bible
                note(NoteType.Note) { copy(bookOrd = 43, chapterOrd = 3, verseStart = 16) }, // verse note → quick note and Bible
                note(NoteType.StudyNote),
                note(NoteType.BibleVerse) { copy(content = "·") },
                note(NoteType.Prayer),
                note(NoteType.Prayer) { copy(isAnswered = true) },
                note(NoteType.Image),
                note(NoteType.Note) { copy(deletedAt = inDay, isDeleted = true) },
            )
        )
        val a = activity()
        assertEquals(3, a.count(TileKind.QuickNote))
        assertEquals(1, a.count(TileKind.StudyNote))
        assertEquals(3, a.count(TileKind.Bible))
        assertEquals(2, a.count(TileKind.Prayer))
        assertEquals(1, a.count(TileKind.AnsweredPrayer))
        assertEquals(1, a.count(TileKind.Image))
        assertTrue(a.showReview)
        assertEquals(
            listOf(TileKind.QuickNote, TileKind.StudyNote, TileKind.Bible, TileKind.Prayer, TileKind.AnsweredPrayer, TileKind.Image),
            a.tiles.map { it.kind },
        )
    }

    @Test
    fun commentsAndStarsBringOlderNotesIntoToday() = runTest {
        val old = note(NoteType.Prayer, yesterday)
        val oldStarredViaComment = note(NoteType.Note, yesterday)
        db.noteDao().upsertAll(listOf(old, oldStarredViaComment, note(NoteType.Note) { copy(starLevel = 2) }))
        db.noteCommentDao().upsertAll(
            listOf(
                NoteCommentEntity(id = id(), noteId = old.id, content = "c", createdAt = inDay),
                NoteCommentEntity(id = id(), noteId = oldStarredViaComment.id, content = "c", createdAt = inDay, starLevel = 1),
            )
        )
        val a = activity()
        assertEquals("yesterday's prayer got a comment today", 1, a.count(TileKind.Prayer))
        assertEquals(2, a.count(TileKind.QuickNote))
        assertEquals(2, a.count(TileKind.Starred))
    }

    @Test
    fun pinnedCountsAnyDateAndSermonsVideosCards() = runTest {
        val tag = TagEntity(id = id(), name = "Hope", createdAt = inDay)
        db.tagDao().upsert(tag)
        val sermon = SermonEntity(id = id(), title = "Grace", createdAt = inDay, preachedOn = "20261026", chapterRange = "Rom 5", tagIds = listOf(tag.id))
        db.sermonDao().upsert(sermon)
        db.sermonDao().upsert(SermonEntity(id = id(), title = "Other day", createdAt = inDay, preachedOn = "20261025"))
        db.youTubeVideoDao().upsert(YouTubeVideoEntity(youtubeID = "abc", title = "Talk", createdAt = inDay, updatedAt = inDay))
        db.youTubeVideoDao().upsert(YouTubeVideoEntity(youtubeID = "idx", title = "Sermon index", sermonId = sermon.id, createdAt = inDay, updatedAt = inDay))
        db.noteDao().upsertAll(
            listOf(
                note(NoteType.Note, Instant.parse("2026-01-01T00:00:00Z")) { copy(isPinned = true) },
                note(NoteType.SermonNote) { copy(sermonId = sermon.id) },
                note(NoteType.YouTubeVideo) { copy(youtubeID = "abc") },
            )
        )
        val a = activity()
        assertEquals(1, a.count(TileKind.Pinned))
        assertEquals(listOf("Grace"), a.sermons.map { it.sermon.title })
        assertEquals(1, a.sermons.single().noteCount)
        assertEquals(listOf("Hope"), a.sermons.single().tagNames)
        assertEquals("hidden sermon-index rows stay out", listOf("abc"), a.videos.map { it.video.youtubeID })
        assertEquals(1, a.videos.single().noteCount)
        assertFalse(repo.observeActivity(today, zone, isToday = false).first().tiles.any { it.kind == TileKind.Pinned })
    }

    @Test
    fun prayerAndNoteSavesMatchIos() = runTest {
        db.tagDao().upsert(TagEntity(id = id(), name = "Family", createdAt = inDay))
        val prayer = notes.savePrayerNote("  Lord, guide us  ", "family", null)!!
        assertEquals("Lord, guide us", prayer.content)
        assertEquals(NoteType.Prayer, prayer.noteType)
        assertTrue(prayer.needsSync)
        assertEquals("existing tag matched case-insensitively", 1, db.tagDao().observeActive().first().size)
        assertEquals(db.tagDao().findActiveByName("FAMILY")!!.id, prayer.tagIds.single())

        val withNewTag = notes.savePrayerNote("Thanks", "Joy", null)!!
        val joy = db.tagDao().findActiveByName("Joy")!!
        assertTrue(joy.needsSync)
        assertEquals(listOf(joy.id), withNewTag.tagIds)

        assertEquals(null, notes.savePrayerNote("   ", null, null))
        val quick = (notes.saveNoteFromContent(" hello ", null, zone = zone) as NoteInputSaveResult.Plain).note
        assertEquals("hello", quick.content)
        assertEquals(NoteType.Note, quick.noteType)
        assertEquals(3, activity().let { it.count(TileKind.Prayer) + it.count(TileKind.QuickNote) })
    }

    @Test
    fun anOlderSermonOrVideoWrittenInTodayShowsInTodaysLists_commentsDoNotCount() = runTest {
        val olderSermon = SermonEntity(id = id(), title = "Old", createdAt = yesterday, preachedOn = "20261025")
        val commentedSermon = SermonEntity(id = id(), title = "Commented", createdAt = yesterday, preachedOn = "20261020")
        val untouched = SermonEntity(id = id(), title = "Untouched", createdAt = yesterday, preachedOn = "20261019")
        listOf(olderSermon, commentedSermon, untouched).forEach { db.sermonDao().upsert(it) }
        db.youTubeVideoDao().upsert(YouTubeVideoEntity(youtubeID = "old", title = "Old talk", createdAt = yesterday, updatedAt = yesterday))
        db.youTubeVideoDao().upsert(YouTubeVideoEntity(youtubeID = "cmt", title = "Commented talk", createdAt = yesterday, updatedAt = yesterday))
        db.youTubeVideoDao().upsert(YouTubeVideoEntity(youtubeID = "none", title = "Untouched talk", createdAt = yesterday, updatedAt = yesterday))
        val noteOnCommentedSermon = note(NoteType.SermonNote, yesterday) { copy(sermonId = commentedSermon.id) }
        val noteOnCommentedVideo = note(NoteType.YouTubeVideo, yesterday) { copy(youtubeID = "cmt") }
        db.noteDao().upsertAll(
            listOf(
                note(NoteType.SermonNote) { copy(sermonId = olderSermon.id) },
                note(NoteType.YouTubeVideo) { copy(youtubeID = "old") },
                noteOnCommentedSermon,
                noteOnCommentedVideo,
            )
        )
        db.noteCommentDao().upsertAll(
            listOf(
                NoteCommentEntity(id = id(), noteId = noteOnCommentedSermon.id, content = "c", createdAt = inDay),
                NoteCommentEntity(id = id(), noteId = noteOnCommentedVideo.id, content = "c", createdAt = inDay),
            )
        )
        val a = activity()
        assertEquals("iOS 377aa87: only notes written today count, not comments", setOf("Old"), a.sermons.map { it.sermon.title }.toSet())
        assertEquals(setOf("old"), a.videos.map { it.video.youtubeID }.toSet())
    }

    @Test
    fun aReflectionOnAnEarlierVerseAnchorDoesNotPutItsSermonOnTodaysList() = runTest {
        val sermon = SermonEntity(id = id(), title = "Old", createdAt = yesterday, preachedOn = "20260925")
        db.sermonDao().upsert(sermon)
        val anchor = note(NoteType.BibleVerse, Instant.parse("2026-09-25T03:00:00Z")) {
            copy(content = "·", bookOrd = 43, chapterOrd = 3, verseStart = 16, verseEnd = 16, versionAbbr = "KJV", sermonId = sermon.id)
        }
        val reflection = note(NoteType.Note) { copy(content = "looking again", bookOrd = 43, chapterOrd = 3, verseStart = 16, verseEnd = 16, versionAbbr = "KJV", sermonId = sermon.id) }
        db.noteDao().upsertAll(listOf(anchor, reflection))
        val a = activity()
        assertTrue(a.sermons.isEmpty())
        assertEquals("but the reflection counts as the anchor's activity today", 1, a.count(TileKind.Bible))
    }

    @Test
    fun aChapterNoteOrVerseNoteTodayCountsAsReadButAPrayerOrNoteReferringToAVerseDoesNot() = runTest {
        db.noteDao().upsertAll(
            listOf(
                note(NoteType.BibleVerse) { copy(content = "", bookOrd = 43, chapterOrd = 3, verseStart = 16, verseEnd = 16, versionAbbr = "KJV") },
                note(NoteType.Prayer) { copy(bookOrd = 43, chapterOrd = 3) },                  // refers to the chapter: not read
                note(NoteType.Note) { copy(bookOrd = 45, chapterOrd = 8, verseStart = 1) },    // same: not read
                note(NoteType.Prayer) { copy(bookOrd = 19, chapterOrd = 23) },                 // a prayer on a psalm: not read
                note(NoteType.Note) { copy(bookOrd = 20, chapterOrd = 1) },                    // a chapter note: read
                note(NoteType.Note, yesterday) { copy(bookOrd = 1, chapterOrd = 1) },          // another day
            )
        )
        db.chapterLogDao().upsert(com.stoneofhope.stoneofhope.data.local.entity.ChapterLogEntity(id = id(), bookOrd = 45, chapter = 8, readOn = inDay))
        val rows = activity().chaptersRead
        assertEquals(listOf(20 to 1, 43 to 3, 45 to 8), rows.map { it.bookOrd to it.chapter })
        assertEquals("only the marked one can be unread", listOf(false, false, true), rows.map { it.isLogged })
    }
}
