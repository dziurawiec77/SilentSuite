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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.silentpocket.app.R
import com.silentpocket.app.data.Folder
import com.silentpocket.app.data.NoteLimits
import com.silentpocket.app.data.path
import com.silentpocket.app.data.takeText
import com.silentpocket.app.vault.VAULT_NAME_LIMIT
import com.silentpocket.app.vault.VaultItem
import com.silentpocket.app.vault.VaultScope
import com.silentpocket.app.vault.VaultSort
import java.text.Collator

@Composable
internal fun VaultScreen(
    state: VaultUi,
    model: VaultViewModel,
    preview: (VaultItem) -> Unit,
    scanner: (String?) -> Unit,
    backups: () -> Unit,
    information: () -> Unit
) {
    var dialog by remember { mutableStateOf<VaultDialog?>(null) }
    val selection = remember(state.scope, state.folder, state.query) { Selection() }
    val schedule = LocalSchedule.current
    val contents = state.contents
    val folders = contents?.folders.orEmpty()
    val folderIndex = remember(folders) { folders.associateBy(Folder::id) }
    val current = state.folder?.let(folderIndex::get)
    val parent = current?.parentId?.takeIf(folderIndex::containsKey)
    val inFolders = state.scope == VaultScope.FOLDERS
    val trash = state.scope == VaultScope.TRASH
    val locale = LocalConfiguration.current.locales[0]
    val query = state.query.trim()
    val files = remember(contents, state.scope, state.folder, state.order, query, locale) {
        val collation = Collator.getInstance(locale)
        val comparator = when (state.order) {
            VaultSort.MODIFIED -> compareByDescending(VaultItem::modified)
            VaultSort.CREATED -> compareByDescending(VaultItem::created)
            VaultSort.SIZE -> compareByDescending(VaultItem::size)
            VaultSort.NAME -> Comparator<VaultItem> { a, b -> collation.compare(a.name, b.name) }
        }.thenBy(VaultItem::id)
        contents?.files.orEmpty().filter { item ->
            val scoped = when (state.scope) {
                VaultScope.FILES -> item.trashed == null
                VaultScope.FAVORITES -> item.trashed == null && item.favorite
                VaultScope.FOLDERS -> item.trashed == null &&
                    item.folderId?.takeIf(folderIndex::containsKey) == state.folder
                VaultScope.TRASH -> item.trashed != null
            }
            scoped && item.name.contains(query, ignoreCase = true)
        }.sortedWith(comparator)
    }
    val children = remember(folders, inFolders, state.folder, query, locale) {
        if (!inFolders) emptyList() else {
            val collation = Collator.getInstance(locale)
            folders.filter { it.parentId?.takeIf(folderIndex::containsKey) == state.folder &&
                it.name.contains(query, ignoreCase = true) }
                .sortedWith { a, b -> collation.compare(a.name, b.name) }
        }
    }

    BackHandler(!selection.active && inFolders && current != null) { model.folder(parent) }
    Column(Modifier.fillMaxSize().testTag("vault-screen"), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.widthIn(max = 780.dp).fillMaxWidth().padding(horizontal = 20.dp)) {
            SelectionBar(selection, remember(files) { files.map { it.id } }, trash, model::batch)
        }
        LazyColumn(
            Modifier.widthIn(max = 780.dp).fillMaxSize().padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                VaultActions(state, model, scanner, backups, information)
            }
            item {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (scope in VaultScope.entries) {
                        FilterChip(
                            selected = state.scope == scope,
                            onClick = { model.selectScope(scope) },
                            label = { Text(stringResource(scope.label())) },
                            modifier = Modifier.testTag("vault-scope-${scope.name}")
                        )
                    }
                }
            }
            if (inFolders) item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (current != null) BackButton { model.folder(parent) }
                    Text(listLabel(current?.path(folderIndex) ?: stringResource(R.string.root_folder)), Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium)
                }
            }
            item {
                OutlinedTextField(
                    state.query, model::search, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.vault_search)) },
                    leadingIcon = { Glyph(R.drawable.ic_search) },
                    trailingIcon = if (state.query.isEmpty()) null else ({
                        IconButton({ model.search("") }) {
                            Glyph(R.drawable.ic_close, label = stringResource(R.string.clear_search))
                        }
                    }),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false)
                )
            }
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VaultSortChooser(state.order, model::sort)
                    if (inFolders && contents != null && !state.failed) {
                        OutlinedButton({ dialog = VaultDialog.FolderName(null, state.folder) }) {
                            Text(stringResource(R.string.add_folder))
                        }
                    }
                }
            }
            if (state.failed) {
                item {
                    EmptyPanel(R.drawable.ic_safe, stringResource(R.string.vault_error))
                    TextButton(onClick = model::reload) { Text(stringResource(R.string.retry)) }
                }
            } else if (contents == null) {
                item { LoadingPanel() }
            } else {
                if (contents.damaged > 0) item {
                    Text(stringResource(R.string.damaged_records, contents.damaged),
                        color = MaterialTheme.colorScheme.error)
                }
                if (files.isEmpty() && children.isEmpty()) item {
                    val label = when {
                        query.isNotEmpty() -> R.string.no_matches
                        trash -> R.string.no_trash
                        inFolders -> R.string.no_folder_items
                        state.scope == VaultScope.FAVORITES -> R.string.vault_no_favorites
                        else -> R.string.vault_empty
                    }
                    EmptyPanel(R.drawable.ic_safe, stringResource(label))
                }
                items(children, key = { "vault-folder-${it.id}" }) { folder ->
                    VaultCard(
                        folder.name, null, R.drawable.ic_folder, R.string.folder_menu,
                        open = { model.folder(folder.id) }
                    ) { dismiss ->
                        VaultMenuItem(R.string.rename_folder, dismiss) {
                            dialog = VaultDialog.FolderName(folder, folder.parentId)
                        }
                        VaultMenuItem(R.string.delete_folder, dismiss) { dialog = VaultDialog.DeleteFolder(folder.id) }
                    }
                }
                items(files, key = { "vault-file-${it.id}" }) { file ->
                    val date = file.trashed ?: file.modified
                    val detail = readableBytes(file.size) + "  ·  " + localDate(date)
                    SelectableRecord(selection, file.id, file.name) {
                        VaultCard(file.name, detail, R.drawable.ic_notes, R.string.vault_menu,
                            open = { if (selection.active) selection.toggle(file.id) else dialog = VaultDialog.Details(file) }) { dismiss ->
                            if (!trash) {
                                if (file.previewable) VaultMenuItem(R.string.vault_preview, dismiss) { preview(file) }
                                VaultMenuItem(R.string.schedule, dismiss) {
                                    schedule(com.silentpocket.app.reminders.fileKey(file.id))
                                }
                                VaultMenuItem(R.string.vault_rename, dismiss) { dialog = VaultDialog.Rename(file) }
                                VaultMenuItem(R.string.vault_move, dismiss) { dialog = VaultDialog.Target(file, false) }
                                VaultMenuItem(R.string.vault_copy, dismiss) { dialog = VaultDialog.Target(file, true) }
                                VaultMenuItem(if (file.favorite) R.string.unfavorite_note else R.string.favorite_note, dismiss) {
                                    model.favorite(file.id)
                                }
                                VaultMenuItem(R.string.vault_export, dismiss) { dialog = VaultDialog.Export(file) }
                                VaultMenuItem(R.string.vault_to_trash, dismiss) { model.trash(file.id) }
                            } else {
                                VaultMenuItem(R.string.restore_note, dismiss) { model.restore(file.id) }
                                VaultMenuItem(R.string.erase_note, dismiss) { dialog = VaultDialog.Erase(file) }
                            }
                        }
                    }
                }
            }
            item { Box(Modifier.padding(6.dp)) }
        }
    }

    val close = { dialog = null }
    when (val shown = dialog) {
        is VaultDialog.Rename -> NameVaultDialog(R.string.vault_rename, R.string.vault_name,
            shown.item.name, VAULT_NAME_LIMIT, close) {
            model.rename(shown.item.id, it)
            close()
        }
        is VaultDialog.FolderName -> NameVaultDialog(
            if (shown.item == null) R.string.add_folder else R.string.rename_folder,
            R.string.folder_name, shown.item?.name.orEmpty(), NoteLimits.FOLDER, close
        ) {
            if (shown.item == null) model.addFolder(it, shown.parent) else model.renameFolder(shown.item.id, it)
            close()
        }
        is VaultDialog.DeleteFolder -> AlertDialog(
            onDismissRequest = close,
            title = { Text(stringResource(R.string.delete_folder)) },
            text = { Text(stringResource(R.string.delete_folder_body)) },
            confirmButton = { Button({ model.deleteFolder(shown.id); close() }) { Text(stringResource(R.string.delete_folder)) } },
            dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } }
        )
        is VaultDialog.Target -> VaultTargetDialog(shown.copy, folderIndex, close) {
            if (shown.copy) model.copy(shown.item.id, it) else model.move(shown.item.id, it)
            close()
        }
        is VaultDialog.Erase -> AlertDialog(
            onDismissRequest = close,
            title = { Text(stringResource(R.string.vault_erase_prompt)) },
            text = { Text(stringResource(R.string.vault_erase_copy)) },
            confirmButton = {
                Button(onClick = {
                    model.erase(shown.item.id)
                    close()
                }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError)
                ) { Text(stringResource(R.string.erase_note)) }
            },
            dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } }
        )
        is VaultDialog.Export -> AlertDialog(
            onDismissRequest = close,
            title = { Text(stringResource(R.string.vault_export_title)) },
            text = { Text(stringResource(R.string.vault_export_body)) },
            confirmButton = {
                Button(onClick = {
                    val file = shown.item
                    val extension = file.name.substringAfterLast('.', "")
                        .takeIf { it.length in 1..10 && it.all { c -> c.isLetterOrDigit() && c.code < 128 } }
                        .orEmpty()
                    model.request(PickerRequest.Export(file.id, file.mime, extension))
                    close()
                }) { Text(stringResource(R.string.vault_export)) }
            },
            dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } }
        )
        is VaultDialog.Details -> VaultDetails(shown.item, close, preview = {
            close()
            preview(shown.item)
        })
        null -> Unit
    }
}

@Composable
private fun VaultActions(
    state: VaultUi, model: VaultViewModel, scanner: (String?) -> Unit, backups: () -> Unit, info: () -> Unit
) {
    val root = state.folder
    val canAdd = state.contents != null && !state.failed && state.scope != VaultScope.TRASH
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { model.request(PickerRequest.Import(root, photos = false)) },
                enabled = canAdd, modifier = Modifier.testTag("vault-import")
            ) { Text(stringResource(R.string.vault_import)) }
            OutlinedButton(
                onClick = { model.request(PickerRequest.Import(root, photos = true)) }, enabled = canAdd
            ) { Text(stringResource(R.string.vault_photos)) }
        }
        Text(stringResource(R.string.long_work_warning), style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            TextButton({ scanner(root) }, enabled = canAdd) { Text(stringResource(R.string.vault_scan)) }
            TextButton(backups) { Text(stringResource(R.string.vault_backup)) }
            TextButton(info) { Text(stringResource(R.string.vault_info)) }
        }
    }
}

@Composable
private fun VaultCard(
    name: String, subtitle: String?, icon: Int, menuLabel: Int, open: () -> Unit,
    actions: @Composable (dismiss: () -> Unit) -> Unit
) {
    var show by remember { mutableStateOf(false) }
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(onClick = open, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = MaterialTheme.shapes.large) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                    Glyph(icon)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(listLabel(name), maxLines = 2, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium)
                        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Box {
                IconButton({ show = true }) { Glyph(R.drawable.ic_more, label = stringResource(menuLabel)) }
                DropdownMenu(show, { show = false }) { actions { show = false } }
            }
        }
    }
}

@Composable
private fun VaultDetails(item: VaultItem, close: () -> Unit, preview: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text(item.name, maxLines = 3, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.vault_type_value, item.mime))
                Text(stringResource(R.string.vault_size_value, readableBytes(item.size)))
                Text(stringResource(R.string.created_date, localDate(item.created)))
                Text(stringResource(R.string.modified_date, localDate(item.modified)))
                if (!item.previewable) Text(stringResource(R.string.vault_preview_unsupported))
            }
        },
        confirmButton = {
            if (item.previewable && item.trashed == null) {
                TextButton(preview) { Text(stringResource(R.string.vault_preview)) }
            }
        },
        dismissButton = { TextButton(close) { Text(stringResource(R.string.done)) } }
    )
}

@Composable
private fun VaultMenuItem(title: Int, dismiss: () -> Unit, action: () -> Unit) {
    DropdownMenuItem(text = { Text(stringResource(title)) }, onClick = {
        dismiss()
        action()
    })
}

@Composable
private fun VaultSortChooser(order: VaultSort, update: (VaultSort) -> Unit) {
    var show by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ show = true }) { Text(stringResource(R.string.sort)) }
        DropdownMenu(show, { show = false }) {
            for (option in VaultSort.entries) {
                DropdownMenuItem(text = { Text(stringResource(option.label())) },
                    trailingIcon = if (option == order) ({ Glyph(R.drawable.ic_check) }) else null,
                    onClick = {
                        show = false
                        update(option)
                    })
            }
        }
    }
}

@Composable
private fun NameVaultDialog(
    title: Int, label: Int, initial: String, maximum: Int, close: () -> Unit, accept: (String) -> Unit
) {
    var name by remember(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(title)) },
        text = {
            OutlinedTextField(name, { name = it.takeText(maximum) }, singleLine = true,
                label = { Text(stringResource(label)) }, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
        },
        confirmButton = { Button({ accept(name) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable
private fun VaultTargetDialog(copy: Boolean, folders: Map<String, Folder>, close: () -> Unit, accept: (String?) -> Unit) {
    val names = remember(folders) { folders.values.map { it.id to it.path(folders) }.sortedBy { it.second } }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(if (copy) R.string.vault_copy else R.string.vault_move)) },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                item {
                    TextButton({ accept(null) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.no_folder)) }
                }
                items(names, key = { it.first }) { entry ->
                    TextButton({ accept(entry.first) }, Modifier.fillMaxWidth()) { Text(entry.second) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable
internal fun readableBytes(size: Long): String =
    android.text.format.Formatter.formatShortFileSize(LocalContext.current, size)

private sealed interface VaultDialog {
    data class FolderName(val item: Folder?, val parent: String?) : VaultDialog
    data class DeleteFolder(val id: String) : VaultDialog
    data class Rename(val item: VaultItem) : VaultDialog
    data class Target(val item: VaultItem, val copy: Boolean) : VaultDialog
    data class Erase(val item: VaultItem) : VaultDialog
    data class Export(val item: VaultItem) : VaultDialog
    data class Details(val item: VaultItem) : VaultDialog
}

private fun VaultScope.label(): Int = when (this) {
    VaultScope.FILES -> R.string.vault_files
    VaultScope.FOLDERS -> R.string.folders
    VaultScope.FAVORITES -> R.string.favorites
    VaultScope.TRASH -> R.string.trash
}

private fun VaultSort.label(): Int = when (this) {
    VaultSort.MODIFIED -> R.string.sort_updated
    VaultSort.CREATED -> R.string.sort_created
    VaultSort.NAME -> R.string.vault_sort_name
    VaultSort.SIZE -> R.string.vault_sort_size
}
