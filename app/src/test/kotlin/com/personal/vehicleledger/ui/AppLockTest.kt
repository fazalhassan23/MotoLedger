package com.personal.vehicleledger.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockTest {
    private var now = 1_000L
    private val lock = AppLock { now }.apply { unlock() }

    @Test
    fun startsLocked() = assertFalse(AppLock { now }.unlocked)

    @Test
    fun leavingTheAppLocksIt() {
        lock.onStop(turningPhone = false)
        assertFalse(lock.unlocked)
    }

    @Test
    fun turningThePhoneDoesNotLock() {
        lock.onStop(turningPhone = true)
        assertTrue(lock.unlocked)
    }

    @Test
    fun aPickerTheAppOpenedDoesNotLockIt() {
        lock.onPickerOpened()
        lock.onStop(turningPhone = false)
        now += AppLock.PICKER_LIMIT_MS
        lock.onReturn()
        assertTrue(lock.unlocked)
    }

    @Test
    fun aPickerLeftOpenTooLongLocks() {
        lock.onPickerOpened()
        lock.onStop(turningPhone = false)
        now += AppLock.PICKER_LIMIT_MS + 1
        lock.onReturn()
        assertFalse(lock.unlocked)
    }

    @Test
    fun leavingAfterThePickerClosedLocksAgain() {
        lock.onPickerOpened()
        lock.onReturn()
        lock.onStop(turningPhone = false)
        assertFalse(lock.unlocked)
    }

    @Test
    fun leavingFromInsideAPickerLocks() {
        lock.onPickerOpened()
        lock.onStop(turningPhone = false)
        lock.onLeftWhilePicking()
        lock.onReturn()
        assertFalse(lock.unlocked)
    }

    @Test
    fun screenOffWithoutAPickerIsLeftToOnStop() {
        lock.onLeftWhilePicking()
        assertTrue(lock.unlocked)
    }
}
