package com.silentpocket.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.silentpocket.app.R
import com.silentpocket.app.data.takeText
import com.silentpocket.app.data.Folder
import com.silentpocket.app.data.NoteHeader
import com.silentpocket.app.data.NoteLimits
import com.silentpocket.app.data.Notebook
import com.silentpocket.app.data.SortOrder
import com.silentpocket.app.data.path
import java.text.Collator
import java.text.DateFormat
import java.util.Date

@Composable
internal fun HomeScreen(
    state: Notebook?,
    failed: Boolean,
    onRetry: () -> Unit,
    newNote: () -> Unit,
    browse: () -> Unit,
    openNote: (String) -> Unit
) {
    PageColumn {
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.primaryContainer) {
            Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                BrandMark(Modifier.size(64.dp))
                Text(stringResource(R.string.local_notebook), style = MaterialTheme.typography.headlineMedium)
                Text(stringResource(R.string.home_intro), color = MaterialTheme.colorScheme.onPrimaryContainer)
                if (state != null) {
                    Text(
                        stringResource(R.string.count_notes, state.notes.count { it.trashedAt == null }) +
                            "  ·  " + stringResource(R.string.count_folders, state.folders.size),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                Button(newNote, enabled = state != null && !failed, modifier = Modifier.testTag("new-note")) {
                    Glyph(R.drawable.ic_plus, modifier = Modifier.padding(end = 8.dp).size(24.dp))
                    Text(stringResource(R.string.new_note))
                }
            }
        }
        if (failed) {
            NotebookFailure(onRetry)
        } else if (state == null) {
            LoadingPanel()
        } else {
            val recent = remember(state) {
                state.notes.filter { it.trashedAt == null }.sortedByDescending(NoteHeader::modifiedAt).take(4)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.recent_notes), Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge)
                TextButton(browse) { Text(stringResource(R.string.open_notes)) }
            }
            if (state.damaged > 0) DamagedRecords(state.damaged)
            if (recent.isEmpty()) EmptyPanel(R.drawable.ic_notes, stringResource(R.string.no_notes))
            for (note in recent) NoteCard(note, onOpen = { openNote(note.id) })
        }
    }
}

@Composable
internal fun NotesScreen(
    notebook: Notebook?,
    failed: Boolean,
    filter: NoteFilter,
    search: SearchResult,
    model: MainViewModel,
    newNote: (String?) -> Unit,
    openNote: (String) -> Unit
) {
    var dialog by remember { mutableStateOf<NotebookDialog?>(null) }
    val schedule = LocalSchedule.current
    val selection = remember(filter.scope, filter.folderId, filter.query) { Selection() }
    val folders = notebook?.folders.orEmpty()
    val currentFolder = folders.firstOrNull { it.id == filter.folderId }
    val inFolder = filter.scope == NoteScope.FOLDERS
    val inTrash = filter.scope == NoteScope.TRASH
    val locale = LocalConfiguration.current.locales[0]
    val query = filter.query.trim()
    val sorted = remember(notebook, filter, search, locale) {
        val pinned = compareBy<NoteHeader> { inTrash || !it.pinned }
        val ordered = when (filter.sort) {
            SortOrder.UPDATED -> pinned.thenByDescending(NoteHeader::modifiedAt)
            SortOrder.CREATED -> pinned.thenByDescending(NoteHeader::createdAt)
            SortOrder.TITLE -> {
                val collator = Collator.getInstance(locale)
                pinned.thenComparator { left, right -> collator.compare(left.title, right.title) }
            }
        }.thenBy(NoteHeader::id)
        notebook?.notes.orEmpty().filter {
            filter.includes(it) && (query.isBlank() || it.title.contains(query, ignoreCase = true) ||
                it.preview.contains(query, ignoreCase = true) || (search.query == query && it.id in search.ids))
        }.sortedWith(ordered)
    }
    val subfolders = remember(folders, inFolder, filter.folderId, query, locale) {
        if (!inFolder) emptyList() else {
            val collator = Collator.getInstance(locale)
            val readableIds = folders.mapTo(hashSetOf(), Folder::id)
            folders.filter {
                val parent = it.parentId?.takeIf(readableIds::contains)
                parent == filter.folderId && it.name.contains(query, ignoreCase = true)
            }.sortedWith { first, second -> collator.compare(first.name, second.name) }
        }
    }

    BackHandler(enabled = !selection.active && currentFolder != null && inFolder) { model.setFolder(currentFolder?.parentId) }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.widthIn(max = 780.dp).fillMaxWidth().padding(horizontal = 20.dp)) {
            SelectionBar(selection, remember(sorted) { sorted.map { it.id } }, inTrash, model::batch)
        }
        LazyColumn(
            Modifier.widthIn(max = 780.dp).fillMaxSize().padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (scope in NoteScope.entries) {
                        FilterChip(
                            selected = filter.scope == scope,
                            onClick = { model.setScope(scope) },
                            label = { Text(stringResource(scope.label())) },
                            modifier = Modifier.testTag("scope-${scope.name}")
                        )
                    }
                }
            }
            if (inFolder) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (currentFolder != null) BackButton { model.setFolder(currentFolder.parentId) }
                        Text(listLabel(currentFolder?.path(folders) ?: stringResource(R.string.root_folder)),
                            Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
            item {
                OutlinedTextField(
                    filter.query, model::setQuery, Modifier.fillMaxWidth().testTag("notes-search"),
                    label = { Text(stringResource(R.string.search_notes)) }, singleLine = true,
                    leadingIcon = { Glyph(R.drawable.ic_search) },
                    trailingIcon = if (filter.query.isEmpty()) null else ({
                        IconButton({ model.setQuery("") }) {
                            Glyph(R.drawable.ic_close, label = stringResource(R.string.clear_search))
                        }
                    }),
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false)
                )
            }
            item {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    SortMenu(filter.sort, model::setSort)
                    if (inFolder && notebook != null && !failed) {
                        OutlinedButton({ dialog = NotebookDialog.FolderName(null, filter.folderId) }) {
                            Text(stringResource(R.string.add_folder))
                        }
                    }
                    if ((filter.scope == NoteScope.ALL || inFolder) && notebook != null && !failed) {
                        Button({ newNote(filter.folderId) }, modifier = Modifier.testTag("new-note-list")) {
                            Text(stringResource(R.string.new_note))
                        }
                    }
                }
            }
            if (failed) item { NotebookFailure(model::retryNotebook) }
            else if (notebook == null) item { LoadingPanel() }
            else {
                if (notebook.damaged > 0) item { DamagedRecords(notebook.damaged) }
                if (search.running) item {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(R.string.searching), style = MaterialTheme.typography.bodySmall)
                }
                if (sorted.isEmpty() && subfolders.isEmpty() && !search.running) item {
                    val empty = when {
                        query.isNotEmpty() -> R.string.no_matches
                        inTrash -> R.string.no_trash
                        inFolder -> R.string.no_folder_items
                        filter.scope == NoteScope.FAVORITES -> R.string.no_favorites
                        else -> R.string.no_notes
                    }
                    EmptyPanel(if (inFolder) R.drawable.ic_folder else R.drawable.ic_notes, stringResource(empty))
                }
                items(subfolders, key = { "folder-${it.id}" }) { folder ->
                    FolderCard(folder, { model.setFolder(folder.id) },
                        rename = { dialog = NotebookDialog.FolderName(folder, folder.parentId) },
                        delete = { dialog = NotebookDialog.DeleteFolder(folder.id) })
                }
                items(sorted, key = { "note-${it.id}" }) { note ->
                    SelectableRecord(selection, note.id, note.title.ifBlank { stringResource(R.string.note_untitled) }) {
                        NoteCard(
                            note,
                            onOpen = if (selection.active) ({ selection.toggle(note.id) })
                                else if (inTrash) null else ({ openNote(note.id) }),
                            actions = { dismiss ->
                                if (inTrash) {
                                    MenuAction(R.string.restore_note, dismiss) { model.restore(note.id) }
                                    MenuAction(R.string.erase_note, dismiss) { dialog = NotebookDialog.Erase(note.id) }
                                } else {
                                    MenuAction(if (note.pinned) R.string.unpin_note else R.string.pin_note, dismiss) {
                                        model.pin(note.id)
                                    }
                                    MenuAction(
                                        if (note.favorite) R.string.unfavorite_note else R.string.favorite_note, dismiss
                                    ) { model.favorite(note.id) }
                                    MenuAction(R.string.schedule, dismiss) {
                                        schedule(com.silentpocket.app.reminders.noteKey(note.id))
                                    }
                                    MenuAction(R.string.move_note, dismiss) { dialog = NotebookDialog.Move(note.id) }
                                    MenuAction(R.string.trash_note, dismiss) { model.trash(note.id) }
                                }
                            }
                        )
                    }
                }
            }
            item { Box(Modifier.padding(5.dp)) }
        }
    }

    when (val active = dialog) {
        is NotebookDialog.FolderName -> FolderNameDialog(active.folder, onCancel = { dialog = null }) { name ->
            val old = active.folder
            if (old == null) model.addFolder(name, active.parent) else model.renameFolder(old.id, name)
            dialog = null
        }
        is NotebookDialog.DeleteFolder -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(stringResource(R.string.delete_folder)) },
            text = { Text(stringResource(R.string.delete_folder_body)) },
            confirmButton = { Button({ model.deleteFolder(active.id); dialog = null }) { Text(stringResource(R.string.delete_folder)) } },
            dismissButton = { TextButton({ dialog = null }) { Text(stringResource(R.string.cancel)) } }
        )
        is NotebookDialog.Move -> MoveNoteDialog(folders, { dialog = null }) { target ->
            model.move(active.id, target)
            dialog = null
        }
        is NotebookDialog.Erase -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(stringResource(R.string.erase_title)) },
            text = { Text(stringResource(R.string.erase_body)) },
            confirmButton = {
                Button(onClick = {
                    model.erase(active.id)
                    dialog = null
                }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError)
                ) { Text(stringResource(R.string.erase_note)) }
            },
            dismissButton = { TextButton({ dialog = null }) { Text(stringResource(R.string.cancel)) } }
        )
        null -> Unit
    }
}

@Composable
private fun NotebookFailure(retry: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        EmptyPanel(R.drawable.ic_notes, stringResource(R.string.storage_error))
        OutlinedButton(retry) { Text(stringResource(R.string.retry)) }
    }
}

@Composable
private fun DamagedRecords(count: Int) {
    Text(stringResource(R.string.damaged_records, count), Modifier.fillMaxWidth().padding(4.dp),
        color = MaterialTheme.colorScheme.error)
}

@Composable
private fun NoteCard(
    note: NoteHeader,
    onOpen: (() -> Unit)?,
    actions: (@Composable (dismiss: () -> Unit) -> Unit)? = null
) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.padding(start = 4.dp, end = if (actions == null) 4.dp else 2.dp),
            verticalAlignment = Alignment.CenterVertically) {
            val card: @Composable () -> Unit = {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 13.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(listLabel(note.title.ifBlank { stringResource(R.string.note_untitled) }),
                        style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (!LocalMask.current && note.preview.isNotBlank()) {
                        Text(note.preview, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val date = if (note.trashedAt == null) stringResource(R.string.modified_date, localDate(note.modifiedAt))
                        else stringResource(R.string.deleted_date, localDate(note.trashedAt))
                    val markers = listOfNotNull(
                        stringResource(R.string.pinned).takeIf { note.pinned && note.trashedAt == null },
                        stringResource(R.string.favorite).takeIf { note.favorite && note.trashedAt == null },
                        date
                    )
                    Text(markers.joinToString("  ·  "), style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (onOpen == null) {
                Box(Modifier.weight(1f)) { card() }
            } else {
                Surface(onClick = onOpen, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = MaterialTheme.shapes.large, content = card)
            }
            if (actions != null) ActionMenu(stringResource(R.string.note_menu), actions)
        }
    }
}

@Composable
private fun FolderCard(folder: Folder, open: () -> Unit, rename: () -> Unit, delete: () -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(onClick = open, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = MaterialTheme.shapes.large) {
                Row(Modifier.padding(15.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Glyph(R.drawable.ic_folder)
                    Text(listLabel(folder.name), style = MaterialTheme.typography.titleMedium)
                }
            }
            ActionMenu(stringResource(R.string.folder_menu)) { dismiss ->
                MenuAction(R.string.rename_folder, dismiss, rename)
                MenuAction(R.string.delete_folder, dismiss, delete)
            }
        }
    }
}

@Composable
private fun ActionMenu(label: String, items: @Composable (dismiss: () -> Unit) -> Unit) {
    var show by remember { mutableStateOf(false) }
    Box {
        IconButton({ show = true }) { Glyph(R.drawable.ic_more, label = label) }
        DropdownMenu(expanded = show, onDismissRequest = { show = false }) {
            items { show = false }
        }
    }
}

@Composable
private fun MenuAction(label: Int, dismiss: () -> Unit, action: () -> Unit) {
    DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = {
        dismiss()
        action()
    })
}

@Composable
private fun SortMenu(order: SortOrder, select: (SortOrder) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ expanded = true }) { Text(stringResource(R.string.sort)) }
        DropdownMenu(expanded, { expanded = false }) {
            for (candidate in SortOrder.entries) {
                DropdownMenuItem(text = { Text(stringResource(candidate.label())) }, onClick = {
                    expanded = false
                    select(candidate)
                }, trailingIcon = if (candidate == order) ({ Glyph(R.drawable.ic_check) }) else null)
            }
        }
    }
}

@Composable
private fun FolderNameDialog(folder: Folder?, onCancel: () -> Unit, onSave: (String) -> Unit) {
    var name by remember(folder?.id) { mutableStateOf(folder?.name.orEmpty()) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(if (folder == null) R.string.add_folder else R.string.rename_folder)) },
        text = {
            OutlinedTextField(name, { name = it.takeText(NoteLimits.FOLDER) }, Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.folder_name)) }, singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
        },
        confirmButton = {
            Button({ onSave(name.trim()) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onCancel) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable
private fun MoveNoteDialog(folders: List<Folder>, onCancel: () -> Unit, onMove: (String?) -> Unit) {
    val paths = remember(folders) {
        val index = folders.associateBy(Folder::id)
        folders.map { it.id to it.path(index) }.sortedBy { it.second }
    }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.move_note)) },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                item {
                    TextButton({ onMove(null) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.no_folder)) }
                }
                items(paths, key = { it.first }) { (id, path) ->
                    TextButton({ onMove(id) }, Modifier.fillMaxWidth()) { Text(path) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onCancel) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable
internal fun localDate(time: Long): String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(time, locale) { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, locale)
        .format(Date(time)) }
}

private sealed interface NotebookDialog {
    data class FolderName(val folder: Folder?, val parent: String?) : NotebookDialog
    data class DeleteFolder(val id: String) : NotebookDialog
    data class Move(val id: String) : NotebookDialog
    data class Erase(val id: String) : NotebookDialog
}

private fun NoteScope.label(): Int = when (this) {
    NoteScope.ALL -> R.string.notes
    NoteScope.FOLDERS -> R.string.folders
    NoteScope.FAVORITES -> R.string.favorites
    NoteScope.TRASH -> R.string.trash
}

private fun SortOrder.label(): Int = when (this) {
    SortOrder.UPDATED -> R.string.sort_updated
    SortOrder.CREATED -> R.string.sort_created
    SortOrder.TITLE -> R.string.sort_title
}
