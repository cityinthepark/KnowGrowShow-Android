package com.stoneofhope.stoneofhope.data.notes

import com.stoneofhope.stoneofhope.data.chapter.ChapterNotesBuilder
import com.stoneofhope.stoneofhope.data.bible.BookChapter
import com.stoneofhope.stoneofhope.data.local.entity.NoteEntity
import com.stoneofhope.stoneofhope.data.model.NoteType
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** "Same verse" = same chapter and an identical verse list; partial overlaps are never merged. */
class VerseListRelationsTest {
    private val t = Instant.parse("2026-12-01T01:00:00Z")
    private val zone = ZoneId.of("UTC")

    private fun note(id: String, type: NoteType, start: Int, end: Int, verses: List<Int>? = null, content: String = "·") =
        NoteEntity(
            id = id, noteType = type, content = content, bookOrd = 19, chapterOrd = 37, verseStart = start, verseEnd = end,
            verses = verses, versionAbbr = "KJV", refKey = "VS:19:37:$start-$end", createdAt = t, updatedAt = t,
        )

    private val multi = note("a1", NoteType.BibleVerse, 1, 1, listOf(1, 7, 8))
    private val single = note("a2", NoteType.BibleVerse, 1, 1)

    @Test fun reflectionAttachesOnlyToTheAnchorWithTheSameList() {
        val reflection = note("r1", NoteType.Note, 1, 1, listOf(1, 7, 8), content = "thought")
        val plain = note("r2", NoteType.Note, 1, 1, content = "other")
        val all = listOf(multi, single, reflection, plain)
        assertEquals("a1", NoteRelations.parentAnchor(reflection, all, zone)?.id)
        assertEquals("a2", NoteRelations.parentAnchor(plain, all, zone)?.id)
        assertEquals(listOf("r1"), NoteRelations.reflections(multi, all, zone).map { it.id })
    }

    @Test fun anchorWithoutMatchingListGetsNoParent() {
        val reflection = note("r1", NoteType.Note, 1, 1, listOf(1, 7, 8), content = "thought")
        assertNull(NoteRelations.parentAnchor(reflection, listOf(single, reflection), zone))
    }

    @Test fun chapterPageKeepsMultiVerseAndSingleVerseApart() {
        val notes = ChapterNotesBuilder.build(listOf(multi, single), emptyList(), BookChapter(19, 37))
        assertEquals(2, notes.verses.size)
        assertEquals(listOf("Psalms 37:1", "Psalms 37:1, 7-8").toSet(), notes.verses.map { it.verse.refLabel("KJV") }.toSet())
    }
}
