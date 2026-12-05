package com.personal.vehicleledger.providers

import android.content.Context
import com.personal.vehicleledger.data.SecureCredentialStore
import com.personal.vehicleledger.data.db.StationEntity
import com.personal.vehicleledger.data.db.StationPriceEntity
import com.pvl.domain.DomainError
import com.pvl.domain.FuelFamily
import com.pvl.domain.GeoPoint
import com.pvl.domain.QuantityUnit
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
import java.net.URLEncoder
import java.util.UUID

/**
 * FR-18 station POI and price feed adapters.
 * Local stations/prices work completely offline; Overpass POI discovery is opt-in;
 * external live price feeds require an explicit owner-configured lawful endpoint.
 */
class StationProviderManager(
    private val context: Context,
    private val creds: SecureCredentialStore,
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun poiCapability(overpassOptIn: Boolean): ProviderCapability = when {
        !overpassOptIn -> ProviderCapability.OPT_IN_DISABLED
        !ProviderHttp.isOnline(context) -> ProviderCapability.OFFLINE
        else -> ProviderCapability.READY
    }

    fun livePriceFeedCapability(customFeedUrl: String): ProviderCapability = when {
        customFeedUrl.isBlank() -> ProviderCapability.NOT_CONFIGURED
        !ProviderHttp.isOnline(context) -> ProviderCapability.OFFLINE
        else -> ProviderCapability.READY
    }

    suspend fun fetchNearbyOverpassStations(
        center: GeoPoint,
        radiusMetres: Int,
        overpassOptIn: Boolean,
    ): ProviderResult<List<StationEntity>> = withContext(Dispatchers.IO) {
        if (!overpassOptIn) return@withContext ProviderResult.Err(DomainError.NotConfigured("Station discovery is opt-in"))
        if (!ProviderHttp.isOnline(context)) return@withContext ProviderResult.Err(DomainError.Offline)

        val r = radiusMetres.coerceIn(500, 50_000)
        val query = "[out:json][timeout:15];node[amenity=fuel](around:$r,${center.lat},${center.lon});out body;"
        val body = ("data=" + URLEncoder.encode(query, "UTF-8")).toRequestBody("application/x-www-form-urlencoded".toMediaType())
        val req = Request.Builder()
            .url("https://overpass-api.de/api/interpreter")
            .header("User-Agent", "PersonalVehicleLedger/1.0")
            .post(body)
            .build()
        when (val res = ProviderHttp.executeIdempotent(req, maxRetries = 1)) {
            is ProviderResult.Err -> res
            is ProviderResult.Ok -> parseOverpassJson(res.value)
        }
    }

    fun parseOverpassJson(raw: String, nowMs: Long = System.currentTimeMillis()): ProviderResult<List<StationEntity>> {
        return try {
            val root = json.parseToJsonElement(raw).jsonObject
            val elements = root["elements"]?.jsonArray ?: return ProviderResult.Ok(emptyList())
            val out = elements.mapNotNull { el ->
                val obj = el.jsonObject
                val id = obj["id"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val lat = obj["lat"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                val lon = obj["lon"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                val tags = obj["tags"]?.jsonObject
                val name = tags?.get("name")?.jsonPrimitive?.content ?: "Fuel Station #$id"
                val brand = tags?.get("brand")?.jsonPrimitive?.content
                val addr = listOfNotNull(
                    tags?.get("addr:street")?.jsonPrimitive?.content,
                    tags?.get("addr:city")?.jsonPrimitive?.content,
                ).joinToString(", ").ifEmpty { null }
                StationEntity(
                    id = UUID.randomUUID().toString(),
                    provider = "OVERPASS_OSM",
                    providerStationId = "node:$id",
                    name = name,
                    brand = brand,
                    address = addr,
                    latitude = lat,
                    longitude = lon,
                    observedMs = nowMs,
                )
            }
            ProviderResult.Ok(out)
        } catch (e: Exception) {
            ProviderResult.Err(DomainError.ProviderError(null, "Malformed Overpass payload: ${e.message ?: "error"}"))
        }
    }

    suspend fun fetchConfiguredPriceFeed(feedUrl: String): ProviderResult<List<Pair<StationEntity, StationPriceEntity>>> =
        withContext(Dispatchers.IO) {
            if (feedUrl.isBlank()) {
                return@withContext ProviderResult.Err(
                    DomainError.NotConfigured("No live price feed configured (regional live Bangladesh prices unavailable)")
                )
            }
            if (!feedUrl.startsWith("https://")) {
                return@withContext ProviderResult.Err(DomainError.Validation("feedUrl", "HTTPS_REQUIRED", "Only HTTPS feeds allowed"))
            }
            if (!ProviderHttp.isOnline(context)) return@withContext ProviderResult.Err(DomainError.Offline)
            val builder = Request.Builder().url(feedUrl).get()
            creds.get(SecureCredentialStore.KEY_PRICE_FEED_TOKEN)?.let {
                builder.header("Authorization", "Bearer $it")
            }
            when (val res = ProviderHttp.executeIdempotent(builder.build())) {
                is ProviderResult.Err -> res
                is ProviderResult.Ok -> parseCustomPriceFeed(res.value, feedUrl)
            }
        }

    fun parseCustomPriceFeed(
        raw: String,
        sourceRef: String,
        nowMs: Long = System.currentTimeMillis(),
    ): ProviderResult<List<Pair<StationEntity, StationPriceEntity>>> {
        return try {
            val arr = json.parseToJsonElement(raw).jsonObject["prices"]?.jsonArray
                ?: return ProviderResult.Ok(emptyList())
            val out = arr.mapNotNull { item ->
                val o = item.jsonObject
                val sid = o["stationId"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val name = o["stationName"]?.jsonPrimitive?.content ?: sid
                val fuel = runCatching { FuelFamily.valueOf(o["fuel"]?.jsonPrimitive?.content ?: "PETROL") }.getOrDefault(FuelFamily.PETROL)
                val unit = runCatching { QuantityUnit.valueOf(o["unit"]?.jsonPrimitive?.content ?: "L") }.getOrDefault(QuantityUnit.L)
                val price = o["price"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val currency = o["currency"]?.jsonPrimitive?.content ?: "BDT"
                val obsMs = o["observedMs"]?.jsonPrimitive?.content?.toLongOrNull() ?: nowMs
                val st = StationEntity(
                    id = UUID.randomUUID().toString(),
                    provider = "CONFIGURED_FEED",
                    providerStationId = sid,
                    name = name,
                    latitude = o["lat"]?.jsonPrimitive?.doubleOrNull,
                    longitude = o["lon"]?.jsonPrimitive?.doubleOrNull,
                    observedMs = obsMs,
                )
                val sp = StationPriceEntity(
                    id = UUID.randomUUID().toString(),
                    stationId = st.id,
                    fuelType = fuel.name,
                    dimension = fuel.dimension.name,
                    unit = unit.name,
                    priceDecimal = price,
                    currency = currency,
                    observedMs = obsMs,
                    source = "OFFICIAL_FEED",
                    quality = "CONFIRMED",
                    sourceRef = sourceRef,
                    recordedMs = nowMs,
                )
                st to sp
            }
            ProviderResult.Ok(out)
        } catch (e: Exception) {
            ProviderResult.Err(DomainError.ProviderError(null, "Malformed price feed: ${e.message ?: "error"}"))
        }
    }
}
