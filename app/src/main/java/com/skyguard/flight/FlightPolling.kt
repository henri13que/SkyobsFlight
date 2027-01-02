package com.skyguard.flight

import java.time.LocalDate
import java.util.concurrent.TimeUnit


internal data class FlightProgress(
    val fraction: Float,
    val status: FlightStatus,
    val estimated: Boolean = false,
    val scheduleOnly: Boolean = false,
) {
    val label: String get() = when {
        estimated && status == FlightStatus.EXPECTED -> "По плану (${(fraction * 100).toInt()}% · расч.)"
        estimated && status == FlightStatus.EN_ROUTE -> "В полёте (${(fraction * 100).toInt()}% · расч.)"
        status == FlightStatus.DELAYED -> "Задерживается"
        status == FlightStatus.GATE_CLOSED -> "Посадка завершена"
        status == FlightStatus.BOARDING -> "Посадка на рейс"
        status == FlightStatus.DIVERTED -> "Уход на запасной"
        else -> status.title
    }
}

internal fun android.content.Context.progressText(progress: FlightProgress): String = when {
    progress.scheduleOnly -> getString(R.string.schedule_only_status)
    progress.estimated && progress.status == FlightStatus.EXPECTED ->
        getString(R.string.position_estimate, (progress.fraction * 100).toInt())
    progress.estimated && progress.status == FlightStatus.EN_ROUTE ->
        getString(R.string.flight_progress_estimate, (progress.fraction * 100).toInt())
    else -> flightStatus(progress.status).orEmpty()
}

internal fun flightProgress(flight: TrackedFlight, now: Long): FlightProgress {
    if (flight.status == FlightStatus.CANCELED) return FlightProgress(0f, FlightStatus.CANCELED)
    if (flight.hasLandedAtDestination(now)) return FlightProgress(1f, FlightStatus.ARRIVED)
    val departure = flight.departure
    val arrival = flight.arrival
    val start = departure?.bestInstant?.toEpochMilli()
    val end = arrival?.bestInstant?.toEpochMilli()
    val departed = flight.hasDeparted(now)
    if (flight.status == FlightStatus.DIVERTED) return FlightProgress(0f, FlightStatus.DIVERTED)
    val plannedOnly = flight.status == null || flight.status == FlightStatus.EXPECTED || flight.status == FlightStatus.UNKNOWN
    if (!departed && flight.status == null && (start == null || now <= start || end == null || now >= end)) {
        return FlightProgress(if (end != null && now >= end) 1f else 0f, FlightStatus.EXPECTED, scheduleOnly = true)
    }
    if (!departed && plannedOnly && start != null && end != null && end > start && now > start) {
        val estimate = ((now - start).toDouble() / (end - start)).toFloat().coerceIn(0f, 1f)
        return FlightProgress(estimate, FlightStatus.EXPECTED, estimated = true)
    }
    if (!departed) return FlightProgress(0f, when (flight.status) {
        FlightStatus.DELAYED, FlightStatus.CHECK_IN, FlightStatus.BOARDING, FlightStatus.GATE_CLOSED -> flight.status
        else -> FlightStatus.EXPECTED
    })
    if (start == null || end == null || end <= start) return FlightProgress(0f, FlightStatus.EN_ROUTE)
    val fraction = ((now - start).toDouble() / (end - start)).toFloat().coerceIn(0f, 0.99f)
    return FlightProgress(fraction, FlightStatus.EN_ROUTE, estimated = true)
}

internal fun TrackedFlight.hasDeparted(now: Long): Boolean =
    hasConfirmedTakeoff(now)

internal const val CONFLICT_CROSS_CHECK_COOLDOWN_MS = 15 * 60_000L

internal data class FlightPollState(
    val attemptedAt: Long = 0,
    val variFlightAttemptedAt: Long = 0,
    val variFlightControlChecked: Boolean = false,
    val variFlightFollowUp: Boolean = false,
    val variFlightNextAttemptAt: Long = 0,
    val scheduleAttemptedAt: Long = 0,
    val openSkyAttemptedAt: Long = 0,
    val oagAttemptedAt: Long = 0,
    val skyLinkStages: Set<String>? = null,
    val conflictCrossCheckAt: Long = 0,
)

internal fun TrackedFlight.hasLandedAtDestination(now: Long = System.currentTimeMillis()): Boolean =
    hasConfirmedLanding(now)

internal fun TrackedFlight.shouldArchiveAfterLanding(now: Long): Boolean {
    if (!hasLandedAtDestination(now)) return false
    val landedAt = landingAnchor(now) ?: return false
    return now - landedAt >= TimeUnit.HOURS.toMillis(1)
}

internal object FlightPolling {
    const val MANUAL_COOLDOWN = 120_000L
    const val LANDING_TRIGGER_COOLDOWN = 180_000L
    const val APPROACH_WINDOW_BEFORE_ETA_MS = 35 * 60_000L
    const val APPROACH_WINDOW_AFTER_ETA_MS = 60 * 60_000L
    val DISTANT_INTERVAL = TimeUnit.HOURS.toMillis(6)

    fun intervalMillis(flight: TrackedFlight, now: Long, manual: Boolean = false, economy: Boolean = Economy.on): Long? {
        if (flight.isDemo) return null
        if (flight.needsArrivalDetails(now)) return if (economy && !manual) 900_000L else 300_000L
        if (flight.status == FlightStatus.CANCELED || flight.hasLandedAtDestination(now)) return null
        val departure = flight.departure?.expectedInstant?.toEpochMilli()
        val arrival = flight.arrival?.expectedInstant?.toEpochMilli()
        if (manual) return MANUAL_COOLDOWN
        val toDeparture = departure?.minus(now)
        if (economy) return economyInterval(flight, now, toDeparture, arrival)
        if (flight.hasDeparted(now)) {
            if (detectLandingTrigger(flight, now)) return LANDING_TRIGGER_COOLDOWN
            if (arrival != null && now in (arrival - APPROACH_WINDOW_BEFORE_ETA_MS)..(arrival + APPROACH_WINDOW_AFTER_ETA_MS)) {
                return TimeUnit.MINUTES.toMillis(5)
            }
            return TimeUnit.MINUTES.toMillis(if (arrival != null && arrival - now <= TimeUnit.HOURS.toMillis(1)) 10 else 30)
        }
        if (isDistant(flight, now)) return DISTANT_INTERVAL
        if (detectTakeoffTrigger(flight, now)) return LANDING_TRIGGER_COOLDOWN
        return when {
            toDeparture == null -> TimeUnit.MINUTES.toMillis(30)
            toDeparture > TimeUnit.HOURS.toMillis(4) -> TimeUnit.HOURS.toMillis(2)
            toDeparture > TimeUnit.HOURS.toMillis(1) -> TimeUnit.MINUTES.toMillis(25)
            else -> TimeUnit.MINUTES.toMillis(7)
        }
    }

    /** Вдвое-вчетверо реже обычного, пока до вылета или прилёта далеко. */
    private fun economyInterval(flight: TrackedFlight, now: Long, toDeparture: Long?, arrival: Long?): Long {
        if (flight.hasDeparted(now)) return when {
            detectLandingTrigger(flight, now) -> TimeUnit.MINUTES.toMillis(10)
            arrival != null && now in (arrival - APPROACH_WINDOW_BEFORE_ETA_MS)..(arrival + APPROACH_WINDOW_AFTER_ETA_MS) ->
                TimeUnit.MINUTES.toMillis(15)
            else -> TimeUnit.HOURS.toMillis(1)
        }
        if (isDistant(flight, now)) return TimeUnit.HOURS.toMillis(24)
        if (detectTakeoffTrigger(flight, now)) return TimeUnit.MINUTES.toMillis(10)
        return when {
            toDeparture == null -> TimeUnit.HOURS.toMillis(2)
            toDeparture > TimeUnit.HOURS.toMillis(6) -> TimeUnit.HOURS.toMillis(6)
            toDeparture > TimeUnit.HOURS.toMillis(4) -> TimeUnit.HOURS.toMillis(3)
            toDeparture > TimeUnit.HOURS.toMillis(2) -> TimeUnit.HOURS.toMillis(1)
            toDeparture > TimeUnit.HOURS.toMillis(1) -> TimeUnit.MINUTES.toMillis(30)
            else -> TimeUnit.MINUTES.toMillis(20)
        }
    }

    fun isDistant(flight: TrackedFlight, now: Long): Boolean {
        val departure = flight.departure?.expectedInstant
        if (departure != null) return departure.toEpochMilli() - now > TimeUnit.HOURS.toMillis(24)
        val zone = flight.departure?.effectiveTimeZoneId
            ?.let { runCatching { java.time.ZoneId.of(it) }.getOrNull() } ?: java.time.ZoneOffset.UTC
        val airportToday = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return flight.date?.let {
            runCatching { LocalDate.parse(it).isAfter(airportToday.plusDays(1)) }.getOrDefault(false)
        } == true
    }

    fun due(
        flight: TrackedFlight,
        state: FlightPollState,
        now: Long,
        manual: Boolean,
        quota: ProviderQuota = ProviderQuota.UNKNOWN,
        economy: Boolean = Economy.on,
    ): Boolean {
        val interval = intervalMillis(flight, now, manual, economy) ?: return false
        val effectiveInterval = when {
            flight.hasLandedAtDestination(now) -> interval
            manual || economy -> interval
            quota == ProviderQuota.HIGH && flight.transitionWindow(now) -> 30_000L
            else -> minOf(interval, quota.enhancedPollingInterval(flight, now) ?: interval)
        }
        val last = state.attemptedAt
        return last == 0L || now < last || now - last >= effectiveInterval
    }

    fun scheduleDue(flight: TrackedFlight, state: FlightPollState, now: Long, manual: Boolean): Boolean {
        if (manual) return due(flight, state, now, manual = true)
        val interval = intervalMillis(flight, now) ?: return false
        val last = maxOf(state.scheduleAttemptedAt, flight.scheduleUpdatedAt ?: 0L)
        return isDue(last, interval, now)
    }

    /**
     * OAG normally starts 2 hours before departure. During the last day it is also asked now and then,
     * so an early cancellation or delay is seen: about 8 requests per flight from a limited key.
     */
    fun oagEarlyDue(flight: TrackedFlight, state: FlightPollState, now: Long): Boolean {
        if (flight.status?.isFinal == true || flight.hasDeparted(now)) return false
        val departure = flight.departure?.expectedInstant?.toEpochMilli() ?: return false
        val left = departure - now
        if (left !in 0L..TimeUnit.HOURS.toMillis(24)) return false
        return isDue(state.oagAttemptedAt, TimeUnit.HOURS.toMillis(if (left > TimeUnit.HOURS.toMillis(6)) 4 else 2), now)
    }

    const val OPEN_SKY_INTERVAL = 180_000L
    const val APPROACH_SKY_INTERVAL = 90_000L
    const val FINAL_SKY_INTERVAL = 45_000L
    const val OVERDUE_SKY_INTERVAL = 600_000L

    fun openSkyIntervalMillis(flight: TrackedFlight, now: Long): Long {
        val arrival = flight.arrival?.expectedInstant?.toEpochMilli() ?: return OPEN_SKY_INTERVAL
        val remaining = arrival - now
        return when {
            // Long past the expected arrival with no landing seen: keep looking, but spare the battery.
            remaining < -TimeUnit.MINUTES.toMillis(45) -> OVERDUE_SKY_INTERVAL
            remaining <= TimeUnit.MINUTES.toMillis(15) -> FINAL_SKY_INTERVAL
            remaining <= TimeUnit.HOURS.toMillis(1) -> APPROACH_SKY_INTERVAL
            else -> OPEN_SKY_INTERVAL
        }
    }

    /**
     * Двухступенчатый триггер взлёта (OFF): бесплатный ADS-B замечает набор высоты
     * рядом с аэропортом вылета в окне вылета и ускоряет подтверждающий вызов к OAG/AeroDataBox.
     */
    fun detectTakeoffTrigger(flight: TrackedFlight, now: Long): Boolean {
        if (flight.hasDeparted(now) || flight.status?.isFinal == true) return false
        val depLat = flight.departure?.effectiveLat ?: return false
        val depLon = flight.departure?.effectiveLon ?: return false
        val depMs = flight.departure?.expectedInstant?.toEpochMilli() ?: return false
        if (now !in (depMs - TimeUnit.MINUTES.toMillis(30))..(depMs + TimeUnit.HOURS.toMillis(3))) return false
        val obs = flight.routeObservation(now) ?: return false
        if (now - obs.fetchedAt !in 0..POSITION_WINDOW_MS) return false
        if (obs.source.contains("район приёмника", ignoreCase = true)) return false
        if (obs.onGround == true) return false
        val distKm = haversineKm(obs.lat, obs.lon, depLat, depLon)
        if (distKm !in 4.0..140.0) return false
        val fieldElevationM = flight.departure?.resolvedAirport?.elevationMeters ?: 0
        val agl = obs.altitudeM?.let { it - fieldElevationM }
        val speed = obs.speedKmh
        return agl != null && agl >= 150 && speed != null && speed >= 180
    }

    /**
     * Двухступенчатый триггер посадки: бесплатный ADS-B замечает касание/снижение
     * рядом с аэропортом прилёта и запрашивает 1 подтверждающий вызов к OAG/AeroDataBox.
     */
    fun detectLandingTrigger(flight: TrackedFlight, now: Long): Boolean {
        if (!flight.hasDeparted(now) || flight.hasLandedAtDestination(now)) return false
        val arrLat = flight.arrival?.effectiveLat ?: return false
        val arrLon = flight.arrival?.effectiveLon ?: return false
        val obs = flight.routeObservation(now) ?: return false
        if (now - obs.fetchedAt !in 0..POSITION_WINDOW_MS) return false
        if (obs.source.contains("район приёмника", ignoreCase = true)) return false
        val distKm = haversineKm(obs.lat, obs.lon, arrLat, arrLon)
        if (obs.onGround == true && distKm <= 25.0) return true
        val fieldElevationM = flight.arrival?.resolvedAirport?.elevationMeters ?: 0
        val agl = obs.altitudeM?.let { it - fieldElevationM }
        val speed = obs.speedKmh
        if (agl != null && agl <= 300 && speed != null && speed <= 120 && distKm <= 25.0) return true
        if (now - obs.fetchedAt > 45_000L && agl != null && agl <= 1000 && distKm <= 15.0) return true
        return false
    }

    private fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
            Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
            Math.sin(dLon / 2) * Math.sin(dLon / 2)
        return 2 * r * Math.asin(Math.sqrt(a.coerceIn(0.0, 1.0)))
    }

    // Keep the original status and OpenSky schedules independent of ADS-B.
    fun trackingInterval(flight: TrackedFlight, now: Long): Long {
        val normal = openSkyIntervalMillis(flight, now)
        if (normal == OVERDUE_SKY_INTERVAL) return normal
        val attempt = flight.skyAttempt
        val misses = attempt?.misses ?: 0
        val live = flight.live?.takeUnless { it.receiverArea }
        val arrivalMs = flight.arrival?.expectedInstant?.toEpochMilli()
        val approaching = arrivalMs != null && arrivalMs - now in -TimeUnit.MINUTES.toMillis(15)..TimeUnit.HOURS.toMillis(1)
        if (misses == 0 && live != null && now - live.fetchedAt in 0..POSITION_WINDOW_MS) return normal
        val departedAt = (flight.departure?.actualInstant ?: flight.departure?.expectedInstant)?.toEpochMilli()
        if (departedAt != null && now - departedAt in 0 until 300_000L && live?.openSky == null) {
            return when {
                misses <= 2 -> 30_000L
                misses == 3 -> 60_000L
                else -> OPEN_SKY_INTERVAL
            }
        }
        if (live == null) {
            if (approaching) return if (misses <= 2) normal else minOf(OPEN_SKY_INTERVAL, normal * 2)
            return when {
                misses <= 1 -> normal
                misses <= 3 -> 300_000L
                misses <= 5 -> 600_000L
                else -> 900_000L
            }
        }
        if (approaching) {
            return if (misses <= 3) {
                minOf(normal, when (misses) {
                    1 -> 30_000L
                    2 -> 60_000L
                    3 -> 120_000L
                    else -> normal
                })
            } else minOf(OPEN_SKY_INTERVAL, maxOf(normal, APPROACH_SKY_INTERVAL))
        }
        return when (misses) {
            1 -> minOf(normal, 30_000L)
            2 -> minOf(normal, 60_000L)
            3 -> minOf(normal, 120_000L)
            4 -> minOf(normal, OPEN_SKY_INTERVAL)
            5 -> 300_000L
            6 -> 600_000L
            else -> if (misses <= 0) normal else 900_000L
        }
    }

    fun nextSkyWake(flight: TrackedFlight, state: FlightPollState, now: Long): Long? {
        nextOpenSky(flight, state, now)?.let { return it }
        val start = flight.departure?.expectedInstant?.toEpochMilli()?.minus(900_000L) ?: return null
        return start.takeIf { it > now && nextOpenSky(flight, state, it) != null }
    }

    fun nextOpenSky(flight: TrackedFlight, state: FlightPollState, now: Long): Long? {
        if (flight.isDemo || flight.status == FlightStatus.CANCELED || flight.archivedByEstimate == true ||
            flight.hasLandedAtDestination(now) || (flight.status == FlightStatus.DIVERTED && flight.hasDivertedCompleted(now))
        ) return null
        val divertedActive = flight.isDivertedActive(now)
        val depBest = flight.departure?.actualInstant?.toEpochMilli() ?: flight.departure?.expectedInstant?.toEpochMilli()
        val inAutoWindow = flight.hasDeparted(now) || divertedActive || (depBest != null && now >= depBest - TimeUnit.MINUTES.toMillis(15))
        if (!flight.hasManualTracker && !inAutoWindow) return null
        if (!flight.hasManualTracker) {
            val start = flight.departure?.actualInstant ?: flight.departure?.expectedInstant
            val end = if (divertedActive) {
                val anchor = maxOf(
                    flight.statusUpdatedAt ?: flight.lastUpdated ?: 0L,
                    flight.arrival?.expectedInstant?.toEpochMilli() ?: 0L,
                    start?.toEpochMilli() ?: 0L,
                )
                anchor.takeIf { it > 0L }?.plus(TimeUnit.HOURS.toMillis(4))
            } else {
                flight.arrival?.expectedInstant?.toEpochMilli()?.plus(TimeUnit.HOURS.toMillis(6))
                    ?: start?.toEpochMilli()?.plus(TimeUnit.HOURS.toMillis(30))
            }
            if (end != null && now > end) return null
        }
        val last = maxOf(state.openSkyAttemptedAt,
            flight.live?.takeIf { it.source == OPEN_SKY_SOURCE }?.fetchedAt ?: 0L)
        if (last <= 0 || last > now) return now
        val interval = if (divertedActive) maxOf(OPEN_SKY_INTERVAL, trackingInterval(flight, now)) else trackingInterval(flight, now)
        val due = last + interval
        val retry = flight.skyRetryAt?.takeIf { it > last && flight.skyAttempt?.result != "ok" }
        return if (retry == null || openSkyIntervalMillis(flight, now) == OVERDUE_SKY_INTERVAL) due else minOf(due, retry)
    }

    fun openSkyDue(flight: TrackedFlight, state: FlightPollState, now: Long, manual: Boolean): Boolean {
        val next = nextOpenSky(flight, state, now) ?: return false
        return now >= next || (manual && isDue(state.openSkyAttemptedAt, TimeUnit.MINUTES.toMillis(2), now))
    }

    private fun isDue(last: Long, interval: Long, now: Long): Boolean =
        last == 0L || now < last || now - last >= interval

    fun key(flight: TrackedFlight): String = flight.id

    fun legacyKey(flight: TrackedFlight): String = listOf(
        SkyGuardRepository.normalizeFlightNumber(flight.flightNumber),
        flight.date.orEmpty(),
        (flight.departure?.iata ?: flight.departure?.icao.orEmpty()).trim().uppercase(),
        (flight.arrival?.iata ?: flight.arrival?.icao.orEmpty()).trim().uppercase(),
    ).joinToString("_")
}

internal fun FlightPollState.forSkyTransition(old: TrackedFlight, next: TrackedFlight, now: Long): FlightPollState {
    if (openSkyAttemptedAt == 0L || !next.hasDeparted(now)) return this
    val newHex = next.aircraftModeS.openSkyHex()
    val newReg = next.aircraftReg?.let { SkyGuardRepository.normalizeRegKey(it) }
    val changed = (newHex != null && newHex != old.aircraftModeS.openSkyHex()) ||
        (!newReg.isNullOrBlank() && newReg != old.aircraftReg?.let { SkyGuardRepository.normalizeRegKey(it) }) ||
        (next.operationalCallsign != null && !FlightIdentity.callsignsMatch(next.operationalCallsign, old.operationalCallsign))
    return if (changed || !old.hasDeparted(now)) copy(openSkyAttemptedAt = 0L) else this
}
