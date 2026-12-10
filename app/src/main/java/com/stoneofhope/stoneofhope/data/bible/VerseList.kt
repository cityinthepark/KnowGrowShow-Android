package com.stoneofhope.stoneofhope.data.bible

/**
 * A Bible verse note may cover several verses of ONE chapter ("Ps 37:1, 7-8"). The wire format (Firestore
 * `verses`, an int array) is a sorted, distinct list of verse numbers; `verseStart`/`verseEnd` still describe
 * the first contiguous run so older clients show that segment.
 */
object VerseList {
    fun normalize(verses: Collection<Int>): List<Int> = verses.filter { it > 0 }.distinct().sorted()

    /** Consecutive verses merged: `[1,7,8]` → `[1..1, 7..8]`. */
    fun runs(verses: List<Int>): List<IntRange> {
        val out = mutableListOf<IntRange>()
        for (v in normalize(verses)) {
            val last = out.lastOrNull()
            if (last != null && last.last + 1 == v) out[out.lastIndex] = last.first..v else out += v..v
        }
        return out
    }

    /** True when the verses are not one contiguous run. */
    fun isMultiRun(verses: List<Int>?): Boolean = verses != null && runs(verses).size > 1

    /** The text after the chapter: `[1,7,8]` → "1, 7-8". */
    fun format(verses: List<Int>): String =
        runs(verses).joinToString(", ") { if (it.first == it.last) "${it.first}" else "${it.first}-${it.last}" }

    /** `verseStart`/`verseEnd` to store beside the list: the first run (`[1,7,8]` → 1 and 1). */
    fun legacyStartEnd(verses: List<Int>): Pair<Int, Int> {
        val first = runs(verses).first()
        return first.first to first.last
    }
}
