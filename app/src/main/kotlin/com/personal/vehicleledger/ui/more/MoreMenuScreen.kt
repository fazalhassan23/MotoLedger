package com.personal.vehicleledger.ui.more

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.personal.vehicleledger.R
import com.personal.vehicleledger.ui.components.IconSquircle
import com.personal.vehicleledger.ui.components.PremiumCard
import com.personal.vehicleledger.ui.components.ScreenHeader
import com.personal.vehicleledger.ui.theme.LedgerTheme
import com.pvl.domain.*
import com.pvl.domain.report.*

@Composable
fun MoreMenuScreen(
    onOpenGarage: () -> Unit,
    onOpenReminders: () -> Unit,
    onOpenAnalytics: () -> Unit,
    onOpenReports: () -> Unit,
    onOpenCalculator: () -> Unit,
    onOpenBackupImport: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val groups = listOf(
        "Vehicles & maintenance" to listOf(
            MoreMenuRow(stringResource(R.string.more_garage), "Vehicles, fuel tanks, archive", Icons.Default.DirectionsCar, LedgerTheme.colors.odometer.container, LedgerTheme.colors.odometer.content, onOpenGarage),
            MoreMenuRow(stringResource(R.string.more_reminders), "Service alerts and repeating costs", Icons.Default.NotificationsActive, LedgerTheme.colors.fuel.container, LedgerTheme.colors.fuel.content, onOpenReminders),
        ),
        "Insights & exports" to listOf(
            MoreMenuRow(stringResource(R.string.more_analytics), "Economy trends, spend and price charts", Icons.Default.Analytics, LedgerTheme.colors.economy.container, LedgerTheme.colors.economy.content, onOpenAnalytics),
            MoreMenuRow(stringResource(R.string.more_reports), "Share a PDF or CSV of your records", Icons.Default.Description, LedgerTheme.colors.expense.container, LedgerTheme.colors.expense.content, onOpenReports),
            MoreMenuRow(stringResource(R.string.more_calculator), "Trip cost, range and fuel economy", Icons.Default.Calculate, LedgerTheme.colors.neutral.container, LedgerTheme.colors.neutral.content, onOpenCalculator),
        ),
        "Backup & settings" to listOf(
            MoreMenuRow(stringResource(R.string.more_backup), "Save, restore or bring in your records", Icons.Default.Backup, LedgerTheme.colors.odometer.container, LedgerTheme.colors.odometer.content, onOpenBackupImport),
            MoreMenuRow(stringResource(R.string.more_settings), "Appearance, language, lock and alerts", Icons.Default.Settings, LedgerTheme.colors.neutral.container, LedgerTheme.colors.neutral.content, onOpenSettings),
        ),
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            ScreenHeader(stringResource(R.string.more_header_title), subtitle = stringResource(R.string.more_header_subtitle))
        }
        items(groups) { (groupTitle, rows) ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(groupTitle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                PremiumCard {
                    rows.forEachIndexed { idx, row ->
                        if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { row.onClick() }.padding(horizontal = 14.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconSquircle(row.icon, row.bg, row.fg)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(row.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(row.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

private data class MoreMenuRow(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val bg: Color,
    val fg: Color,
    val onClick: () -> Unit,
)
