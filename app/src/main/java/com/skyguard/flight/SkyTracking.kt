package com.skyguard.flight

internal const val POSITION_WINDOW_MS = 120_000L
internal val LiveTelemetry.receiverArea: Boolean
    get() = source == SOURCE_ADSB_LOL_APPROX || source == SOURCE_ADSB_FI_APPROX

internal data class SkyQuery(val kind: String, val value: String)
internal data class SkyFix(val row: AdsbAircraftDto, val point: LiveTelemetry, val hex: String)

internal fun TrackedFlight.skyQueries(hex: String?): List<SkyQuery> {
    manualModeS.openSkyHex()?.let { return listOf(SkyQuery("hex", it)) }
    cleanManualCallsign(manualCallsign)?.let { return listOf(SkyQuery("callsign", it)) }
    val lockedHex = live?.takeUnless { it.receiverArea }?.openSky?.icao24.openSkyHex()
    val knownHex = hex.openSkyHex()
    val opCs = FlightIdentity.callsign(operationalCallsign)
    return buildList {
        // Priority (A-06 & B-01): locked tracked HEX -> confirmed operational callsign -> known HEX -> registration -> SDM/ICAO callsigns.
        if (lockedHex != null) add(SkyQuery("hex", lockedHex))
        if (opCs != null) add(SkyQuery("callsign", opCs))
        if (knownHex != null && knownHex != lockedHex) add(SkyQuery("hex", knownHex))
        aircraftReg?.let(SkyGuardRepository::normalizeRegKey)?.takeIf { it.matches(Regex("[A-Z0-9]{3,10}")) }
            ?.let { add(SkyQuery("reg", it)) }
        candidateSkyCallsigns().forEach { cs ->
            if (none { it.kind == "callsign" && it.value == cs }) add(SkyQuery("callsign", cs))
        }
    }
}

internal fun TrackedFlight.continuousFix(point: LiveTelemetry): Boolean {
    val hex = point.openSky?.icao24.openSkyHex() ?: return false
    val previous = live?.takeIf { it.openSky?.icao24.openSkyHex() == hex && !it.receiverArea } ?: return false
    val dt = point.fetchedAt - previous.fetchedAt
    return dt in 1..720_000L &&
        haversineKm(point.lat, point.lon, previous.lat, previous.lon) <= 5 + dt * 0.0004
}

internal fun TrackedFlight.plausibleFix(point: LiveTelemetry): Boolean {
    val previous = live
    val sameHex = previous?.openSky != null && !previous.receiverArea &&
        previous.openSky.icao24.openSkyHex() == point.openSky?.icao24.openSkyHex()
    if (sameHex && previous != null) {
        val dt = point.fetchedAt - previous.fetchedAt
        if (dt <= 0L) return false
        val distKm = haversineKm(point.lat, point.lon, previous.lat, previous.lon)
        // A-07: Never disable physical reachability after 12 minutes.
        // <=12m: 5km + 1440km/h; >12m: 25km + 1260km/h (0.00035 km/ms) commercial aircraft envelope.
        val limitKm = if (dt <= 720_000L) 5.0 + dt * 0.0004 else 25.0 + dt * 0.00035
        if (distKm > limitKm) return false
        if (dt > 720_000L && !hasManualTracker) {
            val cs = cleanManualCallsign(point.openSky?.callsign)
            if (cs == null || !acceptsSkyCallsign(cs)) return false
        }
    }
    if (hasManualTracker) return true
    val origin = departure ?: return true
    val start = (origin.actualInstant ?: origin.expectedInstant)?.toEpochMilli() ?: return true
    val lat = origin.effectiveLat ?: return true
    val lon = origin.effectiveLon ?: return true
    // A matching callsign may still belong to yesterday's flight.
    if (haversineKm(lat, lon, point.lat, point.lon) > 150 + (point.fetchedAt - start).coerceAtLeast(0L) * 0.0004) {
        return false
    }
    val dest = arrival
    val dLat = dest?.effectiveLat
    val dLon = dest?.effectiveLon
    if (sameHex && previous != null && point.fetchedAt - previous.fetchedAt > 720_000L &&
        dLat != null && dLon != null && status != FlightStatus.DIVERTED
    ) {
        val routeKm = haversineKm(lat, lon, dLat, dLon)
        val viaKm = haversineKm(lat, lon, point.lat, point.lon) + haversineKm(point.lat, point.lon, dLat, dLon)
        if (viaKm > maxOf(routeKm * 2.5 + 800.0, 2500.0)) return false
    }
    return true
}

internal fun TrackedFlight.selectSkyFix(
    query: SkyQuery, data: AirplanesLiveResponse, fi: Boolean, now: Long,
): SkyFix? {
    val stamp = data.now?.let { if (it < 1e12) it * 1000 else it }?.toLong() ?: now
    if (stamp !in (now - POSITION_WINDOW_MS)..(now + 15_000L)) return null
    val matches = data.ac.orEmpty().filterNotNull().mapNotNull { row ->
        val hex = row.hex.openSkyHex() ?: return@mapNotNull null
        val cs = cleanManualCallsign(row.flight)
        val reg = SkyGuardRepository.normalizeRegKey(row.r.orEmpty())
        val match = when (query.kind) {
            "hex" -> hex == query.value
            "reg" -> reg == query.value
            else -> cs != null && FlightIdentity.callsignsMatch(cs, query.value)
        }
        if (!match) return@mapNotNull null
        val point = row.toAdsbLolTelemetry(
            minOf(stamp, now),
            if (fi) SOURCE_ADSB_FI else SOURCE_ADSB_LOL,
            if (fi) SOURCE_ADSB_FI_APPROX else SOURCE_ADSB_LOL_APPROX,
        ) ?: return@mapNotNull null
        if (point.fetchedAt <= 0 || now - point.fetchedAt !in 0..POSITION_WINDOW_MS) return@mapNotNull null
        if (!point.receiverArea && !plausibleFix(point)) return@mapNotNull null
        if (!hasManualTracker) {
            if (!aircraftReg.isNullOrBlank() && reg.isNotBlank() && reg != SkyGuardRepository.normalizeRegKey(aircraftReg)) return@mapNotNull null
            if (cs == null && !continuousFix(point) || cs != null && !acceptsSkyCallsign(cs)) return@mapNotNull null
            if (live?.openSky?.icao24.openSkyHex()?.let { it != hex } == true && query.kind != "reg") return@mapNotNull null
        }
        SkyFix(row, point, hex)
    }
    if (matches.distinctBy { it.hex }.size != 1) return null
    return matches.maxWithOrNull(compareBy<SkyFix> { !it.point.receiverArea }.thenBy { it.point.fetchedAt })
}

internal fun TrackedFlight.trackingLabel(now: Long): String? {
    val attempt = skyAttempt ?: return null
    if (isDemo || status == FlightStatus.CANCELED || (status == FlightStatus.DIVERTED && hasDivertedCompleted(now)) || hasLandedAtDestination(now) || archivedByEstimate == true) return null
    val point = routeObservation(now)
    return when {
        attempt.result == "quota" -> tr("Лимит запросов исчерпан. Повторим позже.", "Request limit reached. We’ll retry later.")
        point == null && attempt.aircraftOnly?.receiverArea == true -> tr("Район приёмника (без GPS)", "Receiver area (no GPS)")
        point == null && now - attempt.time in 0..600_000L -> tr("Ищем самолёт", "Looking for the aircraft")
        point == null -> null
        now - point.fetchedAt > SKY_LIVE_FRESHNESS_MS || attempt.misses > 0 -> tr("Последняя позиция", "Last known position")
        FlightPolling.detectLandingTrigger(this, now) -> tr("Уточняем посадку", "Checking for touchdown")
        attempt.recovered -> tr("Сигнал восстановлен", "Signal restored")
        else -> tr("Самолёт найден", "Aircraft located")
    }
}

internal fun TrackedFlight.trackingGlyph(now: Long): String? {
    val attempt = skyAttempt ?: return null
    if (isDemo || status == FlightStatus.CANCELED || (status == FlightStatus.DIVERTED && hasDivertedCompleted(now)) || hasLandedAtDestination(now) || archivedByEstimate == true) return null
    val point = routeObservation(now)
    return when {
        attempt.result == "quota" -> "\u26A0\uFE0F"
        point == null && attempt.aircraftOnly?.receiverArea == true -> "\uD83D\uDCE1"
        point == null && now - attempt.time in 0..600_000L -> "\uD83D\uDD0D"
        point == null -> null
        now - point.fetchedAt > SKY_LIVE_FRESHNESS_MS || attempt.misses > 0 -> "\uD83D\uDFE0"
        FlightPolling.detectLandingTrigger(this, now) -> "\uD83D\uDEEC"
        attempt.recovered -> "\uD83D\uDFE2"
        else -> "\u2708\uFE0F"
    }
}

internal enum class AirportBoardRoute { VARIFLIGHT_LIVE, YANDEX, NONE }

/**
 * Automatic airport board source routing without manual switching:
 * - Primary: Yandex Schedules (free, generous quota, global timetable) whenever configured.
 * - Fallback: VariFlight Universal MCP live board (today) when Yandex key is not configured.
 * Users can also switch to VariFlight MCP Live Board in one tap inside the board dialog.
 */
internal fun chooseAirportBoardSource(
    iata: String?,
    countryCode: String?,
    hasVariFlightUniversal: Boolean,
    hasYandex: Boolean,
    isToday: Boolean = true,
): AirportBoardRoute {
    val vfLive = hasVariFlightUniversal && isToday
    return when {
        hasYandex -> AirportBoardRoute.YANDEX
        vfLive -> AirportBoardRoute.VARIFLIGHT_LIVE
        else -> AirportBoardRoute.NONE
    }
}
