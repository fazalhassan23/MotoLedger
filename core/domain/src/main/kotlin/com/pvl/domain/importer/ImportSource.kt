package com.pvl.domain.importer

import com.pvl.domain.fuelio.FUELIO_ADAPTER_VERSION

/**
 * Apps whose exports can be imported. [systemName] is stored with every imported record, so it must
 * not change once released.
 */
enum class ImportSource(val systemName: String, val displayName: String, val adapterVersion: String) {
    FUELIO("Fuelio", "Fuelio", FUELIO_ADAPTER_VERSION),
    DRIVVO("Drivvo", "Drivvo", "drivvo-csv-1"),
    FUELLY("Fuelly", "Fuelly", "fuelly-csv-1"),
    ACAR("aCar", "aCar", "acar-csv-1"),
    SIMPLY_AUTO("SimplyAuto", "Simply Auto", "simplyauto-csv-1"),
    SPRITMONITOR("Spritmonitor", "Spritmonitor", "spritmonitor-csv-1"),
    ROAD_TRIP("RoadTrip", "Road Trip", "roadtrip-csv-1"),
    GENERIC("GenericCsv", "Spreadsheet or other app", "generic-csv-1"),
}

/** Facts some exports leave out. They are asked, never guessed, because a wrong answer changes every record. */
enum class ImportQuestion { DISTANCE_UNIT, VOLUME_UNIT, DATE_ORDER, PRICE_MEANING }

enum class ImportNotice {
    /** The app has no unit in its export and records kilometres and litres by default. */
    METRIC_ASSUMED,
    /** Fill-ups paid in a second currency are imported without a price. */
    MIXED_CURRENCY,
    /** The purchase or sale price goes to the vehicle's details, not to its running costs. */
    PURCHASE_PRICE_FOUND,
}
