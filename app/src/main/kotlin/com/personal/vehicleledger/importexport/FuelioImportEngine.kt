package com.personal.vehicleledger.importexport

import android.content.Context
import android.os.StatFs
import com.personal.vehicleledger.data.LedgerRepository
import com.personal.vehicleledger.data.MediaStoreManager
import com.personal.vehicleledger.data.db.*
import com.personal.vehicleledger.data.distanceUnitOrKm
import com.pvl.domain.*
import com.pvl.domain.archive.SafeZip
import com.pvl.domain.fuelio.*
import com.pvl.domain.importer.ImportScanner
import com.pvl.domain.importer.ImportSource
import kotlinx.serialization.json.Json
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID

/**
 * FR-22 migration engine for Fuelio backups and the exports listed in [ImportSource]: SAF staging ->
 * security scan -> preview/mapping -> transactional commit with recovery journal, provenance
 * tombstones, and reconciliation report.
 */
class FuelioImportEngine(
    private val context: Context,
    private val repo: LedgerRepository,
    private val mediaStore: MediaStoreManager,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val db = repo.db
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun inspectBytes(
        sourceName: String,
        bytes: ByteArray,
        sourceNamespace: String = "fuelio-default",
        requestedOptions: MappingOptions = MappingOptions(),
        vehicleTargets: Map<String, String?> = emptyMap(), // fileMember -> vehicle the owner picked (null = create new)
    ): DomainResult<ImportPreview> {
        val stat = runCatching { StatFs(context.filesDir.absolutePath) }.getOrNull()
        val avail = if (stat != null && stat.blockCountLong > 0L) stat.availableBytes else Long.MAX_VALUE
        val needed = bytes.size.toLong() * 3L + 5_000_000L
        if (avail < needed) return DomainResult.Err(DomainError.InsufficientSpace)

        val scanRes = ImportScanner.scanBytes(sourceName, bytes, requestedOptions)
        if (scanRes is DomainResult.Err) return scanRes
        val scanned = (scanRes as DomainResult.Ok).value
        val options = scanned.currency?.let { requestedOptions.copy(currency = it) } ?: requestedOptions
        val system = scanned.source.systemName
        // Vehicles with the same name in two apps must not be taken for one another.
        val namespace = if (scanned.source == ImportSource.FUELIO) sourceNamespace else "$system:$sourceNamespace"
        val garageHasVehicles = db.vehicleDao().getAll().isNotEmpty()

        val vehicleChoices = scanned.csvFiles.map { file ->
            val vKey = importVehicleKey(file)
            val named = file.vehicle?.named != false
            val target = if (file.member in vehicleTargets) vehicleTargets[file.member]
            else if (named) db.importBackupDao().findVehicleBinding(namespace, vKey)?.vehicleId
            else null
            VehicleBindingChoice(file.member, file.vehicle, target, needsChoice = !named && garageHasVehicles && file.member !in vehicleTargets)
        }

        val contentHashByKey = HashMap<String, String>()
        scanned.csvFiles.forEach { file ->
            file.fuels.forEach { contentHashByKey[it.sourceKey] = it.contentHash }
            file.costs.forEach { contentHashByKey[it.sourceKey] = it.contentHash }
            file.trips.forEach { contentHashByKey[it.sourceKey] = it.contentHash }
        }

        val classified = mutableListOf<ClassifiedOutcome>()
        val unresolved = mutableListOf<String>()
        for (file in scanned.csvFiles) {
            val target = vehicleChoices.first { it.fileMember == file.member }.matchedVehicleId
            // Without a vehicle there is nothing to duplicate: earlier records went when it was deleted.
            val identityNamespace = target?.let { importIdentityNamespace(namespace, file, it) }
            val alreadyRecorded = if (target != null && (scanned.source != ImportSource.FUELIO || file.member in vehicleTargets)) {
                findRecorded(file, target, options)
            } else emptyMap()
            for (o in file.outcomes) {
                val key = o.sourceKey
                val kind = o.targetKind
                if (o.status == RowStatus.READY && key != null && kind != null) {
                    val existing = identityNamespace?.let { db.importBackupDao().findIdentity(system, it, kind, key) }
                    if (existing != null) {
                        val newHash = contentHashByKey[key] ?: SafeZip.sha256(o.raw.toString().toByteArray())
                        when {
                            existing.deletedLocal == 1 -> classified += ClassifiedOutcome(o, RowStatus.CONFLICT, existing.targetId, "TOMBSTONE_LOCALLY_DELETED")
                            existing.sourceHash == newHash -> classified += ClassifiedOutcome(o, RowStatus.DUPLICATE, existing.targetId, null)
                            else -> classified += ClassifiedOutcome(o, RowStatus.CONFLICT, existing.targetId, "SOURCE_ROW_MODIFIED")
                        }
                        continue
                    }
                    val recordedId = alreadyRecorded[key]
                    if (recordedId != null) {
                        classified += ClassifiedOutcome(o, RowStatus.DUPLICATE, recordedId, "ALREADY_RECORDED")
                        continue
                    }
                }
                if (o.status == RowStatus.INVALID || o.status == RowStatus.CONFLICT) {
                    unresolved += "${file.member} row ${o.recordNo}: ${o.reason ?: o.status.name}"
                }
                classified += ClassifiedOutcome(o, o.status, null, o.reason)
            }
        }
        scanned.unknownMembers.forEach { u ->
            unresolved += "Archived unknown member: ${u.archivePath} (${u.reason})"
        }

        return DomainResult.Ok(
            ImportPreview(
                sessionId = UUID.randomUUID().toString(),
                sourceName = sourceName,
                sourceNamespace = namespace,
                sourceBytes = bytes,
                options = options,
                scanned = scanned,
                vehicleChoices = vehicleChoices,
                classifiedOutcomes = classified,
                unresolvedMessages = unresolved,
            )
        )
    }

    /**
     * Source rows the vehicle already has, whether typed by hand or imported from another app. Each stored
     * record can stand for one row only, so two equal costs in a file need two equal costs in the ledger.
     */
    private suspend fun findRecorded(file: FuelioFile, vehicleId: String, options: MappingOptions): Map<String, String> {
        val vehicleUnit = db.vehicleDao().getById(vehicleId)?.distanceUnitOrKm() ?: DistanceUnit.KM
        val odometers = db.odometerDao().getValidObservations(vehicleId).associate { it.id to it.rawM }
        fun quantityKey(value: BigDecimal) = value.setScale(2, RoundingMode.HALF_EVEN).plain()
        fun toWholeUnit(metres: Long?) = metres?.let { Math.round(it / 1000.0) }

        val fuels = db.fuelDao().getByVehicle(vehicleId).mapNotNull { f ->
            f.quantityDecimal.toBigDecimalOrNull()?.let { Triple(f.localDatetime.take(10), toWholeUnit(odometers[f.odoId]), quantityKey(it)) to f.id }
        }.groupBy({ it.first }, { it.second }).mapValuesTo(HashMap()) { ArrayDeque(it.value) }
        val costs = db.costDao().getByVehicle(vehicleId).filter { it.currency == options.currency }.map { c ->
            listOf(c.localDatetime.take(10), c.title.trim().lowercase(), c.amountDecimal?.toBigDecimalOrNull()?.plain(), c.direction, toWholeUnit(c.odoId?.let(odometers::get))) to c.id
        }.groupBy({ it.first }, { it.second }).mapValuesTo(HashMap()) { ArrayDeque(it.value) }

        return buildMap {
            file.fuels.forEach { f ->
                val key = Triple(f.localDateTime.toLocalDate().toString(), toWholeUnit(f.odoUnit.toMetres(f.odoRaw)), quantityKey(f.quantityUnit.canonical(f.quantity)))
                fuels[key]?.removeFirstOrNull()?.let { put(f.sourceKey, it) }
            }
            file.costs.filter { !it.isTemplate }.forEach { c ->
                val odometer = c.odoRaw?.takeIf { it.signum() > 0 }?.let { (c.odoUnit ?: vehicleUnit).toMetres(it) }
                val key = listOf(c.localDateTime.toLocalDate().toString(), c.title.trim().lowercase(), c.amount?.plain(), if (c.isIncome) "INCOME" else "EXPENSE", toWholeUnit(odometer))
                costs[key]?.removeFirstOrNull()?.let { put(c.sourceKey, it) }
            }
        }
    }

    suspend fun commit(plan: ApprovedImportPlan, nativeBackupEngine: NativeBackupEngine? = null): DomainResult<ReconciliationReport> {
        if (plan.preview.openQuestions.isNotEmpty()) {
            return DomainResult.Err(DomainError.Validation("Import", "QUESTIONS_OPEN", "Answer the questions about this file first."))
        }
        if (plan.mode == ImportMode.REPLACE && nativeBackupEngine != null) {
            // The person was told that a safety copy comes first, so without one nothing is replaced.
            val copy = nativeBackupEngine.savePreRestoreRecoveryCopy()
            if (copy is DomainResult.Err) return copy
        }
        return ImportCommit(plan, repo, mediaStore, json, clockMillis).run()
    }

    fun formatReconciliationText(r: ReconciliationReport): String = buildString {
        appendLine("${r.sourceApp} Import Reconciliation Report")
        appendLine("Session: ${r.sessionId}")
        appendLine("Source: ${r.sourceName} (SHA-256: ${r.sourceHash})")
        appendLine("Adapter: ${r.adapterVersion} | Mode: ${r.mode}")
        appendLine("Outcomes: ${r.outcomeCounts}")
        appendLine("Imported: vehicles=${r.vehicleCount}, tanks=${r.tankCount}, fuels=${r.fuelCount}, costs=${r.actualCostCount}, templates=${r.templateCount}, reminders=${r.reminderCandidateCount}, stations=${r.stationCount}, attachments=${r.attachmentCount}, tripLogs=${r.tripLogCount}, linkedRoutes=${r.linkedRouteCount}, orphanGpxTrips=${r.gpxTripCount}, unknownArchived=${r.unknownMemberCount}")
        appendLine("Fuel Paid (source vs target): ${r.sourceFuelPaid} vs ${r.targetFuelPaid}")
        appendLine("Expense (source vs target): ${r.sourceExpense} vs ${r.targetExpense}")
        appendLine("Income (source vs target): ${r.sourceIncome} vs ${r.targetIncome}")
        if (r.unresolvedReasons.isNotEmpty()) {
            appendLine("Unresolved items:")
            r.unresolvedReasons.forEach { appendLine(" - $it") }
        }
        appendLine("Status: ${if (r.passed) "PASS" else "NEEDS REVIEW"}")
    }
}
