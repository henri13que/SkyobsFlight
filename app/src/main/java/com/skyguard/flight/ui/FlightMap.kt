package com.skyguard.flight.ui

import com.skyguard.flight.routeObservation
import com.skyguard.flight.mapAircraft
import androidx.compose.foundation.background
import com.skyguard.flight.observedSections
import com.skyguard.flight.currentPosition
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

    val uriHandler = LocalUriHandler.current
    Box(modifier = modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { mapView },
            update = { map -> render(map, flight, viewport, tick, past) },
        )
        flight.routeObservation(tick)?.takeIf{tick-it.fetchedAt>120000}?.let{
            Text("Последний сигнал · "+((tick-it.fetchedAt)/60000)+" мин назад",
                modifier=Modifier.align(Alignment.TopCenter).background(Color(0xEA0C1B30)).padding(6.dp),
                color=Color.White,style=MaterialTheme.typography.labelSmall)
        }
        TextButton(
            modifier = Modifier.align(Alignment.BottomStart).padding(4.dp),
            onClick = { runCatching { uriHandler.openUri("https://www.openstreetmap.org/copyright") } },
            colors = ButtonDefaults.textButtonColors(
                containerColor = Color.Transparent,
                contentColor = Color.Black.copy(alpha = 0.72f),
            ),
            contentPadding = PaddingValues(0.dp),
        ) {
            Text(stringResource(R.string.osm_attribution), style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp))
        }
    }
}

private fun createMapView(context: Context): MapView {
    Configuration.getInstance().apply {
        userAgentValue = "SkyObs/${BuildConfig.VERSION_NAME} (Android; ${context.packageName})"
        osmdroidBasePath = File(context.cacheDir, "osmdroid")
        osmdroidTileCache = File(osmdroidBasePath, "tiles")
    }
    return MapView(context).apply {
        setTileSource(TileSourceFactory.MAPNIK)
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
}

private fun render(map: MapView, flight: TrackedFlight, viewport: MapViewport, now: Long, past: List<List<com.skyguard.flight.PastPoint>>) {
    map.overlays.clear()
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
        map.overlays += Polyline(map).apply {
            isGeodesic = true
            setPoints(listOf(dep, arr))
            outlinePaint.color = 0x99537490.toInt()
            outlinePaint.strokeWidth = 5f
            outlinePaint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(14f, 12f), 0f)
        }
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
        val color=if(start)0xff64d8ff.toInt() else 0xffffbd55.toInt()
        map.overlays += airportMarker(point,label).apply {
            icon=android.graphics.drawable.GradientDrawable().apply {
                shape=if(start)android.graphics.drawable.GradientDrawable.OVAL else android.graphics.drawable.GradientDrawable.RECTANGLE
                setSize((14*density).toInt(),(14*density).toInt())
                setStroke((2*density).toInt(),0xff071529.toInt());setColor(color)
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
                paint.color=0xf20b172b.toInt()
                canvas.drawRoundRect(x,y,x+width,y+24*density,4*density,4*density,paint)
                paint.color=color
                canvas.drawText(text,x+8*density,y+16*density,paint)
            }
        }
    }
    dep?.let { endpoint(it,"Вылет · "+listOfNotNull(flight.departure?.effectiveCity,flight.departure?.iata).joinToString(" "),true) }
    arr?.let { endpoint(it,"Прилёт · "+listOfNotNull(flight.arrival?.effectiveCity,flight.arrival?.iata).joinToString(" "),false) }

    val heading = observation?.headingDeg ?: 0.0
    if (!current && plane != null) map.overlays += airportMarker(plane, "Последний сигнал").apply {
        icon = android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.OVAL
            setColor(0xffc46a00.toInt())
            setStroke(4, 0xffffffff.toInt())
            setSize(32,32)
        }
    }
    plane?.takeIf { current }?.let { p ->
        map.overlays += Marker(map).apply {
            position = p
            title = flight.flightNumber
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
            points.size > 1 -> map.zoomToBoundingBox(BoundingBox.fromGeoPoints(points).increaseByScale(1.35f), false, 48)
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
