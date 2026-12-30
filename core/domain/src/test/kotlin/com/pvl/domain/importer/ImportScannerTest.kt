package com.pvl.domain.importer

import com.pvl.domain.DistanceUnit
import com.pvl.domain.DomainResult
import com.pvl.domain.FillKind
import com.pvl.domain.FuelFamily
import com.pvl.domain.QuantityUnit
import com.pvl.domain.archive.ScannedFuelioArchive
import com.pvl.domain.fuelio.DateOrder
import com.pvl.domain.fuelio.FuelioFile
import com.pvl.domain.fuelio.MappingOptions
import com.pvl.domain.fuelio.PriceMeaning
import com.pvl.domain.fuelio.RowStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Headers follow published exports of each app; the rows are invented. */
class ImportScannerTest {
    private fun ok(result: DomainResult<ScannedFuelioArchive>): ScannedFuelioArchive = (result as DomainResult.Ok).value

    private fun scan(text: String, options: MappingOptions = MappingOptions(), name: String = "export.csv"): ScannedFuelioArchive =
        ok(ImportScanner.scanBytes(name, text.toByteArray(), options))

    private fun assertDecimal(expected: String, actual: BigDecimal?) =
        assertTrue("expected $expected but was $actual", actual != null && BigDecimal(expected).compareTo(actual) == 0)

    /** Every data row must be accounted for, so no record can vanish silently. */
    private fun assertAccounted(expectedRows: Int, files: List<FuelioFile>) =
        assertEquals(expectedRows, files.flatMap { it.outcomes }.map { it.recordNo }.distinct().size)

    private val drivvo = """
        ##Refuelling
        "Odometer (km)","Date","Fuel","Price / L","Total cost","Volume","Filled tank completely","Second fuel","Price / L","Total cost","Volume","Filled tank completely" 2,"Third fuel","Price / L","Total cost","Volume","Filled tank completely" 3,"Fuel efficiency","Distance","Charging type","Battery start (%)","Battery end (%)","Duration (min)","Petrol station","Driver","Reason","Payment method","Notes","Discount"
        "10840.0","2025-03-20 17:40:12","Gasoline","130.5","652.50","5.000","Yes","","0","0","0","No","","0","0","0","No","5,424 L/100km","590.0","","","","","Beta Oil","","","","Weekly, shop","0"
        "10250.0","2025-03-02 08:15:00","Gasoline","130","1300.00","10.000","No","CNG","43","86.00","2.000","Yes","","0","0","0","No","0 L/100km","","","","","","Alpha Fuel","","","","","0"

        ##Expense
        "Odometer (km)","Date","Total cost","Type of expense","Expense location","Driver","Reason","Payment method","Notes","Title","Discount","Instalments","First instalment"
        "0.0","2025-01-10 09:00:00","15","Parking","","","","","Old ticket","","0","",""
        "0.0","2025-01-10 09:00:00","15","Parking","","","","","Old ticket","","0","",""

        ##Service
        "Odometer (km)","Date","Total cost","Type of service","Service location","Driver","Payment method","Notes","Title","Discount","Instalments","First instalment"
        "11500.0","2025-04-10 09:30:00","48","Oil Change","Example Garage","","","First line
        second line","","0","",""

        ##Route
        "Odometer (km)","Date","Origin"
        "11500.0","2025-04-10 09:30:00","Home"
    """.trimIndent()

    @Test fun `drivvo fuels, second fuel, expenses and services`() {
        val s = scan(drivvo)
        assertEquals(ImportSource.DRIVVO, s.source)
        assertTrue(s.questions.isEmpty())
        val f = s.csvFiles.single()
        assertFalse(f.vehicle!!.named)
        assertEquals("export", f.vehicle!!.name)

        assertEquals(3, f.fuels.size)
        val petrol = f.fuels.first { it.fuelFamily == FuelFamily.PETROL }
        assertEquals(LocalDateTime.of(2025, 3, 2, 8, 15), petrol.localDateTime)
        assertDecimal("10", petrol.quantity)
        assertDecimal("1300", petrol.paid)
        assertEquals(FillKind.PARTIAL, petrol.fillKind)
        assertEquals("Alpha Fuel", petrol.stationName)
        val gas = f.fuels.single { it.fuelFamily == FuelFamily.CNG }
        assertEquals(QuantityUnit.M3, gas.quantityUnit)
        assertEquals(2, f.vehicle!!.tanks.size)
        assertTrue(gas.tankSlot != petrol.tankSlot)
        assertEquals("Weekly, shop", f.fuels.last().notes)

        // Two equal parking tickets on one day are two real costs.
        assertEquals(listOf("Parking", "Parking", "Oil Change"), f.costs.map { it.title })
        assertEquals(3, f.costs.map { it.sourceKey }.distinct().size)
        assertNull(f.costs.first().odoRaw)
        assertEquals("Oil", f.categories.single { it.sourceId == f.costs.last().categorySourceId }.name)
        assertEquals("SECTION_NOT_SUPPORTED", f.outcomes.single { it.section == "Route" }.reason)
        assertAccounted(6, s.csvFiles)
    }

    @Test fun `drivvo portuguese headers with decimal commas and a vehicle column`() {
        val s = scan(
            """
            ##Abastecimento
            "Odômetro (km)";"Data";"Combustível";"Preço / L";"Valor total";"Volume";"Completou o tanque";"Posto de combustível";"Observação";"Veiculo"
            "10250";"2025-03-02 08:15";"Etanol";"3,899";"155,96";"40,000";"Sim";"Posto A";"";"Gol"
            "20840";"2025-03-20 17:40";"Gasolina";"5,799";"57,99";"10,000";"Não";"";"";"Moto"
            """.trimIndent()
        )
        assertEquals(ImportSource.DRIVVO, s.source)
        assertEquals(listOf("Gol", "Moto"), s.csvFiles.map { it.vehicle!!.name })
        assertEquals(2, s.csvFiles.map { it.member }.distinct().size)
        val gol = s.csvFiles.first().fuels.single()
        assertDecimal("40", gol.quantity)
        assertDecimal("3.899", gol.unitPrice)
        assertEquals(FuelFamily.ETHANOL, gol.fuelFamily)
        assertEquals(FillKind.PARTIAL, s.csvFiles.last().fuels.single().fillKind)
    }

    @Test fun `drivvo web export reads vehicle details, escapes and asks which gallon`() {
        val s = scan(
            """
            #Vehicle

            "Vehicle Name","Active","Vehicle type","Manufacturer","Model","License plate","Year","Fuel capacity(gal)","Odometer (km)","VIN (Vehicle Identification Number)","Registration ID","Notes",
            "Test Car","Yes","Motorcycle","Examplecar","Model X1","AB 1","2020","45.000","Kilometers (km)","","","",

            #Refueling

            "Vehicle Name","Odometer (km)","Date","Fuel",  "Price / gal",  "Total cost",  "Volume","Filled tank completely","Second fuel","Price / gal","Total cost","Volume","Filled tank completely 2","Gas station","Notes"
            "Test Car","10840","2025-03-20 17:40","Gasoline","1.497","47.90","32.000","Yes","","0","0","0","No","%u010Cista",""
            """.trimIndent()
        )
        val v = s.csvFiles.single().vehicle!!
        assertEquals("Examplecar", v.make)
        assertEquals(2020, v.year)
        assertEquals("Motorcycle", v.kindHint)
        assertEquals("Čista", s.csvFiles.single().fuels.single().stationName)
        assertEquals(setOf(ImportQuestion.VOLUME_UNIT), s.questions)
    }

    @Test fun `fuelly metric export with several vehicles, newest first`() {
        val s = scan(
            """
            car_name, model, l/100km,  odometer, km, litres, price, city_percentage, fuelup_date, date_added, tags, notes, missed_fuelup, partial_fuelup, latitude, longitude, brand
            "My SX4","Suzuki SX4",9.85,222998.0,315.995,31.139,1.139,50,2024-01-03,2024-01-03 23:53:49,"trip","",0,0,,,"Shell"
            "My SX4","Suzuki SX4",10.4,222682.0,308.994,32.127,1.099,50,2023-12-20,2023-12-20 22:55:05,"","",1,1,,,""
            "Bike","CB",3.1,900.0,308.994,10,1.099,50,2023-12-20,2023-12-20 22:55:05,"","",0,0,,,""
            """.trimIndent()
        )
        assertEquals(ImportSource.FUELLY, s.source)
        assertTrue(s.questions.isEmpty())
        assertEquals(listOf("My SX4", "Bike"), s.csvFiles.map { it.vehicle!!.name })
        val fuels = s.csvFiles.first().fuels
        assertEquals(listOf(LocalDate.of(2023, 12, 20), LocalDate.of(2024, 1, 3)), fuels.map { it.localDateTime.toLocalDate() })
        assertEquals(listOf(1, 2), fuels.map { it.ordinal })
        assertTrue(fuels.first().missed)
        assertEquals(FillKind.PARTIAL, fuels.first().fillKind)
        assertDecimal("35.47", fuels.last().paid) // 31.139 L at 1.139
        assertEquals(DistanceUnit.KM, fuels.last().odoUnit)
    }

    @Test fun `fuelly gallons follow the economy column`() {
        fun header(economy: String) = "car_name,model,$economy,odometer,miles,gallons,price,fuelup_date,missed_fuelup,partial_fuelup\nTruck,F-150,18.2,45210,301.2,16.55,3.499,03/02/2024,0,0\n"
        val us = scan(header("mpg")).csvFiles.single().fuels.single()
        assertEquals(QuantityUnit.US_GAL, us.quantityUnit)
        assertEquals(DistanceUnit.MI, us.odoUnit)
        assertEquals(LocalDate.of(2024, 3, 2), us.localDateTime.toLocalDate())
        assertEquals(QuantityUnit.UK_GAL, scan(header("uk mpg")).csvFiles.single().fuels.single().quantityUnit)
    }

    @Test fun `acar records with grouped numbers, refunds, purchase and trips`() {
        val s = scan(
            "\uFEFF" + """
            Metadata
            "Android Version","aCar Version","Date Format","Time Format"
            "17","5.6.13","d/M/yyyy","HH:mm"


            Vehicles
            "Name","Type","Year","Make","Model","SubModel","Engine","Active","License Plate","VIN","Insurance Policy","Fuel Tank Capacity","Volume Unit","Distance Unit","Notes"
            "Example","CAR","2020","Example","Hatch","Base","1.4 TURBO GAS","Yes","ABC123","VIN1","","45.0","LITER","KILOMETER",""
            "Old","CAR","2005","Example","Ute","Base","","No","","","","0.0","LITER","MILE",""


            Fill-Up Records
            "Vehicle","Date","Time","Odometer Reading","Distance Unit","Volume","Volume Unit","Price per Unit","Total Cost","Payment","Partial Fill-Up?","Previously Missed Fill-Ups?","Fuel Category","Fuel Type","Fuel Brand","Place City","Tags","Notes"
            "Example","15/4/2026","14:07","19,525","km","55.500","L","$1.274","$70.71","","No","No","","","Example Fuel Stop","","",""
            "Example","3/5/2026","08:30","19,980","km","0.000","L","$0.000","$0.00","","No","No","","","","","",""


            Event Records
            "Vehicle","Date","Time","Odometer Reading","Distance Unit","Type","Sub Types","Total Cost","Payment","Place Name","Place City","Place State","Place City","Tags","Notes"
            "Example","24/4/2026","17:52","19,749","km","Expense","Insurance","-$311.67","","Example Insurer","","","","",""
            "Example","21/1/2026","12:00","10","km","Purchased","","$25,000.00","","Example Motors","","","","",""
            "Example","1/6/2026","23:59","20,500","km","Sold","","$2,500.00","","","","","","",""
            "Example","19/2/2026","14:10","19,281","km","Service","Engine Oil, Inspection, Oil Filter","$429.30","","Example Garage","","","","",""
            "Example","7/2/2026","09:00","19,301","km","Note","","$0.00","","","","","","","Remember"
            "Old","4/2/2010","10:15","100,000","mi","Service","Engine Oil","$100.00","","","","","","",""


            Trip Records
            "Vehicle","Start Date","Start Time","Start Odometer Reading","Start Location","End Date","End Time","End Odometer Reading","End Location","Distance Unit","Distance","Duration","Type","Purpose","Client","Notes"
            "Example","1/5/2026","10:00","19,900","Home","1/5/2026","11:30","19,960","Coast","km","60","","Personal","Beach","",""
            """.trimIndent()
        )
        assertEquals(ImportSource.ACAR, s.source)
        assertEquals(setOf(ImportNotice.PURCHASE_PRICE_FOUND), s.notices)
        val (car, old) = s.csvFiles
        val fuel = car.fuels.single()
        assertEquals(LocalDateTime.of(2026, 4, 15, 14, 7), fuel.localDateTime)
        assertDecimal("19525", fuel.odoRaw)
        assertDecimal("55.5", fuel.quantity)
        assertDecimal("70.71", fuel.paid)
        assertEquals("fuel:MISSING", car.outcomes.single { it.status == RowStatus.INVALID }.reason)

        assertEquals(listOf(true, false), car.costs.map { it.isIncome })
        assertDecimal("311.67", car.costs.first().amount)
        assertEquals("Service", car.categories.last().name)
        assertDecimal("25000", car.vehicle!!.purchasePrice)
        assertEquals(LocalDate.of(2026, 1, 21), car.vehicle!!.purchaseDate)
        assertDecimal("2500", car.vehicle!!.salePrice)

        val trip = car.trips.single()
        assertEquals(60_000L, trip.distanceM)
        assertEquals(5_400_000L, trip.durationMs)

        assertFalse(old.vehicle!!.active)
        assertEquals(DistanceUnit.MI, old.vehicle!!.distanceUnit)
        assertEquals(DistanceUnit.MI, old.costs.single().odoUnit)
        assertAccounted(11, s.csvFiles)
    }

    private val simplyAuto = """
        Row ID,Vehicle ID,Odometer,Qty,Partial Tank,Missed Fill Up,Total Cost,Distance Travelled,Eff,Octane,Fuel Brand,Filling Station,Notes,Day,Month,Year,Receipt Path,Latitude,Longitude,Record Type,Record Desc
        50088,Ford EcoSport,1000.0,50.0,0,1,4022.5,0.0,0.0,0.0,,MAULI PUMP,,20,1,2020,,0.0,0.0,0,Fuel Record
        50089,Ford EcoSport,1100.0,0.0,0,0,3000.0,0.0,0.0,0.0,null,TALERA FORD,,21,1,2020,,18.66294,73.774527,1,Oil change, Tyre Rotation
        50090,Ford EcoSport,1501.0,0.0,0,0,11457.0,0.0,0.0,0.0,null,TATA AIG,,29,1,2020,,0.0,0.0,2,Insurance
    """.trimIndent()

    @Test fun `simply auto asks for units and applies the answers`() {
        val s = scan(simplyAuto)
        assertEquals(ImportSource.SIMPLY_AUTO, s.source)
        assertEquals(setOf(ImportQuestion.DISTANCE_UNIT, ImportQuestion.VOLUME_UNIT), s.questions)
        val f = s.csvFiles.single()
        assertEquals("Ford EcoSport", f.vehicle!!.name)
        assertEquals("fuel:vehicle:name:Ford EcoSport:id:50088:Records", f.fuels.single().sourceKey)
        assertTrue(f.fuels.single().missed)
        assertEquals(listOf("Oil change, Tyre Rotation", "Insurance"), f.costs.map { it.title })
        assertEquals(listOf("Service", "Insurance"), f.categories.map { it.name })

        val answered = scan(simplyAuto, MappingOptions(distanceUnitOverride = DistanceUnit.MI, quantityUnitOverride = QuantityUnit.US_GAL))
        assertEquals(DistanceUnit.MI, answered.csvFiles.single().fuels.single().odoUnit)
        assertEquals(QuantityUnit.US_GAL, answered.csvFiles.single().fuels.single().quantityUnit)
        assertEquals(s.questions, answered.questions)
    }

    @Test fun `spritmonitor fuelings with decimal commas, codes and translated headers`() {
        val rows = """
            08.01.2024;12200,00;550,00;45,00;82,80;"EUR";1;2;10;2;7;"";8,29;;;;"Aral";"";"";"Berlin"
            05.01.2024;11650,00;850,00;71,12;125,17;"EUR";2;1;6;2;1;"";8,29;;;;"";"";"";""
            04.01.2024;10800,00;800,00;70,00;122,50;"CHF";0;1;6;2;7;"";8,75;;;;"";"";"";""
            03.01.2024;10000,00;500,00;10,00;12,00;"EUR";1;1;6;2;21;"";0,00;;;;"";"";"";""
        """.trimIndent()
        val english = "Date;Odometer;Trip;Quantity;Total price;Currency;Type;Tires;Roads;Driving style;Fuel;Note;Consumption;BC-Consumption;BC-Quantity;BC-Speed;Company;Country;Area;Location\n$rows"
        val german = "Datum;Kilometerstand;Strecke;Menge;Gesamtpreis;Währung;Typ;Reifen;Straßen;Fahrweise;Kraftstoff;Bemerkung;Verbrauch;a;b;c;Firma;Land;Gebiet;Ort\n$rows"
        for (bytes in listOf(english.toByteArray(), german.toByteArray(charset("windows-1252")))) {
            val s = ok(ImportScanner.scanBytes("f.csv", bytes))
            assertEquals(ImportSource.SPRITMONITOR, s.source)
            assertEquals("EUR", s.currency)
            assertEquals(setOf(ImportNotice.METRIC_ASSUMED, ImportNotice.MIXED_CURRENCY), s.notices)
            val f = s.csvFiles.single()
            assertEquals(listOf(FillKind.UNKNOWN, FillKind.PARTIAL, FillKind.FULL), f.fuels.map { it.fillKind })
            assertNull(f.fuels.first().paid)
            assertEquals("Paid 122.50 CHF", f.fuels.first().notes)
            assertEquals(FuelFamily.DIESEL, f.fuels[1].fuelFamily)
            assertDecimal("12200", f.fuels.last().odoRaw)
            assertEquals("Aral", f.fuels.last().stationName)
            assertEquals("AdBlue", f.costs.single().title)
        }
    }

    @Test fun `spritmonitor costs keep the purchase price off the running costs`() {
        val s = scan(
            """
            Date;Odometer;Cost type;Total price;Currency;Note
            06.01.2024;12200,00;Maintenance;1.500,00;"EUR";"Big service "
            05.01.2024;12200,00;4;250,00;"EUR";""
            01.01.2024;10000,00;Purchase price;5000,00;"EUR";""
            """.trimIndent()
        )
        val f = s.csvFiles.single()
        assertEquals(ImportSource.SPRITMONITOR, s.source)
        assertDecimal("1500", f.costs.first().amount)
        assertEquals("Big service", f.costs.first().notes)
        assertEquals("Change oil", f.costs.last().title)
        assertDecimal("5000", f.vehicle!!.purchasePrice)
        assertEquals(2, f.costs.size)
    }

    @Test fun `road trip fills, maintenance, trips and purchase`() {
        val s = scan(
            """
            ROAD TRIP CSV ",."
            Version,Language
            1500,en


            FUEL RECORDS
            Odometer (mi),Trip Distance,Date,Fill Amount,Fill Units,Price per Unit,Total Price,Partial Fill,MPG,Note,Octane,Location,Payment,Conditions,Reset,Categories,Flags,Currency Code,Currency Rate,Latitude,Longitude,ID,Tank Number
            337,,"2023-2-3 18:39",17.743,Gal,3.7992,67.41,,,,"93 Octane","Shell",,,Reset,,9,,1,29.705162,-98.141374,1,0
            621,284,"2023-2-4 9:24",15.847,Gal,4.4993,71.3,Partial,17.9214,"Hot, dry",,"Texaco",,,,,0,,1,,,2,0


            MAINTENANCE RECORDS
            Description,Date,Odometer (mi.),Cost,Note,Location,Type,Subtype,Payment,Categories,Reminder Interval,Reminder Distance,Flags,Currency Code,Currency Rate,Latitude,Longitude,ID,Notification Interval,Notification Distance
            "Windshield","2023-7-31",9698,6267,"labor
            part","Garage",Service,"Repair",,,,,0,,1,,,4,,
            "Investigation","2023-7-31",9698,,,,Service,"Repair",,,,,0,,1,,,5,,


            ROAD TRIPS
            Name,Start Date,Start Odometer (mi.),End Date,End Odometer,Note,Distance,ID,Type,Categories,Flags
            "Santa Fe","2023-4-10 16:59",2615,"2023-4-15 16:59",4362,,1747,1,Report,,0


            VEHICLE
            Name,Odometer,Units,Notes,Tank Capacity,Tank Units,Home Currency,Flags
            "Coupe","mi","MPG","",,gal,USD,24577


            TIRE LOG
            Name,Start Date,Start Odometer (mi.),Size
            "Default Tires",,,


            VALUATIONS
            Type,Date,Odometer,Price,Notes,Flags
            Purchase,"2023-1-30",10,35000,,0
            """.trimIndent()
        )
        assertEquals(ImportSource.ROAD_TRIP, s.source)
        assertEquals("USD", s.currency)
        assertEquals(setOf(ImportQuestion.VOLUME_UNIT), s.questions)
        val f = s.csvFiles.single()
        assertEquals("Coupe", f.vehicle!!.name)
        assertEquals(listOf(true, false), f.fuels.map { it.missed })
        assertEquals(LocalDateTime.of(2023, 2, 4, 9, 24), f.fuels.last().localDateTime)
        assertEquals(FillKind.PARTIAL, f.fuels.last().fillKind)
        assertEquals("Repairs", f.categories.single().name)
        assertNull(f.costs.last().amount)
        assertEquals(DistanceUnit.MI.toMetres(BigDecimal(1747)), f.trips.single().distanceM)
        assertDecimal("35000", f.vehicle!!.purchasePrice)
        assertAccounted(8, s.csvFiles)
    }

    @Test fun `plain spreadsheet asks what the header does not say`() {
        val csv = "Date,Odometer,Quantity,Price,Full\n03/04/2024,5000,5.5,130,yes\n05/04/2024,5200,4,131,no\n"
        val s = scan(csv)
        assertEquals(ImportSource.GENERIC, s.source)
        assertEquals(ImportQuestion.entries.toSet(), s.questions)
        assertDecimal("130", s.csvFiles.single().fuels.first().paid)

        val f = scan(
            csv,
            MappingOptions(priceMeaning = PriceMeaning.PER_UNIT, dateOrder = DateOrder.MONTH_FIRST, distanceUnitOverride = DistanceUnit.MI, quantityUnitOverride = QuantityUnit.UK_GAL),
        ).csvFiles.single()
        assertDecimal("715", f.fuels.first().paid)
        assertEquals(LocalDate.of(2024, 3, 4), f.fuels.first().localDateTime.toLocalDate())
        assertEquals(FillKind.PARTIAL, f.fuels.last().fillKind)
    }

    @Test fun `lubelogger export and headers with units need fewer questions`() {
        val lube = scan("Date,Odometer,FuelConsumed,Cost,FuelEconomy,IsFillToFull,MissedFuelUp,Notes,Tags\n13/04/2024,5000,10,55.2,20,False,True,,\n")
        assertEquals(setOf(ImportQuestion.DISTANCE_UNIT, ImportQuestion.VOLUME_UNIT), lube.questions)
        assertEquals(FillKind.PARTIAL, lube.csvFiles.single().fuels.single().fillKind)
        assertTrue(lube.csvFiles.single().fuels.single().missed)
        assertTrue(scan("Date,Odometer (km),Litres,Total cost\n2024-04-13,5000,10,1300\n").questions.isEmpty())
    }

    @Test fun `unrecognised files are refused and fuelio still goes to its own importer`() {
        assertTrue(ImportScanner.scanBytes("a.csv", "name,phone\nA,1\n".toByteArray()) is DomainResult.Err)
        assertTrue(ImportScanner.scanBytes("a.pdf", byteArrayOf(0x25, 0x50, 0x44, 0x46, 0, 1, 2)) is DomainResult.Err)
        assertTrue(ImportScanner.scanBytes("a.csv", ByteArray(0)) is DomainResult.Err)
        val fuelio = javaClass.getResourceAsStream("/fixtures/synthetic-fuelio.csv")!!.readBytes()
        val s = ok(ImportScanner.scanBytes("f.csv", fuelio))
        assertEquals(ImportSource.FUELIO, s.source)
        assertTrue(s.csvFiles.single().fuels.isNotEmpty())
    }

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { bytes ->
        ZipOutputStream(bytes).use { z -> entries.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
    }.toByteArray()

    @Test fun `zip of exports, mixed zip and fuelio zip`() {
        val two = ok(ImportScanner.scanBytes("x.zip", zip("car.csv" to drivvo.toByteArray(), "bike.csv" to drivvo.toByteArray())))
        assertEquals(listOf("car", "bike"), two.csvFiles.map { it.vehicle!!.name })
        assertTrue(ImportScanner.scanBytes("x.zip", zip("a.csv" to drivvo.toByteArray(), "b.csv" to simplyAuto.toByteArray())) is DomainResult.Err)
        val fuelio = javaClass.getResourceAsStream("/fixtures/synthetic-full.fuelio.zip")!!.readBytes()
        assertEquals(ImportSource.FUELIO, ok(ImportScanner.scanBytes("f.zip", fuelio)).source)
    }

    @Test fun `numbers are read by the file's own decimal mark`() {
        fun style(vararg cells: String, hint: Boolean = false) = ImportValues.detectStyle(cells.asSequence(), hint)
        assertEquals(NumberStyle.DOT, style("19,525", "55.50"))
        assertEquals(NumberStyle.COMMA, style("19.525", "55,50"))
        assertEquals(NumberStyle.COMMA, style("40,000", hint = true))
        assertDecimal("19525", ImportValues.number("19,525", NumberStyle.DOT))
        assertDecimal("125000", ImportValues.number("1,25,000", NumberStyle.DOT))
        assertDecimal("19.525", ImportValues.number("19,525", NumberStyle.COMMA))
        assertDecimal("19525", ImportValues.number("19.525", NumberStyle.COMMA))
        assertDecimal("-1234.5", ImportValues.number("-€1.234,50", NumberStyle.DOT))
        assertDecimal("55.5", ImportValues.number("55.500", NumberStyle.DOT))
        assertNull(ImportValues.number("n/a", NumberStyle.DOT))
    }

    @Test fun `dates in the shapes these apps write`() {
        fun read(s: String, order: DateOrder = DateOrder.DAY_FIRST) = ImportValues.dateTime(s, order)?.first
        assertEquals(LocalDateTime.of(2026, 4, 3, 0, 0), read("3/4/26"))
        assertEquals(LocalDateTime.of(2026, 3, 4, 14, 5), read("03/04/2026 2:05 PM", DateOrder.MONTH_FIRST))
        assertEquals(LocalDateTime.of(2026, 3, 4, 0, 5), read("2026-03-04T00:05:00Z"))
        assertEquals(LocalDateTime.of(2026, 3, 4, 0, 0), read("4 Mar 2026"))
        assertEquals(LocalDateTime.of(2026, 3, 4, 0, 0), read("Mar 4, 2026"))
        assertNull(read("31/02/2026"))
        assertNull(read("soon"))
        assertFalse(ImportValues.detectDateOrder(sequenceOf("03/04/2026")).certain)
        assertEquals(DateOrder.MONTH_FIRST, ImportValues.detectDateOrder(sequenceOf("03/04/2026", "03/14/2026")).order)
    }
}
