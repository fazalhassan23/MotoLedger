package com.personal.vehicleledger.ui.more

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.components.ChipPicker
import com.personal.vehicleledger.ui.components.LedgerTopBar
import com.personal.vehicleledger.ui.components.NumberField
import com.personal.vehicleledger.ui.components.PremiumCard
import com.personal.vehicleledger.ui.components.TopBarVehicleSwitcher
import com.personal.vehicleledger.ui.components.formatDistance
import com.personal.vehicleledger.ui.components.formatMoney
import com.personal.vehicleledger.ui.components.formatNumber
import com.personal.vehicleledger.ui.logs.fuelUnitPricePrefill
import com.personal.vehicleledger.ui.theme.LedgerTheme
import com.pvl.domain.ConsumptionEngine
import com.pvl.domain.ConsumptionSegment
import com.pvl.domain.DistanceUnit
import com.pvl.domain.DomainResult
import com.pvl.domain.EconomyUnit
import com.pvl.domain.QuantityUnit
import com.pvl.domain.SegmentQuality
import com.pvl.domain.TripCalculator
import com.pvl.domain.describe
import com.pvl.domain.plain
import com.pvl.domain.toDecimalOrNull
import java.math.BigDecimal
import java.math.RoundingMode

private enum class CalculatorMode(val label: String) {
    TRIP("Trip cost"),
    RANGE("How far can I go?"),
    ECONOMY("Fuel economy"),
}

/** The units and typical values of the active vehicle. Fields start blank where nothing is known. */
private data class CalculatorDefaults(
    val distanceUnit: DistanceUnit,
    val quantityUnit: QuantityUnit,
    val economyUnit: EconomyUnit,
    val currency: String,
    val economy: String,
    val price: String,
    val reserve: String,
)

private fun MainUiState.calculatorDefaults(): CalculatorDefaults {
    val tank = tanks.firstOrNull()
    val quantityUnit = tank?.let { runCatching { QuantityUnit.valueOf(it.displayUnit) }.getOrNull() } ?: QuantityUnit.L
    val economyUnit = tank?.let { runCatching { EconomyUnit.valueOf(it.economyUnit) }.getOrNull() } ?: EconomyUnit.KM_PER_L
    val measured = segments.filter { it.tankId == tank?.id && it.quality == SegmentQuality.MEASURED.name }.map {
        ConsumptionSegment(it.startFuelId, it.endFuelId, 0, it.distanceM, it.distanceM, it.consumedDecimal?.toDecimalOrNull(), SegmentQuality.MEASURED)
    }
    return CalculatorDefaults(
        distanceUnit = runCatching { DistanceUnit.valueOf(activeVehicle?.distanceUnit ?: prefs.defaultDistanceUnit) }.getOrDefault(DistanceUnit.KM),
        quantityUnit = quantityUnit,
        economyUnit = economyUnit,
        currency = activeVehicle?.currency ?: prefs.defaultCurrency,
        economy = ConsumptionEngine.weightedEconomy(measured, economyUnit, includeEstimated = false)
            ?.setScale(2, RoundingMode.HALF_EVEN)?.stripTrailingZeros()?.plain().orEmpty(),
        price = fuelUnitPricePrefill(null, fuels, tank?.id.orEmpty(), quantityUnit),
        reserve = tank?.reserveDecimal.orEmpty(),
    )
}

private fun DistanceUnit.toKm(value: BigDecimal): BigDecimal = value.multiply(metres).movePointLeft(3)

@Composable
fun CalculatorScreen(state: MainUiState, onSelectVehicle: (String) -> Unit = {}, onBack: () -> Unit) {
    val vehicleId = state.activeVehicle?.id
    val defaults = remember(vehicleId, state.tanks, state.segments, state.fuels) { state.calculatorDefaults() }
    var mode by rememberSaveable { mutableStateOf(CalculatorMode.TRIP) }
    var distance by rememberSaveable(vehicleId) { mutableStateOf("") }
    var economy by rememberSaveable(vehicleId, defaults.economy) { mutableStateOf(defaults.economy) }
    var price by rememberSaveable(vehicleId, defaults.price) { mutableStateOf(defaults.price) }
    var used by rememberSaveable(vehicleId) { mutableStateOf("") }
    var level by rememberSaveable(vehicleId) { mutableStateOf("") }
    var reserve by rememberSaveable(vehicleId, defaults.reserve) { mutableStateOf(defaults.reserve) }

    val distanceUnit = defaults.distanceUnit
    val unit = defaults.quantityUnit
    val economyUnit = defaults.economyUnit
    val typedDistance = distance.toDecimalOrNull()
    val typedEconomy = economy.toDecimalOrNull()

    Scaffold(
        topBar = {
            LedgerTopBar(
                title = "Fuel calculator",
                onBack = onBack,
                actions = { TopBarVehicleSwitcher(state.vehicles, state.activeVehicle, onSelectVehicle) },
            )
        }
    ) { pad ->
        Column(
            modifier = Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ChipPicker("Work out", CalculatorMode.entries, mode, CalculatorMode::label, { mode = it })
            if (mode != CalculatorMode.RANGE) {
                CalculatorField(distance, { distance = it }, "Distance (${distanceUnit.label})")
            }
            if (mode != CalculatorMode.ECONOMY) {
                CalculatorField(
                    economy, { economy = it }, "Fuel economy (${economyUnit.label})",
                    hint = if (economy.isNotBlank() && economy == defaults.economy) "Your average so far" else null,
                )
            }
            when (mode) {
                CalculatorMode.TRIP -> {
                    CalculatorField(
                        price, { price = it }, "Fuel price (${defaults.currency}/${unit.label})",
                        hint = if (price.isNotBlank() && price == defaults.price) "From your last fill-up" else null,
                    )
                    if (typedDistance != null && typedEconomy != null) {
                        val canonicalPrice = price.toDecimalOrNull()?.let(unit::pricePerCanonical)
                        CalculatorResult(TripCalculator.required(distanceUnit.toKm(typedDistance), typedEconomy, economyUnit, canonicalPrice)) {
                            listOfNotNull(
                                "Fuel needed: ${formatNumber(unit.fromCanonical(it.quantity))} ${unit.label}",
                                it.cost?.let { cost -> "Cost: ${formatMoney(cost, defaults.currency)}" },
                            )
                        }
                    }
                }
                CalculatorMode.RANGE -> {
                    CalculatorField(level, { level = it }, "Fuel in the tank now (${unit.label})")
                    CalculatorField(reserve, { reserve = it }, "Keep in reserve (${unit.label}, optional)")
                    val typedLevel = level.toDecimalOrNull()
                    if (typedLevel != null && typedEconomy != null) {
                        val keep = reserve.toDecimalOrNull()?.let(unit::canonical)
                        CalculatorResult(TripCalculator.rangeKm(unit.canonical(typedLevel), keep, typedEconomy, economyUnit)) {
                            listOf("About ${formatDistance(it.movePointRight(3).toLong(), distanceUnit)}")
                        }
                    }
                }
                CalculatorMode.ECONOMY -> {
                    CalculatorField(used, { used = it }, "Fuel used (${unit.label})")
                    val typedUsed = used.toDecimalOrNull()
                    if (typedDistance != null && typedUsed != null) {
                        CalculatorResult(TripCalculator.efficiency(distanceUnit.toKm(typedDistance), unit.canonical(typedUsed), economyUnit)) {
                            listOf("${formatNumber(it)} ${economyUnit.label}")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalculatorField(value: String, onValueChange: (String) -> Unit, label: String, hint: String? = null) {
    // Only a number the app filled in has a hint, saying where it is from.
    NumberField(value = value, onValueChange = onValueChange, label = label, hint = hint, isSuggestion = hint != null, modifier = Modifier.fillMaxWidth())
}

/** The first line is the answer, any further lines are supporting detail. */
@Composable
private fun <T> CalculatorResult(result: DomainResult<T>, lines: (T) -> List<String>) {
    when (result) {
        is DomainResult.Ok -> PremiumCard(containerColor = LedgerTheme.colors.economy.container) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                lines(result.value).forEachIndexed { index, line ->
                    Text(
                        line,
                        style = if (index == 0) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                        fontWeight = if (index == 0) FontWeight.Bold else null,
                    )
                }
            }
        }
        is DomainResult.Err -> Text(result.error.describe(), color = MaterialTheme.colorScheme.error)
    }
}
