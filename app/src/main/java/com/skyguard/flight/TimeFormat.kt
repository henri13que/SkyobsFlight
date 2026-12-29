package com.skyguard.flight

import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val ADB_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mmXXX", Locale.US)
private val TIME_REGEX = Regex("""[T ](\d{2}:\d{2})""")
private val DAY_MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM")
private val DAY_MONTH_WEEKDAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EE, d MMM")

internal fun airportTimeDifferenceMinutes(from: ZoneId, to: ZoneId, at: Instant): Int =
    (to.rules.getOffset(at).totalSeconds - from.rules.getOffset(at).totalSeconds) / 60

/** Разбирает время AeroDataBox ("2026-12-05 11:30+03:00", "2026-12-05 08:30Z") и ISO-8601. */
fun parseApiTime(raw: String?): OffsetDateTime? {
    if (raw.isNullOrBlank()) return null
    val s = raw.trim()
    return runCatching { OffsetDateTime.parse(s, ADB_FORMAT) }.getOrNull()
        ?: runCatching { OffsetDateTime.parse(s) }.getOrNull()
        ?: runCatching { OffsetDateTime.parse(s.replace(' ', 'T')) }.getOrNull()
}

/** Offset wins. Unqualified local time requires the airport zone, never the phone zone.
 * Ambiguous/nonexistent DST wall times remain unknown rather than inventing a delay.
 */
internal fun airportInstant(local: String?, utc: String?, zoneId: String?): Instant? {
    fun parse(raw: String?, zone: ZoneId?): Instant? {
        parseApiTime(raw)?.let { return it.toInstant() }
        if (raw.isNullOrBlank() || zone == null) return null
        val wall = runCatching { LocalDateTime.parse(raw.trim().replace(' ', 'T')) }.getOrNull() ?: return null
        val offsets = zone.rules.getValidOffsets(wall)
        return offsets.singleOrNull()?.let(wall::toInstant)
    }
    return parse(utc, ZoneOffset.UTC)
        ?: parse(local, zoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() })
}

internal fun airportDelayMinutes(
    scheduled: Instant?,
    observed: Instant?,
    scheduledLocal: String?,
    observedLocal: String?,
    zoneId: String?,
): Int? {
    elapsedMinutes(scheduled, observed)?.let { return it }
    // Both timestamps refer to the same airport. This fallback needs two local calendar dates.
    if (zoneId != null || scheduled != null || observed != null) return null
    fun local(raw: String?): LocalDateTime? = raw?.let {
        runCatching { LocalDateTime.parse(it.trim().replace(' ', 'T')) }.getOrNull()
    }
    val from = local(scheduledLocal) ?: return null
    val to = local(observedLocal) ?: return null
    return Duration.between(from, to).toMinutes().toInt()
}

internal fun airportDisplayTime(local: String?, instant: Instant?, zoneId: String?): String? {
    if (instant != null && zoneId != null) {
        val formatted = runCatching { instant.atZone(ZoneId.of(zoneId)).toOffsetDateTime().toString() }.getOrNull()
        if (formatted != null) return formatted
    }
    return local?.takeIf { timeOf(it) != null } ?: instant?.toString()
}

internal fun elapsedMinutes(start: Instant?, end: Instant?): Int? =
    if (start == null || end == null) null else Duration.between(start, end).toMinutes().toInt()

/** "HH:mm" из строки API без перевода часового пояса (местное время аэропорта). */
fun timeOf(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    return TIME_REGEX.find(raw)?.groupValues?.get(1)
}

/**
 * AviationStack /flights uses airport wall time even when a timestamp ends in +00:00.
 * Keep nonzero offsets and leave AeroDataBox's dedicated UTC fields outside this conversion.
 */
internal fun aviationStackAirportTime(raw: String?): String? {
    val parsed = parseApiTime(raw) ?: return raw
    return if (parsed.offset == ZoneOffset.UTC) parsed.toLocalDateTime().toString() else raw
}

internal fun airportLocalDate(local: String?, utc: String?, zoneId: String?): String? =
    dateOf(airportDisplayTime(local, airportInstant(local, utc, zoneId), zoneId))

internal fun airportClock(local: String?, utc: String?, zoneId: String?): String? {
    val instant = airportInstant(local, utc, zoneId)
    val time = timeOf(airportDisplayTime(local, instant, zoneId)) ?: return null
    return if (zoneId == null && local.isNullOrBlank() && instant != null) "$time UTC" else time
}

fun dateOf(raw: String?): String? {
    if (raw.isNullOrBlank() || raw.length < 10) return null
    val d = raw.take(10)
    return if (runCatching { LocalDate.parse(d) }.isSuccess) d else null
}

fun minutesBetween(from: String?, to: String?): Int? {
    val a = parseApiTime(from) ?: return null
    val b = parseApiTime(to) ?: return null
    return Duration.between(a, b).toMinutes().toInt()
}

fun humanDate(isoDate: String?, withWeekday: Boolean = false): String? {
    val d = runCatching { LocalDate.parse(isoDate) }.getOrNull() ?: return isoDate
    return d.format((if (withWeekday) DAY_MONTH_WEEKDAY else DAY_MONTH).withLocale(uiTextLocale()))
}

fun formatDelay(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h > 0 && m > 0 -> tr("%1\$s ч %2\$s мин", "%1\$s h %2\$s min").format(java.util.Locale.ROOT, h, m)
        h > 0 -> tr("%1\$s ч", "%1\$s h").format(java.util.Locale.ROOT, h)
        else -> tr("%1\$s мин", "%1\$s min").format(java.util.Locale.ROOT, m)
    }
}

fun formatDuration(seconds: Double?): String? {
    if (seconds == null || seconds <= 0) return null
    return formatDelay((seconds / 60).toInt())
}

fun formatClock(epochMillis: Long?): String? {
    if (epochMillis == null) return null
    return java.time.format.DateTimeFormatter.ofPattern("dd.MM HH:mm 'UTC'", Locale.ROOT)
        .withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli(epochMillis))
}

fun today(): String = LocalDate.now().toString()
