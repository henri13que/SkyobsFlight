package com.skyguard.flight

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.Image
import androidx.glance.ImageProvider
import android.content.Intent
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.updateAll
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle

class SkyGuardFlightWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val flights = SkyGuardRepository(context).getSavedFlights()
        val now = System.currentTimeMillis()
        val flight = flights.firstOrNull { it.isPinnedForWidget } ?: flights.asSequence()
            .filter { it.status?.isFinal != true }
            .mapNotNull { item ->
                val dep = item.departure
                val arr = item.arrival
                val start = dep?.expectedInstant?.toEpochMilli()
                val end = arr?.bestInstant?.toEpochMilli()
                val relevant = (end ?: start?.plus(12 * 3_600_000L))?.let { it >= now } 
                    ?: (item.date?.let { it >= today() } == true)
                if (relevant) item to (start ?: Long.MAX_VALUE) else null
            }
            .minWithOrNull(compareBy<Pair<TrackedFlight, Long>> { it.second }.thenBy { it.first.date })
            ?.first
        provideContent {
            GlanceTheme { WidgetContent(flight) }
        }
    }

    @Composable
    private fun WidgetContent(flight: TrackedFlight?) {
        val context = LocalContext.current
        val now = System.currentTimeMillis()
        val intent = Intent(context, MainActivity::class.java)
        if (flight != null) intent.setAction(SkyGuardNotifications.ACTION_OPEN_FLIGHT)
            .putExtra(SkyGuardNotifications.EXTRA_FLIGHT_ID, flight.id)
        WidgetPanel(intent) {
            if (flight == null) {
                WidgetLine(context.getString(R.string.widget_empty))
            } else {
                val progress = flightProgress(flight, now)
                val state = if (progress.estimated || flight.status == null) context.progressText(progress)
                    else context.flightStatus(flight.status, flight.statusRaw)
                val airborne = flight.hasDeparted(now) || flight.hasLandedAtDestination(now)
                val endpoint = if (airborne) flight.arrival else flight.departure
                WidgetLine(flight.flightNumber + " · " + state, accent = true)
                val route = listOfNotNull(flight.departure?.iata, flight.arrival?.iata).joinToString(" → ")
                WidgetLine(route, big = true)
                widgetCountdown(flight, now)?.let {
                    WidgetLine(context.getString(if (airborne) R.string.w_arr else R.string.w_dep, context.countdownDuration(it)))
                }
                WidgetLine(listOfNotNull(
                    endpoint?.displayTerminal?.let { context.getString(R.string.widget_terminal, context.airportAssignmentValue(it, endpoint.terminalEvidence, now)) },
                    if (airborne) endpoint?.baggageBelt?.let { context.getString(R.string.w_belt, it) }
                    else endpoint?.displayGate?.let { context.getString(R.string.widget_gate, context.airportAssignmentValue(it, endpoint.gateEvidence, now)) }
                ).joinToString(" · "), accent = true)
                if (LocalSize.current.height >= 130.dp) {
                    WidgetLine(listOfNotNull(flight.departure?.departureClock(), flight.arrival?.departureClock()).joinToString(" → ") +
                        " · " + context.getString(R.string.w_asof, formatClock(now)))
                }
                if (LocalSize.current.height >= 155.dp) flight.currentPosition(now)?.takeUnless { it.onGround == true }?.let { point ->
                    WidgetLine(listOfNotNull(point.altitudeM?.let { context.getString(R.string.distance_m, it) },
                        point.speedKmh?.let { context.getString(R.string.speed_kmh, it) },formatClock(point.fetchedAt)).joinToString(" · "))
                }
            }
        }
    }
}

@Composable
private fun WidgetPanel(intent: Intent, content: @Composable () -> Unit) {
    Column(modifier = GlanceModifier.fillMaxSize().background(GlanceTheme.colors.surface)
        .clickable(actionStartActivity(intent)).padding(10.dp)) { content() }
}

@Composable
private fun WidgetLine(value: String, big: Boolean = false, accent: Boolean = false, warning: Boolean = false) {
    if (value.isBlank()) return
    Text(value, maxLines = 1, style = TextStyle(
        fontSize = if (big) 19.sp else 13.sp,
        fontWeight = if (big || accent) FontWeight.Bold else FontWeight.Normal,
        color = when {
            warning -> GlanceTheme.colors.error
            accent -> GlanceTheme.colors.primary
            else -> GlanceTheme.colors.onSurface
        }))
}

class SkyGuardTransferReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SkyGuardTransferWidget()
}

class SkyGuardTransferWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val repo = SkyGuardRepository(context)
        val flights = repo.getSavedFlights()
        val archive = repo.getArchivedFlights()
        provideContent {
            val now = System.currentTimeMillis()
            val item = automaticTransfers(flights,now,archive).firstOrNull { it.info.remainingMinutes != null }
            val intent = Intent(context, MainActivity::class.java)
            if (item != null) intent.setAction(SkyGuardNotifications.ACTION_OPEN_FLIGHT)
                .putExtra(SkyGuardNotifications.EXTRA_FLIGHT_ID,item.outbound.reference.id)
            GlanceTheme {
                WidgetPanel(intent) {
                    if (item == null) WidgetLine(context.getString(R.string.transfer_empty))
                    else {
                        val c = item.info
                        val next = item.outbound.flight?.departure
                        val airport = listOfNotNull(c.arrivalAirport, c.departureAirport).distinct().joinToString(" → ")
                        WidgetLine(item.inbound.reference.flightNumber + " → " + item.outbound.reference.flightNumber, accent = true)
                        WidgetLine(listOfNotNull(airport, next?.departureClock()).joinToString(" · "), big = true)
                        val gate = c.gateMinutes
                        val left = minOf(gate ?: Long.MAX_VALUE, c.remainingMinutes!!)
                        val warning = when {
                            left <= 0 -> R.string.w_check
                            c.changesAirport -> R.string.w_change
                            c.belowBuffer -> R.string.w_buffer
                            else -> null
                        }
                        if (left > 0) WidgetLine(context.getString(if (gate == left) R.string.w_gate else R.string.w_left,
                            context.countdownDuration(left.toInt())), accent = true, warning = warning != null)
                        if (warning != null) WidgetLine(context.getString(warning), warning = true)
                        if (warning == null || LocalSize.current.height >= 130.dp) {
                            WidgetLine(listOfNotNull(
                                next?.displayTerminal?.let { context.getString(R.string.widget_terminal, it) },
                                next?.displayGate?.let { context.getString(R.string.widget_gate, it) },
                                context.getString(R.string.w_asof, formatClock(now))
                            ).joinToString(" · "))
                        }
                        if (LocalSize.current.height >= 155.dp) c.minutes?.takeIf { it > 0 }?.let {
                            WidgetLine(context.getString(R.string.w_interval, context.countdownDuration(it.toInt())))
                        }
                    }
                }
            }
        }
    }
}

internal suspend fun updateSkyWidgets(context: Context) {
    SkyGuardFlightWidget().updateAll(context)
    SkyGuardTransferWidget().updateAll(context)
}
