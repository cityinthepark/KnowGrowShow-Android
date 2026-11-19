package com.stoneofhope.stoneofhope.data.notes

import com.stoneofhope.stoneofhope.data.bible.BibleLinkBucket
import com.stoneofhope.stoneofhope.data.bible.SwiftText
import com.stoneofhope.stoneofhope.data.local.entity.NoteCommentEntity
import com.stoneofhope.stoneofhope.data.local.entity.NoteEntity
import com.stoneofhope.stoneofhope.data.model.NoteType
import com.stoneofhope.stoneofhope.data.model.NoteVerseAnchor
import com.stoneofhope.stoneofhope.data.model.isChapterNote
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
        a.bookOrd == b.bookOrd && a.chapterOrd == b.chapterOrd && a.verseStart == b.verseStart && a.end() == b.end() &&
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
     * iOS `reflectionActivity`: a verse reflection counts as activity of its anchor on the day it was written,
     * like a comment would — the anchor shows on that day although the reflection itself is not listed.
     */
    fun reflectionActivity(notes: List<NoteEntity>, zone: ZoneId): List<Pair<String, java.time.Instant>> =
        notes.filter { it.isActive && it.isVerseReflection }.mapNotNull { r ->
            parentAnchor(r, notes, zone)?.let { it.id to r.createdAt }
        }

    /** [reflectionActivity] inside [start, end) as comment-like rows, for the screens that count a day's activity through comments. */
    fun reflectionActivityComments(notes: List<NoteEntity>, zone: ZoneId, start: java.time.Instant, end: java.time.Instant): List<NoteCommentEntity> =
        reflectionActivity(notes, zone).filter { it.second >= start && it.second < end }
            .map { (anchorId, at) -> NoteCommentEntity(id = "reflection-$anchorId-$at", noteId = anchorId, createdAt = at) }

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
        NoteFilter.QuickNote -> n.noteType == NoteType.Note && !n.isChapterNote && !n.isVerseAnchoredQuickNote
        NoteFilter.StudyNote -> n.noteType == NoteType.StudyNote
        // "Bible" folds in chapter-anchored quick notes too.
        NoteFilter.Bible -> n.noteType == NoteType.BibleVerse || n.isChapterNote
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

        val topLevel = data.notes.filter { !NoteRelations.isHiddenFromTopLevel(it, data.notes, zone) }
        val commentedThatDay = day?.let { d ->
            data.comments.filter { it.createdAt.atZone(zone).toLocalDate() == d }.mapNotNull { it.noteId }.toSet() +
                NoteRelations.reflectionActivity(data.notes, zone).filter { it.second.atZone(zone).toLocalDate() == d }.map { it.first }
        }
        val rules = NoteFilterRules(data)
        fun typeMatches(n: NoteEntity) = rules.typeMatches(n, filter)
        fun tagMatches(n: NoteEntity) = rules.tagMatches(n, tagName)

        fun dayMatches(n: NoteEntity): Boolean {
            if (filter == NoteFilter.Pinned || filter == NoteFilter.AnsweredPrayer || day == null) return true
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
            NoteListSection(d, notes)
        }
    }
}
