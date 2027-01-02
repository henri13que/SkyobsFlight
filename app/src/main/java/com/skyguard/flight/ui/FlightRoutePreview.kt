package com.skyguard.flight.ui

import com.skyguard.flight.localizedAirportCity
import com.skyguard.flight.sourceName
import com.skyguard.flight.tr
import androidx.compose.ui.res.stringResource
import com.skyguard.flight.R
import com.skyguard.flight.routeProgress
import com.skyguard.flight.trackingLabel
import com.skyguard.flight.trackingGlyph
import com.skyguard.flight.routeObservation
import com.skyguard.flight.currentPosition
import com.skyguard.flight.mapAircraft
import com.skyguard.flight.ui.theme.SkyTheme
import com.skyguard.flight.uiLocale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import com.skyguard.flight.journeyRemaining
import com.skyguard.flight.countdownDuration
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.material3.TextButton
import com.skyguard.flight.JournalAtlas
import com.skyguard.flight.atlasFrame
import com.skyguard.flight.atlasRegions
import com.skyguard.flight.wrapAtlas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FlightLand
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.skyguard.flight.FlightEndpoint
import com.skyguard.flight.TrackedFlight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min

private data class PreviewPoint(val latitude: Float, val longitude: Float)
private data class PreviewOutline(val border: Boolean, val points: List<PreviewPoint>)

@Composable
internal fun FlightRoutePreview(flight: TrackedFlight, modifier: Modifier = Modifier) {
    if (!com.skyguard.flight.moduleOn(com.skyguard.flight.AppModule.MAP)) return
    val departure = flight.departure?.previewPoint()
    val arrival = flight.arrival?.previewPoint()
    val colors = MaterialTheme.colorScheme
    val sky = SkyTheme.colors
    val panel = modifier.fillMaxWidth().height(138.dp).clip(MaterialTheme.shapes.small)
        .background(sky.map)

    val first = departure ?: arrival
    if (first == null) {
        Box(panel, contentAlignment = Alignment.Center) {
            Text(
                stringResource(R.string.ui_map_wait_coordinates),
                modifier = Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        return
    }

    val context = LocalContext.current.applicationContext
    val outlines by produceState(emptyList<PreviewOutline>(), context) {
        value = PreviewAtlas.load(context)
    }
    val second = arrival ?: first
    val span = wrappedLongitude(second.longitude - first.longitude)
    val latitude = (first.latitude + second.latitude) / 2
    val longitude = first.longitude + span / 2
    val longitudeFactor = cos(Math.toRadians(latitude.toDouble())).toFloat().coerceAtLeast(0.28f)

    val previewDescription = stringResource(R.string.ui_route_preview)
    val now = sourceClock()
    val remaining = flight.journeyRemaining(now)
    val position = flight.routeObservation(now)

    val infiniteTransition = androidx.compose.animation.core.rememberInfiniteTransition(label = "routeAnim")
    val animProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = tween(3200, easing = androidx.compose.animation.core.LinearEasing),
            repeatMode = androidx.compose.animation.core.RepeatMode.Restart,
        ),
        label = "animProgress",
    )

    val fromCountry = remember(flight.departure?.iata) {
        flight.departure?.iata?.let { com.skyguard.flight.AviationRegistry.findAirport(it)?.country }
    }
    val toCountry = remember(flight.arrival?.iata) {
        flight.arrival?.iata?.let { com.skyguard.flight.AviationRegistry.findAirport(it)?.country }
    }
    val isIntl = !fromCountry.isNullOrBlank() && !toCountry.isNullOrBlank() && !fromCountry.equals(toCountry, ignoreCase = true)
    val fromCityBase = LocalContext.current.localizedAirportCity(flight.departure) ?: flight.departure?.iata.orEmpty()
    val toCityBase = LocalContext.current.localizedAirportCity(flight.arrival) ?: flight.arrival?.iata.orEmpty()
    val fromFlag = if (isIntl) com.skyguard.flight.isoCountryFlag(fromCountry) else ""
    val toFlag = if (isIntl) com.skyguard.flight.isoCountryFlag(toCountry) else ""
    val fromCity = if (fromFlag.isNotEmpty()) "$fromFlag $fromCityBase" else fromCityBase
    val toCity = if (toFlag.isNotEmpty()) "$toFlag $toCityBase" else toCityBase

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        RouteCity(Icons.Filled.FlightTakeoff, tr("Вылет", "Departure"), fromCity,
            sky.routeFrom, Modifier.weight(1f), iconFirst = true)
        RouteCity(Icons.Filled.FlightLand, tr("Прилёт", "Arrival"), toCity,
            sky.routeTo, Modifier.weight(1f), iconFirst = false)
    }
    val fresh = flight.mapAircraft(now)
    val canvasRouteDescription = "$previewDescription: $fromCity → $toCity"
    Canvas(panel.semantics { contentDescription = canvasRouteDescription }) {
        val width = (size.width - 36.dp.toPx()).coerceAtLeast(1f)
        val height = (size.height - 38.dp.toPx()).coerceAtLeast(1f)
        val extentX=maxOf(abs(span),position?.let{2f*abs(wrappedLongitude(it.lon.toFloat()-longitude))}?:0f)
        val extentY=maxOf(abs(second.latitude-first.latitude),position?.let{2f*abs(it.lat.toFloat()-latitude)}?:0f)
        val scale = min(
            width / (extentX * longitudeFactor).coerceAtLeast(7f),
            height / extentY.coerceAtLeast(4f),
        )
        fun project(point: PreviewPoint): Offset = Offset(
            center.x + wrappedLongitude(point.longitude - longitude) * longitudeFactor * scale,
            center.y + (latitude - point.latitude) * scale,
        )

        clipRect {
            val gridColor = colors.outlineVariant.copy(alpha = 0.20f)
            for (i in 1..3) {
                val x = size.width * i / 4
                drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 0.6.dp.toPx())
            }
            for (i in 1..2) {
                val y = size.height * i / 3
                drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 0.6.dp.toPx())
            }
            val wrapWidth = 360f * longitudeFactor * scale
            // 1. Filled land polygons (closed coastlines) over sea
            outlines.forEach { outline ->
                if (outline.border || outline.points.size < 4) return@forEach
                val a0 = outline.points.first()
                val a1 = outline.points.last()
                val dLon = a0.longitude - a1.longitude
                val dLat = a0.latitude - a1.latitude
                if (dLon * dLon + dLat * dLat >= 4.84f) return@forEach
                val path = Path()
                var previous: Offset? = null
                var jumped = false
                for (point in outline.points) {
                    val next = project(point)
                    val before = previous
                    if (before == null) path.moveTo(next.x, next.y)
                    else if (abs(before.x - next.x) > wrapWidth / 2) { jumped = true; break }
                    else path.lineTo(next.x, next.y)
                    previous = next
                }
                if (!jumped) {
                    path.close()
                    drawPath(path = path, color = sky.mapLand)
                }
            }
            // 2. Political borders and coastline strokes
            outlines.forEach { outline ->
                val path = Path()
                var previous: Offset? = null
                outline.points.forEach { point ->
                    val next = project(point)
                    val before = previous
                    if (before == null || abs(before.x - next.x) > wrapWidth / 2) path.moveTo(next.x, next.y)
                    else path.lineTo(next.x, next.y)
                    previous = next
                }
                drawPath(
                    path = path,
                    color = if (outline.border) sky.mapBorder else sky.mapCoast,
                    style = Stroke(width = if (outline.border) 0.75.dp.toPx() else 1.05.dp.toPx()),
                )
            }

            val from = departure?.let(::project)
            val to = arrival?.let(::project)
            if (from != null && to != null && (from - to).getDistance() > 1.dp.toPx()) {
                val dashPhase = animProgress * 28.dp.toPx()
                drawLine(
                    brush = Brush.linearGradient(listOf(sky.routeFrom, sky.routeTo), from, to),
                    start = from,
                    end = to,
                    strokeWidth = 2.0.dp.toPx(),
                    cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(
                        floatArrayOf(7.dp.toPx(), 5.dp.toPx()),
                        phase = -dashPhase,
                    ),
                )

                val eased = (0.5 - 0.5 * kotlin.math.cos(Math.PI * animProgress)).toFloat()
                val movingX = from.x + (to.x - from.x) * eased
                val movingY = from.y + (to.y - from.y) * eased
                val movingPos = Offset(movingX, movingY)

                val movingColor = lerp(sky.routeFrom, sky.routeTo, eased)
                drawCircle(movingColor.copy(alpha = 0.24f), 8.dp.toPx(), movingPos)
                drawCircle(movingColor.copy(alpha = 0.85f), 3.4.dp.toPx(), movingPos)

                val angle = kotlin.math.atan2((to.y - from.y).toDouble(), (to.x - from.x).toDouble()).toFloat()
                val arrowSize = 8.dp.toPx()
                val arrowPath = Path().apply {
                    moveTo(to.x, to.y)
                    lineTo(
                        to.x - arrowSize * kotlin.math.cos(angle - 0.45f).toFloat(),
                        to.y - arrowSize * kotlin.math.sin(angle - 0.45f).toFloat(),
                    )
                    lineTo(
                        to.x - arrowSize * kotlin.math.cos(angle + 0.45f).toFloat(),
                        to.y - arrowSize * kotlin.math.sin(angle + 0.45f).toFloat(),
                    )
                    close()
                }
                drawPath(arrowPath, color = sky.routeTo)
            }
            position?.let {
                val point = project(PreviewPoint(it.lat.toFloat(), it.lon.toFloat()))
                if (point.x in 0f..size.width && point.y in 0f..size.height) {
                    val isApprox = it.source.contains("район приёмника", ignoreCase = true) ||
                        it.source.contains("receiver area", ignoreCase = true)
                    if (isApprox) {
                        val rPx = (scale * 1.35f).coerceIn(18.dp.toPx(), 42.dp.toPx())
                        drawCircle(sky.mapPoint.copy(alpha = 0.14f), rPx, point)
                        drawCircle(
                            sky.mapPoint.copy(alpha = 0.78f),
                            rPx,
                            point,
                            style = Stroke(
                                width = 1.6.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())),
                            ),
                        )
                    } else {
                        drawCircle(colors.primary.copy(alpha = 0.22f), 11.dp.toPx(), point)
                    }
                    drawCircle(colors.primary, 5.dp.toPx(), point)
                }
            }
            from?.let { drawAirportPin(it, sky.routeFrom, sky.map) }
            to?.takeIf { it != from }?.let { drawAirportPin(it, sky.routeTo, sky.map) }
            fresh?.let {
                val p = project(PreviewPoint(it.lat.toFloat(), it.lon.toFloat()))
                val heading = (it.headingDeg ?: 0.0).toFloat()
                val scale = 0.62.dp.toPx()
                drawContext.canvas.nativeCanvas.apply {
                    save()
                    translate(p.x, p.y)
                    rotate(heading)
                    scale(scale, scale)
                    drawTu204Canvas(this)
                    restore()
                }
            }
        }
    }
    val info = listOfNotNull(
        routeCaption(flight, now),
        flight.distanceKm?.let { stringResource(R.string.text_distance_km, it) },
        remaining?.minutes?.let { stringResource(R.string.until_arrival322, LocalContext.current.countdownDuration(it)) },
        remaining?.km?.let { stringResource(if (remaining.estimated) R.string.approx322 else R.string.to_airport322, it) }
    )
    if (info.isNotEmpty()) Text(info.joinToString("  ·  "), color = colors.primary, style = MaterialTheme.typography.labelLarge)
    }
}

/** Город над схемой: одноцветный значок и название цветом своей точки на карте. */
@Composable
private fun RouteCity(icon: ImageVector, label: String, city: String, color: Color, modifier: Modifier, iconFirst: Boolean) {
    Row(
        modifier.semantics(mergeDescendants = true) { contentDescription = "$label: $city" },
        horizontalArrangement = Arrangement.spacedBy(6.dp, if (iconFirst) Alignment.Start else Alignment.End),
        verticalAlignment = Alignment.Top,
    ) {
        val mark = @Composable { Icon(icon, null, Modifier.padding(top = 2.dp).size(18.dp), tint = SkyTheme.colors.muted) }
        if (iconFirst) mark()
        Text(
            city,
            Modifier.weight(1f, fill = false),
            color = color,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 3,
            softWrap = true,
            textAlign = if (iconFirst) TextAlign.Start else TextAlign.End,
            overflow = TextOverflow.Ellipsis,
        )
        if (!iconFirst) mark()
    }
}

private fun drawTu204Canvas(canvas: android.graphics.Canvas) {
    val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF0C1829.toInt()
        style = android.graphics.Paint.Style.FILL
    }
    val stroke = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        style = android.graphics.Paint.Style.STROKE
        strokeWidth = 4.0f
        strokeJoin = android.graphics.Paint.Join.ROUND
        strokeCap = android.graphics.Paint.Cap.ROUND
    }
    val wings = arrayOf(
        floatArrayOf(1.8f, -6.2f), floatArrayOf(20.2f, 3.6f), floatArrayOf(21.2f, 5.8f), floatArrayOf(19.6f, 6.2f),
        floatArrayOf(10.6f, 2.7f), floatArrayOf(5.2f, 2.5f), floatArrayOf(1.8f, 3.9f), floatArrayOf(-1.8f, 3.9f),
        floatArrayOf(-5.2f, 2.5f), floatArrayOf(-10.6f, 2.7f), floatArrayOf(-19.6f, 6.2f), floatArrayOf(-21.2f, 5.8f),
        floatArrayOf(-20.2f, 3.6f), floatArrayOf(-1.8f, -6.2f),
    )
    val tail = arrayOf(
        floatArrayOf(1.1f, 13.8f), floatArrayOf(8.6f, 19.2f), floatArrayOf(7.9f, 20.8f), floatArrayOf(0.9f, 18.2f),
        floatArrayOf(-0.9f, 18.2f), floatArrayOf(-7.9f, 20.8f), floatArrayOf(-8.6f, 19.2f), floatArrayOf(-1.1f, 13.8f),
    )
    val fuselage = arrayOf(
        floatArrayOf(0f, -23.0f), floatArrayOf(1.3f, -20.8f), floatArrayOf(1.9f, -16.8f), floatArrayOf(1.9f, 10.0f),
        floatArrayOf(1.45f, 16.0f), floatArrayOf(0.55f, 21.2f), floatArrayOf(0f, 22.8f), floatArrayOf(-0.55f, 21.2f),
        floatArrayOf(-1.45f, 16.0f), floatArrayOf(-1.9f, 10.0f), floatArrayOf(-1.9f, -16.8f), floatArrayOf(-1.3f, -20.8f),
    )
    val engines = floatArrayOf(-1f, 1f).map { side ->
        val x = side * 7.8f
        arrayOf(
            floatArrayOf(x - 1.45f, -7.8f), floatArrayOf(x, -8.8f), floatArrayOf(x + 1.45f, -7.8f),
            floatArrayOf(x + 1.5f, -1.6f), floatArrayOf(x - 1.5f, -1.6f),
        )
    }
    val parts = listOf(wings, tail) + engines + listOf(fuselage)
    val paths = parts.map { points ->
        android.graphics.Path().apply {
            points.forEachIndexed { i, pt ->
                if (i == 0) moveTo(pt[0], pt[1]) else lineTo(pt[0], pt[1])
            }
            close()
        }
    }
    // Pass 1: thin outer halo only (keeps crisp gap between fuselage and PS-90A engines)
    paths.forEach { canvas.drawPath(it, stroke) }
    // Pass 2: clean unified white fill on top
    paths.forEach { canvas.drawPath(it, fill) }
    stroke.strokeWidth = 0.9f
    canvas.drawLine(0f, 13.5f, 0f, 21.6f, stroke)
}

internal fun signalAgeLabel(fetchedAt: Long, now: Long): String {
    val mins = ((now - fetchedAt).coerceAtLeast(0L)) / 60_000L
    val unit = tr("мин", "min")
    val age = when {
        mins == 0L -> "<1 $unit"
        mins < 60L -> "$mins $unit"
        else -> "${mins / 60L} " + tr("ч", "h") +
            if (mins % 60L == 0L) "" else " ${mins % 60L} $unit"
    }
    return tr("%s назад", "%s ago").format(age)
}

internal fun routeCaption(flight: TrackedFlight, now: Long): String? {
    val progress = flight.routeProgress(now)
    val point = flight.routeObservation(now)
    val isApprox = point?.source?.contains("район приёмника", ignoreCase = true) == true
    val trackTag = flight.trackingLabel(now)?.let { lbl ->
        listOfNotNull(flight.trackingGlyph(now), lbl).joinToString(" ")
    }
    return listOfNotNull(
        when {
            point == null -> tr("Схема · не трек", "Route map · not live track")
            isApprox -> tr("Район приёмника (без GPS)", "Receiver area (no GPS)")
            flight.skyAttempt != null -> trackTag
            flight.currentPosition(now) == null -> tr("Местоположение получено", "Location updated")
            else -> tr("Позиция", "Position")
        },
        if (point == null) trackTag else null,
        progress?.takeIf { point == null }?.let { tr("По времени", "By time") + " ≈${(it * 100).toInt()}%" },
        if (point != null) listOfNotNull(sourceName(point.source), signalAgeLabel(point.fetchedAt, now)).joinToString(" · ")
        else flight.skyAttempt?.aircraftOnly?.takeIf { now - it.fetchedAt in 0..3_600_000L }?.let {
            tr("Борт найден · рейс не подтверждён", "Aircraft found · flight not confirmed")
        }
    ).joinToString(" · ").ifEmpty { null }
}

private fun FlightEndpoint.previewPoint(): PreviewPoint? {
    val latitude = effectiveLat?.takeIf { it.isFinite() && it in -90.0..90.0 } ?: return null
    val longitude = effectiveLon?.takeIf { it.isFinite() && it in -180.0..180.0 } ?: return null
    return PreviewPoint(latitude.toFloat(), longitude.toFloat())
}

private fun wrappedLongitude(value: Float): Float = ((value + 540f) % 360f) - 180f

private fun DrawScope.drawAirportPin(point: Offset, color: Color, centerColor: Color) {
    val radius = 5.dp.toPx()
    val head = Offset(point.x, point.y - radius * 1.3f)
    val tail = Path().apply {
        moveTo(head.x - radius * 0.8f, head.y + radius * 0.3f)
        lineTo(point.x, point.y + radius * 0.3f)
        lineTo(head.x + radius * 0.8f, head.y + radius * 0.3f)
        close()
    }
    drawPath(tail, color)
    drawCircle(color, radius = radius, center = head)
    drawCircle(centerColor, radius = radius * 0.35f, center = head)
}

private object PreviewAtlas {
    private val mutex = Mutex()
    private var outlines: List<PreviewOutline>? = null

    suspend fun load(context: Context): List<PreviewOutline> = withContext(Dispatchers.IO) {
        mutex.withLock {
            outlines ?: runCatching {
                context.assets.open("route-preview-borders.txt").bufferedReader().useLines { lines ->
                    lines.filter { it.startsWith("C ") || it.startsWith("B ") }.mapNotNull { line ->
                        val points = line.substring(2).split(' ').mapNotNull { pair ->
                            val longitude = pair.substringBefore(',').toIntOrNull() ?: return@mapNotNull null
                            val latitude = pair.substringAfter(',', "").toIntOrNull() ?: return@mapNotNull null
                            PreviewPoint(latitude / 10f, longitude / 10f)
                        }
                        if (points.size < 2) null else PreviewOutline(line.startsWith("B "), points)
                    }.toList()
                }
            }.getOrDefault(emptyList()).also { outlines = it }
        }
    }
}

@Composable
internal fun VisitedAirports(atlas: JournalAtlas, select:(String)->Unit) {
    val context = LocalContext.current
    val outlines by produceState(emptyList<PreviewOutline>(), context) {
        value = PreviewAtlas.load(context)
    }
    val frame = remember(atlas) { atlasFrame(atlas.airports, atlas.region != null) }
    val sky = SkyTheme.colors
    var zoom by remember(atlas) { mutableFloatStateOf(1f) }
    var offset by remember(atlas) { mutableStateOf(Offset.Zero) }
    val description = stringResource(
        R.string.rp_atlas_desc,
        atlasRegions[atlas.region] ?: stringResource(R.string.rp_world),
        atlas.airports.size,
        atlas.routes.size,
    )
    Box {
        Canvas(Modifier.fillMaxWidth().aspectRatio(if (atlas.region == null) 2f else 1.5f)
            .clip(MaterialTheme.shapes.small).background(sky.map)
            .pointerInput(atlas,zoom,offset) {
                detectTapGestures { p ->
                    val m=6.dp.toPx()
                    fun distance(a:com.skyguard.flight.AirportEntry):Float{
                        val pos=offset+Offset(m+(size.width-2*m)*frame.x(a.lon).toFloat(),m+(size.height-2*m)*frame.y(a.lat).toFloat())*zoom
                        return (pos-p).getDistance()
                    }
                    atlas.airports.minByOrNull(::distance)?.takeIf{ distance(it)<22.dp.toPx() }?.let { select(it.iata) }
                }
            }
            .pointerInput(atlas) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.any { it.isConsumed }) break
                        // A single finger scrolls the page until the map has been zoomed.
                        if (zoom > 1f || event.changes.count { it.pressed } >= 2) {
                            val center = event.calculateCentroid(useCurrent = false)
                            if (center == Offset.Unspecified) break
                            val next = (zoom * event.calculateZoom()).coerceIn(1f, 10f)
                            val shifted = center - (center - offset) * (next / zoom) + event.calculatePan()
                            offset = Offset(shifted.x.coerceIn(size.width * (1-next), 0f),
                                shifted.y.coerceIn(size.height * (1-next), 0f))
                            zoom = next
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }.semantics { contentDescription = description }) {
            val margin = 6.dp.toPx()
            val width = size.width - 2 * margin
            val height = size.height - 2 * margin
            fun point(x: Double, y: Double) = offset + Offset(
                margin + width * x.toFloat(), margin + height * y.toFloat()) * zoom
            outlines.forEach { line ->
                if (line.border || line.points.size < 4) return@forEach
                val a0 = line.points.first()
                val a1 = line.points.last()
                val dLon = a0.longitude - a1.longitude
                val dLat = a0.latitude - a1.latitude
                if (dLon * dLon + dLat * dLat >= 4.84f) return@forEach
                val path = Path()
                var last = 0.0
                var jumped = false
                for (i in line.points.indices) {
                    val pt = line.points[i]
                    val x = frame.x(pt.longitude.toDouble())
                    val p = point(x, frame.y(pt.latitude.toDouble()))
                    if (i == 0) path.moveTo(p.x, p.y)
                    else if (abs(x - last) * frame.width > 180) { jumped = true; break }
                    else path.lineTo(p.x, p.y)
                    last = x
                }
                if (!jumped) {
                    path.close()
                    drawPath(path, sky.mapLand)
                }
            }
            outlines.forEach { line ->
                val path = Path()
                var last = 0.0
                line.points.forEachIndexed { i, pt ->
                    val x = frame.x(pt.longitude.toDouble())
                    val p = point(x, frame.y(pt.latitude.toDouble()))
                    if (i == 0 || abs(x - last) * frame.width > 180) path.moveTo(p.x, p.y)
                    else path.lineTo(p.x, p.y)
                    last = x
                }
                drawPath(path, if (line.border) sky.mapBorder else sky.mapCoast,
                    style = Stroke(width = if (line.border) 0.7.dp.toPx() else 0.9.dp.toPx()))
            }
            atlas.routes.forEach { (a,b) ->
                val x = frame.x(a.lon)
                val delta = wrapAtlas(b.lon - a.lon) / frame.width
                for (i in -1..1) {
                    val start = x + i * 360.0 / frame.width
                    drawLine(sky.mapRoute, point(start,frame.y(a.lat)),
                        point(start + delta, frame.y(b.lat)), 1.dp.toPx())
                }
            }
            val radius = if (atlas.airports.size > 50 && zoom < 2) 2.25.dp.toPx() else 3.1.dp.toPx()
            atlas.airports.forEach {
                val p = point(frame.x(it.lon),frame.y(it.lat))
                drawCircle(sky.map, radius + 1.dp.toPx(), p)
                drawCircle(sky.mapPoint, radius, p)
            }
        }
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
        TextButton(enabled=zoom>1f,onClick={ zoom=(zoom/1.5f).coerceAtLeast(1f);offset=Offset.Zero }, shape = MaterialTheme.shapes.small){Text("−")}
        TextButton(onClick = { zoom = 1f; offset = Offset.Zero }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.rp_zoom_reset, (zoom * 100).toInt())) }
        TextButton(enabled=zoom<5f,onClick={zoom=(zoom*1.5f).coerceAtMost(5f)}, shape = MaterialTheme.shapes.small){Text("+")}
    }
}
