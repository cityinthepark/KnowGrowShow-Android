package com.stoneofhope.stoneofhope.ui.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.stoneofhope.stoneofhope.data.notes.CommentPart
import com.stoneofhope.stoneofhope.data.notes.NoteBadges
import com.stoneofhope.stoneofhope.ui.theme.AppTheme

/**
 * iOS `CommentContentView`: the words of a comment, with any verse written into it drawn like a verse note.
 * [showsVerseIcon]: for rows with no comment icon of their own, puts one in front of a verse's reference.
 */
@Composable
fun CommentContent(
    content: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    showsVerseIcon: Boolean = false,
) {
    val c = AppTheme.colors
    val parts = remember(content) { CommentPart.parts(content) }
    // Plain words stay a single Text, exactly as they were.
    if (parts.none { it is CommentPart.Verse }) {
        Text(content.richAnnotated(), style = style, color = color, modifier = modifier)
        return
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        parts.forEach { part ->
            when (part) {
                is CommentPart.Words -> Text(part.text.richAnnotated(), style = style, color = color)
                is CommentPart.Verse -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (showsVerseIcon) Icon(Icons.Outlined.ChatBubbleOutline, null, tint = color.copy(alpha = 0.6f), modifier = Modifier.size(14.dp))
                        Row(
                            Modifier.background(c.noteTypeBibleVerse.copy(alpha = 0.14f), RoundedCornerShape(6.dp)).padding(6.dp).testTag("commentVerse"),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(NoteBadges.BIBLE_ICON, style = textStyle(12))
                            Text(part.reference, style = textStyle(12), color = color)
                        }
                    }
                    Text(part.text.richAnnotated(), style = style, color = color)
                }
            }
        }
    }
}
