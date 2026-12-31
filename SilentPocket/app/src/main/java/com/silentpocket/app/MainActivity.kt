package com.silentpocket.app

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.silentpocket.app.security.BiometricOperation
import com.silentpocket.app.ui.MainViewModel
import com.silentpocket.app.ui.PickerRequest
import com.silentpocket.app.ui.PromptEvent
import com.silentpocket.app.ui.SilentPocketRoot
import com.silentpocket.app.ui.VaultViewModel
import com.silentpocket.app.ui.usesDarkColors
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    private val model by viewModels<MainViewModel> {
        viewModelFactory { initializer { MainViewModel((application as SilentPocketApp).services) } }
    }
    private val stage by viewModels<VaultViewModel> {
        viewModelFactory { initializer { VaultViewModel((application as SilentPocketApp).services) } }
    }
    private val filePicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        val uris = if (result.resultCode == Activity.RESULT_OK && data != null) {
            buildList<Uri> {
                data.data?.let(::add)
                data.clipData?.let { clip ->
                    repeat(clip.itemCount) { index -> clip.getItemAt(index).uri?.let(::add) }
                }
            }.distinct()
        } else emptyList()
        stage.picked(uris)
    }
    private val photoPicker = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) {
        stage.picked(it)
    }
    private lateinit var biometric: BiometricPrompt
    private val displayOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) model.lock()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        handleReminder(intent)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setRecentsScreenshotEnabled(false)
        window.decorView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        window.decorView.importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS

        biometric = BiometricPrompt(this, ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    model.biometricSuccess(result.cryptoObject?.cipher)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    model.biometricError(
                        quiet = errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                            errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                            errorCode == BiometricPrompt.ERROR_CANCELED
                    )
                }
            }
        )
        ContextCompat.registerReceiver(this, displayOff, IntentFilter(Intent.ACTION_SCREEN_OFF),
            ContextCompat.RECEIVER_NOT_EXPORTED)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                model.prompts.collect { event ->
                    when (event) {
                        is PromptEvent.Show -> if (model.isPending(event.operation)) showBiometric(event.operation)
                        PromptEvent.Cancel -> biometric.cancelAuthentication()
                    }
                }
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                stage.pickerRequests.collect(::showPicker)
            }
        }

        setContent {
            val settings by model.settings.collectAsStateWithLifecycle()
            val opened by model.unlocked.collectAsStateWithLifecycle()
            val dark = usesDarkColors(settings.theme)
            SideEffect {
                val bars = WindowCompat.getInsetsController(window, window.decorView)
                bars.isAppearanceLightStatusBars = !dark
                bars.isAppearanceLightNavigationBars = !dark
                applyWindowProtection()
            }
            SilentPocketRoot(model, stage, settings, opened) {
                BiometricManager.from(this).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
                    BiometricManager.BIOMETRIC_SUCCESS
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleReminder(intent)
    }

    private fun handleReminder(intent: Intent) {
        if (intent.action == com.silentpocket.app.reminders.ReminderCenter.ACTION) {
            model.showAgenda.value = true
            intent.action = Intent.ACTION_MAIN
        }
    }

    override fun onStart() {
        super.onStart()
        model.started()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) (application as SilentPocketApp).services.clipboard.clearExpired()
    }

    override fun onResume() {
        super.onResume()
        applyWindowProtection(resumed = true)
    }

    override fun onPause() {
        model.clearSecrets()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        super.onPause()
    }

    override fun onStop() {
        model.stopped(isChangingConfigurations)
        super.onStop()
    }

    override fun onDestroy() {
        unregisterReceiver(displayOff)
        super.onDestroy()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        model.interaction()
    }

    private fun applyWindowProtection(resumed: Boolean = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
        if (model.settings.value.secureWindow ||
            model.unlocked.value == null || !resumed
        ) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    private fun showPicker(request: PickerRequest) {
        try {
            when (request) {
                is PickerRequest.Import -> {
                    if (request.photos) {
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    } else {
                        filePicker.launch(localDocument(Intent.ACTION_OPEN_DOCUMENT, "*/*")
                            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true))
                    }
                }
                is PickerRequest.Export -> {
                    val extension = request.extension.takeIf { it.isNotEmpty() }?.let { ".$it" }.orEmpty()
                    filePicker.launch(localDocument(Intent.ACTION_CREATE_DOCUMENT, request.mime)
                        .putExtra(Intent.EXTRA_TITLE, getString(R.string.vault_doc) + extension))
                }
                PickerRequest.MakeBackup -> filePicker.launch(localDocument(Intent.ACTION_CREATE_DOCUMENT, "application/octet-stream")
                    .putExtra(Intent.EXTRA_TITLE, "SilentPocket.spbackup"))
                PickerRequest.MakeRescue -> filePicker.launch(localDocument(Intent.ACTION_CREATE_DOCUMENT, "application/octet-stream")
                    .putExtra(Intent.EXTRA_TITLE, "SilentPocket-RESCUE-INCOMPLETE.spbackup"))
                PickerRequest.ReadBackup, PickerRequest.VerifyBackup -> filePicker.launch(localDocument(Intent.ACTION_OPEN_DOCUMENT, "*/*"))
            }
        } catch (_: RuntimeException) {
            stage.pickerFailed()
        }
    }

    private fun localDocument(action: String, mime: String): Intent =
        Intent(action).addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_LOCAL_ONLY, true)

    private fun showBiometric(operation: BiometricOperation) {
        try {
            val title = if (operation is BiometricOperation.Enroll) R.string.biometric_enable
                else R.string.unlock_title
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle(getString(title))
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setNegativeButtonText(getString(R.string.cancel))
                .build()
            biometric.authenticate(info, BiometricPrompt.CryptoObject(operation.cipher))
        } catch (_: IllegalStateException) {
            model.biometricError(quiet = false)
        } catch (_: IllegalArgumentException) {
            model.biometricError(quiet = false)
        }
    }
}
