package com.personal.vehicleledger

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.activity.viewModels
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.personal.vehicleledger.ui.AppLock
import com.personal.vehicleledger.ui.MainViewModel
import com.pvl.domain.DomainResult
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.io.File
import java.time.Duration

/** With app lock on, a file picker takes the person out of the app and back. Nothing may be lost on the way. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h1600dp")
class AppLockPickerTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var app: VehicleLedgerApp
    private lateinit var container: AppContainer
    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before
    fun openUnlocked() {
        app = ApplicationProvider.getApplicationContext()
        container = AppContainer(app, inMemoryDb = true)
        app.replaceContainerForTest(container)
        runBlocking {
            val vehicleId = (container.repo.createVehicleWithDefaultTank("NTorq 125") as DomainResult.Ok).value
            container.prefs.update { it.copy(biometricLock = true, localeTag = "en", activeVehicleId = vehicleId) }
        }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitFor("MotoLedger is locked")
        unlock()
        waitFor("NTorq 125")
    }

    @After
    fun close() {
        scenario.close()
        container.db.close()
    }

    /** One walk through the app, because Compose only follows state changes in the first activity of a test run. */
    @Test
    fun nothingIsLostOnTheWayToAPickerAndBack() {
        typedEntrySurvivesLeavingTheAppAndTurningThePhone()
        openBackupTab()
        backupIsWrittenWithoutUnlockingAgain()
        backupKeepsItsPasswordWhenThePickerStayedOpenSoLongThatTheAppLocked()
        emptyBackupIsExplained()
        restoreAsksBeforeReplacingRecords()
    }

    private fun typedEntrySurvivesLeavingTheAppAndTurningThePhone() {
        waitFor("+ Cost")
        compose.onNodeWithText("+ Cost").performClick()
        waitFor("Title (optional)")
        compose.onNodeWithText("Title (optional)").performScrollTo().performTextInput("Bridge toll")
        scenario.recreate()
        waitFor("Bridge toll")
        scenario.moveToState(Lifecycle.State.CREATED)
        scenario.moveToState(Lifecycle.State.RESUMED)
        waitFor("MotoLedger is locked")
        unlock()
        waitFor("Bridge toll")
        compose.onNodeWithContentDescription("Back").performClick()
        waitFor("Discard")
        compose.onNodeWithText("Discard").performClick()
        waitFor("NTorq 125")
    }

    private fun backupIsWrittenWithoutUnlockingAgain() {
        val file = pickFileFor("Back up now", away = Duration.ofSeconds(20))
        waitFor("Backup saved.")
        assertRestorable(file, password = null)
    }

    private fun backupKeepsItsPasswordWhenThePickerStayedOpenSoLongThatTheAppLocked() {
        compose.onNodeWithText("Password (optional)").performTextInput("correct horse")
        val file = pickFileFor("Back up now", away = LONG)
        waitFor("MotoLedger is locked")
        unlock()
        waitFor("Backup saved. You'll need the password to restore it.")
        assertRestorable(file, password = "correct horse")
        assertTrue(container.backupEngine.inspectBytes(file.readBytes(), null) is DomainResult.Err)
    }

    private fun emptyBackupIsExplained() {
        pickFileFor("Restore", away = Duration.ofSeconds(5))
        waitFor("This backup file is empty", substring = true)
    }

    private fun restoreAsksBeforeReplacingRecords() {
        val backup = folder.newFile("earlier.pvl.zip")
        runBlocking { container.backupEngine.exportToStream(backup.outputStream(), "correct horse") }
        pickFileFor("Restore", away = LONG, file = backup)
        waitFor("MotoLedger is locked")
        unlock()
        waitFor("Replace everything with this backup?")
    }

    private fun openBackupTab() {
        compose.onNodeWithText("More").performClick()
        waitFor("Backup, Restore", substring = true)
        compose.onNodeWithText("Backup, Restore", substring = true).performClick()
        waitFor(app.getString(R.string.import_tab_backup))
        compose.onNodeWithText(app.getString(R.string.import_tab_backup)).performClick()
        waitFor("Back up now")
    }

    /** Presses [button], stays in the system's file picker for [away], then comes back with [file]. */
    private fun pickFileFor(button: String, away: Duration, file: File = folder.newFile()): File {
        compose.onNodeWithText(button).performClick()
        var request: Intent? = null
        scenario.onActivity { request = shadowOf(it).peekNextStartedActivityForResult()?.intent }
        scenario.moveToState(Lifecycle.State.CREATED)
        ShadowSystemClock.advanceBy(away)
        scenario.moveToState(Lifecycle.State.STARTED)
        scenario.onActivity {
            shadowOf(it).receiveResult(checkNotNull(request) { "no picker was opened" }, Activity.RESULT_OK, Intent().setData(Uri.fromFile(file)))
        }
        scenario.moveToState(Lifecycle.State.RESUMED)
        return file
    }

    private fun unlock() = scenario.onActivity { it.viewModels<MainViewModel>().value.appLock.unlock() }

    private fun waitFor(text: String, substring: Boolean = false) {
        repeat(300) {
            shadowOf(Looper.getMainLooper()).idle()
            if (compose.onAllNodes(hasText(text, substring)).fetchSemanticsNodes().isNotEmpty()) return
            Thread.sleep(20)
        }
        val shown = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).fetchSemanticsNodes()
            .map { it.config[SemanticsProperties.Text].joinToString() }
        throw AssertionError("\"$text\" did not appear. Shown: $shown")
    }

    private fun assertRestorable(file: File, password: String?) {
        val manifest = (container.backupEngine.inspectBytes(file.readBytes(), password) as DomainResult.Ok).value
        assertEquals(1, manifest.counts["vehicles"])
    }

    private companion object {
        val LONG: Duration = Duration.ofMillis(AppLock.PICKER_LIMIT_MS + 1_000)
    }
}
