package com.skyguard.flight.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.skyguard.flight.*
import kotlinx.coroutines.launch
import java.text.NumberFormat

@Composable
internal fun InsightPanel(keys: ApiKeys?, target: InsightTarget) {
    if (Edition.play || !Feed.VARIFLIGHT_MCP.enabled) return
    val config = keys?.variFlightMcpDirect ?: return
    val scope = rememberCoroutineScope()
    val formatter = NumberFormat.getNumberInstance(androidx.compose.ui.platform.LocalContext.current.uiLocale())
    Card(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("VariFlight MCP", style = MaterialTheme.typography.titleMedium)
            Text(tr("По одному запросу на кнопку и одна проверка доступа в начале.", "One request per button, plus an initial access check."), style = MaterialTheme.typography.bodySmall)
            for (kind in Insight.entries.filter { it.airport == target.station.isNotEmpty() }) {
                key(kind, target, config) {
                    var running by remember { mutableStateOf(false) }
                    var failed by remember { mutableStateOf(false) }
                    var facts by remember { mutableStateOf<Map<String,Double>?>(null) }
                    OutlinedButton(enabled = !running, onClick = {
                        running = true
                        failed = false
                        facts = null
                        scope.launch {
                            try {
                                facts = VariFlightDirectClient.insight(config, kind, target)
                                failed = facts == null
                            } finally { running = false }
                        }
                    }) {
                        Text(when (kind) {
                            Insight.SERVICE -> tr("Услуги на борту", "Onboard services")
                            Insight.PUNCTUAL -> tr("Пунктуальность рейса", "Flight punctuality")
                            Insight.OPERATIONS -> tr("Работа аэропорта", "Airport operations")
                            Insight.BRIEF -> tr("Сводка погоды в аэропорту", "Airport weather briefing")
                        })
                    }
                    if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (failed) Text(tr("Запрос недоступен. Проверьте доступ и лимит.", "Request unavailable. Check access and quota."))
                    if (facts?.isEmpty() == true) Text(tr("Подходящих данных нет", "No matching data"))
                    facts?.forEach { (name, value) ->
                        val label = when(name) {
                            "wifi" -> "Wi-Fi"
                            "meal" -> tr("Питание на борту", "Meal on board")
                            "rate" -> tr("Вовремя", "On time")
                            "delay" -> tr("Средняя задержка (мин)", "Average delay (min)")
                            "cancel" -> tr("Отменённые рейсы", "Cancelled flights")
                            "visibility" -> tr("Видимость (м)", "Visibility (m)")
                            "wind" -> tr("Ветер (м/с)", "Wind (m/s)")
                            else -> tr("Температура воздуха (°C)", "Air temperature (°C)")
                        }
                        val text = if (name == "wifi" || name == "meal") {
                            if (value == 1.0) tr("Есть", "Available") else tr("Нет", "Not available")
                        } else formatter.format(value) + if (name == "rate") "%" else ""
                        Text("$label · $text")
                    }
                }
            }
        }
    }
}
