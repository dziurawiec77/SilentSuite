package com.silentpocket.app.ui

import android.view.inputmethod.EditorInfo
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.silentpocket.app.R
import com.silentpocket.app.data.UserSettings

private enum class Tab(val route: String, val label: Int, val icon: Int) {
    HOME("home", R.string.home, R.drawable.ic_home),
    NOTES("notes", R.string.notes, R.drawable.ic_notes),
    VAULT("vault", R.string.vault, R.drawable.ic_safe),
    SETTINGS("settings", R.string.settings, R.drawable.ic_settings)
}

private const val EDITOR = "editor"
private const val ABOUT = "about"
private const val CREDENTIAL = "credential"
private const val PREVIEW = "vault-preview"
private const val SCAN = "scan"
private const val BACKUP = "backup"
private const val STORAGE = "storage"

@OptIn(ExperimentalComposeUiApi::class)
private val privateInput = PlatformTextInputInterceptor { request, next ->
    next.startInputMethod(PlatformTextInputMethodRequest { attributes ->
        request.createInputConnection(attributes).also {
            attributes.imeOptions = attributes.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        }
    })
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun PrivateContent(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
        InterceptPlatformTextInput(privateInput, content = content)
    }
}

@Composable
internal fun SilentPocketRoot(
    model: MainViewModel,
    vault: VaultViewModel,
    settings: UserSettings,
    token: Long?,
    biometricAvailable: () -> Boolean
) {
    val access by model.accessUi.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val closingDraft by model.closingDraft.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val secretEpoch by model.secretEpoch.collectAsStateWithLifecycle()

    SilentTheme(settings.theme) {
        PrivateContent {
            CompositionLocalProvider(LocalSecretEpoch provides secretEpoch) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                if (token == null) {
                    ProtectCopies { Gate(access, busy, closingDraft, notice, model, biometricAvailable) }
                } else {
                    key(token) {
                        CompositionLocalProvider(LocalMask provides settings.maskLists) {
                            ProtectCopies {
                                PrivateNavigation(model, vault, settings, access, busy, notice, biometricAvailable)
                            }
                        }
                    }
                }
            }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PrivateNavigation(
    model: MainViewModel,
    vault: VaultViewModel,
    settings: UserSettings,
    access: AccessUi,
    busy: Boolean,
    notice: Notice?,
    biometricAvailable: () -> Boolean
) {
    val nav = rememberNavController()
    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val vaultUi by vault.ui.collectAsStateWithLifecycle()
    val vaultWork by vault.work.collectAsStateWithLifecycle()
    val vaultNotice by vault.message.collectAsStateWithLifecycle()
    val outcome by vault.outcome.collectAsStateWithLifecycle()
    val genericName = stringResource(R.string.vault_doc)
    val current by nav.currentBackStackEntryAsState()
    val route = current?.destination?.route ?: Tab.HOME.route
    val currentTab = Tab.entries.firstOrNull { it.route == route }
    val notebook by model.notebook.collectAsStateWithLifecycle()
    val readFailed by model.notebookFailed.collectAsStateWithLifecycle()
    val editor by model.editor.collectAsStateWithLifecycle()
    val recovery by model.recovery.collectAsStateWithLifecycle()
    val snackbars = remember { SnackbarHostState() }
    val message = if (vaultNotice != null) stringResource(checkNotNull(vaultNotice))
        else notice?.let { noticeText(it) }

    fun openTab(tab: Tab) {
        model.lastTab = tab.route
        nav.navigate(tab.route) {
            popUpTo(nav.graph.findStartDestination().id)
            launchSingleTop = true
        }
    }

    fun openEditor() {
        nav.navigate(EDITOR) { launchSingleTop = true }
    }

    fun closeEditor() {
        if (!nav.popBackStack()) openTab(Tab.HOME)
    }

    fun newNote(parent: String?) {
        model.newNote(parent)
        if (model.editor.value != null) openEditor()
    }

    fun readNote(id: String) = model.openNote(id, ::openEditor)

    LaunchedEffect(nav) {
        val restoreTab = Tab.entries.firstOrNull { it.route == model.lastTab } ?: Tab.HOME
        if (restoreTab != Tab.HOME) openTab(restoreTab)
        if (model.editor.value != null) {
            openEditor()
        } else if (restoreTab == Tab.VAULT) {
            when {
                vault.ui.value.scan -> nav.navigate(SCAN) { launchSingleTop = true }
                vault.ui.value.preview != null -> nav.navigate(PREVIEW) { launchSingleTop = true }
                vault.ui.value.backup != null -> nav.navigate(BACKUP) { launchSingleTop = true }
            }
        }
    }
    LaunchedEffect(nav, outcome, vaultWork == null) {
        val selected = outcome
        if (selected != null && vaultWork == null) {
            val currentRoute = nav.currentDestination?.route
            val isBackup = selected.request in setOf(PickerRequest.MakeBackup, PickerRequest.MakeRescue,
                PickerRequest.ReadBackup, PickerRequest.VerifyBackup)
            if (isBackup && currentRoute != BACKUP) {
                openTab(Tab.VAULT)
                nav.navigate(BACKUP) { launchSingleTop = true }
            } else if (!isBackup && currentRoute != Tab.VAULT.route) {
                openTab(Tab.VAULT)
            }
            vault.processOutcome(selected, genericName)
        }
    }
    LaunchedEffect(message, vaultNotice) {
        if (message != null) {
            snackbars.showSnackbar(message)
            if (vaultNotice != null) {
                if (vault.message.value == vaultNotice) vault.clearMessage()
            } else if (model.notice.value == notice) {
                model.clearNotice()
            }
        }
    }

    val title = when (route) {
        EDITOR -> if (editor?.exists == false) R.string.new_note else R.string.editor_title
        ABOUT -> R.string.about
        CREDENTIAL -> R.string.change_credential
        PREVIEW -> R.string.vault_preview
        SCAN -> R.string.vault_scan
        BACKUP -> R.string.vault_backup
        STORAGE -> R.string.vault_info
        Tab.HOME.route -> R.string.app_name
        else -> currentTab?.label ?: R.string.app_name
    }

    ReminderHost(model, notebook, vaultUi.contents) {
        Scaffold(
            modifier = Modifier.fillMaxSize().imePadding(),
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = {
                        if (currentTab == null) {
                            BackButton {
                                when (route) {
                                    EDITOR -> model.finishEditor(::closeEditor)
                                    SCAN -> dispatcher?.onBackPressed()
                                    PREVIEW -> {
                                        vault.endPreview()
                                        nav.popBackStack()
                                    }
                                    BACKUP -> {
                                        vault.cancelBackup()
                                        nav.popBackStack()
                                    }
                                    else -> nav.popBackStack()
                                }
                            }
                        }
                    },
                    actions = {
                        if (currentTab != null) {
                            IconButton({ model.showAgenda.value = true }, Modifier.testTag("reminders")) {
                                Glyph(R.drawable.ic_reminder, label = stringResource(R.string.reminders))
                            }
                        }
                        if (route == EDITOR) {
                            IconButton({ model.finishEditor(::closeEditor) }, Modifier.testTag("close-editor")) {
                                Glyph(R.drawable.ic_check, label = stringResource(R.string.done))
                            }
                        }
                        IconButton(onClick = { model.lock() }, modifier = Modifier.testTag("manual-lock")) {
                            Glyph(R.drawable.ic_lock, label = stringResource(R.string.lock_action))
                        }
                    }
                )
            },
            bottomBar = {
                if (currentTab != null) {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            NavigationBar(Modifier.widthIn(max = 780.dp).fillMaxWidth()) {
                                for (tab in Tab.entries) {
                                    NavigationBarItem(
                                        icon = { Glyph(tab.icon) },
                                        label = { Text(stringResource(tab.label), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        selected = tab == currentTab,
                                        onClick = { openTab(tab) },
                                        modifier = Modifier.testTag("tab-${tab.route}")
                                    )
                                }
                            }
                        }
                    }
                }
            },
            snackbarHost = { SnackbarHost(snackbars) }
        ) { padding ->
            NavHost(
                navController = nav,
                startDestination = Tab.HOME.route,
                modifier = Modifier.padding(padding),
                enterTransition = { EnterTransition.None },
                exitTransition = { ExitTransition.None },
                popEnterTransition = { EnterTransition.None },
                popExitTransition = { ExitTransition.None }
            ) {
                composable(Tab.HOME.route) {
                    PrivateContent {
                        HomeScreen(notebook, readFailed, model::retryNotebook, { newNote(null) },
                            { openTab(Tab.NOTES) }, ::readNote)
                    }
                }
                composable(Tab.NOTES.route) {
                    PrivateContent {
                        val filter by model.filter.collectAsStateWithLifecycle()
                        val search by model.search.collectAsStateWithLifecycle()
                        NotesScreen(notebook, readFailed, filter, search, model, ::newNote, ::readNote)
                    }
                }
                composable(Tab.VAULT.route) {
                    PrivateContent {
                        VaultScreen(
                            vaultUi, vault,
                            preview = { item ->
                                vault.preview(item)
                                nav.navigate(PREVIEW)
                            },
                            scanner = { folder ->
                                vault.startScan(folder)
                                nav.navigate(SCAN)
                            },
                            backups = { nav.navigate(BACKUP) },
                            information = { nav.navigate(STORAGE) }
                        )
                    }
                }
                composable(PREVIEW) {
                    PrivateContent {
                        val active = vaultUi.preview
                        if (active != null) PreviewScreen(active, vault) {
                            vault.endPreview()
                            nav.popBackStack()
                        }
                    }
                }
                composable(SCAN) {
                    PrivateContent {
                        ScanScreen(vaultUi, vault) { if (nav.currentDestination?.route == SCAN) nav.popBackStack() }
                    }
                }
                composable(BACKUP) {
                    PrivateContent { BackupScreen(vaultUi, vault, settings) }
                }
                composable(STORAGE) { VaultInformation(vaultUi, vault) }
                composable(Tab.SETTINGS.route) {
                    PrivateContent {
                        SettingsScreen(settings, access.profile, busy, biometricAvailable(), model,
                            { nav.navigate(CREDENTIAL) }, { nav.navigate(ABOUT) })
                    }
                }
                composable(EDITOR) {
                    PrivateContent {
                        val active = editor
                        if (active != null) {
                            EditorScreen(active, notebook?.notes?.firstOrNull { it.id == active.draft.id },
                                model, ::closeEditor)
                        }
                    }
                }
                composable(CREDENTIAL) {
                    PrivateContent {
                        val kind = access.profile?.kind
                        if (kind != null) PageColumn { ChangeCredentialForm(kind, busy, model) }
                    }
                }
                composable(ABOUT) { AboutScreen() }
            }
            val progress = vaultWork
            if (progress != null) VaultProgressOverlay(progress, vault::cancelWork)
            recovery?.let { pending ->
                var discard by remember(pending) { mutableStateOf(false) }
                AlertDialog(
                    onDismissRequest = {},
                    properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn,
                        dismissOnBackPress = false, dismissOnClickOutside = false),
                    title = { Text(stringResource(if (discard) R.string.draft_discard_confirm else R.string.draft_recovery)) },
                    text = {
                        androidx.compose.foundation.layout.Column {
                            Text(stringResource(if (discard) R.string.draft_discard_warning
                                else if (pending.failed) R.string.draft_recovery_failed else R.string.draft_recovery_body))
                            if (!discard && !pending.failed) {
                                TextButton({ model.recoverEditor(asCopy = true, show = ::openEditor) }) {
                                    Text(stringResource(R.string.draft_recover_copy))
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            if (discard) model.discardRecovery()
                            else if (pending.failed) model.retryRecovery()
                            else model.recoverEditor(show = ::openEditor)
                        }) { Text(stringResource(if (discard) R.string.draft_discard
                            else if (pending.failed) R.string.retry else R.string.draft_recover)) }
                    },
                    dismissButton = {
                        TextButton({ discard = !discard }) {
                            Text(stringResource(if (discard) R.string.cancel else R.string.draft_discard))
                        }
                    }
                )
            }
        }
    }
}
