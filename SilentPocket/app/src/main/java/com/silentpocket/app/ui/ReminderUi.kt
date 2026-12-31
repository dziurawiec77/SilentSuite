package com.silentpocket.app.ui

import android.Manifest
import android.app.NotificationManager
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.silentpocket.app.R
import com.silentpocket.app.data.Notebook
import com.silentpocket.app.reminders.*
import com.silentpocket.app.vault.VaultContents

internal val LocalSchedule = staticCompositionLocalOf<(String) -> Unit> { {} }

@Composable
internal fun ReminderHost(
    model: MainViewModel, book: Notebook?, vault: VaultContents?,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val reminders by model.reminders.collectAsStateWithLifecycle()
    val agenda by model.showAgenda.collectAsStateWithLifecycle()
    var target by remember { mutableStateOf<String?>(null) }
    var disabled by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        disabled = !allowed
        if (allowed) model.refreshReminders()
    }
    CompositionLocalProvider(LocalSchedule provides { ref: String -> target = ref }, content = content)
    val ref = target
    if (ref != null) {
        val existing = reminders.firstOrNull { it.ref == ref }
        val choices = listOf(15 to R.string.after_quarter, 60 to R.string.after_hour,
            1440 to R.string.after_day, 10080 to R.string.after_week, 43200 to R.string.after_month)
        AlertDialog(
            onDismissRequest = { target = null },
            title = { Text(stringResource(R.string.schedule)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (existing != null) Text(localDate(existing.due))
                    Text(stringResource(R.string.time_hint), style = MaterialTheme.typography.bodyMedium)
                    for ((minutes, label) in choices) {
                        TextButton({
                            model.setReminder(ref, System.currentTimeMillis() + minutes * 60_000L)
                            target = null
                            if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                                    != PackageManager.PERMISSION_GRANTED) {
                                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                val manager = context.getSystemService(NotificationManager::class.java)
                                disabled = manager?.areNotificationsEnabled() != true ||
                                    manager.getNotificationChannel("private_reminders")?.importance == NotificationManager.IMPORTANCE_NONE
                            }
                        }, Modifier.fillMaxWidth()) { Text(stringResource(label)) }
                    }
                    if (existing != null) {
                        OutlinedButton({ model.setReminder(ref, null); target = null }) {
                            Text(stringResource(R.string.remove_alert))
                        }
                    }
                }
            },
            confirmButton = { TextButton({ target = null }) { Text(stringResource(R.string.cancel)) } }
        )
    } else if (agenda) {
        val untitled = stringResource(R.string.note_untitled)
        val missing = stringResource(R.string.item_unavailable)
        val backup = stringResource(R.string.remind_backup)
        val names = remember(book, vault, backup, untitled, reminders) {
            val wanted = reminders.mapTo(hashSetOf()) { it.ref }
            buildMap {
                put(BACKUP_KEY, backup)
                book?.notes?.forEach { if (noteKey(it.id) in wanted) put(noteKey(it.id), it.title.ifBlank { untitled }) }
                vault?.files?.forEach { if (fileKey(it.id) in wanted) put(fileKey(it.id), it.name) }
            }
        }
        AlertDialog(
            onDismissRequest = { model.showAgenda.value = false },
            title = { Text(stringResource(R.string.reminders)) },
            text = {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                    if (reminders.isEmpty()) item { Text(stringResource(R.string.no_alerts)) }
                    items(reminders, key = { it.ref }) { item ->
                        TextButton({ target = item.ref }, Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth()) {
                                Text(listLabel(names[item.ref] ?: missing), style = MaterialTheme.typography.titleMedium)
                                Text(localDate(item.due))
                            }
                        }
                    }
                    item {
                        OutlinedButton({ target = BACKUP_KEY }) { Text(backup) }
                    }
                }
            },
            confirmButton = { TextButton({ model.showAgenda.value = false }) { Text(stringResource(R.string.done)) } }
        )
    }
    if (disabled) AlertDialog(
        onDismissRequest = { disabled = false }, text = { Text(stringResource(R.string.alerts_disabled)) },
        confirmButton = { TextButton({ disabled = false }) { Text(stringResource(R.string.done)) } }
    )
}
