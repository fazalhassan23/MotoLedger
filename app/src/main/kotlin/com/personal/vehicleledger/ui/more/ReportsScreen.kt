package com.personal.vehicleledger.ui.more

import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.personal.vehicleledger.R
import com.personal.vehicleledger.importexport.PdfReportRenderer
import com.personal.vehicleledger.importexport.SelectiveExporter
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.components.LedgerTopBar
import com.personal.vehicleledger.ui.components.NoVehicleState
import com.personal.vehicleledger.ui.components.PremiumCard
import com.personal.vehicleledger.ui.components.PrimaryButton
import com.personal.vehicleledger.ui.components.SecondaryButton
import com.personal.vehicleledger.ui.components.SwitchRow
import com.personal.vehicleledger.ui.components.TcoDonutChart
import com.personal.vehicleledger.ui.components.TcoStackedMonthlyBarChart
import com.personal.vehicleledger.ui.components.TcoUnitEconomicsCard
import com.personal.vehicleledger.ui.components.TopBarVehicleSwitcher
import com.pvl.domain.*
import com.pvl.domain.report.*
import kotlinx.coroutines.launch
import java.io.OutputStream
import java.math.BigDecimal
import java.time.LocalDate

private const val REPORT_PREVIEW_PAGE_LINES = 200

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReportsScreen(state: MainUiState, onSelectVehicle: (String) -> Unit = {}, onAddVehicle: () -> Unit = {}, onBack: () -> Unit) {
    val active = state.activeVehicle
    val context = LocalContext.current
    var selectedType by remember { mutableStateOf(ReportType.SELLER) }
    var selectedRange by remember { mutableStateOf(ReportRangePreset.ALL) }
    var sellerIncludeVin by remember { mutableStateOf(false) }
    var sellerIncludePrices by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var isSharing by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            LedgerTopBar(
                title = "Reports",
                onBack = onBack,
                actions = {
                    TopBarVehicleSwitcher(state.vehicles, active, onSelectVehicle)
                },
            )
        }
    ) { pad ->
        if (active == null) {
            Box(Modifier.padding(pad).fillMaxSize().padding(16.dp)) { NoVehicleState(onAddVehicle) }
            return@Scaffold
        }
        val today = LocalDate.now()
        // A trip being recorded changes the state every second, but nothing in a report.
        val records = state.copy(activeSession = null, stations = emptyList(), stationPrices = emptyList())
        val dataset = remember(records, active, selectedRange, today) {
            buildReportDataset(records, active, selectedRange, today)
        }

        val doc = remember(selectedType, dataset, sellerIncludeVin, sellerIncludePrices) {
            ReportBuilder.build(selectedType, dataset, CustomReportOptions(includeVinPlate = sellerIncludeVin, includePricesOnSeller = sellerIncludePrices))
        }
        val previewLines = remember(doc) { ReportBuilder.toPlainText(doc).split('\n') }
        var visiblePreviewLines by remember(selectedType, selectedRange) { mutableIntStateOf(REPORT_PREVIEW_PAGE_LINES) }

        // A long history makes a PDF of many pages, so files are written off the main thread.
        fun share(extension: String, mimeType: String, chooserTitle: String, write: (OutputStream) -> Unit) {
            isSharing = true
            scope.launch {
                try {
                    val intent = SelectiveExporter.prepareShareIntent(context, "${selectedType.name.lowercase()}.$extension", mimeType, write)
                    context.startActivity(Intent.createChooser(intent, chooserTitle))
                } finally {
                    isSharing = false
                }
            }
        }

        Column(modifier = Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                ReportRangePreset.entries.forEach { preset ->
                    FilterChip(
                        selected = selectedRange == preset,
                        onClick = { selectedRange = preset },
                        label = { Text(preset.label) },
                    )
                }
            }

            val hasCapitalTco = active.purchasePriceDecimal != null && active.resaleValueDecimal != null
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ReportType.entries.forEach { type ->
                    val label = if (type == ReportType.COST_OF_OWNERSHIP && !hasCapitalTco) "Operating Cost" else type.title
                    FilterChip(selected = selectedType == type, onClick = { selectedType = type }, label = { Text(label) })
                }
            }

            if (selectedType == ReportType.SELLER) {
                PremiumCard {
                    SwitchRow("Include VIN and plate", sellerIncludeVin, { sellerIncludeVin = it })
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SwitchRow("Include prices", sellerIncludePrices, { sellerIncludePrices = it })
                }
            }

            doc.tcoSummary?.let { tco ->
                TcoDonutChart(
                    slices = tco.slices,
                    totalAmount = tco.slices.fold(BigDecimal.ZERO) { total, slice -> total.add(slice.amount, MC) },
                    currency = tco.currency,
                    privacyMode = state.prefs.privacyMode,
                )
                TcoStackedMonthlyBarChart(
                    series = tco.monthlySeries,
                    avgMonthlyGross = tco.avgMonthlyOperatingGross,
                    currency = tco.currency,
                    privacyMode = state.prefs.privacyMode,
                )
                TcoUnitEconomicsCard(
                    tco = tco,
                    privacyMode = state.prefs.privacyMode,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                PrimaryButton(
                    onClick = { share("pdf", "application/pdf", "Share PDF Report") { out -> PdfReportRenderer.render(doc, out) } },
                    enabled = !isSharing,
                    modifier = Modifier.weight(1f),
                ) { Text("Share PDF") }

                SecondaryButton(
                    onClick = {
                        share("csv", "text/csv", "Share CSV") { out ->
                            out.write(ReportBuilder.toCsv(doc, spreadsheetSafe = true).toByteArray(Charsets.UTF_8))
                        }
                    },
                    enabled = !isSharing,
                    modifier = Modifier.weight(1f),
                ) { Text("Share CSV") }
            }

            PremiumCard {
                val previewText = remember(previewLines, visiblePreviewLines) { previewLines.take(visiblePreviewLines).joinToString("\n") }
                Text(previewText, modifier = Modifier.padding(14.dp), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                // The shared file always has every line. Drawing thousands of them here at once would freeze the app.
                if (previewLines.size > visiblePreviewLines) {
                    TextButton(onClick = { visiblePreviewLines += REPORT_PREVIEW_PAGE_LINES }, modifier = Modifier.fillMaxWidth()) {
                        Text("${stringResource(R.string.logs_load_more)} (${previewLines.size - visiblePreviewLines})")
                    }
                }
            }
        }
    }
}
