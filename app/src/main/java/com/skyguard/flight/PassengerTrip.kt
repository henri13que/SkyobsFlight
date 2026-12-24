package com.skyguard.flight

import java.time.Duration
import java.time.Instant
import java.util.UUID

data class TripFlightRef(
    val id: String,
    val legKey: String,
    val flightNumber: String,
    val date: String?,
    val from: String?,
    val to: String?,
    val scheduledDepartureAt: Long?,
    val gateClosesAt: Long? = null,
) {
    companion object {
        internal fun fromFlight(flight: TrackedFlight) = TripFlightRef(
            flight.id, flight.legKey, flight.flightNumber, flight.date,
            flight.departure.airportKey(), flight.arrival.airportKey(),
            flight.departure?.scheduledInstant?.toEpochMilli(),
        )
    }
}

data class TripTask(val id: String, val text: String, val done: Boolean = false)

data class PassengerTrip(
    val id: String,
    val name: String,
    val legs: List<TripFlightRef> = emptyList(),
    val connectionBufferMinutes: Int? = null,
    val notes: String? = null,
    val destinationAddress: String? = null,
    val greeterContact: String? = null,
    val tasks: List<TripTask>? = null,
    val baggage: TripBaggage? = null,
    val archivedAt: Long? = null,
) {
    companion object {
        internal fun create(name: String) = PassengerTrip(UUID.randomUUID().toString(), name.trim())
    }
}

internal data class LinkedTripPass(val passId: String, val segmentIndex: Int, val passenger: String?, val seat: String?)

internal data class TripLegView(
    val reference: TripFlightRef,
    val flight: TrackedFlight?,
    val passes: List<LinkedTripPass>,
) {
    val from: String? get() = flight?.departure.airportKey() ?: reference.from
    val to: String? get() = flight?.arrival.airportKey() ?: reference.to
    val scheduledStart: Instant? get() = reference.scheduledDepartureAt?.let(Instant::ofEpochMilli)
        ?: flight?.departure?.scheduledInstant
    val gateClosesAt: Instant? get() = reference.gateClosesAt?.takeIf { reference.from != null && reference.from == from }
        ?.let(Instant::ofEpochMilli)

    val distanceKm: Int? get() {
        val departure = from ?: return null
        val arrival = to ?: return null
        if (departure == arrival) return null
        flight?.distanceKm?.takeIf { it > 0 }?.let { return it }
        val origin = airportForTrip(departure) ?: return null
        val destination = airportForTrip(arrival) ?: return null
        return haversineKm(origin.lat, origin.lon, destination.lat, destination.lon).takeIf { it > 0 }
    }

    private fun airportForTrip(code: String): AirportEntry? = AviationRegistry.findAirport(
        iataCode = code.takeIf(AviationRegistry::isValidIata),
        icaoCode = code.takeIf(AviationRegistry::isValidIcao),
        title = null,
    )
}

internal data class ConnectionMct(val minutes: Int, val reason: String, val source: String)

internal fun estimateConnectionMct(arriving: TripLegView, next: TripLegView): ConnectionMct? {
    val arrAirport = arriving.to?.trim()?.uppercase()?.takeIf(String::isNotBlank)
    val depAirport = next.from?.trim()?.uppercase()?.takeIf(String::isNotBlank)
    if (arrAirport == null || depAirport == null) return null
    val heuristic = tr("Оценка SkyObs · эвристика", "SkyObs estimate")
    if (arrAirport != depAirport) {
        return ConnectionMct(150, tr("смена аэропорта $arrAirport → $depAirport", "airport change $arrAirport → $depAirport"), heuristic)
    }
    val arrTerm = arriving.flight?.arrival?.displayTerminal?.trim()?.uppercase()?.takeIf(String::isNotBlank)
    val depTerm = next.flight?.departure?.displayTerminal?.trim()?.uppercase()?.takeIf(String::isNotBlank)
    if (arrTerm != null && depTerm != null && arrTerm != depTerm) {
        return ConnectionMct(75, tr("смена терминала $arrTerm → $depTerm", "terminal change $arrTerm → $depTerm"), heuristic)
    }
    val originCountry = arriving.from?.let { AviationRegistry.findAirport(it, null, null)?.country }
    val hubCountry = AviationRegistry.findAirport(arrAirport, null, null)?.country
    val destCountry = next.to?.let { AviationRegistry.findAirport(it, null, null)?.country }
    val isInternational = (originCountry != null && hubCountry != null && originCountry != hubCountry) ||
        (destCountry != null && hubCountry != null && destCountry != hubCountry) ||
        (originCountry != null && destCountry != null && originCountry != destCountry)
    return if (isInternational) {
        ConnectionMct(60, tr("международная стыковка", "international connection"), heuristic)
    } else {
        ConnectionMct(45, tr("внутренняя стыковка", "domestic connection"), heuristic)
    }
}

internal data class TripConnection(
    val minutes: Long?,
    val plannedMinutes: Long?,
    val remainingMinutes: Long?,
    val arrivalAirport: String?,
    val departureAirport: String?,
    val arrival: TripMoment?,
    val departure: TripMoment?,
    val gateClosesAt: Instant?,
    val gateMinutes: Long?,
    val belowBuffer: Boolean,
    val blocked: Boolean,
    val mct: ConnectionMct? = null,
) {
    val changesAirport: Boolean get() = arrivalAirport != null && departureAirport != null && arrivalAirport != departureAirport
    val usesEstimate: Boolean get() = arrival?.basis == TripTimeBasis.ESTIMATE || departure?.basis == TripTimeBasis.ESTIMATE
    val belowMct: Boolean get() = mct != null && !blocked && (remainingMinutes ?: minutes)?.let { it < mct.minutes } == true
}

internal fun PassengerTrip.resolveLegs(
    flights: List<TrackedFlight>,
    passes: List<BoardingPass> = emptyList(),
): List<TripLegView> {
    val byId = flights.associateBy(TrackedFlight::id)
    val byRoute = flights.groupBy(TrackedFlight::legKey)
    val passSegments = passes.flatMap { pass ->
        (0 until (pass.segments?.size?.coerceAtLeast(1) ?: 1)).map { index -> pass.forSegment(index) to index }
    }
    return legs.map { reference ->
        val flight = byId[reference.id] ?: byRoute[reference.legKey]?.singleOrNull()
        val linked = if (flight == null) emptyList() else passSegments.mapNotNull { (pass, index) ->
            if (flight.matchesBoardingPass(pass)) LinkedTripPass(pass.id, index, pass.passengerName, pass.seat) else null
        }
        TripLegView(reference, flight, linked)
    }.sortedWith(compareBy<TripLegView> { it.scheduledStart ?: it.flight?.departure?.bestInstant ?: Instant.MAX }
        .thenBy { it.flight?.date ?: it.reference.date ?: "" })
}

internal fun PassengerTrip.isDestinationLeg(
    flight: TrackedFlight,
    flights: List<TrackedFlight>,
    passes: List<BoardingPass> = emptyList(),
): Boolean = resolveLegs(flights, passes).lastOrNull()?.flight?.id == flight.id

internal fun tripConnection(
    arriving: TripLegView,
    next: TripLegView,
    bufferMinutes: Int?,
    now: Long = System.currentTimeMillis(),
): TripConnection {
    val clock = Instant.ofEpochMilli(now)
    val arrivalPoint = arriving.flight?.arrival
    val departurePoint = next.flight?.departure
    val blocked = arriving.flight?.isTripLegDisrupted == true || next.flight?.isTripLegDisrupted == true
    val arrival = arrivalPoint?.tripMoment()
    val departure = departurePoint?.tripMoment() ?: next.scheduledStart?.let { TripMoment(it, TripTimeBasis.SCHEDULE) }
    val minutes = intervalMinutes(arrival?.at, departure?.at).takeUnless { blocked }
    val planned = intervalMinutes(arrivalPoint?.scheduledInstant, departurePoint?.scheduledInstant ?: next.scheduledStart)
    val active = !blocked && departure?.at?.isAfter(clock) == true && next.flight?.archivedByEstimate != true &&
        next.flight?.hasDeparted(now) != true && next.flight?.hasLandedAtDestination(now) != true
    val usableFrom = arrival?.at?.let { maxOf(it, clock) }
    val remaining = intervalMinutes(usableFrom, departure?.at).takeIf { active }
    val cutoff = next.gateClosesAt ?: next.flight?.passengerDeadline(PassengerDeadlineKind.GATE)
        ?.takeUnless { it.basis == PassengerDeadlineBasis.ESTIMATED }?.at
    val gateMinutes = intervalMinutes(usableFrom, cutoff).takeIf { active }
    val usableMinutes = if (remaining != null) minOf(remaining, gateMinutes ?: remaining) else gateMinutes
    return TripConnection(
        minutes, planned, remaining, arriving.to, next.from, arrival, departure, cutoff, gateMinutes,
        belowBuffer = usableMinutes != null && bufferMinutes != null && usableMinutes < bufferMinutes,
        blocked = blocked,
        mct = estimateConnectionMct(arriving, next),
    )
}

private fun intervalMinutes(from: Instant?, to: Instant?): Long? =
    if (from == null || to == null) null else Math.floorDiv(Duration.between(from, to).seconds, 60L)

internal fun PassengerTrip.isValidTrip(): Boolean {
    if (id.isNullOrBlank() || name.isNullOrBlank() || name.length > 80 || legs.size > 64 ||
        connectionBufferMinutes?.let { it !in 0..1440 } == true ||
        notes?.length?.let { it > 8000 } == true || destinationAddress?.length?.let { it > 400 } == true ||
        greeterContact?.length?.let { it > 250 } == true || (tasks?.size ?: 0) > 150 ||
        baggage?.let { !it.valid() } == true
    ) return false
    val validLegs = legs.all { it.id.isNotBlank() && it.legKey.isNotBlank() && it.flightNumber.isNotBlank() }
    val validTasks = tasks.orEmpty().all { it.id.isNotBlank() && it.text.isNotBlank() && it.text.length <= 200 }
    return validLegs && validTasks && legs.map(TripFlightRef::id).distinct().size == legs.size &&
        tasks.orEmpty().map(TripTask::id).distinct().size == tasks.orEmpty().size
}
