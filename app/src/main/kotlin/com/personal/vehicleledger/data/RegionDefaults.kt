package com.personal.vehicleledger.data

import com.pvl.domain.DistanceUnit
import com.pvl.domain.EconomyUnit
import com.pvl.domain.QuantityUnit
import java.time.ZoneId
import java.util.Currency
import java.util.Locale

/** What a new user most likely wants, judged from the phone's region. Everything stays editable. */
data class RegionDefaults(
    val currency: String,
    val distanceUnit: DistanceUnit,
    val volumeUnit: QuantityUnit,
    val volumeEconomyUnit: EconomyUnit,
    val timezone: String,
    val localeTag: String,
) {
    /** How fuel economy is usually quoted for a vehicle that uses [volume] and [distance]. */
    fun economyUnitFor(volume: QuantityUnit, distance: DistanceUnit): EconomyUnit = when {
        volume == QuantityUnit.US_GAL -> EconomyUnit.MPG_US
        volume == QuantityUnit.UK_GAL || distance == DistanceUnit.MI -> EconomyUnit.MPG_UK
        volumeEconomyUnit == EconomyUnit.L_PER_100KM -> EconomyUnit.L_PER_100KM
        else -> EconomyUnit.KM_PER_L
    }

    companion object {
        fun from(locale: Locale = Locale.getDefault(), zone: ZoneId = ZoneId.systemDefault()): RegionDefaults {
            val country = locale.country.uppercase(Locale.ROOT)
            return RegionDefaults(
                currency = currencyFor(country),
                distanceUnit = if (country in MILE_COUNTRIES) DistanceUnit.MI else DistanceUnit.KM,
                volumeUnit = if (country in US_GALLON_COUNTRIES) QuantityUnit.US_GAL else QuantityUnit.L,
                volumeEconomyUnit = when (country) {
                    in US_GALLON_COUNTRIES -> EconomyUnit.MPG_US
                    "GB" -> EconomyUnit.MPG_UK // sold in litres, quoted in miles per imperial gallon
                    in L_PER_100KM_COUNTRIES -> EconomyUnit.L_PER_100KM
                    else -> EconomyUnit.KM_PER_L
                },
                timezone = zone.id,
                localeTag = if (locale.language in SUPPORTED_LANGUAGES) locale.language else "en",
            )
        }

        private fun currencyFor(country: String): String =
            runCatching { Currency.getInstance(Locale("", country)) }.getOrNull()?.currencyCode ?: "USD"

        private val SUPPORTED_LANGUAGES = setOf("en", "bn")
        private val US_GALLON_COUNTRIES = setOf("US", "PR", "GU", "VI", "LR")
        private val MILE_COUNTRIES = US_GALLON_COUNTRIES + "GB"
        private val L_PER_100KM_COUNTRIES = setOf(
            "AT", "AU", "BE", "BG", "CA", "CH", "CN", "CY", "CZ", "DE", "EE", "ES", "FI", "FR", "GR", "HR", "HU",
            "IE", "IT", "LT", "LU", "LV", "NO", "NZ", "PL", "PT", "RO", "RS", "RU", "SE", "SI", "SK", "UA", "ZA",
        )
    }
}

/** Preferences for a fresh install or a reset, matched to the phone's region. */
fun regionalPreferences(region: RegionDefaults = RegionDefaults.from()): AppPreferences = AppPreferences(
    defaultCurrency = region.currency,
    defaultDistanceUnit = region.distanceUnit.name,
    defaultQuantityUnit = region.volumeUnit.name,
    defaultTimezone = region.timezone,
    localeTag = region.localeTag,
)
