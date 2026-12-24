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
        add(tr("Перелёты · ", "Flights · ") + rows.size + tr("   Направления · ", "   Routes · ") + routes.size)
        add(tr("Аэропорты · ", "Airports · ") + airports.size + tr("   Страны с пересадками · ", "   Countries incl. transfers · ") + countries)
        if (measured > 0) add("≈ " + km + tr(" км по дуге · учтено ", " km great circle · counted ") + measured + tr(" из ", " of ") + rows.size)
        if (timed.isNotEmpty()) add(tr("В пути · ", "Travel time · ") + minutes/60 + tr(" ч ", " h ") + minutes%60 + tr(" мин · учтено ", " min · counted ") + timed.size + tr(" из ", " of ") + rows.size)
        add(tr("Самый активный месяц · ", "Busiest month · ") + busiest.key + " · " + busiest.value)
        if (tails.isNotEmpty()) add(tr("Разных бортов · ", "Different aircraft · ") + tails.size + tr("   Повторных бортов · ", "   Repeat aircraft · ") + tails.count { it.value > 1 })
    }
}
