package com.personal.vehicleledger.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "vehicle")
data class VehicleEntity(
    @PrimaryKey val id: String,
    val name: String,
    val kind: String,
    val make: String? = null,
    val model: String? = null,
    @ColumnInfo(name = "model_year") val modelYear: Int? = null,
    val vin: String? = null,
    val plate: String? = null,
    @ColumnInfo(name = "insurance_ref") val insuranceRef: String? = null,
    val description: String? = null,
    val currency: String = "BDT",
    @ColumnInfo(name = "distance_unit") val distanceUnit: String = "KM",
    val timezone: String = "Asia/Dhaka",
    val archived: Int = 0,
    @ColumnInfo(name = "sort_order") val sortOrder: Int = 0,
    @ColumnInfo(name = "acquired_date") val acquiredDate: String? = null,
    @ColumnInfo(name = "purchase_price_decimal") val purchasePriceDecimal: String? = null,
    @ColumnInfo(name = "purchase_date") val purchaseDate: String? = null,
    @ColumnInfo(name = "resale_value_decimal") val resaleValueDecimal: String? = null,
    @ColumnInfo(name = "created_ms") val createdMs: Long,
    @ColumnInfo(name = "updated_ms") val updatedMs: Long,
)

@Serializable
@Entity(
    tableName = "tank",
    foreignKeys = [
        ForeignKey(
            entity = VehicleEntity::class,
            parentColumns = ["id"],
            childColumns = ["vehicle_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["vehicle_id", "slot"], unique = true),
        Index(value = ["vehicle_id", "id"], unique = true),
    ],
)
data class TankEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "vehicle_id") val vehicleId: String,
    val slot: Int,
    val name: String,
    @ColumnInfo(name = "fuel_family") val fuelFamily: String,
    val dimension: String,
    @ColumnInfo(name = "canonical_unit") val canonicalUnit: String,
    @ColumnInfo(name = "display_unit") val displayUnit: String,
    @ColumnInfo(name = "economy_unit") val economyUnit: String,
    @ColumnInfo(name = "capacity_decimal") val capacityDecimal: String? = null,
    @ColumnInfo(name = "reserve_decimal") val reserveDecimal: String? = null,
    val active: Int = 1,
)

@Serializable
@Entity(
    tableName = "odo_segment",
    foreignKeys = [
        ForeignKey(
            entity = VehicleEntity::class,
            parentColumns = ["id"],
            childColumns = ["vehicle_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["vehicle_id", "id"], unique = true),
    ],
)
data class OdoSegmentEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "vehicle_id") val vehicleId: String,
    @ColumnInfo(name = "start_ms") val startMs: Long? = null,
    @ColumnInfo(name = "raw_start_m") val rawStartM: Long,
    @ColumnInfo(name = "offset_m") val offsetM: Long,
    val reason: String,
    @ColumnInfo(name = "created_ms") val createdMs: Long,
)

@Serializable
@Entity(
    tableName = "odo_observation",
    foreignKeys = [
        ForeignKey(
            entity = VehicleEntity::class,
            parentColumns = ["id"],
            childColumns = ["vehicle_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = OdoSegmentEntity::class,
            parentColumns = ["vehicle_id", "id"],
            childColumns = ["vehicle_id", "segment_id"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index(value = ["vehicle_id", "id"], unique = true),
        Index(value = ["vehicle_id", "segment_id"]),
        Index(value = ["vehicle_id", "local_datetime", "source_ordinal"]),
    ],
)
data class OdoObservationEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "vehicle_id") val vehicleId: String,
    @ColumnInfo(name = "segment_id") val segmentId: String,
    @ColumnInfo(name = "event_ms") val eventMs: Long? = null,
    @ColumnInfo(name = "local_datetime") val localDatetime: String,
    val zone: String,
    @ColumnInfo(name = "time_precision") val timePrecision: String,
    @ColumnInfo(name = "source_ordinal") val sourceOrdinal: Int = 0,
    @ColumnInfo(name = "raw_decimal") val rawDecimal: String,
    @ColumnInfo(name = "raw_unit") val rawUnit: String,
    @ColumnInfo(name = "raw_m") val rawM: Long,
    @ColumnInfo(name = "logical_m") val logicalM: Long,
    val origin: String,
    val valid: Int = 1,
    val note: String? = null,
)

@Serializable
@Entity(
    tableName = "station",
    indices = [
        Index(value = ["provider", "provider_station_id"], unique = true),
    ],
)
data class StationEntity(
    @PrimaryKey val id: String,
    val provider: String = "LOCAL",
    @ColumnInfo(name = "provider_station_id") val providerStationId: String? = null,
    val name: String,
    val brand: String? = null,
    val address: String? = null,
    @ColumnInfo(name = "country_code") val countryCode: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    @ColumnInfo(name = "services_json") val servicesJson: String? = null,
    val note: String? = null,
    @ColumnInfo(name = "personal_like") val personalLike: Int = 0,
    @ColumnInfo(name = "provider_likes") val providerLikes: Int? = null,
    @ColumnInfo(name = "provider_visits") val providerVisits: Int? = null,
    @ColumnInfo(name = "observed_ms") val observedMs: Long? = null,
)

@Serializable
@Entity(
    tableName = "favorite_station",
    foreignKeys = [
        ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicle_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = StationEntity::class, parentColumns = ["id"], childColumns = ["station_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [
        Index(value = ["vehicle_id", "station_id"], unique = true),
        Index(value = ["station_id"]),
    ],
)
data class FavoriteStationEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "vehicle_id") val vehicleId: String,
    @ColumnInfo(name = "station_id") val stationId: String,
    @ColumnInfo(name = "created_ms") val createdMs: Long,
)

@Serializable
@Entity(
    tableName = "station_price",
    foreignKeys = [
        ForeignKey(entity = StationEntity::class, parentColumns = ["id"], childColumns = ["station_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [
        Index(value = ["station_id", "fuel_type", "currency", "unit", "observed_ms"]),
    ],
)
data class StationPriceEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "station_id") val stationId: String,
    @ColumnInfo(name = "fuel_type") val fuelType: String,
    val dimension: String,
    val unit: String,
    @ColumnInfo(name = "price_decimal") val priceDecimal: String,
    val currency: String,
    @ColumnInfo(name = "observed_ms") val observedMs: Long,
    val source: String,
    val quality: String,
    @ColumnInfo(name = "source_ref") val sourceRef: String? = null,
    @ColumnInfo(name = "recorded_ms") val recordedMs: Long,
)

@Serializable
@Entity(tableName = "weather_observation")
data class WeatherObservationEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "observed_ms") val observedMs: Long? = null,
    @ColumnInfo(name = "temperature_c_decimal") val temperatureCDecimal: String? = null,
    val condition: String? = null,
    @ColumnInfo(name = "humidity_decimal") val humidityDecimal: String? = null,
    val source: String,
    val status: String,
    @ColumnInfo(name = "raw_json") val rawJson: String? = null,
)

@Serializable
@Entity(
    tableName = "fuel_entry",
    foreignKeys = [
        ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicle_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = TankEntity::class, parentColumns = ["vehicle_id", "id"], childColumns = ["vehicle_id", "tank_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = OdoObservationEntity::class, parentColumns = ["vehicle_id", "id"], childColumns = ["vehicle_id", "odo_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = StationEntity::class, parentColumns = ["id"], childColumns = ["station_id"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(entity = WeatherObservationEntity::class, parentColumns = ["id"], childColumns = ["weather_id"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [
        Index(value = ["odo_id"], unique = true),
        Index(value = ["vehicle_id", "id"], unique = true),
        Index(value = ["vehicle_id", "tank_id"]),
        Index(value = ["vehicle_id", "odo_id"]),
        Index(value = ["station_id"]),
        Index(value = ["weather_id"]),
        Index(value = ["vehicle_id", "local_datetime", "source_ordinal"]),
        Index(value = ["tank_id", "local_datetime", "source_ordinal"]),
    ],
)
data class FuelEntryEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "vehicle_id") val vehicleId: String,
    @ColumnInfo(name = "tank_id") val tankId: String,
    @ColumnInfo(name = "odo_id") val odoId: String,
    @ColumnInfo(name = "event_ms") val eventMs: Long? = null,
    @ColumnInfo(name = "local_datetime") val localDatetime: String,
    val zone: String,
    @ColumnInfo(name = "time_precision") val timePrecision: String,
    @ColumnInfo(name = "source_ordinal") val sourceOrdinal: Int = 0,
    @ColumnInfo(name = "fuel_type") val fuelType: String,
    @ColumnInfo(name = "quantity_decimal") val quantityDecimal: String,
    @ColumnInfo(name = "quantity_unit") val quantityUnit: String,
    @ColumnInfo(name = "original_quantity") val originalQuantity: String,
    @ColumnInfo(name = "original_unit") val originalUnit: String,
    @ColumnInfo(name = "unit_price_decimal") val unitPriceDecimal: String? = null,
    @ColumnInfo(name = "paid_decimal") val paidDecimal: String? = null,
    @ColumnInfo(name = "gross_decimal") val grossDecimal: String? = null,
    @ColumnInfo(name = "discount_decimal") val discountDecimal: String? = null,
    @ColumnInfo(name = "discount_kind") val discountKind: String? = null,
    @ColumnInfo(name = "discount_input_decimal") val discountInputDecimal: String? = null,
    val currency: String,
    @ColumnInfo(name = "price_quality") val priceQuality: String = "UNKNOWN",
    @ColumnInfo(name = "fill_kind") val fillKind: String,
    @ColumnInfo(name = "missed_previous") val missedPrevious: Int = 0,
    @ColumnInfo(name = "excluded_distance_m") val excludedDistanceM: Long = 0,
    @ColumnInfo(name = "before_level_decimal") val beforeLevelDecimal: String? = null,
    @ColumnInfo(name = "after_level_decimal") val afterLevelDecimal: String? = null,
    @ColumnInfo(name = "capacity_at_event_decimal") val capacityAtEventDecimal: String? = null,
    @ColumnInfo(name = "level_quality") val levelQuality: String? = null,
    @ColumnInfo(name = "station_id") val stationId: String? = null,
    @ColumnInfo(name = "station_label") val stationLabel: String? = null,
    val city: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    @ColumnInfo(name = "weather_id") val weatherId: String? = null,
    val notes: String? = null,
    @ColumnInfo(name = "created_ms") val createdMs: Long,
    @ColumnInfo(name = "updated_ms") val updatedMs: Long,
)

@Serializable
@Entity(
    tableName = "consumption_segment",
    foreignKeys = [
        ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicle_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = TankEntity::class, parentColumns = ["vehicle_id", "id"], childColumns = ["vehicle_id", "tank_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = FuelEntryEntity::class, parentColumns = ["id"], childColumns = ["start_fuel_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = FuelEntryEntity::class, parentColumns = ["id"], childColumns = ["end_fuel_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [
        Index(value = ["tank_id", "start_fuel_id", "end_fuel_id"], unique = true),
        Index(value = ["vehicle_id", "tank_id"]),
        Index(value = ["start_fuel_id"]),
        Index(value = ["end_fuel_id"]),
    ],
)
data class ConsumptionSegmentEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "vehicle_id") val vehicleId: String,
    @ColumnInfo(name = "tank_id") val tankId: String,
    @ColumnInfo(name = "start_fuel_id") val startFuelId: String,
    @ColumnInfo(name = "end_fuel_id") val endFuelId: String,
    @ColumnInfo(name = "distance_m") val distanceM: Long,
    @ColumnInfo(name = "consumed_decimal") val consumedDecimal: String? = null,
    @ColumnInfo(name = "canonical_unit") val canonicalUnit: String,
    @ColumnInfo(name = "cost_estimate_decimal") val costEstimateDecimal: String? = null,
    val currency: String? = null,
    val quality: String,
    val reason: String? = null,
    @ColumnInfo(name = "price_model") val priceModel: String? = null,
    @ColumnInfo(name = "algorithm_version") val algorithmVersion: Int,
    @ColumnInfo(name = "generated_ms") val generatedMs: Long,
)

@Serializable
@Entity(tableName = "cost_category")
data class CostCategoryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val color: String? = null,
    val icon: String? = null,
    @ColumnInfo(name = "sort_order") val sortOrder: Int = 0,
    val archived: Int = 0,
    @ColumnInfo(name = "created_ms") val createdMs: Long,
)

@Serializable
@Entity(
    tableName = "cost_template",
    foreignKeys = [
        ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicle_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = CostCategoryEntity::class, parentColumns = ["id"], childColumns = ["category_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [
        Index(value = ["vehicle_id", "id"], unique = true),
        Index(value = ["category_id"]),
    ],
)
data class CostTemplateEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "vehicle_id") val vehicleId: String,
    @ColumnInfo(name = "category_id") val categoryId: String,
    val title: String,
    @ColumnInfo(name = "amount_decimal") val amountDecimal: String? = null,
    val currency: String,
    val direction: String,
    @ColumnInfo(name = "anchor_date") val anchorDate: String,
    @ColumnInfo(name = "interval_months") val intervalMonths: Int? = null,
    @ColumnInfo(name = "interval_days") val intervalDays: Int? = null,
    @ColumnInfo(name = "next_date") val nextDate: String? = null,
    @ColumnInfo(name = "auto_post") val autoPost: Int = 0,
    val status: String,
    val notes: String? = null,
    @ColumnInfo(name = "created_ms") val createdMs: Long,
    @ColumnInfo(name = "updated_ms") val updatedMs: Long,
)

@Serializable
@Entity(
    tableName = "cost_entry",
    foreignKeys = [
        ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicle_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = CostCategoryEntity::class, parentColumns = ["id"], childColumns = ["category_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = OdoObservationEntity::class, parentColumns = ["vehicle_id", "id"], childColumns = ["vehicle_id", "odo_id"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(entity = CostTemplateEntity::class, parentColumns = ["id"], childColumns = ["template_id"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [
        Index(value = ["odo_id"], unique = true),
        Index(value = ["vehicle_id", "id"], unique = true),
        Index(value = ["template_id", "occurrence_date"], unique = true),
        Index(value = ["vehicle_id", "odo_id"]),
        Index(value = ["vehicle_id", "local_datetime"]),
        Index(value = ["category_id", "local_datetime"]),
    ],
)
data class CostEntryEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "vehicle_id") val vehicleId: String,
    @ColumnInfo(name = "category_id") val categoryId: String,
    @ColumnInfo(name = "odo_id") val odoId: String? = null,
    val title: String,
    @ColumnInfo(name = "event_ms") val eventMs: Long? = null,
    @ColumnInfo(name = "local_datetime") val localDatetime: String,
    val zone: String,
    @ColumnInfo(name = "time_precision") val timePrecision: String,
    @ColumnInfo(name = "source_ordinal") val sourceOrdinal: Int = 0,
    @ColumnInfo(name = "amount_decimal") val amountDecimal: String? = null,
    val currency: String,
    val direction: String,
    val status: String,
    val vendor: String? = null,
    val place: String? = null,
    val notes: String? = null,
    @ColumnInfo(name = "template_id") val templateId: String? = null,
    @ColumnInfo(name = "occurrence_date") val occurrenceDate: String? = null,
    @ColumnInfo(name = "created_ms") val createdMs: Long,
    @ColumnInfo(name = "updated_ms") val updatedMs: Long,
)

@Serializable
@Entity(
    tableName = "reminder",
    foreignKeys = [
        ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicle_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = CostCategoryEntity::class, parentColumns = ["id"], childColumns = ["category_id"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(entity = CostEntryEntity::class, parentColumns = ["id"], childColumns = ["source_cost_id"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [
        Index(value = ["vehicle_id", "status", "due_date", "due_odo_m"]),
        Index(value = ["category_id"]),
        Index(value = ["source_cost_id"]),
    ],
)
data class ReminderEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "vehicle_id") val vehicleId: String,
    @ColumnInfo(name = "category_id") val categoryId: String? = null,
    @ColumnInfo(name = "source_cost_id") val sourceCostId: String? = null,
    val title: String,
    val note: String? = null,
    @ColumnInfo(name = "anchor_date") val anchorDate: String? = null,
    @ColumnInfo(name = "anchor_odo_m") val anchorOdoM: Long? = null,
    @ColumnInfo(name = "due_date") val dueDate: String? = null,
    @ColumnInfo(name = "due_odo_m") val dueOdoM: Long? = null,
    @ColumnInfo(name = "warning_days") val warningDays: Int = 7,
    @ColumnInfo(name = "warning_distance_m") val warningDistanceM: Long = 500_000,
    @ColumnInfo(name = "repeat_months") val repeatMonths: Int? = null,
    @ColumnInfo(name = "repeat_distance_m") val repeatDistanceM: Long? = null,
    val status: String,
    @ColumnInfo(name = "snooze_until_ms") val snoozeUntilMs: Long? = null,
    val occurrence: Int = 0,
    @ColumnInfo(name = "created_ms") val createdMs: Long,
    @ColumnInfo(name = "updated_ms") val updatedMs: Long,
)

@Serializable
@Entity(
    tableName = "reminder_completion",
    foreignKeys = [
        ForeignKey(entity = ReminderEntity::class, parentColumns = ["id"], childColumns = ["reminder_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = CostEntryEntity::class, parentColumns = ["id"], childColumns = ["linked_cost_id"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [
        Index(value = ["reminder_id", "occurrence"], unique = true),
        Index(value = ["linked_cost_id"]),
    ],
)
data class ReminderCompletionEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "reminder_id") val reminderId: String,
    val occurrence: Int,
    @ColumnInfo(name = "completed_date") val completedDate: String,
    @ColumnInfo(name = "completed_odo_m") val completedOdoM: Long? = null,
    @ColumnInfo(name = "previous_due_date") val previousDueDate: String? = null,
    @ColumnInfo(name = "previous_due_odo_m") val previousDueOdoM: Long? = null,
    @ColumnInfo(name = "next_due_date") val nextDueDate: String? = null,
    @ColumnInfo(name = "next_due_odo_m") val nextDueOdoM: Long? = null,
    @ColumnInfo(name = "linked_cost_id") val linkedCostId: String? = null,
    val notes: String? = null,
    @ColumnInfo(name = "created_ms") val createdMs: Long,
)

@Serializable
@Entity(tableName = "trip_category")
data class TripCategoryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val color: String? = null,
    val archived: Int = 0,
)

@Serializable
@Entity(
    tableName = "work_schedule",
    foreignKeys = [
        ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicle_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = TripCategoryEntity::class, parentColumns = ["id"], childColumns = ["category_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [
        Index(value = ["vehicle_id"]),
        Index(value = ["category_id"]),
    ],
)
data class WorkScheduleEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "vehicle_id") val vehicleId: String? = null,
    @ColumnInfo(name = "category_id") val categoryId: String,
    @ColumnInfo(name = "day_mask") val dayMask: Int,
    @ColumnInfo(name = "start_minute") val startMinute: Int,
    @ColumnInfo(name = "end_minute") val endMinute: Int,
    val zone: String,
    val active: Int = 1,
)

@Serializable
@Entity(
    tableName = "trip",
    foreignKeys = [
        ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicle_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = TripCategoryEntity::class, parentColumns = ["id"], childColumns = ["category_id"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(entity = OdoObservationEntity::class, parentColumns = ["vehicle_id", "id"], childColumns = ["vehicle_id", "odo_id"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [
        Index(value = ["odo_id"], unique = true),
        Index(value = ["vehicle_id", "id"], unique = true),
        Index(value = ["vehicle_id", "odo_id"]),
        Index(value = ["category_id"]),
        Index(value = ["vehicle_id", "start_local"]),
    ],
)
data class TripEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "vehicle_id") val vehicleId: String,
    @ColumnInfo(name = "category_id") val categoryId: String? = null,
    val source: String,
    val status: String,
    @ColumnInfo(name = "start_ms") val startMs: Long? = null,
    @ColumnInfo(name = "end_ms") val endMs: Long? = null,
    @ColumnInfo(name = "start_local") val startLocal: String,
    @ColumnInfo(name = "end_local") val endLocal: String? = null,
    val zone: String,
    @ColumnInfo(name = "distance_m") val distanceM: Long? = null,
    @ColumnInfo(name = "active_duration_ms") val activeDurationMs: Long? = null,
    @ColumnInfo(name = "moving_duration_ms") val movingDurationMs: Long? = null,
    @ColumnInfo(name = "max_speed_mps") val maxSpeedMps: Double? = null,
    @ColumnInfo(name = "start_label") val startLabel: String? = null,
    @ColumnInfo(name = "end_label") val endLabel: String? = null,
    val notes: String? = null,
    @ColumnInfo(name = "classification_source") val classificationSource: String = "MANUAL",
    @ColumnInfo(name = "rate_decimal") val rateDecimal: String? = null,
    @ColumnInfo(name = "rate_unit") val rateUnit: String? = null,
    @ColumnInfo(name = "rate_method") val rateMethod: String? = null,
    @ColumnInfo(name = "estimate_decimal") val estimateDecimal: String? = null,
    val currency: String? = null,
    @ColumnInfo(name = "odo_id") val odoId: String? = null,
    @ColumnInfo(name = "source_route_quality") val sourceRouteQuality: String? = null,
    @ColumnInfo(name = "created_ms") val createdMs: Long,
    @ColumnInfo(name = "updated_ms") val updatedMs: Long,
)

@Serializable
@Entity(
    tableName = "tracking_session",
    foreignKeys = [
        ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicle_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = TripEntity::class, parentColumns = ["id"], childColumns = ["trip_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [
        Index(value = ["trip_id"], unique = true),
        Index(value = ["vehicle_id"]),
    ],
)
data class TrackingSessionEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "vehicle_id") val vehicleId: String,
    @ColumnInfo(name = "trip_id") val tripId: String? = null,
    val singleton: Int = 1,
    val status: String,
    @ColumnInfo(name = "started_ms") val startedMs: Long,
    @ColumnInfo(name = "last_checkpoint_ms") val lastCheckpointMs: Long? = null,
    @ColumnInfo(name = "segment_no") val segmentNo: Int = 0,
    val trigger: String,
    @ColumnInfo(name = "state_json") val stateJson: String? = null,
)

@Serializable
@Entity(
    tableName = "trip_point",
    primaryKeys = ["trip_id", "seq"],
    foreignKeys = [
        ForeignKey(entity = TripEntity::class, parentColumns = ["id"], childColumns = ["trip_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [
        Index(value = ["trip_id"]),
    ],
)
data class TripPointEntity(
    @ColumnInfo(name = "trip_id") val tripId: String,
    val seq: Int,
    @ColumnInfo(name = "segment_no") val segmentNo: Int,
    @ColumnInfo(name = "captured_ms") val capturedMs: Long,
    @ColumnInfo(name = "elapsed_nanos") val elapsedNanos: Long? = null,
    val latitude: Double,
    val longitude: Double,
    @ColumnInfo(name = "accuracy_m") val accuracyM: Float? = null,
    @ColumnInfo(name = "altitude_m") val altitudeM: Double? = null,
    @ColumnInfo(name = "speed_mps") val speedMps: Float? = null,
    val accepted: Int = 1,
    @ColumnInfo(name = "rejection_reason") val rejectionReason: String? = null,
)

@Serializable
@Entity(
    tableName = "trip_stop",
    foreignKeys = [
        ForeignKey(entity = TripEntity::class, parentColumns = ["id"], childColumns = ["trip_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [
        Index(value = ["trip_id"]),
    ],
)
data class TripStopEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "trip_id") val tripId: String,
    @ColumnInfo(name = "start_ms") val startMs: Long,
    @ColumnInfo(name = "end_ms") val endMs: Long,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val method: String,
)

@Serializable
@Entity(
    tableName = "bluetooth_binding",
    foreignKeys = [
        ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicle_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [
        Index(value = ["association_key"], unique = true),
        Index(value = ["vehicle_id"]),
    ],
)
data class BluetoothBindingEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "vehicle_id") val vehicleId: String,
    @ColumnInfo(name = "association_key") val associationKey: String,
    val label: String? = null,
    val enabled: Int = 1,
    @ColumnInfo(name = "disconnect_policy") val disconnectPolicy: String = "STOP",
    @ColumnInfo(name = "grace_seconds") val graceSeconds: Int = 120,
)

@Serializable
@Entity(
    tableName = "media",
    indices = [
        Index(value = ["relative_path"], unique = true),
        Index(value = ["sha256"]),
    ],
)
data class MediaEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "relative_path") val relativePath: String,
    val sha256: String,
    @ColumnInfo(name = "byte_length") val byteLength: Long,
    @ColumnInfo(name = "mime_type") val mimeType: String,
    @ColumnInfo(name = "original_filename") val originalFilename: String? = null,
    val note: String? = null,
    @ColumnInfo(name = "created_ms") val createdMs: Long,
)

@Serializable
@Entity(
    tableName = "attachment",
    foreignKeys = [
        ForeignKey(entity = MediaEntity::class, parentColumns = ["id"], childColumns = ["media_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicle_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = FuelEntryEntity::class, parentColumns = ["id"], childColumns = ["fuel_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = CostEntryEntity::class, parentColumns = ["id"], childColumns = ["cost_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = TripEntity::class, parentColumns = ["id"], childColumns = ["trip_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [
        Index(value = ["media_id"]),
        Index(value = ["vehicle_id"]),
        Index(value = ["fuel_id"]),
        Index(value = ["cost_id"]),
        Index(value = ["trip_id"]),
    ],
)
data class AttachmentEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "media_id") val mediaId: String,
    @ColumnInfo(name = "vehicle_id") val vehicleId: String? = null,
    @ColumnInfo(name = "fuel_id") val fuelId: String? = null,
    @ColumnInfo(name = "cost_id") val costId: String? = null,
    @ColumnInfo(name = "trip_id") val tripId: String? = null,
    val role: String,
    val caption: String? = null,
)

@Serializable
@Entity(
    tableName = "route_plan",
    foreignKeys = [
        ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicle_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = TankEntity::class, parentColumns = ["vehicle_id", "id"], childColumns = ["vehicle_id", "tank_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [
        Index(value = ["vehicle_id", "tank_id"]),
    ],
)
data class RoutePlanEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "vehicle_id") val vehicleId: String,
    @ColumnInfo(name = "tank_id") val tankId: String,
    val title: String? = null,
    @ColumnInfo(name = "origin_json") val originJson: String,
    @ColumnInfo(name = "destination_json") val destinationJson: String,
    @ColumnInfo(name = "options_json") val optionsJson: String,
    val provider: String? = null,
    @ColumnInfo(name = "distance_m") val distanceM: Long? = null,
    @ColumnInfo(name = "eta_seconds") val etaSeconds: Long? = null,
    @ColumnInfo(name = "polyline_json") val polylineJson: String? = null,
    @ColumnInfo(name = "estimates_json") val estimatesJson: String? = null,
    @ColumnInfo(name = "source_ms") val sourceMs: Long? = null,
    @ColumnInfo(name = "created_ms") val createdMs: Long,
)

@Serializable
@Entity(
    tableName = "route_stop",
    foreignKeys = [
        ForeignKey(entity = RoutePlanEntity::class, parentColumns = ["id"], childColumns = ["plan_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = StationEntity::class, parentColumns = ["id"], childColumns = ["station_id"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [
        Index(value = ["plan_id", "seq"], unique = true),
        Index(value = ["station_id"]),
    ],
)
data class RouteStopEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "plan_id") val planId: String,
    val seq: Int,
    @ColumnInfo(name = "station_id") val stationId: String? = null,
    @ColumnInfo(name = "projected_distance_m") val projectedDistanceM: Long? = null,
    @ColumnInfo(name = "assumptions_json") val assumptionsJson: String,
)

@Serializable
@Entity(
    tableName = "import_session",
    foreignKeys = [
        ForeignKey(entity = MediaEntity::class, parentColumns = ["id"], childColumns = ["archive_media_id"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [
        Index(value = ["archive_media_id"]),
    ],
)
data class ImportSessionEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "source_name") val sourceName: String,
    @ColumnInfo(name = "source_hash") val sourceHash: String,
    @ColumnInfo(name = "adapter_version") val adapterVersion: String,
    val status: String,
    @ColumnInfo(name = "archive_media_id") val archiveMediaId: String? = null,
    @ColumnInfo(name = "plan_json") val planJson: String? = null,
    @ColumnInfo(name = "reconciliation_json") val reconciliationJson: String? = null,
    @ColumnInfo(name = "created_ms") val createdMs: Long,
    @ColumnInfo(name = "finished_ms") val finishedMs: Long? = null,
)

@Serializable
@Entity(
    tableName = "import_row",
    foreignKeys = [
        ForeignKey(entity = ImportSessionEntity::class, parentColumns = ["id"], childColumns = ["session_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [
        Index(value = ["session_id", "member_path", "section", "row_no"], unique = true),
        Index(value = ["session_id", "status"]),
    ],
)
data class ImportRowEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "session_id") val sessionId: String,
    @ColumnInfo(name = "member_path") val memberPath: String,
    val section: String,
    @ColumnInfo(name = "row_no") val rowNo: Int,
    @ColumnInfo(name = "raw_json") val rawJson: String,
    @ColumnInfo(name = "normalized_json") val normalizedJson: String? = null,
    val status: String,
    val reason: String? = null,
    @ColumnInfo(name = "target_kind") val targetKind: String? = null,
    @ColumnInfo(name = "target_id") val targetId: String? = null,
)

@Serializable
@Entity(
    tableName = "import_identity",
    foreignKeys = [
        ForeignKey(entity = ImportSessionEntity::class, parentColumns = ["id"], childColumns = ["session_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [
        Index(value = ["source_system", "source_namespace", "entity_kind", "source_key"], unique = true),
        Index(value = ["session_id"]),
    ],
)
data class ImportIdentityEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "source_system") val sourceSystem: String,
    @ColumnInfo(name = "source_namespace") val sourceNamespace: String,
    @ColumnInfo(name = "entity_kind") val entityKind: String,
    @ColumnInfo(name = "source_key") val sourceKey: String,
    @ColumnInfo(name = "target_id") val targetId: String? = null,
    @ColumnInfo(name = "source_hash") val sourceHash: String,
    @ColumnInfo(name = "source_lastupdated") val sourceLastupdated: String? = null,
    @ColumnInfo(name = "session_id") val sessionId: String,
    @ColumnInfo(name = "deleted_local") val deletedLocal: Int = 0,
)

@Serializable
@Entity(
    tableName = "import_vehicle_binding",
    foreignKeys = [
        ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicle_id"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [
        Index(value = ["source_namespace", "source_vehicle_key"], unique = true),
        Index(value = ["vehicle_id"]),
    ],
)
data class ImportVehicleBindingEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "source_namespace") val sourceNamespace: String,
    @ColumnInfo(name = "source_vehicle_key") val sourceVehicleKey: String,
    @ColumnInfo(name = "vehicle_id") val vehicleId: String? = null,
    @ColumnInfo(name = "evidence_json") val evidenceJson: String,
)

@Serializable
@Entity(tableName = "backup_job")
data class BackupJobEntity(
    @PrimaryKey val id: String,
    val provider: String,
    val status: String,
    @ColumnInfo(name = "snapshot_hash") val snapshotHash: String? = null,
    @ColumnInfo(name = "destination_ref") val destinationRef: String? = null,
    @ColumnInfo(name = "remote_id") val remoteId: String? = null,
    @ColumnInfo(name = "error_code") val errorCode: String? = null,
    @ColumnInfo(name = "created_ms") val createdMs: Long,
    @ColumnInfo(name = "finished_ms") val finishedMs: Long? = null,
)

@Serializable
@Entity(tableName = "recovery_journal")
data class RecoveryJournalEntity(
    @PrimaryKey val id: String,
    val operation: String,
    val state: String,
    @ColumnInfo(name = "payload_json") val payloadJson: String,
    @ColumnInfo(name = "created_ms") val createdMs: Long,
    @ColumnInfo(name = "updated_ms") val updatedMs: Long,
)

@Serializable
@Entity(
    tableName = "notification_delivery",
    foreignKeys = [
        ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicle_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [
        Index(value = ["vehicle_id", "local_date", "kind", "state_hash"], unique = true),
    ],
)
data class NotificationDeliveryEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "vehicle_id") val vehicleId: String,
    @ColumnInfo(name = "local_date") val localDate: String,
    val kind: String,
    @ColumnInfo(name = "state_hash") val stateHash: String,
    @ColumnInfo(name = "delivered_ms") val deliveredMs: Long? = null,
)
