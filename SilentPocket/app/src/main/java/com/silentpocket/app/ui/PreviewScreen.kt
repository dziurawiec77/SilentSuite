package com.silentpocket.app.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.silentpocket.app.R
import com.silentpocket.app.vault.VaultItem
import com.silentpocket.app.vault.VaultPreview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext

@Composable
internal fun PreviewScreen(item: VaultItem, model: VaultViewModel, close: () -> Unit) {
    BackHandler(onBack = close)
    var resource by remember(item.id) { mutableStateOf<VaultPreview?>(null) }
    var failed by remember(item.id) { mutableStateOf(false) }

    LaunchedEffect(item.id) {
        try {
            model.showPreview(item.id) {
                resource = it
                awaitCancellation()
            }
        } catch (_: TimeoutCancellationException) {
            failed = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }

    PageColumn {
        Text(item.name, style = MaterialTheme.typography.titleLarge)
        when (val value = resource) {
            is VaultPreview.Pdf -> PdfPages(value, item.name)
            is VaultPreview.Image -> PreviewImage(value.bitmap, item.name)
            null -> {
                if (failed) EmptyPanel(R.drawable.ic_notes, stringResource(R.string.vault_preview_error))
                else LoadingPanel(stringResource(R.string.vault_verify_preview))
            }
        }
    }
}

@Composable
private fun PdfPages(pdf: VaultPreview.Pdf, title: String) {
    var page by remember(pdf) { mutableIntStateOf(0) }
    var image by remember(pdf, page) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(pdf, page) { mutableStateOf(false) }

    LaunchedEffect(pdf, page) {
        try {
            image = withContext(Dispatchers.IO) { pdf.page(page) }
        } catch (_: TimeoutCancellationException) {
            failed = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }

    Text(stringResource(R.string.vault_page, page + 1, pdf.pages), style = MaterialTheme.typography.titleMedium)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton({ page-- }, Modifier.weight(1f), enabled = !failed && image != null && page > 0) {
            Text(stringResource(R.string.vault_page_previous))
        }
        OutlinedButton({ page++ }, Modifier.weight(1f), enabled = !failed && image != null && page + 1 < pdf.pages) {
            Text(stringResource(R.string.vault_page_next))
        }
    }
    val frame = image
    when {
        failed -> EmptyPanel(R.drawable.ic_notes, stringResource(R.string.vault_preview_error))
        frame == null -> LoadingPanel()
        else -> PreviewImage(frame, title)
    }
}

@Composable
private fun PreviewImage(bitmap: Bitmap, label: String) {
    Image(bitmap.asImageBitmap(), label, Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 740.dp),
        contentScale = ContentScale.Fit)
}
