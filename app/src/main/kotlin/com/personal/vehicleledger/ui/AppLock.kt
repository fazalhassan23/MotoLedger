package com.personal.vehicleledger.ui

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Decides when app lock asks again. Leaving the app locks it, with two exceptions: turning the phone,
 * and a file, photo or folder picker the app itself opened. The app stays unlocked for [PICKER_LIMIT_MS]
 * while it shows, unless the person leaves it with Home or Recents or the screen goes off.
 *
 * Kept in the view model, so it outlives the activity but not the process: a restarted app is locked.
 */
class AppLock(private val elapsedMs: () -> Long = SystemClock::elapsedRealtime) {
    /** Only means something while app lock is on in Settings. */
    var unlocked by mutableStateOf(false)
        private set

    private var pickerOpenedAt: Long? = null

    fun unlock() {
        unlocked = true
    }

    fun onPickerOpened() {
        pickerOpenedAt = elapsedMs()
    }

    fun onStop(turningPhone: Boolean) {
        if (!turningPhone && pickerOpenedAt == null) unlocked = false
    }

    /** Home, Recents or screen off while a picker was showing: the person left, so the picker no longer counts. */
    fun onLeftWhilePicking() {
        if (pickerOpenedAt != null) unlocked = false
    }

    /** Back in the app, or a picker that never covered it has closed. */
    fun onReturn() {
        val openedAt = pickerOpenedAt ?: return
        pickerOpenedAt = null
        if (elapsedMs() - openedAt > PICKER_LIMIT_MS) unlocked = false
    }

    companion object {
        const val PICKER_LIMIT_MS = 2 * 60_000L
    }
}
