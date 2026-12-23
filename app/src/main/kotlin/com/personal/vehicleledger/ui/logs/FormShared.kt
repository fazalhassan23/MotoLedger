package com.personal.vehicleledger.ui.logs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.components.ConfirmDialog
import com.personal.vehicleledger.ui.components.EmptyStateCard
import com.personal.vehicleledger.ui.components.LedgerTopBar
import com.personal.vehicleledger.ui.components.NoVehicleState
import com.pvl.domain.DomainError

/** What the person agreed to about an odometer reading that looked wrong. */
enum class OdometerApproval { NONE, RESET, LARGE_JUMP }

/** A reading that can still be saved, but only after the person confirms it. */
internal data class OdometerQuestion(val detail: String, val approval: OdometerApproval)

internal fun DomainError.asOdometerQuestion(): OdometerQuestion? {
    val validation = this as? DomainError.Validation ?: return null
    val approval = when (validation.code) {
        "LOWER_THAN_PREVIOUS" -> OdometerApproval.RESET
        "IMPLAUSIBLE_JUMP" -> OdometerApproval.LARGE_JUMP
        else -> return null
    }
    return OdometerQuestion(validation.detail.orEmpty(), approval)
}

@Composable
internal fun OdometerQuestionDialog(question: OdometerQuestion, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    ConfirmDialog(
        title = "Is the odometer right?",
        body = question.detail,
        confirmText = if (question.approval == OdometerApproval.RESET) "It was reset" else "Yes, save it",
        dismissText = "Go back",
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

/** Stands in for a form that has nothing to work on: no vehicle yet, or an entry that was deleted. */
@Composable
internal fun FormUnavailable(state: MainUiState, title: String, onAddVehicle: () -> Unit, onBack: () -> Unit) {
    Scaffold(topBar = { LedgerTopBar(title = title, onBack = onBack) }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().padding(16.dp)) {
            when {
                state.isLoading -> Unit
                state.activeVehicle == null -> NoVehicleState(onAddVehicle)
                else -> EmptyStateCard(
                    "Entry not found",
                    "It may have been deleted, or it belongs to another vehicle.",
                    "Go back",
                    Icons.Default.SearchOff,
                    onAction = onBack,
                )
            }
        }
    }
}
