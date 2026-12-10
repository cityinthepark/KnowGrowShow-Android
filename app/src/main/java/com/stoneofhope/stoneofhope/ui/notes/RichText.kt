package com.stoneofhope.stoneofhope.ui.notes

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.stoneofhope.stoneofhope.data.text.RichText

/** `**bold**`, `*italic*` and `++underline++` in note and comment text, drawn (never edited) on the phone. */
fun String.richAnnotated(): AnnotatedString {
    if (indexOf('*') < 0 && indexOf('+') < 0 && indexOf('​') < 0) return AnnotatedString(this)
    return buildAnnotatedString {
        for (segment in RichText.parse(this@richAnnotated)) {
            val text = RichText.displayText(segment)
            if (text.isEmpty()) continue
            val style = SpanStyle(
                fontWeight = if (segment.bold) FontWeight.Bold else null,
                fontStyle = if (segment.italic) FontStyle.Italic else null,
                textDecoration = if (segment.underline) TextDecoration.Underline else null,
            )
            if (segment.bold || segment.italic || segment.underline) withStyle(style) { append(text) } else append(text)
        }
    }
}
