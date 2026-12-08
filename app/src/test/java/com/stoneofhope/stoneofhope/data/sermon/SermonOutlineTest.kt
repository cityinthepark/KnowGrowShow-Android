package com.stoneofhope.stoneofhope.data.sermon

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.stoneofhope.stoneofhope.data.bible.BibleLanguage
import com.stoneofhope.stoneofhope.data.bible.text.BibleTextDatabase
import com.stoneofhope.stoneofhope.data.bible.text.BibleVerseReader
import com.stoneofhope.stoneofhope.data.bible.text.UnavailableOnDemandVerseSource
import com.stoneofhope.stoneofhope.data.image.NoteImageStore
import com.stoneofhope.stoneofhope.data.local.AppDatabase
import com.stoneofhope.stoneofhope.data.local.entity.NoteEntity
import com.stoneofhope.stoneofhope.data.local.entity.SermonEntity
import com.stoneofhope.stoneofhope.data.model.NoteType
import com.stoneofhope.stoneofhope.data.notes.CommentPart
import com.stoneofhope.stoneofhope.data.notes.NoteReview
import com.stoneofhope.stoneofhope.data.reading.ReadingRepository
import com.stoneofhope.stoneofhope.data.repository.NoteActionRepository
import com.stoneofhope.stoneofhope.data.repository.NoteRepository
import com.stoneofhope.stoneofhope.data.repository.UserVerseManager
import com.stoneofhope.stoneofhope.data.settings.BibleVersionPreferences
import com.stoneofhope.stoneofhope.data.sync.LocalSyncOps
import com.stoneofhope.stoneofhope.data.sync.MutableClock
import com.stoneofhope.stoneofhope.data.today.TodayActivityBuilder
import com.stoneofhope.stoneofhope.ui.sermon.containerNotes
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

private object NoWeb : YouTubeWeb {
    override suspend fun oEmbed(videoID: String): OEmbedInfo? = null
    override suspend fun transcript(videoID: String): List<TranscriptSegment>? = null
}

/** Port of iOS `SermonOutlineTests`. */
@RunWith(AndroidJUnit4::class)
class SermonOutlineTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val zone = ZoneId.of("Asia/Shanghai")
    private val clock = MutableClock(Instant.parse("2026-10-28T02:00:00Z"))
    private val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
    private val prefs = context.getSharedPreferences("outline-test", Context.MODE_PRIVATE).apply { edit().clear().commit() }
    private val versions = BibleVersionPreferences(prefs) { BibleLanguage.English }.also { it.setSelectedVersions(listOf("KJV")) }
    private val bibleText = run {
        context.deleteDatabase("outline-test-bible.db")
        Room.databaseBuilder(context, BibleTextDatabase::class.java, "outline-test-bible.db")
            .createFromAsset(BibleTextDatabase.ASSET_PATH).allowMainThreadQueries().build()
    }
    private val notes = NoteRepository(
        db, clock, UserVerseManager(db.userVerseDao()),
        BibleVerseReader(bibleText.verseDao(), db.bibleCacheDao(), UnavailableOnDemandVerseSource()), versions,
    )
    private val images = NoteImageStore(context)
    private val ops = LocalSyncOps(db, images)
    private val sermons = SermonRepository(db, clock, ReadingRepository(db, clock), notes, NoWeb, ops, versions, images)
    private val actions = NoteActionRepository(db, clock, notes, ops, images)

    @After
    fun tearDown() {
        db.close()
        bibleText.close()
    }

    /** The text an OCR reads from a real outline slide. */
    private val slide = """
        Hebrews 5:1-10
        Summary Statement：
        This passage highlights Jesus' appoinment as the High Priest, illustrating
        humanity, serving with compassion grounded in His own suffering.
        Qutine：
        1. The Compassion of the Priest-5:1-3
        2. The Calling of the Priest- 5:4-6
        3. The Completion of the Priest-5:7-10
    """.trimIndent()

    private suspend fun newSermon(reference: Boolean = true): SermonEntity {
        val sermon = SermonEntity(
            id = "s1", title = "Priest", bookOrd = 58.takeIf { reference }, chapters = if (reference) listOf(5) else emptyList(),
            preacher = "", preachedOn = "20261028", createdAt = clock.instant(), isUserData = true,
        )
        db.sermonDao().upsert(sermon)
        return sermon
    }

    private suspend fun listed(): List<NoteEntity> =
        containerNotes(db, db.noteDao().observeForSermons(listOf("s1")), zone, listOf("KJV")).first().cards.map { it.note }

    private suspend fun add(start: Int, end: Int, text: String? = null, now: Instant = clock.instant()) =
        notes.saveVerseReference(58, 5, start, end, "KJV", emptyMap(), text, sermonId = "s1", zone = zone, now = now)!!

    private fun note(id: String, type: NoteType, verse: Int? = null, at: Long = 0) = NoteEntity(
        id = id, noteType = type, content = "x", createdAt = clock.instant().plusSeconds(at), updatedAt = clock.instant(),
        bookOrd = 58.takeIf { verse != null }, chapterOrd = 5.takeIf { verse != null }, verseStart = verse, verseEnd = verse, sermonId = "s1",
    )

    @Test fun photoAndTextCapturedBeforeTheOutlineStayAboveItsSections() {
        val section = note("section", NoteType.OutlineSection, verse = 1, at = 2).copy(verseEnd = 2)
        val photo = note("photo", NoteType.Image)
        val text = note("text", NoteType.Note, at = 1)
        val second = note("second", NoteType.BibleVerse, verse = 2, at = 2)
        val first = note("first", NoteType.BibleVerse, verse = 1, at = 3)
        val later = note("later", NoteType.Note, at = 4)

        assertEquals(
            listOf(photo, text, first, second, later).map { it.id },
            SermonOutline.ordered(listOf(photo, text, second, first, later), listOf(section)).map { it.id },
        )
    }

    @Test fun outlineIsReadFromTheSlide() {
        assertEquals(
            listOf(
                SermonOutlineItem("1. The Compassion of the Priest", 5, 1, 3),
                SermonOutlineItem("2. The Calling of the Priest", 5, 4, 6),
                SermonOutlineItem("3. The Completion of the Priest", 5, 7, 10),
            ),
            SermonOutline.items(slide),
        )
    }

    @Test fun outlineWithoutChapterNumbers() {
        assertEquals(
            listOf(SermonOutlineItem("一、体恤人的祭司", null, 1, 3), SermonOutlineItem("II. Called", null, 4, 6)),
            SermonOutline.items("一、体恤人的祭司（1-3节）\nII. Called (vv. 4-6)"),
        )
        assertTrue(SermonOutline.items("We meet at 10:30\nHebrews 5:1-10").none { it.chapter == 5 })
    }

    @Test fun outlineMakesANotePerVerseUnderItsSections() = runTest {
        newSermon()
        db.noteDao().upsert(note("before", NoteType.Note, at = -60).copy(content = "before the outline"))

        sermons.addOutline("s1", slide, zone)
        clock.now = clock.now.plus(Duration.ofMinutes(1))
        sermons.addOutline("s1", slide, zone)

        val list = listed()
        assertEquals("before the outline", list.first().content)
        assertEquals((1..10).toList(), list.drop(1).map { it.verseStart })
        assertEquals((1..10).toList(), list.drop(1).map { it.verseEnd })
        val cards = containerNotes(db, db.noteDao().observeForSermons(listOf("s1")), zone, listOf("KJV")).first().cards
        assertEquals(
            listOf("1. The Compassion of the Priest", "2. The Calling of the Priest", "3. The Completion of the Priest"),
            cards.mapNotNull { it.sectionHeading },
        )
        val sections = db.noteDao().observeOutlineSections().first()
        assertEquals(listOf(1, 3, 3, 4), NoteReview.pages(list, sections).map { it.size })
        assertTrue(cards[1].displayContent.isNotBlank() && cards[1].displayContent != "·")
    }

    @Test fun aSermonWithoutAReferenceTakesTheSlidesHeading() = runTest {
        newSermon(reference = false)
        sermons.addOutline("s1", slide, zone)
        val sermon = db.sermonDao().getById("s1")!!
        assertEquals(58, sermon.bookOrd)
        assertEquals(listOf(5), sermon.chapters)
        assertEquals(10, listed().size)
    }

    @Test fun withoutAnOutlineARangeStaysOneNote() = runTest {
        newSermon()
        add(1, 3)
        assertEquals(listOf(1), listed().map { it.verseStart })
        assertEquals(listOf(3), listed().map { it.verseEnd })
        assertTrue(db.noteDao().observeOutlineSections().first().isEmpty())
    }

    @Test fun inAnOutlineSectionARangeIsANotePerVerseAndOneNoteForItsWords() = runTest {
        newSermon()
        sermons.addOutline("s1", slide, zone)
        add(1, 3, "on all three")

        val list = listed()
        assertEquals((1..10).toList(), list.filter { it.noteType == NoteType.BibleVerse }.map { it.verseStart })
        val words = list.filter { it.noteType == NoteType.Note }
        assertEquals(listOf("on all three"), words.map { it.content })
        assertEquals(listOf(3), words.map { it.verseEnd })

        val first = list.first { it.noteType == NoteType.BibleVerse }
        notes.setSectionTitle(first.id, " Compassion ")
        val cards = containerNotes(db, db.noteDao().observeForSermons(listOf("s1")), zone, listOf("KJV")).first().cards
        assertEquals("Compassion", cards.first { it.note.id == first.id }.sectionHeading)
    }

    @Test fun aVerseAlreadyInTheSermonIsNotAddedAgain() = runTest {
        newSermon()
        add(2, 2, now = clock.instant().minus(Duration.ofDays(3)))
        assertTrue(add(2, 2).alreadyThere)
        assertEquals(1, listed().size)
    }

    @Test fun sectionsAreNotListedAsNotes() = runTest {
        db.noteDao().upsert(note("section", NoteType.OutlineSection, verse = 1).copy(content = "title", verseEnd = 3))
        assertTrue(db.noteDao().observeActive().first().isEmpty())
        assertTrue(db.noteDao().observeActiveInChapter(58, 5).first().isEmpty())
        assertTrue(db.noteDao().observeCreatedBetween(Instant.EPOCH, clock.instant().plusSeconds(60)).first().isEmpty())
        assertTrue(db.noteDao().observeForMoments(Instant.EPOCH, clock.instant().plusSeconds(60)).first().isEmpty())
        assertTrue(db.noteDao().observeByIds(listOf("section")).first().isEmpty())
        assertTrue(listed().isEmpty())
        assertEquals(listOf("section"), db.noteDao().activeForSermon("s1").map { it.id })
    }

    @Test fun versesQuotedInASermonDoNotCountAsChaptersRead() {
        assertTrue(TodayActivityBuilder.chaptersReadOn(emptyList(), listOf(note("v", NoteType.BibleVerse, verse = 1))).isEmpty())
    }

    @Test fun writingOutVersesLeavesOtherLinesAndOldLinesAlone() = runTest {
        val plain = "He is gentle\nsee also ps 62:2\nJohn 3:99"
        assertEquals(plain, notes.writingOutVerses(plain))
        assertEquals("ps 62:2\nmore", notes.writingOutVerses("ps 62:2\nmore", "ps 62:2"))
    }

    @Test fun aReferenceAtTheStartOfACommentLineIsWrittenOut() = runTest {
        newSermon()
        val anchor = add(2, 2).anchor
        actions.addComment(anchor.id, "ps 62:2 my rock", zone)

        val saved = db.noteCommentDao().activeForNote(anchor.id).single()
        val parts = CommentPart.parts(saved.content)
        assertEquals("Psalms 62:2", (parts[0] as CommentPart.Verse).reference)
        assertTrue((parts[0] as CommentPart.Verse).text.endsWith("[KJV]"))
        assertEquals(CommentPart.Words("my rock"), parts[1])

        // An edit that keeps the written lines adds nothing twice.
        actions.updateCommentContent(saved.id, saved.content + "\nmore")
        assertEquals(saved.content + "\nmore", db.noteCommentDao().getById(saved.id)!!.content)
    }

    @Test fun aVerseWrittenIntoACommentIsReadBackAsAVerse() {
        assertEquals(
            listOf(CommentPart.Words("see this"), CommentPart.Verse("Psalms 91:1", "He that dwelleth [KJV]"), CommentPart.Words("my words")),
            CommentPart.parts("see this\nPsalms 91:1 He that dwelleth [KJV]\nmy words"),
        )
        assertEquals(
            listOf(CommentPart.Verse("Psalms 62:1", "Truly [KJV]\n\nAgain [WEB]")),
            CommentPart.parts("Psalms 62:1 Truly [KJV]\n\n62:1 Again [WEB]"),
        )
        assertEquals(
            listOf(CommentPart.Verse("Psalms 62:1-2", "62:1 Truly\n62:2 He only [KJV]")),
            CommentPart.parts("Psalms 62:1 Truly\n62:2 He only [KJV]"),
        )
        assertEquals(
            listOf(CommentPart.Verse("1 John 4:7-8", "4:7 Beloved 4:8 He that [KJV]")),
            CommentPart.parts("1 John 4:7 Beloved 4:8 He that [KJV]"),
        )
        assertEquals(listOf(CommentPart.Words("John 3:16 is my favourite")), CommentPart.parts("John 3:16 is my favourite"))
    }
}
