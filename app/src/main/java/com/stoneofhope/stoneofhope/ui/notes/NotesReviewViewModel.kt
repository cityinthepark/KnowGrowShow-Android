package com.stoneofhope.stoneofhope.ui.notes

import com.stoneofhope.stoneofhope.data.sermon.SermonOutline
import com.stoneofhope.stoneofhope.data.notes.MarkedVerse
import com.stoneofhope.stoneofhope.data.local.entity.UserVerseEntity
import com.stoneofhope.stoneofhope.data.local.entity.NoteEntity
import com.stoneofhope.stoneofhope.data.local.entity.IndexedTextEntity
import com.stoneofhope.stoneofhope.data.image.NoteImageStore
import com.stoneofhope.stoneofhope.data.bible.BibleFormatter
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stoneofhope.stoneofhope.data.local.AppDatabase
import com.stoneofhope.stoneofhope.data.model.NoteType
import com.stoneofhope.stoneofhope.data.notes.NoteRelations
import com.stoneofhope.stoneofhope.data.notes.NoteThread
import com.stoneofhope.stoneofhope.data.notes.NoteReview
import com.stoneofhope.stoneofhope.data.notes.ResolvedVerse
import com.stoneofhope.stoneofhope.data.notes.ThreadItem
import com.stoneofhope.stoneofhope.data.notes.VerseDisplay
import com.stoneofhope.stoneofhope.data.notes.VerseMarks
import com.stoneofhope.stoneofhope.data.notes.threadItem
import com.stoneofhope.stoneofhope.data.repository.NoteRepository
import com.stoneofhope.stoneofhope.data.settings.BibleVersionPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One page of the review. */
data class ReviewPage(
    val card: NoteCardUi,
    /** The verse a prayer is linked to (shown as its own card); an anchor's text is the card's body. */
    val verse: ResolvedVerse?,
    /** Reflections (newest first), then comments (oldest first), as iOS lists them. */
    val items: List<ThreadItem>,
    /** Without "Answered" markers (iOS counts them; IOS_ISSUES G8). */
    val count: Int,
    /** Set when the page is an outline section: it draws the section instead of [card]'s body. */
    val section: ReviewSection? = null,
)

/** The verses of one outline section, each with its own reflections and comments under it. */
data class ReviewSection(val reference: String, val title: String, val verses: List<ReviewVerse>)

data class ReviewVerse(val noteId: String, val rows: List<ReviewVerseRow>, val items: List<ThreadItem>)

/** One verse: its number, and its text in each selected version that has it. */
data class ReviewVerseRow(val number: Int, val blocks: List<Pair<String, MarkedVerse>>)

data class NotesReviewState(val pages: List<ReviewPage> = emptyList(), val loaded: Boolean = false)

/** iOS `NotesReviewView` (Today's "Review"): one day's notes as pages. Argument: [ARG_DAY] (epoch day). */
@HiltViewModel
class NotesReviewViewModel @Inject constructor(
    savedState: SavedStateHandle,
    db: AppDatabase,
    private val notes: NoteRepository,
    bibleVersions: BibleVersionPreferences,
    images: NoteImageStore,
) : ViewModel() {

    private val selectedVersions = bibleVersions.selectedVersions()

    private val day: LocalDate = LocalDate.ofEpochDay(checkNotNull(savedState.get<Long>(ARG_DAY)))
    private val zone: ZoneId get() = ZoneId.systemDefault()
    private val versesEnsured = mutableSetOf<String>()

    private val verseData = combine(db.userVerseDao().observeAll(), db.indexedTextDao().observeActiveVerseMarks()) { v, m ->
        v.associateBy { it.id } to VerseMarks.byVerseId(m)
    }

    /** Sections, and a tick for pictures that came down from the cloud since the page opened. */
    private val sectionsAndImages = combine(db.noteDao().observeOutlineSections(), NoteImageStore.changes) { sections, _ -> sections }

    val state: StateFlow<NotesReviewState> = combine(
        db.noteDao().observeActive(),
        db.noteCommentDao().observeActive(),
        combine(db.tagDao().observeActive(), sectionsAndImages, ::Pair),
        db.sermonDao().observeActiveIds(),
        verseData,
    ) { allNotes, comments, (tags, sections), sermonIds, (versesById, marks) ->
        val tagNames = tags.associate { it.id to it.name }
        val commentsByNote = comments.groupBy { it.noteId }
        fun reflectionItems(note: NoteEntity) =
            (if (note.noteType == NoteType.BibleVerse) NoteRelations.reflections(note, allNotes, zone) else emptyList()).map {
                ThreadItem(it.id, it.content, false, it.createdAt, it.starLevel, it.tagIds, it.tagIds.mapNotNull(tagNames::get), isReflection = true)
            }
        fun commentItems(note: NoteEntity) = commentsByNote[note.id].orEmpty().sortedBy { it.createdAt }.map { it.threadItem(tagNames) }
        // Same day folding as the details thread: a paired "Answered" marker shows on its comment.
        fun folded(items: List<ThreadItem>) = items.groupBy { it.createdAt.atZone(zone).toLocalDate() }.values.flatMap(NoteThread::foldAnswered)
        val dayNotes = NoteReview.notes(day, LocalDate.now(zone), allNotes, comments, zone, images::hasImage)
        val pages = NoteReview.pages(dayNotes, sections).map { pageNotes ->
            val note = pageNotes.first()
            val reflections = reflectionItems(note)
            val own = commentItems(note)
            val section = if (note.noteType == NoteType.BibleVerse && note.sermonId != null) SermonOutline.section(note, sections) else null
            ReviewPage(
                card = NoteCards.card(note, allNotes, comments, tagNames, sermonIds.toSet(), versesById, zone, marks, selectedVersions),
                // An anchor's body is the card's (every selected version); a prayer shows its linked verse.
                verse = VerseDisplay.resolve(note, versesById, marks)
                    ?.takeIf { note.noteType == NoteType.Prayer && it.combinedContent.isNotBlank() },
                // A section page shows each verse's comments under it, so there is no thread below.
                items = if (section == null) reflections + folded(own) else emptyList(),
                count = NoteThread.count(reflections + own),
                section = section?.let {
                    ReviewSection(
                        reference = BibleFormatter.display(
                            note.bookOrd!!, note.chapterOrd!!, pageNotes.mapNotNull { n -> n.verseStart }.minOrNull(),
                            pageNotes.mapNotNull { n -> n.verseEnd ?: n.verseStart }.maxOrNull(), note.versionAbbr, showVersion = false,
                        ).orEmpty(),
                        title = it.content,
                        verses = pageNotes.map { n ->
                            ReviewVerse(n.id, verseRows(n, versesById, marks), reflectionItems(n) + folded(commentItems(n)))
                        },
                    )
                },
            )
        }
        NotesReviewState(pages, loaded = true)
    }.onEach { s ->
        // iOS: a verse-linked prayer fills its verse text when its page appears.
        s.pages.map { it.card.note }.filter { it.noteType == NoteType.Prayer && it.verseStart != null && versesEnsured.add(it.id) }
            .forEach { viewModelScope.launch { notes.ensureUserVerses(it.id) } }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NotesReviewState())

    private fun verseRows(
        note: NoteEntity, versesById: Map<String, UserVerseEntity>, marks: Map<String, List<IndexedTextEntity>>,
    ): List<ReviewVerseRow> {
        val blocks = VerseDisplay.versionBlocks(note, selectedVersions, versesById, marks)
        return blocks.flatMap { b -> b.resolved.verses.map { it.first } }.distinct().sorted().map { number ->
            ReviewVerseRow(
                number,
                blocks.mapNotNull { b ->
                    b.resolved.verses.firstOrNull { it.first == number && it.second.isNotBlank() }
                        ?.let { b.versionAbbr to b.resolved.verse(number, it.second) }
                },
            )
        }
    }

    companion object {
        const val ARG_DAY = "day"
    }
}
