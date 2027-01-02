package com.pvl.domain.importer

import com.pvl.domain.Dimension
import com.pvl.domain.DistanceUnit
import com.pvl.domain.FillKind
import com.pvl.domain.FuelFamily
import com.pvl.domain.MC
import com.pvl.domain.QuantityUnit
import com.pvl.domain.fuelio.DateOrder
import com.pvl.domain.fuelio.FuelioFile
import com.pvl.domain.fuelio.MappingOptions
import com.pvl.domain.fuelio.RowOutcome
import com.pvl.domain.fuelio.RowStatus
import com.pvl.domain.fuelio.SourceTotals
import com.pvl.domain.fuelio.SourceValues
import com.pvl.domain.fuelio.StagedCategory
import com.pvl.domain.fuelio.StagedCost
import com.pvl.domain.fuelio.StagedFuel
import com.pvl.domain.fuelio.StagedTank
import com.pvl.domain.fuelio.StagedTrip
import com.pvl.domain.fuelio.StagedVehicle
import com.pvl.domain.fuelio.TimePrecision
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime

typealias Moment = Pair<LocalDateTime, TimePrecision>

/** Options, open questions and notices shared by every vehicle in one export. */
class ImportContext(val options: MappingOptions) {
    val questions = linkedSetOf<ImportQuestion>()
    val notices = linkedSetOf<ImportNotice>()
    var currency: String? = null

    fun askDistanceUnit(): DistanceUnit {
        questions += ImportQuestion.DISTANCE_UNIT
        return options.distanceUnitOverride ?: DistanceUnit.KM
    }

    fun askVolumeUnit(): QuantityUnit {
        questions += ImportQuestion.VOLUME_UNIT
        return options.quantityUnitOverride ?: QuantityUnit.L
    }

    fun dateOrder(cells: Sequence<String?>, documented: DateOrder? = null): DateOrder {
        val guess = ImportValues.detectDateOrder(cells)
        if (guess.certain) return guess.order
        if (documented != null) return documented
        questions += ImportQuestion.DATE_ORDER
        return options.dateOrder ?: guess.order
    }
}

data class FuelDraft(
    val at: Moment?,
    val odometer: BigDecimal?,
    val odometerUnit: DistanceUnit,
    val quantity: BigDecimal?,
    val unit: QuantityUnit,
    val family: FuelFamily,
    val paid: BigDecimal? = null,
    val unitPrice: BigDecimal? = null,
    val fill: FillKind = FillKind.FULL,
    val missed: Boolean = false,
    val latitude: BigDecimal? = null,
    val longitude: BigDecimal? = null,
    val station: String? = null,
    val city: String? = null,
    val notes: String? = null,
    val id: String? = null,
)

data class CostDraft(
    val at: Moment?,
    val odometer: BigDecimal?,
    val odometerUnit: DistanceUnit,
    val title: String,
    val category: String,
    val amount: BigDecimal?,
    val income: Boolean = false,
    val notes: String? = null,
    val id: String? = null,
)

data class TripDraft(
    val start: Moment?,
    val end: Moment?,
    val startOdometer: BigDecimal?,
    val endOdometer: BigDecimal?,
    val distance: BigDecimal?,
    val unit: DistanceUnit,
    val title: String?,
    val from: String? = null,
    val to: String? = null,
    val notes: String? = null,
    val id: String? = null,
)

/**
 * Collects the records of one vehicle. Every source row ends in one outcome per record it holds, so
 * nothing is dropped without a reason the owner can read.
 */
class VehicleStaging(private val context: ImportContext, val name: String?, private val suggestedName: String) {
    var make: String? = null
    var model: String? = null
    var year: Int? = null
    var vin: String? = null
    var plate: String? = null
    var insurance: String? = null
    var description: String? = null
    var kindHint: String? = null
    var active = true
    var tankCapacity: BigDecimal? = null
    var distanceUnit: DistanceUnit? = null
    var volumeUnit: QuantityUnit? = null
    private var purchasePrice: BigDecimal? = null
    private var purchaseDate: LocalDate? = null
    private var salePrice: BigDecimal? = null

    private class Pending(val section: String, val row: Map<String, String>, val no: Int, val status: RowStatus, val reason: String?, val kind: String?, val key: String?, val warnings: List<String>)

    private val outcomes = mutableListOf<Pending>()
    private val fuels = mutableListOf<StagedFuel>()
    private val costs = mutableListOf<StagedCost>()
    private val trips = mutableListOf<StagedTrip>()
    private val categories = linkedMapOf<String, StagedCategory>()
    private val keys = HashSet<String>()

    /** Unnamed vehicles all share this key: the importer scopes it to the vehicle the owner picks. */
    private val vehicleKey = name?.let { "vehicle:name:$it" } ?: "unnamed"

    private fun outcome(t: SourceTable, r: SourceTable.Row, status: RowStatus, reason: String?, kind: String?, key: String?, warnings: List<String> = emptyList(), section: String = t.name) {
        outcomes += Pending(section, t.raw(r), r.recordNo, status, reason, kind, key, warnings)
    }

    fun archive(t: SourceTable, r: SourceTable.Row, reason: String) = outcome(t, r, RowStatus.ARCHIVED, reason, null, null)
    fun invalid(t: SourceTable, r: SourceTable.Row, reason: String, kind: String) = outcome(t, r, RowStatus.INVALID, reason, kind, null)

    /** Puts a purchase or sale on the vehicle itself; as a running cost it would swamp every report. */
    fun ownership(t: SourceTable, r: SourceTable.Row, price: BigDecimal?, at: Moment?, sale: Boolean) {
        if (price != null && price.signum() > 0) {
            if (sale) salePrice = price else { purchasePrice = price; purchaseDate = at?.first?.toLocalDate() }
            context.notices += ImportNotice.PURCHASE_PRICE_FOUND
        }
        archive(t, r, if (sale) "SALE_PRICE_ON_VEHICLE" else "PURCHASE_PRICE_ON_VEHICLE")
    }

    /** [section] tells apart several fuels written on one source row. */
    fun fuel(t: SourceTable, r: SourceTable.Row, d: FuelDraft, section: String = t.name) {
        val odometer = d.odometer?.takeIf { it.signum() != 0 } // these apps write 0 for "not entered"
        val quantity = d.quantity?.takeIf { it.signum() != 0 }
        val errors = listOfNotNull(
            "date:MISSING_OR_UNREADABLE".takeIf { d.at == null },
            "odo:MISSING".takeIf { odometer == null },
            "odo:NEGATIVE".takeIf { odometer != null && odometer.signum() < 0 },
            "fuel:MISSING".takeIf { quantity == null },
            "fuel:NEGATIVE".takeIf { quantity != null && quantity.signum() < 0 },
        )
        if (errors.isNotEmpty() || d.at == null || odometer == null || quantity == null) {
            outcome(t, r, RowStatus.INVALID, errors.joinToString(";"), "FUEL", null, section = section)
            return
        }
        val givenPaid = d.paid?.takeIf { it.signum() > 0 }
        val givenPrice = d.unitPrice?.takeIf { it.signum() > 0 }
        val paid = givenPaid ?: givenPrice?.multiply(quantity, MC)?.setScale(2, RoundingMode.HALF_EVEN)
        val unitPrice = givenPrice ?: givenPaid?.divide(quantity, MC)?.setScale(4, RoundingMode.HALF_EVEN)
        val warnings = mutableListOf<String>()
        val mismatch = givenPaid != null && givenPrice != null &&
            quantity.multiply(givenPrice, MC).subtract(givenPaid).abs() > BigDecimal("0.01").add(givenPrice.multiply(BigDecimal("0.005"), MC))
        if (mismatch) warnings += "PRICE_TOTAL_MISMATCH"
        val place = position(d.latitude, d.longitude)
        val hash = SourceValues.sha256(
            listOf(d.at.first, odometer.stripTrailingZeros().toPlainString(), quantity.stripTrailingZeros().toPlainString(), paid?.stripTrailingZeros()?.toPlainString(),
                d.fill, d.missed, d.family, d.station, d.notes).joinToString("|")
        )
        val key = "fuel:$vehicleKey:" + (d.id?.let { "id:$it:$section" } ?: "fp:$hash")
        if (!keys.add(key)) {
            outcome(t, r, RowStatus.CONFLICT, "DUPLICATE_ROW_IN_FILE", "FUEL", key, section = section)
            return
        }
        fuels += StagedFuel(
            sourceKey = key, uniqueId = d.id, recordNo = r.recordNo, localDateTime = d.at.first, precision = d.at.second,
            odoRaw = odometer, odoUnit = d.odometerUnit, quantity = quantity, quantityUnit = d.unit, fillKind = d.fill, fullCodeRaw = null,
            paid = paid, unitPrice = unitPrice, priceConflict = mismatch, missed = d.missed, tankSlot = 1, fuelFamily = d.family, fuelCodeRaw = null,
            latitude = place?.first, longitude = place?.second, city = d.city, notes = d.notes, stationRef = null, excludedM = 0L,
            rawConsumption = null, weatherRaw = null, tankCalcRaw = null, contentHash = hash, stationName = d.station,
        )
        outcome(t, r, RowStatus.READY, null, "FUEL", key, warnings, section)
    }

    fun cost(t: SourceTable, r: SourceTable.Row, d: CostDraft) {
        if (d.at == null) { invalid(t, r, "date:MISSING_OR_UNREADABLE", "COST"); return }
        val income = d.income != ((d.amount?.signum() ?: 0) < 0) // a negative expense is money received, and the reverse
        val amount = d.amount?.abs()
        val category = categories.getOrPut(ImportValues.fold(d.category)) {
            StagedCategory("costcat:${ImportValues.fold(d.category)}", d.category, d.category, null, null)
        }
        val hash = SourceValues.sha256(
            listOf(d.at.first, d.title, amount?.stripTrailingZeros()?.toPlainString(), income, d.odometer?.stripTrailingZeros()?.toPlainString(), d.notes).joinToString("|")
        )
        // Equal costs on one day are normal (two tolls), so repeats get their own key instead of being merged.
        val base = "cost:$vehicleKey:" + (d.id?.let { "id:${t.name}:$it" } ?: "fp:$hash")
        val key = generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base#$it" }.first(keys::add)
        costs += StagedCost(
            sourceKey = key, uniqueId = d.id, recordNo = r.recordNo, title = d.title, localDateTime = d.at.first, precision = d.at.second,
            odoRaw = d.odometer?.takeIf { it.signum() > 0 }, categorySourceId = category.sourceId, notes = d.notes, amount = amount, isIncome = income,
            isTemplate = false, repeatMonths = null, repeatOdoRaw = null, remindOdoRaw = null, remindDate = null, contentHash = hash, odoUnit = d.odometerUnit,
        )
        outcome(t, r, RowStatus.READY, null, "COST", key, if (amount == null) listOf("AMOUNT_UNKNOWN") else emptyList())
    }

    fun trip(t: SourceTable, r: SourceTable.Row, d: TripDraft) {
        if (d.start == null) { invalid(t, r, "startdate:MISSING_OR_UNREADABLE", "TRIP"); return }
        val from = d.startOdometer?.takeIf { it.signum() > 0 }
        val to = d.endOdometer?.takeIf { it.signum() > 0 }
        val distance = d.distance?.takeIf { it.signum() > 0 } ?: if (from != null && to != null && to > from) to.subtract(from) else null
        val end = d.end?.takeIf { it.first >= d.start.first }
        val timed = d.start.second != TimePrecision.DATE && end != null && end.second != TimePrecision.DATE
        val hash = SourceValues.sha256(listOf(d.start.first, end?.first, distance, d.title, d.from, d.to, d.notes).joinToString("|"))
        val key = "trip:$vehicleKey:" + (d.id?.let { "id:$it" } ?: "fp:$hash")
        if (!keys.add(key)) { outcome(t, r, RowStatus.CONFLICT, "DUPLICATE_ROW_IN_FILE", "TRIP", key); return }
        trips += StagedTrip(
            sourceKey = key, recordNo = r.recordNo, title = d.title, startLabel = d.from, endLabel = d.to, startLat = null, startLon = null, endLat = null, endLon = null,
            startDateTime = d.start.first, startPrecision = d.start.second, endDateTime = end?.first, endPrecision = end?.second, startOdoRaw = from, endOdoRaw = to,
            distanceM = distance?.let(d.unit::toMetres), durationMs = if (timed) Duration.between(d.start.first, end!!.first).toMillis() else null,
            avgSpeedMps = null, topSpeedMps = null, tripCost = null, tripCostPerKm = null, categorySourceId = null, notes = d.notes, routeFileId = null, contentHash = hash,
        )
        outcome(t, r, RowStatus.READY, null, "TRIP", key)
    }

    private fun position(lat: BigDecimal?, lon: BigDecimal?): Pair<Double, Double>? {
        val a = lat?.toDouble() ?: return null
        val o = lon?.toDouble() ?: return null
        return if (a == 0.0 && o == 0.0 || a !in -90.0..90.0 || o !in -180.0..180.0) null else a to o
    }

    val isEmpty get() = outcomes.isEmpty()

    fun build(member: String): FuelioFile {
        val ordered = fuels.sortedWith(compareBy<StagedFuel> { it.localDateTime }.thenBy { it.odoUnit.toMetres(it.odoRaw) })
        // Petrol and ethanol share a tank; LPG, CNG and a battery each have their own.
        val slots = linkedMapOf<Any, Int>()
        val placed = ordered.mapIndexed { i, f -> f.copy(ordinal = i + 1, tankSlot = slots.getOrPut(tankKey(f.fuelFamily)) { slots.size + 1 }) }
        val volume = volumeUnit ?: placed.firstOrNull { it.quantityUnit.dimension == Dimension.VOLUME }?.quantityUnit ?: QuantityUnit.L
        val tanks = placed.groupBy { it.tankSlot }.toSortedMap().map { (slot, list) ->
            val family = list.groupingBy { it.fuelFamily }.eachCount().maxByOrNull { it.value }!!.key
            val capacity = tankCapacity?.takeIf { slot == 1 && it.signum() > 0 && family.dimension == Dimension.VOLUME }
            StagedTank(slot, null, family, capacity, list.first().quantityUnit, capacity?.toPlainString())
        }.ifEmpty {
            val family = context.options.defaultFuelFamily
            val capacity = tankCapacity?.takeIf { it.signum() > 0 }
            listOf(StagedTank(1, null, family, capacity, QuantityUnit.defaultFor(family.dimension, volume), capacity?.toPlainString()))
        }
        val distance = distanceUnit ?: placed.firstOrNull()?.odoUnit ?: costs.firstOrNull()?.odoUnit ?: DistanceUnit.KM
        val vehicle = StagedVehicle(
            sourceKey = vehicleKey, name = name ?: suggestedName, description = description, make = make, model = model,
            year = year?.takeIf { it in 1885..2100 }, vin = vin, plate = plate, insurance = insurance, active = active,
            distanceUnit = distance, quantityUnit = volume,
            consumptionRaw = when (volume) { QuantityUnit.US_GAL -> "1"; QuantityUnit.UK_GAL -> "2"; else -> null },
            dateFormat = "yyyy-MM-dd", tanks = tanks, warnings = emptyList(), named = name != null, kindHint = kindHint,
            purchasePrice = purchasePrice, purchaseDate = purchaseDate, salePrice = salePrice,
        )
        val sum = { items: List<StagedCost> -> items.mapNotNull { it.amount }.fold(BigDecimal.ZERO, BigDecimal::add) }
        val totals = SourceTotals(
            fuelRows = placed.size,
            quantityByUnit = placed.groupBy { it.quantityUnit }.mapValues { (_, l) -> l.fold(BigDecimal.ZERO) { a, f -> a.add(f.quantity) } },
            fuelPaid = placed.mapNotNull { it.paid }.fold(BigDecimal.ZERO, BigDecimal::add),
            fuelPaidUnknown = placed.count { it.paid == null },
            expense = sum(costs.filter { !it.isIncome }), income = sum(costs.filter { it.isIncome }),
            templateCount = 0, templateAmount = BigDecimal.ZERO,
            odoMin = placed.minOfOrNull { it.odoRaw }, odoMax = placed.maxOfOrNull { it.odoRaw },
        )
        return FuelioFile(
            member = member, vehicle = vehicle, fuels = placed, categories = categories.values.toList(), costs = costs, stations = emptyList(),
            pictures = emptyList(), tripCategories = emptyList(),
            outcomes = outcomes.map { RowOutcome(member, it.section, it.no, it.status, it.reason, it.row, it.kind, it.key, it.warnings) },
            sections = outcomes.map { it.section }.distinct(), distinctFuelCodes = emptySet(), distinctFullCodes = emptySet(), totals = totals, trips = trips,
        )
    }

    companion object {
        /** Fuels with the same key are kept in the same tank. */
        fun tankKey(family: FuelFamily): Any = if (family.dimension == Dimension.VOLUME && family != FuelFamily.LPG) Dimension.VOLUME else family
    }
}
