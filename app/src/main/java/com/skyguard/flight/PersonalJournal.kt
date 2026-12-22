package com.skyguard.flight

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

internal data class JournalLeg(
    val day: String, val from: String, val to: String, val number: String,
    val clock: String?, val minutes: Int?, val imported: Boolean = true,
    val km: Int? = null, val airborne: Int? = null,
    val airline: String? = null, val model: String? = null, val registration: String? = null,
    val seat: String? = null, val cabin: String? = null, val delay: Int? = null,
    val observedKm: Int? = null, val planned: Boolean? = null, val manual: Boolean? = null,
    val arrivalClock: String? = null,
    val seatNumber: String? = null, val reason: String? = null, val note: String? = null,
    val depId: String? = null, val arrId: String? = null, val airlineId: String? = null, val aircraftId: String? = null,
    val sourceFrom: String? = null, val sourceTo: String? = null,
    val airlineCodes: String? = null, val equipmentCode: String? = null,
    val csvMinutes: Int? = null
) {
    val route get() = "$day/$from/$to"
    val key get() = "$route/" + (clock ?: number)
    fun alsoMatches(other: JournalLeg): Boolean {
        if (route != other.route) return false
        if (clock != null && other.clock != null && clock == other.clock) return true
        if (number.isNotBlank() && other.number.isNotBlank())
            return SkyGuardRepository.normalizeFlightNumber(number).ifBlank { number } ==
                SkyGuardRepository.normalizeFlightNumber(other.number).ifBlank { other.number }
        return clock == null || other.clock == null
    }
}

internal fun TrackedFlight.journalEntry(now: Long): JournalLeg? {
    if (archivedByEstimate == true || !hasLandedAtDestination(now) ||
        (arrival?.actualInstant?.toEpochMilli() ?: now) > now) return null
    val zone = departure?.effectiveTimeZoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() }
    val local = zone?.let { (departure?.scheduledInstant ?: departure?.actualInstant)?.atZone(it) }
    val day = local?.toLocalDate()?.toString() ?: date?.take(10) ?: return null
    val air = runCatching {
        java.time.Duration.between(java.time.Instant.parse(takeoffUtc), java.time.Instant.parse(touchdownUtc))
            .toMinutes().takeIf { it in 1..1440 }?.toInt()
    }.getOrNull()
    return JournalLeg(day, departure.airportKey() ?: return null, arrival.airportKey() ?: return null,
        flightNumber, local?.toLocalTime()?.toString()?.take(5), actualFlightMinutes?.takeIf { it in 1..1440 },
        false, distanceKm, air, airlineName, aircraftModel, aircraftReg,
        delay = arrival?.actualDiffMinutes, observedKm = observedDistanceKm())
}

internal fun journalAirport(code: String): AirportEntry? =
    AviationRegistry.findAirport(code.takeIf { it.length == 3 }, code.takeIf { it.length == 4 }, null)

internal data class JournalPreview(val rows: List<JournalLeg>, val skipped: Int, val repeats: Int, val all: List<JournalLeg> = rows)

internal fun parseMyFr24(text: String, today: LocalDate, existing: List<JournalLeg>,
                         resolve: (String) -> AirportEntry? = ::journalAirport): JournalPreview {
    require(text.length <= 4_194_304)
    val records = mutableListOf<String>()
    var quoted = false
    var start = 0
    val clean = text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n') + "\n"
    clean.forEachIndexed { i, c ->
        if (c == '"') quoted = !quoted
        if (c == '\n' && !quoted) {
            val record = clean.substring(start, i)
            if (record.isNotBlank()) records.add(record)
            start = i + 1
            require(records.size <= 10001)
        }
    }
    require(!quoted && records.isNotEmpty())
    val header = records.first()
    val sep = if (header.count { it == ';' } > header.count { it == ',' }) ';' else ','
    val fields = requireNotNull(csvFields(header.lowercase(), sep))
    fun col(vararg names: String) = fields.indexOfFirst { it in names }
    val date = col("date")
    val from = col("from", "origin")
    val to = col("to", "destination")
    val no = col("flight number", "flight")
    val departure = col("dep time", "departure time")
    val duration = col("duration")
    val arrival = col("arr time", "arrival time")
    val airline = col("airline")
    val model = col("aircraft")
    val reg = col("registration")
    val seat = col("seat type")
    val cabin = col("flight class")
    val extras = listOf("seat number","flight reason","note","dep_id","arr_id","airline_id","aircraft_id").map { col(it) }
    val aliases = existing.flatMap { listOfNotNull(it.sourceFrom?.let { src -> src to it.from },it.sourceTo?.let { src -> src to it.to }) }
        .groupBy({ it.first }, { it.second }).mapValues { it.value.distinct().singleOrNull() }
    require(minOf(date, from, to) >= 0)
    fun airport(raw: String): String? {
        val s = raw.uppercase().trim().substringAfterLast('(').removeSuffix(")").trim()
        val pair = Regex("""\b([A-Z]{3,4})\s*/\s*([A-Z]{3,4})\b""").find(s)
        val codes = pair?.groupValues?.drop(1) ?: listOf(s.substringAfterLast('(').removeSuffix(")").trim())
        if (codes.any { !it.matches(Regex("[A-Z]{3,4}")) }) return null
        val known = codes.mapNotNull(resolve).distinctBy { it.icao.ifBlank { it.iata } }
        if (known.size > 1) return null
        return known.firstOrNull()?.iata?.takeIf { it.isNotBlank() } ?: codes.minBy { it.length }
    }
    val result = mutableListOf<JournalLeg>()
    val all = mutableListOf<JournalLeg>()
    val byRoute = mutableMapOf<String, MutableList<JournalLeg>>()
    val saved = existing.groupBy { it.route }
    var skipped = 0
    var repeats = 0
    for (record in records.drop(1)) {
        val entry = runCatching {
            val row = requireNotNull(csvFields(record, sep))
            val day = LocalDate.parse(row[date])

            val rawA = requireNotNull(airport(row[from]))
            val rawB = requireNotNull(airport(row[to]))
            fun original(field:String) = row.getOrNull(col(field))?.uppercase()?.takeIf { it.matches(Regex("[A-Z]{3,4}")) }
            val origin = original("sourcefrom") ?: rawA
            val dest = original("sourceto") ?: rawB
            val a = aliases[origin] ?: rawA
            val b = aliases[dest] ?: rawB
            require(a != b)
            val number = row.getOrNull(no).orEmpty().uppercase().replace(" ", "").takeIf {
                it.matches(Regex("[A-Z0-9-]{1,12}"))
            }.orEmpty()
            val time = row.getOrNull(departure)?.let {
                runCatching { LocalTime.parse(it).toString().take(5) }.getOrNull()
            }
            val minutes = row.getOrNull(duration)?.let {
                Regex("""(\d{1,2}):([0-5]\d)(?::[0-5]\d)?""").matchEntire(it)?.let { m ->
                    (m.groupValues[1].toInt()*60+m.groupValues[2].toInt()).takeIf { it in 1..1440 }
                }
            }
            fun value(i: Int) = row.getOrNull(i)?.take(96)?.trim()?.takeIf { it.isNotEmpty() && it != "0" }
            val landing = value(arrival)?.let { runCatching { LocalTime.parse(it).toString().take(5) }.getOrNull() }
            val clock = time.takeUnless { it == "00:00" && landing == "00:00" }
            fun extra(i:Int) = row.getOrNull(extras[i])?.trim()?.takeIf { it.isNotEmpty() }
            fun suffix(i:Int) = value(i)?.substringAfterLast(" (","")?.removeSuffix(")")?.takeIf { it.any(Char::isLetterOrDigit) }
            JournalLeg(day.toString(), a, b, number, clock, minutes,
                seatNumber = extra(0), reason = extra(1), note = extra(2), depId = extra(3), arrId = extra(4),
                airlineId = extra(5), aircraftId = extra(6), airlineCodes = suffix(airline), equipmentCode = suffix(model),
                sourceFrom = origin.takeIf { it != a }, sourceTo = dest.takeIf { it != b },
                csvMinutes = row.getOrNull(col("csvminutes"))?.toIntOrNull()?.takeIf { it in 1..1440 },
                airline = value(airline)?.substringBeforeLast(" (")?.takeUnless { it == "(/)" },
                model = value(model)?.substringBeforeLast(" (")?.takeUnless { it == "()" }, registration = value(reg)?.uppercase(),
                seat = row.getOrNull(seat)?.take(24)?.ifBlank { null }, cabin = row.getOrNull(cabin)?.take(24)?.ifBlank { null }, planned = journalFuture(day,clock,resolve(a)?.timeZoneId,today),
                arrivalClock = landing.takeUnless { time == "00:00" && it == "00:00" })
        }.getOrNull()
        if (entry == null) { skipped++; continue }
        val same = byRoute.getOrPut(entry.route) { mutableListOf() }
        if (same.any { it.alsoMatches(entry) }) { repeats++; continue }
        same.add(entry)
        all.add(entry)
        if (saved[entry.route].orEmpty().any { it.alsoMatches(entry) }) repeats++ else result.add(entry)
    }
    return JournalPreview(result, skipped, repeats, all)
}
