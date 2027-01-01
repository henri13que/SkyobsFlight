package com.skyguard.flight.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.material3.TextButton
import com.skyguard.flight.AirportEntry
import java.time.LocalTime
import java.time.ZoneId
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skyguard.flight.AirportWeatherSummary
import com.skyguard.flight.FlightEndpoint
import com.skyguard.flight.R
import com.skyguard.flight.TrackedFlight
import com.skyguard.flight.WuWeatherUtils
import com.skyguard.flight.airportKey
import com.skyguard.flight.arrivalLine
import com.skyguard.flight.departureClock
import com.skyguard.flight.hasLandedAtDestination
import com.skyguard.flight.localizedAirportCity
import com.skyguard.flight.tr
import com.skyguard.flight.ui.theme.SkyTheme

internal data class OutlookPoint(
    val hour: String,
    val tempC: Int,
    val precipPct: Int,
    val windMs: Int?,
    val isArrival: Boolean,
    val rawLine: String,
)

private val HOUR_RE = Regex("\\b(\\d{2}:\\d{2})\\b")
private val TEMP_RE = Regex("([+-]?\\d+)\\s*°C")
private val PRECIP_RE = Regex("(\\d+)\\s*%")
private val WIND_RE = Regex("(\\d+)\\s*(?:\\u043c/\\u0441|m/s)")

internal fun parseOutlookPoints(lines: List<String>): List<OutlookPoint> = lines.mapNotNull { raw ->
    val line = arrivalLine(raw)
    val hour = HOUR_RE.find(line)?.groupValues?.getOrNull(1) ?: return@mapNotNull null
    val temp = TEMP_RE.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null
    val precip = PRECIP_RE.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 100) ?: 0
    val wind = WIND_RE.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull()
    val isArr = raw.startsWith("\u041a \u043f\u0440\u0438\u043b\u0451\u0442\u0443") || raw.startsWith("On arrival")
    OutlookPoint(hour, temp, precip, wind, isArr, line)
}

/**
 * User-friendly flight weather card inspired by DailyForecast:
 * Arrival/Departure toggle, hero temperature + condition + wind,
 * hourly strip with smooth temperature curve & precipitation bars,
 * and collapsible METAR / source attribution.
 */
@Composable
internal fun FlightWeatherCard(
    flight: TrackedFlight,
    now: Long,
    onOpenAirport: ((AirportEntry) -> Unit)? = null,
) {
    val context = LocalContext.current
    val hasArr = flight.arrWeather != null || !flight.arrivalOutlook.isNullOrEmpty()
    val hasDep = flight.depWeather != null
    var showArrival by rememberSaveable(flight.id) { mutableStateOf(hasArr || !hasDep) }
    var showSources by rememberSaveable(flight.id) { mutableStateOf(false) }

    val activePoint: FlightEndpoint? = if (showArrival) flight.arrival else flight.departure
    val activeReport: AirportWeatherSummary? = if (showArrival) flight.arrWeather else flight.depWeather
    val code = activePoint.airportKey().orEmpty()
    val city = remember(activePoint) {
        context.localizedAirportCity(activePoint)?.takeIf(String::isNotBlank)
    }
    val outlookValid = showArrival &&
        flight.outlookEta == flight.arrival?.expectedInstant?.toEpochMilli() &&
        flight.arrWeather?.forecastReading?.isExpired(now) == false &&
        !flight.hasLandedAtDestination(now)
    val points = remember(flight.arrivalOutlook, outlookValid) {
        if (outlookValid) parseOutlookPoints(flight.arrivalOutlook.orEmpty()) else emptyList()
    }
    val arrivalPoint = points.firstOrNull { it.isArrival }

    SectionCard {
        // Header: City · IATA + Arrival/Departure pill toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = listOfNotNull(city, code.takeIf(String::isNotBlank)).joinToString(" · ").ifBlank {
                        if (showArrival) tr("Прилёт", "Arrival") else tr("Вылет", "Departure")
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = SkyTheme.colors.heading,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                activePoint?.departureClock()?.let { clock ->
                    Text(
                        text = if (showArrival) tr("Прилёт · ", "Arrival · ") + clock else tr("Вылет · ", "Departure · ") + clock,
                        style = MaterialTheme.typography.labelSmall,
                        color = SkyTheme.colors.muted,
                    )
                }
            }
            if (hasArr && hasDep) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                ) {
                    Row(Modifier.padding(2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        WeatherTabPill(tr("Прилёт", "Arrival"), showArrival) { showArrival = true }
                        WeatherTabPill(tr("Вылет", "Departure"), !showArrival) { showArrival = false }
                    }
                }
            }
        }

        // Hero temperature + condition + weather glyph
        if (activeReport != null) {
            val tempText = activeReport.tempC?.let { "${if (it > 0) "+$it" else "$it"}°" } ?: "—"
            val desc = listOfNotNull(
                WuWeatherUtils.localizeWeatherText(activeReport.weatherDescription),
                WuWeatherUtils.localizeWeatherText(activeReport.phenomenaRu),
            ).distinct().joinToString(" · ")
            val meta = listOfNotNull(
                activeReport.windMs?.let { stringResource(R.string.wind321, it) },
                activeReport.visibilityMeters?.takeIf { it < 10_000 }?.let { stringResource(R.string.vis321, it) },
            ).joinToString(" · ")

            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = tempText,
                    fontSize = 36.sp,
                    fontWeight = FontWeight.Bold,
                    color = SkyTheme.colors.heading,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (desc.isNotBlank()) {
                        Text(desc, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = SkyTheme.colors.heading)
                    }
                    if (meta.isNotBlank()) {
                        Text(meta, style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.muted)
                    }
                }
                activeReport.weatherGlyph?.takeIf(String::isNotBlank)?.let { glyph ->
                    Text(glyph, fontSize = 30.sp)
                }
            }
        }

        // Highlighted arrival forecast banner
        if (arrivalPoint != null) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = arrivalPoint.rawLine,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = SkyTheme.colors.heading,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }

        // Hourly strip + DailyForecast-style smooth temperature curve & precipitation bars
        if (points.size >= 2) {
            HourlyOutlookStrip(points)
            OutlookCurveChart(points)
        }

        // Unified airport daylight timeline (arrival/departure with flight time marker)
        val activeAirport = walletAirport(code)
        if (activeAirport != null) {
            val eventZone = (activePoint?.effectiveTimeZoneId ?: activeAirport.timeZoneId)?.let { runCatching { ZoneId.of(it) }.getOrNull() }
            val eventLocalTime: LocalTime? = activePoint?.expectedInstant?.let { inst ->
                eventZone?.let { inst.atZone(it).toLocalTime() }
            }
            val eventClock = eventLocalTime?.toString()?.take(5)
            DaylightTimelineBar(
                iata = activeAirport.iata,
                timeZoneId = activePoint?.effectiveTimeZoneId ?: activeAirport.timeZoneId,
                latitude = activeAirport.lat,
                longitude = activeAirport.lon,
                highlightTime = eventLocalTime,
                highlightLabel = eventClock,
            )
            if (onOpenAirport != null) {
                TextButton(
                    onClick = { onOpenAirport(activeAirport) },
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text(tr("Подробнее · %1\$s ›", "Full weather · %1\$s ›").format(java.util.Locale.ROOT, activeAirport.iata))
                }
            }
        }

        // Collapsible technical METAR & source attribution
        MetroFold(
            title = tr("Источники и METAR", "Sources & METAR"),
            open = showSources,
        ) { showSources = !showSources }
        if (showSources) {
            listOf(flight.departure to flight.depWeather, flight.arrival to flight.arrWeather).forEachIndexed { index, (point, report) ->
                FlightWeatherSources(point, report, now, if (index == 0) R.string.source_weather_departure else R.string.source_weather_arrival)
            }
        }
    }
}

@Composable
private fun WeatherTabPill(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(MaterialTheme.shapes.extraSmall)
            .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface.copy(alpha = 0f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else SkyTheme.colors.muted,
        )
    }
}

internal fun buildArrivalHourlyPoints(
    hourly: com.skyguard.flight.OpenMeteoHourly?,
    targetDate: String?,
    arrivalHour: Int?,
): List<OutlookPoint> {
    val times = hourly?.time.orEmpty()
    if (times.isEmpty()) return emptyList()
    val temps = hourly?.temperature.orEmpty()
    val precips = hourly?.precipitationProbability.orEmpty()
    val winds = hourly?.windSpeed.orEmpty()
    data class Row(val idx: Int, val date: String, val hour: Int, val clock: String)
    val rows = times.mapIndexedNotNull { idx, iso ->
        val tIdx = iso.indexOf('T')
        if (tIdx < 10 || iso.length < tIdx + 6) return@mapIndexedNotNull null
        val d = iso.substring(0, 10)
        val clk = iso.substring(tIdx + 1, tIdx + 6)
        val h = clk.substring(0, 2).toIntOrNull() ?: return@mapIndexedNotNull null
        Row(idx, d, h, clk)
    }
    if (rows.isEmpty()) return emptyList()
    val dayRows = targetDate?.let { d -> rows.filter { it.date == d } }.orEmpty().ifEmpty { rows.take(24) }
    val selected = if (arrivalHour != null) {
        val center = dayRows.minByOrNull { kotlin.math.abs(it.hour - arrivalHour) }
        val cPos = dayRows.indexOf(center).coerceAtLeast(0)
        val start = (cPos - 2).coerceIn(0, (dayRows.size - 5).coerceAtLeast(0))
        dayRows.subList(start, (start + 5).coerceAtMost(dayRows.size))
    } else {
        val step = (dayRows.size / 5).coerceAtLeast(1)
        dayRows.filterIndexed { i, _ -> i % step == 0 }.take(5)
    }
    return selected.mapNotNull { r ->
        val temp = temps.getOrNull(r.idx)?.takeIf(Double::isFinite)?.let { kotlin.math.round(it).toInt() } ?: return@mapNotNull null
        val precip = precips.getOrNull(r.idx)?.takeIf(Double::isFinite)?.let { kotlin.math.round(it).toInt().coerceIn(0, 100) } ?: 0
        val wind = winds.getOrNull(r.idx)?.takeIf(Double::isFinite)?.let { kotlin.math.round(it).toInt() }
        val isArr = arrivalHour != null && kotlin.math.abs(r.hour - arrivalHour) == selected.minOf { kotlin.math.abs(it.hour - arrivalHour) }
        OutlookPoint(r.clock, temp, precip, wind, isArr, "${r.clock} ${if (temp > 0) "+$temp" else "$temp"}°C")
    }
}

@Composable
internal fun HourlyOutlookStrip(points: List<OutlookPoint>) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        points.forEach { pt ->
            val bg = if (pt.isArrival) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
            }
            Column(
                modifier = Modifier
                    .width(66.dp)
                    .clip(MaterialTheme.shapes.extraSmall)
                    .background(bg)
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = if (pt.isArrival) "★ ${pt.hour}" else pt.hour,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (pt.isArrival) MaterialTheme.colorScheme.primary else SkyTheme.colors.muted,
                    fontWeight = if (pt.isArrival) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1,
                )
                Text(
                    text = "${if (pt.tempC > 0) "+${pt.tempC}" else "${pt.tempC}"}°",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = SkyTheme.colors.heading,
                )
                Text(
                    text = "${pt.precipPct}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = SkyTheme.colors.accent,
                )
                pt.windMs?.let { w ->
                    Text(
                        text = "$w " + tr("м/с", "m/s"),
                        style = MaterialTheme.typography.labelSmall,
                        color = SkyTheme.colors.muted,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
internal fun OutlookCurveChart(points: List<OutlookPoint>) {
    val lineColor = SkyTheme.colors.warn
    val barColor = SkyTheme.colors.accent.copy(alpha = 0.45f)
    val arrivalDot = MaterialTheme.colorScheme.primary
    val baseLine = SkyTheme.colors.muted.copy(alpha = 0.25f)
    val warmArgb = lineColor.toArgb()
    val coolArgb = arrivalDot.toArgb()

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(82.dp)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        val w = size.width
        val h = size.height
        val padTop = 16.dp.toPx()
        val padBot = 16.dp.toPx()
        val plotH = (h - padTop - padBot).coerceAtLeast(18f)
        val minT = points.minOf { it.tempC }.toFloat()
        val maxT = points.maxOf { it.tempC }.toFloat()
        val span = (maxT - minT).coerceAtLeast(2f)
        val step = if (points.size > 1) w / (points.size - 1) else w

        // Baseline
        drawLine(baseLine, Offset(0f, h - padBot), Offset(w, h - padBot), strokeWidth = 1.5f)

        // Precipitation bars underneath
        val barW = (step * 0.28f).coerceIn(6f, 18f)
        points.forEachIndexed { idx, pt ->
            if (pt.precipPct > 0) {
                val cx = idx * step
                val bh = (pt.precipPct / 100f) * (plotH * 0.65f)
                drawRoundRect(
                    color = barColor,
                    topLeft = Offset((cx - barW / 2f).coerceIn(0f, w - barW), h - padBot - bh),
                    size = Size(barW, bh),
                    cornerRadius = CornerRadius(4f, 4f),
                )
            }
        }

        // Smooth cubic Bezier temperature curve
        val coords = points.mapIndexed { idx, pt ->
            val x = idx * step
            val norm = (pt.tempC - minT) / span
            val y = padTop + (1f - norm) * plotH
            Offset(x, y)
        }
        val path = Path().apply {
            moveTo(coords.first().x, coords.first().y)
            for (i in 0 until coords.lastIndex) {
                val p0 = coords[i]
                val p1 = coords[i + 1]
                val midX = (p0.x + p1.x) / 2f
                cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
            }
        }
        drawPath(path, color = lineColor, style = Stroke(width = 4.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))

        // Dots on each point (highlight arrival point)
        coords.forEachIndexed { idx, pt ->
            val isArr = points[idx].isArrival
            drawCircle(
                color = if (isArr) arrivalDot else lineColor,
                radius = if (isArr) 7.5f else 5f,
                center = pt,
            )
        }

        // Label high & low extremes directly on the curve
        val extPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 10.5.sp.toPx()
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
            textAlign = android.graphics.Paint.Align.CENTER
        }
        val maxIdx = points.indices.maxByOrNull { points[it].tempC }
        val minIdx = points.indices.minByOrNull { points[it].tempC }
        if (maxIdx != null) {
            val t = points[maxIdx].tempC
            extPaint.color = warmArgb
            drawContext.canvas.nativeCanvas.drawText(
                "${if (t > 0) "+$t" else "$t"}°",
                coords[maxIdx].x.coerceIn(16f, w - 16f),
                (coords[maxIdx].y - 6.dp.toPx()).coerceAtLeast(10.sp.toPx()),
                extPaint,
            )
        }
        if (minIdx != null && minIdx != maxIdx) {
            val t = points[minIdx].tempC
            extPaint.color = coolArgb
            drawContext.canvas.nativeCanvas.drawText(
                "${if (t > 0) "+$t" else "$t"}°",
                coords[minIdx].x.coerceIn(16f, w - 16f),
                (coords[minIdx].y + 13.dp.toPx()).coerceAtMost(h - 2.dp.toPx()),
                extPaint,
            )
        }
    }
}
