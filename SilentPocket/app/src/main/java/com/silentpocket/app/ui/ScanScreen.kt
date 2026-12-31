package com.silentpocket.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.util.Size
import android.view.Surface
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as CanvasSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.silentpocket.app.R
import com.silentpocket.app.data.takeText
import com.silentpocket.app.scan.ScanCrop
import com.silentpocket.app.scan.ScanRepository
import com.silentpocket.app.scan.contrastValues
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor

@Composable
internal fun ScanScreen(state: VaultUi, model: VaultViewModel, close: () -> Unit) {
    var discard by remember { mutableStateOf(false) }
    val defaultTitle = stringResource(R.string.scan_default_name)
    var title by remember { mutableStateOf(defaultTitle) }
    val requestExit = {
        if (state.photo != null || state.pages.isNotEmpty()) discard = true else model.discardScan()
    }
    BackHandler(onBack = requestExit)
    LaunchedEffect(state.scan) { if (!state.scan) close() }

    PageColumn {
        val image = state.photo
        if (image != null) {
            CropPage(image, model)
        } else {
            if (state.pages.size < ScanRepository.MAX_PAGES) ScanCamera(model::captured, model::notifyCameraError)
            if (state.pages.isNotEmpty()) {
                Text(stringResource(R.string.scan_pages_total, state.pages.size, ScanRepository.MAX_PAGES),
                    style = MaterialTheme.typography.titleMedium)
                state.pages.forEachIndexed { index, page ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.scan_page_label, index + 1), Modifier.weight(1f))
                        TextButton({ model.removePage(page.id) }) { Text(stringResource(R.string.scan_remove_page)) }
                    }
                }
                OutlinedTextField(title, { title = it.takeText(180) }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.scan_document_name)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
                Button({ model.finishScan(title) }, enabled = title.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.scan_save))
                }
            }
        }
    }

    if (discard) {
        AlertDialog(
            onDismissRequest = { discard = false },
            title = { Text(stringResource(R.string.scan_discard_title)) },
            text = { Text(stringResource(R.string.scan_discard_detail)) },
            confirmButton = {
                Button(onClick = model::discardScan) { Text(stringResource(R.string.scan_discard)) }
            },
            dismissButton = { TextButton({ discard = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}

@Composable
private fun CropPage(bitmap: Bitmap, model: VaultViewModel) {
    var crop by remember(bitmap) { mutableStateOf(ScanCrop()) }
    Box(Modifier.fillMaxWidth().height(295.dp), contentAlignment = Alignment.Center) {
        Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
            colorFilter = ColorFilter.colorMatrix(ColorMatrix(contrastValues(crop.contrast))))
        val border = MaterialTheme.colorScheme.primary
        Canvas(Modifier.fillMaxSize()) {
            val scale = minOf(size.width / bitmap.width, size.height / bitmap.height)
            val imageWidth = bitmap.width * scale
            val imageHeight = bitmap.height * scale
            val x = (size.width - imageWidth) / 2
            val y = (size.height - imageHeight) / 2
            val area = crop.rectangle(bitmap.width, bitmap.height)
            val left = x + area.left * scale
            val top = y + area.top * scale
            val right = x + area.right * scale
            val bottom = y + area.bottom * scale
            val shade = Color.Black.copy(alpha = .46f)
            drawRect(shade, Offset(x, y), CanvasSize(imageWidth, top - y))
            drawRect(shade, Offset(x, bottom), CanvasSize(imageWidth, y + imageHeight - bottom))
            drawRect(shade, Offset(x, top), CanvasSize(left - x, bottom - top))
            drawRect(shade, Offset(right, top), CanvasSize(x + imageWidth - right, bottom - top))
            drawRect(border, Offset(left, top), CanvasSize(right - left, bottom - top), style = Stroke(2.dp.toPx()))
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(model::rotatePhoto, Modifier.weight(1f)) { Text(stringResource(R.string.scan_rotate)) }
        Button({ model.keepPage(crop) }, Modifier.weight(1f)) { Text(stringResource(R.string.scan_accept)) }
    }
    TextButton(model::discardPhoto) { Text(stringResource(R.string.scan_retake)) }
    Text(stringResource(R.string.scan_crop), style = MaterialTheme.typography.titleMedium)
    ScanSlider(R.string.scan_left, crop.left, 0f..0.45f) { crop = crop.copy(left = it) }
    ScanSlider(R.string.scan_top, crop.top, 0f..0.45f) { crop = crop.copy(top = it) }
    ScanSlider(R.string.scan_right, crop.right, 0f..0.45f) { crop = crop.copy(right = it) }
    ScanSlider(R.string.scan_bottom, crop.bottom, 0f..0.45f) { crop = crop.copy(bottom = it) }
    ScanSlider(R.string.scan_contrast, crop.contrast, 0.6f..2f) { crop = crop.copy(contrast = it) }
}

@Composable
private fun ScanSlider(label: Int, value: Float, range: ClosedFloatingPointRange<Float>, change: (Float) -> Unit) {
    Column {
        Text(stringResource(label), style = MaterialTheme.typography.bodyMedium)
        val description = stringResource(label)
        Slider(value = value, onValueChange = change, valueRange = range,
            modifier = Modifier.semantics { contentDescription = description })
    }
}

@Composable
private fun ScanCamera(onImage: (ByteArray, Int) -> Unit, error: () -> Unit) {
    val context = LocalContext.current
    val hasCamera = remember(context) { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    var permitted by remember(context) {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED)
    }
    var denied by remember { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        permitted = allowed
        denied = !allowed
    }

    when {
        !hasCamera -> EmptyPanel(R.drawable.ic_scan, stringResource(R.string.scan_camera_error))
        permitted -> CameraView(onImage, error)
        else -> {
            Text(stringResource(if (denied) R.string.scan_camera_denied else R.string.scan_camera_permission))
            Button({ request.launch(Manifest.permission.CAMERA) }) { Text(stringResource(R.string.scan_camera_open)) }
        }
    }
}

@SuppressLint("MissingPermission")
@Composable
private fun CameraView(onImage: (ByteArray, Int) -> Unit, onError: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val main = remember(context) { ContextCompat.getMainExecutor(context) }
    val background = remember { Dispatchers.IO.asExecutor() }
    val deliver by rememberUpdatedState(onImage)
    val fail by rememberUpdatedState(onError)
    val previewView = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FIT_CENTER
        }
    }
    val preview = remember { Preview.Builder().build() }
    val capture = remember {
        val resolution = ResolutionSelector.Builder().setResolutionStrategy(
            ResolutionStrategy(Size(1600, 1200), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
        ).build()
        ImageCapture.Builder().setResolutionSelector(resolution)
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
    }
    val alive = remember(lifecycle, previewView) { AtomicBoolean(false) }
    var ready by remember { mutableStateOf(false) }
    var taking by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf(false) }

    DisposableEffect(lifecycle, previewView, capture) {
        alive.set(true)
        var bound: ProcessCameraProvider? = null
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (alive.get()) {
                try {
                    val provider = future.get()
                    val selector = if (provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA))
                        CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
                    preview.setSurfaceProvider(previewView.surfaceProvider)
                    provider.bindToLifecycle(lifecycle, selector, preview, capture)
                    bound = provider
                    ready = true
                } catch (_: Exception) {
                    cameraError = true
                    fail()
                }
            }
        }, main)
        onDispose {
            alive.set(false)
            bound?.unbind(preview, capture)
        }
    }

    if (cameraError) {
        EmptyPanel(R.drawable.ic_scan, stringResource(R.string.scan_camera_error))
        return
    }
    AndroidView(factory = { previewView }, modifier = Modifier.fillMaxWidth().height(290.dp))
    if (!ready) Text(stringResource(R.string.scan_camera_starting))
    Button(
        onClick = {
            taking = true
            capture.targetRotation = previewView.display?.rotation ?: Surface.ROTATION_0
            capture.takePicture(background, object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    try {
                        val rotation = image.imageInfo.rotationDegrees
                        val plane = image.planes.firstOrNull()?.buffer
                        if (image.format != ImageFormat.JPEG || plane == null || plane.remaining() > 25 * 1024 * 1024) {
                            main.execute {
                                if (alive.get()) {
                                    taking = false
                                    fail()
                                }
                            }
                            return
                        }
                        val bytes = ByteArray(plane.remaining()).also { plane.get(it) }
                        main.execute {
                            if (alive.get()) {
                                taking = false
                                deliver(bytes, rotation)
                            } else {
                                bytes.fill(0)
                            }
                        }
                    } catch (_: Exception) {
                        main.execute {
                            if (alive.get()) {
                                taking = false
                                fail()
                            }
                        }
                    } finally {
                        image.close()
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    main.execute {
                        if (alive.get()) {
                            taking = false
                            fail()
                        }
                    }
                }
            })
        },
        enabled = ready && !taking,
        modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp)
    ) { Text(stringResource(R.string.scan_capture)) }
}
