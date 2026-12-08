package com.stoneofhope.stoneofhope.data.sermon

import com.stoneofhope.stoneofhope.data.bible.BibleLanguage
import com.stoneofhope.stoneofhope.data.bible.BibleReferenceParser
import com.stoneofhope.stoneofhope.data.bible.BibleReferenceValidator
import com.stoneofhope.stoneofhope.data.local.entity.NoteEntity
import com.stoneofhope.stoneofhope.data.model.NoteType

data class SermonOutlineItem(
    val title: String,
    /** null when the line gives verses only ("v1-3", "1-3节"): the sermon's own chapter. */
    val chapter: Int?,
    val verseStart: Int,
    val verseEnd: Int,
) {
    val verseLabel: String get() = if (verseStart == verseEnd) "$verseStart" else "$verseStart-$verseEnd"
}

/**
 * iOS `SermonOutline`: the numbered outline a sermon slide shows ("1. The Compassion of the Priest – 5:1-3").
 * Each line becomes an [NoteType.OutlineSection] note (its content the title, its anchor the verses), above one
 * [NoteType.BibleVerse] note per verse.
 */
object SermonOutline {

    // `\s` alone is ASCII only on the JVM; a slide in Chinese has full-width spaces.
    private const val S = "[\\s\\p{Zs}]"
    private val marker = Regex("^$S*(?:[0-9]{1,2}$S*[.)、．]|[一二三四五六七八九十]{1,3}$S*[、.．]|[IVX]{1,4}$S*[.)]|[•·*])$S*")
    private const val SEPARATOR = "[\\s\\p{Zs}\\-–—−:：,，(（\\[]*"
    private const val DASH = "$S*[-–—−~～]$S*"
    private const val CLOSING = "$S*(?:节|節)?$S*[)）\\]]?$S*$"

    /** "… 5:1-3", "… (vv. 1-3)" */
    private val chapterTail = Regex(
        "^(.+?)$SEPARATOR(?:([0-9]{1,3})$S*[:：]$S*|(?<![A-Za-z])vv?\\.?$S*)([0-9]{1,3})(?:$DASH([0-9]{1,3}))?$CLOSING",
    )

    /** "…（1-3节）" */
    private val chineseTail = Regex("^(.+?)$SEPARATOR()第?([0-9]{1,3})(?:$DASH([0-9]{1,3}))?$S*(?:节|節)$S*[)）\\]]?$S*$")

    private const val TITLE_TRIM = " \t　-–—−:：,，(（["

    /** The outline lines in [text], in order. A later line for the same verses replaces an earlier one. */
    fun items(text: String?, languages: List<BibleLanguage> = emptyList()): List<SermonOutlineItem> {
        val found = mutableListOf<SermonOutlineItem>()
        for (line in text.orEmpty().lines()) {
            val item = item(line, languages) ?: continue
            val index = found.indexOfFirst { it.chapter == item.chapter && it.verseStart == item.verseStart && it.verseEnd == item.verseEnd }
            if (index >= 0) found[index] = item else found += item
        }
        return found
    }

    private fun item(line: String, languages: List<BibleLanguage>): SermonOutlineItem? {
        var body = line.trim()
        var numbered = false
        // "1. " or "一、", kept in front of the title; a bullet is dropped.
        var number = ""
        marker.find(body)?.let { match ->
            val mark = match.value.trim()
            if (mark.length > 1) number = if (mark.endsWith("、")) mark else "$mark "
            body = body.substring(match.range.last + 1)
            numbered = true
        }
        // "Hebrews 5:1-10" at the top of the slide is the passage, not a point of the outline.
        if (!numbered && BibleReferenceParser.parseFlexible(BibleReferenceValidator.normalizePunctuation(body), languages) != null) return null

        for (pattern in listOf(chapterTail, chineseTail)) {
            val match = pattern.find(body) ?: continue
            val title = match.groupValues[1].trim { it in TITLE_TRIM }
            val start = match.groupValues[3].toIntOrNull() ?: continue
            val end = match.groupValues[4].toIntOrNull() ?: start
            if (title.isEmpty() || start <= 0 || end < start) continue
            return SermonOutlineItem(number + title, match.groupValues[2].toIntOrNull(), start, end)
        }
        return null
    }

    /** Whether those verses lie inside [section]'s. */
    fun covers(section: NoteEntity, bookOrd: Int?, chapterOrd: Int?, verseStart: Int?, verseEnd: Int?): Boolean {
        if (section.bookOrd != bookOrd || section.chapterOrd != chapterOrd) return false
        val from = section.verseStart ?: return false
        val start = verseStart ?: return false
        return from <= start && (verseEnd ?: start) <= (section.verseEnd ?: from)
    }

    /** The section a verse note belongs to: the narrowest one of its sermon that holds its verses. */
    fun section(anchor: NoteEntity, sections: List<NoteEntity>): NoteEntity? = sections
        .filter { it.sermonId == anchor.sermonId && covers(it, anchor.bookOrd, anchor.chapterOrd, anchor.verseStart, anchor.verseEnd) }
        .minByOrNull { (it.verseEnd ?: 0) - (it.verseStart ?: 0) }

    private val byVerse = compareBy<NoteEntity>({ it.verseStart ?: 0 }, { it.createdAt })

    /** The title that belongs above each section's first verse note: verse note id → section. */
    fun headings(sections: List<NoteEntity>, anchors: List<NoteEntity>): Map<String, NoteEntity> = anchors
        .mapNotNull { anchor -> section(anchor, sections)?.let { it to anchor } }
        .groupBy({ it.first }, { it.second })
        .entries.associate { (section, own) -> own.minWith(byVerse).id to section }

    /**
     * A sermon's notes as its page lists them: oldest first, except that the verses of a titled section stay
     * together, verse by verse, where the section was made.
     */
    fun ordered(notes: List<NoteEntity>, sections: List<NoteEntity>): List<NoteEntity> {
        val titled = sections.filter { it.content.isNotEmpty() }.map { it.id }.toSet()
        val verses = mutableMapOf<String, MutableList<NoteEntity>>()
        val entries = mutableListOf<Pair<java.time.Instant, List<NoteEntity>>>()
        for (note in notes) {
            val own = if (note.noteType == NoteType.BibleVerse) section(note, sections) else null
            if (own != null && own.id in titled) verses.getOrPut(own.id) { mutableListOf() } += note
            else entries += note.createdAt to listOf(note)
        }
        for (section in sections) {
            verses[section.id]?.let { entries += section.createdAt to it.sortedWith(byVerse) }
        }
        return entries.sortedBy { it.first }.flatMap { it.second }
    }
}
