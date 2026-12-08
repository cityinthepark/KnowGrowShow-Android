package com.stoneofhope.stoneofhope.ui.notes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.stoneofhope.stoneofhope.R
import com.stoneofhope.stoneofhope.ui.theme.AppTheme

/**
 * iOS `VerseSectionTitleView`: the header above an outline section's first verse. A tap edits the title, and a
 * section without one offers to add it.
 */
@Composable
fun SectionTitle(noteId: String, title: String, onSave: (String) -> Unit) {
    val c = AppTheme.colors
    var editing by rememberSaveable(noteId) { mutableStateOf(false) }
    var draft by rememberSaveable(noteId) { mutableStateOf("") }
    val edit = { draft = title; editing = true }
    if (title.isNotEmpty()) {
        Surface(
            onClick = edit, shape = RoundedCornerShape(10.dp), color = c.blue20, contentColor = c.blue100,
            modifier = Modifier.fillMaxWidth().testTag("sectionTitle_$noteId"),
        ) {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(title, style = textStyle(17, weight = FontWeight.SemiBold), color = c.blue100, modifier = Modifier.weight(1f))
                Icon(Icons.Outlined.Edit, stringResource(R.string.subtitle_edit), tint = c.blue100.copy(alpha = 0.6f), modifier = Modifier.size(14.dp))
            }
        }
    } else {
        Row(
            Modifier.clickable(onClick = edit).padding(vertical = 4.dp).testTag("sectionTitleAdd_$noteId"),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(Icons.Filled.Add, null, tint = c.neutral90, modifier = Modifier.size(14.dp))
            Text(stringResource(R.string.subtitle_add), style = textStyle(12), color = c.neutral90)
        }
    }
    if (editing) {
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text(stringResource(R.string.subtitle)) },
            text = { OutlinedTextField(draft, { draft = it }, modifier = Modifier.testTag("sectionTitleField")) },
            confirmButton = {
                TextButton(onClick = { editing = false; onSave(draft) }, modifier = Modifier.testTag("sectionTitleSave")) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
