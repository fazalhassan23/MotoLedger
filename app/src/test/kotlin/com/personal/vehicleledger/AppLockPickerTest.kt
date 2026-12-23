package com.personal.vehicleledger

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.util.Base64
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
import com.personal.vehicleledger.data.db.TripEntity
import com.personal.vehicleledger.providers.ReceiptOcrEngine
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
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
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
        container = AppContainer(app, inMemoryDb = true, ocrEngine = ReceiptOcrEngine(app) { RECEIPT_TEXT })
        app.replaceContainerForTest(container)
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        runBlocking {
            val vehicleId = (container.repo.createVehicleWithDefaultTank("NTorq 125") as DomainResult.Ok).value
            container.db.tripDao().upsert(
                TripEntity(
                    id = TRIP, vehicleId = vehicleId, source = "GPS", status = "SAVED", startLocal = "2026-03-05T09:00:00",
                    zone = "Asia/Dhaka", distanceM = 12_345, activeDurationMs = 1_234_567, startLabel = "Office",
                    createdMs = 1, updatedMs = 1,
                )
            )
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
        receiptIsReadEvenAfterALongWait()
        editedTripKeepsItsExactRecording()
        reminderFormSurvivesTheLock()
        openBackupTab()
        backupIsWrittenWithoutUnlockingAgain()
        backupKeepsItsPasswordWhenThePickerStayedOpenSoLongThatTheAppLocked()
        emptyBackupIsExplained()
        leavingFromThePickerLocks()
        restoreAsksBeforeReplacingRecords()
        dailyBackupFolderIsKeptAfterALongWait()
        importPreviewIsKept()
        backupIsStillWrittenWhenAndroidClosedTheApp()
        backupWithAPasswordIsRefusedWhenAndroidClosedTheApp()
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

    private fun receiptIsReadEvenAfterALongWait() {
        val picture = folder.newFile("receipt.png").apply { writeBytes(Base64.decode(BLANK_PNG, Base64.DEFAULT)) }
        compose.onNodeWithText("+ Fuel").performClick()
        waitFor("Save fuel")
        launchPicker { compose.onNodeWithContentDescription("Read a receipt picture").performClick() }
            .comeBackWith(picture, away = LONG)
        waitFor("MotoLedger is locked")
        unlock()
        waitFor("Found on the receipt")
        compose.onNodeWithText("Use these").performClick()
        waitFor("MEGHNA FILLING STATION")
        compose.onNodeWithContentDescription("Back").performClick()
        waitFor("Discard")
        compose.onNodeWithText("Discard").performClick()
        waitFor("+ Fuel")
    }

    private fun editedTripKeepsItsExactRecording() {
        compose.onNodeWithText("Trips").performClick()
        waitFor("Office")
        compose.onNodeWithText("Office").performClick()
        compose.onNodeWithContentDescription("Edit trip").performClick()
        waitFor("Save trip")
        compose.onNodeWithText("Notes (optional)").performScrollTo().performTextInput("Rain")
        compose.onNodeWithText("Save trip").performClick()
        val trip = waitForRecord { container.db.tripDao().getById(TRIP)?.takeIf { it.notes == "Rain" } }
        assertEquals(12_345L, trip.distanceM)
        assertEquals(1_234_567L, trip.activeDurationMs)
        compose.onNodeWithContentDescription("Back").performClick()
    }

    private fun reminderFormSurvivesTheLock() {
        compose.onNodeWithText("More").performClick()
        waitFor(app.getString(R.string.more_reminders))
        compose.onNodeWithText(app.getString(R.string.more_reminders)).performClick()
        waitFor("Common services")
        compose.onNodeWithContentDescription("Add").performClick()
        waitFor("Save reminder")
        compose.onNodeWithText("Title").performTextInput("Chain lube")
        scenario.moveToState(Lifecycle.State.CREATED)
        scenario.moveToState(Lifecycle.State.RESUMED)
        waitFor("MotoLedger is locked")
        unlock()
        waitFor("Chain lube")
        compose.onNodeWithText("Save reminder").performClick()
        waitForRecord { container.db.reminderDao().getAll().firstOrNull { it.title == "Chain lube" } }
        waitFor("Common services")
        compose.onNodeWithContentDescription("Back").performClick()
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

    @Suppress("DEPRECATION") // Apps may no longer send it, but the test plays the system here.
    private fun leavingFromThePickerLocks() {
        val left = listOf(
            Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS).putExtra("reason", "homekey"),
            Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS).putExtra("reason", "recentapps"),
            Intent(Intent.ACTION_SCREEN_OFF),
        )
        left.forEach { leaving ->
            pickFileFor("Back up now", away = Duration.ofSeconds(5), whileAway = { app.sendBroadcast(leaving) })
            waitFor("MotoLedger is locked")
            unlock()
            waitFor("Backup saved. You'll need the password to restore it.")
        }
    }

    private fun dailyBackupFolderIsKeptAfterALongWait() {
        compose.onNodeWithText("Cancel").performClick()
        val chosen = pickFileFor("Choose folder", away = LONG)
        waitFor("MotoLedger is locked")
        unlock()
        waitFor("Daily backup is on.")
        assertEquals(Uri.fromFile(chosen).toString(), runBlocking { container.prefs.current() }.localAutoBackupTreeUri)
    }

    private fun importPreviewIsKept() {
        val export = folder.newFile("log.csv").apply { writeText("Date,Odometer (km),Litres,Total\n2026-01-05,1000,5,625\n") }
        compose.onNodeWithText(app.getString(R.string.import_tab)).performClick()
        waitFor(app.getString(R.string.import_choose_file))
        pickFileFor(app.getString(R.string.import_choose_file), away = LONG, file = export)
        waitFor("MotoLedger is locked")
        unlock()
        waitFor("log.csv")
        scenario.recreate()
        waitFor("log.csv")
        compose.onNodeWithText(app.getString(R.string.import_tab_backup)).performClick()
        waitFor("Back up now")
    }

    private fun backupIsStillWrittenWhenAndroidClosedTheApp() {
        closedByAndroid()
        waitFor("MotoLedger is locked")
        unlock()
        waitFor("Back up now")
        val file = pickFileFor("Back up now", away = Duration.ofSeconds(5), whileAway = ::closedByAndroid)
        waitFor("MotoLedger is locked")
        unlock()
        waitFor("Backup saved.")
        assertRestorable(file, password = null)
    }

    private fun backupWithAPasswordIsRefusedWhenAndroidClosedTheApp() {
        compose.onNodeWithText("Password (optional)").performTextInput("correct horse")
        val file = pickFileFor("Back up now", away = Duration.ofSeconds(5), whileAway = ::closedByAndroid)
        waitFor("MotoLedger is locked")
        unlock()
        waitFor("No backup was saved, because the app was closed meanwhile", substring = true)
        assertEquals(0L, file.length())
    }

    /**
     * What is left after Android ended the process: saved state, but no view models. The app then asks to unlock.
     * Android doesn't call onCleared() then, so the store is emptied without its own clear().
     */
    private fun closedByAndroid() {
        scenario.onActivity { ReflectionHelpers.getField<MutableMap<*, *>>(it.viewModelStore, "map").clear() }
        scenario.recreate()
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
    private fun pickFileFor(button: String, away: Duration, file: File = folder.newFile(), whileAway: () -> Unit = {}): File {
        launchPicker { compose.onNodeWithText(button).performClick() }.comeBackWith(file, away, whileAway)
        return file
    }

    private class OpenPicker(val requestCode: Int)

    private fun launchPicker(press: () -> Unit): OpenPicker {
        press()
        var requestCode = -1
        scenario.onActivity { requestCode = checkNotNull(shadowOf(it).nextStartedActivityForResult) { "no picker was opened" }.requestCode }
        return OpenPicker(requestCode)
    }

    private fun OpenPicker.comeBackWith(file: File, away: Duration, whileAway: () -> Unit = {}) {
        scenario.moveToState(Lifecycle.State.CREATED)
        ShadowSystemClock.advanceBy(away)
        whileAway()
        shadowOf(Looper.getMainLooper()).idle()
        scenario.moveToState(Lifecycle.State.STARTED)
        scenario.onActivity {
            ReflectionHelpers.callInstanceMethod<Any?>(
                it,
                "onActivityResult",
                ClassParameter.from(Int::class.javaPrimitiveType, requestCode),
                ClassParameter.from(Int::class.javaPrimitiveType, Activity.RESULT_OK),
                ClassParameter.from(Intent::class.java, Intent().setData(Uri.fromFile(file))),
            )
        }
        scenario.moveToState(Lifecycle.State.RESUMED)
    }

    private fun <T : Any> waitForRecord(find: suspend () -> T?): T {
        repeat(300) {
            shadowOf(Looper.getMainLooper()).idle()
            runBlocking { find() }?.let { return it }
            Thread.sleep(20)
        }
        throw AssertionError("the record was not saved")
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
        const val TRIP = "trip_office"
        const val RECEIPT_TEXT = "MEGHNA FILLING STATION\nQty 12.500 L\nRate 125.00\nTotal 1562.50"
        const val BLANK_PNG = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
        val LONG: Duration = Duration.ofMillis(AppLock.PICKER_LIMIT_MS + 1_000)
    }
}
