package com.skyguard.flight.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.skyguard.flight.*
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.math.abs

@Composable
internal fun TravelNotes(f: TrackedFlight, now: Long, weather: Boolean) {
    val start=f.departure ?: return
    val end=f.arrival ?: return
    val eta=end.expectedInstant ?: return
    val dep=start.bestInstant ?: return
    if (eta.toEpochMilli()<=now || f.status==FlightStatus.CANCELED) return
    val ctx=LocalContext.current
    val city=ctx.localizedAirportCity(end) ?: end.iata.orEmpty()
    val zone=runCatching { ZoneId.of(end.effectiveTimeZoneId) }.getOrNull() ?: return
    val clock=DateTimeFormatter.ofPattern("HH:mm",ctx.uiLocale()).withZone(zone)
    val label=city+" · "+clock.format(eta)
    val lines=mutableListOf<String>()
    val shift=shiftMinutes(eta,start.effectiveTimeZoneId,end.effectiveTimeZoneId)
    if(shift!=null){
        val sign=if(shift>0) "+" else "−"
        lines+=tr("Разница во времени к прилёту", "Time difference at arrival")+" · "+label+" · "+sign+(abs(shift)/60)+":"+(abs(shift)%60).toString().padStart(2,'0')
    }
    val w=f.arrWeather
    if(weather && w!=null && w.iata==end.iata){
        if(Feed.FORECAST.enabled && f.outlookEta==eta.toEpochMilli() && w.forecastReading?.receivedAt?.let { now-it in 0..3600000L }==true){
            val point=parseOutlookPoints(f.arrivalOutlook.orEmpty()).firstOrNull { it.isArrival }
            if(point!=null){
                val origin=f.depWeather?.takeIf { it.iata==start.iata && (it.forecastReading?.receivedAt ?: it.metarReading?.receivedAt)?.let { t -> now-t in 0..3600000L }==true }?.tempC
                val advice=when {
                    point.precipPct>=50 && point.tempC>1 -> tr("Возьмите дождевик", "Bring a raincoat")
                    point.tempC<=5 || origin!=null && point.tempC<=origin-8 -> tr("Возьмите тёплую одежду", "Pack a warm layer")
                    (point.windMs ?: 0)>=10 -> tr("Возьмите ветровку", "Bring a windbreaker")
                    origin!=null && point.tempC>=origin+8 -> tr("Выберите одежду полегче", "Dress for warmer weather")
                    else -> null
                }
                if(advice!=null)lines+=tr("Прогноз к прилёту", "Arrival forecast")+" · "+label+" · "+point.tempC+" °C · "+advice
            }
        }
        val observed=runCatching { Instant.parse(w.reportedAt) }.getOrNull()
        if(Feed.METAR.enabled && observed!=null && now-observed.toEpochMilli() in 0..3600000L && eta.toEpochMilli()-now<=7200000L){
            val values=listOfNotNull(w.visibilityMeters?.let { tr("Видимость (м)", "Visibility (m)")+" "+it },w.gustMs?.let { tr("Порывы (м/с)", "Gusts (m/s)")+" "+it },
                when { w.precipitation=="SN" -> tr("Снег", "Snow");w.precipitation=="RA" -> tr("Дождь", "Rain");else -> null })
            if(values.isNotEmpty())lines+="METAR · "+city+" · "+clock.format(observed)+" · "+values.joinToString(" · ")
        }
    }
    val sun=remember(start,end) {
        windowEvent(dep.toEpochMilli(),eta.toEpochMilli(),start.effectiveLat ?: return@remember null,start.effectiveLon ?: return@remember null,
            end.effectiveLat ?: return@remember null,end.effectiveLon ?: return@remember null)
    }
    if(sun!=null&&sun.at>=now){
        lines+=listOfNotNull(tr("Расчётный маршрут", "Estimated route"),if(sun.rising) tr("Восход", "Sunrise") else tr("Закат", "Sunset"),city+" ≈ "+clock.format(Instant.ofEpochMilli(sun.at)),
            sun.right?.let { if(it) tr("Справа", "Right side") else tr("Слева", "Left side") }).joinToString(" · ")
    }
    val point=f.routeObservation(now)
    if(weather && Feed.AURORA.enabled && point!=null && point.onGround==false &&
        now-point.fetchedAt in 0..120000L && northernNight(now,point.lat,point.lon)) {
        val chance by produceState<Int?>(null,point.fetchedAt) { value=auroraAt(point.lat,point.lon) }
        if(chance!=null) lines+=tr("Возможно северное сияние", "Possible aurora")+" · NOAA OVATION"
    }
    if(lines.isNotEmpty()) Card(shape=MaterialTheme.shapes.small) {
        Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            lines.forEach { Text(it) }
        }
    }
}

@Composable
internal fun TelemetryPanel(f: TrackedFlight, flights: List<TrackedFlight>, now: Long) {
    val hex=f.effectiveModeS
    val points=remember(f.skyPath,hex) { combineSamples(null,f.skyPath,hex).orEmpty() }
    val paths=remember(f.skyPath,hex){ f.observedSections() }
    val fmt=java.text.NumberFormat.getIntegerInstance(LocalContext.current.uiLocale())
    val last=points.lastOrNull()
    if (last!=null) {
        val color=MaterialTheme.colorScheme.primary
        for (alt in listOf(true,false)) {
            fun value(p:SkySample) = if(alt) p.altitudeM?.takeIf { it in -500..20000 } else p.speedKmh?.takeIf { it in 0..1500 }
            val values=points.mapNotNull(::value)
            if(values.isEmpty())continue
            val label=if(alt) tr("Высота (м)", "Altitude (m)") else tr("Скорость (км/ч)", "Speed (km/h)")
            Text(label+" · "+fmt.format(values.last()),style=MaterialTheme.typography.labelLarge)
            val span = last.time - points.first().time
            if(span > 0L && values.size>1 && paths.isNotEmpty()) {
                Canvas(Modifier.fillMaxWidth().height(52.dp).padding(vertical=4.dp)){
                    val high=values.maxOrNull()!!.coerceAtLeast(1)
                    val low=values.minOrNull()!!.coerceAtMost(0)
                    fun x(p:SkySample)=size.width*(p.time-points.first().time)/span
                    fun y(v:Int)=size.height*(high-v)/(high-low)
                    paths.forEach { path -> path.zipWithNext { a,b ->
                        val v=value(a)
                        val w=value(b)
                        if(v!=null && w!=null) drawLine(color,Offset(x(a),y(v)),Offset(x(b),y(w)),2.dp.toPx())
                    } }
                }
            }
        }
    }
    if(underYear(f.aircraftFirstFlightDate,Instant.ofEpochMilli(now).atZone(ZoneOffset.UTC).toLocalDate())) Text(tr("Самолёту меньше года", "Aircraft under one year old"))
    if(hex==null||f.hasDeparted(now)||(f.departure?.bestInstant?.toEpochMilli()?.minus(now) ?: -1L) !in 0L..86400000L)return
    val incoming=flights.singleOrNull { other ->
        other.id!=f.id && other.effectiveModeS==hex && other.arrival?.iata==f.departure?.iata &&
        other.routeObservation(now)?.let { now-it.fetchedAt in 0..120000L && it.onGround==false && it.openSky?.icao24.openSkyHex()==hex }==true
    } ?: return
    Text(tr("Прибывающий борт", "Inbound aircraft")+" · "+incoming.flightNumber)
    key(hex,incoming.id) { FlightMap(incoming,Modifier.fillMaxWidth().height(156.dp)) }
}
