package com.stoneofhope.stoneofhope.data.bible.text

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** iOS `APIBibleChapterParser` / `FetchedVerseCacheManager` rules for NIV and NKJV. */
class ApiBibleTest {

    @Test
    fun parsesVerseSpansAndJoinsSplitVerses() {
        val html = """<p class="p"><span class="verse-span" data-verse-id="JHN.3.16">For God so loved the world &amp; gave</span></p>""" +
            """<p class="q"><span class="verse-span" data-verse-id="JHN.3.17">that whoever</span><span data-verse-id="JHN.3.17"> believes</span></p>"""
        assertEquals(
            mapOf(16 to "For God so loved the world & gave", 17 to "that whoever believes"),
            ApiBibleChapterParser.verses(html),
        )
    }

    @Test
    fun fallsBackToNumberedLinesAndStripsNumbers() {
        assertEquals(mapOf(1 to "In the beginning", 2 to "And the earth"), ApiBibleChapterParser.verses("[1] In the beginning\n2 And the earth"))
        assertEquals("For God", ApiBibleChapterParser.normalize("16 For God"))
    }

    @Test
    fun idsMatchIos() {
        assertEquals("78a9f6124f344018-01", ApiBibleConstants.bibleId("niv"))
        assertEquals("63097d2a0a2f7db3-01", ApiBibleConstants.bibleId("NKJV"))
        assertNull(ApiBibleConstants.bibleId("KJV"))
        assertEquals("JHN.3", ApiBibleConstants.chapterId(43, 3))
        assertEquals("PSA.23", ApiBibleConstants.chapterId(19, 23))
        assertNull(ApiBibleConstants.chapterId(67, 1))
    }

    @Test
    fun fetchesAChapterOnceAndReturnsTheRange() = runTest {
        var calls = 0
        val source = ApiBibleVerseSource { _, _, _ -> calls++; mapOf(15 to "a", 16 to "b", 17 to "c") }
        assertEquals(mapOf(16 to "b", 17 to "c"), source.verses("NIV", 43, 3, 16..17))
        assertEquals(mapOf(15 to "a"), source.verses("niv", 43, 3, 15..15))
        assertEquals(1, calls)
        assertEquals(emptyMap<Int, String>(), source.verses("KJV", 43, 3, 16..16))
    }

    @Test
    fun noTextWhenTheFetchFailsAndItIsNotCached() = runTest {
        var calls = 0
        val source = ApiBibleVerseSource { _, _, _ -> calls++; null }
        assertEquals(emptyMap<Int, String>(), source.verses("NKJV", 43, 3, 16..16))
        assertEquals(emptyMap<Int, String>(), source.verses("NKJV", 43, 3, 16..16))
        assertEquals(2, calls)
    }
}
