package com.personal.vehicleledger.car

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.model.Action
import androidx.car.app.model.CarLocation
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Metadata
import androidx.car.app.model.Place
import androidx.car.app.model.PlaceMarker
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.validation.HostValidator
import androidx.lifecycle.lifecycleScope
import com.personal.vehicleledger.BuildConfig
import com.personal.vehicleledger.R
import com.personal.vehicleledger.VehicleLedgerApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * FR-21 Android for Cars App Library POI service.
 * Enforces official host validation in release builds; exposes saved stations with navigation
 * handoff and current trip status without arbitrary phone UI mirroring.
 */
class VehicleLedgerCarAppService : CarAppService() {
    override fun createHostValidator(): HostValidator {
        return if ((applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0 || BuildConfig.DEBUG) {
            HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
        } else {
            HostValidator.Builder(applicationContext)
                .addAllowedHosts(R.array.pvl_car_hosts_allowlist)
                .build()
        }
    }

    override fun onCreateSession(): Session = object : Session() {
        override fun onCreateScreen(intent: Intent): Screen = MainCarScreen(carContext)
    }
}

class MainCarScreen(carContext: CarContext) : Screen(carContext) {
    private var rows: List<Pair<String, String>> = emptyList()
    private var loaded = false

    init {
        lifecycleScope.launch(Dispatchers.IO) {
            val app = carContext.applicationContext as VehicleLedgerApp
            val stations = app.container.db.stationDao().getAll().take(6)
            val prices = app.container.db.stationDao().getAllPrices().groupBy { it.stationId }
            rows = stations.map { st ->
                val latest = prices[st.id]?.maxByOrNull { it.observedMs }
                val priceStr = latest?.let { "${it.priceDecimal} ${it.currency}/${it.unit}" } ?: "No local price"
                val geo = if (st.latitude != null && st.longitude != null) "${st.latitude},${st.longitude}" else ""
                st.name to "$priceStr|$geo"
            }
            loaded = true
            invalidate()
        }
    }

    override fun onGetTemplate(): Template {
        val listBuilder = ItemList.Builder()
        if (!loaded) {
            listBuilder.addItem(Row.Builder().setTitle("Loading stations…").build())
        } else if (rows.isEmpty()) {
            listBuilder.addItem(
                Row.Builder()
                    .setTitle("No local stations saved")
                    .addText("Add stations on phone to view them in Android Auto.")
                    .build()
            )
        } else {
            for ((name, payload) in rows) {
                val parts = payload.split("|", limit = 2)
                val subtitle = parts[0]
                val geoStr = parts.getOrNull(1).orEmpty()
                val rowBuilder = Row.Builder()
                    .setTitle(name)
                    .addText(subtitle)
                if (geoStr.isNotEmpty()) {
                    val coords = geoStr.split(",")
                    val lat = coords[0].toDoubleOrNull()
                    val lon = coords[1].toDoubleOrNull()
                    if (lat != null && lon != null) {
                        rowBuilder.setMetadata(
                            Metadata.Builder().setPlace(
                                Place.Builder(CarLocation.create(lat, lon))
                                    .setMarker(PlaceMarker.Builder().build())
                                    .build()
                            ).build()
                        )
                        rowBuilder.setOnClickListener {
                            val navIntent = Intent(CarContext.ACTION_NAVIGATE, Uri.parse("geo:$lat,$lon?q=${Uri.encode(name)}"))
                            carContext.startCarApp(navIntent)
                        }
                    }
                }
                listBuilder.addItem(rowBuilder.build())
            }
        }

        return ListTemplate.Builder()
            .setTitle("Personal Vehicle Ledger")
            .setHeaderAction(Action.APP_ICON)
            .setSingleList(listBuilder.build())
            .build()
    }
}
