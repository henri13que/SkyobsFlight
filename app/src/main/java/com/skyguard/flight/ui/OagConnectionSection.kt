package com.skyguard.flight.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.skyguard.flight.OagConnectionStore
import com.skyguard.flight.OagOption
import com.skyguard.flight.OagOptionSearch
import com.skyguard.flight.OagPair
import com.skyguard.flight.TransferItem
import com.skyguard.flight.tr
import com.skyguard.flight.ui.theme.SkyTheme
import kotlinx.coroutines.launch

/** Запросы OAG Connections. Оба возвращают текст ошибки или null, ответ лежит в [OagConnectionStore]. */
internal class OagConnectionActions(
    val check: suspend (OagPair, Boolean) -> String?,
    val options: suspend (OagPair, OagOptionSearch) -> String?,
)

/** Ответ OAG в карточке пересадки. Запрос уходит, только когда карточка открыта, и не повторяется, пока ответ свежий. */
@Composable
internal fun OagConnectionSection(pair: TransferItem, atRisk: Boolean, expanded: Boolean, now: Long, actions: OagConnectionActions) {
    val query = OagPair.of(pair.inbound, pair.outbound, pair.info) ?: return
    val saved by OagConnectionStore.observe(LocalContext.current).collectAsState()
    val record = saved[query.key]
    val scope = rememberCoroutineScope()
    var error by remember(query) { mutableStateOf<String?>(null) }
    var checking by remember(query) { mutableStateOf(false) }
    var searching by remember(query) { mutableStateOf(false) }
    val sky = SkyTheme.colors

    if (expanded) LaunchedEffect(query) {
        checking = true
        try { error = actions.check(query, false) } finally { checking = false }
    }
    val checked = record?.takeIf { it.checkedAt > 0 }
    if (checked?.confirmed == true) {
        Text(tr("OAG подтверждает эту стыковку", "OAG confirms this connection"),
            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = sky.good)
    }
    if (!expanded) return

    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        when {
            checked?.confirmed == true && checked.selfConnection -> Note(tr(
                "По данным OAG это самостоятельная пересадка. Проверьте, единый ли билет и нужно ли получать багаж.",
                "OAG lists this as a self-connection. Check whether it is a single ticket and whether you need to collect your baggage."))
            checked?.confirmed == true -> Note(tr(
                "Эта пара рейсов есть среди стыковок OAG по расписанию. Задержки здесь не учтены.",
                "This pair of flights is among OAG's scheduled connections. Delays are not included."))
            checked != null -> Note(tr(
                "В ответе OAG этой пары нет. Это не значит, что пересадка невозможна: так бывает при разных билетах.",
                "OAG's answer doesn't include this pair. That doesn't mean the connection is impossible: it happens with separate tickets."))
            checking -> Note(tr("Проверяю стыковку в OAG…", "Checking the connection with OAG…"))
        }
        val search = OagOptionSearch.of(pair.inbound, pair.info, now)
        val options = record?.options?.takeIf { record.optionsAreFresh(now, search) }
        if (options != null) {
            Text(tr("Другие варианты в этот день", "Other options that day"), style = MaterialTheme.typography.titleSmall, color = sky.heading)
            if (options.isEmpty()) Note(tr("В ответе OAG подходящих вариантов нет.", "OAG's answer has no suitable options."))
            options.forEach { OptionLine(it) }
            if (options.isNotEmpty()) Note(tr("Это расписание OAG. Места, цены и задержки уточняйте у авиакомпании.",
                "This is OAG's schedule. Ask the airline about seats, prices and delays."))
        } else if (atRisk) OutlinedButton(
            onClick = {
                searching = true
                scope.launch { try { error = actions.options(query, search) } finally { searching = false } }
            },
            enabled = !searching, shape = MaterialTheme.shapes.small,
        ) { Text(if (searching) tr("Ищу…", "Searching…") else tr("Другие варианты в этот день", "Other options that day")) }
        error?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = sky.warn)
            if (checked == null) TextButton(
                onClick = {
                    checking = true
                    scope.launch { try { error = actions.check(query, true) } finally { checking = false } }
                },
                enabled = !checking, shape = MaterialTheme.shapes.small,
            ) { Text(tr("Повторить", "Try again")) }
        }
    }
}

@Composable
private fun Note(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.muted)

@Composable
private fun OptionLine(option: OagOption) {
    val nextDay = if (option.arrivalDays == 0) "" else " (" + (if (option.arrivalDays > 0) "+" else "") + option.arrivalDays + ")"
    val gap = "${option.gapMinutes / 60}:" + (option.gapMinutes % 60).toString().padStart(2, '0')
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text("${option.first} → ${option.second} · ${option.via}", style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold, color = SkyTheme.colors.heading)
        Text(option.departs + "–" + option.arrives + nextDay + " · " + tr("пересадка", "layover") + " " + gap +
            if (option.selfConnection) " · " + tr("самостоятельная", "self-connection") else "",
            style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.muted)
    }
}
