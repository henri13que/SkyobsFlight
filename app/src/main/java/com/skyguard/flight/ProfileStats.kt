package com.skyguard.flight

import kotlin.math.cos
import kotlin.math.max

internal val romanMonths = listOf("I","II","III","IV","V","VI","VII","VIII","IX","X","XI","XII")
internal val calendarMonths: List<String> get() = (1..12).map {
    java.time.Month.of(it).getDisplayName(java.time.format.TextStyle.FULL_STANDALONE, uiTextLocale())
        .replaceFirstChar(Char::titlecase)
}
internal val atlasRegions: Map<String, String> get() = linkedMapOf(
    "EU" to tr("Европа", "Europe"), "AS" to tr("Азия", "Asia"), "AF" to tr("Африка", "Africa"),
    "NA" to tr("Северная Америка", "North America"), "SA" to tr("Южная Америка", "South America"), "OC" to tr("Океания", "Oceania"), "AN" to tr("Антарктида", "Antarctica")
)

internal data class JournalMonths(
    val totals: List<Int>,
    val record: String?,
    val count: Int,
    val multipleYears: Boolean
)

internal fun journalMonths(rows: List<JournalLeg>): JournalMonths {
    val totals = MutableList(12) { 0 }
    val periods = sortedMapOf<String, Int>()
    for (row in rows) {
        val period = row.day.take(7)
        val month = period.drop(5).toIntOrNull()?.takeIf { it in 1..12 } ?: continue
        totals[month - 1]++
        periods[period] = (periods[period] ?: 0) + 1
    }
    val record = periods.maxByOrNull { it.value }
    return JournalMonths(totals, record?.key, record?.value ?: 0,
        periods.keys.firstOrNull()?.take(4) != periods.keys.lastOrNull()?.take(4))
}

internal fun JournalLeg.matchesJournalQuery(query: String) = query.isBlank() ||
    listOfNotNull(day, clock, number, from, to, registration, model, airline).any { it.contains(query.trim(), ignoreCase = true) }

internal data class JournalAtlas(
    val airports: List<AirportEntry>,
    val routes: List<Pair<AirportEntry, AirportEntry>>,
    val regions: Map<String, Int>,
    val region: String?,
    val missing: List<String>
)

internal fun journalAtlas(
    rows: List<JournalLeg>, registry: Map<String, AirportEntry?>,
    continents: Map<String, String>, selection: String?
): JournalAtlas {
    val valid = registry.mapNotNull { (code, port) ->
        port?.takeIf { it.lat in -90.0..90.0 && it.lon in -180.0..180.0 }?.let { code to it }
    }.toMap()
    fun region(airport: AirportEntry) = continents[airport.iata]?.takeIf { it in atlasRegions }
    val regions = valid.values.distinctBy { it.registryKey }.mapNotNull(::region).groupingBy { it }.eachCount()
    val selected = selection?.takeIf { it in regions }
    val visible = if (selected == null) valid else valid.filterValues { region(it) == selected }
    val routes = rows.mapNotNull { leg ->
        val a = visible[leg.from] ?: return@mapNotNull null
        val b = visible[leg.to] ?: return@mapNotNull null
        a to b
    }.distinctBy { (a,b) -> a.registryKey to b.registryKey }
    return JournalAtlas(visible.values.distinctBy { it.registryKey }, routes, regions, selected,
        (registry.keys - valid.keys).sorted())
}

internal fun wrapAtlas(degrees: Double) = ((degrees + 540.0) % 360.0) - 180.0

internal data class AtlasFrame(val longitude: Double, val latitude: Double, val width: Double, val height: Double) {
    fun x(lon: Double) = wrapAtlas(lon - longitude) / width + .5
    fun y(lat: Double) = (latitude - lat) / height + .5
}

// Exclude the largest empty arc. Islands on either side of 180° stay together.
internal fun atlasFrame(airports: List<AirportEntry>, regional: Boolean): AtlasFrame {
    if (!regional || airports.isEmpty()) return AtlasFrame(0.0, 0.0, 360.0, 180.0)
    val lons = airports.map { it.lon }.sorted()
    val loop = lons + (lons.first() + 360)
    val gap = lons.indices.maxBy { loop[it + 1] - loop[it] }
    val span = 360 - (loop[gap + 1] - loop[gap])
    val lon = wrapAtlas(loop[gap] - span / 2)
    val south = airports.minOf { it.lat }
    val north = airports.maxOf { it.lat }
    val lat = (north + south) / 2
    val aspect = 1.5 / cos(Math.toRadians(lat)).coerceAtLeast(.45)
    val height = max(max(12.0, north - south), span / aspect) * 1.22
    return AtlasFrame(lon, lat, height * aspect, height)
}
