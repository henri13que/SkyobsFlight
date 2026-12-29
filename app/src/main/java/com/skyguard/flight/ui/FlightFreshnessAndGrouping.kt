package com.skyguard.flight.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skyguard.flight.TrackedFlight
import com.skyguard.flight.displayFlightNumber
import com.skyguard.flight.formatClock
import com.skyguard.flight.tr
import com.skyguard.flight.ui.theme.SkyTheme
import java.util.concurrent.TimeUnit

internal enum class FreshnessTone { OFFLINE, STALE, FRESH }

internal data class FreshnessDisplay(
    val tone: FreshnessTone,
    val label: String,
    val showRefresh: Boolean,
)

internal fun computeFreshnessDisplay(
    online: Boolean,
    lastRefresh: Long?,
    hasRealFlights: Boolean,
    now: Long,
): FreshnessDisplay {
    if (!online) {
        val stamp = lastRefresh?.let { formatClock(it) }?.takeIf(String::isNotBlank)
        val suffix = stamp?.let { " · $it" }.orEmpty()
        return FreshnessDisplay(
            tone = FreshnessTone.OFFLINE,
            label = tr("Офлайн · показаны сохранённые данные", "Offline · showing saved data") + suffix,
            showRefresh = false,
        )
    }
    if (lastRefresh == null || lastRefresh <= 0L) {
        return FreshnessDisplay(
            tone = if (hasRealFlights) FreshnessTone.STALE else FreshnessTone.FRESH,
            label = if (hasRealFlights) {
                tr("Онлайн · статусы ещё не обновлялись", "Online · statuses not refreshed yet")
            } else {
                tr("Онлайн", "Online")
            },
            showRefresh = hasRealFlights,
        )
    }
    val ageMin = ((now - lastRefresh).coerceAtLeast(0L) / TimeUnit.MINUTES.toMillis(1)).toInt()
    val clock = formatClock(lastRefresh).orEmpty()
    return when {
        ageMin < 1 -> FreshnessDisplay(
            tone = FreshnessTone.FRESH,
            label = tr("Обновлено только что", "Updated just now") + if (clock.isNotBlank()) " · $clock" else "",
            showRefresh = true,
        )
        ageMin < 30 -> FreshnessDisplay(
            tone = FreshnessTone.FRESH,
            label = tr("Обновлено %1\$s мин назад", "Updated %1\$s min ago").format(java.util.Locale.ROOT, ageMin) + if (clock.isNotBlank()) " · $clock" else "",
            showRefresh = true,
        )
        else -> {
            val ageText = if (ageMin < 60) {
                tr("%1\$s мин назад", "%1\$s min ago").format(java.util.Locale.ROOT, ageMin)
            } else {
                val hrs = ageMin / 60
                tr("%1\$s ч назад", "%1\$sh ago").format(java.util.Locale.ROOT, hrs)
            }
            FreshnessDisplay(
                tone = FreshnessTone.STALE,
                label = tr("Обновлено %1\$s · проверьте статус", "Updated %1\$s · refresh status").format(java.util.Locale.ROOT, ageText),
                showRefresh = true,
            )
        }
    }
}

@Composable
internal fun rememberOnlineState(): Boolean {
    val context = LocalContext.current
    fun checkNow(): Boolean = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(true)

    var online by remember { mutableStateOf(checkNow()) }
    DisposableEffect(context) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm == null) return@DisposableEffect onDispose {}
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { online = true }
            override fun onLost(network: Network) { online = checkNow() }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                online = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }
        }
        val registered = runCatching { cm.registerDefaultNetworkCallback(cb); true }.getOrDefault(false)
        onDispose {
            if (registered) runCatching { cm.unregisterNetworkCallback(cb) }
        }
    }
    return online
}

@Composable
internal fun FlightFreshnessBar(
    online: Boolean,
    lastRefresh: Long?,
    isRefreshing: Boolean,
    hasRealFlights: Boolean,
    now: Long,
    onRefresh: () -> Unit,
) {
    val state = remember(online, lastRefresh, hasRealFlights, now / 60_000L) {
        computeFreshnessDisplay(online, lastRefresh, hasRealFlights, now)
    }
    val sky = SkyTheme.colors
    val (bg, border, dot, textColor) = when (state.tone) {
        FreshnessTone.OFFLINE -> QuadColor(sky.warnBg, sky.warn.copy(alpha = 0.55f), sky.bad, sky.onWarnBg)
        FreshnessTone.STALE -> QuadColor(sky.warnBg, sky.warn.copy(alpha = 0.45f), sky.warn, sky.onWarnBg)
        FreshnessTone.FRESH -> QuadColor(
            MaterialTheme.colorScheme.surfaceContainerLow,
            MaterialTheme.colorScheme.outlineVariant,
            sky.good,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = bg,
        border = BorderStroke(1.dp, border),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
            Text(
                text = if (isRefreshing) tr("Обновляю статусы…", "Refreshing statuses…") else state.label,
                modifier = Modifier.weight(1f),
                fontSize = 12.sp,
                fontWeight = if (state.tone != FreshnessTone.FRESH) FontWeight.SemiBold else FontWeight.Normal,
                color = textColor,
            )
            if (state.showRefresh && !isRefreshing) {
                Text(
                    text = tr("Обновить", "Refresh"),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable(onClick = onRefresh).padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
        }
    }
}

private data class QuadColor(
    val bg: androidx.compose.ui.graphics.Color,
    val border: androidx.compose.ui.graphics.Color,
    val dot: androidx.compose.ui.graphics.Color,
    val text: androidx.compose.ui.graphics.Color,
)

@Composable
internal fun GroupFlightsDialog(
    flights: List<TrackedFlight>,
    onDismiss: () -> Unit,
    onConfirm: (title: String, selectedIds: List<String>) -> Unit,
) {
    var title by remember { mutableStateOf("") }
    val candidates = flights.filter { it.id.isNotBlank() }.distinctBy { it.id }
    var selected by remember(candidates.map { it.id }.toSet()) { mutableStateOf<Set<String>>(emptySet()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Объединить рейсы в поездку", "Group flights into a trip")) },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    tr("Выберите 2 или более рейсов — они будут показаны единой карточкой поездки.", "Select 2 or more flights to display them together as one trip."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(60) },
                    label = { Text(tr("Название поездки (необязательно)", "Trip name (optional)")) },
                    placeholder = { Text(tr("Например: Рим · декабрь", "e.g. Rome · Dec")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                candidates.forEach { f ->
                    val checked = f.id in selected
                    val route = listOfNotNull(f.departure?.iata, f.arrival?.iata).joinToString(" \u2192 ")
                    val label = listOfNotNull(displayFlightNumber(f.flightNumber), route.takeIf(String::isNotBlank), f.date).joinToString(" · ")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selected = if (checked) selected - f.id else selected + f.id }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { on -> selected = if (on) selected + f.id else selected - f.id },
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(label, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(title.trim(), selected.toList()) },
                enabled = selected.size >= 2,
                shape = MaterialTheme.shapes.small,
            ) { Text(tr("Объединить (%1\$s)", "Group (%1\$s)").format(java.util.Locale.ROOT, selected.size)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shape = MaterialTheme.shapes.small) {
                Text(tr("Отмена", "Cancel"))
            }
        },
    )
}
