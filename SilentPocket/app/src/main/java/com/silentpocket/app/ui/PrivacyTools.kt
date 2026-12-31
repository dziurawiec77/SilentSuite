@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
package com.silentpocket.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.silentpocket.app.R
import com.silentpocket.app.SilentPocketApp
import com.silentpocket.app.security.Passwords
import com.silentpocket.app.security.PrivateClipboard
import kotlin.math.roundToInt

internal val LocalMask = compositionLocalOf { false }

@Composable
internal fun listLabel(value: String): String =
    if (LocalMask.current) stringResource(R.string.masked) else value

@Composable
private fun clipboard() = (LocalContext.current.applicationContext as SilentPocketApp).services.clipboard

private fun PrivateClipboard.writePlain(entry: ClipEntry?) {
    val data = entry?.clipData ?: return
    if (data.itemCount == 1) data.getItemAt(0).text?.let { copy(it.toString()) }
}

@Composable
internal fun ProtectCopies(content: @Composable () -> Unit) {
    val system = LocalClipboard.current
    val legacy = LocalClipboardManager.current
    val protectedClip = clipboard()
    val secured = remember(system) {
        object : Clipboard by system {
            override suspend fun setClipEntry(clipEntry: ClipEntry?) = protectedClip.writePlain(clipEntry)
        }
    }
    val compatible = remember(legacy) {
        object : ClipboardManager by legacy {
            override fun setText(annotatedString: AnnotatedString) { protectedClip.copy(annotatedString.text) }
            override fun setClip(clipEntry: ClipEntry?) = protectedClip.writePlain(clipEntry)
        }
    }
    CompositionLocalProvider(LocalClipboard provides secured, LocalClipboardManager provides compatible, content = content)
}

@Composable
internal fun CopyAction(value: String, label: Int) {
    val clipboard = clipboard()
    var confirm by remember(value, LocalSecretEpoch.current) { mutableStateOf(false) }
    var failed by remember(value, LocalSecretEpoch.current) { mutableStateOf(false) }
    TextButton({ confirm = true }, enabled = value.isNotEmpty(), modifier = Modifier.testTag("private-copy")) {
        Text(stringResource(label))
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(stringResource(R.string.copy_private)) },
        text = { Text(stringResource(if (failed) R.string.copy_failed else R.string.clip_warning)) },
        confirmButton = {
            Button({
                failed = !clipboard.copy(value)
                if (!failed) confirm = false
            }) { Text(stringResource(R.string.copy_text)) }
        },
        dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable
internal fun Generator(close: () -> Unit) {
    var length by remember { mutableIntStateOf(24) }
    var password by remember { mutableStateOf(Passwords.generate(length)) }
    // Keep the generated value, but always hide it when focus returns.
    var visible by remember(LocalSecretEpoch.current) { mutableStateOf(false) }
    val size = stringResource(R.string.pass_length, length)
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = close,
        title = { Text(stringResource(R.string.generator)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(size, style = MaterialTheme.typography.titleMedium)
                Slider(value = length.toFloat(), onValueChange = {
                    val next = it.roundToInt()
                    if (next != length) {
                        length = next
                        password = Passwords.generate(next)
                        visible = false
                    }
                }, valueRange = 12f..64f, steps = 51,
                    modifier = Modifier.semantics { contentDescription = size })
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primaryContainer) {
                    Text(if (visible) password else stringResource(R.string.masked),
                        Modifier.fillMaxWidth().padding(14.dp), fontFamily = FontFamily.Monospace)
                }
                OutlinedButton({ visible = !visible }, Modifier.fillMaxWidth()) {
                    Text(stringResource(if (visible) R.string.conceal else R.string.reveal))
                }
                Button({ password = Passwords.generate(length); visible = false }, Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.regenerate))
                }
                CopyAction(password, R.string.copy_text)
            }
        },
        confirmButton = { TextButton(close) { Text(stringResource(R.string.done)) } }
    )
}
