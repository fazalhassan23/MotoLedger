package com.personal.vehicleledger.data

import com.personal.vehicleledger.data.db.TankEntity
import com.personal.vehicleledger.data.db.VehicleEntity
import com.pvl.domain.DistanceUnit
import com.pvl.domain.EconomyUnit
import com.pvl.domain.FuelFamily
import com.pvl.domain.QuantityUnit
import java.time.LocalDate

// Units and dates are stored as text. These read them, with a fallback for text this version doesn't know.

internal fun VehicleEntity.distanceUnitOrKm(): DistanceUnit =
    runCatching { DistanceUnit.valueOf(distanceUnit) }.getOrDefault(DistanceUnit.KM)

internal fun TankEntity?.displayQuantityUnit(): QuantityUnit =
    this?.let { runCatching { QuantityUnit.valueOf(it.displayUnit) }.getOrNull() } ?: QuantityUnit.L

internal fun TankEntity?.economyUnitOrKmPerL(): EconomyUnit =
    this?.let { runCatching { EconomyUnit.valueOf(it.economyUnit) }.getOrNull() } ?: EconomyUnit.KM_PER_L

internal fun TankEntity?.fuelFamilyOrPetrol(): FuelFamily =
    this?.let { runCatching { FuelFamily.valueOf(it.fuelFamily) }.getOrNull() } ?: FuelFamily.PETROL

internal fun String.toLocalDateOrNull(): LocalDate? = runCatching { LocalDate.parse(this) }.getOrNull()
