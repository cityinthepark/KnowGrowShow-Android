package com.stoneofhope.stoneofhope.data.notes

import com.stoneofhope.stoneofhope.data.sermon.SermonOutline
import com.stoneofhope.stoneofhope.data.local.entity.NoteCommentEntity
import com.stoneofhope.stoneofhope.data.local.entity.NoteEntity
import com.stoneofhope.stoneofhope.data.model.NoteType
import java.time.LocalDate
import java.time.ZoneId

/** iOS `NotesManager.notesForDailyReview`: the pages of Today's "Review". */
object NoteReview {

    private val types = setOf(NoteType.Note, NoteType.StudyNote, NoteType.BibleVerse, NoteType.Image, NoteType.Prayer)

    /** Pages of the review: one per note, except that the verses of one outline section share a page. */
    fun pages(notes: List<NoteEntity>, sections: List<NoteEntity>): List<List<NoteEntity>> =
        notes.groupBy { note ->
            val section = if (note.noteType == NoteType.BibleVerse && note.sermonId != null) SermonOutline.section(note, sections) else null
            section?.id ?: note.id
        }.values.map { page -> if (page.size > 1) page.sortedBy { it.verseStart ?: 0 } else page }

    /**
     * Quick notes, study notes, verse anchors, images and prayers created on [day] or commented on that
     * day; on today, every pinned note too. Reflections under an anchor are left out (they show on the
     * anchor's page). An image note whose photo is not on this phone ([hasImage]) is left out too. Oldest first.
     * [notes] and [comments] are the active rows.
     */
    fun notes(
        day: LocalDate, today: LocalDate, notes: List<NoteEntity>, comments: List<NoteCommentEntity>, zone: ZoneId,
        hasImage: (NoteEntity) -> Boolean = { true },
    ): List<NoteEntity> {
        val commentedIds = comments.filter { it.createdAt.atZone(zone).toLocalDate() == day }.mapNotNull { it.noteId }.toSet()
        val ofDay = notes.filter { n ->
            n.noteType in types && (n.createdAt.atZone(zone).toLocalDate() == day || n.id in commentedIds)
        }
        val pinned = if (day == today) notes.filter { it.isPinned == true && ofDay.none { d -> d.id == it.id } } else emptyList()
        return (ofDay + pinned)
            .filterNot { NoteRelations.isHiddenFromFeed(it, notes, zone) }
            .filter { it.noteType != NoteType.Image || hasImage(it) }
            .sortedBy { it.createdAt }
    }
}
