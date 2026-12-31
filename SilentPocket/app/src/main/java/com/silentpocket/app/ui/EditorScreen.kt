package com.silentpocket.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.silentpocket.app.R
import com.silentpocket.app.data.NoteFormat
import com.silentpocket.app.data.NoteFormatting
import com.silentpocket.app.data.NoteHeader
import com.silentpocket.app.data.NoteLimits

@Composable
internal fun EditorScreen(editor: Editor, header: NoteHeader?, model: MainViewModel, close: () -> Unit) {
    BackHandler { model.finishEditor(close) }
    var body by remember(editor.draft.id) {
        mutableStateOf(TextFieldValue(editor.draft.body, TextRange(editor.draft.body.length)))
    }
    var preview by remember(editor.draft.id) { mutableStateOf(false) }
    fun update(next: TextFieldValue) {
        if (next.text.length <= NoteLimits.BODY) {
            body = next
            model.editBody(next.text)
        }
    }

    PageColumn {
        OutlinedTextField(
            editor.draft.title, model::editTitle, Modifier.fillMaxWidth().testTag("note-title"),
            label = { Text(stringResource(R.string.title_label)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false)
        )
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.padding(8.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { preview = !preview }, modifier = Modifier.testTag("note-preview")) {
                        Text(stringResource(if (preview) R.string.editor_write else R.string.editor_preview))
                    }
                    if (!preview) {
                        for (format in NoteFormat.entries) {
                            TextButton(onClick = {
                                val applied = NoteFormatting.apply(body.text, body.selection.start,
                                    body.selection.end, format)
                                update(TextFieldValue(applied.text, TextRange(applied.start, applied.end)))
                            }) { Text(stringResource(format.label())) }
                        }
                    }
                }
            }
        }
        if (preview) {
            Preview(body.text) { line ->
                val updated = NoteFormatting.toggle(body.text, line)
                update(TextFieldValue(updated, TextRange(body.selection.end.coerceAtMost(updated.length))))
            }
        } else {
            OutlinedTextField(
                body, ::update, Modifier.fillMaxWidth().heightIn(min = 220.dp).testTag("note-body"),
                label = { Text(stringResource(R.string.body_label)) },
                minLines = 8, maxLines = 18,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false)
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val status = when {
                editor.saveFailed -> R.string.save_error
                editor.savedRevision != editor.revision -> R.string.saving_changes
                editor.exists -> R.string.saved
                else -> R.string.draft_ready
            }
            if (editor.exists && status == R.string.saved) Glyph(R.drawable.ic_check, modifier = Modifier.size(19.dp))
            Text(stringResource(status), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                color = if (editor.saveFailed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            if (editor.saveFailed) {
                TextButton(onClick = model::retrySave) { Text(stringResource(R.string.retry)) }
            }
        }
        val selection = body.selection
        CopyAction(if (selection.collapsed) body.text else body.text.substring(selection.min, selection.max),
            if (selection.collapsed) R.string.copy_body else R.string.copy_selection)
        if (header != null) {
            val schedule = LocalSchedule.current
            TextButton({ schedule(com.silentpocket.app.reminders.noteKey(header.id)) }) {
                Text(stringResource(R.string.schedule))
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.created_date, localDate(header.createdAt)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.modified_date, localDate(header.modifiedAt)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Preview(body: String, onToggle: (Int) -> Unit) {
    val lines = remember(body) { body.split('\n') }
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)) {
            if (body.isBlank()) item { Text(stringResource(R.string.empty_preview)) }
            else itemsIndexed(lines) { index, line ->
                when {
                    line.startsWith("- [ ] ") || line.startsWith("- [x] ") -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(line.startsWith("- [x] "), onCheckedChange = { onToggle(index) },
                                modifier = Modifier.semantics { contentDescription = line.drop(6) })
                            Text(inlineText(line.drop(6)), Modifier.weight(1f))
                        }
                    }

                    line.startsWith("- ") -> Text(inlineText("•  " + line.drop(2)))
                    line.startsWith("# ") -> Text(inlineText(line.drop(2)), style = MaterialTheme.typography.titleLarge)
                    else -> Text(inlineText(line))
                }
            }
        }
    }
}

private val inlineMarkers = Regex("\\*\\*([^*]+)\\*\\*|_([^_]+)_")

private fun inlineText(line: String) = buildAnnotatedString {
    var position = 0
    for (match in inlineMarkers.findAll(line)) {
        append(line.substring(position, match.range.first))
        val bold = match.groups[1]?.value
        if (bold != null) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(bold) }
        else withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(match.groupValues[2]) }
        position = match.range.last + 1
    }
    append(line.substring(position))
}

private fun NoteFormat.label(): Int = when (this) {
    NoteFormat.BOLD -> R.string.bold
    NoteFormat.ITALIC -> R.string.italic
    NoteFormat.HEADING -> R.string.heading
    NoteFormat.LIST -> R.string.bullets
    NoteFormat.CHECKLIST -> R.string.checklist
}
