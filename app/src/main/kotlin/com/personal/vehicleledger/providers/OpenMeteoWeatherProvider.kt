package com.personal.vehicleledger.providers

import android.content.Context
import com.pvl.domain.DomainError
import com.pvl.domain.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

data class WeatherObservationResult(
    val observedMs: Long,
    val temperatureC: String,
    val humidityPercent: String?,
    val condition: String,
    val source: String,
    val rawJson: String,
)

/**
 * FR-08 opt-in weather adapter backed by Open-Meteo current & historical archive APIs.
 * Never substitutes today's forecast for past events.
 */
class OpenMeteoWeatherProvider(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }

    fun capability(optInEnabled: Boolean): ProviderCapability = when {
        !optInEnabled -> ProviderCapability.OPT_IN_DISABLED
        !ProviderHttp.isOnline(context) -> ProviderCapability.OFFLINE
        else -> ProviderCapability.READY
    }

    suspend fun fetchAt(point: GeoPoint, at: Instant, optInEnabled: Boolean, now: Instant = Instant.now()): ProviderResult<WeatherObservationResult> =
        withContext(Dispatchers.IO) {
            if (!optInEnabled) return@withContext ProviderResult.Err(DomainError.NotConfigured("Weather lookup is opt-in"))
            if (!ProviderHttp.isOnline(context)) return@withContext ProviderResult.Err(DomainError.Offline)

            val eventDate = at.atZone(ZoneOffset.UTC).toLocalDate()
            val today = now.atZone(ZoneOffset.UTC).toLocalDate()
            if (eventDate.isAfter(today)) {
                return@withContext ProviderResult.Err(DomainError.UnsupportedCapability("Future weather lookup"))
            }

            val daysAgo = ChronoUnit.DAYS.between(eventDate, today)
            val baseUrl = if (daysAgo > 2) "https://archive-api.open-meteo.com/v1/archive" else "https://api.open-meteo.com/v1/forecast"
            val url = "$baseUrl?latitude=${point.lat}&longitude=${point.lon}&hourly=temperature_2m,relative_humidity_2m,weather_code&start_date=$eventDate&end_date=$eventDate&timezone=UTC"
            val req = Request.Builder().url(url).get().build()
            when (val res = ProviderHttp.executeIdempotent(req)) {
                is ProviderResult.Err -> res
                is ProviderResult.Ok -> parseOpenMeteoJson(res.value, at, if (daysAgo > 2) "OPEN_METEO_ARCHIVE" else "OPEN_METEO_FORECAST")
            }
        }

    fun parseOpenMeteoJson(raw: String, targetInstant: Instant, source: String): ProviderResult<WeatherObservationResult> {
        return try {
            val root = json.parseToJsonElement(raw).jsonObject
            val hourly = root["hourly"]?.jsonObject
                ?: return ProviderResult.Err(DomainError.ProviderError(null, "Missing hourly weather payload"))
            val times = hourly["time"]?.jsonArray ?: return ProviderResult.Err(DomainError.ProviderError(null, "Missing times"))
            val temps = hourly["temperature_2m"]?.jsonArray ?: return ProviderResult.Err(DomainError.ProviderError(null, "Missing temperature"))
            val hums = hourly["relative_humidity_2m"]?.jsonArray
            val codes = hourly["weather_code"]?.jsonArray

            val targetHour = targetInstant.atZone(ZoneOffset.UTC).hour.coerceIn(0, (times.size - 1).coerceAtLeast(0))
            if (temps.isEmpty()) return ProviderResult.Err(DomainError.ProviderError(null, "Empty weather series"))
            val tempVal = temps[targetHour].jsonPrimitive.doubleOrNull
                ?: return ProviderResult.Err(DomainError.UnsupportedCapability("No observation recorded for requested hour"))
            val humVal = hums?.getOrNull(targetHour)?.jsonPrimitive?.doubleOrNull
            val codeVal = codes?.getOrNull(targetHour)?.jsonPrimitive?.intOrNull
            ProviderResult.Ok(
                WeatherObservationResult(
                    observedMs = targetInstant.toEpochMilli(),
                    temperatureC = tempVal.toString(),
                    humidityPercent = humVal?.toString(),
                    condition = wmoCodeLabel(codeVal),
                    source = source,
                    rawJson = raw,
                )
            )
        } catch (e: Exception) {
            ProviderResult.Err(DomainError.ProviderError(null, "Malformed weather response: ${e.message ?: "error"}"))
        }
    }

    private fun wmoCodeLabel(code: Int?): String = when (code) {
        0 -> "Clear"
        1, 2, 3 -> "Partly cloudy"
        45, 48 -> "Fog"
        51, 53, 55, 61, 63, 65 -> "Rain"
        80, 81, 82 -> "Showers"
        95, 96, 99 -> "Thunderstorm"
        null -> "Observed"
        else -> "WMO-$code"
    }
}
