package com.personal.vehicleledger.providers

import android.content.Context
import com.personal.vehicleledger.data.SecureCredentialStore
import com.pvl.domain.DomainError
import com.pvl.domain.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

data class RouteOptions(
    val preference: String = "fastest", // fastest, shortest
    val avoidHighways: Boolean = false,
    val avoidTolls: Boolean = false,
    val avoidBorders: Boolean = false,
)

data class RouteAlternative(
    val label: String,
    val distanceM: Double,
    val etaSeconds: Long,
    val polyline: List<GeoPoint>,
    val provider: String,
    val trafficSupported: Boolean = false,
    val tollsIncluded: Boolean = false,
)

/**
 * FR-19 OpenRouteService directions adapter.
 * Requires an owner-supplied ORS API key in [SecureCredentialStore]; otherwise reports
 * [ProviderCapability.NOT_CONFIGURED] and callers fall back to manual-distance estimation.
 */
class OpenRouteServiceProvider(
    private val context: Context,
    private val creds: SecureCredentialStore,
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun capability(): ProviderCapability = when {
        creds.get(SecureCredentialStore.KEY_ORS_API_KEY).isNullOrBlank() -> ProviderCapability.NOT_CONFIGURED
        !ProviderHttp.isOnline(context) -> ProviderCapability.OFFLINE
        else -> ProviderCapability.READY
    }

    suspend fun computeRoute(
        points: List<GeoPoint>,
        options: RouteOptions,
    ): ProviderResult<List<RouteAlternative>> = withContext(Dispatchers.IO) {
        val apiKey = creds.get(SecureCredentialStore.KEY_ORS_API_KEY)
        if (apiKey.isNullOrBlank()) {
            return@withContext ProviderResult.Err(DomainError.NotConfigured("OpenRouteService API key"))
        }
        if (points.size < 2) {
            return@withContext ProviderResult.Err(DomainError.Validation("waypoints", "NEED_TWO_POINTS"))
        }
        if (!ProviderHttp.isOnline(context)) {
            return@withContext ProviderResult.Err(DomainError.Offline)
        }

        val coordsJson = points.joinToString(",") { "[${it.lon},${it.lat}]" }
        val avoids = buildList {
            if (options.avoidHighways) add("\"highways\"")
            if (options.avoidTolls) add("\"tollways\"")
            if (options.avoidBorders) add("\"borders\"")
        }
        val avoidBlock = if (avoids.isEmpty()) "" else ",\"options\":{\"avoid_features\":[${avoids.joinToString(",")}]}"
        val payload = """{"coordinates":[$coordsJson],"preference":"${options.preference}"$avoidBlock}"""

        val req = Request.Builder()
            .url("https://api.openrouteservice.org/v2/directions/driving-car/geojson")
            .header("Authorization", apiKey)
            .header("Content-Type", "application/json")
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()

        when (val res = ProviderHttp.executeIdempotent(req, maxRetries = 1)) {
            is ProviderResult.Err -> res
            is ProviderResult.Ok -> parseOrsGeoJson(res.value, options.preference)
        }
    }

    fun parseOrsGeoJson(raw: String, label: String): ProviderResult<List<RouteAlternative>> {
        return try {
            val root = json.parseToJsonElement(raw).jsonObject
            val features = root["features"]?.jsonArray
                ?: return ProviderResult.Err(DomainError.ProviderError(null, "Missing GeoJSON features"))
            val alts = features.mapIndexedNotNull { idx, feat ->
                val fObj = feat.jsonObject
                val summary = fObj["properties"]?.jsonObject?.get("summary")?.jsonObject
                val dist = summary?.get("distance")?.jsonPrimitive?.doubleOrNull ?: return@mapIndexedNotNull null
                val dur = summary["duration"]?.jsonPrimitive?.doubleOrNull?.toLong() ?: 0L
                val coords = fObj["geometry"]?.jsonObject?.get("coordinates")?.jsonArray ?: return@mapIndexedNotNull null
                val line = coords.mapNotNull { c ->
                    val arr = c.jsonArray
                    val lon = arr.getOrNull(0)?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                    val lat = arr.getOrNull(1)?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                    GeoPoint(lat, lon)
                }
                RouteAlternative(
                    label = if (idx == 0) label.replaceFirstChar { it.uppercase() } else "Alternative ${idx + 1}",
                    distanceM = dist,
                    etaSeconds = dur,
                    polyline = line,
                    provider = "OPENROUTESERVICE",
                    trafficSupported = false,
                    tollsIncluded = false,
                )
            }
            if (alts.isEmpty()) ProviderResult.Err(DomainError.ProviderError(null, "No route returned"))
            else ProviderResult.Ok(alts)
        } catch (e: Exception) {
            ProviderResult.Err(DomainError.ProviderError(null, "Malformed ORS response: ${e.message ?: "error"}"))
        }
    }
}
