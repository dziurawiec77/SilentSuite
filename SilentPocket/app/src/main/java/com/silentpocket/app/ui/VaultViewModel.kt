package com.silentpocket.app.ui

import android.database.sqlite.SQLiteFullException
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.system.ErrnoException
import android.system.OsConstants
import androidx.lifecycle.ViewModel
import java.nio.file.FileSystemException
import androidx.lifecycle.viewModelScope
import com.silentpocket.app.AppServices
import com.silentpocket.app.R
import com.silentpocket.app.backup.BackupCheck
import com.silentpocket.app.backup.BackupSummary
import com.silentpocket.app.backup.BackupRecordProblem
import com.silentpocket.app.backup.BackupRescueReplace
import com.silentpocket.app.backup.BackupPendingDraft
import com.silentpocket.app.backup.BackupDamaged
import com.silentpocket.app.backup.BackupEnvelope
import com.silentpocket.app.backup.BackupPassword
import com.silentpocket.app.backup.BackupPhase
import com.silentpocket.app.backup.BackupVersion
import com.silentpocket.app.backup.RestoreMode
import com.silentpocket.app.scan.ScanCrop
import com.silentpocket.app.scan.ScanImages
import com.silentpocket.app.scan.ScanPage
import com.silentpocket.app.scan.ScanRepository
import com.silentpocket.app.security.SessionClosed
import com.silentpocket.app.vault.StorageInfo
import com.silentpocket.app.vault.VaultContents
import com.silentpocket.app.vault.VaultItem
import com.silentpocket.app.vault.VaultNoSpace
import com.silentpocket.app.vault.VaultPreview
import com.silentpocket.app.vault.VaultScope
import com.silentpocket.app.vault.VaultSort
import com.silentpocket.app.vault.VaultUnreadable
import com.silentpocket.app.vault.normalizeName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface PickerRequest {
    data class Import(val folder: String?, val photos: Boolean) : PickerRequest
    data class Export(val id: String, val mime: String, val extension: String) : PickerRequest
    data object MakeBackup : PickerRequest
    data object MakeRescue : PickerRequest
    data object VerifyBackup : PickerRequest
    data object ReadBackup : PickerRequest
}

internal data class PickerOutcome(val request: PickerRequest, val uris: List<Uri>)
internal data class BackupChoice(val uri: Uri, val restoring: Boolean = false,
    val rescue: Boolean = false, val checking: Boolean = false) {
    val reading get() = restoring || checking
}
internal data class BackupFeedback(val summary: BackupSummary, val check: BackupCheck)
internal class WorkOutcome {
    @Volatile var committed: Int? = null
    @Volatile var incomplete: Boolean = false
}

internal data class VaultWork(
    val label: Int,
    val bytes: Long = 0,
    val total: Long? = null,
    val index: Int = 0,
    val count: Int = 0,
    val cancelling: Boolean = false
)

internal data class VaultUi(
    val contents: VaultContents? = null,
    val failed: Boolean = false,
    val scope: VaultScope = VaultScope.FILES,
    val folder: String? = null,
    val query: String = "",
    val order: VaultSort = VaultSort.MODIFIED,
    val preview: VaultItem? = null,
    val scan: Boolean = false,
    val pages: List<ScanPage> = emptyList(),
    val photo: Bitmap? = null,
    val information: StorageInfo? = null,
    val informationFailed: Boolean = false,
    val backup: BackupChoice? = null,
    val backupFeedback: BackupFeedback? = null,
    val backupProblem: BackupRecordProblem? = null
)

internal class VaultViewModel(private val services: AppServices) : ViewModel() {
    private val session = services.session
    private val vault = services.vault
    private val backup = services.backups
    private val scanner = services.scanner

    private val _ui = MutableStateFlow(VaultUi())
    val ui = _ui.asStateFlow()
    private val _work = MutableStateFlow<VaultWork?>(null)
    val work = _work.asStateFlow()
    private val _message = MutableStateFlow<Int?>(null)
    val message = _message.asStateFlow()
    private val _outcome = MutableStateFlow<PickerOutcome?>(null)
    val outcome = _outcome.asStateFlow()
    private val launches = Channel<PickerRequest>(Channel.BUFFERED)
    val pickerRequests = launches.receiveAsFlow()
    private var waiting: PickerRequest? = null
    private var load: Job? = null
    private var operation: Job? = null
    private var infoJob: Job? = null
    private var scanParent: String? = null

    init {
        viewModelScope.launch {
            session.opened.collect { token ->
                load?.cancel()
                if (token == null) {
                    operation?.cancel()
                    infoJob?.cancel()
                    discardScan()
                    _ui.value = VaultUi()
                } else {
                    reload()
                }
            }
        }
    }

    fun reload() {
        val token = session.opened.value ?: return
        load?.cancel()
        _ui.update { it.copy(failed = false) }
        load = viewModelScope.launch {
            try {
                vault.cleanupOnOpen(token)
                backup.reopen(token)
                vault.observe(token).collect { content ->
                    if (session.opened.value == token) _ui.update { it.copy(contents = content) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: SessionClosed) {
            } catch (_: Exception) {
                if (session.opened.value == token) _ui.update { it.copy(failed = true) }
            }
        }
    }

    fun selectScope(scope: VaultScope) = update { it.copy(scope = scope, folder = null, query = "") }
    fun folder(id: String?) = update { it.copy(scope = VaultScope.FOLDERS, folder = id, query = "") }
    fun search(query: String) = update { it.copy(query = query.take(200)) }
    fun sort(order: VaultSort) = update { it.copy(order = order) }

    fun request(pick: PickerRequest) {
        if (session.opened.value == null || operation?.isCompleted == false || waiting != null) return
        waiting = pick
        if (launches.trySend(pick).isFailure) waiting = null
    }

    fun pickerFailed() {
        waiting = null
        _message.value = R.string.vault_picker_error
    }

    fun picked(vararg uris: Uri) = picked(uris.toList())

    fun picked(uris: List<Uri>) {
        val request = waiting ?: return
        waiting = null
        if (uris.isEmpty()) return
        if (uris.size > 2000 || (request !is PickerRequest.Import && uris.size != 1) ||
            uris.any { it.scheme != "content" || it.authority.isNullOrBlank() }) {
            pickerFailed()
            return
        }
        _outcome.value = PickerOutcome(request, uris)
    }

    fun processOutcome(data: PickerOutcome, fallbackName: String) {
        if (session.opened.value == null || _outcome.value !== data) return
        if (operation?.isCompleted == false) return
        _outcome.value = null
        when (val choice = data.request) {
            is PickerRequest.Import -> task(R.string.vault_importing, R.string.vault_imported) { token, progress, result ->
                vault.importFiles(token, data.uris, choice.folder, fallbackName,
                    onCommitted = { result.committed = R.string.vault_imported }) { index, count, bytes, total ->
                    progress(VaultWork(R.string.vault_importing, bytes, total, index, count))
                }
            }
            is PickerRequest.Export -> task(R.string.vault_exporting, R.string.vault_exported) { token, progress, result ->
                vault.export(token, choice.id, data.uris.single(),
                    onIncomplete = { result.incomplete = true },
                    onWritten = { result.committed = R.string.vault_exported }) { bytes, total ->
                    progress(VaultWork(R.string.vault_exporting, bytes, total))
                }
            }
            PickerRequest.MakeBackup, PickerRequest.MakeRescue, PickerRequest.VerifyBackup, PickerRequest.ReadBackup -> update {
                it.copy(backup = BackupChoice(data.uris.single(), restoring = choice == PickerRequest.ReadBackup,
                    rescue = choice == PickerRequest.MakeRescue, checking = choice == PickerRequest.VerifyBackup),
                    backupFeedback = null, backupProblem = null)
            }
        }
    }

    fun clearMessage() {
        _message.value = null
    }

    fun notifyCameraError() {
        _message.value = R.string.scan_camera_error
    }

    fun rename(id: String, title: String) = change { vault.rename(it, id, title) }
    fun batch(ids: Set<String>, action: com.silentpocket.app.data.BatchAction) = change {
        vault.batch(it, ids, action)
    }
    fun trash(id: String) = change { vault.trash(it, id) }
    fun restore(id: String) = change { vault.restore(it, id) }
    fun erase(id: String) = change { vault.erase(it, id) }
    fun favorite(id: String) = change { vault.favorite(it, id) }
    fun move(id: String, parent: String?) = change { vault.move(it, id, parent) }
    fun addFolder(name: String, parent: String?) = change { vault.addFolder(it, name, parent) }
    fun renameFolder(id: String, name: String) = change { vault.renameFolder(it, id, name) }
    fun deleteFolder(id: String) = change { vault.deleteEmptyFolder(it, id) }

    fun copy(id: String, parent: String?) = task(R.string.vault_copying, R.string.vault_copied) { token, progress, _ ->
        vault.copy(token, id, parent) { bytes, total -> progress(VaultWork(R.string.vault_copying, bytes, total)) }
    }

    fun preview(item: VaultItem) = update { it.copy(preview = item) }
    fun endPreview() = update { it.copy(preview = null) }

    suspend fun showPreview(id: String, onPreview: suspend (VaultPreview) -> Unit) {
        val token = session.opened.value ?: throw SessionClosed()
        services.preview.show(token, id, onPreview)
    }

    fun refreshInfo() {
        val token = session.opened.value ?: return
        infoJob?.cancel()
        _ui.update { it.copy(information = null, informationFailed = false) }
        infoJob = viewModelScope.launch {
            try {
                val value = vault.information(token)
                if (session.opened.value == token) _ui.update { it.copy(information = value) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: SessionClosed) {
            } catch (_: Exception) {
                if (session.opened.value == token) _ui.update { it.copy(informationFailed = true) }
            }
        }
    }

    fun cancelBackup() = update { it.copy(backup = null) }

    fun runBackup(password: CharArray, mode: RestoreMode) {
        val selected = _ui.value.backup
        if (selected == null || session.opened.value == null || operation?.isCompleted == false) {
            password.fill('\u0000')
            return
        }
        if (!BackupEnvelope.accepts(password)) {
            password.fill('\u0000')
            _message.value = R.string.backup_password_rules
            return
        }
        _ui.update { it.copy(backup = null) }
        task(R.string.backup_working, null, password) { token, progress, outcome ->
            val report = { phase: BackupPhase, bytes: Long ->
                val label = when (phase) {
                    BackupPhase.COPY -> R.string.backup_copying
                    BackupPhase.VERIFY -> R.string.backup_verifying
                    BackupPhase.WRITE -> R.string.backup_writing
                    BackupPhase.RESTORE -> R.string.backup_restoring
                }
                progress(VaultWork(label, bytes))
            }
            try {
                when {
                    selected.checking -> {
                        val summary = backup.verify(token, selected.uri, password, report)
                        if (session.opened.value == token) {
                            _ui.update { it.copy(backupFeedback = BackupFeedback(summary, BackupCheck.VERIFIED)) }
                            _message.value = if (summary.rescue) R.string.backup_rescue_verified else R.string.backup_verified
                        }
                    }
                    selected.restoring -> {
                        val result = backup.restore(token, selected.uri, password, mode,
                            onCommitted = { outcome.committed = R.string.backup_restored }, progress = report)
                        val message = if (result.settingsPending) R.string.backup_settings_pending else R.string.backup_restored
                        outcome.committed = message
                        _message.value = message
                    }
                    else -> {
                        val result = backup.create(token, selected.uri, password, rescue = selected.rescue,
                            onWritten = { outcome.committed = R.string.backup_saved_unverified },
                            onIncomplete = { outcome.incomplete = true }, progress = report)
                        val message = when (result.check) {
                            BackupCheck.VERIFIED -> if (selected.rescue) R.string.backup_rescue_verified else R.string.backup_verified
                            BackupCheck.INVALID -> R.string.backup_invalid_saved
                            BackupCheck.SAVED_UNVERIFIED -> R.string.backup_saved_unverified
                        }
                        outcome.committed = message
                        if (session.opened.value == token)
                            _ui.update { it.copy(backupFeedback = BackupFeedback(result.summary, result.check)) }
                        _message.value = message
                    }
                }
            } catch (wrong: BackupPassword) {
                if (selected.reading && session.opened.value == token) _ui.update { it.copy(backup = selected) }
                throw wrong
            } catch (problem: BackupRecordProblem) {
                if (session.opened.value == token) _ui.update { it.copy(backupProblem = problem) }
                throw problem
            }
        }
    }

    fun startScan(parent: String?) {
        if (session.opened.value == null) return
        scanParent = parent
        update { it.copy(scan = true) }
    }

    fun captured(bytes: ByteArray, rotation: Int) {
        if (!_ui.value.scan || session.opened.value == null || operation?.isCompleted == false) {
            bytes.fill(0)
            return
        }
        task(R.string.scan_processing, null, onFinish = { bytes.fill(0) }) { token, _, _ ->
            val image = withContext(Dispatchers.Default) { ScanImages.decode(bytes, rotation) }
            if (session.opened.value == token && _ui.value.scan) _ui.update { it.copy(photo = image) }
        }
    }

    fun rotatePhoto() {
        val image = _ui.value.photo ?: return
        task(R.string.scan_processing) { token, _, _ ->
            val rotated = withContext(Dispatchers.Default) { ScanImages.rotate(image, 90) }
            if (session.opened.value == token && _ui.value.photo === image) _ui.update { it.copy(photo = rotated) }
        }
    }

    fun discardPhoto() = update { it.copy(photo = null) }

    fun keepPage(crop: ScanCrop) {
        val image = _ui.value.photo ?: return
        if (_ui.value.pages.size >= ScanRepository.MAX_PAGES) return
        task(R.string.scan_processing) { token, _, _ ->
            val page = scanner.stage(token, image, crop)
            if (session.opened.value == token && _ui.value.scan) {
                _ui.update { it.copy(pages = it.pages + page, photo = null) }
            } else {
                scanner.discard(listOf(page.id))
            }
        }
    }

    fun removePage(id: String) {
        update { it.copy(pages = it.pages.filterNot { page -> page.id == id }) }
        services.applicationScope.launch { scanner.discard(listOf(id)) }
    }

    fun finishScan(title: String) {
        val pages = _ui.value.pages
        val titleSafe = normalizeName(title, "")
        if (pages.isEmpty() || titleSafe.isBlank()) return
        task(R.string.scan_saving, R.string.scan_saved) { token, progress, _ ->
            scanner.pdf(token, titleSafe, pages, scanParent) { index, count ->
                progress(VaultWork(R.string.scan_saving, index = index, count = count))
            }
            if (session.opened.value == token) discardScan()
        }
    }

    fun discardScan() {
        val pages = _ui.value.pages.map(ScanPage::id)
        scanParent = null
        _ui.update { it.copy(scan = false, pages = emptyList(), photo = null) }
        if (pages.isNotEmpty()) services.applicationScope.launch { scanner.discard(pages) }
    }

    fun cancelWork() {
        _work.update { it?.copy(cancelling = true) }
        operation?.cancel()
    }

    override fun onCleared() {
        discardScan()
        launches.close()
        super.onCleared()
    }

    private fun update(operation: (VaultUi) -> VaultUi) {
        if (session.opened.value != null) _ui.update(operation)
    }

    private fun change(action: suspend (Long) -> Unit) =
        task(R.string.vault_working) { token, _, _ -> action(token) }

    private fun task(
        label: Int,
        success: Int? = null,
        password: CharArray? = null,
        onFinish: () -> Unit = {},
        action: suspend (Long, (VaultWork) -> Unit, WorkOutcome) -> Unit
    ) {
        val token = session.opened.value
        if (token == null || operation?.isCompleted == false) {
            password?.fill('\u0000')
            onFinish()
            return
        }
        _message.value = null
        _work.value = VaultWork(label)
        operation = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            var last = 0L
            val report: (VaultWork) -> Unit = { current ->
                val time = SystemClock.elapsedRealtime()
                val old = _work.value
                if (session.opened.value == token && old?.cancelling != true &&
                    (old?.label != current.label || old.index != current.index || time - last >= 100)) {
                    last = time
                    _work.value = current
                }
            }
            val result = WorkOutcome()
            try {
                action(token, report, result)
                if (success != null) _message.value = success
            } catch (cancelled: CancellationException) {
                _message.value = result.committed ?: if (result.incomplete) R.string.vault_incomplete_file else R.string.vault_interrupted
                throw cancelled
            } catch (_: SessionClosed) {
                _message.value = result.committed ?: if (result.incomplete) R.string.vault_incomplete_file else R.string.vault_interrupted
            } catch (failure: Exception) {
                _message.value = result.committed ?: if (result.incomplete) R.string.vault_incomplete_file else messageFor(failure)
            } finally {
                password?.fill('\u0000')
                onFinish()
                _work.value = null
            }
        }
    }

    private fun messageFor(failure: Exception): Int = when {
        failure is com.silentpocket.app.data.FolderNotEmpty -> R.string.folder_not_empty
        failure is BackupRecordProblem -> R.string.backup_record_failed
        failure is BackupRescueReplace -> R.string.backup_rescue_only_merge
        failure is BackupPendingDraft -> R.string.backup_pending_draft
        failure is BackupPassword -> R.string.backup_wrong_password
        failure is BackupVersion -> R.string.backup_version_error
        failure is BackupDamaged -> R.string.backup_damage
        failure is VaultUnreadable -> R.string.vault_damaged
        failure is VaultNoSpace || generateSequence<Throwable>(failure) { it.cause }.any {
            it is SQLiteFullException || it is ErrnoException && it.errno == OsConstants.ENOSPC ||
                it is FileSystemException && it.reason?.contains("No space left", ignoreCase = true) == true
        } -> R.string.vault_no_space
        else -> R.string.vault_error
    }
}
