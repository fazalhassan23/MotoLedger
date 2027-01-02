package com.personal.vehicleledger.widgets

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.personal.vehicleledger.MainActivity
import com.personal.vehicleledger.VehicleLedgerApp
import com.pvl.domain.ConsumptionEngine
import com.pvl.domain.Economy
import com.pvl.domain.EconomyUnit
import com.pvl.domain.SegmentQuality
import com.pvl.domain.plain
import com.pvl.domain.toDecimalOrNull
import java.math.RoundingMode

class DashboardWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as VehicleLedgerApp
        val prefs = app.container.prefs.current()
        val vehicles = app.container.db.vehicleDao().getAll()
        val vehicle = vehicles.firstOrNull { it.id == (prefs.pinnedWidgetVehicleId ?: prefs.activeVehicleId) }
            ?: vehicles.firstOrNull { it.archived == 0 }

        var title = "No vehicle"
        var subtitle = "Tap to set up"
        if (vehicle != null) {
            title = vehicle.name
            if (prefs.privacyMode) {
                subtitle = "Privacy mode active"
            } else {
                val tanks = app.container.db.vehicleDao().getTanks(vehicle.id)
                val unit = tanks.firstOrNull()?.let { runCatching { EconomyUnit.valueOf(it.economyUnit) }.getOrNull() } ?: EconomyUnit.KM_PER_L
                val segs = app.container.db.fuelDao().getSegments(vehicle.id)
                val latest = segs.lastOrNull { it.quality == SegmentQuality.MEASURED.name }
                val dist = latest?.distanceM ?: 0L
                val q = latest?.consumedDecimal?.toDecimalOrNull()
                val econ = if (dist > 0 && q != null) Economy.compute(dist, q, unit)?.setScale(2, RoundingMode.HALF_EVEN)?.plain() else null
                subtitle = if (econ != null) "Latest: $econ ${unit.label}" else "No measured economy yet"
            }
        }

        provideContent {
            GlanceTheme {
                DashboardWidgetContent(context, title, subtitle)
            }
        }
    }
}

@Composable
private fun DashboardWidgetContent(context: Context, title: String, subtitle: String) {
    val openHome = Intent(context, MainActivity::class.java)
    val addFuel = Intent(context, MainActivity::class.java).apply { data = Uri.parse("pvl://add-fuel") }
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(GlanceTheme.colors.surface)
            .padding(12.dp)
            .clickable(actionStartActivity(openHome))
    ) {
        Text(title, style = TextStyle(fontWeight = FontWeight.Bold, fontSize = 15.sp, color = GlanceTheme.colors.onSurface))
        Spacer(GlanceModifier.height(4.dp))
        Text(subtitle, style = TextStyle(fontSize = 13.sp, color = GlanceTheme.colors.onSurfaceVariant))
        Spacer(GlanceModifier.height(8.dp))
        Row {
            Text(
                "+ Fuel",
                style = TextStyle(fontWeight = FontWeight.Medium, color = GlanceTheme.colors.primary),
                modifier = GlanceModifier.padding(6.dp).clickable(actionStartActivity(addFuel)),
            )
            Spacer(GlanceModifier.width(12.dp))
            Text(
                "Trips",
                style = TextStyle(fontWeight = FontWeight.Medium, color = GlanceTheme.colors.primary),
                modifier = GlanceModifier.padding(6.dp).clickable(
                    actionStartActivity(Intent(context, MainActivity::class.java).apply { data = Uri.parse("pvl://trips") })
                ),
            )
        }
    }
}

class DashboardWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = DashboardWidget()
}

internal fun tripWidgetLabel(sessionStatus: String?): String = when (sessionStatus) {
    null -> "Start / Manage Trip"
    "PAUSED" -> "Trip Paused"
    "RECOVERABLE" -> "Trip Interrupted"
    "FINALIZING" -> "Saving Trip"
    else -> "Trip Recording Active"
}

class QuickTripWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val tripDao = (context.applicationContext as VehicleLedgerApp).container.db.tripDao()
        val sessionAtStart = tripDao.getActiveSession()
        provideContent {
            // Android keeps this running for a while and an update then only draws it again, so a
            // session read once above would go stale. Following it here keeps the label right.
            val session by remember { tripDao.observeActiveSession() }.collectAsState(sessionAtStart)
            val deepLinkUri = if (session != null) "pvl://live-trip" else "pvl://trips"
            GlanceTheme {
                Column(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .background(GlanceTheme.colors.surface)
                        .padding(12.dp)
                        .clickable(
                            actionStartActivity(
                                Intent(context, MainActivity::class.java).apply { data = Uri.parse(deepLinkUri) }
                            )
                        )
                ) {
                    Text("Quick Trip", style = TextStyle(fontWeight = FontWeight.Bold, fontSize = 14.sp, color = GlanceTheme.colors.onSurface))
                    Spacer(GlanceModifier.height(4.dp))
                    Text(tripWidgetLabel(session?.status), style = TextStyle(fontSize = 12.sp, color = GlanceTheme.colors.primary))
                }
            }
        }
    }
}

class QuickTripWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = QuickTripWidget()
}
