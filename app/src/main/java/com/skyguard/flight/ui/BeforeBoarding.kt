package com.skyguard.flight.ui

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.skyguard.flight.*
import com.skyguard.flight.R
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun BeforeBoarding(flight: TrackedFlight, alerts: List<ConnectionAlert>, now: Long) {
    val risk = alerts.firstOrNull { it.inbound.id == flight.id || it.outbound.id == flight.id }
    if (risk != null) Text(stringResource(R.string.conn_risk, risk.outbound.flightNumber, risk.minutes),
        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
    if (flight.status?.isFinal == true || flight.hasDeparted(now)) return
    val zone = flight.departure?.effectiveTimeZoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: return
    val formatter = DateTimeFormatter.ofPattern("dd.MM HH:mm")
    fun time(kind: PassengerDeadlineKind): String? {
        val deadline = flight.passengerDeadline(kind) ?: return null
        val approx = if (deadline.basis == PassengerDeadlineBasis.ESTIMATED) "≈" else ""
        return approx + formatter.format(deadline.at.atZone(zone))
    }
    val labels = listOfNotNull(
        time(PassengerDeadlineKind.CHECK_IN)?.let { stringResource(R.string.conn_check, it) },
        time(PassengerDeadlineKind.GATE)?.let { stringResource(R.string.conn_gate, it) },
    )
    if (labels.isNotEmpty()) Text(labels.joinToString(" · "), style = MaterialTheme.typography.labelMedium)
}
