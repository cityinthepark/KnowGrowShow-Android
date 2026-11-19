package com.stoneofhope.stoneofhope.data.notes

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.stoneofhope.stoneofhope.data.local.AppDatabase
import com.stoneofhope.stoneofhope.data.local.entity.NoteCommentEntity
import com.stoneofhope.stoneofhope.data.local.entity.NoteEntity
import com.stoneofhope.stoneofhope.data.model.NoteType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Moments feed reads only a window's notes (`NoteDao.observeForMoments`); it must list exactly what the
 * whole-table read lists, for every window and type filter, including reflections whose anchor is older.
 */
@RunWith(AndroidJUnit4::class)
class MomentsWindowQueryTest {

    private val zone = ZoneId.of("America/Los_Angeles")
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java).build()
    private val today = LocalDate.of(2026, 11, 18)

    @After
    fun tearDown() = db.close()

    private fun at(daysAgo: Int, hour: Int = 10): Instant = today.minusDays(daysAgo.toLong()).atTime(hour, 0).atZone(zone).toInstant()

    @Test
    fun windowReadListsTheSameAsTheWholeTable() = runTest {
        val rnd = Random(7)
        val notes = mutableListOf<NoteEntity>()
        repeat(400) { i ->
            val verse = rnd.nextInt(1, 6)
            val kind = rnd.nextInt(4)
            val created = at(rnd.nextInt(0, 400), rnd.nextInt(0, 23))
            notes += when (kind) {
                0 -> NoteEntity(id = "a$i", noteType = NoteType.BibleVerse, content = "", bookOrd = 43, chapterOrd = 3, verseStart = verse, verseEnd = verse, versionAbbr = "KJV", createdAt = created, updatedAt = created)
                1 -> NoteEntity(id = "r$i", noteType = NoteType.Note, content = "reflection $i", bookOrd = 43, chapterOrd = 3, verseStart = verse, verseEnd = verse, versionAbbr = "KJV", createdAt = created, updatedAt = created)
                2 -> NoteEntity(id = "p$i", noteType = NoteType.Prayer, content = "prayer $i", createdAt = created, updatedAt = created, isDeleted = rnd.nextInt(10) == 0)
                else -> NoteEntity(id = "n$i", noteType = NoteType.Note, content = "note $i", createdAt = created, updatedAt = created, starLevel = rnd.nextInt(2))
            }
        }
        db.noteDao().upsertAll(notes)
        val comments = (0 until 300).map { i ->
            val target = notes[rnd.nextInt(notes.size)]
            val c = at(rnd.nextInt(0, 400), rnd.nextInt(0, 23))
            NoteCommentEntity(id = "c$i", noteId = target.id, content = "c", createdAt = c, starLevel = rnd.nextInt(2))
        }
        db.noteCommentDao().upsertAll(comments)

        val allNotes = db.noteDao().observeActive().first()
        val allComments = db.noteCommentDao().observeActive().first()
        fun data(n: List<NoteEntity>, c: List<NoteCommentEntity>) = NoteListData(n, c, emptyMap(), emptySet(), emptySet())

        for (daysBack in listOf(0L, 7L, 30L, 90L, 365L)) {
            val days = today.minusDays(daysBack)..today
            val start = days.start.atStartOfDay(zone).toInstant()
            val end = days.endInclusive.plusDays(1).atStartOfDay(zone).toInstant()
            val windowNotes = db.noteDao().observeForMoments(start, end).first()
            val windowComments = db.noteCommentDao().observeForMoments(start, end).first()
            if (daysBack <= 30) assertTrue("window read should be smaller", windowNotes.size < allNotes.size)
            for (filter in NoteFilter.entries) {
                val whole = MomentsBuilder.build(data(allNotes, allComments), filter, null, days, zone)
                val windowed = MomentsBuilder.build(data(windowNotes, windowComments), filter, null, days, zone)
                assertEquals("$daysBack days / $filter", whole.map { it.day to it.notes.map(NoteEntity::id) }, windowed.map { it.day to it.notes.map(NoteEntity::id) })
            }
        }
    }
}
