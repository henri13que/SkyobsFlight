package com.skyguard.flight

import java.time.*
import java.time.format.DateTimeFormatter

internal const val TRIP_HEADER = "flight,date,from,to,departure,arrival_date,arrival"
internal const val TRIP_LIMIT = 2 * 1024 * 1024
internal data class ImportLine(val line: Int, val flight: TrackedFlight?, val duplicate: Boolean = false)

internal fun csvFields(line: String, delimiter: Char): List<String>? {
    val result = mutableListOf<String>()
    var i = 0
    while (true) {
        val field = StringBuilder()
        if (line.getOrNull(i) == '"') {
            i++
            while (true) {
                val ch = line.getOrNull(i++) ?: return null
                if (ch != '"') field.append(ch)
                else if (line.getOrNull(i) == '"') { field.append('"'); i++ }
                else break
            }
        } else while (i < line.length && line[i] != delimiter) {
            if (line[i] == '"') return null
            field.append(line[i++])
        }
        result.add(field.toString().trim())
        if (i == line.length) return result
        if (line[i++] != delimiter) return null
    }
}

private val routePattern = Regex("""\b([A-Z]{3})\s*(?:[-–—→/>]+|TO|В)\s*([A-Z]{3})\b""")
private val numberPattern = Regex("""\b([A-Z][A-Z0-9]|[0-9][A-Z])\s?([0-9]{1,4}[A-Z]?)\b""")

internal fun calendarTime(property: String, value: String, airportZone: String): LocalDateTime {
    val target = ZoneId.of(airportZone)
    val raw = value.removeSuffix("Z")
    if (raw.length == 8) return LocalDate.parse(raw, DateTimeFormatter.BASIC_ISO_DATE).atStartOfDay()
    val local = LocalDateTime.parse(raw, DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmm[ss]")
        .withResolverStyle(java.time.format.ResolverStyle.STRICT))
    val zone = when {
        value.endsWith("Z") -> ZoneOffset.UTC
        // Some calendars name a zone in their own way. The airport's zone is the best guess then.
        "TZID=" in property -> runCatching { ZoneId.of(property.substringAfter("TZID=").substringBefore(';').trim('"')) }.getOrDefault(target)
        else -> target
    }
    return local.toInstant(zone.rules.getValidOffsets(local).single()).atZone(target).toLocalDateTime()
}

private fun routes(text: String) = routePattern.findAll(text).map { it.groupValues.drop(1) }.distinct().toList()
private fun numbers(text: String) = numberPattern.findAll(text).map { it.value.replace(" ", "") }.distinct().toList()

/** [details] is the event description. It only fills in what the title and place do not say. */
internal fun eventRoute(raw: String, details: String = ""): Triple<String, String, String>? {
    val title = raw.uppercase()
    val notes = details.uppercase()
    // Ordinary words can look like airport codes, so in a long text both codes must exist.
    val route = routes(title).ifEmpty {
        knownRoutes(notes)
    }.singleOrNull() ?: return null
    val number = numbers(title).ifEmpty { numbers(notes) }.singleOrNull() ?: return null
    return Triple(number, route[0], route[1])
}

private fun knownRoutes(text: String) = routes(text).filter { pair ->
    pair[0] != pair[1] && pair.all { AviationRegistry.findAirport(it) != null }
}

/** True also for a flight that could not be read, so that the person sees it in the list. */
private fun mentionsFlight(event: List<String>): Boolean = event.any { line ->
    val text = plain(line.substringAfter(':')).uppercase()
    knownRoutes(text).isNotEmpty() ||
        (line.startsWith("SUMMARY", true) && routes(text).isNotEmpty() && numbers(text).isNotEmpty())
}

private fun plain(value: String?) = value.orEmpty().replace("\\n", " ", ignoreCase = true).replace("\\,", ",").replace("\\;", ";")

private fun calendarLeg(lines: List<String>): TrackedFlight? {
    val entries = lines.filter { ':' in it }.map { it.substringBefore(':') to it.substringAfter(':') }
    fun prop(key: String) = entries.singleOrNull { it.first.substringBefore(';').equals(key, true) }
    if (prop("STATUS")?.second == "CANCELLED" || prop("RRULE") != null) return null
    val title = listOf("SUMMARY", "LOCATION").joinToString(" ") { plain(prop(it)?.second) }
    val (number, from, to) = eventRoute(title, plain(prop("DESCRIPTION")?.second)) ?: return null
    val route = listOf(from, to)
    val start = prop("DTSTART") ?: return null
    val end = prop("DTEND")
    fun time(pair: Pair<String, String>, code: String) =
        calendarTime(pair.first, pair.second, requireNotNull(AviationRegistry.findAirport(code)?.timeZoneId))
    val departure = time(start, route[0])
    val timed = 'T' in start.second
    val arrival = if (timed && end != null) time(end, route[1]) else null
    return manualFlight(number, departure.toLocalDate().toString(), route[0], route[1],
        if (timed) departure.toLocalTime().toString() else "",
        arrival?.toLocalDate()?.toString().orEmpty(), arrival?.toLocalTime()?.toString().orEmpty())
}

internal fun parseTrip(text: String): List<ImportLine> {
    require(text.length <= TRIP_LIMIT)
    val raw = text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r','\n').trim()
    val rows = mutableListOf<ImportLine>()
    val seen = mutableSetOf<String>()
    fun add(line: Int, parse: () -> TrackedFlight?) {
        require(rows.size < 200)
        val f = runCatching(parse).getOrNull()
        rows.add(ImportLine(line, f, f != null && !seen.add(f.legKey)))
    }
    if (raw.startsWith("BEGIN:VCALENDAR", true) || raw.startsWith("BEGIN:VEVENT", true)) {
        var start = 0
        var nested = 0
        val event = mutableListOf<String>()
        raw.replace(Regex("\n[ \t]"), "").lineSequence().forEachIndexed { n, line ->
            when {
                line.equals("BEGIN:VEVENT", true) -> {
                    if (start > 0) add(start) { null }
                    start = n + 1
                    nested = 0
                    event.clear()
                }
                line.equals("END:VEVENT", true) && start > 0 -> {
                    // A calendar holds other events too. Only the ones that name a route are shown.
                    if (mentionsFlight(event)) add(start) { calendarLeg(event) }
                    start = 0
                }
                // A reminder inside the event has its own description.
                start > 0 && line.startsWith("BEGIN:", true) -> nested++
                start > 0 && line.startsWith("END:", true) -> nested = maxOf(0, nested - 1)
                start > 0 && nested == 0 -> event.add(line)
            }
        }
        if (start > 0) add(start) { null }
        return rows
    } else {
        val header = raw.substringBefore('\n')
        val delimiter = if (';' in header) ';' else ','
        val keys = requireNotNull(csvFields(header.lowercase(), delimiter))
        require(keys.distinct().size == keys.size && keys.containsAll(TRIP_HEADER.split(',').take(4)))
        raw.lineSequence().drop(1).forEachIndexed { n, line ->
            if (line.isNotBlank()) add(n + 2) {
                val fields = requireNotNull(csvFields(line, delimiter))
                require(fields.size == keys.size)
                val values = keys.zip(fields).toMap()
                fun v(key: String) = values[key].orEmpty()
                manualFlight(v("flight"), v("date"), v("from"), v("to"), v("departure"),
                    v("arrival_date").ifBlank { v("date") }, v("arrival"))
            }
        }
    }
    return rows.also { require(it.isNotEmpty()) }
}

internal fun TrackedFlight.importMatches(other: TrackedFlight): Boolean =
    date == other.date && matchesFlightNumber(other.flightNumber) && sameRoute(other)
