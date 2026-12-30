package com.pvl.domain

import java.time.LocalDate

enum class VehiclePresetType(val label: String) {
    MOTORCYCLE("Motorcycle"),
    CAR("Car"),
}

data class MaintenancePreset(
    val title: String,
    val repeatDistanceKm: Long?,
    val repeatMonths: Int?,
    val warningDays: Int = 7,
    val warningDistanceKm: Long = 300L,
    val note: String,
)

data class ScheduledDue(
    val dueDate: LocalDate?,
    val dueOdoM: Long?,
    val repeatMonths: Int?,
    val repeatDistanceM: Long?,
    val warningDays: Int,
    val warningDistanceM: Long,
)

/**
 * Curated routine maintenance presets for Motorcycle & Car ownership.
 * Computes dual-trigger due dates and canonical integer-metre odometer targets without coercing unknown odometers to zero.
 */
object MaintenancePresets {
    private val motorcyclePresets = listOf(
        MaintenancePreset("Engine Oil & Filter", repeatDistanceKm = 2_000L, repeatMonths = 3, warningDays = 7, warningDistanceKm = 250L, note = "Routine oil & filter replacement"),
        MaintenancePreset("Chain Clean & Lube", repeatDistanceKm = 500L, repeatMonths = 1, warningDays = 3, warningDistanceKm = 100L, note = "Clean, tension check & lubricate drive chain"),
        MaintenancePreset("Air Filter", repeatDistanceKm = 5_000L, repeatMonths = 6, warningDays = 10, warningDistanceKm = 500L, note = "Inspect or replace intake air filter"),
        MaintenancePreset("Brake Pads Check", repeatDistanceKm = 8_000L, repeatMonths = 6, warningDays = 10, warningDistanceKm = 500L, note = "Inspect front/rear pad thickness & fluid"),
        MaintenancePreset("Spark Plug", repeatDistanceKm = 10_000L, repeatMonths = 12, warningDays = 14, warningDistanceKm = 500L, note = "Inspect gap or replace spark plug"),
        MaintenancePreset("Annual Tax & Insurance", repeatDistanceKm = null, repeatMonths = 12, warningDays = 14, warningDistanceKm = 0L, note = "Annual registration, tax token & insurance renewal"),
    )

    private val carPresets = listOf(
        MaintenancePreset("Engine Oil & Filter", repeatDistanceKm = 8_000L, repeatMonths = 6, warningDays = 14, warningDistanceKm = 500L, note = "Synthetic oil & filter service"),
        MaintenancePreset("Tire Rotation", repeatDistanceKm = 10_000L, repeatMonths = 6, warningDays = 14, warningDistanceKm = 500L, note = "Rotate tires & check alignment/pressure"),
        MaintenancePreset("Air & Cabin Filter", repeatDistanceKm = 15_000L, repeatMonths = 12, warningDays = 14, warningDistanceKm = 1_000L, note = "Replace engine air & cabin AC filters"),
        MaintenancePreset("Brake Fluid & Pads", repeatDistanceKm = 20_000L, repeatMonths = 24, warningDays = 14, warningDistanceKm = 1_000L, note = "Inspect pads/rotors & flush brake fluid"),
        MaintenancePreset("Battery Check", repeatDistanceKm = null, repeatMonths = 12, warningDays = 14, warningDistanceKm = 0L, note = "Load-test 12V battery & clean terminals"),
        MaintenancePreset("Annual Tax & Insurance", repeatDistanceKm = null, repeatMonths = 12, warningDays = 14, warningDistanceKm = 0L, note = "Annual tax, fitness & insurance renewal"),
    )

    fun forType(type: VehiclePresetType): List<MaintenancePreset> = when (type) {
        VehiclePresetType.MOTORCYCLE -> motorcyclePresets
        VehiclePresetType.CAR -> carPresets
    }

    fun computeNextDue(preset: MaintenancePreset, today: LocalDate, currentOdoM: Long?): ScheduledDue {
        val dueDate = preset.repeatMonths?.let { today.plusMonths(it.toLong()) }
        val repeatDistanceM = preset.repeatDistanceKm?.times(1000L)
        val dueOdoM = if (currentOdoM != null && repeatDistanceM != null) currentOdoM + repeatDistanceM else null
        return ScheduledDue(
            dueDate = dueDate,
            dueOdoM = dueOdoM,
            repeatMonths = preset.repeatMonths,
            repeatDistanceM = repeatDistanceM,
            warningDays = preset.warningDays,
            warningDistanceM = preset.warningDistanceKm * 1000L,
        )
    }
}
