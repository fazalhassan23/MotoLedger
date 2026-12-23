package com.pvl.domain.fuelio

import com.pvl.domain.DistanceUnit
import com.pvl.domain.FillKind
import com.pvl.domain.FuelFamily
import com.pvl.domain.MC
import com.pvl.domain.QuantityUnit
import java.io.Reader
import java.math.BigDecimal
import java.math.RoundingMode
import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

const val FUELIO_ADAPTER_VERSION = "fuelio-csv-1"

enum class DateOrder { DAY_FIRST, MONTH_FIRST }
enum class PriceMeaning { TOTAL, PER_UNIT }
enum class TimePrecision { DATE, MINUTE, SECOND }
enum class RowStatus { READY, DUPLICATE, CONFLICT, INVALID, ARCHIVED, SKIPPED_APPROVED }

/** Owner-confirmed mapping choices. Nothing here is inferred from device locale. */
data class MappingOptions(
    val currency: String = "BDT",
    val zone: String = "Asia/Dhaka",
    val decimalComma: Boolean = false,
    val fullCodeMap: Map<String, FillKind> = mapOf("0" to FillKind.PARTIAL, "1" to FillKind.FULL),
    val fuelCodeMap: Map<String, FuelFamily> = emptyMap(),
    val defaultFuelFamily: FuelFamily = FuelFamily.PETROL,
    val distanceUnitOverride: DistanceUnit? = null,
    val quantityUnitOverride: QuantityUnit? = null,
    val dateFormatOverride: String? = null,
    /** Order of day and month when an export writes dates such as 03/04/2026. */
    val dateOrder: DateOrder? = null,
    /** What a bare "Price" column means when an export does not say. */
    val priceMeaning: PriceMeaning? = null,
)

data class RowOutcome(
    val member: String,
    val section: String,
    val recordNo: Int,
    val status: RowStatus,
    val reason: String?,
    val raw: Map<String, String>,
    val targetKind: String?,
    val sourceKey: String?,
    val warnings: List<String> = emptyList(),
)

data class StagedTank(val slot: Int, val typeCode: String?, val family: FuelFamily, val capacity: BigDecimal?, val unit: QuantityUnit, val rawCapacity: String?)

data class StagedVehicle(
    val sourceKey: String, val name: String, val description: String?, val make: String?, val model: String?, val year: Int?,
    val vin: String?, val plate: String?, val insurance: String?, val active: Boolean,
    val distanceUnit: DistanceUnit, val quantityUnit: QuantityUnit, val consumptionRaw: String?, val dateFormat: String,
    val tanks: List<StagedTank>, val warnings: List<String>,
    /** False when the export names no vehicle, so [name] is only a suggestion taken from the file name. */
    val named: Boolean = true,
    val kindHint: String? = null,
    val purchasePrice: BigDecimal? = null, val purchaseDate: LocalDate? = null, val salePrice: BigDecimal? = null,
)

data class StagedFuel(
    val sourceKey: String, val uniqueId: String?, val recordNo: Int,
    val localDateTime: LocalDateTime, val precision: TimePrecision,
    val odoRaw: BigDecimal, val odoUnit: DistanceUnit, val quantity: BigDecimal, val quantityUnit: QuantityUnit,
    val fillKind: FillKind, val fullCodeRaw: String?, val paid: BigDecimal?, val unitPrice: BigDecimal?, val priceConflict: Boolean,
    val missed: Boolean, val tankSlot: Int, val fuelFamily: FuelFamily, val fuelCodeRaw: String?,
    val latitude: Double?, val longitude: Double?, val city: String?, val notes: String?, val stationRef: String?,
    val excludedM: Long, val rawConsumption: String?, val weatherRaw: String?, val tankCalcRaw: String?, val contentHash: String,
    val stationName: String? = null,
    /** Position in time order, for exports that list the newest fill-up first. */
    val ordinal: Int = recordNo,
)

data class StagedCategory(val sourceKey: String, val sourceId: String, val name: String, val priority: Int?, val color: String?)

data class StagedCost(
    val sourceKey: String, val uniqueId: String?, val recordNo: Int, val title: String,
    val localDateTime: LocalDateTime, val precision: TimePrecision, val odoRaw: BigDecimal?, val categorySourceId: String?,
    val notes: String?, val amount: BigDecimal?, val isIncome: Boolean, val isTemplate: Boolean, val repeatMonths: Int?,
    val repeatOdoRaw: BigDecimal?, val remindOdoRaw: BigDecimal?, val remindDate: LocalDate?, val contentHash: String,
    /** Unit of [odoRaw]; null means the vehicle's own unit. */
    val odoUnit: DistanceUnit? = null,
)

data class StagedStation(val sourceKey: String, val name: String, val latitude: Double?, val longitude: Double?, val stationId: String?, val description: String?, val countryCode: String?)
data class StagedPicture(val sourceKey: String, val filename: String, val note: String?, val typeCode: String?, val targetKind: String?, val targetSourceKey: String?, val unresolvedReason: String?)
data class StagedTripCategory(val sourceKey: String, val sourceId: String, val name: String)
data class StagedTrip(
    val sourceKey: String,
    val recordNo: Int,
    val title: String?,
    val startLabel: String?,
    val endLabel: String?,
    val startLat: Double?,
    val startLon: Double?,
    val endLat: Double?,
    val endLon: Double?,
    val startDateTime: LocalDateTime,
    val startPrecision: TimePrecision,
    val endDateTime: LocalDateTime?,
    val endPrecision: TimePrecision?,
    val startOdoRaw: BigDecimal?,
    val endOdoRaw: BigDecimal?,
    val distanceM: Long?,
    val durationMs: Long?,
    val avgSpeedMps: Double?,
    val topSpeedMps: Double?,
    val tripCost: BigDecimal?,
    val tripCostPerKm: BigDecimal?,
    val categorySourceId: String?,
    val notes: String?,
    val routeFileId: String?,
    val contentHash: String,
)

/** Standard Fuelio FuelType integer code fallback without hardcoding brand strings. */
object FuelioFuelCodes {
    fun familyForCode(code: String?): FuelFamily? {
        val n = code?.trim()?.toIntOrNull() ?: return null
        return when (n) {
            in 100..199 -> FuelFamily.PETROL
            in 200..299 -> FuelFamily.DIESEL
            in 300..399 -> FuelFamily.LPG
            in 400..499 -> FuelFamily.CNG
            in 500..599 -> FuelFamily.ELECTRIC
            in 600..699 -> FuelFamily.ETHANOL
            in 700..799 -> FuelFamily.HYDROGEN
            else -> null
        }
    }
}

data class SourceTotals(
    val fuelRows: Int,
    val quantityByUnit: Map<QuantityUnit, BigDecimal>,
    val fuelPaid: BigDecimal,
    val fuelPaidUnknown: Int,
    val expense: BigDecimal,
    val income: BigDecimal,
    val templateCount: Int,
    val templateAmount: BigDecimal,
    val odoMin: BigDecimal?,
    val odoMax: BigDecimal?,
) {
    val gross get() = fuelPaid.add(expense)
    val net get() = gross.subtract(income)
}

data class FuelioFile(
    val member: String,
    val vehicle: StagedVehicle?,
    val fuels: List<StagedFuel>,
    val categories: List<StagedCategory>,
    val costs: List<StagedCost>,
    val stations: List<StagedStation>,
    val pictures: List<StagedPicture>,
    val tripCategories: List<StagedTripCategory>,
    val outcomes: List<RowOutcome>,
    val sections: List<String>,
    val distinctFuelCodes: Set<String>,
    val distinctFullCodes: Set<String>,
    val totals: SourceTotals,
    val trips: List<StagedTrip> = emptyList(),
)

/** Parsing helpers that never silently coerce. */
object SourceValues {
    private val dotDecimal = Regex("^[+-]?\\d+(\\.\\d+)?$")
    private val commaDecimal = Regex("^[+-]?\\d+(,\\d+)?$")

    sealed interface Parsed<out T> { data class Value<T>(val v: T) : Parsed<T>; data object Blank : Parsed<Nothing>; data class Bad(val reason: String) : Parsed<Nothing> }

    fun decimal(s: String?, decimalComma: Boolean): Parsed<BigDecimal> {
        val t = s?.trim().orEmpty()
        if (t.isEmpty()) return Parsed.Blank
        return when {
            !decimalComma && dotDecimal.matches(t) -> Parsed.Value(BigDecimal(t))
            decimalComma && commaDecimal.matches(t) -> Parsed.Value(BigDecimal(t.replace(',', '.')))
            !decimalComma && commaDecimal.matches(t) -> Parsed.Bad("AMBIGUOUS_DECIMAL_COMMA")
            else -> Parsed.Bad("NOT_A_NUMBER")
        }
    }

    fun javaPattern(p: String) = p.replace("yyyy", "uuuu").replace("yy", "uu")

    /** Strict date with optional " HH:mm" or " HH:mm:ss" suffix. */
    fun dateTime(s: String?, pattern: String): Parsed<Pair<LocalDateTime, TimePrecision>> {
        val t = s?.trim().orEmpty()
        if (t.isEmpty()) return Parsed.Blank
        val fmt = try { DateTimeFormatter.ofPattern(javaPattern(pattern)).withResolverStyle(ResolverStyle.STRICT) } catch (_: IllegalArgumentException) { return Parsed.Bad("BAD_DATE_PATTERN") }
        val parts = t.split(Regex("\\s+"), limit = 2)
        val date = try { LocalDate.parse(parts[0], fmt) } catch (_: Exception) {
            return try { Parsed.Value(LocalDate.parse(t, fmt).atStartOfDay() to TimePrecision.DATE) } catch (_: Exception) { Parsed.Bad("BAD_DATE") }
        }
        if (parts.size == 1) return Parsed.Value(date.atStartOfDay() to TimePrecision.DATE)
        val time = parts[1]
        return try {
            when (time.count { it == ':' }) {
                1 -> Parsed.Value(date.atTime(LocalTime.parse(time, DateTimeFormatter.ofPattern("HH:mm"))) to TimePrecision.MINUTE)
                2 -> Parsed.Value(date.atTime(LocalTime.parse(time, DateTimeFormatter.ofPattern("HH:mm:ss"))) to TimePrecision.SECOND)
                else -> Parsed.Bad("BAD_TIME")
            }
        } catch (_: Exception) { Parsed.Bad("BAD_TIME") }
    }

    fun sha256(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    fun distanceUnitFromText(t: String?): DistanceUnit? = when (t?.trim()?.lowercase()) {
        "km", "kilometers", "kilometres" -> DistanceUnit.KM
        "mi", "mile", "miles" -> DistanceUnit.MI
        else -> null
    }

    fun quantityUnitFromText(t: String?): QuantityUnit? = when (t?.trim()?.lowercase()) {
        "l", "litres", "liters", "litre", "liter" -> QuantityUnit.L
        "gal", "us gal", "gallons", "gallons (us)", "us gallons" -> QuantityUnit.US_GAL
        "uk gal", "imp gal", "gallons (uk)", "uk gallons" -> QuantityUnit.UK_GAL
        "kg" -> QuantityUnit.KG
        "m3", "m³" -> QuantityUnit.M3
        "kwh" -> QuantityUnit.KWH
        else -> null
    }
}

/**
 * Maps one Fuelio-style per-vehicle CSV into staged records. Every source data row produces exactly
 * one [RowOutcome]. Nothing is written anywhere; commit happens in the data layer after preview.
 */
class FuelioMapper(private val options: MappingOptions) {
    private val knownSections = setOf("vehicle", "log", "costcategories", "costs", "favstations", "pictures", "category", "triplog")
    private val knownLog = setOf("data", "date", "odo", "fuel", "full", "price", "volumeprice", "notes", "missed", "tanknumber", "fueltype",
        "uniqueid", "guid", "lastupdated", "latitude", "longitude", "city", "stationid", "excludedistance", "tankcalc", "weather",
        "km/l", "l/100km", "mpg", "mpg (us)", "mpg (uk)", "km/kg", "kg/100km", "km/kwh", "kwh/100km", "km/m3", "m3/100km", "mi/l")
    private val consumptionHeaders = knownLog.filter { it.contains('/') || it.startsWith("mpg") }

    fun map(member: String, reader: Reader, delimiter: Char = ','): FuelioFile = map(member, FuelioCsvReader.read(reader, delimiter))

    fun map(member: String, sections: List<SourceSection>): FuelioFile {
        val outcomes = mutableListOf<RowOutcome>()
        val byName = sections.groupBy { it.name.lowercase().replace(" ", "") }

        fun outcome(s: SourceSection, r: SourceRow, status: RowStatus, reason: String?, kind: String?, key: String?, warnings: List<String> = emptyList()) {
            outcomes += RowOutcome(member, s.name, r.recordNo, status, reason, r.raw(), kind, key, warnings)
        }

        // Unknown sections: archived, never interpreted.
        sections.filter { it.name.lowercase().replace(" ", "") !in knownSections }.forEach { s ->
            s.rows.forEach { outcome(s, it, RowStatus.ARCHIVED, "UNKNOWN_SECTION", null, null) }
        }

        val vehicle = mapVehicle(byName["vehicle"].orEmpty(), byName["log"]?.firstOrNull(), ::outcome)
        val vKey = vehicle?.sourceKey ?: "file:$member"
        val dateFormat = options.dateFormatOverride ?: vehicle?.dateFormat ?: "yyyy-MM-dd"

        val fuelCodes = mutableSetOf<String>(); val fullCodes = mutableSetOf<String>()
        val fuels = mutableListOf<StagedFuel>()
        val seenKeys = HashSet<String>()
        byName["log"].orEmpty().forEach { s ->
            val odoUnit = options.distanceUnitOverride ?: SourceValues.distanceUnitFromText(FuelioHeaders.unitSuffix(s.rows.firstOrNull()?.headerFor("odo") ?: s.headers.firstOrNull { FuelioHeaders.base(it) == "odo" }))
                ?: vehicle?.distanceUnit ?: DistanceUnit.KM
            val qUnit = options.quantityUnitOverride ?: SourceValues.quantityUnitFromText(FuelioHeaders.unitSuffix(s.headers.firstOrNull { FuelioHeaders.base(it) == "fuel" }))
                ?: vehicle?.quantityUnit ?: QuantityUnit.L
            s.rows.forEach { r ->
                val warnings = mutableListOf<String>()
                val dt = SourceValues.dateTime(r.get("data", "date"), dateFormat)
                val odo = SourceValues.decimal(r.get("odo"), options.decimalComma)
                val qty = SourceValues.decimal(r.get("fuel"), options.decimalComma)
                val paid = SourceValues.decimal(r.get("price"), options.decimalComma)
                val vp = SourceValues.decimal(r.get("volumeprice"), options.decimalComma)
                val excl = SourceValues.decimal(r.get("excludedistance"), options.decimalComma)
                val lat = SourceValues.decimal(r.get("latitude"), options.decimalComma)
                val lon = SourceValues.decimal(r.get("longitude"), options.decimalComma)
                val bad = listOfNotNull(
                    (dt as? SourceValues.Parsed.Bad)?.let { "date:${it.reason}" } ?: if (dt is SourceValues.Parsed.Blank) "date:MISSING" else null,
                    (odo as? SourceValues.Parsed.Bad)?.let { "odo:${it.reason}" } ?: if (odo is SourceValues.Parsed.Blank) "odo:MISSING" else null,
                    (qty as? SourceValues.Parsed.Bad)?.let { "fuel:${it.reason}" } ?: if (qty is SourceValues.Parsed.Blank) "fuel:MISSING" else null,
                    (paid as? SourceValues.Parsed.Bad)?.let { "price:${it.reason}" },
                    (vp as? SourceValues.Parsed.Bad)?.let { "volumeprice:${it.reason}" },
                    (excl as? SourceValues.Parsed.Bad)?.let { "excludedistance:${it.reason}" },
                )
                val odoV = (odo as? SourceValues.Parsed.Value)?.v
                val qtyV = (qty as? SourceValues.Parsed.Value)?.v
                val negative = listOfNotNull(if (odoV != null && odoV.signum() < 0) "odo:NEGATIVE" else null, if (qtyV != null && qtyV.signum() < 0) "fuel:NEGATIVE" else null)
                val tankSlotRaw = r.get("tanknumber")?.trim().orEmpty()
                val tankSlot = if (tankSlotRaw.isEmpty()) 1 else tankSlotRaw.toIntOrNull() ?: -1
                val tankBad = if (tankSlot < 1 || (vehicle != null && vehicle.tanks.isNotEmpty() && vehicle.tanks.none { it.slot == tankSlot })) listOf("tank:INVALID_TANK_NUMBER") else emptyList()
                val errors = bad + negative + tankBad
                val guid = r.get("guid")?.trim().orEmpty()
                val uid = r.get("uniqueid")?.trim().orEmpty().ifEmpty { null }
                if (errors.isNotEmpty()) { outcome(s, r, RowStatus.INVALID, errors.joinToString(";"), "FUEL", null); return@forEach }
                val (ldt, prec) = (dt as SourceValues.Parsed.Value).v
                val fullRaw = r.get("full")?.trim()
                val kind = fullRaw?.let { options.fullCodeMap[it] } ?: FillKind.UNKNOWN
                fullRaw?.let { fullCodes += it }
                if (kind == FillKind.UNKNOWN) warnings += "FULL_CODE_UNMAPPED:${fullRaw ?: "blank"}"
                val fuelCode = r.get("fueltype")?.trim()?.ifEmpty { null }
                fuelCode?.let { fuelCodes += it }
                val family = fuelCode?.let { options.fuelCodeMap[it] ?: FuelioFuelCodes.familyForCode(it) }
                    ?: vehicle?.tanks?.firstOrNull { it.slot == tankSlot }?.family
                    ?: options.defaultFuelFamily
                if (fuelCode != null && fuelCode !in options.fuelCodeMap) warnings += "FUEL_CODE_UNCONFIRMED:$fuelCode"
                val paidV = (paid as? SourceValues.Parsed.Value)?.v
                val vpV = (vp as? SourceValues.Parsed.Value)?.v
                var conflict = false
                if (paidV != null && vpV != null) {
                    val tol = BigDecimal("0.01").add(vpV.multiply(BigDecimal("0.005"), MC))
                    if (qtyV!!.multiply(vpV, MC).subtract(paidV).abs() > tol) { conflict = true; warnings += "PRICE_TOTAL_MISMATCH" }
                }
                val geo = geoPair((lat as? SourceValues.Parsed.Value)?.v, (lon as? SourceValues.Parsed.Value)?.v, warnings)
                val exclV = (excl as? SourceValues.Parsed.Value)?.v
                if (exclV != null && exclV.signum() != 0) warnings += "EXCLUDED_DISTANCE_CONFIRM"
                val hash = SourceValues.sha256(listOf(ldt, odoV, qtyV, paidV, vpV, fullRaw, r.get("missed"), tankSlot, fuelCode, r.get("notes"), r.get("city")).joinToString("|"))
                val key = when {
                    guid.isNotEmpty() -> "fuel:guid:$guid"
                    uid != null -> "fuel:$vKey:uid:$uid"
                    else -> "fuel:$vKey:fp:$hash"
                }
                if (!seenKeys.add(key)) { outcome(s, r, RowStatus.CONFLICT, "DUPLICATE_SOURCE_ID_IN_FILE", "FUEL", key); return@forEach }
                r.unknownColumns(knownLog).forEach { (h, _) -> warnings += "UNKNOWN_COLUMN:$h" }
                fuels += StagedFuel(
                    key, uid, r.recordNo, ldt, prec, odoV!!, odoUnit, qtyV!!, qUnit, kind, fullRaw, paidV, vpV, conflict,
                    r.get("missed")?.trim() == "1", tankSlot, family, fuelCode, geo?.first, geo?.second,
                    r.get("city")?.ifBlank { null }, r.get("notes")?.ifBlank { null }, r.get("stationid")?.trim()?.ifEmpty { null }?.takeIf { it != "0" },
                    exclV?.let { odoUnit.toMetres(it) } ?: 0L,
                    consumptionHeaders.firstNotNullOfOrNull { h -> r.get(h)?.ifBlank { null } },
                    r.get("weather")?.ifBlank { null }, r.get("tankcalc")?.ifBlank { null }, hash,
                )
                outcome(s, r, RowStatus.READY, null, "FUEL", key, warnings)
            }
        }

        val categories = mutableListOf<StagedCategory>()
        byName["costcategories"].orEmpty().forEach { s ->
            s.rows.forEach { r ->
                val id = r.get("costtypeid")?.trim().orEmpty()
                val name = r.get("name")?.trim().orEmpty()
                if (id.isEmpty() || name.isEmpty()) { outcome(s, r, RowStatus.INVALID, "MISSING_ID_OR_NAME", "COST_CATEGORY", null); return@forEach }
                val key = r.get("guid")?.trim()?.ifEmpty { null }?.let { "costcat:guid:$it" } ?: "costcat:$vKey:id:$id"
                categories += StagedCategory(key, id, name, r.get("priority")?.trim()?.toIntOrNull(), r.get("color")?.trim()?.ifEmpty { null })
                outcome(s, r, RowStatus.READY, null, "COST_CATEGORY", key)
            }
        }

        val costs = mutableListOf<StagedCost>()
        byName["costs"].orEmpty().forEach { s ->
            s.rows.forEach { r ->
                val warnings = mutableListOf<String>()
                val dt = SourceValues.dateTime(r.get("date", "data"), dateFormat)
                val odo = SourceValues.decimal(r.get("odo"), options.decimalComma)
                val amt = SourceValues.decimal(r.get("cost"), options.decimalComma)
                val rOdo = SourceValues.decimal(r.get("repeatodo"), options.decimalComma)
                val remOdo = SourceValues.decimal(r.get("remindodo"), options.decimalComma)
                val errors = listOfNotNull(
                    (dt as? SourceValues.Parsed.Bad)?.let { "date:${it.reason}" } ?: if (dt is SourceValues.Parsed.Blank) "date:MISSING" else null,
                    (odo as? SourceValues.Parsed.Bad)?.let { "odo:${it.reason}" },
                    (amt as? SourceValues.Parsed.Bad)?.let { "cost:${it.reason}" },
                )
                if (errors.isNotEmpty()) { outcome(s, r, RowStatus.INVALID, errors.joinToString(";"), "COST", null); return@forEach }
                val (ldt, prec) = (dt as SourceValues.Parsed.Value).v
                var amount = (amt as? SourceValues.Parsed.Value)?.v
                val isIncome = r.get("isincome")?.trim() == "1"
                if (amount != null && amount.signum() < 0) { warnings += "NEGATIVE_SOURCE_SIGN"; amount = amount.negate() }
                if (amount != null && amount.signum() == 0) warnings += "ZERO_AMOUNT"
                if (amount == null) warnings += "AMOUNT_UNKNOWN"
                val isTemplate = r.get("istemplate")?.trim() == "1"
                val rawRemindDate = (SourceValues.dateTime(r.get("reminddate"), dateFormat) as? SourceValues.Parsed.Value)?.v?.first?.toLocalDate()
                // Fuelio stores 2011-01-01 as an unset reminder date sentinel on regular cost rows.
                val remindDate = rawRemindDate?.takeUnless { it == LocalDate.of(2011, 1, 1) }
                listOf("flag", "idr", "read").forEach { f -> r.get(f)?.trim()?.ifEmpty { null }?.let { warnings += "LEGACY_FIELD_PRESERVED:$f=$it" } }
                val guid = r.get("guid")?.trim().orEmpty()
                val uid = r.get("uniqueid")?.trim().orEmpty().ifEmpty { null }
                val title = r.get("costtitle")?.trim().orEmpty().ifEmpty { "Untitled" }
                val hash = SourceValues.sha256(listOf(ldt, title, amount, isIncome, isTemplate, r.get("costtypeid"), r.get("odo"), r.get("notes")).joinToString("|"))
                val key = when { guid.isNotEmpty() -> "cost:guid:$guid"; uid != null -> "cost:$vKey:uid:$uid"; else -> "cost:$vKey:fp:$hash" }
                if (!seenKeys.add(key)) { outcome(s, r, RowStatus.CONFLICT, "DUPLICATE_SOURCE_ID_IN_FILE", "COST", key); return@forEach }
                costs += StagedCost(key, uid, r.recordNo, title, ldt, prec, (odo as? SourceValues.Parsed.Value)?.v, r.get("costtypeid")?.trim()?.ifEmpty { null },
                    r.get("notes")?.ifBlank { null }, amount, isIncome, isTemplate, r.get("repeatmonths")?.trim()?.toIntOrNull()?.takeIf { it > 0 },
                    (rOdo as? SourceValues.Parsed.Value)?.v?.takeIf { it.signum() > 0 }, (remOdo as? SourceValues.Parsed.Value)?.v?.takeIf { it.signum() > 0 }, remindDate, hash)
                outcome(s, r, RowStatus.READY, null, if (isTemplate) "COST_TEMPLATE" else "COST", key, warnings)
            }
        }

        val stations = mutableListOf<StagedStation>()
        byName["favstations"].orEmpty().forEach { s ->
            s.rows.forEach { r ->
                val warnings = mutableListOf<String>()
                val name = r.get("namebrand", "name")?.trim().orEmpty().ifEmpty { "Unnamed station" }
                val geo = geoPair((SourceValues.decimal(r.get("latitude"), options.decimalComma) as? SourceValues.Parsed.Value)?.v,
                    (SourceValues.decimal(r.get("longitude"), options.decimalComma) as? SourceValues.Parsed.Value)?.v, warnings)
                val sid = r.get("stationid")?.trim()?.ifEmpty { null }
                val key = r.get("guid")?.trim()?.ifEmpty { null }?.let { "station:guid:$it" } ?: "station:$vKey:${sid ?: SourceValues.sha256(name + geo)}"
                stations += StagedStation(key, name, geo?.first, geo?.second, sid, r.get("description")?.ifBlank { null }, r.get("countrycode")?.trim()?.ifEmpty { null })
                outcome(s, r, RowStatus.READY, null, "STATION", key, warnings)
            }
        }

        val pictures = mutableListOf<StagedPicture>()
        byName["pictures"].orEmpty().forEach { s ->
            s.rows.forEach { r ->
                val file = r.get("filename")?.trim().orEmpty()
                if (file.isEmpty()) { outcome(s, r, RowStatus.INVALID, "MISSING_FILENAME", "PICTURE", null); return@forEach }
                val type = r.get("type")?.trim()
                val target = r.get("target_id")?.trim()
                val (kind, matches) = when (type) {
                    "1" -> "FUEL" to fuels.filter { it.uniqueId != null && it.uniqueId == target }.map { it.sourceKey }
                    "2" -> "COST" to costs.filter { it.uniqueId != null && it.uniqueId == target }.map { it.sourceKey }
                    else -> null to emptyList()
                }
                val reason = when { kind == null -> "UNKNOWN_PICTURE_TYPE"; matches.isEmpty() -> "TARGET_NOT_FOUND"; matches.size > 1 -> "AMBIGUOUS_TARGET"; else -> null }
                val key = r.get("guid")?.trim()?.ifEmpty { null }?.let { "picture:guid:$it" } ?: "picture:$vKey:$type:$target:$file"
                pictures += StagedPicture(key, file, r.get("note")?.ifBlank { null }, type, kind, matches.singleOrNull(), reason)
                outcome(s, r, RowStatus.READY, null, "PICTURE", key, listOfNotNull(reason))
            }
        }

        val tripCats = mutableListOf<StagedTripCategory>()
        byName["category"].orEmpty().forEach { s ->
            s.rows.forEach { r ->
                val id = r.get("idcategory")?.trim().orEmpty(); val name = r.get("name")?.trim().orEmpty()
                if (id.isEmpty() || name.isEmpty()) { outcome(s, r, RowStatus.INVALID, "MISSING_ID_OR_NAME", "TRIP_CATEGORY", null); return@forEach }
                val key = r.get("guid")?.trim()?.ifEmpty { null }?.let { "tripcat:guid:$it" } ?: "tripcat:id:$id:$name"
                tripCats += StagedTripCategory(key, id, name)
                outcome(s, r, RowStatus.READY, null, "TRIP_CATEGORY", key)
            }
        }

        val trips = mutableListOf<StagedTrip>()
        byName["triplog"].orEmpty().forEach { s ->
            val tripDistUnit = options.distanceUnitOverride ?: vehicle?.distanceUnit ?: DistanceUnit.KM
            s.rows.forEach { r ->
                val warnings = mutableListOf<String>()
                val startDt = SourceValues.dateTime(r.get("startdate"), dateFormat)
                val endDt = SourceValues.dateTime(r.get("enddate"), dateFormat)
                val errors = listOfNotNull(
                    (startDt as? SourceValues.Parsed.Bad)?.let { "startdate:${it.reason}" } ?: if (startDt is SourceValues.Parsed.Blank) "startdate:MISSING" else null,
                )
                if (errors.isNotEmpty()) { outcome(s, r, RowStatus.INVALID, errors.joinToString(";"), "TRIP", null); return@forEach }
                if (endDt is SourceValues.Parsed.Bad) warnings += "END_DATE_BAD:${endDt.reason}"

                val (startLdt, startPrec) = (startDt as SourceValues.Parsed.Value).v
                val endPair = (endDt as? SourceValues.Parsed.Value)?.v

                val startOdoRaw = (SourceValues.decimal(r.get("startodo"), options.decimalComma) as? SourceValues.Parsed.Value)?.v?.takeIf { it.signum() > 0 }
                val endOdoRaw = (SourceValues.decimal(r.get("endodo"), options.decimalComma) as? SourceValues.Parsed.Value)?.v?.takeIf { it.signum() > 0 }

                val distRaw = SourceValues.decimal(r.get("tripdist"), options.decimalComma)
                val distanceM: Long? = when {
                    distRaw is SourceValues.Parsed.Value && distRaw.v.signum() >= 0 ->
                        distRaw.v.setScale(0, RoundingMode.HALF_EVEN).longValueExact()
                    startOdoRaw != null && endOdoRaw != null && endOdoRaw >= startOdoRaw ->
                        tripDistUnit.toMetres(endOdoRaw.subtract(startOdoRaw))
                    else -> null
                }

                val durRaw = SourceValues.decimal(r.get("tripduration"), options.decimalComma)
                val durationMs = (durRaw as? SourceValues.Parsed.Value)?.v?.takeIf { it.signum() >= 0 }
                    ?.multiply(BigDecimal(1000))?.setScale(0, RoundingMode.HALF_EVEN)?.longValueExact()

                val startGeo = geoPair(
                    (SourceValues.decimal(r.get("startlat"), options.decimalComma) as? SourceValues.Parsed.Value)?.v,
                    (SourceValues.decimal(r.get("startlong"), options.decimalComma) as? SourceValues.Parsed.Value)?.v,
                    warnings,
                )
                val endGeo = geoPair(
                    (SourceValues.decimal(r.get("endlat"), options.decimalComma) as? SourceValues.Parsed.Value)?.v,
                    (SourceValues.decimal(r.get("endlong"), options.decimalComma) as? SourceValues.Parsed.Value)?.v,
                    warnings,
                )

                val avgSpeed = (SourceValues.decimal(r.get("tripavgspeed"), options.decimalComma) as? SourceValues.Parsed.Value)?.v?.toDouble()
                val topSpeed = (SourceValues.decimal(r.get("triptopspeed"), options.decimalComma) as? SourceValues.Parsed.Value)?.v?.toDouble()
                val tripCost = (SourceValues.decimal(r.get("tripcost"), options.decimalComma) as? SourceValues.Parsed.Value)?.v?.takeIf { it.signum() >= 0 }
                val tripCostKm = (SourceValues.decimal(r.get("tripcostkm"), options.decimalComma) as? SourceValues.Parsed.Value)?.v?.takeIf { it.signum() >= 0 }
                val routeFileId = r.get("triplogfile")?.trim()?.ifEmpty { null }?.takeIf { it != "0" }
                val catSourceId = r.get("tripcategory")?.trim()?.ifEmpty { null }?.takeIf { it != "0" }
                val title = r.get("title")?.trim()?.ifEmpty { null }
                val notes = r.get("tripnote")?.trim()?.ifEmpty { null }
                val guid = r.get("guid")?.trim().orEmpty()

                val hash = SourceValues.sha256(
                    listOf(startLdt, endPair?.first, distanceM, durationMs, r.get("startname"), r.get("endname"), title, routeFileId, tripCost).joinToString("|")
                )
                val key = if (guid.isNotEmpty()) "trip:guid:$guid" else "trip:$vKey:fp:$hash"
                if (!seenKeys.add(key)) { outcome(s, r, RowStatus.CONFLICT, "DUPLICATE_SOURCE_ID_IN_FILE", "TRIP", key); return@forEach }

                trips += StagedTrip(
                    sourceKey = key,
                    recordNo = r.recordNo,
                    title = title,
                    startLabel = r.get("startname")?.trim()?.ifEmpty { null },
                    endLabel = r.get("endname")?.trim()?.ifEmpty { null },
                    startLat = startGeo?.first,
                    startLon = startGeo?.second,
                    endLat = endGeo?.first,
                    endLon = endGeo?.second,
                    startDateTime = startLdt,
                    startPrecision = startPrec,
                    endDateTime = endPair?.first,
                    endPrecision = endPair?.second,
                    startOdoRaw = startOdoRaw,
                    endOdoRaw = endOdoRaw,
                    distanceM = distanceM,
                    durationMs = durationMs,
                    avgSpeedMps = avgSpeed,
                    topSpeedMps = topSpeed,
                    tripCost = tripCost,
                    tripCostPerKm = tripCostKm,
                    categorySourceId = catSourceId,
                    notes = notes,
                    routeFileId = routeFileId,
                    contentHash = hash,
                )
                outcome(s, r, RowStatus.READY, null, "TRIP", key, warnings)
            }
        }

        val qtyByUnit = fuels.groupBy { it.quantityUnit }.mapValues { (_, l) -> l.fold(BigDecimal.ZERO) { a, f -> a.add(f.quantity) } }
        val actualCosts = costs.filter { !it.isTemplate }
        val totals = SourceTotals(
            fuelRows = fuels.size, quantityByUnit = qtyByUnit,
            fuelPaid = fuels.mapNotNull { it.paid }.fold(BigDecimal.ZERO, BigDecimal::add), fuelPaidUnknown = fuels.count { it.paid == null },
            expense = actualCosts.filter { !it.isIncome }.mapNotNull { it.amount }.fold(BigDecimal.ZERO, BigDecimal::add),
            income = actualCosts.filter { it.isIncome }.mapNotNull { it.amount }.fold(BigDecimal.ZERO, BigDecimal::add),
            templateCount = costs.count { it.isTemplate },
            templateAmount = costs.filter { it.isTemplate }.mapNotNull { it.amount }.fold(BigDecimal.ZERO, BigDecimal::add),
            odoMin = fuels.minOfOrNull { it.odoRaw }, odoMax = fuels.maxOfOrNull { it.odoRaw },
        )
        return FuelioFile(member, vehicle, fuels, categories, costs, stations, pictures, tripCats, outcomes, sections.map { it.name }, fuelCodes, fullCodes, totals, trips)
    }

    private fun geoPair(lat: BigDecimal?, lon: BigDecimal?, warnings: MutableList<String>): Pair<Double, Double>? {
        if (lat == null && lon == null) return null
        if (lat == null || lon == null) { warnings += "GEO_INCOMPLETE"; return null }
        val a = lat.toDouble(); val o = lon.toDouble()
        if (a == 0.0 && o == 0.0) return null // 0,0 is a known "no location" placeholder; raw preserved in provenance
        if (a !in -90.0..90.0 || o !in -180.0..180.0) { warnings += "GEO_OUT_OF_RANGE"; return null }
        return a to o
    }

    private fun mapVehicle(
        sections: List<SourceSection>, log: SourceSection?,
        outcome: (SourceSection, SourceRow, RowStatus, String?, String?, String?, List<String>) -> Unit,
    ): StagedVehicle? {
        var result: StagedVehicle? = null
        sections.forEach { s ->
            s.rows.forEachIndexed { i, r ->
                if (i > 0 || result != null) { outcome(s, r, RowStatus.CONFLICT, "MULTIPLE_VEHICLE_ROWS_IN_FILE", "VEHICLE", null, emptyList()); return@forEachIndexed }
                val warnings = mutableListOf<String>()
                val name = r.get("name")?.trim().orEmpty().ifEmpty { warnings += "NAME_MISSING"; "Imported vehicle" }
                val yearRaw = r.get("year")?.trim().orEmpty()
                val year = yearRaw.toIntOrNull()?.takeIf { it in 1885..2100 }
                if (yearRaw.isNotEmpty() && year == null) warnings += "INVALID_YEAR:$yearRaw"
                val odoHeader = log?.headers?.firstOrNull { FuelioHeaders.base(it) == "odo" }
                val fuelHeader = log?.headers?.firstOrNull { FuelioHeaders.base(it) == "fuel" }
                val dist = options.distanceUnitOverride ?: SourceValues.distanceUnitFromText(FuelioHeaders.unitSuffix(odoHeader))
                    ?: when (r.get("distunit")?.trim()) { "0" -> DistanceUnit.KM; "1" -> DistanceUnit.MI; else -> { warnings += "DISTANCE_UNIT_ASSUMED_KM"; DistanceUnit.KM } }
                val headerDist = SourceValues.distanceUnitFromText(FuelioHeaders.unitSuffix(odoHeader))
                val codeDist = when (r.get("distunit")?.trim()) { "0" -> DistanceUnit.KM; "1" -> DistanceUnit.MI; else -> null }
                if (headerDist != null && codeDist != null && headerDist != codeDist) warnings += "DISTANCE_UNIT_HEADER_CODE_MISMATCH"
                val qty = options.quantityUnitOverride ?: SourceValues.quantityUnitFromText(FuelioHeaders.unitSuffix(fuelHeader))
                    ?: when (r.get("fuelunit")?.trim()) { "0" -> QuantityUnit.L; "1" -> QuantityUnit.US_GAL; else -> { warnings += "FUEL_UNIT_ASSUMED_L"; QuantityUnit.L } }
                val tankCount = r.get("tankcount")?.trim()?.toIntOrNull()?.coerceIn(1, 4) ?: 1
                val tanks = (1..tankCount).map { slot ->
                    val code = r.get("tank${slot}type")?.trim()?.ifEmpty { null }
                    val capRaw = r.get("tank${slot}capacity")?.trim()?.ifEmpty { null }
                    val cap = (SourceValues.decimal(capRaw, options.decimalComma) as? SourceValues.Parsed.Value)?.v?.takeIf { it.signum() > 0 }
                    val unit = if (slot == 2) SourceValues.quantityUnitFromText(r.get("fuelunittank2")) ?: when (r.get("fuelunittank2")?.trim()) { "0" -> QuantityUnit.L; "1" -> QuantityUnit.US_GAL; null, "" -> qty; else -> { warnings += "TANK2_UNIT_UNMAPPED"; qty } } else qty
                    val fam = code?.let { options.fuelCodeMap[it] ?: FuelioFuelCodes.familyForCode(it) } ?: options.defaultFuelFamily
                    StagedTank(slot, code, fam, cap, unit, capRaw)
                }
                val guid = r.get("guid")?.trim().orEmpty()
                result = StagedVehicle(
                    sourceKey = if (guid.isNotEmpty()) "vehicle:guid:$guid" else "vehicle:name:$name",
                    name = name, description = r.get("description")?.ifBlank { null }, make = r.get("make")?.ifBlank { null }, model = r.get("model")?.ifBlank { null },
                    year = year, vin = r.get("vin")?.ifBlank { null }, plate = r.get("plate")?.ifBlank { null }, insurance = r.get("insurance")?.ifBlank { null },
                    active = r.get("active")?.trim() != "0", distanceUnit = dist, quantityUnit = qty, consumptionRaw = r.get("consumptionunit")?.trim(),
                    dateFormat = r.get("importcsvdateformat")?.trim()?.ifEmpty { null } ?: "yyyy-MM-dd", tanks = tanks, warnings = warnings,
                )
                outcome(s, r, RowStatus.READY, null, "VEHICLE", result!!.sourceKey, warnings)
            }
        }
        return result
    }
}
