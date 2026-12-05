package com.pvl.domain

import com.pvl.domain.backup.BackupCrypto
import com.pvl.domain.backup.NATIVE_SCHEMA_VERSION
import com.pvl.domain.backup.NativeArchiveCodec
import com.pvl.domain.backup.NativeManifest
import com.pvl.domain.report.CustomReportOptions
import com.pvl.domain.report.ReportBuilder
import com.pvl.domain.report.ReportCostItem
import com.pvl.domain.report.ReportDataset
import com.pvl.domain.report.ReportFuelItem
import com.pvl.domain.report.ReportTripItem
import com.pvl.domain.report.ReportType
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class NativeBackupAndReportTest {
    @Test fun `TC-FR-23-AC1 native archive unencrypted and encrypted round-trip`() {
        val files = mapOf(
            "data/vehicles.jsonl" to "{\"id\":\"v1\"}\n".toByteArray(),
            "preferences.json" to "{\"currency\":\"BDT\"}".toByteArray(),
            "media/abc.png" to byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A),
        )
        val counts = mapOf("vehicles" to 1, "media" to 1)

        // Plaintext archive
        val plainOut = ByteArrayOutputStream()
        NativeArchiveCodec.write(plainOut, "1.0.0", "2026-12-05T10:00:00Z", 1, counts, files, password = null)
        val plainBytes = plainOut.toByteArray()
        val inspectPlain = (NativeArchiveCodec.inspect(ByteArrayInputStream(plainBytes)) as DomainResult.Ok).value
        assertFalse(inspectPlain.isEncrypted)
        val readPlain = (NativeArchiveCodec.read(ByteArrayInputStream(plainBytes)) as DomainResult.Ok).value
        assertArrayEquals(files["data/vehicles.jsonl"], readPlain.files["data/vehicles.jsonl"])

        // Encrypted archive
        val encOut = ByteArrayOutputStream()
        NativeArchiveCodec.write(encOut, "1.0.0", "2026-12-05T10:00:00Z", 1, counts, files, password = "CorrectHorseBatteryStaple")
        val encBytes = encOut.toByteArray()
        val inspectEnc = (NativeArchiveCodec.inspect(ByteArrayInputStream(encBytes)) as DomainResult.Ok).value
        assertTrue(inspectEnc.isEncrypted)

        val missingPass = NativeArchiveCodec.read(ByteArrayInputStream(encBytes), password = null)
        assertTrue(missingPass is DomainResult.Err)

        val wrongPass = NativeArchiveCodec.read(ByteArrayInputStream(encBytes), password = "wrong-password")
        assertTrue(wrongPass is DomainResult.Err)
        assertTrue((wrongPass as DomainResult.Err).error is DomainError.CorruptArchive)

        val okEnc = (NativeArchiveCodec.read(ByteArrayInputStream(encBytes), password = "CorrectHorseBatteryStaple") as DomainResult.Ok).value
        assertEquals(files.keys, okEnc.files.keys)
        assertArrayEquals(files["media/abc.png"], okEnc.files["media/abc.png"])
    }

    @Test fun `TC-FR-23-AC2 tampered ciphertext and unsupported future schema rejected`() {
        val ct = BackupCrypto.encrypt("secret ledger".toByteArray(), "pw123")
        val tampered = ct.copyOf()
        tampered[tampered.lastIndex] = (tampered[tampered.lastIndex].toInt() xor 0xFF).toByte()
        assertTrue(BackupCrypto.decrypt(tampered, "pw123") is DomainResult.Err)

        val futureManifest = NativeManifest(
            schemaVersion = NATIVE_SCHEMA_VERSION + 10,
            appVersion = "9.9.9",
            exportedAt = "2030-01-01T00:00:00Z",
            algorithmVersion = 1,
            encrypted = false,
            counts = emptyMap(),
            entries = emptyList(),
        )
        val futureZip = ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos).use { zos ->
                zos.putNextEntry(ZipEntry("manifest.json"))
                zos.write(Json.encodeToString(futureManifest).toByteArray())
                zos.closeEntry()
            }
            baos.toByteArray()
        }
        val res = NativeArchiveCodec.inspect(ByteArrayInputStream(futureZip))
        assertTrue(res is DomainResult.Err)
        assertTrue((res as DomainResult.Err).error is DomainError.UnsupportedCapability)
    }

    @Test fun `TC-FR-16 all 9 reports build with Seller privacy redaction and Tax disclaimer`() {
        val segs = ConsumptionEngine.calculate(
            listOf(
                FillInput("f1", "2026-01-01T10:00", 0, 1_000_000, BigDecimal("40"), FillKind.FULL, paid = BigDecimal("4000")),
                FillInput("f2", "2026-01-20T10:00", 0, 1_500_000, BigDecimal("40"), FillKind.FULL, paid = BigDecimal("4800")),
            )
        )
        val dataset = ReportDataset(
            vehicleName = "City Sedan",
            makeModelYear = "Toyota Corolla 2022",
            vin = "VIN-SECRET-123",
            plate = "DHAKA-METRO-11",
            insuranceRef = "INS-99",
            currency = "BDT",
            distanceUnit = DistanceUnit.KM,
            economyUnit = EconomyUnit.KM_PER_L,
            dateRangeLabel = "2026-01-01 to 2026-12-31",
            generatedOn = LocalDate.of(2026, 12, 5),
            fuels = listOf(
                ReportFuelItem("2026-01-01", "1000 km", BigDecimal("40"), QuantityUnit.L, BigDecimal("4000"), "BDT", "FULL", "Station A", "Secret note"),
                ReportFuelItem("2026-01-20", "1500 km", BigDecimal("40"), QuantityUnit.L, BigDecimal("4800"), "BDT", "FULL", "Station B", null),
            ),
            segments = segs,
            costs = listOf(
                ReportCostItem("2026-01-25", "Oil Change", "Service", BigDecimal("1500"), "BDT", Direction.EXPENSE, "1520 km", "Private note"),
                ReportCostItem("2026-01-28", "Refund", "Other", BigDecimal("200"), "BDT", Direction.INCOME, null, null),
            ),
            trips = listOf(
                ReportTripItem("2026-01-15", "2026-W03", "Work", 50_000L, 3_600_000L, "Office", "Client", BigDecimal("500"), "BDT", "Meeting"),
            ),
            fuelRecordsForAnalytics = listOf(
                FuelRecord(YearMonth.of(2026, 1), "BDT", BigDecimal("4000"), BigDecimal("40"), QuantityUnit.L, BigDecimal("100")),
                FuelRecord(YearMonth.of(2026, 1), "BDT", BigDecimal("4800"), BigDecimal("40"), QuantityUnit.L, BigDecimal("120")),
            ),
            costRecordsForAnalytics = listOf(
                CostRecord(YearMonth.of(2026, 1), "BDT", BigDecimal("1500"), Direction.EXPENSE, "Service"),
                CostRecord(YearMonth.of(2026, 1), "BDT", BigDecimal("200"), Direction.INCOME, "Other"),
            ),
        )

        for (type in ReportType.entries) {
            val doc = ReportBuilder.build(type, dataset)
            assertFalse("Report $type should not be empty", doc.isEmpty)
            val txt = ReportBuilder.toPlainText(doc)
            val csv = ReportBuilder.toCsv(doc, spreadsheetSafe = true)
            assertTrue(txt.isNotBlank())
            assertTrue(csv.isNotBlank())
        }

        val sellerDoc = ReportBuilder.build(ReportType.SELLER, dataset)
        val sellerText = ReportBuilder.toPlainText(sellerDoc)
        assertFalse(sellerText.contains("VIN-SECRET-123"))
        assertFalse(sellerText.contains("DHAKA-METRO-11"))
        assertFalse(sellerText.contains("1500 BDT"))
        assertTrue(sellerDoc.charts.none { it.isBar })

        val costDoc = ReportBuilder.build(ReportType.COST_OF_OWNERSHIP, dataset)
        assertTrue(costDoc.charts.any { it.isBar && it.title == "Monthly Gross Spending" })

        val taxText = ReportBuilder.toPlainText(ReportBuilder.build(ReportType.TAX_MILEAGE, dataset))
        assertTrue(taxText.contains("not tax, accounting, or legal advice"))

        val emptyDataset = dataset.copy(fuels = emptyList(), segments = emptyList(), costs = emptyList(), trips = emptyList(), fuelRecordsForAnalytics = emptyList(), costRecordsForAnalytics = emptyList())
        val emptyCustom = ReportBuilder.build(ReportType.CUSTOM, emptyDataset, CustomReportOptions())
        assertTrue(emptyCustom.isEmpty)
    }
}
