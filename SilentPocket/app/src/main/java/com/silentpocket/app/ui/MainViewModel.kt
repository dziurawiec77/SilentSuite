package com.silentpocket.app.ui

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.silentpocket.app.AppServices
import com.silentpocket.app.data.takeText
import com.silentpocket.app.data.AutoLock
import com.silentpocket.app.data.Draft
import com.silentpocket.app.data.DraftNotProtected
import com.silentpocket.app.data.InvalidNotebookAction
import com.silentpocket.app.data.NoteLimits
import com.silentpocket.app.data.Notebook
import com.silentpocket.app.data.SortOrder
import com.silentpocket.app.data.UnreadableRecord
import com.silentpocket.app.data.UserSettings
import com.silentpocket.app.data.newRecordId
import com.silentpocket.app.security.AuthSummary
import com.silentpocket.app.security.BiometricOperation
import com.silentpocket.app.security.CredentialKind
import com.silentpocket.app.security.InvalidCredential
import com.silentpocket.app.security.RetryLater
import com.silentpocket.app.security.SessionClosed
import com.silentpocket.app.security.WrongCredential
import javax.crypto.Cipher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal enum class Message {
    WRONG_CREDENTIAL, INVALID_CREDENTIAL, AUTH_ERROR, BIOMETRIC_ERROR, WAIT,
    NOTE_ERROR, SAVE_ERROR, DRAFT_UNPROTECTED, FOLDER_NOT_EMPTY, STORAGE_ERROR, CREDENTIAL_CHANGED
}

internal data class Notice(val message: Message, val deadline: Long = 0)
internal data class AccessUi(val ready: Boolean = false, val failed: Boolean = false, val profile: AuthSummary? = null)
internal data class Editor(
    val draft: Draft,
    val revision: Long = 0,
    val savedRevision: Long = 0,
    val exists: Boolean = false,
    val saveFailed: Boolean = false
)

internal enum class NoteScope { ALL, FOLDERS, FAVORITES, TRASH }

internal data class NoteFilter(
    val scope: NoteScope = NoteScope.ALL,
    val folderId: String? = null,
    val query: String = "",
    val sort: SortOrder = SortOrder.UPDATED
)

internal data class DraftRecovery(val draft: Draft? = null, val failed: Boolean = false)

internal data class SearchResult(val query: String, val ids: Set<String> = emptySet(), val running: Boolean = false)

internal sealed interface PromptEvent {
    data class Show(val operation: BiometricOperation) : PromptEvent
    data object Cancel : PromptEvent
}

internal class MainViewModel(private val services: AppServices) : ViewModel() {
    private val _reminders = MutableStateFlow<List<com.silentpocket.app.reminders.Reminder>>(emptyList())
    val reminders = _reminders.asStateFlow()
    val showAgenda = MutableStateFlow(false)
    private var reminderJob: Job? = null
    private val session = services.session
    private val access = services.access
    private val notes = services.notebook

    val unlocked = session.opened
    val closingDraft = services.closingDraft.asStateFlow()
    private val _secretEpoch = MutableStateFlow(0L)
    val secretEpoch = _secretEpoch.asStateFlow()
    private val _recovery = MutableStateFlow<DraftRecovery?>(null)
    val recovery = _recovery.asStateFlow()
    private var recoveryReady = false
    private var latestDraftUnprotected = false
    private val _settings = MutableStateFlow(UserSettings())
    val settings = _settings.asStateFlow()
    private val _accessUi = MutableStateFlow(AccessUi())
    val accessUi = _accessUi.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()
    private val _notice = MutableStateFlow<Notice?>(null)
    val notice = _notice.asStateFlow()
    private val _notebook = MutableStateFlow<Notebook?>(null)
    val notebook = _notebook.asStateFlow()
    private val _notebookFailed = MutableStateFlow(false)
    val notebookFailed = _notebookFailed.asStateFlow()
    var lastTab = "home"
    private val _filter = MutableStateFlow(NoteFilter())
    val filter = _filter.asStateFlow()
    private val _search = MutableStateFlow(SearchResult(""))
    val search = _search.asStateFlow()
    private val _editor = MutableStateFlow<Editor?>(null)
    val editor = _editor.asStateFlow()
    private val events = Channel<PromptEvent>(Channel.BUFFERED)
    val prompts = events.receiveAsFlow()

    private var foreground = false
    private var lastTouch = now()
    private var stoppedAt = lastTouch
    private var autoLock: Job? = null
    private var initializeJob: Job? = null
    private var notebookJob: Job? = null
    private var searchJob: Job? = null
    private var debounce: Job? = null
    private var pendingPrompt: BiometricOperation? = null
    private val saveQueue = Mutex()

    init {
        reloadAccess()
        viewModelScope.launch {
            try {
                services.settings.settings.collect {
                    _settings.value = it
                    scheduleLock()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _settings.value = UserSettings()
                scheduleLock()
                notify(Message.STORAGE_ERROR)
            }
        }
        viewModelScope.launch {
            unlocked.collect { token ->
                notebookJob?.cancel()
                reminderJob?.cancel()
                _reminders.value = emptyList()
                if (token != null) {
                    reminderJob = launch(kotlinx.coroutines.Dispatchers.IO) {
                        try {
                            services.reminders.observe().collect { rows ->
                                if (unlocked.value == token) {
                                    _reminders.value = rows
                                    services.reminders.refresh()
                                }
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            if (unlocked.value == token) notify(Message.STORAGE_ERROR)
                        }
                    }
                }
                if (token != null) {
                    lastTouch = now()
                    scheduleLock()
                    notebookJob = launch { checkRecovery(token); loadNotebook(token) }
                }
            }
        }
    }

    fun reloadAccess() {
        initializeJob?.cancel()
        _accessUi.value = AccessUi()
        initializeJob = viewModelScope.launch {
            try {
                access.initialize()
                access.profiles.collect { _accessUi.value = AccessUi(ready = true, profile = it) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _accessUi.value = AccessUi(failed = true)
            }
        }
    }

    fun started() {
        val duration = settings.value.autoLock.millis
        val time = now()
        if (unlocked.value != null &&
            (duration > 0 && ((!foreground && time - stoppedAt >= duration) || time - lastTouch >= duration))
        ) lock()
        foreground = true
        scheduleLock()
        if (unlocked.value != null) refreshReminders()
    }

    fun clearSecrets() { _secretEpoch.value++ }

    fun refreshReminders() {
        val token = unlocked.value ?: return
        viewModelScope.launch {
            try {
                services.reminders.refresh()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (unlocked.value == token) notify(Message.STORAGE_ERROR)
            }
        }
    }

    fun stopped(changingConfiguration: Boolean) {
        if (changingConfiguration) return
        clearSecrets()
        foreground = false
        stoppedAt = now()
        if (unlocked.value == null || settings.value.autoLock == AutoLock.IMMEDIATE) {
            lock(keepNotice = true)
        } else {
            if (pendingPrompt != null) dismissPrompt()
            scheduleLock()
            viewModelScope.launch { flushEditor() }
        }
    }

    fun interaction() {
        if (foreground && unlocked.value != null) lastTouch = now()
    }

    fun lock(keepNotice: Boolean = false) {
        val token = unlocked.value
        val pending = _editor.value?.takeIf { it.revision != it.savedRevision }?.draft
        val key = if (pending != null && token != null) session.copyKey(token) else null
        clearSecrets()
        session.close()
        _recovery.value = null
        recoveryReady = false
        if (token != null) showAgenda.value = false
        services.clipboard.clearExpired(force = true)
        if (!keepNotice) _notice.value = null
        _editor.value = null
        _notebook.value = null
        _notebookFailed.value = false
        lastTab = "home"
        _filter.value = NoteFilter()
        _search.value = SearchResult("")
        notebookJob?.cancel()
        searchJob?.cancel()
        debounce?.cancel()
        autoLock?.cancel()
        dismissPrompt()
        if (pending != null && key != null) {
            services.closingDraft.value = true
            services.applicationScope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    notes.finishLockedSave(key, pending)
                } catch (_: DraftNotProtected) {
                    latestDraftUnprotected = true
                    notify(Message.DRAFT_UNPROTECTED)
                } catch (_: Exception) {
                    notify(Message.SAVE_ERROR)
                } finally {
                    key.fill(0)
                    services.closingDraft.value = false
                }
            }
        }
    }

    fun setup(kind: CredentialKind, secret: CharArray) {
        val ticket = session.ticket()
        authWork(secret) { access.setup(kind, secret, ticket) }
    }

    fun unlock(secret: CharArray) {
        val ticket = session.ticket()
        authWork(secret) { access.unlock(secret, ticket) }
    }

    fun changeCredential(old: CharArray, kind: CredentialKind, secret: CharArray) {
        val token = unlocked.value
        if (token == null) {
            old.fill('\u0000')
            secret.fill('\u0000')
            return
        }
        authWork(old, secret) {
            access.change(old, kind, secret, token)
            if (unlocked.value == token) notify(Message.CREDENTIAL_CHANGED)
        }
    }

    fun biometricUnlock() {
        val ticket = session.ticket()
        preparePrompt(ticket) { access.prepareBiometricUnlock(ticket) }
    }

    fun enableBiometric(secret: CharArray) {
        val token = unlocked.value
        if (token == null) { secret.fill('\u0000'); return }
        preparePrompt(token, secret) { access.prepareBiometricEnrollment(token, secret) }
    }

    fun disableBiometric(secret: CharArray) {
        val token = unlocked.value
        if (token == null) { secret.fill('\u0000'); return }
        authWork(secret, fallback = Message.BIOMETRIC_ERROR) { access.disableBiometric(token, secret) }
    }

    fun isPending(operation: BiometricOperation): Boolean = pendingPrompt === operation

    fun biometricSuccess(cipher: Cipher?) {
        val prompt = pendingPrompt ?: return
        if (cipher == null || cipher !== prompt.cipher) {
            biometricError(quiet = false)
            return
        }
        pendingPrompt = null
        viewModelScope.launch {
            try {
                access.finishBiometric(prompt, cipher)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: SessionClosed) {
                discardPrompt(prompt)
            } catch (_: Exception) {
                discardPrompt(prompt)
                notify(Message.BIOMETRIC_ERROR)
            } finally {
                _busy.value = false
            }
        }
    }

    fun biometricError(quiet: Boolean) {
        val prompt = pendingPrompt ?: return
        pendingPrompt = null
        _busy.value = false
        discardPrompt(prompt)
        if (!quiet) notify(Message.BIOMETRIC_ERROR)
    }

    fun clearNotice() {
        _notice.value = null
    }

    fun setScope(scope: NoteScope) = updateFilter { it.copy(scope = scope, folderId = null, query = "") }
    fun setFolder(id: String?) = updateFilter { it.copy(scope = NoteScope.FOLDERS, folderId = id, query = "") }
    fun setQuery(query: String) = updateFilter { it.copy(query = query.takeText(NoteLimits.TITLE)) }
    fun setSort(sort: SortOrder) = updateFilter { it.copy(sort = sort) }

    fun retryNotebook() {
        val token = unlocked.value ?: return
        notebookJob?.cancel()
        _notebook.value = null
        _notebookFailed.value = false
        notebookJob = viewModelScope.launch { loadNotebook(token) }
    }

    fun newNote(parent: String?) {
        if (unlocked.value == null || _editor.value != null || !recoveryReady || _recovery.value != null) return
        _editor.value = Editor(Draft(newRecordId(), "", "", parent))
    }

    fun openNote(id: String, show: () -> Unit) {
        if (!recoveryReady || _recovery.value != null) return
        val token = unlocked.value ?: return
        viewModelScope.launch {
            try {
                val note = notes.read(token, id)
                if (unlocked.value != token || _editor.value != null) return@launch
                if (note.header.trashedAt != null) throw InvalidNotebookAction()
                _editor.value = Editor(Draft(id, note.header.title, note.body, note.header.folderId), exists = true)
                show()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: SessionClosed) {
            } catch (_: UnreadableRecord) {
                if (unlocked.value == token) notify(Message.NOTE_ERROR)
            } catch (_: Exception) {
                if (unlocked.value == token) notify(Message.STORAGE_ERROR)
            }
        }
    }

    private suspend fun checkRecovery(token: Long) {
        recoveryReady = false
        try {
            val draft = notes.recoverDraft(token)
            if (unlocked.value == token) {
                _recovery.value = draft?.let { DraftRecovery(it) }
                recoveryReady = true
                if (latestDraftUnprotected) {
                    notify(Message.DRAFT_UNPROTECTED)
                    latestDraftUnprotected = false
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SessionClosed) {
        } catch (_: Exception) {
            if (unlocked.value == token) _recovery.value = DraftRecovery(failed = true)
        }
    }

    fun retryRecovery() {
        val token = unlocked.value ?: return
        viewModelScope.launch { checkRecovery(token) }
    }

    fun recoverEditor(asCopy: Boolean = false, show: () -> Unit) {
        val token = unlocked.value ?: return
        val draft = _recovery.value?.draft ?: return
        viewModelScope.launch {
            val stored = try { notes.read(token, draft.id) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { null }
            if (unlocked.value != token || _recovery.value?.draft != draft) return@launch
            val recovered = if (asCopy) draft.copy(id = newRecordId(), parent = null) else draft
            _editor.value = Editor(recovered, revision = 1, exists = !asCopy && stored != null, saveFailed = true)
            _recovery.value = null
            show()
        }
    }

    fun discardRecovery() {
        val token = unlocked.value ?: return
        viewModelScope.launch {
            try {
                notes.discardDraft(token)
                if (unlocked.value == token) {
                    _recovery.value = null
                    recoveryReady = true
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (unlocked.value == token) notify(Message.STORAGE_ERROR) }
        }
    }

    fun editTitle(title: String) = edit { it.copy(title = title.takeText(NoteLimits.TITLE)) }
    fun editBody(body: String) = edit { it.copy(body = body.takeText(NoteLimits.BODY)) }

    fun finishEditor(close: () -> Unit) {
        val id = _editor.value?.draft?.id ?: return
        viewModelScope.launch {
            if (flushEditor() && _editor.value?.draft?.id == id) {
                val current = _editor.value ?: return@launch
                if (current.revision != current.savedRevision) return@launch
                _editor.value = null
                debounce?.cancel()
                close()
            }
        }
    }

    fun retrySave() {
        viewModelScope.launch { flushEditor() }
    }

    fun setReminder(ref: String, time: Long?) = notebookAction { services.reminders.set(it, ref, time) }
    fun batch(ids: Set<String>, action: com.silentpocket.app.data.BatchAction) =
        notebookAction { notes.batch(it, ids, action) }
    fun maskLists(enabled: Boolean) = settingsAction { services.settings.maskLists(enabled) }

    fun pin(id: String) = notebookAction { notes.pin(it, id) }
    fun favorite(id: String) = notebookAction { notes.favorite(it, id) }
    fun trash(id: String) = notebookAction { notes.trash(it, id) }
    fun restore(id: String) = notebookAction { notes.restore(it, id) }
    fun erase(id: String) = notebookAction { notes.erase(it, id) }
    fun move(id: String, target: String?) = notebookAction { notes.move(it, id, target) }
    fun addFolder(name: String, parent: String?) = notebookAction { notes.addFolder(it, name, parent) }
    fun renameFolder(id: String, name: String) = notebookAction { notes.renameFolder(it, id, name) }
    fun deleteFolder(id: String) = notebookAction { notes.deleteEmptyFolder(it, id) }

    fun theme(choice: com.silentpocket.app.data.ThemeChoice) = settingsAction { services.settings.theme(choice) }
    fun autoLock(choice: AutoLock) = settingsAction { services.settings.autoLock(choice) }
    fun secureWindow(enabled: Boolean) = settingsAction { services.settings.secureWindow(enabled) }

    private fun scheduleLock() {
        autoLock?.cancel()
        val token = unlocked.value ?: return
        val timeout = settings.value.autoLock.millis
        if (timeout == 0L && foreground) return
        autoLock = viewModelScope.launch {
            while (unlocked.value == token) {
                val reference = if (foreground) lastTouch else minOf(stoppedAt, lastTouch)
                val remaining = timeout - (now() - reference)
                if (remaining <= 0) {
                    lock()
                    break
                }
                delay(remaining)
            }
        }
    }

    private suspend fun loadNotebook(token: Long) {
        try {
            notes.observe(token).collect { result ->
                if (unlocked.value == token) {
                    _notebook.value = result
                    runSearch()
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SessionClosed) {
        } catch (_: Exception) {
            if (unlocked.value == token) {
                _notebookFailed.value = true
                notify(Message.STORAGE_ERROR)
            }
        }
    }

    private fun updateFilter(update: (NoteFilter) -> NoteFilter) {
        if (unlocked.value == null) return
        _filter.update(update)
        runSearch()
        interaction()
    }

    private fun runSearch() {
        searchJob?.cancel()
        val token = unlocked.value ?: return
        val query = _filter.value.query.trim()
        if (query.isBlank()) {
            _search.value = SearchResult("")
            return
        }
        val candidates = _notebook.value?.notes.orEmpty().filter { note ->
            _filter.value.includes(note) && !note.title.contains(query, ignoreCase = true) &&
                !note.preview.contains(query, ignoreCase = true)
        }.map { it.id }
        _search.value = SearchResult(query, running = candidates.isNotEmpty())
        if (candidates.isEmpty()) return
        searchJob = viewModelScope.launch {
            delay(175)
            try {
                val ids = notes.findBodies(token, candidates, query)
                if (unlocked.value == token) _search.value = SearchResult(query, ids)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: SessionClosed) {
            } catch (_: Exception) {
                if (unlocked.value == token) {
                    _search.value = SearchResult(query)
                    notify(Message.NOTE_ERROR)
                }
            }
        }
    }

    private fun edit(update: (Draft) -> Draft) {
        if (unlocked.value == null) return
        val current = _editor.value ?: return
        val next = update(current.draft)
        if (next == current.draft) return
        _editor.value = current.copy(draft = next, revision = current.revision + 1, saveFailed = false)
        interaction()
        debounce?.cancel()
        debounce = viewModelScope.launch {
            delay(350)
            viewModelScope.launch { flushEditor() }
        }
    }

    private suspend fun flushEditor(): Boolean = saveQueue.withLock {
        val token = unlocked.value ?: return@withLock false
        val current = _editor.value ?: return@withLock false
        if (current.revision == current.savedRevision) return@withLock true
        try {
            val exists = notes.save(token, current.draft)
            _editor.update {
                it?.let { latest ->
                    if (latest.draft.id == current.draft.id && unlocked.value == token)
                        latest.copy(savedRevision = current.revision, exists = exists, saveFailed = false)
                    else latest
                }
            }
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SessionClosed) {
            false
        } catch (failure: Exception) {
            if (unlocked.value == token) {
                _editor.update { it?.copy(saveFailed = true) }
                notify(if (failure is DraftNotProtected) Message.DRAFT_UNPROTECTED else Message.SAVE_ERROR)
            }
            false
        }
    }

    private fun authWork(
        vararg secret: CharArray,
        fallback: Message = Message.AUTH_ERROR,
        block: suspend () -> Unit
    ) {
        if (_busy.value || closingDraft.value || !foreground) {
            secret.forEach { it.fill('\u0000') }
            return
        }
        _busy.value = true
        clearNotice()
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: SessionClosed) {
            } catch (_: WrongCredential) {
                notify(Message.WRONG_CREDENTIAL)
            } catch (_: InvalidCredential) {
                notify(Message.INVALID_CREDENTIAL)
            } catch (wait: RetryLater) {
                _notice.value = Notice(Message.WAIT, now() + wait.millis)
            } catch (_: Exception) {
                notify(fallback)
            } finally {
                secret.forEach { it.fill('\u0000') }
                _busy.value = false
            }
        }
    }

    private fun preparePrompt(ticket: Long, secret: CharArray? = null, prepare: suspend () -> BiometricOperation) {
        if (_busy.value || closingDraft.value || !foreground) {
            secret?.fill('\u0000')
            return
        }
        clearSecrets()
        _busy.value = true
        clearNotice()
        viewModelScope.launch {
            try {
                val operation = prepare()
                if (!foreground || session.ticket() != ticket) {
                    discardPrompt(operation)
                    _busy.value = false
                    return@launch
                }
                pendingPrompt = operation
                events.send(PromptEvent.Show(operation))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: SessionClosed) {
                _busy.value = false
            } catch (_: WrongCredential) {
                _busy.value = false
                notify(Message.WRONG_CREDENTIAL)
            } catch (wait: RetryLater) {
                _busy.value = false
                _notice.value = Notice(Message.WAIT, now() + wait.millis)
            } catch (_: Exception) {
                _busy.value = false
                notify(Message.BIOMETRIC_ERROR)
            } finally {
                secret?.fill('\u0000')
            }
        }
    }

    private fun dismissPrompt() {
        if (pendingPrompt == null) return
        biometricError(quiet = true)
        events.trySend(PromptEvent.Cancel)
    }

    private fun discardPrompt(prompt: BiometricOperation) {
        services.applicationScope.launch {
            try {
                access.cancelBiometric(prompt)
            } catch (_: Exception) {
                // A later Keystore cleanup removes any unreferenced alias.
            }
        }
    }

    private fun notebookAction(action: suspend (Long) -> Unit) {
        val token = unlocked.value ?: return
        clearNotice()
        viewModelScope.launch {
            try {
                action(token)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: SessionClosed) {
            } catch (failure: Exception) {
                if (unlocked.value == token) notify(if (failure is com.silentpocket.app.data.FolderNotEmpty)
                    Message.FOLDER_NOT_EMPTY else Message.NOTE_ERROR)
            }
        }
    }

    private fun settingsAction(action: suspend () -> Unit) {
        if (unlocked.value == null) return
        viewModelScope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                notify(Message.STORAGE_ERROR)
            }
        }
    }

    private fun notify(message: Message) {
        _notice.value = Notice(message)
    }

    private fun now(): Long = SystemClock.elapsedRealtime()

    override fun onCleared() {
        lock(keepNotice = true)
        events.close()
        super.onCleared()
    }
}

internal fun NoteFilter.includes(note: com.silentpocket.app.data.NoteHeader): Boolean = when (scope) {
    NoteScope.ALL -> note.trashedAt == null
    NoteScope.FOLDERS -> note.trashedAt == null && note.folderId == folderId
    NoteScope.FAVORITES -> note.trashedAt == null && note.favorite
    NoteScope.TRASH -> note.trashedAt != null
}
