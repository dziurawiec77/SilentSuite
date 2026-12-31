package com.silentpocket.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.silentpocket.app.R
import com.silentpocket.app.backup.RestoreMode
import com.silentpocket.app.backup.BackupCheck
import com.silentpocket.app.backup.BackupRecordKind
import com.silentpocket.app.data.UserSettings
import com.silentpocket.app.data.takeText
import kotlinx.coroutines.delay

@Composable
internal fun BackupScreen(state: VaultUi, model: VaultViewModel, settings: UserSettings) {
    PageColumn {
        val schedule = LocalSchedule.current
        OutlinedButton({ schedule(com.silentpocket.app.reminders.BACKUP_KEY) }, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.remind_backup))
        }
        Text(stringResource(R.string.backup_explainer), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.long_work_warning), style = MaterialTheme.typography.bodyMedium)
        Button(
            { model.request(PickerRequest.MakeBackup) }, Modifier.fillMaxWidth().testTag("backup-create")
        ) { Text(stringResource(R.string.backup_create)) }
        OutlinedButton(
            { model.request(PickerRequest.ReadBackup) }, Modifier.fillMaxWidth().testTag("backup-restore")
        ) { Text(stringResource(R.string.backup_restore)) }
        OutlinedButton({ model.request(PickerRequest.VerifyBackup) }, Modifier.fillMaxWidth().testTag("backup-verify")) {
            Text(stringResource(R.string.backup_verify))
        }
        OutlinedButton({ model.request(PickerRequest.MakeRescue) }, Modifier.fillMaxWidth().testTag("backup-rescue")) {
            Text(stringResource(R.string.backup_rescue))
        }
        state.backupProblem?.let { problem ->
            val kind = when (problem.kind) {
                BackupRecordKind.NOTE -> R.string.notes
                BackupRecordKind.FILE -> R.string.vault
                BackupRecordKind.NOTE_FOLDER, BackupRecordKind.VAULT_FOLDER -> R.string.folders
            }
            Text(stringResource(R.string.backup_problem_record, stringResource(kind),
                listLabel(listOfNotNull(problem.label?.takeIf { it.isNotBlank() }, problem.id)
                    .joinToString(" / ").ifBlank { "—" })),
                color = MaterialTheme.colorScheme.error)
            Text(stringResource(R.string.backup_rescue_body))
        }
        state.backupFeedback?.let { feedback ->
            val summary = feedback.summary
            Text(stringResource(when (feedback.check) {
                BackupCheck.VERIFIED -> if (summary.rescue) R.string.backup_rescue_verified else R.string.backup_verified
                BackupCheck.INVALID -> R.string.backup_invalid_saved
                BackupCheck.SAVED_UNVERIFIED -> R.string.backup_saved_unverified
            }), style = MaterialTheme.typography.titleMedium)
            if (summary.rescue) Text(stringResource(R.string.backup_rescue_counts, summary.omitted, summary.relocated),
                color = MaterialTheme.colorScheme.error)
            Text(stringResource(R.string.backup_counts, summary.notes, summary.files, summary.noteFolders + summary.vaultFolders))
            if (summary.preferences.autoLock != settings.autoLock || summary.preferences.secureWindow != settings.secureWindow) {
                Text(stringResource(R.string.backup_protection_diff,
                    stringResource(summary.preferences.autoLock.label()), stringResource(settings.autoLock.label()),
                    stringResource(if (summary.preferences.secureWindow) R.string.protection_on else R.string.protection_off),
                    stringResource(if (settings.secureWindow) R.string.protection_on else R.string.protection_off)))
                Text(stringResource(R.string.backup_protection_manual))
            }
        }
    }
    val choice = state.backup
    if (choice != null) BackupPasswordDialog(choice, model)
}

@Composable
private fun BackupPasswordDialog(choice: BackupChoice, model: VaultViewModel) {
    var password by remember(choice, LocalSecretEpoch.current) { mutableStateOf("") }
    var repeated by remember(choice, LocalSecretEpoch.current) { mutableStateOf("") }
    var mode by remember(choice) { mutableStateOf(RestoreMode.MERGE) }
    var confirmation by remember(choice, LocalSecretEpoch.current) { mutableStateOf(false) }
    val lastMessage by model.message.collectAsStateWithLifecycle()
    val valid = password.length in 12..128 && password.any { !it.isWhitespace() } &&
        (choice.reading || password == repeated)

    fun proceed() {
        val secret = password.toCharArray()
        password = ""
        repeated = ""
        model.runBackup(secret, mode)
    }

    if (confirmation) {
        AlertDialog(
            onDismissRequest = { confirmation = false },
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            title = { Text(stringResource(if (choice.rescue) R.string.backup_rescue else R.string.backup_confirm_replace)) },
            text = { Text(stringResource(if (choice.rescue) R.string.backup_rescue_body else R.string.backup_confirm_body)) },
            confirmButton = {
                Button(onClick = ::proceed, colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError
                )) { Text(stringResource(if (choice.rescue) R.string.backup_rescue else R.string.backup_replace)) }
            },
            dismissButton = { TextButton({ confirmation = false }) { Text(stringResource(R.string.cancel)) } }
        )
    } else {
        AlertDialog(
            onDismissRequest = model::cancelBackup,
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            title = { Text(stringResource(when {
                choice.restoring -> R.string.backup_restore
                choice.checking -> R.string.backup_verify
                choice.rescue -> R.string.backup_rescue
                else -> R.string.backup_create
            })) },
            text = {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    BackupSecretField(password, { password = it }, R.string.backup_password)
                    if (choice.reading && lastMessage == R.string.backup_wrong_password) {
                        Text(stringResource(R.string.backup_wrong_password), color = MaterialTheme.colorScheme.error)
                    }
                    if (choice.restoring) {
                        for (option in RestoreMode.entries) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = option == mode, onClick = { mode = option })
                                TextButton({ mode = option }, modifier = Modifier.weight(1f)) {
                                    Text(stringResource(if (option == RestoreMode.MERGE) R.string.backup_merge
                                        else R.string.backup_replace))
                                }
                            }
                        }
                    } else if (!choice.checking) {
                        BackupSecretField(repeated, { repeated = it }, R.string.backup_confirm_password)
                        Text(stringResource(R.string.backup_password_rules))
                        Text(stringResource(R.string.backup_password_required))
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (choice.rescue || (choice.restoring && mode == RestoreMode.REPLACE)) confirmation = true else proceed()
                }, enabled = valid) {
                    Text(stringResource(when {
                        choice.restoring -> R.string.backup_apply
                        choice.checking -> R.string.backup_verify
                        else -> R.string.save
                    }))
                }
            },
            dismissButton = { TextButton(model::cancelBackup) { Text(stringResource(R.string.cancel)) } }
        )
    }
}

@Composable
private fun BackupSecretField(text: String, onText: (String) -> Unit, label: Int) {
    OutlinedTextField(text, { onText(it.takeText(128)) }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(stringResource(label)) },
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password))
}

@Composable
internal fun VaultInformation(state: VaultUi, model: VaultViewModel) {
    LaunchedEffect(model) { model.refreshInfo() }
    PageColumn {
        val stat = state.information
        when {
            stat != null -> {
                StorageRow(R.string.vault_info_notes, stat.notes.toString())
                StorageRow(R.string.vault_info_files, stat.files.toString())
                StorageRow(R.string.vault_info_folders, stat.folders.toString())
                StorageRow(R.string.vault_info_used, readableBytes(stat.stored))
                StorageRow(R.string.vault_info_free, readableBytes(stat.free))
                StorageRow(R.string.vault_info_last, stat.lastBackup?.let { localDate(it) }
                    ?: stringResource(R.string.vault_info_never))
                StorageRow(R.string.vault_info_verified, stat.lastVerifiedBackup?.let { localDate(it) }
                    ?: stringResource(R.string.vault_info_never))
            }
            state.informationFailed -> {
                EmptyPanel(R.drawable.ic_safe, stringResource(R.string.vault_error))
                OutlinedButton(model::refreshInfo) { Text(stringResource(R.string.retry)) }
            }
            else -> LoadingPanel()
        }
    }
}

@Composable
private fun StorageRow(label: Int, value: String) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.padding(15.dp), horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(value, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
internal fun VaultProgressOverlay(work: VaultWork, cancel: () -> Unit) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(180)
        visible = true
    }
    if (!visible) return
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { Text(stringResource(if (work.cancelling) R.string.vault_cancelling else work.label)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(stringResource(R.string.long_work_warning))
                if (work.total != null && work.total > 0) {
                    val value = (work.bytes.toDouble() / work.total).coerceIn(0.0, 1.0).toFloat()
                    LinearProgressIndicator(progress = { value }, modifier = Modifier.fillMaxWidth())
                    Text(stringResource(R.string.vault_progress_bytes, readableBytes(work.bytes),
                        readableBytes(work.total)))
                } else {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (work.bytes > 0) Text(readableBytes(work.bytes))
                }
                if (work.count > 0) Text(stringResource(R.string.vault_progress_items, work.index, work.count))
            }
        },
        confirmButton = {
            TextButton(cancel, enabled = !work.cancelling) { Text(stringResource(R.string.cancel)) }
        }
    )
}
