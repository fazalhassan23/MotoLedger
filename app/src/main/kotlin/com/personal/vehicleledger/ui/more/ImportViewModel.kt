package com.personal.vehicleledger.ui.more

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.vehicleledger.importexport.ApprovedImportPlan
import com.personal.vehicleledger.importexport.ConflictChoice
import com.personal.vehicleledger.importexport.ImportMode
import com.personal.vehicleledger.importexport.ImportPreview
import com.personal.vehicleledger.importexport.ReconciliationReport
import com.personal.vehicleledger.ui.MainViewModel
import com.pvl.domain.DomainError
import com.pvl.domain.DomainResult
import com.pvl.domain.describe
import com.pvl.domain.fuelio.MappingOptions
import kotlinx.coroutines.launch

enum class ImportStep { READING, SAVING }

/** The file being imported and the answers given about it. Outlives the screen while the phone turns or app lock covers it. */
class ImportViewModel(private val main: MainViewModel, defaults: MappingOptions) : ViewModel() {
    var options by mutableStateOf(defaults)
    var mode by mutableStateOf(ImportMode.MERGE)
    var preview by mutableStateOf<ImportPreview?>(null)
    var newVehicleNames by mutableStateOf<Map<String, String>>(emptyMap())
    var conflictChoices by mutableStateOf<Map<String, ConflictChoice>>(emptyMap())
    var vehicleTargets by mutableStateOf<Map<String, String?>>(emptyMap())
        private set
    var report by mutableStateOf<ReconciliationReport?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf<ImportStep?>(null)
        private set

    fun open(uri: Uri) = run(ImportStep.READING) {
        report = null
        preview = null
        mode = ImportMode.MERGE
        vehicleTargets = emptyMap()
        newVehicleNames = emptyMap()
        conflictChoices = emptyMap()
        // Answers belong to one file: the next one may use other units.
        options = options.copy(distanceUnitOverride = null, quantityUnitOverride = null, dateOrder = null, priceMeaning = null)
        show(main.inspectImportUri(uri, options))
    }

    fun update(current: ImportPreview, newOptions: MappingOptions = options, targets: Map<String, String?> = vehicleTargets) {
        options = newOptions
        vehicleTargets = targets
        run(ImportStep.READING) { show(main.reinspectImport(current, newOptions, targets)) }
    }

    fun commit(current: ImportPreview, doneMessage: String) = run(ImportStep.SAVING) {
        val plan = ApprovedImportPlan(
            current, mode, conflictResolutions = conflictChoices, allowUnresolved = true, newVehicleNames = newVehicleNames,
        )
        when (val result = main.commitImport(plan)) {
            is DomainResult.Ok -> { report = result.value; preview = null; main.notify(doneMessage) }
            is DomainResult.Err -> error = readable(result.error)
        }
    }

    private fun run(step: ImportStep, block: suspend () -> Unit) {
        viewModelScope.launch {
            error = null
            busy = step
            try { block() } finally { busy = null }
        }
    }

    private fun show(result: DomainResult<ImportPreview>) {
        when (result) {
            is DomainResult.Ok -> preview = result.value
            is DomainResult.Err -> error = readable(result.error)
        }
    }

    private fun readable(error: DomainError): String = (error as? DomainError.Validation)?.detail ?: error.describe()
}
