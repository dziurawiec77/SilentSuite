package com.silentpocket.app.ui

import android.os.SystemClock
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.silentpocket.app.R
import kotlinx.coroutines.delay

@Composable
internal fun Glyph(@DrawableRes id: Int, modifier: Modifier = Modifier, label: String? = null) {
    Icon(painterResource(id), contentDescription = label, modifier = modifier)
}

@Composable
internal fun BackButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) { Glyph(R.drawable.ic_back, label = stringResource(R.string.back)) }
}

@Composable
internal fun BrandMark(modifier: Modifier = Modifier) {
    androidx.compose.foundation.Image(painterResource(R.drawable.brand_badge), null, modifier)
}

@Composable
internal fun PageColumn(content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 780.dp).fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 22.dp, end = 22.dp, top = 14.dp, bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            content = content
        )
    }
}

@Composable
internal fun EmptyPanel(@DrawableRes icon: Int, title: String, description: String? = null) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Glyph(icon, modifier = Modifier.size(28.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            if (description != null) {
                Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
internal fun LoadingPanel(label: String? = null) {
    Column(
        Modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
        if (label != null) Text(label, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun noticeText(notice: Notice): String {
    if (notice.message == Message.WAIT) {
        var seconds by remember(notice.deadline) { mutableLongStateOf(secondsLeft(notice.deadline)) }
        LaunchedEffect(notice.deadline) {
            while (seconds > 0) {
                delay(250)
                seconds = secondsLeft(notice.deadline)
            }
        }
        return if (seconds == 0L) stringResource(R.string.wait_ready)
        else stringResource(R.string.wait_to_retry, seconds)
    }
    return stringResource(when (notice.message) {
        Message.WRONG_CREDENTIAL -> R.string.wrong_credential
        Message.INVALID_CREDENTIAL -> R.string.invalid_credential
        Message.AUTH_ERROR -> R.string.auth_error
        Message.BIOMETRIC_ERROR -> R.string.biometric_error
        Message.NOTE_ERROR -> R.string.note_error
        Message.SAVE_ERROR -> R.string.save_error
        Message.DRAFT_UNPROTECTED -> R.string.draft_unprotected
        Message.FOLDER_NOT_EMPTY -> R.string.folder_not_empty
        Message.STORAGE_ERROR -> R.string.storage_error
        Message.CREDENTIAL_CHANGED -> R.string.credential_changed
        Message.WAIT -> R.string.wait_ready
    })
}

private fun secondsLeft(deadline: Long): Long =
    (deadline - SystemClock.elapsedRealtime() + 999).coerceAtLeast(0) / 1000
