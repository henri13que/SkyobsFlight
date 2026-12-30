package com.skyguard.flight.ui

import androidx.compose.ui.res.stringResource
import com.skyguard.flight.dateText
import com.skyguard.flight.durationText
import com.skyguard.flight.R
import com.skyguard.flight.scheduledClock

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import com.skyguard.flight.ui.theme.SkyTheme
import kotlinx.coroutines.delay
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skyguard.flight.AirspaceStatus
import com.skyguard.flight.StatusTone
import com.skyguard.flight.WeatherSeverity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@Composable
@ReadOnlyComposable
fun StatusTone.color(): Color = when (this) {
    StatusTone.NEUTRAL -> SkyTheme.colors.muted
    StatusTone.ACTIVE -> SkyTheme.colors.accent
    StatusTone.GOOD -> SkyTheme.colors.good
    StatusTone.WARN -> SkyTheme.colors.warn
    StatusTone.BAD -> SkyTheme.colors.bad
}

fun AirspaceStatus.tone(): StatusTone = when (this) {
    AirspaceStatus.OPEN -> StatusTone.GOOD
    AirspaceStatus.RESTRICTED -> StatusTone.WARN
    AirspaceStatus.CLOSED -> StatusTone.BAD
}

fun WeatherSeverity.tone(): StatusTone = when (this) {
    WeatherSeverity.GOOD -> StatusTone.GOOD
    WeatherSeverity.MODERATE -> StatusTone.WARN
    WeatherSeverity.SEVERE -> StatusTone.BAD
}

@Composable
fun StatusPill(text: String, tone: StatusTone, modifier: Modifier = Modifier, onColor: Color? = null) {
    val c = onColor ?: tone.color()
    Row(
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .background(c.copy(alpha = if (onColor == null) 0.10f else 0.16f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.size(6.dp).clip(CircleShape).background(c))
        Spacer(Modifier.width(6.dp))
        Text(
            text,
            color = c,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** Fit an indivisible IATA or ICAO code after the adjacent icon has been measured. */
@Composable
internal fun AirportCodeText(
    code: String,
    maximum: TextUnit,
    weight: FontWeight,
    modifier: Modifier = Modifier,
    letterSpacing: TextUnit = 0.sp,
) {
    androidx.compose.foundation.text.BasicText(
        text = code,
        modifier = modifier,
        style = LocalTextStyle.current.copy(
            color = androidx.compose.material3.LocalContentColor.current,
            fontWeight = weight,
            letterSpacing = letterSpacing,
            lineHeight = TextUnit.Unspecified,
        ),
        maxLines = 1,
        autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(
            minFontSize = 10.sp, maxFontSize = maximum, stepSize = 1.sp,
        ),
    )
}

data class InfoTileData(
    val label: String,
    val value: String,
    val accent: Color? = null,
    val note: String? = null,
)

/** Bento-плитка «подпись / значение» (2026 tonal surface, без жёстких вложенных рамок). */
@Composable
fun InfoTile(label: String, value: String, modifier: Modifier = Modifier, accent: Color = MaterialTheme.colorScheme.onSurface, note: String? = null, lineLimit: Int = Int.MAX_VALUE) {
    Column(
        modifier = modifier
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f))
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            label.uppercase(),
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.6.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = lineLimit,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
        Text(
            value,
            fontSize = 21.sp,
            fontWeight = FontWeight.Bold,
            color = accent,
            maxLines = lineLimit,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
        )
        note?.takeIf(String::isNotBlank)?.let {
            Text(
                it,
                fontSize = 11.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                maxLines = lineLimit,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun sourceClock(): Long {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(60_000L - value % 60_000L)
        }
    }
    return now
}

@Composable
fun InfoTilesRow(tiles: List<Pair<String, String>>) {
    InfoTilesSpecRow(tiles.map { (l, v) -> InfoTileData(l, v) })
}

@Composable
fun InfoTilesSpecRow(tiles: List<InfoTileData>) {
    if (tiles.isEmpty()) return
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        tiles.forEach { tile ->
            InfoTile(tile.label, tile.value, accent = tile.accent ?: MaterialTheme.colorScheme.onSurface, note = tile.note)
        }
    }
}

@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        border = androidx.compose.foundation.BorderStroke(0.65.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
            if (title != null) {
                Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
            }
            content()
        }
    }
}

@Composable
fun KeyValueRow(label: String, value: String?, valueColor: Color = MaterialTheme.colorScheme.onSurface) {
    if (value.isNullOrBlank()) return
    if (androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.3f) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
            Text(value, color = valueColor, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
            Spacer(Modifier.width(12.dp))
            Text(value, color = valueColor, fontSize = 14.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.End)
        }
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, subtitle: String, modifier: Modifier = Modifier, action: @Composable (() -> Unit)? = null) {
    Column(
        modifier = modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
        Spacer(Modifier.size(16.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Spacer(Modifier.size(8.dp))
        Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (action != null) {
            Spacer(Modifier.size(20.dp))
            action()
        }
    }
}

@Composable
fun MessageList(messages: List<String>, modifier: Modifier = Modifier) {
    if (messages.isEmpty()) return
    Surface(modifier = modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = SkyTheme.colors.warnBg) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            messages.forEach { Text("• $it", color = SkyTheme.colors.onWarnBg, fontSize = 13.sp) }
        }
    }
}

/** Быстрый выбор даты: вчера / сегодня / завтра + календарь. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun uiScheduledArrival(departure: com.skyguard.flight.FlightEndpoint?, arrival: com.skyguard.flight.FlightEndpoint?): String? {
    val clock = arrival?.scheduledClock() ?: return null
    val arrivalDate = arrival.scheduledDate
    val departureDate = departure?.scheduledDate
    val arrivalDay = arrivalDate?.takeIf { departureDate != null && it != departureDate }?.let { uiDate(it) }
    return listOfNotNull(clock, arrivalDay).joinToString(" · ")
}

@Composable
internal fun uiDate(isoDate: String?, withWeekday: Boolean = false): String? =
    androidx.compose.ui.platform.LocalContext.current.dateText(isoDate, withWeekday)

@Composable
internal fun uiDuration(minutes: Int): String =
    androidx.compose.ui.platform.LocalContext.current.durationText(minutes)

/** У окна на весь экран свои часы и значки сверху: их цвет берётся из темы приложения, а не телефона. */
@Composable
internal fun DialogSystemBars() {
    val view = androidx.compose.ui.platform.LocalView.current
    val light = SkyTheme.colors.screen.luminance() > 0.5f
    androidx.compose.runtime.SideEffect {
        val window = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window ?: return@SideEffect
        androidx.core.view.WindowCompat.getInsetsController(window, view).run {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }
}

@Composable
fun DateSelector(date: String, onDate: (String) -> Unit, modifier: Modifier = Modifier, zoneId: String? = null) {
    val zone = zoneId?.let { runCatching { java.time.ZoneId.of(it) }.getOrNull() }
    val now = if (zone == null) LocalDate.now() else LocalDate.now(zone)
    val presets = listOf(stringResource(R.string.text_day_yesterday) to now.minusDays(1), stringResource(R.string.text_day_today) to now, stringResource(R.string.text_day_tomorrow) to now.plusDays(1))
    var showPicker by remember { mutableStateOf(false) }

    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        presets.forEach { (label, d) ->
            FilterChip(selected = date == d.toString(), onClick = { onDate(d.toString()) }, shape = MaterialTheme.shapes.small, label = { Text(label) })
        }
        val custom = presets.none { it.second.toString() == date }
        AssistChip(
            onClick = { showPicker = true },
            shape = MaterialTheme.shapes.small,
            label = { Text(if (custom) uiDate(date, withWeekday = true) ?: date else stringResource(R.string.text_custom_date)) },
            leadingIcon = { Icon(Icons.Outlined.CalendarMonth, contentDescription = null, modifier = Modifier.size(18.dp)) },
        )
    }

    if (showPicker) {
        val initial = runCatching { LocalDate.parse(date) }.getOrDefault(now)
        val state = rememberDatePickerState(initialSelectedDateMillis = initial.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { ms ->
                        onDate(Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString())
                    }
                    showPicker = false
                }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.text_choose)) }
            },
            dismissButton = { TextButton(onClick = { showPicker = false }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.ui_cancel)) } },
        ) {
            DatePicker(state = state)
        }
    }
}
