package com.skyguard.flight

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

internal enum class TripStepKind { CHECK_IN, LEAVE, BOARD, DEPARTURE, ARRIVAL }
internal enum class TripTimeBasis { SCHEDULE, ESTIMATE, FIXED, STATUS, ACTUAL }

internal data class TripMoment(val at: Instant, val basis: TripTimeBasis)

internal data class TripStep(
    val kind: TripStepKind,
    val moment: TripMoment?,
    val leg: TripLegView?,
    val isReminder: Boolean = false,
) {
    val airport: String? get() = if (kind == TripStepKind.ARRIVAL) leg?.to else leg?.from
    val endpoint: FlightEndpoint? get() =
        if (kind == TripStepKind.ARRIVAL) leg?.flight?.arrival else leg?.flight?.departure
    val zoneId: String? get() = endpoint?.effectiveTimeZoneId ?: tripAirportZone(airport)
}

internal val TrackedFlight.isTripLegDisrupted: Boolean
    get() = status == FlightStatus.CANCELED || status == FlightStatus.DIVERTED

internal fun FlightEndpoint.tripMoment(): TripMoment? =
    actualInstant?.let { TripMoment(it, TripTimeBasis.ACTUAL) }
        ?: revisedInstant?.let { TripMoment(it, TripTimeBasis.ESTIMATE) }
        ?: scheduledInstant?.let { TripMoment(it, TripTimeBasis.SCHEDULE) }

internal fun tripAirportZone(code: String?): String? {
    return AviationRegistry.findAirport(
        iataCode = code?.takeIf(AviationRegistry::isValidIata),
        icaoCode = code?.takeIf(AviationRegistry::isValidIcao),
        title = null,
    )?.timeZoneId
}

internal fun deadlineClockValue(value: Instant?, zone: String): String =
    value?.atZone(ZoneId.of(zone))?.toLocalTime()?.toString()?.take(5).orEmpty()

internal fun deadlineFromClock(input: String, date: String?, zone: String, previous: Instant?): Instant? {
    val clock = input.trim()
    if (clock.isEmpty()) return null
    if (previous != null && clock == deadlineClockValue(previous, zone)) return previous
    if (date == null || !clock.matches(Regex("[0-9]{2}:[0-9]{2}"))) return null
    return tripGateCloseInstant("${date}T$clock", zone)
}

internal fun tripGateCloseInstant(value: String, zoneId: String): Instant? {
    val wallTime = runCatching {
        LocalDateTime.parse(value.trim().replace(' ', 'T'))
    }.getOrNull() ?: return null
    val zone = runCatching { ZoneId.of(zoneId) }.getOrNull() ?: return null
    val offset = zone.rules.getValidOffsets(wallTime).singleOrNull() ?: return null
    return wallTime.toInstant(offset)
}

internal fun PassengerTrip.itinerary(
    legs: List<TripLegView>,
    reminders: List<TripReminder>,
    delivered: Set<String>,
    now: Long,
): List<TripStep> {
    if (archivedAt != null) return emptyList()
    val clock = Instant.ofEpochMilli(now)
    val activeLegs = legs.filter { leg ->
        leg.flight?.let { it.archivedByEstimate != true && !it.isTripLegDisrupted && !it.hasLandedAtDestination(now) } ?: true
    }
    val flown = legs.mapNotNull(TripLegView::flight)
    val steps = buildList {
        for (leg in activeLegs) {
            val flight = leg.flight
            val departed = flight?.hasDeparted(now) == true
            if (!departed) {
                val departure = flight?.departure
                val moment = departure?.tripMoment() ?: leg.scheduledStart?.let { TripMoment(it, TripTimeBasis.SCHEDULE) }
                if (flight != null || moment == null || !moment.at.isBefore(clock)) {
                    add(TripStep(TripStepKind.DEPARTURE, moment, leg))
                }
                val phase = if (flight?.statusUpdatedAt != null && !flight.isSavedStatus(now)) when (flight.status) {
                    FlightStatus.CHECK_IN -> TripStepKind.CHECK_IN
                    FlightStatus.BOARDING -> TripStepKind.BOARD
                    else -> null
                } else null
                if (phase != null) add(TripStep(phase, TripMoment(clock, TripTimeBasis.STATUS), leg))
            }
            val arrival = flight?.arrival?.tripMoment()
            if (flight != null) add(TripStep(TripStepKind.ARRIVAL, arrival, leg))
        }
        for (reminder in reminders) {
            if (reminder.id in delivered) continue
            val due = reminder.dueAt(this@itinerary, flown)?.takeIf { it >= now } ?: continue
            val kind = when (reminder.kind) {
                TripReminderKind.CHECK_IN -> TripStepKind.CHECK_IN
                TripReminderKind.LEAVE -> TripStepKind.LEAVE
                TripReminderKind.BOARD -> TripStepKind.BOARD
                TripReminderKind.NEXT_FLIGHT -> TripStepKind.DEPARTURE
            }
            val leg = activeLegs.firstOrNull { it.reference.id == reminder.flightId }
            if (reminder.basis != TripReminderBasis.FIXED && leg == null) continue
            val basis = when (reminder.basis) {
                TripReminderBasis.FIXED -> TripTimeBasis.FIXED
                TripReminderBasis.SCHEDULE -> TripTimeBasis.SCHEDULE
                TripReminderBasis.ESTIMATE -> if (leg?.flight?.departure?.revisedInstant != null) TripTimeBasis.ESTIMATE else TripTimeBasis.SCHEDULE
            }
            if (kind == TripStepKind.DEPARTURE && any { it.kind == kind && it.leg == leg && it.moment?.at?.toEpochMilli() == due }) continue
            add(TripStep(kind, TripMoment(Instant.ofEpochMilli(due), basis), leg, isReminder = true))
        }
    }
    return steps.sortedWith(
        compareBy<TripStep> { step -> step.moment?.at?.let { maxOf(it, clock) } ?: Instant.MAX }
            .thenBy { if (it.moment?.basis == TripTimeBasis.STATUS) -1 else it.kind.ordinal },
    ).distinct()
}
