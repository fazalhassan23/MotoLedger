package com.pvl.domain

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/** Shared decimal context. All ledger arithmetic is BigDecimal; doubles are only used for geo maths. */
val MC: MathContext = MathContext.DECIMAL128

private val INTL_GROUPED_REGEX = Regex("^\\d{1,3}(,\\d{3})+$")

private val SOUTH_ASIAN_GROUPED_REGEX = Regex("^\\d{1,2}(,\\d{2})*,\\d{3}$")

private val PLAIN_DECIMAL_REGEX = Regex("^(\\d+(\\.\\d+)?|\\.\\d+)$")

/**
 * Shared user-input decimal parser:
 * - Converts Bengali digits (০-৯) to ASCII 0-9.
 * - Accepts clear thousands separators (1,250 and 1,25,000).
 * - Rejects ambiguous comma formats (e.g. 12,5) as null so callers report a field error.
 */
fun String.toDecimalOrNull(): BigDecimal? {
    val trimmed = this.trim()
    if (trimmed.isEmpty()) return null
    val normalized = buildString(trimmed.length) {
        for (ch in trimmed) {
            when (ch) {
                in '\u09E6'..'\u09EF' -> append(('0'.code + (ch.code - '\u09E6'.code)).toChar())
                else -> append(ch)
            }
        }
    }
    val sign = if (normalized.startsWith("-") || normalized.startsWith("+")) normalized.substring(0, 1) else ""
    val body = if (sign.isNotEmpty()) normalized.substring(1) else normalized
    if (body.isEmpty()) return null
    val cleaned = if (',' in body) {
        val dotParts = body.split('.')
        if (dotParts.size > 2) return null
        val intPart = dotParts[0]
        val fracPart = dotParts.getOrNull(1)
        if (fracPart != null && (fracPart.isEmpty() || !fracPart.all { it.isDigit() })) return null
        if (!INTL_GROUPED_REGEX.matches(intPart) && !SOUTH_ASIAN_GROUPED_REGEX.matches(intPart)) return null
        val plainInt = intPart.replace(",", "")
        if (fracPart != null) "$sign$plainInt.$fracPart" else "$sign$plainInt"
    } else {
        if (!PLAIN_DECIMAL_REGEX.matches(body)) return null
        "$sign$body"
    }
    return try {
        BigDecimal(cleaned)
    } catch (_: NumberFormatException) {
        null
    }
}

fun BigDecimal.isPositive() = signum() > 0

fun BigDecimal.plain(): String = stripTrailingZeros().toPlainString().let { if (it == "-0") "0" else it }

enum class DistanceUnit(val metres: BigDecimal, val label: String) {
    KM(BigDecimal(1000), "km"),
    MI(BigDecimal("1609.344"), "mi");

    /** Rounds once, HALF_EVEN, to whole metres (canonical storage). */
    fun toMetres(value: BigDecimal): Long = value.multiply(metres, MC).setScale(0, RoundingMode.HALF_EVEN).longValueExact()
    fun fromMetres(m: Long): BigDecimal = BigDecimal(m).divide(metres, MC)
}

enum class Dimension(val canonical: QuantityUnit?) { VOLUME(null), MASS(null), GAS_VOLUME(null), ENERGY(null) }

enum class QuantityUnit(val dimension: Dimension, val toCanonical: BigDecimal, val label: String, val canonicalCode: String) {
    L(Dimension.VOLUME, BigDecimal.ONE, "L", "L"),
    US_GAL(Dimension.VOLUME, BigDecimal("3.785411784"), "US gal", "L"),
    UK_GAL(Dimension.VOLUME, BigDecimal("4.54609"), "UK gal", "L"),
    KG(Dimension.MASS, BigDecimal.ONE, "kg", "KG"),
    M3(Dimension.GAS_VOLUME, BigDecimal.ONE, "m³", "M3"),
    KWH(Dimension.ENERGY, BigDecimal.ONE, "kWh", "KWH");

    fun canonical(value: BigDecimal): BigDecimal = value.multiply(toCanonical, MC)
    fun fromCanonical(value: BigDecimal): BigDecimal = value.divide(toCanonical, MC)

    /** Price per this unit -> price per canonical unit (inverse of quantity conversion). */
    fun pricePerCanonical(price: BigDecimal): BigDecimal = price.divide(toCanonical, MC)
    fun priceFromCanonical(pricePerCanonical: BigDecimal): BigDecimal = pricePerCanonical.multiply(toCanonical, MC)

    companion object {
        fun forDimension(d: Dimension) = entries.filter { it.dimension == d }

        /** The unit a fuel is sold in: [volume] for liquids, and the usual one for gas and electricity. */
        fun defaultFor(d: Dimension, volume: QuantityUnit = L) = when (d) {
            Dimension.VOLUME -> volume
            Dimension.MASS -> KG
            Dimension.GAS_VOLUME -> M3
            Dimension.ENERGY -> KWH
        }
    }
}

/** Converts between quantity units; refuses cross-dimension conversion (kg <-> m³, L <-> kWh). */
fun convertQuantity(value: BigDecimal, from: QuantityUnit, to: QuantityUnit): DomainResult<BigDecimal> =
    if (from.dimension != to.dimension) DomainResult.Err(DomainError.Validation("unit", "INCOMPATIBLE_DIMENSION"))
    else DomainResult.Ok(to.fromCanonical(from.canonical(value)))

enum class EconomyUnit(val dimension: Dimension, val direct: Boolean, val label: String) {
    L_PER_100KM(Dimension.VOLUME, true, "L/100 km"),
    KM_PER_L(Dimension.VOLUME, false, "km/L"),
    MPG_US(Dimension.VOLUME, false, "mpg (US)"),
    MPG_UK(Dimension.VOLUME, false, "mpg (UK)"),
    KG_PER_100KM(Dimension.MASS, true, "kg/100 km"),
    KM_PER_KG(Dimension.MASS, false, "km/kg"),
    M3_PER_100KM(Dimension.GAS_VOLUME, true, "m³/100 km"),
    KM_PER_M3(Dimension.GAS_VOLUME, false, "km/m³"),
    KWH_PER_100KM(Dimension.ENERGY, true, "kWh/100 km"),
    KM_PER_KWH(Dimension.ENERGY, false, "km/kWh");

    /** Direct units (quantity per distance): lower is better. */
    val lowerIsBetter: Boolean get() = direct

    companion object {
        fun forDimension(d: Dimension) = entries.filter { it.dimension == d }
        fun defaultFor(d: Dimension) = when (d) {
            Dimension.VOLUME -> KM_PER_L
            Dimension.MASS -> KM_PER_KG
            Dimension.GAS_VOLUME -> KM_PER_M3
            Dimension.ENERGY -> KWH_PER_100KM
        }
    }
}

object Economy {
    private val KM = BigDecimal(1000)
    private val HUNDRED = BigDecimal(100)
    private val MILE_KM = BigDecimal("1.609344")
    private val US_GAL = BigDecimal("3.785411784")
    private val UK_GAL = BigDecimal("4.54609")

    /**
     * ALG-01. [quantityCanonical] is in the canonical unit of [unit]'s dimension.
     * Returns null for zero/negative denominators instead of infinity.
     */
    fun compute(distanceM: Long, quantityCanonical: BigDecimal, unit: EconomyUnit): BigDecimal? {
        if (distanceM <= 0 || quantityCanonical.signum() <= 0) return null
        val km = BigDecimal(distanceM).divide(KM, MC)
        return when (unit) {
            EconomyUnit.L_PER_100KM, EconomyUnit.KG_PER_100KM, EconomyUnit.M3_PER_100KM, EconomyUnit.KWH_PER_100KM ->
                HUNDRED.multiply(quantityCanonical, MC).divide(km, MC)
            EconomyUnit.KM_PER_L, EconomyUnit.KM_PER_KG, EconomyUnit.KM_PER_M3, EconomyUnit.KM_PER_KWH ->
                km.divide(quantityCanonical, MC)
            EconomyUnit.MPG_US -> km.divide(MILE_KM, MC).divide(quantityCanonical.divide(US_GAL, MC), MC)
            EconomyUnit.MPG_UK -> km.divide(MILE_KM, MC).divide(quantityCanonical.divide(UK_GAL, MC), MC)
        }
    }

    /** Canonical quantity consumed per km (L/km etc.) from an economy value. Used by calculators. */
    fun quantityPerKm(value: BigDecimal, unit: EconomyUnit): BigDecimal? {
        if (value.signum() <= 0) return null
        return when (unit) {
            EconomyUnit.L_PER_100KM, EconomyUnit.KG_PER_100KM, EconomyUnit.M3_PER_100KM, EconomyUnit.KWH_PER_100KM ->
                value.divide(HUNDRED, MC)
            EconomyUnit.KM_PER_L, EconomyUnit.KM_PER_KG, EconomyUnit.KM_PER_M3, EconomyUnit.KM_PER_KWH ->
                BigDecimal.ONE.divide(value, MC)
            EconomyUnit.MPG_US -> US_GAL.divide(value.multiply(MILE_KM, MC), MC)
            EconomyUnit.MPG_UK -> UK_GAL.divide(value.multiply(MILE_KM, MC), MC)
        }
    }

    /** Whether [newer] is an improvement over [older] for this unit (respects reciprocal direction). */
    fun improved(older: BigDecimal, newer: BigDecimal, unit: EconomyUnit): Boolean =
        if (unit.lowerIsBetter) newer < older else newer > older
}

enum class FuelFamily(val dimension: Dimension, val label: String) {
    PETROL(Dimension.VOLUME, "Petrol"),
    OCTANE(Dimension.VOLUME, "Octane"),
    DIESEL(Dimension.VOLUME, "Diesel"),
    ETHANOL(Dimension.VOLUME, "Ethanol / E85"),
    LPG(Dimension.VOLUME, "LPG"),
    CNG(Dimension.GAS_VOLUME, "CNG"),
    CNG_KG(Dimension.MASS, "CNG (kg)"),
    LNG(Dimension.MASS, "LNG"),
    ELECTRIC(Dimension.ENERGY, "Electric"),
    HYDROGEN(Dimension.MASS, "Hydrogen"),
    CUSTOM(Dimension.VOLUME, "Custom");
}
