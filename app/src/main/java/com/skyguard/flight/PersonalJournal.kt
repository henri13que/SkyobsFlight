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
    val csvMinutes: Int? = null,
    val importSource: String? = null,
    val divertedTo: String? = null,
    val plannedTo: String? = null,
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
    fun applyDiversionChoice(useDivertedDestination: Boolean): JournalLeg {
        val div = divertedTo?.takeIf { it.isNotBlank() } ?: return this
        val origTo = plannedTo?.takeIf { it.isNotBlank() } ?: to
        return if (useDivertedDestination && div != from) {
            copy(to = div, plannedTo = origTo)
        } else {
            copy(to = origTo, plannedTo = null)
        }
    }
    fun diversionNotice(): String? {
        val div = divertedTo?.takeIf { it.isNotBlank() } ?: return null
        val plan = plannedTo?.takeIf { it.isNotBlank() }
        return if (plan != null && to == div && plan != div) {
            String.format(tr("Уход на запасной: %1\$s (по плану: %2\$s)", "Diverted to %1\$s (scheduled: %2\$s)"), div, plan)
        } else {
            String.format(tr("Уход на запасной: %1\$s (оставлен плановый прилёт: %2\$s)", "Diverted to %1\$s (scheduled destination kept: %2\$s)"), div, to)
        }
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

/**
 * Returns past flights that were diverted or passed ETA without confirmed landing,
 * kept strictly separate from confirmed archive candidates and always excluding CANCELED flights.
 */
internal fun TrackedFlight.disputedJournalEntry(now: Long): Pair<JournalLeg, String>? {
    if (status == FlightStatus.CANCELED) return null
    if (journalEntry(now) != null) return null
    val isDiverted = status == FlightStatus.DIVERTED
    val pastEta = archivedByEstimate == true ||
        (arrival?.expectedInstant ?: arrival?.scheduledInstant)?.toEpochMilli()?.let { it <= now } == true
    if (!isDiverted && !pastEta) return null
    val zone = departure?.effectiveTimeZoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() }
    val local = zone?.let { (departure?.scheduledInstant ?: departure?.actualInstant)?.atZone(it) }
    val day = local?.toLocalDate()?.toString() ?: date?.take(10) ?: return null
    val from = departure.airportKey() ?: return null
    val to = arrival.airportKey() ?: return null
    if (from == to) return null
    val leg = JournalLeg(
        day = day,
        from = from,
        to = to,
        number = flightNumber,
        clock = local?.toLocalTime()?.toString()?.take(5),
        minutes = (actualFlightMinutes ?: scheduledFlightMinutes)?.takeIf { it in 1..1440 },
        imported = false,
        km = distanceKm,
        airline = airlineName,
        model = aircraftModel,
        registration = aircraftReg,
        planned = false,
    )
    return leg to (if (isDiverted) "diverted" else "unconfirmed")
}

internal fun journalAirport(code: String): AirportEntry? =
    AviationRegistry.findAirport(code.takeIf { it.length == 3 }, code.takeIf { it.length == 4 }, null)

internal data class JournalPreview(
    val rows: List<JournalLeg>,
    val skipped: Int,
    val repeats: Int,
    val all: List<JournalLeg> = rows,
    val source: String = "myFlightradar24",
)

private val AITA_ISO = Regex("""^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(?::\d{2})?(?:Z|[+-]\d{2}:?\d{2})?$""")
private val IATA3 = Regex("""^[A-Z]{3}$""")
private val ISO_DATE_PREFIX = Regex("""^(\d{4}-\d{2}-\d{2})(?:[T\s].*)?$""")
private val DOT_DATE_PREFIX = Regex("""^(\d{1,2})\.(\d{1,2})\.(\d{4})(?:\s.*)?$""")
private val SLASH_DATE_PREFIX = Regex("""^(\d{1,2})/(\d{1,2})/(\d{4})(?:\s.*)?$""")
private val CLOCK_EXTRACT = Regex("""(?:^|[T\s])([01]?\d|2[0-3]):([0-5]\d)(?::[0-5]\d)?(?:Z|[+-]\d{2}:?\d{2})?$""")
private val LOCAL_DT = Regex("""^(\d{4}-\d{2}-\d{2})[T\s]([01]?\d|2[0-3]):([0-5]\d)(?::([0-5]\d))?""")

private fun parseFlexibleDate(raw: String?): LocalDate? {
    val s = raw?.trim().orEmpty()
    if (s.isEmpty()) return null
    ISO_DATE_PREFIX.matchEntire(s)?.let { m ->
        return runCatching { LocalDate.parse(m.groupValues[1]) }.getOrNull()
    }
    DOT_DATE_PREFIX.matchEntire(s)?.let { m ->
        val d = m.groupValues[1].toInt()
        val mo = m.groupValues[2].toInt()
        val y = m.groupValues[3].toInt()
        return runCatching { LocalDate.of(y, mo, d) }.getOrNull()
    }
    SLASH_DATE_PREFIX.matchEntire(s)?.let { m ->
        val a = m.groupValues[1].toInt()
        val b = m.groupValues[2].toInt()
        val y = m.groupValues[3].toInt()
        return runCatching {
            if (a > 12) LocalDate.of(y, b, a) else LocalDate.of(y, a, b)
        }.getOrNull()
    }
    return null
}

private fun extractClock(raw: String?): String? {
    val s = raw?.trim().orEmpty()
    if (s.isEmpty()) return null
    val m = CLOCK_EXTRACT.find(s) ?: return null
    return m.groupValues[1].padStart(2, '0') + ":" + m.groupValues[2]
}

private fun parseLocalDateTime(raw: String?): java.time.LocalDateTime? {
    val s = raw?.trim().orEmpty()
    val m = LOCAL_DT.find(s) ?: return null
    return runCatching {
        val d = LocalDate.parse(m.groupValues[1])
        val h = m.groupValues[2].toInt()
        val mi = m.groupValues[3].toInt()
        val sec = m.groupValues[4].takeIf { it.isNotEmpty() }?.toInt() ?: 0
        java.time.LocalDateTime.of(d, LocalTime.of(h, mi, sec))
    }.getOrNull()
}

private fun computeZoneMinutes(depRaw: String?, arrRaw: String?, depZone: String?, arrZone: String?): Int? {
    val dep = parseLocalDateTime(depRaw) ?: return null
    val arr = parseLocalDateTime(arrRaw) ?: return null
    if (depZone.isNullOrBlank() || arrZone.isNullOrBlank()) return null
    return runCatching {
        val t0 = dep.atZone(ZoneId.of(depZone)).toInstant()
        val t1 = arr.atZone(ZoneId.of(arrZone)).toInstant()
        java.time.Duration.between(t0, t1).toMinutes().toInt().takeIf { it in 1..1440 }
    }.getOrNull()
}

private fun cleanOptional(raw: String?): String? {
    val s = raw?.trim()?.take(96).orEmpty()
    return s.takeIf { it.isNotEmpty() && it != "0" && !it.equals("none", ignoreCase = true) && !it.equals("null", ignoreCase = true) }
}

private fun normalizeCabin(raw: String?, source: String): String? {
    val s = cleanOptional(raw)?.take(24) ?: return null
    if (source == "myFlightradar24") return s
    return when (s.uppercase().replace(Regex("""[\s_-]+"""), "")) {
        "Y", "ECONOMY", "ECOLIGHT", "COACH" -> "Economy"
        "P", "W", "PLUS", "ECONOMY+", "PREMIUMECONOMY", "ECONOMYPLUS" -> "Premium Economy"
        "C", "J", "BUSINESS" -> "Business"
        "F", "FIRST" -> "First"
        else -> s
    }
}

private fun normalizeSeatType(raw: String?, source: String): String? {
    val s = cleanOptional(raw)?.take(24) ?: return null
    if (source == "myFlightradar24") return s
    return when (s.uppercase()) {
        "W", "WINDOW" -> "Window"
        "A", "AISLE" -> "Aisle"
        "M", "MIDDLE" -> "Middle"
        else -> s
    }
}

private fun normalizeReason(raw: String?, source: String): String? {
    val s = cleanOptional(raw)?.take(24) ?: return null
    if (source == "myFlightradar24") return s
    return when (s.uppercase()) {
        "B", "BUSINESS", "WORK" -> "Business"
        "L", "LEISURE", "PERSONAL", "VACATION" -> "Leisure"
        "C", "CREW" -> "Crew"
        "O", "OTHER" -> "Other"
        else -> s
    }
}

private fun detectCsvSource(fields: List<String>): String = when {
    fields.any { it == "gate departure (scheduled)" || it == "tail number" || it == "aircraft type name" || it == "flight flighty id" } -> "Flighty"
    fields.any { it == "departure_airport_code" || it == "byair_flight_id" } -> "byAir"
    fields.any { it == "from_oid" || it == "to_oid" } || ("flight_number" in fields && "plane" in fields) -> "OpenFlights"
    else -> "myFlightradar24"
}

private fun parseAppInTheAir(
    clean: String,
    today: LocalDate,
    existing: List<JournalLeg>,
    aliases: Map<String, String?>,
    resolve: (String) -> AirportEntry?,
): JournalPreview? {
    val hasSection = Regex("""(?:^|\n)\s*flights:\s*\n""", RegexOption.IGNORE_CASE).containsMatchIn(clean)
    val rawLines = mutableListOf<String>()
    if (hasSection) {
        val tripRegex = Regex("""(?:^|\n)Ownership\.(\w+);[^\n]*\n[\s\S]*?flights:\s*\n([\s\S]*?)(?=\n(?:hotels:|Ownership\.|trips:|user:|devices:|accounts:)|\z)""", RegexOption.IGNORE_CASE)
        val tripMatches = tripRegex.findAll(clean).toList()
        if (tripMatches.isNotEmpty()) {
            val hasMine = tripMatches.any { it.groupValues[1].equals("MINE", ignoreCase = true) }
            for (m in tripMatches) {
                if (hasMine && !m.groupValues[1].equals("MINE", ignoreCase = true)) continue
                rawLines += m.groupValues[2].split('\n').map { it.trim() }.filter { it.isNotEmpty() && ';' in it }
            }
        } else {
            val blockRegex = Regex("""(?:^|\n)\s*flights:\s*\n([\s\S]*?)(?=\n(?:hotels:|Ownership\.|trips:|user:|devices:|accounts:)|\z)""", RegexOption.IGNORE_CASE)
            for (m in blockRegex.findAll(clean)) {
                rawLines += m.groupValues[1].split('\n').map { it.trim() }.filter { it.isNotEmpty() && ';' in it }
            }
        }
    } else {
        val candidates = clean.split('\n').map { it.trim() }.filter { it.count { ch -> ch == ';' } >= 10 }
        val matching = candidates.filter { line ->
            val cols = line.split(';').map { it.trim() }
            (0..cols.size - 4).any { i ->
                IATA3.matches(cols[i].uppercase()) && IATA3.matches(cols[i + 1].uppercase()) && AITA_ISO.matches(cols[i + 2])
            }
        }
        if (matching.isEmpty()) return null
        rawLines += matching
    }
    if (rawLines.isEmpty()) return null
    require(rawLines.size <= 10000)

    val result = mutableListOf<JournalLeg>()
    val all = mutableListOf<JournalLeg>()
    val byRoute = mutableMapOf<String, MutableList<JournalLeg>>()
    val saved = existing.groupBy { it.route }
    var skipped = 0
    var repeats = 0

    for (line in rawLines) {
        val entry = runCatching {
            val cols = line.split(';').map { it.trim() }
            val idx = (0..cols.size - 4).firstOrNull { i ->
                IATA3.matches(cols[i].uppercase()) && IATA3.matches(cols[i + 1].uppercase()) && AITA_ISO.matches(cols[i + 2])
            } ?: return@runCatching null
            val rawA = cols[idx].uppercase()
            val rawB = cols[idx + 1].uppercase()
            val a = aliases[rawA] ?: rawA
            val b = aliases[rawB] ?: rawB
            require(a != b)
            val depIso = cols.getOrNull(idx + 4)?.takeIf { AITA_ISO.matches(it) } ?: cols[idx + 2]
            val arrIso = cols.getOrNull(idx + 5)?.takeIf { AITA_ISO.matches(it) } ?: cols.getOrNull(idx + 3)?.takeIf { AITA_ISO.matches(it) }
            val depDt = requireNotNull(parseLocalDateTime(depIso))
            val depInstant = depDt.atZone(ZoneId.of("UTC")).toInstant()
            val arrInstant = arrIso?.let { parseLocalDateTime(it)?.atZone(ZoneId.of("UTC"))?.toInstant() }
            val depZone = resolve(a)?.timeZoneId
            val arrZone = resolve(b)?.timeZoneId
            val localDep = depZone?.let { runCatching { depInstant.atZone(ZoneId.of(it)) }.getOrNull() }
            val localArr = if (arrInstant != null && arrZone != null) runCatching { arrInstant.atZone(ZoneId.of(arrZone)) }.getOrNull() else null
            val day = localDep?.toLocalDate() ?: depDt.toLocalDate()
            val clock = (localDep?.toLocalTime() ?: depDt.toLocalTime()).toString().take(5)
            val landing = (localArr?.toLocalTime() ?: arrIso?.let { parseLocalDateTime(it)?.toLocalTime() })?.toString()?.take(5)
            val minutes = arrInstant?.let {
                java.time.Duration.between(depInstant, it).toMinutes().toInt().takeIf { m -> m in 1..1440 }
            }
            val flightPart = cols.getOrNull(idx - 2).orEmpty().uppercase().replace(" ", "")
            val carrierPart = cols.getOrNull(idx - 3).orEmpty().uppercase().replace(" ", "")
            val number = when {
                carrierPart.matches(Regex("[A-Z0-9]{2,3}")) && flightPart.matches(Regex("\\d{1,4}[A-Z]?")) -> carrierPart + flightPart
                flightPart.matches(Regex("[A-Z0-9-]{2,12}")) -> flightPart
                else -> ""
            }
            val model = cleanOptional(cols.getOrNull(idx - 1))
            val rawSeatClass = cols.getOrNull(0)?.substringBefore('(')?.trim()
            val cabin = normalizeCabin(rawSeatClass, "App in the Air")
            val seatNumber = cleanOptional(cols.getOrNull(1))
            JournalLeg(
                day = day.toString(),
                from = a,
                to = b,
                number = number,
                clock = clock.takeUnless { it == "00:00" && landing == "00:00" },
                minutes = minutes,
                model = model,
                seatNumber = seatNumber,
                cabin = cabin,
                planned = journalFuture(day, clock, depZone, today),
                arrivalClock = landing.takeUnless { clock == "00:00" && it == "00:00" },
                sourceFrom = rawA.takeIf { it != a },
                sourceTo = rawB.takeIf { it != b },
                importSource = "App in the Air",
            )
        }.getOrNull()
        if (entry == null) { skipped++; continue }
        val same = byRoute.getOrPut(entry.route) { mutableListOf() }
        if (same.any { it.alsoMatches(entry) }) { repeats++; continue }
        same.add(entry)
        all.add(entry)
        if (saved[entry.route].orEmpty().any { it.alsoMatches(entry) }) repeats++ else result.add(entry)
    }
    return JournalPreview(result, skipped, repeats, all, "App in the Air")
}

internal fun parseMyFr24(text: String, today: LocalDate, existing: List<JournalLeg>,
                         resolve: (String) -> AirportEntry? = ::journalAirport): JournalPreview {
    require(text.length <= 4_194_304)
    val clean = text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n') + "\n"
    val aliases = existing.flatMap { listOfNotNull(it.sourceFrom?.let { src -> src to it.from },it.sourceTo?.let { src -> src to it.to }) }
        .groupBy({ it.first }, { it.second }).mapValues { it.value.distinct().singleOrNull() }
    parseAppInTheAir(clean, today, existing, aliases, resolve)?.let { return it }

    val records = mutableListOf<String>()
    var quoted = false
    var start = 0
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
    val fields = requireNotNull(csvFields(header.lowercase(), sep)).map { it.trim() }
    val source = detectCsvSource(fields)
    fun col(vararg names: String) = fields.indexOfFirst { it in names }
    val date = col("date", "flight_date", "scheduled_departure", "actual_departure", "gate departure (scheduled)", "gate departure (actual)")
    val from = col("from", "origin", "departure_airport_code", "departure airport", "departure")
    val to = col("to", "destination", "arrival_airport_code", "arrival airport", "arrival")
    val no = col("flight number", "flight_number", "flight_code", "flight")
    val depCols = listOf("dep time", "departure time", "departure_time", "gate departure (actual)", "gate departure (scheduled)", "actual_departure", "scheduled_departure", "take off (actual)", "take off (scheduled)").map { col(it) }.filter { it >= 0 }
    val arrCols = listOf("arr time", "arrival time", "arrival_time", "gate arrival (actual)", "gate arrival (scheduled)", "actual_arrival", "scheduled_arrival", "landing (actual)", "landing (scheduled)").map { col(it) }.filter { it >= 0 }
    val actualDepCol = col("gate departure (actual)", "actual_departure")
    val actualArrCol = col("gate arrival (actual)", "actual_arrival")
    val schedDepCol = col("gate departure (scheduled)", "scheduled_departure")
    val schedArrCol = col("gate arrival (scheduled)", "scheduled_arrival")
    val duration = col("duration")
    val airline = col("airline")
    val model = col("aircraft", "aircraft type name", "plane")
    val reg = col("registration", "tail number", "tail_number")
    val seat = col("seat type", "seat_type")
    val cabin = col("flight class", "cabin class", "seat_class", "class")
    val canceledCol = col("canceled", "cancelled")
    val divertedCol = col("diverted to", "divertedto")
    val plannedToCol = col("plannedto", "planned to")
    val seatNumCol = col("seat number", "seat_number", "seat")
    val reasonCol = col("flight reason", "purpose", "reason")
    val noteCol = col("note", "notes")
    val depIdCol = col("dep_id", "from_oid")
    val arrIdCol = col("arr_id", "to_oid")
    val airlineIdCol = col("airline_id", "airline_oid")
    val aircraftIdCol = col("aircraft_id", "plane_oid")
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
            if (canceledCol >= 0) {
                val c = row.getOrNull(canceledCol)?.trim()?.lowercase()
                if (c in setOf("true", "1", "yes", "y")) return@runCatching null
            }
            val rawDateCell = row.getOrNull(date)
                ?.takeIf { it.isNotBlank() }
                ?: depCols.firstNotNullOfOrNull { row.getOrNull(it)?.takeIf(String::isNotBlank) }
            val day = requireNotNull(parseFlexibleDate(rawDateCell))

            val rawA = requireNotNull(airport(row[from]))
            val rawB = requireNotNull(airport(row[to]))
            fun original(field: String) = row.getOrNull(col(field))?.uppercase()?.takeIf { it.matches(Regex("[A-Z]{3,4}")) }
            val origin = original("sourcefrom") ?: rawA
            val dest = original("sourceto") ?: rawB
            val a = aliases[origin] ?: rawA
            val b = aliases[dest] ?: rawB
            require(a != b)
            fun value(i: Int) = if (i < 0) null else cleanOptional(row.getOrNull(i))
            val rawAirline = value(airline)
            val rawFlight = row.getOrNull(no).orEmpty().uppercase().replace(" ", "")
            val combinedFlight = if (rawFlight.matches(Regex("\\d{1,4}[A-Z]?")) && rawAirline != null && rawAirline.uppercase().matches(Regex("[A-Z0-9]{2,3}"))) {
                rawAirline.uppercase() + rawFlight
            } else rawFlight
            val number = combinedFlight.takeIf { it.matches(Regex("[A-Z0-9-]{1,12}")) }.orEmpty()

            val depRaw = depCols.firstNotNullOfOrNull { row.getOrNull(it)?.trim()?.takeIf(String::isNotEmpty) }
                ?: rawDateCell?.takeIf { extractClock(it) != null }
            val arrRaw = arrCols.firstNotNullOfOrNull { row.getOrNull(it)?.trim()?.takeIf(String::isNotEmpty) }
            val time = extractClock(depRaw)
            val landing = extractClock(arrRaw)
            val clock = time.takeUnless { it == "00:00" && landing == "00:00" }
            val explicitMinutes = row.getOrNull(duration)?.trim()?.let {
                Regex("""(\d{1,2}):([0-5]\d)(?::[0-5]\d)?""").matchEntire(it)?.let { m ->
                    (m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt()).takeIf { n -> n in 1..1440 }
                }
            }
            val depZone = resolve(a)?.timeZoneId
            val arrZone = resolve(b)?.timeZoneId
            val computedMinutes = explicitMinutes ?: run {
                val actDep = if (actualDepCol >= 0) row.getOrNull(actualDepCol)?.trim()?.takeIf(String::isNotEmpty) else null
                val actArr = if (actualArrCol >= 0) row.getOrNull(actualArrCol)?.trim()?.takeIf(String::isNotEmpty) else null
                val schDep = if (schedDepCol >= 0) row.getOrNull(schedDepCol)?.trim()?.takeIf(String::isNotEmpty) else null
                val schArr = if (schedArrCol >= 0) row.getOrNull(schedArrCol)?.trim()?.takeIf(String::isNotEmpty) else null
                when {
                    actDep != null && actArr != null -> computeZoneMinutes(actDep, actArr, depZone, arrZone)
                    schDep != null && schArr != null -> computeZoneMinutes(schDep, schArr, depZone, arrZone)
                    else -> computeZoneMinutes(depRaw, arrRaw, depZone, arrZone)
                }
            }
            fun extra(i: Int) = if (i < 0) null else row.getOrNull(i)?.trim()?.takeIf { it.isNotEmpty() && !it.equals("none", ignoreCase = true) }
            fun suffix(i: Int) = value(i)?.substringAfterLast(" (", "")?.removeSuffix(")")?.takeIf { it.any(Char::isLetterOrDigit) }
            val diverted = if (divertedCol >= 0) extra(divertedCol)?.let { raw ->
                airport(raw) ?: raw.uppercase().takeIf { it.matches(Regex("[A-Z]{3,4}")) }
            }?.takeIf { it != a } else null
            val plannedDest = if (plannedToCol >= 0) extra(plannedToCol)?.let { raw ->
                airport(raw) ?: raw.uppercase().takeIf { it.matches(Regex("[A-Z]{3,4}")) }
            }?.takeIf { it != a } else null
            val baseNote = extra(noteCol)
            JournalLeg(
                day = day.toString(),
                from = a,
                to = b,
                number = number,
                clock = clock,
                minutes = computedMinutes,
                seatNumber = extra(seatNumCol),
                reason = normalizeReason(extra(reasonCol), source),
                note = baseNote,
                depId = extra(depIdCol),
                arrId = extra(arrIdCol),
                airlineId = extra(airlineIdCol),
                aircraftId = extra(aircraftIdCol),
                airlineCodes = suffix(airline),
                equipmentCode = suffix(model),
                sourceFrom = origin.takeIf { it != a },
                sourceTo = dest.takeIf { it != b },
                csvMinutes = row.getOrNull(col("csvminutes"))?.toIntOrNull()?.takeIf { it in 1..1440 },
                airline = rawAirline?.substringBeforeLast(" (")?.takeUnless { it == "(/)" },
                model = value(model)?.substringBeforeLast(" (")?.takeUnless { it == "()" },
                registration = value(reg)?.uppercase(),
                seat = normalizeSeatType(row.getOrNull(seat), source),
                cabin = normalizeCabin(row.getOrNull(cabin), source),
                planned = journalFuture(day, clock, depZone, today),
                arrivalClock = landing.takeUnless { time == "00:00" && it == "00:00" },
                importSource = source.takeUnless { it == "myFlightradar24" },
                divertedTo = diverted,
                plannedTo = plannedDest,
            )
        }.getOrNull()
        if (entry == null) { skipped++; continue }
        val same = byRoute.getOrPut(entry.route) { mutableListOf() }
        if (same.any { it.alsoMatches(entry) }) { repeats++; continue }
        same.add(entry)
        all.add(entry)
        if (saved[entry.route].orEmpty().any { it.alsoMatches(entry) }) repeats++ else result.add(entry)
    }
    return JournalPreview(result, skipped, repeats, all, source)
}

internal fun TrackedFlight.plannedJournalEntry(now: Long): JournalLeg? {
    val start = departure?.scheduledInstant ?: return null
    if (start.toEpochMilli() <= now || status == FlightStatus.CANCELED || archivedByEstimate == true) return null
    val zone = departure?.effectiveTimeZoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: return null
    val local = start.atZone(zone)
    val duration = arrival?.scheduledInstant?.let { java.time.Duration.between(start, it).toMinutes() }
    return JournalLeg(local.toLocalDate().toString(), departure.airportKey() ?: return null,
        arrival.airportKey() ?: return null, flightNumber, local.toLocalTime().toString().take(5),
        duration?.takeIf { it in 1..1440 }?.toInt(), imported = false, planned = true,
        km = distanceKm, airline = airlineName, model = aircraftModel, registration = aircraftReg)
}

internal fun selectedJournalLegs(rows: List<JournalLeg>, picked: Set<String>) =
    rows.filter { it.key in picked }.distinctBy { it.key }
