package com.skyguard.flight.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.skyguard.flight.*
import kotlinx.coroutines.launch
import java.text.NumberFormat

@Composable
internal fun InsightPanel(keys: ApiKeys?, target: InsightTarget, disrupted: Boolean = false) {
    if (Edition.play || !Feed.VARIFLIGHT_MCP.enabled) return
    val config = keys?.variFlightMcpDirect ?: return
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val tzRevision by AviationRegistry.airportRevision.collectAsState()
    val tzLoaded by AviationRegistry.airportTimeZonesLoaded.collectAsState()
    val formatter = NumberFormat.getNumberInstance(context.uiLocale())
    val orderedKinds = remember(target.station, disrupted) {
        val base = Insight.entries.filter { it.airport == target.station.isNotEmpty() }
        if (!target.station.isNotEmpty() && disrupted) {
            listOf(Insight.PLAN_B) + base.filter { it != Insight.PLAN_B }
        } else {
            base
        }
    }
    Card(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("VariFlight MCP", style = MaterialTheme.typography.titleMedium)
            Text(
                tr("По одному запросу на кнопку и одна проверка доступа в начале.", "One request per button, plus an initial access check."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (disrupted && target.station.isEmpty()) {
                Text(
                    tr("Рейс задержан или отменён — План Б поможет быстро найти замену.", "Flight delayed or cancelled — Plan B helps find an alternative fast."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Medium,
                )
            }
            for (kind in orderedKinds) {
                key(kind, target, config) {
                    var running by remember { mutableStateOf(false) }
                    var failed by remember { mutableStateOf(false) }
                    var payload by remember { mutableStateOf<InsightPayload?>(null) }
                    var copied by remember { mutableStateOf(false) }
                    val label = when (kind) {
                        Insight.SERVICE -> tr("Услуги на борту", "Onboard services")
                        Insight.PUNCTUAL -> tr("Пунктуальность рейса", "Flight punctuality")
                        Insight.TRACK -> tr("Траектория полёта (MCP)", "Flight trajectory (MCP)")
                        Insight.PLAN_B -> tr("План Б · замены по маршруту", "Plan B · route alternatives")
                        Insight.ROTATION -> tr("Ротация борта за день", "Aircraft day rotation")
                        Insight.OPERATIONS -> tr("Работа аэропорта", "Airport operations")
                        Insight.BRIEF -> tr("Сводка погоды в аэропорту", "Airport weather briefing")
                        Insight.STRATEGY -> tr("Памятка прилёта и трансфера", "Arrival & transfer guide")
                    }
                    val onTrigger: () -> Unit = {
                        running = true
                        failed = false
                        copied = false
                        payload = null
                        scope.launch {
                            try {
                                payload = VariFlightDirectClient.insightPayload(config, kind, target)
                                failed = payload == null
                            } finally {
                                running = false
                            }
                        }
                    }
                    if (kind == Insight.PLAN_B && disrupted) {
                        FilledTonalButton(enabled = !running, onClick = onTrigger, shape = MaterialTheme.shapes.small) {
                            Text(label)
                        }
                    } else {
                        OutlinedButton(enabled = !running, onClick = onTrigger, shape = MaterialTheme.shapes.small) {
                            Text(label)
                        }
                    }
                    if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (failed) {
                        Text(
                            tr("Запрос недоступен. Проверьте доступ и лимит.", "Request unavailable. Check access and quota."),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    val data = payload
                    if (data != null) {
                        if (data.isEmpty) {
                            Text(
                                tr("Подходящих данных нет", "No matching data"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            when (kind) {
                                Insight.SERVICE, Insight.PUNCTUAL, Insight.OPERATIONS, Insight.BRIEF -> {
                                    data.facts.forEach { (name, value) ->
                                        val factLabel = when (name) {
                                            "wifi" -> "Wi-Fi"
                                            "meal" -> tr("Питание на борту", "Meal on board")
                                            "comfort" -> tr("Комфорт рейса", "Flight comfort")
                                            "remoteStand" -> tr("Удалённая стоянка (автобус)", "Remote stand (bus)")
                                            "rate" -> tr("Вовремя", "On time")
                                            "delay" -> tr("Средняя задержка (мин)", "Average delay (min)")
                                            "cancelRisk" -> tr("Риск отмены", "Cancellation risk")
                                            "advisoryRisk" -> tr("Риск задержки и сбоя", "Delay & disruption risk")
                                            "cancel" -> tr("Отменённые рейсы", "Cancelled flights")
                                            "visibility" -> tr("Видимость (м)", "Visibility (m)")
                                            "wind" -> tr("Ветер (м/с)", "Wind (m/s)")
                                            else -> tr("Температура воздуха (°C)", "Air temperature (°C)")
                                        }
                                        val text = when (name) {
                                            "wifi", "meal" -> if (value == 1.0) tr("Есть", "Available") else tr("Нет", "Not available")
                                            "cancelRisk", "advisoryRisk" -> when (value.toInt()) {
                                                0 -> tr("Низкий", "Low")
                                                1 -> tr("Средний", "Medium")
                                                else -> tr("Высокий", "High")
                                            }
                                            "comfort" -> "${formatter.format(value)} / 100"
                                            else -> formatter.format(value) + if (name == "rate" || name == "remoteStand") "%" else ""
                                        }
                                        Text("$factLabel · $text", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                Insight.TRACK -> {
                                    val track = data.track
                                    if (track != null && track.points.isNotEmpty()) {
                                        InsightTrackPreview(track)
                                        val summaryParts = buildList {
                                            add("${tr("Точки траектории", "Trajectory points")} · ${formatter.format(track.totalPoints)}")
                                            track.maxAltitudeM?.let { add("${tr("Макс. высота", "Max altitude")} · ${formatter.format(it)} ${tr("м", "m")}") }
                                            track.maxSpeedKmh?.let { add("${tr("Макс. скорость", "Max speed")} · ${formatter.format(it)} ${tr("км/ч", "km/h")}") }
                                            track.lastTime?.let { add(it) }
                                        }
                                        Text(summaryParts.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                Insight.PLAN_B -> {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        data.flights.forEach { item ->
                                            val rowLine = buildList {
                                                add(item.number)
                                                val times = listOfNotNull(item.depTime, item.arrTime).joinToString(" → ")
                                                if (times.isNotEmpty()) add(times)
                                                val st = insightStatusLabel(item.statusKey)
                                                if (st.isNotEmpty()) add(st)
                                            }.joinToString(" · ")
                                            Text("• $rowLine", style = MaterialTheme.typography.bodySmall)
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        FilledTonalButton(
                                            onClick = {
                                                val msg = formatPlanBClientMessage(target, data.flights)
                                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                cm?.setPrimaryClip(ClipData.newPlainText("SkyObs Plan B", msg))
                                                copied = true
                                            },
                                            shape = MaterialTheme.shapes.small,
                                        ) {
                                            Text(
                                                if (copied) tr("План Б скопирован", "Plan B copied")
                                                else tr("Скопировать План Б для клиента", "Copy Plan B for client"),
                                            )
                                        }
                                    }
                                }
                                Insight.ROTATION -> {
                                    val regLabel = data.flights.firstNotNullOfOrNull { it.registration } ?: target.reg.takeIf { it.isNotBlank() }
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        if (!regLabel.isNullOrBlank()) {
                                            Text(
                                                "${tr("Борт", "Aircraft")} · $regLabel",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                        data.flights.forEach { item ->
                                            val isCurrent = target.number.isNotBlank() && item.number.equals(target.number, ignoreCase = true)
                                            val route = if (item.from.isNotBlank() && item.to.isNotBlank()) "${item.from} → ${item.to}" else ""
                                            val times = remember(item, tzRevision, tzLoaded) {
                                                listOfNotNull(item.displayDepTime(), item.displayArrTime()).joinToString(" → ")
                                            }
                                            val st = insightStatusLabel(item.statusKey)
                                            val line = buildList {
                                                add(item.number)
                                                if (route.isNotEmpty()) add(route)
                                                if (times.isNotEmpty()) add(times)
                                                if (st.isNotEmpty()) add(st)
                                                if (isCurrent) add(tr("Текущий рейс", "Current flight"))
                                            }.joinToString(" · ")
                                            Text(
                                                "• $line",
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                            )
                                        }
                                    }
                                }
                                Insight.STRATEGY -> {
                                    val strategy = data.strategy
                                    if (strategy != null) {
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            strategy.highlights.forEach { line ->
                                                Text("• $line", style = MaterialTheme.typography.bodySmall)
                                            }
                                            strategy.guideUrl?.let { safeUrl ->
                                                TextButton(
                                                    onClick = {
                                                        runCatching {
                                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)))
                                                        }
                                                    },
                                                    shape = MaterialTheme.shapes.small,
                                                ) {
                                                    Text(tr("Открыть карту прилёта ↗", "Open arrival map ↗"))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InsightTrackPreview(track: InsightTrack) {
    val lineColor = MaterialTheme.colorScheme.primary
    val startColor = MaterialTheme.colorScheme.secondary
    val frameColor = MaterialTheme.colorScheme.outlineVariant
    Surface(
        modifier = Modifier.fillMaxWidth().height(92.dp),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(10.dp)) {
            val pts = track.points
            if (pts.isEmpty()) return@Canvas
            val minLat = pts.minOf { it.lat }
            val maxLat = pts.maxOf { it.lat }
            val minLon = pts.minOf { it.lon }
            val maxLon = pts.maxOf { it.lon }
            val spanLon = (maxLon - minLon).takeIf { it > 0.0001 } ?: 1.0
            val spanLat = (maxLat - minLat).takeIf { it > 0.0001 } ?: 1.0
            drawLine(frameColor, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), strokeWidth = 1f)
            fun toOffset(p: InsightTrackPoint): Offset {
                val x = ((p.lon - minLon) / spanLon).toFloat() * size.width
                val y = (1f - ((p.lat - minLat) / spanLat).toFloat()) * size.height
                return Offset(x, y)
            }
            if (pts.size >= 2) {
                val path = Path().apply {
                    val first = toOffset(pts.first())
                    moveTo(first.x, first.y)
                    for (i in 1 until pts.size) {
                        val o = toOffset(pts[i])
                        lineTo(o.x, o.y)
                    }
                }
                drawPath(
                    path = path,
                    color = lineColor,
                    style = Stroke(width = 3.5f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
            drawCircle(startColor, radius = 4.5f, center = toOffset(pts.first()))
            drawCircle(lineColor, radius = 5.5f, center = toOffset(pts.last()))
        }
    }
}
