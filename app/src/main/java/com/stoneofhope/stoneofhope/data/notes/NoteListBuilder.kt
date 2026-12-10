package com.stoneofhope.stoneofhope.data.notes

import com.stoneofhope.stoneofhope.data.bible.BibleLinkBucket
import com.stoneofhope.stoneofhope.data.bible.SwiftText
import com.stoneofhope.stoneofhope.data.local.entity.NoteCommentEntity
import com.stoneofhope.stoneofhope.data.local.entity.NoteEntity
import com.stoneofhope.stoneofhope.data.model.NoteType
import com.stoneofhope.stoneofhope.data.model.NoteVerseAnchor
import com.stoneofhope.stoneofhope.data.model.hasScripture
import com.stoneofhope.stoneofhope.data.model.isPlaceholderVerseNote
import com.stoneofhope.stoneofhope.data.model.isVerseAnchoredQuickNote
import com.stoneofhope.stoneofhope.data.model.isVerseReflection
import java.time.LocalDate
import java.time.ZoneId

/**
 * Verse anchors and their reflections (iOS `linkedReflectionNotes`, `parentBibleVerseAnchor`,
 * `shouldHideFromTopLevelList`). A reflection is kept under the `.bibleVerse` anchor of the same verses,
 * version and link bucket (sermon / video), **whichever day the anchor was saved**: the newest anchor that
 * already existed on the reflection's day, else the oldest one that came later. iOS compares `verseEnd`
 * exactly; an unset `verseEnd` reads as `verseStart` here (IOS_ISSUES F3).
 */
object NoteRelations {

    private fun NoteEntity.end() = verseEnd ?: verseStart

    private fun version(v: String?) = SwiftText.trim(v.orEmpty()).uppercase()

    /** Same verses, version and sermon / video bucket — the day is not part of it any more. */
    private fun sameVerse(a: NoteEntity, b: NoteEntity) =
        a.bookOrd == b.bookOrd && a.chapterOrd == b.chapterOrd && a.verseStart == b.verseStart && a.end() == b.end() && a.verseList == b.verseList &&
            version(a.versionAbbr) == version(b.versionAbbr) && BibleLinkBucket.from(a) == BibleLinkBucket.from(b)

    private val NoteEntity.isActive get() = deletedAt == null && !isDeleted

    /** iOS `parentBibleVerseAnchor(for:)`. */
    fun parentAnchor(note: NoteEntity, notes: List<NoteEntity>, zone: ZoneId): NoteEntity? {
        if (!note.isVerseAnchoredQuickNote) return null
        val candidates = notes
            .filter { it.noteType == NoteType.BibleVerse && it.isActive && sameVerse(it, note) }
            .sortedBy { it.createdAt }
        val day = note.createdAt.atZone(zone).toLocalDate()
        return candidates.lastOrNull { it.createdAt.atZone(zone).toLocalDate() <= day } ?: candidates.firstOrNull()
    }

    /** iOS `shouldHideFromTopLevelList`: reflections sit under their anchor, not as list rows. */
    fun isHiddenFromTopLevel(note: NoteEntity, notes: List<NoteEntity>, zone: ZoneId): Boolean =
        note.isVerseAnchoredQuickNote && parentAnchor(note, notes, zone) != null

    /**
     * Left out of the feeds (note list, Moments, review): only a verse note without text that has an anchor.
     * Notes with text are listed as themselves, next to the verse's anchor.
     */
    fun isHiddenFromFeed(note: NoteEntity, notes: List<NoteEntity>, zone: ZoneId): Boolean =
        note.isPlaceholderVerseNote && isHiddenFromTopLevel(note, notes, zone)

    /**
     * What "Bible" shows and counts for one day: every verse anchor, plus each note or prayer with scripture
     * whose verses have no anchor among [notes] (so a note saved together with its anchor counts once).
     */
    fun bibleEntries(notes: List<NoteEntity>): List<NoteEntity> {
        fun verses(n: NoteEntity) = listOf(n.bookOrd, n.chapterOrd, n.verseStart, n.end(), n.verseList)
        val anchored = notes.filter { it.noteType == NoteType.BibleVerse }.mapTo(HashSet(), ::verses)
        return notes.filter { it.noteType == NoteType.BibleVerse || (it.hasScripture && verses(it) !in anchored) }
    }

    /** iOS `linkedReflectionNotes(for:)`: every reflection of the verse on any day, newest first; "·" / "." bodies are not reflections. */
    fun reflections(anchor: NoteEntity, notes: List<NoteEntity>, zone: ZoneId): List<NoteEntity> {
        if (anchor.noteType != NoteType.BibleVerse || anchor.bookOrd == null || anchor.chapterOrd == null || anchor.verseStart == null) {
            return emptyList()
        }
        return notes.filter {
            (it.noteType == NoteType.Note || it.noteType == NoteType.StudyNote) && it.id != anchor.id && it.isActive &&
                sameVerse(it, anchor) && !NoteVerseAnchor.isPlaceholderContent(it.content)
        }.sortedByDescending { it.createdAt }
    }

    /**
     * iOS `isReflectionOnEarlierAnchor`: a verse reflection whose anchor (same verse, version and sermon / video)
     * was saved before [dayStart]. Looking at an old sermon's verse again must not put the sermon on today's list.
     */
    fun isReflectionOnEarlierAnchor(note: NoteEntity, notes: List<NoteEntity>, dayStart: java.time.Instant): Boolean {
        if (!note.isVerseReflection) return false
        return notes.any { it.noteType == NoteType.BibleVerse && it.isActive && it.createdAt < dayStart && sameVerse(it, note) }
    }

    /**
     * iOS `compactTimelineSummary(for:)`: an anchor says "N notes" for its reflections, or, once it has
     * comments of its own, "N comments" counting both; any other note counts its comments (minus "Answered" markers).
     */
    fun summary(note: NoteEntity, notes: List<NoteEntity>, comments: List<NoteCommentEntity>, zone: ZoneId): CompactSummary? =
        when (val s = thread(note, notes, comments, zone)) {
            is CompactSummary.Notes -> s.takeIf { it.count > 0 }
            is CompactSummary.Comments -> s.takeIf { it.count > 0 }
        }

    /** Like [summary], but also reports zero (the redesigned cards say "No comments"). */
    fun thread(note: NoteEntity, notes: List<NoteEntity>, comments: List<NoteCommentEntity>, zone: ZoneId): CompactSummary {
        val own = comments.count { it.noteId == note.id && !it.isAnsweredMarker }
        if (note.noteType != NoteType.BibleVerse) return CompactSummary.Comments(own)
        val reflections = reflections(note, notes, zone).size
        return if (own == 0) CompactSummary.Notes(reflections) else CompactSummary.Comments(own + reflections)
    }
}

/** iOS `CompactTimelineSummary`: the "N notes" / "N comments" caption of a list row. */
sealed interface CompactSummary {
    data class Notes(val count: Int) : CompactSummary
    data class Comments(val count: Int) : CompactSummary
}

/** iOS `NoteFilterUI`, in the type menu's order. */
enum class NoteFilter { All, QuickNote, StudyNote, Prayer, AnsweredPrayer, Pinned, Image, Bible, Sermon, YouTubeVideo, Starred }

/**
 * A day header and its notes, one row each (iOS `DatedNoteListRow` grouped by day). Loose verse notes
 * are not merged by verse: iOS reverted that grouping (`3175662`).
 */
data class NoteListSection(val day: LocalDate, val notes: List<NoteEntity>)

/** Everything the list rules read; active rows only. */
data class NoteListData(
    val notes: List<NoteEntity>,
    val comments: List<NoteCommentEntity>,
    val tagNamesById: Map<String, String>,
    val activeSermonIds: Set<String>,
    val activeVideoIds: Set<String>,
)

/**
 * The type and tag menus' rules, shared by the note list and Moments. iOS runs Moments through
 * `applyMomentsTypeFilter`, whose rules differ slightly (IOS_ISSUES I5); Android uses these for both.
 */
class NoteFilterRules(private val data: NoteListData) {
    private val starredByComment = data.comments.filter { it.starLevel > 0 }.mapNotNull { it.noteId }.toSet()
    private val commentTagNames = data.comments.groupBy { it.noteId }
        .mapValues { (_, cs) -> cs.flatMap { c -> c.tagIds.mapNotNull(data.tagNamesById::get) }.toSet() }

    fun typeMatches(n: NoteEntity, filter: NoteFilter): Boolean = when (filter) {
        NoteFilter.All -> true
        NoteFilter.Starred -> n.starLevel > 0 || n.id in starredByComment
        NoteFilter.Sermon -> n.sermonId != null && n.sermonId in data.activeSermonIds
        NoteFilter.YouTubeVideo -> (!n.youtubeID.isNullOrEmpty() && n.youtubeID in data.activeVideoIds) || n.noteType == NoteType.YouTubeVideo
        NoteFilter.AnsweredPrayer -> n.isAnswered == true
        NoteFilter.Pinned -> n.isPinned == true
        NoteFilter.Prayer -> n.noteType == NoteType.Prayer
        NoteFilter.QuickNote -> n.noteType == NoteType.Note && !n.isPlaceholderVerseNote
        NoteFilter.StudyNote -> n.noteType == NoteType.StudyNote && !n.isPlaceholderVerseNote
        // Candidates only: the lists then keep [NoteRelations.bibleEntries] of each day.
        NoteFilter.Bible -> n.noteType == NoteType.BibleVerse || n.hasScripture
        NoteFilter.Image -> n.noteType == NoteType.Image
    }

    /** The note's own tags or any of its comments' tags. */
    fun tagMatches(n: NoteEntity, tagName: String?): Boolean = tagName == null ||
        n.tagIds.any { data.tagNamesById[it] == tagName } || tagName in commentTagNames[n.id].orEmpty()
}

/** Port of iOS `NoteCreationView.filterDisplayNotes` + `noteListDerived` + `NoteListViewModel.updateDisplayNotes`. */
object NoteListBuilder {

    fun build(
        data: NoteListData,
        filter: NoteFilter,
        tagName: String?,
        day: LocalDate?,
        today: LocalDate,
        zone: ZoneId,
    ): List<NoteListSection> {
        fun localDay(note: NoteEntity) = note.createdAt.atZone(zone).toLocalDate()
        val includesPinnedToday = filter == NoteFilter.All && day == today

        val topLevel = data.notes.filter { !NoteRelations.isHiddenFromFeed(it, data.notes, zone) }
        val commentedThatDay = day?.let { d ->
            data.comments.filter { it.createdAt.atZone(zone).toLocalDate() == d }.mapNotNull { it.noteId }.toSet()
        }
        val rules = NoteFilterRules(data)
        // iOS `f8a7636`: on a day, "Starred" is what the Today tile counts: notes starred that day plus notes
        // with a star comment written that day (a star comment from another day does not count).
        val starredCommentOnDay = if (filter == NoteFilter.Starred && day != null) {
            data.comments.filter { it.starLevel > 0 && it.createdAt.atZone(zone).toLocalDate() == day }
                .mapNotNull { it.noteId }.toSet()
        } else null
        fun typeMatches(n: NoteEntity) =
            if (starredCommentOnDay != null) n.id in starredCommentOnDay || (n.starLevel > 0 && localDay(n) == day)
            else rules.typeMatches(n, filter)
        fun tagMatches(n: NoteEntity) = rules.tagMatches(n, tagName)

        fun dayMatches(n: NoteEntity): Boolean {
            // iOS `f8a7636`: Answered follows the day like the other lists (the tile counts by creation day).
            if (filter == NoteFilter.Pinned || day == null) return true
            if (includesPinnedToday && n.isPinned == true) return true
            return localDay(n) == day || commentedThatDay?.contains(n.id) == true
        }

        fun isSelectedDayActivity(n: NoteEntity) = day != null && (localDay(n) == day || (includesPinnedToday && n.isPinned == true))

        val filtered = topLevel.filter { typeMatches(it) && tagMatches(it) && dayMatches(it) }
            .sortedWith(
                compareByDescending<NoteEntity> { isSelectedDayActivity(it) }
                    .thenByDescending { includesPinnedToday && it.isPinned == true }
                    .thenByDescending { it.createdAt },
            )

        // All + today: a pinned note from an earlier day is listed under today.
        fun groupingDay(n: NoteEntity): LocalDate =
            if (includesPinnedToday && n.isPinned == true && localDay(n) != day) day!! else localDay(n)

        return filtered.groupBy(::groupingDay).toSortedMap(compareByDescending { it }).map { (d, notes) ->
            NoteListSection(d, if (filter == NoteFilter.Bible) NoteRelations.bibleEntries(notes) else notes)
        }
    }
}
