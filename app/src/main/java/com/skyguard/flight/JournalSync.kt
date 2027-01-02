package com.skyguard.flight

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

// SharedPreferences updates the in-memory view even if disk persistence fails.
internal fun commitJournalSnapshot(write: () -> Boolean, restore: () -> Unit) {
    try {
        if (!write()) throw java.io.IOException("journal commit")
    } catch (failure: Exception) {
        try { restore() } catch (rollback: Exception) { failure.addSuppressed(rollback) }
        throw failure
    }
}

internal fun restorePeriod(current: List<JournalLeg>, before: List<JournalLeg>, plans: Boolean): List<JournalLeg> {
    val keep = current.filter { (it.planned == true) != plans }
    val grouped = keep.groupBy { it.route }
    return keep + before.filter { row -> (row.planned == true) == plans &&
        grouped[row.route].orEmpty().none { row.alsoMatches(it) } }
}

internal fun JournalLeg.confirmedMatch(landed: List<JournalLeg>): JournalLeg? {
    val candidates = landed.filter { alsoMatches(it) }
    val exact = candidates.filter { number.isNotBlank() &&
        SkyGuardRepository.normalizeFlightNumber(number) == SkyGuardRepository.normalizeFlightNumber(it.number) }
    if (exact.isNotEmpty()) return exact.singleOrNull()
    val tail = SkyGuardRepository.normalizeRegKey(registration.orEmpty())
    if (tail.length !in 3..10 || tail in setOf("UNKNOWN","NONE","NULL","TBD","UNK","NIL") || tail.none { it.isLetter() }) return null
    return candidates.singleOrNull { clock != null && clock == it.clock &&
        SkyGuardRepository.normalizeRegKey(it.registration.orEmpty()) == tail }
}

internal fun JournalLeg.trackingFlight(): TrackedFlight? {
    if (planned != true || number.isBlank() || clock == null) return null
    val flight = manualFlight(number, day, from, to, clock, day, "") ?: return null
    val start = flight.departure?.scheduledInstant ?: return null
    val zone = flight.arrival?.effectiveTimeZoneId?.let { ZoneId.of(it) } ?: return null
    val end = minutes?.let { start.plusSeconds(it * 60L) }
    val candidates = arrivalClock?.let { raw ->
        (-1L..2L).mapNotNull { offset ->
            val time = LocalDate.parse(day).plusDays(offset).atTime(LocalTime.parse(raw))
            tripGateCloseInstant(time.toString(),zone.id)
        }.filter { it > start && it <= start.plusSeconds(86400) }
    }
    val arrival = candidates?.minByOrNull { kotlin.math.abs(it.epochSecond - (end ?: start).epochSecond) } ?: end
    return flight.copy(arrival = if (arrival == null) flight.arrival else flight.arrival.copy(
        scheduled = arrival.atZone(zone).toLocalDateTime().toString(), scheduledUtc = arrival.toString()),
        journalOwner = flight.legKey)
}

internal fun JournalLeg.timeWarning(): Boolean {
    if (planned != true || minutes == null || arrivalClock == null) return false
    val f = trackingFlight() ?: return false
    return f.scheduledFlightMinutes?.let { it != minutes } == true
}

internal data class JournalChange(val next: List<JournalLeg>, val added: Int, val removed: Int, val updated: Int,
    val conflicts: Map<JournalLeg,List<JournalLeg>> = emptyMap(), val models:Int=0, val tails:Int=0)

internal data class DisputedJournalMatch(
    val row: JournalLeg,
    val candidates: List<JournalLeg>,
    val fromBatch: Boolean,
)

internal data class JournalImportDedupe(
    val added: List<JournalLeg>,
    val duplicatesExisting: Int,
    val duplicatesInBatch: Int,
    val disputed: List<DisputedJournalMatch>,
) {
    val duplicatesTotal: Int get() = duplicatesExisting + duplicatesInBatch
}

internal fun isDisputedJournalMatch(a: JournalLeg, b: JournalLeg): Boolean {
    val aNum = a.number.takeIf(String::isNotBlank)?.let { SkyGuardRepository.normalizeFlightNumber(it).ifBlank { it } }
    val bNum = b.number.takeIf(String::isNotBlank)?.let { SkyGuardRepository.normalizeFlightNumber(it).ifBlank { it } }
    val numConflict = aNum != null && bNum != null && aNum != bNum
    val clockConflict = !a.clock.isNullOrBlank() && !b.clock.isNullOrBlank() && a.clock != b.clock
    return numConflict || clockConflict
}

/**
 * O(N) route-indexed deduplication matching Web dedupeJournalImport:
 * distinguishes exact duplicates from disputed/ambiguous matches on the same route/day
 * while preserving two real flights with distinct flight numbers and departure clocks.
 */
internal fun dedupeJournalImport(
    saved: List<JournalLeg>,
    imported: List<JournalLeg>,
    matcher: (JournalLeg, JournalLeg) -> Boolean = { a, b -> a.alsoMatches(b) },
): JournalImportDedupe {
    val existingByRoute = saved.groupBy { it.route }
    val added = mutableListOf<JournalLeg>()
    val addedByRoute = HashMap<String, MutableList<JournalLeg>>()
    val disputed = mutableListOf<DisputedJournalMatch>()
    var dupsExisting = 0
    var dupsBatch = 0
    for (row in imported) {
        val exBucket = existingByRoute[row.route]
        if (exBucket != null) {
            val exMatches = exBucket.filter { matcher(it, row) }
            if (exMatches.isNotEmpty()) {
                if (exMatches.size > 1 || exMatches.any { isDisputedJournalMatch(it, row) }) {
                    disputed += DisputedJournalMatch(row, exMatches, fromBatch = false)
                } else {
                    dupsExisting++
                }
                continue
            }
        }
        val addBucket = addedByRoute[row.route]
        if (addBucket != null) {
            val batchMatches = addBucket.filter { matcher(it, row) }
            if (batchMatches.isNotEmpty()) {
                if (batchMatches.size > 1 || batchMatches.any { isDisputedJournalMatch(it, row) }) {
                    disputed += DisputedJournalMatch(row, batchMatches, fromBatch = true)
                } else {
                    dupsBatch++
                }
                continue
            }
        }
        added += row
        addedByRoute.getOrPut(row.route) { mutableListOf() }.add(row)
    }
    return JournalImportDedupe(added, dupsExisting, dupsBatch, disputed)
}

internal fun reconcileJournal(old: List<JournalLeg>, selected: List<JournalLeg>, replace: Boolean): JournalChange {
    if (!replace) return enrichJournal(old,selected)
    val grouped = old.groupBy { it.route }
    val keep = if (replace) old.filterNot { it.imported } else old
    val incoming = selected.filterNot { row ->
        grouped[row.route].orEmpty().any { (!replace || !it.imported) && row.alsoMatches(it) }
    }
    val matched = incoming.mapNotNull { row -> grouped[row.route].orEmpty().firstOrNull { row.alsoMatches(it) } }
    return JournalChange(keep + incoming, incoming.size - matched.size,
        if (replace) old.count { it.imported } - matched.distinct().size else 0,
        incoming.count { row -> grouped[row.route].orEmpty().any { it != row && row.alsoMatches(it) } })
}

internal fun exportJournal(rows: List<JournalLeg>): String {
    fun cell(raw: String?): String {
        val text = raw.orEmpty()
        val value = if (text.firstOrNull() in listOf('=', '+', '-', '@')) "'$text" else text
        return "\"" + value.replace("\"","\"\"") + "\""
    }
    return buildString {
        append("Date,Flight number,From,To,Dep time,Arr time,Duration,Airline,Aircraft,Registration,Seat type,Flight class,Seat number,Flight reason,Note,Dep_id,Arr_id,Airline_id,Aircraft_id,SourceFrom,SourceTo,CsvMinutes,Diverted to,PlannedTo\r\n")
        rows.forEach { r ->
            val duration = r.minutes?.takeIf { it in 1..1440 }?.let { (it / 60).toString()+":"+(it % 60).toString().padStart(2,'0') }
            append(listOf(r.day,r.number,r.from,r.to,r.clock,r.arrivalClock,duration,
                r.airline?.plus(r.airlineCodes?.let { " ($it)" }.orEmpty()),
                r.model?.plus(r.equipmentCode?.let { " ($it)" }.orEmpty()),r.registration,r.seat,r.cabin,
                r.seatNumber,r.reason,r.note,r.depId,r.arrId,r.airlineId,r.aircraftId,r.sourceFrom,r.sourceTo,r.csvMinutes?.toString(),r.divertedTo,r.plannedTo)
                .joinToString(",") { cell(it) })
            append("\r\n")
        }
    }
}
