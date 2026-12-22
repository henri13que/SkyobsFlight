package com.skyguard.flight

import java.time.*

internal fun journalFuture(day: LocalDate, clock: String?, zone: String?, today: LocalDate,
                           now: Instant = Instant.now()): Boolean {
    if (today != now.atZone(ZoneId.systemDefault()).toLocalDate()) return day > today
    val id = runCatching { ZoneId.of(zone ?: return day > today) }.getOrNull() ?: return day > today
    if (clock == null) return day > now.atZone(id).toLocalDate()
    return day.atTime(LocalTime.parse(clock)).atZone(id).toInstant() > now
}

internal fun registrationKey(raw: String?): String? = raw?.uppercase()?.trim()?.replace("-", "")?.replace(" ", "")
    ?.takeIf { it.matches(Regex("[A-Z0-9]{3,10}")) && it.any(Char::isLetter) &&
        it !in setOf("UNKNOWN","NONE","NULL","TBD","UNK","NIL") }

internal fun profileLines(rows: List<JournalLeg>, km: Long, measured: Int, countries: Int): List<String> {
    if (rows.isEmpty()) return emptyList()
    val months = rows.groupingBy { it.day.take(7) }.eachCount().toSortedMap()
    val busiest = months.maxBy { it.value }
    val tails = rows.mapNotNull { registrationKey(it.registration) }.groupingBy { it }.eachCount()
    val timed = rows.mapNotNull { it.minutes?.takeIf { m -> m > 0 } }
    val minutes = timed.sumOf { it.toLong() }
    val routes = rows.map { it.from to it.to }.distinct()
    val airports = rows.flatMap { listOf(it.from,it.to) }.distinct()
    return buildList {
        add("SkyObs · " + months.firstKey() + " — " + months.lastKey())
        add("Перелёты · " + rows.size + "   Направления · " + routes.size)
        add("Аэропорты · " + airports.size + "   Страны с пересадками · " + countries)
        if (measured > 0) add("≈ " + km + " км по дуге · учтено " + measured + " из " + rows.size)
        if (timed.isNotEmpty()) add("В пути · " + minutes/60 + " ч " + minutes%60 + " мин · учтено " + timed.size + " из " + rows.size)
        add("Самый активный месяц · " + busiest.key + " · " + busiest.value)
        if (tails.isNotEmpty()) add("Разных бортов · " + tails.size + "   Повторных бортов · " + tails.count { it.value > 1 })
    }
}
