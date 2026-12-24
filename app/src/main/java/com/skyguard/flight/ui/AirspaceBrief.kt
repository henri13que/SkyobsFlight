package com.skyguard.flight.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skyguard.flight.AirspaceStatus
import com.skyguard.flight.FlightStatus
import com.skyguard.flight.TrackedFlight
import com.skyguard.flight.hasDeparted
import com.skyguard.flight.hasLandedAtDestination
import com.skyguard.flight.tr

/** Российские аэропорты рейса, статус которых ещё важен: вылета — до взлёта, прилёта — до посадки. */
internal fun TrackedFlight.airspaceEnds(airspace: Map<String, AirspaceStatus?>, now: Long): List<Pair<String, AirspaceStatus?>> {
    if (status == FlightStatus.CANCELED || hasLandedAtDestination(now)) return emptyList()
    return listOfNotNull(departure?.iata.takeUnless { hasDeparted(now) }, arrival?.iata)
        .map { it.trim().uppercase() }.filter(airspace::containsKey).map { it to airspace[it] }
}

internal fun airspaceBriefText(status: AirspaceStatus?): String = when (status) {
    AirspaceStatus.OPEN -> tr("Без ограничений", "No restrictions")
    AirspaceStatus.RESTRICTED -> tr("По согласованию", "By approval")
    AirspaceStatus.CLOSED -> tr("Ограничения", "Restrictions")
    null -> tr("Нет данных", "No data")
}

/** Краткий статус Росавиации: мигающая точка и серый текст. Полное сообщение — в карточке аэропорта. */
@Composable
internal fun AirspaceBriefRow(flight: TrackedFlight, airspace: Map<String, AirspaceStatus?>, now: Long) {
    val ends = flight.airspaceEnds(airspace, now)
    if (ends.isEmpty()) return
    val single = ends.singleOrNull()?.first
    val onlyArrival = single != null && single == flight.arrival?.iata?.trim()?.uppercase()
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (onlyArrival) Arrangement.End else Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ends.forEach { (code, status) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AirspaceDot(status)
                Text(
                    code + " · " + airspaceBriefText(status),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun AirspaceDot(status: AirspaceStatus?) {
    val color = (status?.tone() ?: com.skyguard.flight.StatusTone.NEUTRAL).color()
    if (status == null) {
        Spacer(Modifier.size(8.dp).background(color, CircleShape))
        return
    }
    val blink = rememberInfiniteTransition(label = "airspaceDot")
    val alpha by blink.animateFloat(1f, 0.2f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "airspaceDotAlpha")
    Spacer(Modifier.size(8.dp).graphicsLayer { this.alpha = alpha }.background(color, CircleShape))
}
