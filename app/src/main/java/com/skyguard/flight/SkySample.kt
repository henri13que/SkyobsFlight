package com.skyguard.flight

data class SkySample(val address: String, val time: Long, val lat: Double, val lon: Double, val altitudeM: Int? = null, val speedKmh: Int? = null)

/** Without a confirmed OpenSky licence its data is not shown. Positions from adsb.lol and adsb.fi stay. */
internal fun TrackedFlight.withoutOpenSky(): TrackedFlight = copy(
    live = live?.takeUnless { it.source == OPEN_SKY_SOURCE },
    lastOpenSky = null,
    skyAttempt = skyAttempt?.takeUnless { it.aircraftOnly?.source == OPEN_SKY_SOURCE },
)

internal fun combineSamples(old: List<SkySample>?, fresh: List<SkySample>?, hex: String?): List<SkySample>? {
    if (hex == null || old.isNullOrEmpty() && fresh.isNullOrEmpty()) return null
    return (old.orEmpty() + fresh.orEmpty()).filterNotNull().filter {
        it.address.openSkyHex() == hex && it.time > 0 && it.lat in -90.0..90.0 && it.lon in -180.0..180.0
    }.distinctBy { it.time }.sortedBy { it.time }.takeLast(256).ifEmpty { null }
}

internal fun TrackedFlight.appendSample(point: LiveTelemetry): List<SkySample>? {
    if (point.receiverArea || point.fetchedAt <= 0) return skyPath
    val hex = effectiveModeS ?: return null
    val info = point.openSky ?: return skyPath
    if (info.icao24.openSkyHex() != hex) return skyPath
    if (!hasManualTracker && (info.callsign.isNullOrBlank() && !continuousFix(point) || !acceptsSkyCallsign(info.callsign))) return skyPath
    return combineSamples(skyPath,listOf(SkySample(hex,point.fetchedAt,point.lat,point.lon,point.altitudeM,point.speedKmh)),hex)
}

internal fun TrackedFlight.observedSections(): List<List<SkySample>> {
    val points = combineSamples(null, skyPath, effectiveModeS) ?: return emptyList()
    val sections = mutableListOf<MutableList<SkySample>>()
    var previous: SkySample? = null
    for (point in points) {
        val prev = previous
        if (prev == null || point.time - prev.time !in 1..720000L ||
            haversineKm(point.lat,point.lon,prev.lat,prev.lon) > 5 + (point.time - prev.time)*0.0004) {
            sections.add(mutableListOf())
        }
        sections.last().add(point)
        previous = point
    }
    return sections.filter { it.size > 1 }
}

internal fun TrackedFlight.observedDistanceKm(): Int? = observedSections().takeIf { it.isNotEmpty() }?.sumOf {
    it.zipWithNext().sumOf { (a,b) -> haversineKm(a.lat,a.lon,b.lat,b.lon) }
}
