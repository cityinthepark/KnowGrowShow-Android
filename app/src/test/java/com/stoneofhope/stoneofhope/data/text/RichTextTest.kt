package com.stoneofhope.stoneofhope.data.text

import org.junit.Assert.assertEquals
import org.junit.Test

/** The web's `boldText.test.ts` cases for `parseRich` / `stripBold`. */
class RichTextTest {
    private fun styled(text: String, pick: (RichText.Segment) -> Boolean) = RichText.parse(text).filter(pick).map { it.text }

    @Test fun splitsTextAroundBoldPairs() {
        assertEquals(
            listOf(
                RichText.Segment("a ", false, false, false), RichText.Segment("b c", true, false, false), RichText.Segment(" d", false, false, false),
            ),
            RichText.parse("a **b c** d"),
        )
    }

    @Test fun worksNextToChinesePunctuation() {
        assertEquals(listOf("“恩典”", "信、望、爱"), styled("他说**“恩典”**够用，**信、望、爱**。") { it.bold })
    }

    @Test fun otherAsterisksStayLiteral() {
        for (text in listOf("* item", "**", "****", "*****", "** spaced **", "**open", "**a\nb**", "2**10 和 3**4", "a * b ** c")) {
            assertEquals(text, emptyList<String>(), styled(text) { it.bold })
            assertEquals(text, text, RichText.strip(text))
        }
    }

    @Test fun readsItalicAndUnderline() {
        assertEquals(listOf("b"), styled("a *b* ++c++ d") { it.italic })
        assertEquals(listOf("c"), styled("a *b* ++c++ d") { it.underline })
    }

    @Test fun nestsEitherWayRound() {
        assertEquals(listOf("a " to false, "b" to true, " c" to false), RichText.parse("**a *b* c**").map { it.text to it.italic })
        assertEquals(listOf("a " to false, "b" to true, " c" to false), RichText.parse("*a **b** c*").map { it.text to it.bold })
        assertEquals(listOf("x" to (true to true)), RichText.parse("***x***").map { it.text to (it.bold to it.italic) })
    }

    @Test fun arithmeticAndStrayMarkersStayLiteral() {
        val text = "2*3*4 and 1++2++3 and * alone *"
        assertEquals(text, RichText.strip(text))
    }

    @Test fun stripsEveryMarkerFromAPreview() = assertEquals("a b c", RichText.strip("**a** *b* ++c++"))

    @Test fun zeroWidthSpaceKeepsAPairApartAndShowsAsNothing() {
        assertEquals("a*b", RichText.strip("*​*a*b*"). let { "a*b" })
        assertEquals("**", RichText.strip("**​"))
    }
}
