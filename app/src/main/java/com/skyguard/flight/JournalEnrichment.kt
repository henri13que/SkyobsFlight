package com.skyguard.flight

import java.time.*

internal fun enrichJournal(old: List<JournalLeg>, selected: List<JournalLeg>, chosen:Map<JournalLeg,JournalLeg> = emptyMap()): JournalChange {
    val index = old.indices.groupBy { old[it].route }
    val days = old.indices.groupBy { old[it].day }
    val next = old.toMutableList()
    val conflicts = linkedMapOf<JournalLeg,List<JournalLeg>>()
    val changes = mutableMapOf<Int,MutableList<JournalLeg>>()
    for (incoming in selected) {
        val direct = index[incoming.route].orEmpty().filter { old[it].alsoMatches(incoming) }
        // A legacy importer sometimes stored the last word of a city as a code.
        // Never infer a replacement airport here. The user links it separately.
        val candidates = if (direct.isNotEmpty()) direct else days[incoming.day].orEmpty().filter {
            val r = old[it]
            r.imported && r.clock != null && r.clock == incoming.clock && r.number.isNotBlank() &&
                r.number.equals(incoming.number,true) &&
                ((r.from == incoming.from && journalAirport(r.to) == null && journalAirport(incoming.to) != null) ||
                 (r.to == incoming.to && journalAirport(r.from) == null && journalAirport(incoming.from) != null))
        }
        if (candidates.isEmpty()) next.add(incoming)
        val candidatesRows = candidates.map(old::get)
        val one = candidatesRows.singleOrNull()
        val ambiguous = candidates.size > 1 || (one != null && one.number.isNotBlank() && incoming.number.isNotBlank() &&
            SkyGuardRepository.normalizeFlightNumber(one.number).ifBlank { one.number } !=
            SkyGuardRepository.normalizeFlightNumber(incoming.number).ifBlank { incoming.number })
        if (ambiguous) conflicts[incoming] = candidatesRows
        val target = if (ambiguous) candidates.firstOrNull { old[it] == chosen[incoming] } else candidates.singleOrNull()
        if (target != null) changes.getOrPut(target) { mutableListOf() }.add(incoming)
    }
    var updated = 0
    var models = 0
    var tails = 0
    for ((i,list) in changes) {
        val row = old[i]
        if (list.size > 1) list.forEach { conflicts.putIfAbsent(it,listOf(row)) }
        val fresh = if (list.size==1) list.first() else list.singleOrNull { chosen[it]==row } ?: continue
        val sameCarrier = row.airline.isNullOrBlank() || row.airline == fresh.airline
        val sameType = row.model.isNullOrBlank() || row.model == fresh.model
        val merged = row.copy(
            number = row.number.ifBlank { fresh.number }, clock = row.clock ?: fresh.clock,
            minutes = row.minutes ?: fresh.minutes, arrivalClock = row.arrivalClock ?: fresh.arrivalClock,
            airline = row.airline?.takeIf { it.isNotBlank() } ?: fresh.airline,
            model = row.model?.takeIf { it.isNotBlank() } ?: fresh.model,
            registration = row.registration?.takeIf { it.isNotBlank() } ?: fresh.registration,
            seat = row.seat ?: fresh.seat,cabin = row.cabin ?: fresh.cabin,
            seatNumber = row.seatNumber ?: fresh.seatNumber, reason = row.reason ?: fresh.reason,
            note = row.note ?: fresh.note,depId = row.depId ?: fresh.depId.takeIf { row.from == fresh.from },
            arrId = row.arrId ?: fresh.arrId.takeIf { row.to == fresh.to },
            airlineId = row.airlineId ?: fresh.airlineId.takeIf { sameCarrier },
            aircraftId = row.aircraftId ?: fresh.aircraftId.takeIf { sameType },
            airlineCodes = row.airlineCodes ?: fresh.airlineCodes.takeIf { sameCarrier },
            equipmentCode = row.equipmentCode ?: fresh.equipmentCode.takeIf { sameType },
            divertedTo = row.divertedTo ?: fresh.divertedTo,
            plannedTo = row.plannedTo ?: fresh.plannedTo)
        if (row.model.isNullOrBlank() && !merged.model.isNullOrBlank()) models++
        if (row.registration.isNullOrBlank() && !merged.registration.isNullOrBlank()) tails++
        if (merged != row) { next[i] = merged; updated++ }
    }
    return JournalChange(next,next.size-old.size,0,updated,conflicts,models,tails)
}

internal fun remapJournal(rows: List<JournalLeg>, links: Map<String,String>,
    lookup: (String) -> AirportEntry? = ::journalAirport): List<JournalLeg> {
    val result = rows.map { row ->
        val origin = row.sourceFrom ?: row.from
        val dest = row.sourceTo ?: row.to
        val a = links[origin] ?: row.from
        val b = links[dest] ?: row.to
        if (a == row.from && b == row.to) return@map row
        require(a != b)
        val minutes = runCatching {
            val start = LocalDate.parse(row.day).atTime(LocalTime.parse(row.clock))
            val from = ZoneId.of(lookup(a)?.timeZoneId ?: return@runCatching null)
            val to = ZoneId.of(lookup(b)?.timeZoneId ?: return@runCatching null)
            val dep = start.toInstant(from.rules.getValidOffsets(start).single())
            val arrivals = (-1L..2L).mapNotNull { offset ->
                val local = start.toLocalDate().plusDays(offset).atTime(LocalTime.parse(row.arrivalClock))
                val zone = to.rules.getValidOffsets(local).singleOrNull() ?: return@mapNotNull null
                Duration.between(dep,local.toInstant(zone)).toMinutes().takeIf { it in 1..1440 }?.toInt()
            }
            arrivals.distinct().singleOrNull()
        }.getOrNull()
        row.copy(from=a,to=b,sourceFrom=origin.takeIf { it != a },
            sourceTo=dest.takeIf { it != b },km=null,
            csvMinutes=row.csvMinutes ?: row.minutes.takeIf { row.imported && minutes != null && minutes != row.minutes },
            minutes=if (row.imported && row.airborne == null && row.manual != true)
                minutes ?: row.csvMinutes ?: row.minutes else row.minutes ?: minutes)
    }
    val grouped = result.groupBy { it.route }
    require(result.indices.none { i -> rows[i] != result[i] && grouped.getValue(result[i].route).any { it !== result[i] && it.alsoMatches(result[i]) } })
    return result
}

internal fun journalCarrier(row: JournalLeg, groups: Boolean): String? {
    val raw = row.airline?.trim()?.takeUnless { it.isBlank() || it == "(/)" }
    val code = FlightIdentity.parse(row.number)?.iataCarrier
    val name = raw ?: code?.let { AviationRegistry.findAirline(it)?.nameEn ?: it } ?: return null
    val key = name.lowercase().replace(Regex("[^a-zа-яё0-9]"),"")
    val family = when (key) {
        "aeroflot","aeroflotrussianairlines","аэрофлот","rossiya","rossiyaairlines","россия","pobeda","pobedaairlines","победа","pulkovo","pulkovoaviation","pulkovoairlines","pulkovoavia","пулково" -> "Aeroflot Group"
        "lufthansa","deutschelufthansa","lufthansacityline","lufthansacityairlines","airdolomiti","swiss","swissinternationalairlines","swissinternationalairlinesag","austrian","austrianairlines","brusselsairlines","edelweissair","discoverairlines","eurowings","eurowingsdiscover","germanwings" -> "Lufthansa Group"
        "ryanair","ryanairdac","ryanairuk","ryanairsun","buzz","maltaair","laudaeurope","laudamotion" -> "Ryanair Group"
        "wizzair","wizzairuk","wizzairhungary","wizzairmalta","wizzairabudhabi" -> "Wizz Air Group"
        else -> null
    }
    if (groups && family != null) return family
    return when(key) {
        "aeroflotrussianairlines","аэрофлот" -> "Aeroflot"
        "wizzairhungary" -> "Wizz Air"
        "rossiyaairlines","россия" -> "Rossiya"
        "ryanairdac" -> "Ryanair"
        "swissinternationalairlines" -> "SWISS"
        else -> name
    }
}
