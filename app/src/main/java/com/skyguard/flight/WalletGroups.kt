package com.skyguard.flight

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

internal data class WalletTicket(val ticket: BoardingPass, val segment: Int) {
    val pass get() = ticket.forSegment(segment)
}

private data class WalletOrder(val past: Boolean, val date: LocalDate?, val time: Instant?)
private data class WalletKey(val number: String?, val date: String?, val from: String?, val to: String?, val single: String?)

private fun BoardingPass.walletKey(): WalletKey {
    val complete = listOf(flightNumber, flightDateIso, fromIata, toIata).none { it.isNullOrBlank() }
    return WalletKey(flightNumber?.replace(" ", "")?.uppercase(), flightDateIso, fromIata, toIata, id.takeUnless { complete })
}

private fun BoardingPass.order(flights: List<TrackedFlight>, now: Instant): WalletOrder {
    val flight = flights.singleOrNull { it.matchesBoardingPass(this) }
    val zone = AviationRegistry.findAirport(fromIata)?.timeZoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() }
        ?: ZoneId.systemDefault()
    val date = flightDateIso?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val time = flight?.departure?.expectedInstant ?: pkPassFlightFields?.departureTime?.let {
        runCatching { date?.atTime(LocalTime.parse(it))?.atZone(zone)?.toInstant() }.getOrNull()
    }
    val nowMs = now.toEpochMilli()
    val landed = flight?.hasLandedAtDestination(nowMs) == true || flight?.status == FlightStatus.CANCELED
    val past = when {
        landed -> true
        flight != null -> flight.status?.isFinal == true
        time != null -> time.plus(java.time.Duration.ofHours(12)).isBefore(now)
        else -> date?.isBefore(now.atZone(zone).toLocalDate()) == true
    }
    return WalletOrder(past, date, time)
}

internal fun BoardingPass.isCompletedForWallet(flights: List<TrackedFlight>, now: Instant): Boolean {
    val segCount = segments?.size?.coerceAtLeast(1) ?: 1
    return (0 until segCount).all { segIndex -> forSegment(segIndex).order(flights, now).past }
}

internal fun walletGroups(passes: List<BoardingPass>, flights: List<TrackedFlight>, now: Instant): List<List<WalletTicket>> {
    val order = compareBy<Pair<WalletTicket, WalletOrder>> { it.second.past }
        .thenBy { it.second.time ?: it.second.date?.atTime(23, 59, 59)?.toInstant(ZoneOffset.UTC) ?: Instant.MAX }
        .thenBy { it.second.date ?: LocalDate.MAX }
        .thenBy { it.first.ticket.id }
    return passes
        .filter { it.archivedAt == null && !it.isCompletedForWallet(flights, now) }
        .map { ticket ->
            (0 until (ticket.segments?.size?.coerceAtLeast(1) ?: 1)).map { segment ->
                val item = WalletTicket(ticket, segment)
                item to item.pass.order(flights, now)
            }.filterNot { it.second.past }.minWith(order)
        }
        .sortedWith(order)
        .map { it.first }
        .groupBy { it.pass.walletKey() }
        .values
        .toList()
}

internal fun BoardingPass.passDifferences(flight: TrackedFlight?): List<Pair<Int, Pair<String, String>>> {
    val fields = pkPassFlightFields ?: return emptyList()
    val departure = flight?.departure ?: return emptyList()
    fun difference(label: Int, issued: String?, current: String?): Pair<Int, Pair<String, String>>? {
        val a = issued?.trim()?.takeIf(String::isNotEmpty) ?: return null
        val b = current?.trim()?.takeIf(String::isNotEmpty) ?: return null
        return if (a.equals(b, true)) null else label to (a to b)
    }
    return listOfNotNull(
        difference(R.string.ui_gate, PassTextExtractor.sanitizeGate(fields.departureGate, seat), departure.displayGate),
        difference(R.string.ui_terminal, PassTextExtractor.sanitizeTerminal(fields.departureTerminal), departure.displayTerminal),
        difference(R.string.sg_departure, fields.departureTime, departure.departureClock()),
    )
}
