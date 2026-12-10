package com.stoneofhope.stoneofhope.data.repository

import androidx.room.withTransaction
import com.stoneofhope.stoneofhope.data.bible.BibleAnchor
import com.stoneofhope.stoneofhope.data.bible.BibleAnchorKey
import com.stoneofhope.stoneofhope.data.bible.BibleBookMatcher
import com.stoneofhope.stoneofhope.data.bible.BibleBooks
import com.stoneofhope.stoneofhope.data.bible.BibleFormatter
import com.stoneofhope.stoneofhope.data.bible.BibleLanguage
import com.stoneofhope.stoneofhope.data.bible.BibleLinkBucket
import com.stoneofhope.stoneofhope.data.bible.BibleRefConfig
import com.stoneofhope.stoneofhope.data.bible.BibleReferenceParser
import com.stoneofhope.stoneofhope.data.bible.BibleReferenceValidator
import com.stoneofhope.stoneofhope.data.bible.BibleVersions
import com.stoneofhope.stoneofhope.data.bible.BookChapter
import com.stoneofhope.stoneofhope.data.bible.ResolvedBibleRef
import com.stoneofhope.stoneofhope.data.bible.VerseList
import com.stoneofhope.stoneofhope.data.bible.SwiftText
import com.stoneofhope.stoneofhope.data.bible.VerseShortcutDetector
import com.stoneofhope.stoneofhope.data.bible.text.BibleVerseReader
import com.stoneofhope.stoneofhope.data.image.ImageNotes
import com.stoneofhope.stoneofhope.data.image.SavedImage
import com.stoneofhope.stoneofhope.data.local.AppDatabase
import com.stoneofhope.stoneofhope.data.local.entity.NoteEntity
import com.stoneofhope.stoneofhope.data.local.entity.TagEntity
import com.stoneofhope.stoneofhope.data.model.NoteType
import com.stoneofhope.stoneofhope.data.model.NoteVerseAnchor
import com.stoneofhope.stoneofhope.data.model.ObjectIds
import com.stoneofhope.stoneofhope.data.sermon.SermonOutline
import com.stoneofhope.stoneofhope.data.settings.BibleVersionPreferences
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** iOS `VerseReferenceSaveResult`. */
/**
 * [textMissing]: no version had the verse text when it was saved (iOS posts `verseTextUnavailable`).
 * The note is saved anyway; list rows fetch the text later (`VerseDisplay.isMissingVerseText`).
 */
data class VerseReferenceSaveResult(
    val anchor: NoteEntity,
    val reflection: NoteEntity?,
    val didCreateAnchor: Boolean,
    val textMissing: Boolean = false,
    /** Every anchor was already there, so nothing new shows up. */
    val alreadyThere: Boolean = false,
)

/** What a note sheet save produced. */
sealed interface NoteInputSaveResult {
    data class Plain(val note: NoteEntity) : NoteInputSaveResult
    data class Verse(val result: VerseReferenceSaveResult) : NoteInputSaveResult
}

/**
 * Note reads/writes for screens: the Android side of iOS `NotesManager`. Every local write marks rows
 * `needsSync` (contract §2.1). The Bible-reference rules follow iOS code
 * (`NOTE_INPUT_BIBLE_REFERENCE_DETECTION.md` §3, §5; `USER_VERSE_CONTRACT.md` §4–§7).
 */
@Singleton
class NoteRepository @Inject constructor(
    private val db: AppDatabase,
    private val clock: Clock,
    private val userVerses: UserVerseManager,
    private val verseReader: BibleVerseReader,
    private val bibleVersions: BibleVersionPreferences,
) {
    private val noteDao get() = db.noteDao()

    fun observeActive(): Flow<List<NoteEntity>> = noteDao.observeActive()

    /** iOS `getAllTagNames()`: active tags, oldest first. */
    fun observeTagNames(): Flow<List<String>> = db.tagDao().observeActiveByCreation().map { tags -> tags.map { it.name } }

    /** The selected versions, read once per save (iOS reads `UserDefaults` at each step). */
    private class Versions(val selected: List<String>) {
        val primary: String = BibleVersions.primary(selected)
        val languages: List<BibleLanguage> = BibleVersions.bookMatchingLanguages(selected)
    }

    private fun versions() = Versions(bibleVersions.selectedVersions())

    /** iOS `addImageNote(originalURL:thumbnailURL:to:)`: a photo as a note of its own in a sermon or a video. */
    suspend fun addImageNote(saved: SavedImage, sermonId: String? = null, youtubeID: String? = null): NoteEntity {
        val note = ImageNotes.note(ObjectIds.newId(), saved, clock.instant(), sermonId, youtubeID)
        noteDao.upsert(note)
        return note
    }

    // MARK: - Note sheet (iOS saveNoteFromContent(_:bibleRefText:) → saveSeparatedNoteInput)

    /**
     * Today / note sheet save, with no sermon or video context; [anchorChapter] is the chapter page's
     * chapter (iOS `addNote(_:to:bibleRefText:separatedReference: true)`), null on Today:
     * 1. A "Book c:v[-v]" typed at the start of the body wins over the reference field: verse anchor
     *    plus the rest of the body as its own reflection note.
     * 2. "vN" in the body becomes verse N of the chapter the field names (verse-less), or of
     *    [anchorChapter] when the field is empty.
     * 3. A field that reaches verse level saves anchor + reflection; a chapter-only field is dropped.
     * 4. Otherwise a plain note — on a chapter page anchored to the field's chapter, else to
     *    [anchorChapter] (iOS always uses [anchorChapter]: IOS_ISSUES H5).
     *
     * On a sermon / video page every row written carries [sermonId] or [youtubeID] (iOS
     * `saveSeparatedNoteInput(linkToSermon:linkToVideo:)`). With [anchorPlainNote] false the plain note
     * stays off the chapter and [anchorChapter] only resolves "vN" (iOS `addNote(_:to:)` without the
     * reference field).
     */
    suspend fun saveNoteFromContent(
        content: String,
        bibleRefText: String?,
        tagName: String? = null,
        noteType: NoteType? = null,
        anchorChapter: BookChapter? = null,
        zone: ZoneId = ZoneId.systemDefault(),
        sermonId: String? = null,
        youtubeID: String? = null,
        anchorPlainNote: Boolean = true,
    ): NoteInputSaveResult? {
        val v = versions()
        var trimmedContent = SwiftText.trim(content)
        var trimmedRef = bibleRefText?.let(SwiftText::trim).orEmpty()

        detectExplicitVerseReference(trimmedContent, v)?.let { det ->
            val result = saveVerseReference(
                det.bookOrd, det.chapter, det.start, det.end, v.primary, det.userVerseContents, verses = det.verses,
                reflectionText = det.suffix, tagName = tagName, sermonId = sermonId, youtubeID = youtubeID, zone = zone,
            )
            return result?.let(NoteInputSaveResult::Verse)
        }

        val shortcut = VerseShortcutDetector.detect(trimmedContent)
        val base = shortcut?.let { chapterBase(trimmedRef, v, anchorChapter) }
        if (shortcut != null && base != null) {
            val verses = if (shortcut.start == shortcut.end) "${shortcut.start}" else "${shortcut.start}-${shortcut.end}"
            val ref = "${BibleBooks.name(base.bookOrd)} ${base.chapterOrd}:$verses"
            // iOS rewrites even when "v99" is past the chapter's end; the reference is then dropped
            // and "v99" is lost from the saved text. Android only rewrites a reference that will save.
            if (BibleReferenceValidator.validate(ref, BibleRefConfig.FlashCard, v.languages).resolved?.verseStart != null) {
                trimmedRef = ref
                trimmedContent = shortcut.remainder.orEmpty()
            }
        }

        if (trimmedRef.isNotEmpty()) {
            saveVerseFromReferenceField(trimmedRef, trimmedContent.ifEmpty { null }, tagName, v, zone, sermonId, youtubeID)?.let {
                return NoteInputSaveResult.Verse(it)
            }
            // Not verse level: keep the note, drop the reference.
        }

        if (trimmedContent.isEmpty()) return null
        val chapter = anchorChapter?.takeIf { anchorPlainNote }?.let { fieldChapter(trimmedRef, v) ?: it }
        val now = clock.instant()
        return db.withTransaction {
            var note = NoteEntity(
                id = ObjectIds.newId(), noteType = noteType ?: NoteType.Note, content = trimmedContent,
                createdAt = now, updatedAt = now, needsSync = true,
            ).withVerseLink(sermonId, youtubeID?.let(SwiftText::trim)?.ifEmpty { null })
            if (chapter != null) {
                // iOS: no verse resolved, so the note sits on the chapter (`getChapterNotes`), `refKey` = "CH:b:c".
                note = withAnchorMetadata(
                    note.copy(
                        bookOrd = chapter.bookOrd, chapterOrd = chapter.chapterOrd,
                        refKey = BibleAnchorKey.chapterKey(chapter.bookOrd, chapter.chapterOrd),
                    ),
                )
            }
            withTag(note, tagName).also { noteDao.upsert(it) }
        }.let(NoteInputSaveResult::Plain)
    }

    /**
     * Captured text (photo OCR, video transcript) is saved as it is, as one note of its own: a verse reference
     * inside it never makes a verse note or a reflection under one (iOS `saveCapturedTextNote`).
     */
    suspend fun saveCapturedTextNote(text: String, sermonId: String? = null, youtubeID: String? = null, createdAt: Instant? = null) {
        val content = SwiftText.trim(text)
        if (content.isEmpty()) return
        val now = clock.instant()
        noteDao.upsert(
            NoteEntity(
                id = ObjectIds.newId(), noteType = NoteType.Note, content = content,
                createdAt = createdAt ?: now, updatedAt = now, needsSync = true,
            ).withVerseLink(sermonId, youtubeID?.let(SwiftText::trim)?.ifEmpty { null }),
        )
    }

    /**
     * A reflection written on a chapter page's verse. iOS offers this only once the verse has an anchor
     * and then hangs it on today's anchor in that anchor's version (`addVerseReflection`, G5); here it
     * goes to today's anchor in the primary version, exactly like typing the verse on Today.
     */
    suspend fun saveVerseReflection(
        bookOrd: Int, chapterOrd: Int, verseStart: Int, verseEnd: Int, text: String, zone: ZoneId = ZoneId.systemDefault(),
        verses: List<Int>? = null,
    ): VerseReferenceSaveResult? {
        if (SwiftText.trim(text).isEmpty()) return null
        val body = writingOutVerses(SwiftText.trim(text))
        val v = versions()
        val merged = mergedVerseContent(v.selected, bookOrd, chapterOrd, verseStart..verseEnd, verses)
        val contents = if (merged.isEmpty()) emptyMap() else resolvedUserVerseContents(v.selected, bookOrd, chapterOrd, verseStart, verseEnd, verses = verses)
        return saveVerseReference(bookOrd, chapterOrd, verseStart, verseEnd, v.primary, contents, reflectionText = body, zone = zone, verses = verses)
    }

    private class VerseDetection(
        val bookOrd: Int, val chapter: Int, val start: Int, val end: Int,
        val suffix: String?, val userVerseContents: Map<String, Map<Int, String>>,
        /** Non-contiguous verses ("Ps37:1,7-8"); [start]/[end] are then the first run. */
        val verses: List<Int>? = null,
        /** "3:16 For God … [KJV]" for each selected version. */
        val mergedText: String,
    )

    /**
     * iOS `detectExplicitBibleVerseReference`. Android also accepts the full-width "：" "－" a Chinese
     * keyboard types (iOS only normalises those in the reference field). The replacements are one
     * character each, so match positions still index the original text the reflection is cut from.
     */
    private suspend fun detectExplicitVerseReference(content: String, v: Versions): VerseDetection? {
        val trimmed = SwiftText.trim(content)
        val normalized = BibleReferenceValidator.normalizePunctuation(trimmed)
        val parsed = BibleReferenceParser.parseFlexible(normalized, v.languages) ?: return null
        val start = parsed.startVerse ?: return null
        val match = BibleReferenceParser.chapterVersePattern.find(normalized) ?: return null

        // The text before the numbers must itself be the same book (rules out "…text 3:16 John").
        val prefix = SwiftText.trimWhitespaceAndPunctuation(normalized.substring(0, match.range.first))
        if (BibleBookMatcher.bookOrd(prefix, v.languages) != parsed.bookOrd) return null

        val end = parsed.endVerse ?: start
        val verses = parsed.verses
        val withinCanon = if (verses != null) {
            BibleReferenceParser.isWithinCanon(parsed.bookOrd, parsed.chapter, verses)
        } else {
            BibleReferenceParser.isWithinCanon(parsed.bookOrd, parsed.chapter, start, end)
        }
        if (!withinCanon) return null

        val merged = mergedVerseContent(v.selected, parsed.bookOrd, parsed.chapter, start..end, verses)
        val suffix = SwiftText.trim(trimmed.substring(match.range.last + 1))
        val contents = if (merged.isEmpty()) emptyMap() else resolvedUserVerseContents(v.selected, parsed.bookOrd, parsed.chapter, start, end, verses = verses)
        return VerseDetection(parsed.bookOrd, parsed.chapter, start, end, suffix.ifEmpty { null }, contents, verses, merged)
    }

    // MARK: - Verses written into comments (iOS writingOutVerses)

    /**
     * [text] with the verse written under each line that starts with a reference ("ps 62:2"), read the same
     * way a typed note is. Lines of [old] are left alone, so an edit never adds a verse twice. A line whose
     * text cannot be fetched stays as typed.
     */
    suspend fun writingOutVerses(text: String, old: String = ""): String {
        val v = versions()
        val kept = old.split("\n").toSet()
        return text.split("\n").flatMap { line ->
            val found = if (line in kept) null else detectExplicitVerseReference(line, v)
            if (found == null || found.userVerseContents.isEmpty()) return@flatMap listOf(line)
            // The fetched text already starts "91:1 …"; only the book's name goes in front.
            val bookAndChapter = BibleFormatter.display(found.bookOrd, found.chapter, null, null, v.primary, showVersion = false).orEmpty()
            listOfNotNull(bookAndChapter.dropLast(found.chapter.toString().length) + found.mergedText, found.suffix)
        }.joinToString("\n")
    }

    /** [writingOutVerses] for a saved comment; one edited again while the verse was being fetched is left alone. */
    suspend fun writeOutVerses(commentId: String, old: String = "") {
        val typed = db.noteCommentDao().getById(commentId)?.content ?: return
        val written = writingOutVerses(typed, old)
        if (written == typed) return
        db.withTransaction {
            val comment = db.noteCommentDao().getById(commentId)?.takeIf { it.content == typed } ?: return@withTransaction
            db.noteCommentDao().upsert(comment.copy(content = written, needsSync = true))
            comment.noteId?.let { noteDao.getById(it) }?.let { noteDao.upsert(it.copy(needsSync = true, updatedAt = clock.instant())) }
        }
    }

    // MARK: - Outline sections

    private suspend fun outlineSections(sermonId: String): List<NoteEntity> =
        noteDao.activeForSermon(sermonId).filter { it.noteType == NoteType.OutlineSection }

    /** Renames the section a sermon's verse note belongs to; "" leaves it unnamed. */
    suspend fun setSectionTitle(noteId: String, title: String) {
        db.withTransaction {
            val note = noteDao.getById(noteId)?.takeIf { it.noteType == NoteType.BibleVerse } ?: return@withTransaction
            val section = SermonOutline.section(note, outlineSections(note.sermonId ?: return@withTransaction)) ?: return@withTransaction
            noteDao.upsert(section.copy(content = SwiftText.trim(title), needsSync = true, updatedAt = clock.instant()))
        }
    }

    /**
     * iOS `chapterBase(forRefText:anchorChapter:)`: the field's chapter when it names one with no verse;
     * [anchorChapter] when the field is empty.
     */
    private fun chapterBase(ref: String, v: Versions, anchorChapter: BookChapter?): BookChapter? =
        if (ref.isEmpty()) anchorChapter else fieldChapter(ref, v)

    /** The chapter a reference field names when it stops at chapter level. */
    private fun fieldChapter(ref: String, v: Versions): BookChapter? {
        if (ref.isEmpty()) return null
        val resolved = BibleReferenceValidator.validate(ref, BibleRefConfig.ChapterAnchored, v.languages).resolved ?: return null
        return if (resolved.verseStart == null) BookChapter(resolved.bookOrd, resolved.chapter) else null
    }

    /** iOS `saveBibleVerseFromSeparatedInput`: null (nothing written) unless the field reaches a verse. */
    private suspend fun saveVerseFromReferenceField(
        refText: String, commentText: String?, tagName: String?, v: Versions, zone: ZoneId,
        sermonId: String? = null, youtubeID: String? = null,
    ): VerseReferenceSaveResult? {
        val resolved = BibleReferenceValidator.validate(refText, BibleRefConfig.FlashCard, v.languages).resolved ?: return null
        val start = resolved.verseStart ?: return null
        val end = resolved.verseEnd ?: start
        val merged = mergedVerseContent(v.selected, resolved.bookOrd, resolved.chapter, start..end, resolved.verses)
        val contents = if (merged.isEmpty()) {
            emptyMap()
        } else {
            resolvedUserVerseContents(v.selected, resolved.bookOrd, resolved.chapter, start, end, verses = resolved.verses)
        }
        return saveVerseReference(
            resolved.bookOrd, resolved.chapter, start, end, v.primary, contents, verses = resolved.verses,
            reflectionText = commentText, tagName = tagName, sermonId = sermonId, youtubeID = youtubeID, zone = zone,
        )
    }

    // MARK: - Prayer (iOS savePrayerNote + applyBibleAnchor + ensureUserVerses)

    /**
     * The prayer text is saved verbatim (the body is never scanned for references). A reference that
     * reaches verse level is stored as metadata on the prayer; anything less is silently dropped.
     */
    suspend fun savePrayerNote(content: String, tagName: String?, bibleRefText: String?): NoteEntity? {
        val v = versions()
        val ref = bibleRefText?.let(SwiftText::trim)?.takeIf { it.isNotEmpty() }
            ?.let { BibleReferenceValidator.validate(it, BibleRefConfig.FlashCard, v.languages).resolved }
        return savePrayer(content, tagName, ref, v)
    }

    /**
     * A prayer written on a chapter page's verse. iOS formats the verse as text and parses it again
     * (`savePrayerNote(_:bibleRefText:)`); the verse is known here, so it is stored directly.
     */
    suspend fun savePrayerOnVerses(
        content: String, bookOrd: Int, chapterOrd: Int, verseStart: Int, verseEnd: Int, verses: List<Int>? = null,
    ): NoteEntity? =
        savePrayer(content, tagName = null, ResolvedBibleRef(bookOrd, chapterOrd, verseStart, verseEnd, verses = verses), versions())

    private suspend fun savePrayer(content: String, tagName: String?, ref: ResolvedBibleRef?, v: Versions): NoteEntity? {
        val text = SwiftText.trim(content)
        if (text.isEmpty()) return null
        val now = clock.instant()
        var note = NoteEntity(
            id = ObjectIds.newId(), noteType = NoteType.Prayer, content = text,
            createdAt = now, updatedAt = now, needsSync = true,
        )
        val start = ref?.verseStart
        if (ref != null && start != null) {
            note = note.copy(
                bookOrd = ref.bookOrd, chapterOrd = ref.chapter, verseStart = start, verseEnd = ref.verseEnd ?: start, verses = ref.verses,
                refKey = ref.refKey, versionAbbr = v.primary,
            )
        }
        note = withAnchorMetadata(note)
        val saved = db.withTransaction { withTag(note, tagName).also { noteDao.upsert(it) } }
        ensureUserVerses(saved.id)
        return noteDao.getById(saved.id)
    }

    /**
     * iOS `ensureUserVerses(for:)`: `userVerses` rows for a note's verse-level anchor in every selected
     * version plus the note's own. Existing non-blank rows win.
     */
    suspend fun ensureUserVerses(noteId: String) {
        var note = noteDao.getById(noteId) ?: return
        val bookOrd = note.bookOrd ?: return
        val chapterOrd = note.chapterOrd ?: return
        val start = note.verseStart ?: return
        val end = note.verseEnd ?: start
        val v = versions()
        if (note.versionAbbr?.let(SwiftText::trim).isNullOrEmpty()) {
            note = note.copy(versionAbbr = v.primary, needsSync = true, updatedAt = clock.instant())
            noteDao.upsert(note)
        }
        val noteVersion = note.versionAbbr?.let(SwiftText::trim).orEmpty()
        val contents = resolvedUserVerseContents(
            v.selected, bookOrd, chapterOrd, start, end, extraVersions = listOfNotNull(noteVersion.ifEmpty { null }), verses = note.verses,
        )
        val now = clock.instant()
        db.withTransaction { persistUserVerses(bookOrd, chapterOrd, start, end, contents, now, note.verses) }
    }

    // MARK: - Unified verse write (iOS saveVerseReference)

    /**
     * Ensures `userVerses`, then a `.bibleVerse` anchor de-duplicated by (ords, version, link bucket,
     * local calendar day) — reusing a soft-deleted one if there is one — then a new `.note` reflection
     * when [reflectionText] is not blank. Reflections are never de-duplicated and carry no tags.
     * Like iOS, anchors and reflections still get `refKey` and `chapterKey`.
     * In a sermon, a reference it already has is not added again on another day, and a range inside an
     * outline section is one anchor per verse.
     */
    suspend fun saveVerseReference(
        bookOrd: Int,
        chapterOrd: Int,
        verseStart: Int,
        verseEnd: Int,
        versionAbbr: String?,
        userVerseContents: Map<String, Map<Int, String>>,
        reflectionText: String? = null,
        tagName: String? = null,
        sermonId: String? = null,
        youtubeID: String? = null,
        zone: ZoneId = ZoneId.systemDefault(),
        now: Instant = clock.instant(),
        /** Several non-contiguous verses of the chapter (`[1, 7, 8]`); [verseStart]/[verseEnd] are then the first run. */
        verses: List<Int>? = null,
    ): VerseReferenceSaveResult? {
        // Only a list with a gap is stored; one contiguous passage is identical to today's data.
        val verseList = verses?.let(VerseList::normalize)?.takeIf(VerseList::isMultiRun)
        val verseStart = verseList?.let { VerseList.legacyStartEnd(it).first } ?: verseStart
        val verseEnd = verseList?.let { VerseList.legacyStartEnd(it).second } ?: verseEnd
        val resolvedYoutubeID = youtubeID?.let(SwiftText::trim)?.ifEmpty { null }
        val bucket = BibleLinkBucket.from(sermonId, resolvedYoutubeID)
        val refKey = BibleAnchorKey.verseRefKey(bookOrd, chapterOrd, verseStart, verseEnd)
        val reflectionBody = reflectionText?.let(SwiftText::trim)?.ifEmpty { null }
        val inLiveSermon = sermonId != null && db.sermonDao().getById(sermonId)?.let { it.deletedAt == null } == true
        if (inLiveSermon && verseList == null && verseEnd > verseStart &&
            outlineSections(sermonId!!).any { SermonOutline.covers(it, bookOrd, chapterOrd, verseStart, verseEnd) }
        ) {
            return saveSermonVerses(bookOrd, chapterOrd, verseStart, verseEnd, versionAbbr, userVerseContents, reflectionBody, tagName, sermonId, zone, now)
        }

        fun NoteEntity.withVerseFields() = copy(
            bookOrd = bookOrd, chapterOrd = chapterOrd, verseStart = verseStart, verseEnd = verseEnd,
            verses = verseList, versionAbbr = versionAbbr, refKey = refKey,
        )

        return db.withTransaction {
            persistUserVerses(bookOrd, chapterOrd, verseStart, verseEnd, userVerseContents, now, verseList)

            val candidates = noteDao.verseAnchorCandidates(NoteType.BibleVerse, bookOrd, chapterOrd, verseStart)
                .filter { it.matchesAnchor(verseStart, verseEnd, verseList, versionAbbr, bucket) }
            val existing = candidates.firstOrNull {
                !it.isSoftDeleted && (inLiveSermon || it.createdAt.atZone(zone).toLocalDate() == now.atZone(zone).toLocalDate())
            }
            val restorable = candidates.firstOrNull { it.isSoftDeleted }

            var didCreate = false
            val anchor = when {
                existing != null -> existing
                restorable != null -> withAnchorMetadata(
                    restorable.withVerseFields().copy(
                        content = NoteVerseAnchor.PLACEHOLDER, deletedAt = null, isDeleted = false,
                        createdAt = now, updatedAt = now, needsSync = true,
                    ).withVerseLink(sermonId, resolvedYoutubeID),
                ).also { noteDao.upsert(it) }
                else -> {
                    didCreate = true
                    val note = NoteEntity(
                        id = ObjectIds.newId(), noteType = NoteType.BibleVerse, content = NoteVerseAnchor.PLACEHOLDER,
                        createdAt = now, updatedAt = now, needsSync = true,
                    ).withVerseFields().withVerseLink(sermonId, resolvedYoutubeID)
                    withTag(withAnchorMetadata(note), tagName).also { noteDao.upsert(it) }
                }
            }

            val reflection = reflectionBody?.let { body ->
                val note = NoteEntity(
                    id = ObjectIds.newId(), noteType = NoteType.Note, content = body,
                    createdAt = now, updatedAt = now, needsSync = true,
                ).withVerseFields().withVerseLink(sermonId, resolvedYoutubeID)
                withAnchorMetadata(note).also { noteDao.upsert(it) }
            }
            val textMissing = userVerseContents.values.none { m -> m.values.any { SwiftText.trim(it).isNotEmpty() } }
            VerseReferenceSaveResult(anchor, reflection, didCreate, textMissing, alreadyThere = existing != null)
        }
    }

    /** A verse range of an outline section: one anchor per verse. Words written with the range are one note on the whole of it. */
    private suspend fun saveSermonVerses(
        bookOrd: Int, chapterOrd: Int, verseStart: Int, verseEnd: Int, versionAbbr: String?,
        userVerseContents: Map<String, Map<Int, String>>, reflectionBody: String?, tagName: String?,
        sermonId: String, zone: ZoneId, now: Instant,
    ): VerseReferenceSaveResult? = db.withTransaction {
        val saves = (verseStart..verseEnd).mapIndexedNotNull { index, verse ->
            saveVerseReference(
                bookOrd, chapterOrd, verse, verse, versionAbbr, userVerseContents, tagName = tagName,
                sermonId = sermonId, zone = zone, now = now.plusMillis(index * 10L),
            )
        }
        val first = saves.firstOrNull() ?: return@withTransaction null
        val reflection = reflectionBody?.let { body ->
            withAnchorMetadata(
                NoteEntity(
                    id = ObjectIds.newId(), noteType = NoteType.Note, content = body, createdAt = now, updatedAt = now, needsSync = true,
                    bookOrd = bookOrd, chapterOrd = chapterOrd, verseStart = verseStart, verseEnd = verseEnd, versionAbbr = versionAbbr,
                    refKey = BibleAnchorKey.verseRefKey(bookOrd, chapterOrd, verseStart, verseEnd), sermonId = sermonId,
                ),
            ).also { noteDao.upsert(it) }
        }
        VerseReferenceSaveResult(
            first.anchor, reflection, saves.any { it.didCreateAnchor }, saves.all { it.textMissing }, saves.all { it.alreadyThere },
        )
    }

    /**
     * iOS `findVerseAnchor` filters. iOS compares `verseEnd` exactly, so an anchor whose `verseEnd` is
     * unset (Web / older data) never matches and is duplicated; Android reads unset as `verseStart`.
     */
    private fun NoteEntity.matchesAnchor(
        verseStart: Int, verseEnd: Int, verses: List<Int>?, versionAbbr: String?, bucket: BibleLinkBucket,
    ): Boolean =
        (this.verseEnd ?: this.verseStart) == verseEnd && this.verseStart == verseStart &&
            // Same verse = same chapter and identical verse list; "1, 7-8" never merges with "1" or "1-8".
            verseList == (verses ?: (verseStart..verseEnd).toList()) &&
            normalizedVersion(this.versionAbbr) == normalizedVersion(versionAbbr) &&
            BibleLinkBucket.from(this) == bucket

    private val NoteEntity.isSoftDeleted get() = deletedAt != null || isDeleted

    private fun normalizedVersion(value: String?) = SwiftText.trim(value.orEmpty()).uppercase()

    /** iOS `applyVerseLink`: a sermon link clears the video id and vice versa. */
    private fun NoteEntity.withVerseLink(sermonId: String?, youtubeID: String?): NoteEntity = when {
        sermonId != null -> copy(sermonId = sermonId, youtubeID = null)
        youtubeID != null -> copy(youtubeID = youtubeID, sermonId = null)
        else -> this
    }

    /** iOS `refreshAnchorMetadata`: `chapterKey` follows the ords; `isDeleted` follows `deletedAt`. */
    private fun withAnchorMetadata(note: NoteEntity) =
        note.copy(chapterKey = BibleAnchorKey.chapterKey(note.bookOrd, note.chapterOrd), isDeleted = note.deletedAt != null)

    /** iOS `persistUserVerses`: versions with no text at all get no rows. */
    private suspend fun persistUserVerses(
        bookOrd: Int, chapterOrd: Int, verseStart: Int, verseEnd: Int,
        contentsByVersion: Map<String, Map<Int, String>>, now: Instant, verses: List<Int>? = null,
    ) {
        for ((versionAbbr, contents) in contentsByVersion) {
            if (contents.values.none { SwiftText.trim(it).isNotEmpty() }) continue
            userVerses.getOrCreateAll(BibleAnchor(bookOrd, chapterOrd, verseStart, verseEnd, versionAbbr, verses), contents, now)
        }
    }

    // MARK: - Verse text (iOS resolvedUserVerseContents / getMergedVerseContentResolvingAPI)

    /**
     * Per-verse text for every selected version (plus [extraVersions]). Non-blank `userVerses` content
     * is used as-is; the rest comes from [BibleVerseReader].
     */
    suspend fun resolvedUserVerseContents(
        selected: List<String>, bookOrd: Int, chapterOrd: Int, verseStart: Int, verseEnd: Int,
        extraVersions: List<String> = emptyList(), verses: List<Int>? = null,
    ): Map<String, Map<Int, String>> {
        val wanted = verses?.let(VerseList::normalize) ?: (minOf(verseStart, verseEnd)..maxOf(verseStart, verseEnd)).toList()
        val versions = selected.toMutableList()
        for (extra in extraVersions.map(SwiftText::trim)) if (extra.isNotEmpty() && extra !in versions) versions += extra
        val byVersion = LinkedHashMap<String, Map<Int, String>>()
        for (version in versions) {
            val map = userVerses.frozenContents(version, bookOrd, chapterOrd, wanted).toMutableMap()
            val missing = wanted.filter { it !in map }
            if (missing.isNotEmpty()) {
                // One read per contiguous run, so the verses between the runs are never fetched.
                for (run in VerseList.runs(missing)) {
                    val fetched = verseReader.resolve(version, bookOrd, chapterOrd, run)
                        .lines.filter { it.content.isNotEmpty() }.associate { it.verseOrd to it.content }
                    for (verse in run) fetched[verse]?.let { map[verse] = it }
                }
            }
            byVersion[version] = map
        }
        return byVersion
    }

    /**
     * iOS flash card path (`resolvedUserVerseContents` + `persistUserVerses`): freezes the range's text
     * into `userVerses` for the selected versions plus [extraVersions] and returns it per version.
     */
    suspend fun freezeVerseRange(
        bookOrd: Int, chapterOrd: Int, verseStart: Int, verseEnd: Int, extraVersions: List<String> = emptyList(),
    ): Map<String, Map<Int, String>> {
        val contents = resolvedUserVerseContents(versions().selected, bookOrd, chapterOrd, verseStart, verseEnd, extraVersions)
        val now = clock.instant()
        db.withTransaction { persistUserVerses(bookOrd, chapterOrd, verseStart, verseEnd, contents, now) }
        return contents
    }

    /** Merged text across the selected versions, `"<block> [KJV]"` each; "" when no version has text. */
    private suspend fun mergedVerseContent(
        selected: List<String>, bookOrd: Int, chapter: Int, range: IntRange, verses: List<Int>? = null,
    ): String {
        val merged = StringBuilder()
        // Non-adjacent segments are read separately and joined with an ellipsis.
        val ranges = if (verses != null) VerseList.runs(verses) else listOf(range)
        for (version in selected) {
            val parts = ranges.map { verseReader.resolve(version, bookOrd, chapter, it) }.filterNot { it.isEmpty }
            if (parts.isNotEmpty()) {
                merged.append(parts.joinToString(" … ") { it.mergedText }).append(" [").append(BibleVersions.toDisplay(version)).append("]\n\n")
            }
        }
        return SwiftText.trim(merged.toString())
    }

    // MARK: - Misc

    /** iOS `attachTags`: an active tag matched case-insensitively, else a new one. Call inside a transaction. */
    private suspend fun withTag(note: NoteEntity, tagName: String?): NoteEntity {
        if (tagName.isNullOrEmpty()) return note
        val tag = db.tagDao().findActiveByName(tagName)
            ?: TagEntity(id = ObjectIds.newId(), name = tagName, createdAt = clock.instant(), needsSync = true)
                .also { db.tagDao().upsert(it) }
        return note.copy(tagIds = note.tagIds + tag.id)
    }
}
