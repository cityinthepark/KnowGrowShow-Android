package com.stoneofhope.stoneofhope.ui.notes

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stoneofhope.stoneofhope.data.bible.BibleVersions
import com.stoneofhope.stoneofhope.data.local.AppDatabase
import com.stoneofhope.stoneofhope.data.local.entity.IndexedTextEntity
import com.stoneofhope.stoneofhope.data.local.entity.NoteCommentEntity
import com.stoneofhope.stoneofhope.data.local.entity.NoteEntity
import com.stoneofhope.stoneofhope.data.local.entity.TagEntity
import com.stoneofhope.stoneofhope.data.local.entity.UserVerseEntity
import com.stoneofhope.stoneofhope.data.model.NoteType
import com.stoneofhope.stoneofhope.data.notes.CompactSummary
import com.stoneofhope.stoneofhope.data.notes.NoteBadge
import com.stoneofhope.stoneofhope.data.notes.NoteBadges
import com.stoneofhope.stoneofhope.data.notes.NoteFilter
import com.stoneofhope.stoneofhope.data.notes.NoteListBuilder
import com.stoneofhope.stoneofhope.data.notes.NoteListData
import com.stoneofhope.stoneofhope.data.notes.NoteRelations
import com.stoneofhope.stoneofhope.data.notes.ResolvedVerse
import com.stoneofhope.stoneofhope.data.notes.ThreadItem
import com.stoneofhope.stoneofhope.data.notes.VerseDisplay
import com.stoneofhope.stoneofhope.data.notes.VerseVersionBlock
import com.stoneofhope.stoneofhope.data.notes.VerseMark
import com.stoneofhope.stoneofhope.data.notes.VerseMarks
import com.stoneofhope.stoneofhope.data.notes.anchoredVerseRef
import com.stoneofhope.stoneofhope.data.notes.bibleVerseRef
import com.stoneofhope.stoneofhope.data.notes.chapterRef
import com.stoneofhope.stoneofhope.data.notes.showsBibleRefInHeaderBadge
import com.stoneofhope.stoneofhope.data.repository.NoteActionRepository
import com.stoneofhope.stoneofhope.data.repository.NoteRepository
import com.stoneofhope.stoneofhope.data.settings.BibleVersionPreferences
import com.stoneofhope.stoneofhope.data.sync.NetworkMonitor
import com.stoneofhope.stoneofhope.ui.bible.BibleRefLanguages
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One note as the redesigned cards draw it. */
data class NoteCardUi(
    val note: NoteEntity,
    val badge: NoteBadge,
    val displayContent: String,
    val showsBody: Boolean,
    /** Reflections under an anchor, comments (without "Answered" markers) otherwise — zero included. */
    val thread: CompactSummary,
    val tagNames: List<String>,
    /** A verse-linked prayer's reference chip; tapping reveals the verse in the card. */
    val prayerRef: String?,
    /** The reference shown at the top of the "⋯" sheet. */
    val verseRef: String?,
    /** Highlights / underlines over [displayContent] when it is an anchor's verse text. */
    val bodyMarks: List<VerseMark> = emptyList(),
    /** An anchor still without its text in some selected version: the row fetches it (iOS `456b7e6`). */
    val missingVerseText: Boolean = false,
    /**
     * The reflections and comments shown straight under the card, oldest first — only the sermon and video
     * pages fill this (iOS draws their rows without the compact "open note details" entry).
     */
    val inline: List<ThreadItem> = emptyList(),
    /** An anchor's text per version, for numbering the verses of a range. */
    val verseBlocks: List<VerseVersionBlock> = emptyList(),
    /** Sermon page, a section's first verse: the title above it, "" for a section not named yet. */
    val sectionHeading: String? = null,
) {
    val isAnchor: Boolean get() = note.noteType == NoteType.BibleVerse
    val threadCount: Int get() = when (val t = thread) { is CompactSummary.Notes -> t.count; is CompactSummary.Comments -> t.count }

    fun actionTarget() = NoteActionTarget(note, displayContent, verseRef, tagNames)
}

sealed interface NoteRowUi {
    val key: String

    data class Single(val card: NoteCardUi) : NoteRowUi {
        override val key get() = card.note.id
    }
}

/** A day of the list, or the "📌 PINNED" block on top of today's "All" list (design L §2.1). */
data class NoteSectionUi(val day: LocalDate, val rows: List<NoteRowUi>, val pinned: Boolean = false) {
    fun notes(): List<String> = rows.mapNotNull { (it as? NoteRowUi.Single)?.card?.note?.id }
}

data class NoteListState(
    val filter: NoteFilter,
    val tag: String?,
    /** Tag menu entries (iOS `getAllTagNames()`, oldest first). */
    val tagNames: List<String> = emptyList(),
    val allTags: List<TagEntity> = emptyList(),
    val sections: List<NoteSectionUi> = emptyList(),
    /** Notes in the current results, for the header ("6 notes"). */
    val total: Int = 0,
    val loaded: Boolean = false,
    /**
     * What swiping in note details walks through (iOS `swipeSequenceIDs`): the "All" list of the shown day,
     * whichever type or tag the list is filtered to now, in the list's own order.
     */
    val swipeIds: List<String> = emptyList(),
) {
    /** The card behind the "⋯" sheet. */
    fun actionTarget(noteId: String): NoteActionTarget? = sections.asSequence()
        .flatMap { it.rows }
        .mapNotNull { (it as? NoteRowUi.Single)?.card }
        .firstOrNull { it.note.id == noteId }?.actionTarget()
}

/** Builds the card for any note (list rows, verse-group headers, the details screen). */
internal object NoteCards {
    fun card(
        note: NoteEntity,
        notes: List<NoteEntity>,
        comments: List<NoteCommentEntity>,
        tagNamesById: Map<String, String>,
        activeSermonIds: Set<String>,
        verses: Map<String, UserVerseEntity>,
        zone: ZoneId,
        marksByVerseId: Map<String, List<IndexedTextEntity>> = emptyMap(),
        selectedVersions: List<String>,
    ): NoteCardUi {
        // An anchor's body is its verse text in every selected version, with the Web's marks.
        val body = VerseDisplay.markedBody(note, selectedVersions, verses, marksByVerseId)
        val content = body?.text ?: note.content
        val bodyMarks = body?.marks.orEmpty()
        val prayerRef = if (note.noteType == NoteType.Prayer && !note.showsBibleRefInHeaderBadge) {
            (note.bibleVerseRef ?: note.chapterRef)?.takeIf { it.isNotEmpty() }
        } else null
        return NoteCardUi(
            note = note,
            badge = NoteBadges.badge(note, hasLinkedSermon = note.sermonId != null && note.sermonId in activeSermonIds),
            displayContent = content,
            showsBody = VerseDisplay.showsBody(note, content),
            missingVerseText = VerseDisplay.isMissingVerseText(note, selectedVersions, verses),
            thread = NoteRelations.thread(note, notes, comments, zone),
            tagNames = note.tagIds.mapNotNull(tagNamesById::get),
            prayerRef = prayerRef,
            verseRef = (note.bibleVerseRef ?: note.anchoredVerseRef)?.takeIf { it.isNotEmpty() },
            bodyMarks = bodyMarks,
            verseBlocks = VerseDisplay.versionBlocks(note, selectedVersions, verses, marksByVerseId),
        )
    }
}

/**
 * iOS `NoteCreationView`: the notes of one day (or every day) filtered by type and tag, opened from a
 * Today tile. Arguments: [ARG_FILTER] (a [NoteFilter] ordinal) and [ARG_DAY] (epoch day or [NO_DAY]).
 */
@HiltViewModel
class NoteListViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val db: AppDatabase,
    private val notes: NoteRepository,
    private val actions: NoteActionRepository,
    bibleVersions: BibleVersionPreferences,
    private val clock: Clock,
    network: NetworkMonitor,
) : ViewModel() {

    private val zone: ZoneId get() = ZoneId.systemDefault()

    /** Rows missing verse text fetch it again when this turns true (iOS `NoteCellView.task(id: isOnline)`). */
    val isOnline: StateFlow<Boolean> = network.isOnline

    val day: LocalDate? = savedState.get<Long>(ARG_DAY)?.takeIf { it != NO_DAY }?.let(LocalDate::ofEpochDay)

    val today: LocalDate get() = clock.instant().atZone(zone).toLocalDate()

    val isToday: Boolean get() = day == today

    private val filter = MutableStateFlow(NoteFilter.entries[savedState.get<Int>(ARG_FILTER) ?: 0])
    private val tag = MutableStateFlow<String?>(null)

    private val selectedVersions = bibleVersions.selectedVersions()

    /** iOS `getSelectedVersionsDisplayString()`, shown next to each day header. */
    val versionsLabel: String = selectedVersions.joinToString(", ") { BibleVersions.toDisplay(it) }

    val bibleRefLanguages = BibleRefLanguages(
        matching = BibleVersions.bookMatchingLanguages(selectedVersions),
        display = BibleVersions.primaryBookDisplayLanguage(selectedVersions),
        secondary = BibleVersions.secondaryBookDisplayLanguage(selectedVersions),
    )

    private class Source(val data: NoteListData, val tagsByCreation: List<TagEntity>)

    private val source = combine(
        db.noteDao().observeActive(),
        db.noteCommentDao().observeActive(),
        db.tagDao().observeActiveByCreation(),
        db.sermonDao().observeActiveIds(),
        db.youTubeVideoDao().observeActiveIds(),
    ) { n, c, t, s, v -> Source(NoteListData(n, c, t.associate { it.id to it.name }, s.toSet(), v.toSet()), t) }

    val state: StateFlow<NoteListState> = combine(
        source, db.userVerseDao().observeAll(), db.indexedTextDao().observeActiveVerseMarks(), filter, tag,
    ) { src, verses, markRows, f, tg ->
        val versesById = verses.associateBy { it.id }
        val marks = VerseMarks.byVerseId(markRows)
        val d = src.data
        fun card(n: NoteEntity) = NoteCards.card(n, d.notes, d.comments, d.tagNamesById, d.activeSermonIds, versesById, zone, marks, selectedVersions)
        var sections = NoteListBuilder.build(d, f, tg, day, today, zone).map { section ->
            NoteSectionUi(section.day, section.notes.map { NoteRowUi.Single(card(it)) })
        }
        val swipeIds = if (f == NoteFilter.All && tg == null) {
            sections.flatMap { s -> s.notes() }
        } else {
            NoteListBuilder.build(d, NoteFilter.All, null, day, today, zone).flatMap { s -> s.notes.map { it.id } }
        }
        // "All" on today: pinned notes get their own block on top (the rules already put them first in today).
        if (f == NoteFilter.All && day == today) {
            val pinnedRows = sections.flatMap { s -> s.rows.filter { it is NoteRowUi.Single && it.card.note.isPinned == true } }
            if (pinnedRows.isNotEmpty()) {
                sections = listOf(NoteSectionUi(today, pinnedRows, pinned = true)) +
                    sections.map { s -> s.copy(rows = s.rows - pinnedRows.toSet()) }.filter { it.rows.isNotEmpty() }
            }
        }
        val total = sections.sumOf { it.rows.size }
        NoteListState(f, tg, src.tagsByCreation.map { it.name }, src.tagsByCreation, sections, total, loaded = true, swipeIds = swipeIds)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NoteListState(filter.value, null))

    private val _collapsed = MutableStateFlow<Set<String>>(emptySet())
    private val _prayerVerses = MutableStateFlow<Map<String, List<VerseVersionBlock>>>(emptyMap())

    /** Prayers whose verse the user folded away; a prayer's verse is open inside its card by default (design L2). Kept while this page lives. */
    val collapsed: StateFlow<Set<String>> = _collapsed.asStateFlow()
    val prayerVerses: StateFlow<Map<String, List<VerseVersionBlock>>> = _prayerVerses.asStateFlow()

    fun setFilter(value: NoteFilter) { filter.value = value }

    fun setTag(value: String?) { tag.value = value }

    fun onAction(note: NoteEntity, action: NoteAction) {
        viewModelScope.launch { NoteActionDispatcher.dispatch(actions, note, action, zone = zone) }
    }

    /** The list's "New note" (today only), then back to "All" like iOS. */
    fun saveNote(content: String, bibleRefText: String?) {
        viewModelScope.launch {
            notes.saveNoteFromContent(content, bibleRefText, zone = zone)
            filter.value = NoteFilter.All
        }
    }

    /** iOS `backfillMissingVerseText`: fill an anchor's missing versions (no-op when nothing can be fetched). */
    fun backfillVerse(noteId: String) {
        viewModelScope.launch { notes.ensureUserVerses(noteId) }
    }

    /** "New prayer" while the Prayer filter is on. */
    fun savePrayer(content: String, tagName: String?, bibleRefText: String?) {
        viewModelScope.launch { notes.savePrayerNote(content, tagName, bibleRefText) }
    }

    /** Fold / unfold a prayer's verse (iOS `PrayerVerseRevealButton`, shown in place here). */
    fun togglePrayerVerse(note: NoteEntity) {
        _collapsed.update { if (note.id in it) it - note.id else it + note.id }
    }

    /** Fetches and resolves a prayer's verse text once, as its card comes into view (the verse is shown open). */
    fun loadPrayerVerse(note: NoteEntity) {
        if (note.id in _prayerVerses.value) return
        viewModelScope.launch {
            notes.ensureUserVerses(note.id)
            // Only the version the prayer was saved with: a later change of the selected versions must not
            // rewrite what an old prayer shows (its anchor-style "every selected version" is for anchors).
            val ids = VerseDisplay.userVerseIds(note)
            val verses = ids.mapNotNull { db.userVerseDao().getById(it) }.associateBy { it.id }
            val resolved = VerseDisplay.resolve(note, verses, VerseMarks.byVerseId(db.indexedTextDao().activeForVerses(ids)))
            val blocks = listOfNotNull(resolved?.let { VerseVersionBlock(it.versionAbbr, it) })
            _prayerVerses.update { it + (note.id to blocks) }
        }
    }

    companion object {
        const val ARG_FILTER = "filter"
        const val ARG_DAY = "day"
        const val NO_DAY = Long.MIN_VALUE
    }
}

/** Shared by list and details: one [NoteAction] → [NoteActionRepository]. */
internal object NoteActionDispatcher {
    suspend fun dispatch(actions: NoteActionRepository, note: NoteEntity, action: NoteAction, zone: ZoneId) {
        when (action) {
            NoteAction.TogglePinned -> actions.setPinned(note.id, note.isPinned != true, zone)
            NoteAction.ToggleAnswered -> actions.setAnswered(note.id, note.isAnswered != true, zone = zone)
            is NoteAction.Star -> actions.setStarLevel(note.id, action.level)
            is NoteAction.AddTag -> actions.addTag(note.id, action.name)
            is NoteAction.RemoveTag -> actions.removeTag(note.id, action.tagId)
            is NoteAction.Edit -> actions.updateContent(note.id, action.text)
            NoteAction.Delete -> actions.delete(note.id)
            is NoteAction.SaveRecognizedText -> actions.saveRecognizedText(note, action.text)
            is NoteAction.Comment ->
                if (action.answered) actions.addAnsweredComment(note.id, action.text.ifEmpty { null })
                else actions.addComment(note.id, action.text, zone)
        }
    }

    /**
     * A thread entry's actions (design C4). A reflection is a note, so it takes the note actions; a
     * comment takes iOS `TimelineCommentLine`'s edit / star / tags / delete.
     */
    suspend fun dispatchThread(actions: NoteActionRepository, db: AppDatabase, item: ThreadItem, action: NoteAction, zone: ZoneId) {
        if (item.isReflection) {
            db.noteDao().getById(item.id)?.let { dispatch(actions, it, action, zone = zone) }
            return
        }
        when (action) {
            is NoteAction.Edit -> actions.updateCommentContent(item.id, action.text)
            is NoteAction.Star -> actions.setCommentStarLevel(item.id, action.level)
            is NoteAction.AddTag -> actions.addCommentTag(item.id, action.name)
            is NoteAction.RemoveTag -> actions.removeCommentTag(item.id, action.tagId)
            NoteAction.Delete -> actions.deleteComment(item.id)
            else -> Unit
        }
    }
}
