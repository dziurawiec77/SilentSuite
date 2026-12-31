package com.silentpocket.app

import android.content.Context
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.test.assertIsEnabled
import androidx.lifecycle.Lifecycle
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.silentpocket.app.data.NotebookDb
import java.io.File
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotebookUiTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test
    fun firstRunNotesLockThemesAndNavigation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assumeFalse(File(context.noBackupFilesDir, "identity.preferences_pb").exists())
        assumeFalse(context.getDatabasePath(NotebookDb.FILE_NAME).exists())

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            waitForTag("kind-PIN")
            compose.onNodeWithTag("kind-PIN").performClick()
            compose.onNodeWithTag("setup-secret").performTextInput("734961")
            compose.onNodeWithTag("setup-confirm").performTextInput("734961")
            submitAccessForm("setup-submit")
            compose.onNodeWithTag("new-note").performClick()
            waitForTag("note-title")
            compose.onNodeWithTag("note-title").performTextInput("UI verification note")
            compose.onNodeWithTag("note-body").performTextInput("Local test content")
            compose.onNodeWithTag("close-editor").performClick()
            waitForTag("new-note")
            compose.onNodeWithTag("tab-vault").performClick()
            compose.onNodeWithTag("vault-screen").assertIsDisplayed()

            compose.onNodeWithTag("tab-settings").performClick()
            val setting = "setting-${R.string.theme}"
            for (choice in listOf(R.string.theme_light, R.string.theme_dark, R.string.theme_amoled, R.string.theme_system)) {
                compose.onNodeWithTag(setting).performScrollTo().assertIsDisplayed().performClick()
                compose.onNodeWithTag("$setting-option-$choice").performClick()
                compose.onNodeWithTag(setting).assertTextContains(context.getString(choice))
            }

            compose.onNodeWithTag("generator").performScrollTo().performClick()
            compose.onNodeWithTag("private-copy").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText(context.getString(R.string.done)).performClick()
            compose.onNodeWithTag("mask-lists").performScrollTo().performClick()
            compose.onNodeWithTag("tab-notes").performClick()
            compose.onNodeWithText(context.getString(R.string.masked)).assertIsDisplayed()
            compose.onNodeWithText("UI verification note").assertDoesNotExist()
            compose.onNodeWithTag("reminders").performClick()
            compose.onNodeWithText(context.getString(R.string.remind_backup)).assertIsDisplayed()
            compose.onNodeWithText(context.getString(R.string.done)).performClick()
            compose.onNodeWithTag("tab-settings").performClick()
            compose.onNodeWithTag("mask-lists").performScrollTo().performClick()
            compose.onNodeWithTag("manual-lock").performClick()
            unlock()
            compose.onNodeWithTag("tab-notes").performClick()
            compose.onNodeWithText("UI verification note").assertIsDisplayed()

            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            unlock()
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            unlock()
            compose.onNodeWithTag("tab-notes").performClick()
            compose.onNodeWithText("UI verification note").assertIsDisplayed()
        }
    }

    private fun unlock() {
        waitForTag("unlock-secret")
        compose.onNodeWithTag("unlock-secret").performTextInput("734961")
        submitAccessForm("unlock-submit")
    }

    private fun waitForTag(tag: String) {
        compose.waitUntil(120_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun submitAccessForm(tag: String) {
        // The soft keyboard can cover the bottom of the scrollable access form.
        compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed().assertIsEnabled().performClick()
        val limit = InstrumentationRegistry.getArguments().getString("authWaitMs")
            ?.toLongOrNull()?.coerceIn(120_000L, 900_000L) ?: 120_000L
        val started = SystemClock.elapsedRealtime()
        compose.waitUntil(limit) {
            if (compose.onAllNodesWithTag("access-message").fetchSemanticsNodes().isNotEmpty()) {
                throw AssertionError("Access screen reported an error after $tag")
            }
            if (compose.onAllNodes(hasTestTag("new-note") and isEnabled()).fetchSemanticsNodes().isNotEmpty()) {
                true
            } else {
                if (SystemClock.elapsedRealtime() - started > 5_000 &&
                    compose.onAllNodes(hasTestTag(tag) and isEnabled()).fetchSemanticsNodes().isNotEmpty()) {
                    throw AssertionError("Access form still enabled after $tag")
                }
                // Yield CPU to the real keystore and database on software-emulated devices.
                SystemClock.sleep(250)
                false
            }
        }
    }
}
