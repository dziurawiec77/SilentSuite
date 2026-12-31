package com.silentpocket.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.silentpocket.app.R
import com.silentpocket.app.data.BatchAction

internal class Selection {
    var active by mutableStateOf(false)
    var ids by mutableStateOf(emptySet<String>())

    fun toggle(id: String) {
        ids = if (id in ids) ids - id else ids + id
    }

    fun close() {
        active = false
        ids = emptySet()
    }
}

@Composable
internal fun SelectionBar(
    state: Selection, visible: List<String>, trash: Boolean,
    submit: (Set<String>, BatchAction) -> Unit
) {
    var confirm by remember(state) { mutableStateOf(false) }
    val selected = remember(state.ids, visible) { state.ids.intersect(visible.toSet()) }
    BackHandler(state.active) { state.close() }
    fun perform(action: BatchAction) {
        if (selected.isNotEmpty()) submit(selected, action)
        confirm = false
        state.close()
    }
    if (state.active) {
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.selected_count, selected.size), Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium)
                TextButton({ state.close() }) { Text(stringResource(R.string.cancel)) }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ state.ids = visible.toSet() }) { Text(stringResource(R.string.select_all)) }
                if (trash) {
                    Button({ perform(BatchAction.RESTORE) }, enabled = selected.isNotEmpty()) {
                        Text(stringResource(R.string.restore_note))
                    }
                } else {
                    Button({ perform(BatchAction.STAR) }, enabled = selected.isNotEmpty()) {
                        Text(stringResource(R.string.favorite_note))
                    }
                    OutlinedButton({ perform(BatchAction.UNSTAR) }, enabled = selected.isNotEmpty()) {
                        Text(stringResource(R.string.unfavorite_note))
                    }
                    OutlinedButton({ confirm = true }, enabled = selected.isNotEmpty()) {
                        Text(stringResource(R.string.batch_trash))
                    }
                }
            }
        }
    } else if (visible.isNotEmpty()) {
        TextButton({ state.active = true }, Modifier.testTag("batch-select")) { Text(stringResource(R.string.select_many)) }
    }
    if (confirm && state.active) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(stringResource(R.string.batch_confirm, selected.size)) },
        confirmButton = { Button({ perform(BatchAction.TRASH) }) { Text(stringResource(R.string.batch_trash)) } },
        dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable
internal fun SelectableRecord(state: Selection, id: String, title: String, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (state.active) {
            val label = stringResource(R.string.select_one, listLabel(title))
            Checkbox(id in state.ids, { state.toggle(id) }, Modifier.semantics { contentDescription = label })
        }
        Box(Modifier.weight(1f)) { content() }
    }
}
