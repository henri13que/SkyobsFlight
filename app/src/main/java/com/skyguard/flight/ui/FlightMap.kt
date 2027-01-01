package com.skyguard.flight.ui

import com.skyguard.flight.localizedAirportCity
import com.skyguard.flight.hasDeparted
import com.skyguard.flight.routeObservation
import com.skyguard.flight.mapAircraft
import com.skyguard.flight.observedSections
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clipToBounds
import com.skyguard.flight.ui.theme.SkyTheme
import com.skyguard.flight.ui.theme.SkyColors
import androidx.compose.ui.graphics.toArgb
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.skyguard.flight.BuildConfig
import com.skyguard.flight.R
import com.skyguard.flight.TrackedFlight
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.io.File

/** true, если у рейса есть хоть одна координата для карты. */
fun TrackedFlight.hasMapData(): Boolean =
    live != null || (departure?.effectiveLat != null && departure?.effectiveLon != null) || (arrival?.effectiveLat != null && arrival?.effectiveLon != null)

/** Честная подпись маркера самолёта: до вылета не называет прилетающий борт номером будущего рейса. */
internal fun mapAircraftTitle(
    flight: TrackedFlight,
    observation: com.skyguard.flight.LiveTelemetry?,
    now: Long,
    inboundLabel: String,
): String {
    if (flight.hasDeparted(now)) return flight.flightNumber
    val cs = observation?.openSky?.callsign?.trim()?.uppercase()?.takeIf { it.isNotBlank() }
    val ownNorm = com.skyguard.flight.FlightIdentity.normalize(flight.flightNumber)
    val csNorm = cs?.let(com.skyguard.flight.FlightIdentity::normalize)
    val reg = flight.aircraftReg?.trim()?.takeIf { it.isNotBlank() }
    val detail = when {
        cs != null && csNorm != ownNorm -> cs
        reg != null -> reg
        else -> null
    }
    return listOfNotNull(inboundLabel.takeIf { it.isNotBlank() }, detail).joinToString(" · ")
        .ifBlank { flight.flightNumber }
}

/**
 * Карта OpenStreetMap (osmdroid): аэропорты вылета/прилёта (с фолбэком на локальный реестр),
 * дуга маршрута и текущая позиция борта с поворотом по курсу.
 */
@Composable
fun FlightMap(flight: TrackedFlight, modifier: Modifier = Modifier, onVisibilityChanged: (Boolean) -> Unit = {}, active: Boolean = true, past: List<List<com.skyguard.flight.PastPoint>> = emptyList()) {
    val context = LocalContext.current
    val mapView = remember { createMapView(context) }
    val viewport = remember(mapView) { MapViewport() }
    val tick = sourceClock()
    val animEnabled = remember(context) {
        runCatching {
            android.provider.Settings.Global.getFloat(
                context.contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) > 0f
        }.getOrDefault(true)
    }

    val visibilityCallback by rememberUpdatedState(onVisibilityChanged)
    DisposableEffect(mapView) {
        mapView.onResume()
        onDispose {
            mapView.onPause()
            mapView.onDetach()
        }
    }
    DisposableEffect(flight.id, active) {
        visibilityCallback(active)
        onDispose { visibilityCallback(false) }
    }
    androidx.compose.runtime.LaunchedEffect(mapView, active, animEnabled) {
        if (!active || !animEnabled) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.delay(90L)
            viewport.animPhase = (viewport.animPhase + 1.4f) % 26f
            viewport.pulsePhase = (viewport.pulsePhase + 0.03f) % 1f
            viewport.animatedDash?.let { line ->
                line.outlinePaint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(14f, 12f), -viewport.animPhase)
            }
            if (viewport.animatedDash != null || viewport.hasLivePulse) mapView.postInvalidate()
        }
    }

    val uriHandler = LocalUriHandler.current
    val sky = SkyTheme.colors
    Column(modifier) {
        // osmdroid рисует за границами своей области, поэтому карту нужно обрезать.
        AndroidView(
            modifier = Modifier.fillMaxWidth().weight(1f).clipToBounds(),
            factory = { mapView },
            update = { map ->
                map.applyTheme(sky.dark)
                render(map, flight, viewport, tick, past, sky, context)
            },
        )
        Text(
            com.skyguard.flight.PlayConfig.current(LocalContext.current).takeIf { it != com.skyguard.flight.MapTiles.DEFAULT }?.attribution
                ?: stringResource(R.string.osm_attribution),
            Modifier.clickable { runCatching { uriHandler.openUri("https://www.openstreetmap.org/copyright") } }.padding(vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall, color = SkyTheme.colors.muted,
        )
    }
}

/** Светлые тайлы OpenStreetMap в тёмной теме: яркость перевёрнута, оттенки воды и зелени сохранены. */
private val nightTiles = android.graphics.ColorMatrixColorFilter(floatArrayOf(
    0.574f, -1.430f, -0.144f, 0f, 255f,
    -0.426f, -0.430f, -0.144f, 0f, 255f,
    -0.426f, -1.430f, 0.856f, 0f, 255f,
    0f, 0f, 0f, 1f, 0f,
))

private fun MapView.applyTheme(dark: Boolean) {
    // Фильтр действует и на сетку загрузки, поэтому её цвета одни для обеих тем.
    val tiles = overlayManager.tilesOverlay
    tiles.setColorFilter(if (dark) nightTiles else null)
    tiles.loadingBackgroundColor = 0xffe4ebf3.toInt()
    tiles.loadingLineColor = 0xffd3deea.toInt()
}

private fun createMapView(context: Context): MapView {
    Configuration.getInstance().apply {
        userAgentValue = "SkyObs/${BuildConfig.VERSION_NAME} (Android; ${context.packageName})"
        osmdroidBasePath = File(context.cacheDir, "osmdroid")
        osmdroidTileCache = File(osmdroidBasePath, "tiles")
    }
    return MapView(context).apply {
        val map = com.skyguard.flight.PlayConfig.current(context)
        setTileSource(if (map == com.skyguard.flight.MapTiles.DEFAULT) TileSourceFactory.MAPNIK else org.osmdroid.tileprovider.tilesource.XYTileSource(
            "map-" + map.url.hashCode().toUInt(), 0, 19, 256, map.ending, arrayOf(map.base), map.attribution))
        setMultiTouchControls(true)
        zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
        isTilesScaledToDpi = true
        minZoomLevel = 2.0
        maxZoomLevel = 16.0
    }
}

private class MapViewport {
    val trail = com.skyguard.flight.SignalTrail()
    var routeKey: List<Any?>? = null
    var animPhase: Float = 0f
    var pulsePhase: Float = 0f
    var animatedDash: Polyline? = null
    var hasLivePulse: Boolean = false
}

private fun render(map: MapView, flight: TrackedFlight, viewport: MapViewport, now: Long, past: List<List<com.skyguard.flight.PastPoint>>, sky: SkyColors, labelContext: android.content.Context) {
    map.overlays.clear()
    viewport.animatedDash = null
    viewport.hasLivePulse = false
    val ctx = map.context

    val dep = flight.departure?.let { e -> if (e.effectiveLat != null && e.effectiveLon != null) GeoPoint(e.effectiveLat!!, e.effectiveLon!!) else null }
    val arr = flight.arrival?.let { e -> if (e.effectiveLat != null && e.effectiveLon != null) GeoPoint(e.effectiveLat!!, e.effectiveLon!!) else null }
    val observation = flight.routeObservation(now)
    val plane = observation?.let { GeoPoint(it.lat, it.lon) }
    val current = flight.mapAircraft(now) != null
    val sections = if (past.isEmpty()) flight.observedSections() else emptyList()
    for (section in sections) map.overlays += Polyline(map).apply {
        setPoints(section.map { GeoPoint(it.lat, it.lon) })
        outlinePaint.color = 0xff0076a9.toInt()
        outlinePaint.strokeWidth = 6f
    }
    if (dep != null && arr != null && plane == null && past.isEmpty() && sections.isEmpty()) {
        val dashLine = Polyline(map).apply {
            isGeodesic = true
            setPoints(listOf(dep, arr))
            outlinePaint.color = 0x99537490.toInt()
            outlinePaint.strokeWidth = 5f
            outlinePaint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(14f, 12f), -viewport.animPhase)
        }
        viewport.animatedDash = dashLine
        map.overlays += dashLine
    }

    val samples = viewport.trail.update(flight, now)
    if (past.isEmpty() && sections.isEmpty() && samples.size > 1) map.overlays += Polyline(map).apply {
        setPoints(samples.map { GeoPoint(it.lat, it.lon) })
        outlinePaint.color = 0xff0076a9.toInt()
        outlinePaint.strokeWidth = 6f
    }

    fun airportMarker(point: GeoPoint, title: String?) = Marker(map).apply {
        position = point
        this.title = title
        icon = ContextCompat.getDrawable(ctx, R.drawable.ic_map_airport)
        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
    }
    fun endpoint(point: GeoPoint, label:String, start:Boolean) {
        val density=ctx.resources.displayMetrics.density
        val color=(if(start)sky.routeFrom else sky.routeTo).toArgb()
        val plate=sky.card.toArgb()
        map.overlays += airportMarker(point,label).apply {
            icon=android.graphics.drawable.GradientDrawable().apply {
                shape=if(start)android.graphics.drawable.GradientDrawable.OVAL else android.graphics.drawable.GradientDrawable.RECTANGLE
                setSize((14*density).toInt(),(14*density).toInt())
                setStroke((2*density).toInt(),plate);setColor(color)
            }
        }
        map.overlays += object:org.osmdroid.views.overlay.Overlay(){
            override fun draw(canvas:android.graphics.Canvas, view:MapView, shadow:Boolean){
                if(shadow||view.width<60*density||view.height<64*density)return
                val pt=view.projection.toPixels(point,null)
                if(pt.x !in 0..view.width||pt.y !in 0..view.height)return
                val paint=android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize=12*density;isFakeBoldText=true }
                val text=android.text.TextUtils.ellipsize(label,paint,view.width*.68f,android.text.TextUtils.TruncateAt.END).toString()
                val width=paint.measureText(text)+16*density
                val x=(pt.x-width/2).coerceIn(0f,view.width-width)
                val y=(pt.y+(if(start)-37 else 11)*density).coerceIn(0f,view.height-25*density)
                paint.color=plate
                canvas.drawRoundRect(x,y,x+width,y+24*density,4*density,4*density,paint)
                paint.color=color
                canvas.drawText(text,x+8*density,y+16*density,paint)
            }
        }
    }
    dep?.let { endpoint(it, labelContext.getString(com.skyguard.flight.R.string.fm_dep_marker, listOfNotNull(labelContext.localizedAirportCity(flight.departure), flight.departure?.iata).joinToString(" ")), true) }
    arr?.let { endpoint(it, labelContext.getString(com.skyguard.flight.R.string.fm_arr_marker, listOfNotNull(labelContext.localizedAirportCity(flight.arrival), flight.arrival?.iata).joinToString(" ")), false) }

    val heading = observation?.headingDeg ?: 0.0
    if (!current && plane != null) map.overlays += airportMarker(plane, labelContext.getString(com.skyguard.flight.R.string.fm_last_pos)).apply {
        icon = android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.OVAL
            setColor(0xffc46a00.toInt())
            setStroke(4, 0xffffffff.toInt())
            setSize(32,32)
        }
    }
    plane?.takeIf { current }?.let { p ->
        viewport.hasLivePulse = true
        val density = ctx.resources.displayMetrics.density
        val pulsePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = 2.2f * density
        }
        map.overlays += object : org.osmdroid.views.overlay.Overlay() {
            override fun draw(canvas: android.graphics.Canvas, view: MapView, shadow: Boolean) {
                if (shadow) return
                val pt = view.projection.toPixels(p, null)
                val radius = (12f + 22f * viewport.pulsePhase) * density
                val alpha = ((1f - viewport.pulsePhase) * 110f).toInt().coerceIn(0, 255)
                pulsePaint.color = android.graphics.Color.argb(alpha, 0, 148, 255)
                canvas.drawCircle(pt.x.toFloat(), pt.y.toFloat(), radius, pulsePaint)
            }
        }
        map.overlays += Marker(map).apply {
            position = p
            title = mapAircraftTitle(flight, observation, now, com.skyguard.flight.tr("Прилетающий борт", "Inbound aircraft"))
            icon = ContextCompat.getDrawable(ctx, R.drawable.ic_map_plane)
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            // osmdroid вращает маркер против часовой стрелки, курс — по часовой
            rotation = -heading.toFloat()
        }
    }

    val historical = past.map { line -> line.map { GeoPoint(it.lat, it.lon) } }
    historical.forEach { line ->
        map.overlays += Polyline(map).apply {
            setPoints(line)
            outlinePaint.color = 0xff7634a7.toInt()
            outlinePaint.strokeWidth = 7f
        }
    }
    val points = listOfNotNull(dep, arr, plane) + historical.flatten()
    val fit: () -> Unit = {
        when {
            points.size == 1 -> {
                map.controller.setZoom(if (plane != null) 7.0 else 9.0)
                map.controller.setCenter(points.first())
            }
            points.size > 1 -> map.zoomToBoundingBox(BoundingBox.fromGeoPoints(points).increaseByScale(1.35f), false, (40 * ctx.resources.displayMetrics.density).toInt())
        }
    }
    val routeKey = listOf(
        flight.id, past.firstOrNull()?.firstOrNull()?.second,
        dep?.latitude, dep?.longitude,
        arr?.latitude, arr?.longitude,
    )
    if (points.isNotEmpty() && viewport.routeKey != routeKey) {
        viewport.routeKey = routeKey
        if (map.isLayoutOccurred) fit() else map.addOnFirstLayoutListener { _, _, _, _, _ ->
            if (viewport.routeKey == routeKey) fit()
        }
    }
    map.invalidate()
}
