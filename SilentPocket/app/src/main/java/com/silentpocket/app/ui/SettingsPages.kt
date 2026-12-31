package com.silentpocket.app.ui

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.core.os.LocaleListCompat
import com.silentpocket.app.R
import com.silentpocket.app.data.AutoLock
import com.silentpocket.app.data.ThemeChoice
import com.silentpocket.app.data.UserSettings
import com.silentpocket.app.security.AuthSummary

@Composable
internal fun SettingsScreen(
    settings: UserSettings,
    profile: AuthSummary?,
    busy: Boolean,
    biometricAvailable: Boolean,
    model: MainViewModel,
    change: () -> Unit,
    about: () -> Unit
) {
    var generator by remember { mutableStateOf(false) }
    var bioConfirm by remember(LocalSecretEpoch.current) { mutableStateOf(false) }
    if (bioConfirm && profile != null) {
        var secret by remember(LocalSecretEpoch.current) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { bioConfirm = false },
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            title = { Text(stringResource(R.string.biometric_confirm)) },
            text = { SecretField(secret, { secret = it }, profile.kind,
                stringResource(R.string.current_credential), "biometric-secret", !busy) },
            confirmButton = {
                Button({
                    val value = secret.toCharArray()
                    secret = ""
                    bioConfirm = false
                    if (profile.hasBiometric) model.disableBiometric(value) else model.enableBiometric(value)
                }, enabled = secret.isNotEmpty() && !busy) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton({ bioConfirm = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
    if (generator) Generator { generator = false }
    val tag = AppCompatDelegate.getApplicationLocales()[0]?.language.orEmpty()
    val language = AppLanguage.entries.firstOrNull { it.tag == tag } ?: AppLanguage.SYSTEM
    PageColumn {
        SectionTitle(stringResource(R.string.appearance))
        SettingMenu(R.string.theme, settings.theme, ThemeChoice.entries, ThemeChoice::label, model::theme)
        SettingMenu(R.string.language, language, AppLanguage.entries, AppLanguage::label, onSelect = {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(it.tag))
        })
        SectionTitle(stringResource(R.string.security))
        SettingMenu(R.string.auto_lock, settings.autoLock, AutoLock.entries, AutoLock::label,
            model::autoLock, R.string.auto_lock_subtitle)

        val maskLabel = stringResource(R.string.mask_lists)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(maskLabel, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Switch(settings.maskLists, model::maskLists, modifier = Modifier.testTag("mask-lists")
                .semantics { contentDescription = maskLabel })
        }
        OutlinedButton({ generator = true }, Modifier.fillMaxWidth().testTag("generator")) {
            Text(stringResource(R.string.generator))
        }
        Text(stringResource(R.string.clip_warning), style = MaterialTheme.typography.bodyMedium)
        val shotLabel = stringResource(R.string.prevent_screenshots)
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.prevent_screenshots), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.prevent_screenshots_body), style = MaterialTheme.typography.bodyMedium)
                }
                Switch(
                    checked = settings.secureWindow,
                    onCheckedChange = model::secureWindow,
                    modifier = Modifier.testTag("screenshot-setting").semantics { contentDescription = shotLabel }
                )
            }
        }

        if (profile != null) {
            OutlinedButton(change, Modifier.fillMaxWidth(), enabled = !busy) {
                Text(stringResource(R.string.change_credential))
            }
            val bioEnabled = profile.hasBiometric
            val bioLabel = if (bioEnabled) R.string.biometric_disable else R.string.biometric_enable
            val bioDescription = when {
                !biometricAvailable -> R.string.biometric_unavailable
                bioEnabled -> R.string.biometric_active
                else -> R.string.biometric_description
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    { bioConfirm = true },
                    Modifier.fillMaxWidth(), enabled = !busy && (bioEnabled || biometricAvailable)
                ) { Text(stringResource(bioLabel)) }
                Text(stringResource(bioDescription), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        OutlinedButton(about, Modifier.fillMaxWidth().testTag("about-app")) { Text(stringResource(R.string.about)) }
    }
}

@Composable
internal fun AboutScreen() {
    PageColumn {
        BrandMark(Modifier.size(88.dp))
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
        Text(stringResource(R.string.about_version), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stringResource(R.string.about_credit), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.about_body))
        Text(stringResource(R.string.about_local_data))
        RecoveryNote()
        Text(stringResource(R.string.privacy_title), style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() })
        Text(stringResource(R.string.privacy_body), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 4.dp).semantics { heading() })
}

@Composable
private fun <T> SettingMenu(
    title: Int,
    current: T,
    options: List<T>,
    optionLabel: (T) -> Int,
    onSelect: (T) -> Unit,
    subtitle: Int? = null
) {
    var open by remember { mutableStateOf(false) }
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            if (subtitle != null) Text(stringResource(subtitle), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Box {
                OutlinedButton({ open = true }, modifier = Modifier.testTag("setting-$title")) {
                    Text(stringResource(optionLabel(current)))
                }
                DropdownMenu(open, { open = false }) {
                    for (option in options) {
                        DropdownMenuItem(
                            text = { Text(stringResource(optionLabel(option))) },
                            modifier = Modifier.testTag("setting-$title-option-${optionLabel(option)}"),
                            trailingIcon = if (option == current) ({ Glyph(R.drawable.ic_check) }) else null,
                            onClick = {
                                open = false
                                onSelect(option)
                            }
                        )
                    }
                }
            }
        }
    }
}

private enum class AppLanguage(val tag: String, val label: Int) {
    SYSTEM("", R.string.language_system), ENGLISH("en", R.string.language_english), POLISH("pl", R.string.language_polish)
}

private fun ThemeChoice.label(): Int = when (this) {
    ThemeChoice.SYSTEM -> R.string.theme_system
    ThemeChoice.LIGHT -> R.string.theme_light
    ThemeChoice.DARK -> R.string.theme_dark
    ThemeChoice.AMOLED -> R.string.theme_amoled
}

internal fun AutoLock.label(): Int = when (this) {
    AutoLock.IMMEDIATE -> R.string.lock_immediately
    AutoLock.SEC_30 -> R.string.lock_30_seconds
    AutoLock.MIN_1 -> R.string.lock_1_minute
    AutoLock.MIN_5 -> R.string.lock_5_minutes
    AutoLock.MIN_15 -> R.string.lock_15_minutes
    AutoLock.MIN_30 -> R.string.lock_30_minutes
}
