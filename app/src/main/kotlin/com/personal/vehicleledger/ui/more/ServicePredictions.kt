package com.personal.vehicleledger.ui.more

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.personal.vehicleledger.data.db.OdoObservationEntity
import com.personal.vehicleledger.data.db.ReminderEntity
import com.pvl.domain.*
import com.pvl.domain.report.*
import java.time.LocalDate

/** Valid readings by day, for working out how far the vehicle usually goes. */
internal fun datedOdometer(observations: List<OdoObservationEntity>): List<Pair<LocalDate, Long>> =
    observations.filter { it.valid == 1 }.mapNotNull { o ->
        runCatching { LocalDate.parse(o.localDatetime.take(10)) to o.logicalM }.getOrNull()
    }

/** When each reminder with an odometer target is likely to fall due, by reminder id. */
internal fun servicePredictions(
    reminders: List<ReminderEntity>,
    odometer: List<Pair<LocalDate, Long>>,
    today: LocalDate,
): Map<String, ServicePrediction> = buildMap {
    for (r in reminders) {
        val dueOdoM = r.dueOdoM ?: continue
        Analytics.predictServiceEta(odometer, dueOdoM, today)?.let { put(r.id, it) }
    }
}
