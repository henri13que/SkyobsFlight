package com.skyguard.flight

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Локальная запись о билете / бронировании (хранится только на устройстве). */
internal data class TicketRecord(
    val id: String,
    val pnr: String,
    val ticketNumber: String,
    val route: String,
    val vendor: String,
    val baggageFare: String,
    val price: String,
    val addedAt: Long,
    val flightDate: String = "",
    val flightNumber: String = "",
)

internal object TicketStore {
    private const val PREFS = "skyobs_tickets_v1"
    private const val KEY = "items"
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    fun load(context: Context): List<TicketRecord> = runCatching {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]").orEmpty()
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { idx ->
            val o = arr.optJSONObject(idx) ?: return@mapNotNull null
            TicketRecord(
                id = o.optString("id").ifBlank { return@mapNotNull null },
                pnr = o.optString("pnr"),
                ticketNumber = o.optString("ticketNumber"),
                route = o.optString("route"),
                vendor = o.optString("vendor"),
                baggageFare = o.optString("baggageFare"),
                price = o.optString("price"),
                addedAt = o.optLong("addedAt", 0L),
                flightDate = o.optString("flightDate"),
                flightNumber = o.optString("flightNumber"),
            )
        }.sortedByDescending { it.addedAt }
    }.getOrDefault(emptyList())

    fun save(context: Context, list: List<TicketRecord>) {
        val arr = JSONArray()
        list.forEach { t ->
            arr.put(
                JSONObject()
                    .put("id", t.id)
                    .put("pnr", t.pnr)
                    .put("ticketNumber", t.ticketNumber)
                    .put("route", t.route)
                    .put("vendor", t.vendor)
                    .put("baggageFare", t.baggageFare)
                    .put("price", t.price)
                    .put("addedAt", t.addedAt)
                    .put("flightDate", t.flightDate)
                    .put("flightNumber", t.flightNumber),
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
        _revision.value++
    }
}

@Composable
internal fun TicketsSection() {
    val context = LocalContext.current
    val rev by TicketStore.revision.collectAsState()
    var tickets by remember(rev) { mutableStateOf(TicketStore.load(context)) }
    var formOpen by rememberSaveable { mutableStateOf(false) }
    var pnr by rememberSaveable { mutableStateOf("") }
    var ticketNo by rememberSaveable { mutableStateOf("") }
    var route by rememberSaveable { mutableStateOf("") }
    var vendor by rememberSaveable { mutableStateOf("") }
    var baggageFare by rememberSaveable { mutableStateOf("") }
    var price by rememberSaveable { mutableStateOf("") }
    var rawBooking by rememberSaveable { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }

    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text(tr("Билеты и брони", "Tickets & bookings"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        tr("PNR, номер билета, багаж и цена — хранятся только на этом устройстве.", "PNR, e-ticket number, baggage and price — stored locally only."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(onClick = { formOpen = !formOpen }, shape = MaterialTheme.shapes.small) {
                    Text(if (formOpen) tr("Скрыть", "Hide") else tr("+ Добавить", "+ Add"))
                    Icon(if (formOpen) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                }
            }
            if (formOpen) {
                OutlinedTextField(
                    rawBooking,
                    { rawBooking = it.take(4000) },
                    label = { Text(tr("Вставить текст подтверждения (необязательно)", "Paste booking confirmation text (optional)")) },
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(
                    onClick = {
                        val parsed = BookingTextParser.parse(rawBooking)
                        if (parsed.hasAny) {
                            parsed.pnr?.let { pnr = it }
                            parsed.ticketNumber?.let { ticketNo = it }
                            parsed.route?.let { route = it }
                            parsed.baggageFare?.let { baggageFare = it }
                            parsed.price?.let { price = it }
                            notice = tr("Поля заполнены из текста. Проверьте перед сохранением.", "Fields filled from text. Review before saving.")
                        } else {
                            notice = tr("Не удалось распознать PNR, билет или маршрут.", "Could not detect PNR, ticket number or route.")
                        }
                    },
                    enabled = rawBooking.isNotBlank(),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(tr("Распознать текст брони", "Parse booking text")) }
                OutlinedTextField(pnr, { pnr = it.uppercase().take(12) }, label = { Text(tr("PNR / код брони · ABC123", "PNR / booking code · ABC123")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(ticketNo, { ticketNo = it.take(24) }, label = { Text(tr("Номер эл. билета (13 цифр)", "E-ticket number (13 digits)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(route, { route = it.take(64) }, label = { Text(tr("Маршрут или поездка · SVO → FCO", "Route or trip · SVO → FCO")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(vendor, { vendor = it.take(64) }, label = { Text(tr("Авиакомпания или агентство", "Airline or agency")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(baggageFare, { baggageFare = it.take(120) }, label = { Text(tr("Тариф и багаж", "Fare & baggage")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(price, { price = it.take(32) }, label = { Text(tr("Цена и валюта (необязательно)", "Price & currency (optional)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Button(
                    onClick = {
                        val item = TicketRecord(
                            id = "tk-" + UUID.randomUUID().toString().take(8),
                            pnr = pnr.trim(),
                            ticketNumber = ticketNo.trim(),
                            route = route.trim(),
                            vendor = vendor.trim(),
                            baggageFare = baggageFare.trim(),
                            price = price.trim(),
                            addedAt = System.currentTimeMillis(),
                        )
                        val next = listOf(item) + tickets
                        TicketStore.save(context, next)
                        tickets = next
                        pnr = ""; ticketNo = ""; route = ""; vendor = ""; baggageFare = ""; price = ""
                        formOpen = false
                        notice = tr("Билет сохранён локально.", "Ticket saved locally.")
                    },
                    enabled = pnr.isNotBlank() || ticketNo.isNotBlank() || route.isNotBlank(),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(tr("Сохранить билет", "Save ticket")) }
            }
            if (notice.isNotBlank()) {
                Text(notice, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            tickets.forEach { t ->
                Surface(
                    Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                listOfNotNull(
                                    t.route.takeIf(String::isNotBlank),
                                    t.flightDate.takeIf(String::isNotBlank),
                                    t.flightNumber.takeIf(String::isNotBlank),
                                    t.pnr.takeIf(String::isNotBlank),
                                ).joinToString(" · ").ifBlank { tr("Билет", "Ticket") },
                                Modifier.weight(1f),
                                fontWeight = FontWeight.Bold,
                            )
                            if (t.pnr.isNotBlank()) {
                                IconButton(onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("PNR", t.pnr))
                                    notice = tr("PNR скопирован.", "PNR copied.")
                                }) { Icon(Icons.Default.ContentCopy, tr("Скопировать PNR", "Copy PNR")) }
                            }
                            IconButton(onClick = {
                                val next = tickets.filterNot { it.id == t.id }
                                TicketStore.save(context, next)
                                tickets = next
                            }) { Icon(Icons.Default.Delete, tr("Удалить", "Delete")) }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (t.ticketNumber.isNotBlank()) Text("№ ${t.ticketNumber}", style = MaterialTheme.typography.bodySmall)
                            if (t.vendor.isNotBlank()) Text(t.vendor, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (t.price.isNotBlank()) Text(t.price, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                        if (t.baggageFare.isNotBlank()) {
                            Text(t.baggageFare, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
