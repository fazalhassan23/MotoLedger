package com.personal.vehicleledger.importexport

import com.personal.vehicleledger.data.db.*
import com.pvl.domain.*
import com.pvl.domain.archive.ScannedFuelioArchive
import com.pvl.domain.fuelio.*
import com.pvl.domain.importer.ImportQuestion
import com.pvl.domain.importer.ImportSource
import kotlinx.serialization.Serializable

enum class ImportMode { MERGE, REPLACE }

enum class ConflictChoice { KEEP_LOCAL, USE_SOURCE, CREATE_NEW, SKIP }

@Serializable
data class ReconciliationReport(
    val sessionId: String,
    val sourceName: String,
    val sourceHash: String,
    val adapterVersion: String,
    val mode: String,
    val vehicleCount: Int,
    val tankCount: Int,
    val fuelCount: Int,
    val costCategoryCount: Int,
    val actualCostCount: Int,
    val templateCount: Int,
    val reminderCandidateCount: Int,
    val stationCount: Int,
    val mediaCount: Int,
    val attachmentCount: Int,
    val gpxTripCount: Int,
    val unknownMemberCount: Int,
    val outcomeCounts: Map<String, Int>,
    val sourceFuelPaid: String,
    val targetFuelPaid: String,
    val sourceExpense: String,
    val targetExpense: String,
    val sourceIncome: String,
    val targetIncome: String,
    val unresolvedReasons: List<String>,
    val passed: Boolean,
    val tripLogCount: Int = 0,
    val linkedRouteCount: Int = 0,
    val sourceApp: String = ImportSource.FUELIO.displayName,
)

data class ClassifiedOutcome(
    val outcome: RowOutcome,
    val effectiveStatus: RowStatus,
    val existingTargetId: String?,
    val conflictReason: String?,
)

data class VehicleBindingChoice(
    val fileMember: String,
    val stagedVehicle: StagedVehicle?,
    val matchedVehicleId: String?, // null = create new vehicle
    /** The file names no vehicle and there are some to choose from, so guessing could mix up two vehicles. */
    val needsChoice: Boolean = false,
)

data class ImportPreview(
    val sessionId: String,
    val sourceName: String,
    val sourceNamespace: String,
    val sourceBytes: ByteArray,
    val options: MappingOptions,
    val scanned: ScannedFuelioArchive,
    val vehicleChoices: List<VehicleBindingChoice>,
    val classifiedOutcomes: List<ClassifiedOutcome>,
    val unresolvedMessages: List<String>,
) {
    /** Questions the file raises that [options] does not answer yet. Committing is refused until this is empty. */
    val openQuestions: Set<ImportQuestion>
        get() = scanned.questions.filterTo(linkedSetOf()) {
            when (it) {
                ImportQuestion.DISTANCE_UNIT -> options.distanceUnitOverride == null
                ImportQuestion.VOLUME_UNIT -> options.quantityUnitOverride == null
                ImportQuestion.DATE_ORDER -> options.dateOrder == null
                ImportQuestion.PRICE_MEANING -> options.priceMeaning == null
            }
        }
}

data class ApprovedImportPlan(
    val preview: ImportPreview,
    val mode: ImportMode = ImportMode.MERGE,
    val vehicleOverrides: Map<String, String?> = emptyMap(), // fileMember -> targetVehicleId (null = create new)
    val conflictResolutions: Map<String, ConflictChoice> = emptyMap(), // sourceKey -> choice
    val allowUnresolved: Boolean = false,
    val newVehicleNames: Map<String, String> = emptyMap(), // fileMember -> name for a vehicle created by this import
)
