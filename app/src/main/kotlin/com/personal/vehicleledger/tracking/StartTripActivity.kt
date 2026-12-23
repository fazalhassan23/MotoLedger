package com.personal.vehicleledger.tracking

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import com.personal.vehicleledger.MainActivity
import com.personal.vehicleledger.R
import com.personal.vehicleledger.VehicleLedgerApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Starts or resumes a trip for the Quick Settings tile and the Bluetooth notification, then shows it in the app.
 * Since Android 11 a recording that starts while the app is out of sight gets no location, so this has to be on
 * screen for a moment. If the trip can't start, it says why and opens the Trips page.
 */
class StartTripActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            val step = withContext(Dispatchers.IO) { nextStep() }
            val refusal = when (step) {
                is Step.Record -> record(step.service)
                Step.ShowTrip -> null
                is Step.Refuse -> step.reason
            }
            lifecycle.withResumed {
                refusal?.let { Toast.makeText(this@StartTripActivity, it, Toast.LENGTH_LONG).show() }
                openApp(if (refusal == null) "pvl://live-trip" else "pvl://trips")
                finish()
            }
        }
    }

    private sealed interface Step {
        data class Record(val service: Intent) : Step
        data object ShowTrip : Step
        data class Refuse(@StringRes val reason: Int) : Step
    }

    private suspend fun nextStep(): Step {
        val container = (application as VehicleLedgerApp).container
        val session = container.db.tripDao().getActiveSession()
        val wantsResume = intent.getBooleanExtra(EXTRA_RESUME, false) && session?.status in RESUMABLE
        if (session != null && !wantsResume) return Step.ShowTrip

        val hasPreciseLocation =
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!hasPreciseLocation) return Step.Refuse(R.string.trip_start_needs_permission)
        val locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        if (!LocationManagerCompat.isLocationEnabled(locationManager)) return Step.Refuse(R.string.trip_start_needs_location_on)
        if (wantsResume) {
            return Step.Record(Intent(this, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_RESUME))
        }

        val vehicles = container.db.vehicleDao().getAll().filter { it.archived == 0 }
        val wantedId = intent.getStringExtra(TripTrackingService.EXTRA_VEHICLE_ID)
            ?: container.prefs.preferences.first().activeVehicleId
        val vehicle = vehicles.firstOrNull { it.id == wantedId } ?: vehicles.firstOrNull()
            ?: return Step.Refuse(R.string.trip_start_needs_vehicle)
        val trigger = intent.getStringExtra(TripTrackingService.EXTRA_TRIGGER) ?: "MANUAL"
        return Step.Record(TripTrackingService.startIntent(this, vehicle.id, trigger))
    }

    /** Returns why the trip did not start, or null once it is recording. */
    private suspend fun record(service: Intent): Int? {
        val isAccepted = lifecycle.withResumed {
            runCatching { ContextCompat.startForegroundService(this, service) }.isSuccess
        }
        val tripDao = (application as VehicleLedgerApp).container.db.tripDao()
        val isRecording = isAccepted && withTimeoutOrNull(START_TIMEOUT_MS) {
            tripDao.observeActiveSession().first { it?.status == "RECORDING" }
        } != null
        return if (isRecording) null else R.string.trip_start_failed
    }

    private fun openApp(link: String) = startActivity(
        Intent(this, MainActivity::class.java)
            .setData(Uri.parse(link))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    )

    companion object {
        private const val EXTRA_RESUME = "resume"
        private const val START_TIMEOUT_MS = 5_000L
        private val RESUMABLE = setOf("PAUSED", "RECOVERABLE")

        /** Without a [vehicleId] the trip is for the vehicle selected in the app. */
        fun startIntent(context: Context, trigger: String, vehicleId: String? = null): Intent =
            Intent(context, StartTripActivity::class.java)
                .putExtra(TripTrackingService.EXTRA_TRIGGER, trigger)
                .putExtra(TripTrackingService.EXTRA_VEHICLE_ID, vehicleId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        fun resumeIntent(context: Context): Intent =
            Intent(context, StartTripActivity::class.java)
                .putExtra(EXTRA_RESUME, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
