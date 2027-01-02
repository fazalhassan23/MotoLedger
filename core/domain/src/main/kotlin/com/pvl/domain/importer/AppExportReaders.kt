package com.pvl.domain.importer

import com.pvl.domain.DistanceUnit
import com.pvl.domain.FillKind
import com.pvl.domain.FuelFamily
import com.pvl.domain.QuantityUnit
import com.pvl.domain.csv.CsvRecord
import com.pvl.domain.fuelio.DateOrder
import com.pvl.domain.fuelio.FuelioFile
import com.pvl.domain.fuelio.PriceMeaning
import com.pvl.domain.fuelio.SourceValues
import com.pvl.domain.fuelio.TimePrecision
import java.math.BigDecimal

/** Vehicles found in one export file, in the order they appear. */
class ExportFile(private val fileName: String, val context: ImportContext) {
    private val vehicles = linkedMapOf<String?, VehicleStaging>()
    private val suggestedName = fileName.substringAfterLast('/').substringBeforeLast('.').replace(Regex("[_-]+"), " ").trim().ifEmpty { "Imported vehicle" }

    fun vehicle(name: String?): VehicleStaging = vehicles.getOrPut(name) { VehicleStaging(context, name, suggestedName) }

    fun build(): List<FuelioFile> {
        val used = vehicles.values.filter { !it.isEmpty || it.name != null }
        return used.map { v -> v.build(if (used.size == 1) fileName else "$fileName · ${v.name ?: suggestedName}") }
    }
}

/** Reads the export of one app. [read] returns false when the file is not that app's. */
internal fun interface AppExportReader {
    fun read(records: List<CsvRecord>, delimiter: Char, out: ExportFile): Boolean
}

private fun distanceUnit(text: String?): DistanceUnit? = SourceValues.distanceUnitFromText(text?.trim(' ', '.'))

/** A gallon that does not say whose it is stays null: US and UK gallons differ by a fifth. */
private fun volumeUnit(text: String?): QuantityUnit? {
    val words = Regex("[a-z]+").findAll(text?.lowercase().orEmpty()).map { it.value }.toSet()
    return when {
        words.any { it in setOf("l", "litre", "litres", "liter", "liters", "litro", "litros") } -> QuantityUnit.L
        words.none { it.startsWith("gal") } -> null
        "us" in words -> QuantityUnit.US_GAL
        words.any { it in setOf("uk", "imp", "imperial") } -> QuantityUnit.UK_GAL
        else -> null
    }
}

private fun joinNotes(vararg parts: String?): String? = parts.filterNotNull().distinct().joinToString(" — ").ifEmpty { null }

/**
 * Drivvo: "##Refuelling", "##Expense" and "##Service" tables (one "#" in the web export). Tables are
 * recognised by their columns because titles are translated. English and Portuguese are supported.
 */
internal val drivvoReader = AppExportReader { records, delimiter, out ->
    val tables = SourceTable.split(records) { t -> t.takeIf { it.startsWith("#") }?.trimStart('#')?.trim() }
    val volume = arrayOf("volume")
    val full = arrayOf("filled tank completely", "completou o tanque")
    val expenseType = arrayOf("type of expense", "tipo de despesa")
    val serviceType = arrayOf("type of service", "tipo de servico")
    fun SourceTable.isFuel() = has(*volume) && has(*full)
    fun SourceTable.isCost() = has(*expenseType) || has(*serviceType)
    if (tables.none { it.isFuel() || it.isCost() }) return@AppExportReader false

    val vehicleName = arrayOf("vehicle name", "veiculo", "vehicle")
    val odometer = arrayOf("odometer", "odometro")
    val date = arrayOf("date", "data")
    val total = arrayOf("total cost", "valor total")
    val notes = arrayOf("notes", "observacao")
    val moneyTables = tables.filter { it.isFuel() || it.isCost() }
    val style = ImportValues.detectStyle(
        moneyTables.asSequence().flatMap { t -> t.cells(t.column(*total)) + t.cells(t.column(*volume)) + t.cells(t.column(*odometer)) },
        commaHint = delimiter == ';' || out.context.options.decimalComma,
    )
    val order = out.context.dateOrder(moneyTables.asSequence().flatMap { it.cells(it.column(*date)) })

    for (t in tables) {
        if (t.header.isEmpty()) continue
        val distance = t.column(*odometer)?.let { distanceUnit(t.unitOf(it)) ?: if (t.rows.isEmpty()) null else out.context.askDistanceUnit() } ?: DistanceUnit.KM
        fun name(r: SourceTable.Row) = r[t.column(*vehicleName)]
        when {
            t.has("manufacturer") && t.has("vehicle name") -> t.rows.forEach { r ->
                out.vehicle(name(r)).apply {
                    make = r[t.column("manufacturer")]
                    model = r[t.column("model")]
                    plate = r[t.column("license plate")]
                    year = r[t.column("year")]?.toIntOrNull()
                    vin = r[t.column("vin")]
                    description = r[t.column("notes")]
                    kindHint = r[t.column("vehicle type")]
                    active = ImportValues.flag(r[t.column("active")]) != false
                    archive(t, r, "VEHICLE_DETAILS")
                }
            }
            t.isFuel() -> {
                val priceColumn = t.header.indexOfFirst { h -> ImportValues.fold(h).let { it.startsWith("price /") || it.startsWith("preco /") } }
                val priceUnit = t.header.getOrNull(priceColumn)?.substringAfter('/')
                val liquid = volumeUnit(priceUnit) ?: if (t.rows.isEmpty()) QuantityUnit.L else out.context.askVolumeUnit()
                val firstFuel = t.column("fuel", "combustivel")
                val firstFull = t.column(*full)
                t.rows.forEach { r ->
                    val common = FuelDraft(
                        at = ImportValues.dateTime(r[t.column(*date)], order),
                        odometer = ImportValues.number(r[t.column(*odometer)], style), odometerUnit = distance,
                        quantity = null, unit = liquid, family = out.context.options.defaultFuelFamily,
                        station = r[t.column("petrol station", "gas station", "posto de combustivel")], notes = r[t.column(*notes)],
                    )
                    fun draft(fuel: Int?, price: Int, sum: Int?, qty: Int?, filled: Int?): FuelDraft {
                        val charged = fuel == firstFuel && r[t.column("charging type", "charge type", "tipo de recarga")] != null
                        val family = if (charged) FuelFamily.ELECTRIC else ImportValues.fuelFamily(r[fuel]) ?: common.family
                        return common.copy(
                            quantity = ImportValues.number(r[qty], style), unit = QuantityUnit.defaultFor(family.dimension, liquid), family = family,
                            paid = ImportValues.number(r[sum], style), unitPrice = ImportValues.number(r[price], style),
                            fill = if (ImportValues.flag(r[filled]) == false) FillKind.PARTIAL else FillKind.FULL,
                        )
                    }
                    out.vehicle(name(r)).fuel(t, r, draft(firstFuel, priceColumn, t.column(*total), t.column(*volume), firstFull))
                    // The second and third fuel repeat the same four columns after their name.
                    listOf(arrayOf("second fuel", "segundo combustivel") to "fuel 2", arrayOf("third fuel", "terceiro combustivel") to "fuel 3").forEach { (names, label) ->
                        val i = t.column(*names) ?: return@forEach
                        val extra = draft(i, i + 1, i + 2, i + 3, i + 4)
                        if ((extra.quantity?.signum() ?: 0) > 0) out.vehicle(name(r)).fuel(t, r, extra, "${t.name} ($label)")
                    }
                }
            }
            t.isCost() -> {
                val service = t.has(*serviceType)
                t.rows.forEach { r ->
                    val type = r[t.column(*(if (service) serviceType else expenseType))]
                    out.vehicle(name(r)).cost(
                        t, r,
                        CostDraft(
                            at = ImportValues.dateTime(r[t.column(*date)], order),
                            odometer = ImportValues.number(r[t.column(*odometer)], style), odometerUnit = distance,
                            title = type ?: if (service) "Service" else "Expense",
                            category = ImportValues.costCategory(type) ?: if (service) "Service" else type ?: "Other",
                            amount = ImportValues.number(r[t.column(*total)], style),
                            notes = joinNotes(r[t.column("title", "titulo")], r[t.column("service location", "expense location", "local do servico", "local da despesa")], r[t.column(*notes)]),
                        ),
                    )
                }
            }
            else -> t.rows.forEach { r -> out.vehicle(name(r)).archive(t, r, "SECTION_NOT_SUPPORTED") }
        }
    }
    true
}

/** Fuelly: one table for all vehicles, price per unit. The economy column's name tells US from UK gallons. */
internal val fuellyReader = AppExportReader { records, delimiter, out ->
    val t = SourceTable.of("Fuel-ups", records)
    val date = t.column("fuelup_date", "fuelup date") ?: return@AppExportReader false
    if (!t.has("gallons", "litres", "liters")) return@AppExportReader false
    val order = out.context.dateOrder(t.cells(date), documented = DateOrder.MONTH_FIRST)
    val quantity = t.column("gallons", "litres", "liters")
    val style = ImportValues.detectStyle(
        t.cells(quantity) + t.cells(t.column("price")) + t.cells(t.column("odometer")), commaHint = delimiter == ';',
    )
    val distance = when {
        t.has("km", "l/100km", "km/l") -> DistanceUnit.KM
        t.has("miles", "mpg", "uk mpg") -> DistanceUnit.MI
        t.rows.isEmpty() -> DistanceUnit.KM
        else -> out.context.askDistanceUnit()
    }
    val unit = when {
        !t.has("gallons") -> QuantityUnit.L
        t.has("uk mpg") -> QuantityUnit.UK_GAL
        t.has("mpg") -> QuantityUnit.US_GAL
        else -> out.context.askVolumeUnit()
    }
    t.rows.forEach { r ->
        val vehicle = out.vehicle(r[t.column("car_name", "name")])
        vehicle.model = vehicle.model ?: r[t.column("model")]
        vehicle.fuel(
            t, r,
            FuelDraft(
                at = ImportValues.dateTime(r[date], order),
                odometer = ImportValues.number(r[t.column("odometer")], style), odometerUnit = distance,
                quantity = ImportValues.number(r[quantity], style), unit = unit, family = out.context.options.defaultFuelFamily,
                paid = ImportValues.number(r[t.column("total_cost", "total cost", "total")], style), unitPrice = ImportValues.number(r[t.column("price")], style),
                fill = if (ImportValues.flag(r[t.column("partial_fuelup")]) == true) FillKind.PARTIAL else FillKind.FULL,
                missed = ImportValues.flag(r[t.column("missed_fuelup")]) == true,
                latitude = ImportValues.number(r[t.column("latitude")], NumberStyle.DOT), longitude = ImportValues.number(r[t.column("longitude")], NumberStyle.DOT),
                station = r[t.column("brand")], notes = joinNotes(r[t.column("notes")], r[t.column("tags")]),
            ),
        )
    }
    true
}

/** aCar "records" CSV: titled tables, amounts with currency signs, and the date pattern in a Metadata table. */
internal val acarReader = AppExportReader { records, _, out ->
    val titles = setOf("Metadata", "Vehicles", "Fill-Up Records", "Event Records", "Trip Records")
    val tables = SourceTable.split(records) { it.takeIf(titles::contains) }.associateBy { it.name }
    val fills = tables["Fill-Up Records"]
    val events = tables["Event Records"]
    if (fills?.has("odometer reading") != true && events?.has("odometer reading") != true) return@AppExportReader false

    val dates = tables.values.asSequence().flatMap { it.cells(it.column("date")) + it.cells(it.column("start date")) }
    val pattern = tables["Metadata"]?.let { m -> m.rows.firstOrNull()?.get(m.column("date format")) }
    val order = when {
        pattern == null || !pattern.contains('d') || !pattern.contains('M') -> out.context.dateOrder(dates)
        pattern.indexOf('d') < pattern.indexOf('M') -> DateOrder.DAY_FIRST
        else -> DateOrder.MONTH_FIRST
    }
    val style = ImportValues.detectStyle(
        listOfNotNull(fills, events).asSequence().flatMap { it.cells(it.column("total cost")) + it.cells(it.column("volume")) + it.cells(it.column("odometer reading")) },
        commaHint = out.context.options.decimalComma,
    )
    fun at(t: SourceTable, r: SourceTable.Row, dateColumn: String, timeColumn: String): Moment? {
        val day = ImportValues.dateTime(r[t.column(dateColumn)], order) ?: return null
        val time = ImportValues.time(r[t.column(timeColumn)]) ?: return day
        return day.first.toLocalDate().atTime(time.first) to time.second
    }
    fun distance(t: SourceTable, r: SourceTable.Row) = distanceUnit(r[t.column("distance unit")]?.lowercase()?.removeSuffix("s")) ?: out.context.askDistanceUnit()
    val families = mutableMapOf<String?, FuelFamily>()

    tables["Vehicles"]?.let { t ->
        t.rows.forEach { r ->
            val name = r[t.column("name")]
            ImportValues.fuelFamily(r[t.column("engine")])?.let { families[name] = it }
            out.vehicle(name).apply {
                make = r[t.column("make")]
                model = joinNotes(r[t.column("model")], r[t.column("submodel")])?.replace(" — ", " ")
                year = r[t.column("year")]?.toIntOrNull()
                vin = r[t.column("vin")]
                plate = r[t.column("license plate")]
                insurance = r[t.column("insurance policy")]
                description = r[t.column("notes")]
                kindHint = r[t.column("type")]
                active = ImportValues.flag(r[t.column("active")]) != false
                tankCapacity = ImportValues.number(r[t.column("fuel tank capacity")], style)
                volumeUnit = volumeUnit(r[t.column("volume unit")])
                distanceUnit = distanceUnit(r[t.column("distance unit")]?.replace("KILOMETER", "km"))
                archive(t, r, "VEHICLE_DETAILS")
            }
        }
    }
    fills?.let { t ->
        t.rows.forEach { r ->
            val name = r[t.column("vehicle")]
            val family = ImportValues.fuelFamily(r[t.column("fuel category")]) ?: ImportValues.fuelFamily(r[t.column("fuel type")]) ?: families[name] ?: out.context.options.defaultFuelFamily
            val liquid = volumeUnit(r[t.column("volume unit")]) ?: SourceValues.quantityUnitFromText(r[t.column("volume unit")]?.takeUnless { "gal" in it.lowercase() })
            val unit = liquid ?: out.context.askVolumeUnit()
            out.vehicle(name).fuel(
                t, r,
                FuelDraft(
                    at = at(t, r, "date", "time"),
                    odometer = ImportValues.number(r[t.column("odometer reading")], style), odometerUnit = distance(t, r),
                    quantity = ImportValues.number(r[t.column("volume")], style), unit = unit,
                    family = if (family.dimension == unit.dimension) family else familyFor(unit, out.context.options.defaultFuelFamily),
                    paid = ImportValues.number(r[t.column("total cost")], style), unitPrice = ImportValues.number(r[t.column("price per unit")], style),
                    fill = if (ImportValues.flag(r[t.column("partial fill-up?")]) == true) FillKind.PARTIAL else FillKind.FULL,
                    missed = ImportValues.flag(r[t.column("previously missed fill-ups?")]) == true,
                    latitude = ImportValues.number(r[t.column("place latitude")] ?: r[t.column("device latitude")], NumberStyle.DOT),
                    longitude = ImportValues.number(r[t.column("place longitude")] ?: r[t.column("device longitude")], NumberStyle.DOT),
                    station = r[t.column("fuel brand")] ?: r[t.column("fueling station address")], city = r[t.column("place city")],
                    notes = joinNotes(r[t.column("notes")], r[t.column("tags")]),
                ),
            )
        }
    }
    events?.let { t ->
        t.rows.forEach { r ->
            val vehicle = out.vehicle(r[t.column("vehicle")])
            val type = r[t.column("type")] ?: "Expense"
            val parts = r[t.column("sub types")]
            val amount = ImportValues.number(r[t.column("total cost")], style)
            val moment = at(t, r, "date", "time")
            when (type.lowercase()) {
                "purchased", "sold" -> vehicle.ownership(t, r, amount, moment, sale = type.equals("sold", ignoreCase = true))
                "note" -> vehicle.archive(t, r, "NOTE_WITHOUT_COST")
                else -> {
                    val service = type.equals("service", ignoreCase = true)
                    val single = parts?.takeIf { ',' !in it }
                    vehicle.cost(
                        t, r,
                        CostDraft(
                            at = moment, odometer = ImportValues.number(r[t.column("odometer reading")], style), odometerUnit = distance(t, r),
                            title = parts ?: type, amount = amount,
                            category = if (service) ImportValues.costCategory(single) ?: "Service"
                            else ImportValues.costCategory(parts) ?: single ?: "Other",
                            notes = joinNotes(r[t.column("place name")], r[t.column("notes")], r[t.column("tags")]),
                        ),
                    )
                }
            }
        }
    }
    tables["Trip Records"]?.let { t ->
        t.rows.forEach { r ->
            out.vehicle(r[t.column("vehicle")]).trip(
                t, r,
                TripDraft(
                    start = at(t, r, "start date", "start time"), end = at(t, r, "end date", "end time"),
                    startOdometer = ImportValues.number(r[t.column("start odometer reading")], style), endOdometer = ImportValues.number(r[t.column("end odometer reading")], style),
                    distance = ImportValues.number(r[t.column("distance")], style), unit = distance(t, r),
                    title = r[t.column("purpose")] ?: r[t.column("type")], from = r[t.column("start location")], to = r[t.column("end location")],
                    notes = joinNotes(r[t.column("client")], r[t.column("notes")]),
                ),
            )
        }
    }
    true
}

private fun familyFor(unit: QuantityUnit, default: FuelFamily): FuelFamily = when (unit) {
    QuantityUnit.KWH -> FuelFamily.ELECTRIC
    QuantityUnit.KG -> FuelFamily.CNG_KG
    QuantityUnit.M3 -> FuelFamily.CNG
    else -> default.takeIf { it.dimension == unit.dimension } ?: FuelFamily.PETROL
}

/** Simply Auto: one table for every record type (0 fuel, 1 service, 2 expense) that names no units. */
internal val simplyAutoReader = AppExportReader { records, delimiter, out ->
    val headed = SourceTable.of("Records", records)
    if (!headed.hasAll("record type", "missed fill up", "total cost", "qty")) return@AppExportReader false
    // The last column is written without quotes, so its commas spill into extra cells.
    val t = SourceTable(headed.name, headed.header, headed.rows.map { r ->
        val width = headed.header.size
        if (r.cells.size <= width) r
        else SourceTable.Row(r.recordNo, r.cells.take(width - 1) + r.cells.drop(width - 1).joinToString(",").trim(','))
    })
    val distance = out.context.askDistanceUnit()
    val unit = out.context.askVolumeUnit()
    val style = ImportValues.detectStyle(t.cells(t.column("total cost")) + t.cells(t.column("qty")) + t.cells(t.column("odometer")), commaHint = delimiter == ';')
    t.rows.forEach { r ->
        val vehicle = out.vehicle(r[t.column("vehicle id")])
        val at = listOf("year", "month", "day").map { r[t.column(it)] }.takeIf { parts -> parts.all { it != null } }
            ?.let { ImportValues.dateTime(it.joinToString("-"), DateOrder.DAY_FIRST) }
        val odometer = ImportValues.number(r[t.column("odometer")], style)
        val total = ImportValues.number(r[t.column("total cost")], style)
        val description = r[t.column("record desc")]
        val type = r[t.column("record type")]
        when (type) {
            "0" -> vehicle.fuel(
                t, r,
                FuelDraft(
                    at = at, odometer = odometer, odometerUnit = distance,
                    quantity = ImportValues.number(r[t.column("qty")], style), unit = unit, family = out.context.options.defaultFuelFamily, paid = total,
                    fill = if (ImportValues.flag(r[t.column("partial tank")]) == true) FillKind.PARTIAL else FillKind.FULL,
                    missed = ImportValues.flag(r[t.column("missed fill up")]) == true,
                    latitude = ImportValues.number(r[t.column("latitude")], NumberStyle.DOT), longitude = ImportValues.number(r[t.column("longitude")], NumberStyle.DOT),
                    station = r[t.column("filling station")] ?: r[t.column("fuel brand")], notes = r[t.column("notes")], id = r[t.column("row id")],
                ),
            )
            "1", "2" -> vehicle.cost(
                t, r,
                CostDraft(
                    at = at, odometer = odometer, odometerUnit = distance, title = description ?: if (type == "1") "Service" else "Expense",
                    category = description?.takeIf { ',' !in it }?.let { ImportValues.costCategory(it) ?: it.takeIf { type == "2" } } ?: if (type == "1") "Service" else "Other",
                    amount = total, notes = joinNotes(r[t.column("filling station")], r[t.column("notes")]), id = r[t.column("row id")],
                ),
            )
            else -> vehicle.archive(t, r, "RECORD_TYPE_NOT_SUPPORTED")
        }
    }
    true
}

/**
 * Spritmonitor writes fuelings and costs to separate files, both without the vehicle's name. Files with
 * translated headers are read by column position, which is the same in every language.
 */
internal val spritmonitorReader = AppExportReader { records, delimiter, out ->
    val fuelHeader = listOf("date", "odometer", "trip", "quantity", "total price", "currency", "type", "tires", "roads", "driving style", "fuel", "note",
        "consumption", "bc-consumption", "bc-quantity", "bc-speed", "company", "country", "area", "location")
    val costHeader = listOf("date", "odometer", "cost type", "total price", "currency", "note")
    val source = SourceTable.of("Fuelings", records)
    val first = records.drop(1).firstOrNull()?.fields.orEmpty()
    fun currencyAt(i: Int) = first.getOrNull(i)?.trim()?.matches(Regex("[A-Za-z]{3}")) == true
    val dotted = delimiter == ';' && first.firstOrNull()?.trim()?.matches(Regex("\\d{1,2}\\.\\d{1,2}\\.\\d{4}")) == true
    val t = when {
        source.hasAll("date", "odometer", "quantity", "total price", "currency", "type") -> source
        source.hasAll("date", "odometer", "cost type", "total price", "currency") -> source
        dotted && source.header.size >= 11 && currencyAt(5) -> SourceTable("Fuelings", fuelHeader.take(source.header.size), source.rows)
        dotted && source.header.size in 5..8 && currencyAt(4) -> SourceTable("Costs", costHeader.take(source.header.size), source.rows)
        else -> return@AppExportReader false
    }
    val order = out.context.dateOrder(t.cells(t.column("date")), documented = DateOrder.DAY_FIRST)
    val style = ImportValues.detectStyle(t.cells(t.column("total price")) + t.cells(t.column("odometer")) + t.cells(t.column("quantity")), commaHint = delimiter == ';')
    val currencies = t.cells(t.column("currency")).mapNotNull { ImportValues.text(it)?.uppercase() }.groupingBy { it }.eachCount()
    val main = currencies.maxByOrNull { it.value }?.key
    out.context.currency = main
    if (currencies.size > 1) out.context.notices += ImportNotice.MIXED_CURRENCY
    out.context.notices += ImportNotice.METRIC_ASSUMED
    val vehicle = out.vehicle(null)
    t.rows.forEach { r ->
        val at = ImportValues.dateTime(r[t.column("date")], order)
        val odometer = ImportValues.number(r[t.column("odometer")], style)
        val price = ImportValues.number(r[t.column("total price")], style)
        val currency = r[t.column("currency")]?.uppercase() ?: main
        val note = r[t.column("note")]
        if (t.has("cost type")) {
            val raw = r[t.column("cost type")]
            val type = raw?.toIntOrNull()?.let(SPRITMONITOR_COST_TYPES::getOrNull) ?: raw ?: "Other"
            when {
                currency != main -> vehicle.invalid(t, r, "currency:DIFFERS_FROM_$main", "COST")
                ImportValues.fold(type) in setOf("purchase price", "kaufpreis") -> vehicle.ownership(t, r, price, at, sale = false)
                else -> vehicle.cost(t, r, CostDraft(at, odometer, DistanceUnit.KM, note?.takeIf { it.equals(type, ignoreCase = true) } ?: type, ImportValues.costCategory(type) ?: type, price,
                    income = type.equals("refund", ignoreCase = true), notes = note?.takeUnless { it.equals(type, ignoreCase = true) }))
            }
            return@forEach
        }
        val code = r[t.column("fuel")]?.toIntOrNull()
        if (code == 21) {
            if (currency != main) vehicle.invalid(t, r, "currency:DIFFERS_FROM_$main", "COST")
            else vehicle.cost(t, r, CostDraft(at, odometer, DistanceUnit.KM, "AdBlue", "Other", price, notes = note))
            return@forEach
        }
        val family = when (code) {
            1, 2, 3, 4, 25 -> FuelFamily.DIESEL
            6, 7, 8, 9, 16, 18, 20, 22 -> FuelFamily.PETROL
            12 -> FuelFamily.LPG
            13, 14 -> FuelFamily.CNG_KG
            15 -> FuelFamily.ETHANOL
            19, 24 -> FuelFamily.ELECTRIC
            23 -> FuelFamily.HYDROGEN
            else -> out.context.options.defaultFuelFamily
        }
        val type = r[t.column("type")]?.toIntOrNull()
        vehicle.fuel(
            t, r,
            FuelDraft(
                at = at, odometer = odometer, odometerUnit = DistanceUnit.KM,
                quantity = ImportValues.number(r[t.column("quantity")], style), unit = QuantityUnit.defaultFor(family.dimension), family = family,
                paid = price.takeIf { currency == main },
                // 0 marks a fueling the site leaves out of its averages, so it must not anchor one here either.
                fill = when (type) { 2 -> FillKind.PARTIAL; 0 -> FillKind.UNKNOWN; else -> FillKind.FULL },
                missed = type == 0, station = r[t.column("company")], city = r[t.column("location")] ?: r[t.column("area")],
                notes = joinNotes(note, price?.takeIf { currency != main }?.let { "Paid ${it.toPlainString()} $currency" }),
            ),
        )
    }
    true
}

/** Spritmonitor's numbered cost types; the index is the code. */
private val SPRITMONITOR_COST_TYPES = listOf(
    null, "Maintenance", "Repair", "Change tires", "Change oil", "Insurance", "Tax", "Inspection", "Tuning", "Accessories", "Purchase price",
    "Miscellaneous", "Care", "Payment", "Registration", "Financing", "Refund", "Fine", "Parking", "Toll", "Spare parts",
)

/** Road Trip (iOS): one vehicle per file in titled tables. */
internal val roadTripReader = AppExportReader { records, delimiter, out ->
    if (records.firstOrNull()?.fields?.first()?.startsWith("ROAD TRIP CSV") != true) return@AppExportReader false
    val tables = SourceTable.split(records) { t -> t.takeIf { it.length > 3 && it == it.uppercase() && it.all { c -> c.isLetter() || c == ' ' } } }.associateBy { it.name }
    val fills = tables["FUEL RECORDS"]?.takeIf { it.has("fill amount") } ?: return@AppExportReader false
    val order = out.context.dateOrder(fills.cells(fills.column("date")))
    val distance = distanceUnit(fills.unitOf(fills.column("odometer"))) ?: out.context.askDistanceUnit()
    val style = ImportValues.detectStyle(fills.cells(fills.column("fill amount")) + fills.cells(fills.column("total price")), commaHint = delimiter == ';')
    val details = tables["VEHICLE"]
    val row = details?.rows?.firstOrNull()
    out.context.currency = row?.get(details.column("home currency"))?.takeIf { it.matches(Regex("[A-Z]{3}")) }
    val vehicle = out.vehicle(row?.get(details.column("name")))
    vehicle.distanceUnit = distance
    if (row != null) vehicle.archive(details, row, "VEHICLE_DETAILS")

    fills.rows.forEach { r ->
        val label = r[fills.column("fill units")]
        val unit = volumeUnit(label) ?: SourceValues.quantityUnitFromText(label?.takeUnless { "gal" in it.lowercase() }) ?: out.context.askVolumeUnit()
        val grade = r[fills.column("octane")]
        val family = ImportValues.fuelFamily(grade)?.takeIf { it.dimension == unit.dimension } ?: familyFor(unit, out.context.options.defaultFuelFamily)
        vehicle.fuel(
            fills, r,
            FuelDraft(
                at = ImportValues.dateTime(r[fills.column("date")], order),
                odometer = ImportValues.number(r[fills.column("odometer")], style), odometerUnit = distance,
                quantity = ImportValues.number(r[fills.column("fill amount")], style), unit = unit, family = family,
                paid = ImportValues.number(r[fills.column("total price")], style), unitPrice = ImportValues.number(r[fills.column("price per unit")], style),
                fill = if (r[fills.column("partial fill")] != null) FillKind.PARTIAL else FillKind.FULL, missed = r[fills.column("reset")] != null,
                latitude = ImportValues.number(r[fills.column("latitude")], style), longitude = ImportValues.number(r[fills.column("longitude")], style),
                station = r[fills.column("location")], notes = joinNotes(r[fills.column("note")], grade), id = r[fills.column("id")],
            ),
        )
    }
    tables["MAINTENANCE RECORDS"]?.let { t ->
        t.rows.forEach { r ->
            val title = r[t.column("description")] ?: r[t.column("type")] ?: "Service"
            val subtype = r[t.column("subtype")]
            vehicle.cost(
                t, r,
                CostDraft(
                    at = ImportValues.dateTime(r[t.column("date")], order), odometer = ImportValues.number(r[t.column("odometer")], style), odometerUnit = distance,
                    title = title, amount = ImportValues.number(r[t.column("cost")], style),
                    category = ImportValues.costCategory(subtype)?.takeIf { it != "Service" } ?: ImportValues.costCategory(title)
                        ?: if (r[t.column("type")].equals("service", ignoreCase = true)) "Service" else "Other",
                    notes = joinNotes(r[t.column("location")], r[t.column("note")]), id = r[t.column("id")],
                ),
            )
        }
    }
    tables["ROAD TRIPS"]?.let { t ->
        t.rows.forEach { r ->
            vehicle.trip(
                t, r,
                TripDraft(
                    start = ImportValues.dateTime(r[t.column("start date")], order), end = ImportValues.dateTime(r[t.column("end date")], order),
                    startOdometer = ImportValues.number(r[t.column("start odometer")], style), endOdometer = ImportValues.number(r[t.column("end odometer")], style),
                    distance = ImportValues.number(r[t.column("distance")], style), unit = distance, title = r[t.column("name")], notes = r[t.column("note")], id = r[t.column("id")],
                ),
            )
        }
    }
    tables["VALUATIONS"]?.let { t ->
        t.rows.forEach { r ->
            if (r[t.column("type")].equals("purchase", ignoreCase = true)) {
                vehicle.ownership(t, r, ImportValues.number(r[t.column("price")], style), ImportValues.dateTime(r[t.column("date")], order), sale = false)
            } else vehicle.archive(t, r, "SECTION_NOT_SUPPORTED")
        }
    }
    val known = setOf("FUEL RECORDS", "MAINTENANCE RECORDS", "ROAD TRIPS", "VEHICLE", "VALUATIONS")
    tables.values.filter { it.name !in known }.forEach { t -> t.rows.forEach { vehicle.archive(t, it, "SECTION_NOT_SUPPORTED") } }
    true
}

/** Any other single table with a date, an odometer and a quantity column, such as a LubeLogger export or a spreadsheet. */
internal val genericReader = AppExportReader { records, delimiter, out ->
    val date = arrayOf("date", "datetime", "date time", "fill date", "datum", "data", "fecha")
    val odometer = arrayOf("odometer", "odometer reading", "odo", "mileage", "odometer_km", "odometer_mi", "odometro", "kilometerstand", "kilometer", "km")
    val quantity = arrayOf("litres", "liters", "gallons", "quantity", "qty", "volume", "fuel volume", "fuelconsumed", "fuel consumed", "fuel amount", "amount of fuel",
        "fuel quantity", "quantity_l", "kwh", "energy", "liter", "menge", "litros", "fuel")
    val start = (0 until minOf(HEADER_SEARCH_ROWS, records.size)).firstOrNull { i ->
        val h = SourceTable.of("", records.subList(i, i + 1))
        h.has(*date) && h.has(*odometer) && h.has(*quantity)
    } ?: return@AppExportReader false
    val t = SourceTable.of("Fill-ups", records.drop(start))
    val dateColumn = t.column(*date)
    val odoColumn = t.column(*odometer)
    val quantityColumn = t.column(*quantity)
    val totalColumn = t.column("total", "total cost", "total_cost", "totalcost", "total price", "total_price", "total paid", "cost", "paid", "amount", "gesamtpreis", "betrag", "valor total")
    val unitPriceColumn = t.column("price per litre", "price per liter", "price per gallon", "price per unit", "price_per_l", "price/l", "price / l", "unit price", "volumeprice", "rate")
    val priceColumn = t.column("price", "fuel price", "preis").takeIf { totalColumn == null && unitPriceColumn == null }
    val fullColumn = t.column("full", "full tank", "is_full", "isfilltofull", "filled up", "full fill", "tank full", "voll")
    val partialColumn = t.column("partial", "partial fill", "partial_fill", "partial_fuelup", "partial tank")

    val header = t.header.map(ImportValues::fold)
    val quantityName = header[quantityColumn!!]
    val distance = distanceUnit(t.unitOf(odoColumn)) ?: when {
        header[odoColumn!!].let { it == "km" || it == "odometer_km" || it.startsWith("kilomet") } -> DistanceUnit.KM
        header[odoColumn] == "odometer_mi" -> DistanceUnit.MI
        else -> out.context.askDistanceUnit()
    }
    val electric = quantityName.contains("kwh") || quantityName == "energy"
    val volume = when {
        electric -> QuantityUnit.KWH
        else -> volumeUnit(t.unitOf(quantityColumn)) ?: volumeUnit(quantityName.replace('_', ' ')) ?: out.context.askVolumeUnit()
    }
    val style = ImportValues.detectStyle(t.cells(quantityColumn) + t.cells(totalColumn) + t.cells(unitPriceColumn) + t.cells(priceColumn) + t.cells(odoColumn),
        commaHint = delimiter == ';' || out.context.options.decimalComma)
    val order = out.context.dateOrder(t.cells(dateColumn))
    if (priceColumn != null) out.context.questions += ImportQuestion.PRICE_MEANING
    val priceIsTotal = out.context.options.priceMeaning != PriceMeaning.PER_UNIT
    t.rows.forEach { r ->
        val price = ImportValues.number(r[priceColumn], style)
        val family = if (electric) FuelFamily.ELECTRIC else ImportValues.fuelFamily(r[t.column("fuel type", "fuel_type", "fueltype", "type of fuel")]) ?: out.context.options.defaultFuelFamily
        val day = ImportValues.dateTime(r[dateColumn], order)
        val time = if (day?.second == TimePrecision.DATE) ImportValues.time(r[t.column("time", "hora", "uhrzeit")]) else null
        val partial = ImportValues.flag(r[partialColumn]) ?: ImportValues.flag(r[fullColumn])?.not() ?: false
        out.vehicle(r[t.column("vehicle", "vehicle name", "car", "car name", "car_name", "bike", "fahrzeug", "veiculo")]).fuel(
            t, r,
            FuelDraft(
                at = if (day != null && time != null) day.first.toLocalDate().atTime(time.first) to time.second else day,
                odometer = ImportValues.number(r[odoColumn], style), odometerUnit = distance,
                quantity = ImportValues.number(r[quantityColumn], style), unit = if (electric) volume else QuantityUnit.defaultFor(family.dimension, volume), family = family,
                paid = ImportValues.number(r[totalColumn], style) ?: price?.takeIf { priceIsTotal },
                unitPrice = ImportValues.number(r[unitPriceColumn], style) ?: price?.takeIf { !priceIsTotal },
                fill = if (partial) FillKind.PARTIAL else FillKind.FULL,
                missed = ImportValues.flag(r[t.column("missed", "missedfuelup", "missed_fuelup", "missed fill up", "missed_previous")]) == true,
                station = r[t.column("station", "fuel station", "gas station", "petrol station", "brand", "tankstelle")], city = r[t.column("city", "location")],
                notes = joinNotes(r[t.column("notes", "note", "comment", "comments", "remarks", "notiz", "bemerkung")], r[t.column("tags")]),
            ),
        )
    }
    true
}

private const val HEADER_SEARCH_ROWS = 10
