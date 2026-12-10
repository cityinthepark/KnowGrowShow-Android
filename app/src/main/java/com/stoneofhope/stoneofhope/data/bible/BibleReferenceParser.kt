package com.stoneofhope.stoneofhope.data.bible

import com.stoneofhope.stoneofhope.data.bible.SwiftText.DIGIT
import com.stoneofhope.stoneofhope.data.bible.SwiftText.SPACE
import com.stoneofhope.stoneofhope.data.bible.SwiftText.WORD

/** iOS `parseFlexible` result. */
data class ParsedBibleRef(
    val bookOrd: Int,
    val chapter: Int,
    /** First contiguous run only when [verses] is set. */
    val startVerse: Int?,
    val endVerse: Int?,
    /** Non-contiguous verses of the chapter ("Ps37:1,7-8" → `[1, 7, 8]`), else null. */
    val verses: List<Int>? = null,
)

/**
 * iOS `BibleReferenceHelper`: the stricter parser behind the note-body shortcut ("1Th 4:13 grateful"),
 * not the reference field (that is [BibleReferenceValidator]). Only a full `chapter:verse` parses.
 */
object BibleReferenceParser {

    /**
     * iOS regex `\d+:\d+(-\d+)?`: the first chapter:verse[-verse] anywhere in the text, plus more verses of the
     * same chapter written straight after a comma ("37:1,7-8"). In running text the comma list takes no space,
     * so "John 3:16, 17 people" stays one verse; the reference field accepts spaces ([BibleReferenceValidator]).
     */
    internal val chapterVersePattern = Regex("$DIGIT+:$DIGIT+(?:-$DIGIT+)?(?:,$DIGIT+(?:-$DIGIT+)?)*")

    /** iOS `parseFlexible`: "Book c:v[-v]" (book before the numbers) or "c:v[-v] Book". */
    fun parseFlexible(content: String, languages: List<BibleLanguage> = emptyList()): ParsedBibleRef? {
        val trimmed = SwiftText.trim(content)
        val match = chapterVersePattern.find(trimmed) ?: return null
        return parse(match.value, trimmed.substring(0, match.range.first), languages)
            ?: parse(match.value, trimmed.substring(match.range.last + 1), languages)
    }

    private fun parse(chapterVerse: String, bookPart: String, languages: List<BibleLanguage>): ParsedBibleRef? {
        val parts = chapterVerse.split(":")
        if (parts.size != 2) return null
        val chapter = SwiftText.asciiInt(parts[0]) ?: return null
        val segments = parts[1].split(",")
        val first = segments[0].split("-")
        val start = SwiftText.asciiInt(first[0]) ?: return null
        val end = if (first.size > 1) SwiftText.asciiInt(first[1]) else null
        val bookOrd = BibleBookMatcher.bookOrd(normalizeBookNameToken(bookPart), languages) ?: return null
        if (segments.size == 1) return ParsedBibleRef(bookOrd, chapter, start, end)

        val verses = mutableListOf<Int>()
        for (segment in segments) {
            val ends = segment.split("-")
            val lo = SwiftText.asciiInt(ends[0]) ?: return null
            val hi = if (ends.size > 1) (SwiftText.asciiInt(ends[1]) ?: return null) else lo
            if (hi < lo) return null
            verses += lo..hi
        }
        val list = VerseList.normalize(verses)
        val (s, e) = VerseList.legacyStartEnd(list)
        return ParsedBibleRef(bookOrd, chapter, s, if (e == s) null else e, list.takeIf { VerseList.isMultiRun(it) })
    }

    private val trailingChapterPattern = Regex("$SPACE+$DIGIT+(?::$DIGIT+(?:-$DIGIT+)?)?$")

    /** iOS `parseChaptersFlexible`: "Book c" or "Book c:v[-v]" (sermons). */
    fun parseChaptersFlexible(content: String, languages: List<BibleLanguage> = emptyList()): ParsedBibleRef? {
        val trimmed = SwiftText.trim(content)
        val match = trailingChapterPattern.find(trimmed) ?: return null
        val bookOrd = BibleBookMatcher.bookOrd(normalizeBookNameToken(trimmed.substring(0, match.range.first)), languages)
            ?: return null
        val parts = SwiftText.trimWhitespaces(match.value).split(":")
        val chapter = SwiftText.asciiInt(parts[0]) ?: return null
        var start: Int? = null
        var end: Int? = null
        if (parts.size > 1) {
            val verseParts = parts[1].split("-")
            start = SwiftText.asciiInt(verseParts[0])
            if (verseParts.size > 1) end = SwiftText.asciiInt(verseParts[1])
        }
        return ParsedBibleRef(bookOrd, chapter, start, end)
    }

    /** iOS `isWithinCanon`: the chapter and every verse of `min...max` exist in that book. */
    fun isWithinCanon(bookOrd: Int, chapter: Int, verses: List<Int>): Boolean {
        val book = BibleBooks.book(bookOrd) ?: return false
        return book.isValidChapter(chapter) && verses.isNotEmpty() && verses.all { book.isValidVerse(it, chapter) }
    }

    fun isWithinCanon(bookOrd: Int, chapter: Int, startVerse: Int, endVerse: Int?): Boolean {
        val book = BibleBooks.book(bookOrd) ?: return false
        if (!book.isValidChapter(chapter)) return false
        val lo = minOf(startVerse, endVerse ?: startVerse)
        val hi = maxOf(startVerse, endVerse ?: startVerse)
        return (lo..hi).all { book.isValidVerse(it, chapter) }
    }

    /** Trims whitespace and trailing periods so "Matt." / "1 Pet." still resolve. */
    private fun normalizeBookNameToken(raw: String): String = SwiftText.trim(SwiftText.trim(raw).trimEnd('.'))
}

/** iOS `detectSermonVerseShortcut` result: "v16" / "v3-5" plus the surrounding text. */
data class VerseShortcut(val start: Int, val end: Int, val remainder: String?)

object VerseShortcutDetector {

    // iOS `(?i)\bv\s*(\d+)(?:\s*-\s*(\d+))?\b`, with ICU's \b spelled out as look-arounds.
    private val pattern = Regex("(?<!$WORD)[vV]$SPACE*($DIGIT+)(?:$SPACE*-$SPACE*($DIGIT+))?(?!$WORD)")

    /** iOS `detectSermonVerseShortcut(in:)`: the first `vN[-M]`; the text around it, first letter capitalized. */
    fun detect(content: String): VerseShortcut? {
        val match = pattern.find(content) ?: return null
        val start = SwiftText.asciiInt(match.groups[1]?.value) ?: return null
        val end = match.groups[2]?.value?.let(SwiftText::asciiInt) ?: start
        val prefix = SwiftText.trim(content.substring(0, match.range.first))
        val suffix = SwiftText.trim(content.substring(match.range.last + 1))
        val extra = SwiftText.capitalizedFirstLetter(SwiftText.trim("$prefix $suffix"))
        return VerseShortcut(start, end, extra.ifEmpty { null })
    }
}
