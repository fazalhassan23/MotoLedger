package com.personal.vehicleledger.data

import com.pvl.domain.DistanceUnit
import com.pvl.domain.EconomyUnit
import com.pvl.domain.QuantityUnit
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.util.Locale

class RegionDefaultsTest {
    private fun defaults(tag: String, zone: String = "UTC") = RegionDefaults.from(Locale.forLanguageTag(tag), ZoneId.of(zone))

    @Test
    fun bangladeshKeepsTheOriginalDefaults() {
        assertEquals(
            RegionDefaults("BDT", DistanceUnit.KM, QuantityUnit.L, EconomyUnit.KM_PER_L, "Asia/Dhaka", "bn"),
            defaults("bn-BD", "Asia/Dhaka"),
        )
    }

    @Test
    fun unitedStatesUsesMilesAndGallons() {
        assertEquals(
            RegionDefaults("USD", DistanceUnit.MI, QuantityUnit.US_GAL, EconomyUnit.MPG_US, "America/New_York", "en"),
            defaults("en-US", "America/New_York"),
        )
    }

    @Test
    fun britainBuysLitresButReadsMilesPerGallon() {
        val britain = defaults("en-GB")
        assertEquals("GBP", britain.currency)
        assertEquals(DistanceUnit.MI, britain.distanceUnit)
        assertEquals(QuantityUnit.L, britain.volumeUnit)
        assertEquals(EconomyUnit.MPG_UK, britain.volumeEconomyUnit)
    }

    @Test
    fun unsupportedLanguageAndUnknownRegionFallBackSafely() {
        assertEquals("en", defaults("de-DE").localeTag)
        assertEquals(EconomyUnit.L_PER_100KM, defaults("de-DE").volumeEconomyUnit)
        assertEquals("USD", defaults("en").currency)
        assertEquals(DistanceUnit.KM, defaults("en").distanceUnit)
    }

    @Test
    fun economyUnitFollowsTheUnitsActuallyChosen() {
        val germany = defaults("de-DE")
        assertEquals(EconomyUnit.L_PER_100KM, germany.economyUnitFor(QuantityUnit.L, DistanceUnit.KM))
        assertEquals(EconomyUnit.MPG_US, germany.economyUnitFor(QuantityUnit.US_GAL, DistanceUnit.MI))
        assertEquals(EconomyUnit.KM_PER_L, defaults("en-US").economyUnitFor(QuantityUnit.L, DistanceUnit.KM))
    }
}
