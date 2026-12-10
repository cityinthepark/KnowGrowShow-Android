package com.stoneofhope.stoneofhope.data.text

import java.util.regex.Pattern

/**
 * Bold, italic and underline in notes and comments are plain-text markers inside `content`:
 * `**bold**`, `*italic*`, `++underline++` (nesting allowed). Port of the web's `parseRich`
 * (`shared/lib/boldText.ts`); the phone only DISPLAYS them, it never edits them.
 *
 * Deliberately not Markdown: a pair only has to sit on one line, hug non-blank text on both inner sides, and not
 * be part of a longer run of its marker. Anything else (`2*3*4`, `1++2++3`, `* item`) stays literal.
 */
object RichText {
    enum class Style(val marker: String) { Bold("**"), Italic("*"), Underline("++") }

    data class Segment(val text: String, val bold: Boolean, val italic: Boolean, val underline: Boolean)

    // JS `\s` is Unicode white space plus U+FEFF; (?U) gives Java the Unicode meaning, and U+FEFF is added by hand.
    private const val S = "\\s\\uFEFF"

    private val PAIR = mapOf(
        Style.Bold to Pattern.compile(
            "(?<!\\*)\\*\\*(?![$S])(?!\\*\\*)(?!\\*[$S*])((?:(?!\\*\\*)[^\\n])*?[^$S*]\\*?)\\*\\*(?!\\*)", Pattern.UNICODE_CHARACTER_CLASS,
        ),
        Style.Italic to Pattern.compile(
            "(?<!\\*)\\*(?![$S*])((?:\\*\\*(?![$S*])[^\\n*]*?[^$S*]\\*\\*|[^\\n*])*?[^$S*])\\*(?!\\*)", Pattern.UNICODE_CHARACTER_CLASS,
        ),
        Style.Underline to Pattern.compile(
            "(?<!\\+)\\+\\+(?![$S+])((?:(?!\\+\\+)[^\\n])*?[^$S+])\\+\\+(?!\\+)", Pattern.UNICODE_CHARACTER_CLASS,
        ),
    )

    private data class Span(val start: Int, val end: Int, val style: Style)

    private fun isDigit(c: Char?) = c != null && c in '0'..'9'

    private fun spansOf(text: String, style: Style): List<Span> {
        val spans = mutableListOf<Span>()
        val m = style.marker.length
        val matcher = PAIR.getValue(style).matcher(text)
        var from = 0
        while (from <= text.length && matcher.find(from)) {
            val start = matcher.start()
            // `2**10` and `2*3*4` are arithmetic, not the start of styled text.
            if (isDigit(text.getOrNull(start - 1)) && isDigit(text.getOrNull(start + m))) {
                from = start + m
                continue
            }
            spans += Span(start, matcher.end(), style)
            from = if (matcher.end() > matcher.start()) matcher.end() else matcher.end() + 1
        }
        return spans
    }

    /** Every pair of every style, the outermost (then longest) first at each position. */
    private fun allSpans(text: String): List<Span> =
        Style.entries.flatMap { spansOf(text, it) }.sortedWith(compareBy<Span> { it.start }.thenByDescending { it.end })

    fun parse(text: String): List<Segment> = parse(text, false, false, false)

    private fun parse(text: String, bold: Boolean, italic: Boolean, underline: Boolean): List<Segment> {
        val first = allSpans(text).firstOrNull() ?: return if (text.isEmpty()) emptyList() else listOf(Segment(text, bold, italic, underline))
        val m = first.style.marker.length
        val inner = text.substring(first.start + m, first.end - m)
        return parse(text.substring(0, first.start), bold, italic, underline) +
            parse(
                inner,
                bold || first.style == Style.Bold, italic || first.style == Style.Italic, underline || first.style == Style.Underline,
            ) +
            parse(text.substring(first.end), bold, italic, underline)
    }

    /** The zero-width space the web puts between a marker and a stray `*` / `+` is shown as nothing. */
    private const val INVISIBLE_GAP = "​"

    /** The text as it reads, for one-line previews and the clipboard. */
    fun strip(text: String): String = parse(text).joinToString("") { it.text }.replace(INVISIBLE_GAP, "")

    internal fun displayText(segment: Segment): String = segment.text.replace(INVISIBLE_GAP, "")
}
