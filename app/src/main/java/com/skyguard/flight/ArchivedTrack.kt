package com.skyguard.flight

import com.google.gson.JsonArray
import com.google.gson.annotations.SerializedName

data class PastPoint(val second: Long, val lat: Double, val lon: Double)

internal data class ArchivedTrack(
    val icao24: String?, @SerializedName(value="callsign", alternate=["calllsign"]) val callsign: String?,
    val startTime: Long?, val endTime: Long?, val path: List<JsonArray?>?
)

internal fun ObservedLeg.trackSecond(now: Long): Long? {
    if (icao24.openSkyHex() == null || callsign.isNullOrBlank() ||
        firstSeen !in (now - 30L * 86400)..now || lastSeen !in (firstSeen + 1)..now) return null
    return firstSeen + (lastSeen - firstSeen) / 2
}

internal fun ArchivedTrack.segments(leg: ObservedLeg, now: Long): List<List<PastPoint>> {
    val at = leg.trackSecond(now) ?: return emptyList()
    if (leg.icao24.openSkyHex() != icao24.openSkyHex() ||
        !leg.callsign?.trim().equals(callsign?.trim(), true) ||
        startTime == null || endTime == null || at !in startTime..endTime ||
        startTime < leg.firstSeen - 900 || endTime > leg.lastSeen + 900 || endTime > now ||
        path == null || path.size > 10000) return emptyList()
    val parts = mutableListOf<List<PastPoint>>()
    var line = mutableListOf<PastPoint>()
    fun flush() {
        if (line.size > 1) parts.add(line)
        line = mutableListOf()
    }
    for (row in path) {
        val point = runCatching {
            require(row != null && row.size() >= 3 && (0..2).all { row[it].asJsonPrimitive.isNumber })
            PastPoint(row[0].asLong,row[1].asDouble,row[2].asDouble)
        }.getOrNull()
        if (point == null || point.second !in startTime..endTime || point.lat !in -90.0..90.0 || point.lon !in -180.0..180.0) {
            flush()
            continue
        }
        line.lastOrNull()?.let { prior ->
            val elapsed = point.second - prior.second
            if (elapsed !in 1..960 || kotlin.math.abs(point.lon - prior.lon) > 180 ||
                haversineKm(point.lat,point.lon,prior.lat,prior.lon) > 5 + elapsed * 0.4) flush()
        }
        line.add(point)
    }
    flush()
    return parts
}
