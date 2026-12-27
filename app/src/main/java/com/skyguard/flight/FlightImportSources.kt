package com.skyguard.flight

import android.content.ContentResolver
import android.content.ContentUris
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.CalendarContract.Instances
import java.time.Instant
import java.time.ZoneId

import java.time.temporal.ChronoUnit

internal fun eventFlight(title: String, begin: Long, end: Long, details: String = ""): TrackedFlight? {
    val (number, from, to) = eventRoute(title, details) ?: return null
    fun local(at: Long, code: String) = AviationRegistry.findAirport(code)?.timeZoneId?.let { Instant.ofEpochMilli(at).atZone(ZoneId.of(it)) }
    val dep = local(begin, from) ?: return null
    val arr = local(end, to) ?: return null
    if (end <= begin || end - begin > 36 * 3600000L) return null
    return manualFlight(number, dep.toLocalDate().toString(), from, to,
        dep.toLocalTime().withSecond(0).withNano(0).toString(), arr.toLocalDate().toString(),
        arr.toLocalTime().withSecond(0).withNano(0).toString())
}

internal fun ContentResolver.calendarFlights(): List<TrackedFlight> {
    val start = Instant.now()
    val builder = Instances.CONTENT_URI.buildUpon()
    ContentUris.appendId(builder, start.toEpochMilli())
    ContentUris.appendId(builder, start.plus(365, ChronoUnit.DAYS).toEpochMilli())
    val fields = arrayOf(Instances.TITLE, Instances.EVENT_LOCATION, Instances.BEGIN, Instances.END, Instances.DESCRIPTION)
    val result = mutableListOf<TrackedFlight>()
    requireNotNull(query(builder.build(), fields,
        "visible=1 AND allDay=0 AND (eventStatus IS NULL OR eventStatus!=2) AND rrule IS NULL",
        null, "begin ASC")).use { cursor ->
        while (result.size < 200 && cursor.moveToNext()) {
            val text = cursor.getString(0).orEmpty() + " " + cursor.getString(1).orEmpty()
            eventFlight(text, cursor.getLong(2), cursor.getLong(3), cursor.getString(4).orEmpty().take(4000))?.let(result::add)
        }
    }
    return result
}

private val datePattern = Regex("""\b(?:\d{4}-\d{2}-\d{2}|\d{2}\.\d{2}\.\d{4})\b""")
private val timePattern = Regex("""\b(?:[01]\d|2[0-3]):[0-5]\d\b""")

internal fun pdfFlight(line: String): TrackedFlight? {
    val (number, from, to) = eventRoute(line) ?: return null
    val dates = datePattern.findAll(line).map {
        if ('.' in it.value) it.value.split('.').reversed().joinToString("-") else it.value
    }.toList()
    val times = timePattern.findAll(line).map { it.value }.toList()
    if (dates.size !in 1..2 || times.size !in listOf(0, 2)) return null
    return manualFlight(number, dates.first(), from, to, times.firstOrNull().orEmpty(),
        dates.last(), times.lastOrNull().orEmpty())
}

internal fun ContentResolver.pdfFlights(uri: Uri): List<TrackedFlight> = buildList<TrackedFlight> {
    requireNotNull(openFileDescriptor(uri, "r")).use { fd ->
        PdfRenderer(fd).use { pdf ->
            repeat(minOf(24, pdf.pageCount)) { index ->
                pdf.openPage(index).use { page ->
                    val text = if (android.os.Build.VERSION.SDK_INT >= 35) {
                        page.textContents.joinToString("\n") { it.text }.take(100000)
                    } else ""
                    val rows = text.lineSequence().mapNotNull(::pdfFlight).toList()
                    if (rows.isEmpty()) pdfFlight(text.replace('\n',' '))?.let { add(it) }
                    else addAll(rows)
                }
            }
        }
    }
}.take(200)
