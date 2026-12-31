package com.silentpocket.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.silentpocket.app.R
import com.silentpocket.app.data.takeText
import com.silentpocket.app.security.CredentialKind

internal val LocalSecretEpoch = compositionLocalOf { 0L }

@Composable
internal fun Gate(
    state: AccessUi,
    busy: Boolean,
    finishingSave: Boolean,
    notice: Notice?,
    model: MainViewModel,
    biometricAvailable: () -> Boolean
) {
    Box(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding()
            .verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            Modifier.widthIn(max = 464.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            BrandMark(Modifier.size(92.dp).align(Alignment.CenterHorizontally))
            when {
                state.failed -> {
                    EmptyPanel(R.drawable.ic_lock, stringResource(R.string.storage_unavailable),
                        stringResource(R.string.storage_unavailable_body))
                    OutlinedButton(model::reloadAccess, Modifier.fillMaxWidth()) { Text(stringResource(R.string.retry)) }
                }

                !state.ready -> LoadingPanel(stringResource(R.string.loading))
                state.profile == null -> {
                    GateTitle(stringResource(R.string.setup_title), stringResource(R.string.setup_subtitle))
                    CredentialSetup(busy, onSave = model::setup)
                }

                else -> {
                    GateTitle(stringResource(R.string.unlock_title))
                    UnlockForm(
                        state.profile.kind, busy || finishingSave, finishingSave,
                        state.profile.hasBiometric && biometricAvailable(), model
                    )
                }
            }
            if (notice != null) {
                Text(noticeText(notice), color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("access-message"))
            }
        }
    }
}

@Composable
private fun GateTitle(title: String, subtitle: String? = null) {
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        if (subtitle != null) {
            Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun ColumnScope.UnlockForm(
    kind: CredentialKind,
    disabled: Boolean,
    finishingSave: Boolean,
    canUseBiometric: Boolean,
    model: MainViewModel
) {
    var secret by remember(kind, LocalSecretEpoch.current) { mutableStateOf("") }
    SecretField(secret, { secret = it }, kind, credentialName(kind), "unlock-secret", !disabled)
    Button(
        onClick = {
            val value = secret.toCharArray()
            secret = ""
            model.unlock(value)
        },
        Modifier.fillMaxWidth().testTag("unlock-submit"),
        enabled = secret.isNotEmpty() && !disabled
    ) { Text(stringResource(R.string.unlock_action)) }
    if (canUseBiometric) {
        OutlinedButton(model::biometricUnlock, Modifier.fillMaxWidth(), enabled = !disabled) {
            Text(stringResource(R.string.biometric_unlock))
        }
    }
    if (disabled) LoadingPanel(if (finishingSave) stringResource(R.string.close_saving) else null)
}

@Composable
internal fun CredentialSetup(busy: Boolean, onSave: (CredentialKind, CharArray) -> Unit) {
    var kind by remember { mutableStateOf(CredentialKind.PASSWORD) }
    var secret by remember(LocalSecretEpoch.current) { mutableStateOf("") }
    var again by remember(LocalSecretEpoch.current) { mutableStateOf("") }
    KindPicker(kind, !busy) {
        kind = it
        secret = ""
        again = ""
    }
    SecretField(secret, { secret = it }, kind, credentialName(kind), "setup-secret", !busy, credentialHint(kind))
    SecretField(again, { again = it }, kind, stringResource(R.string.confirm_credential),
        "setup-confirm", !busy, mismatchHint(secret, again))
    RecoveryNote()
    Button(
        onClick = {
            val value = secret.toCharArray()
            secret = ""
            again = ""
            onSave(kind, value)
        },
        modifier = Modifier.fillMaxWidth().testTag("setup-submit"),
        enabled = !busy && acceptableInput(kind, secret) && secret == again
    ) { Text(stringResource(R.string.setup_action)) }
    if (busy) LoadingPanel()
}

@Composable
internal fun ChangeCredentialForm(current: CredentialKind, busy: Boolean, model: MainViewModel) {
    var kind by remember(current) { mutableStateOf(current) }
    var old by remember(current, LocalSecretEpoch.current) { mutableStateOf("") }
    var secret by remember(current, LocalSecretEpoch.current) { mutableStateOf("") }
    var again by remember(current, LocalSecretEpoch.current) { mutableStateOf("") }
    SecretField(old, { old = it }, current, stringResource(R.string.current_credential), "current-secret", !busy)
    KindPicker(kind, !busy) {
        kind = it
        secret = ""
        again = ""
    }
    SecretField(secret, { secret = it }, kind, credentialName(kind), "change-secret", !busy, credentialHint(kind))
    SecretField(again, { again = it }, kind, stringResource(R.string.confirm_credential), "change-confirm",
        !busy, mismatchHint(secret, again))
    RecoveryNote()
    Button(
        onClick = {
            val previous = old.toCharArray()
            val next = secret.toCharArray()
            old = ""
            secret = ""
            again = ""
            model.changeCredential(previous, kind, next)
        },
        Modifier.fillMaxWidth(),
        enabled = old.isNotEmpty() && !busy && acceptableInput(kind, secret) && secret == again
    ) { Text(stringResource(R.string.change_action)) }
    if (busy) LoadingPanel()
}

@Composable
private fun KindPicker(kind: CredentialKind, enabled: Boolean, change: (CredentialKind) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(stringResource(R.string.credential_kind), style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (candidate in CredentialKind.entries) {
                FilterChip(
                    selected = candidate == kind,
                    onClick = { change(candidate) },
                    label = { Text(credentialName(candidate)) },
                    enabled = enabled,
                    modifier = Modifier.testTag("kind-${candidate.name}")
                )
            }
        }
    }
}

@Composable
internal fun SecretField(
    value: String,
    update: (String) -> Unit,
    kind: CredentialKind,
    label: String,
    testTag: String,
    enabled: Boolean,
    hint: String? = null
) {
    var visible by remember(kind, LocalSecretEpoch.current) { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = { input ->
            update(if (kind == CredentialKind.PIN) input.filter { it in '0'..'9' }.take(12) else input.takeText(128))
        },
        Modifier.fillMaxWidth().testTag(testTag),
        singleLine = true,
        enabled = enabled,
        label = { Text(label) },
        supportingText = if (hint == null) null else ({ Text(hint) }),
        trailingIcon = {
            TextButton(onClick = { visible = !visible }, enabled = enabled) {
                Text(stringResource(if (visible) R.string.hide_credential else R.string.show_credential))
            }
        },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(
            autoCorrectEnabled = false,
            keyboardType = if (kind == CredentialKind.PIN) KeyboardType.NumberPassword else KeyboardType.Password
        )
    )
}

@Composable
internal fun RecoveryNote() {
    Surface(
        Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Text(stringResource(R.string.recovery_warning), Modifier.padding(14.dp),
            style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun credentialHint(kind: CredentialKind): String =
    stringResource(if (kind == CredentialKind.PIN) R.string.pin_hint else R.string.password_hint)

@Composable
private fun credentialName(kind: CredentialKind): String =
    stringResource(if (kind == CredentialKind.PIN) R.string.pin else R.string.password)

@Composable
private fun mismatchHint(secret: String, again: String): String? =
    if (again.isNotEmpty() && again != secret) stringResource(R.string.credential_mismatch) else null

private fun acceptableInput(kind: CredentialKind, input: String): Boolean =
    if (kind == CredentialKind.PIN) input.length in 6..12 else input.length in 10..128 &&
        input.any { !it.isWhitespace() }
