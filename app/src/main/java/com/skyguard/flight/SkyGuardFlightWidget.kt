package com.skyguard.flight

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.skyguard.flight.ui.theme.DarkSky
import com.skyguard.flight.ui.theme.LightSky
import com.skyguard.flight.ui.theme.SkyColors

private val KEY_FLIGHT_INDEX = intPreferencesKey("widget_flight_index")

/** Те же роли, что в приложении. «Как в системе» виджет переключает сам, без обновления. */
private enum class WidgetTone(val of: (SkyColors) -> Color) {
    BACK({ it.card }),
    RAISED({ if (it.dark) it.raised else it.screen }),
    TRACK({ it.track }),
    ACCENT({ it.accent }),
    GOOD({ it.good }),
    WARN({ it.warn }),
    BAD({ it.bad }),
    ON_TONE({ it.onAccent }),
    MUTED({ it.muted }),
    TEXT({ it.heading });

    @Composable
    fun ink(): ColorProvider = when (AppTheme.current(LocalContext.current)) {
        AppTheme.LIGHT -> ColorProvider(of(LightSky))
        AppTheme.DARK -> ColorProvider(of(DarkSky))
        AppTheme.SYSTEM -> ColorProvider(day = of(LightSky), night = of(DarkSky))
    }

    /** Цвет поверх фирменной шапки: зависит от шапки, а не от темы. */
    fun over(headerText: Color): Color = of(if (headerText == Color.White) DarkSky else LightSky)
}

private fun orderedWidgetFlights(flights: List<TrackedFlight>, now: Long): List<TrackedFlight> {
    val active = flights.asSequence()
        .filter { it.status?.isFinal != true }
        .mapNotNull { item ->
            val start = item.departure?.expectedInstant?.toEpochMilli()
            val end = item.arrival?.bestInstant?.toEpochMilli()
            val relevant = (end ?: start?.plus(12 * 3_600_000L))?.let { it >= now }
                ?: (item.date?.let { it >= today() } == true)
            if (relevant) item to (start ?: Long.MAX_VALUE) else null
        }
        .sortedWith(compareBy<Pair<TrackedFlight, Long>> { !it.first.isPinnedForWidget }.thenBy { it.second })
        .map { it.first }
        .toList()
    return active.ifEmpty { flights.sortedByDescending { it.isPinnedForWidget }.take(1) }
}

private fun carrierWidgetHeader(flight: TrackedFlight): Pair<Color, Color> {
    val code = carrierPrefix(flight.flightNumber)
    val palette = carrierPalette(boardingBrand(code, flight.airlineName), flight.airlineName)
    val bg = (palette?.primary ?: AviationRegistry.airlineBrandColor(boardingBrand(code, flight.airlineName), emptyMap()))
        ?.let { Color(it) } ?: Color(0xFF1D3354)
    val fg = if (bg.luminance() > 0.25f) Color(0xFF0B1220) else Color.White
    return bg to fg
}

private fun flightOpenIntent(context: Context, flight: TrackedFlight, pass: FlightPassShortcut? = null): Intent {
    val intent = Intent(context, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        .putExtra(SkyGuardNotifications.EXTRA_FLIGHT_ID, flight.id)
    return if (pass != null) {
        intent.setAction(FlightLiveNotifications.ACTION_OPEN_PASS)
            .setIdentifier("widget-pass:${flight.id}:${pass.passId}:${pass.segment}")
            .putExtra(FlightLiveNotifications.EXTRA_PASS_ID, pass.passId)
            .putExtra(FlightLiveNotifications.EXTRA_SEGMENT, pass.segment)
    } else {
        intent.setAction(SkyGuardNotifications.ACTION_OPEN_FLIGHT)
            .setIdentifier("widget:${flight.id}")
    }
}

private fun statusDotColor(flight: TrackedFlight): WidgetTone = when {
    flight.status == FlightStatus.CANCELED || flight.status == FlightStatus.DIVERTED -> WidgetTone.BAD
    flight.status == FlightStatus.DELAYED || (flight.departure?.delayMinutes ?: 0) >= DELAY_THRESHOLD_MIN -> WidgetTone.WARN
    flight.status == FlightStatus.ARRIVED || flight.status == FlightStatus.BOARDING -> WidgetTone.GOOD
    else -> WidgetTone.ACCENT
}

class RefreshWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        enqueueQuickFlightRefresh(context)
        updateSkyWidgets(context)
    }
}

class PrevFlightAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        updateAppWidgetState(context, glanceId) { prefs ->
            prefs[KEY_FLIGHT_INDEX] = (prefs[KEY_FLIGHT_INDEX] ?: 0) - 1
        }
        SkyGuardFlightWidget().update(context, glanceId)
    }
}

class NextFlightAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        updateAppWidgetState(context, glanceId) { prefs ->
            prefs[KEY_FLIGHT_INDEX] = (prefs[KEY_FLIGHT_INDEX] ?: 0) + 1
        }
        SkyGuardFlightWidget().update(context, glanceId)
    }
}

class SkyGuardFlightWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val repo = SkyGuardRepository(context)
        val flights = repo.getSavedFlights()
        val passes = repo.getSavedBoardingPasses()
        provideContent {
            val prefs = currentState<Preferences>()
            val now = System.currentTimeMillis()
            val list = orderedWidgetFlights(flights, now)
            val rawIndex = prefs[KEY_FLIGHT_INDEX] ?: 0
            val index = if (list.isEmpty()) 0 else ((rawIndex % list.size) + list.size) % list.size
            val flight = list.getOrNull(index)
            val pass = flight?.livePassShortcut(passes)
            GlanceTheme { FlightWidgetContent(flight, pass, index, list.size, now) }
        }
    }

    @Composable
    private fun FlightWidgetContent(
        flight: TrackedFlight?,
        pass: FlightPassShortcut?,
        index: Int,
        count: Int,
        now: Long,
    ) {
        val context = LocalContext.current
        val size = LocalSize.current
        val intent = if (flight != null) flightOpenIntent(context, flight) else Intent(context, MainActivity::class.java)
        Column(
            modifier = GlanceModifier.fillMaxSize().appWidgetBackground().background(WidgetTone.BACK.ink()).cornerRadius(18.dp),
        ) {
            if (flight == null) {
                Box(
                    modifier = GlanceModifier.fillMaxSize().clickable(actionStartActivity(intent)).padding(14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        context.getString(R.string.widget_empty),
                        style = TextStyle(color = WidgetTone.MUTED.ink(), fontSize = 13.sp),
                    )
                }
                return@Column
            }
            val (hdrBg, hdrFg) = carrierWidgetHeader(flight)
            val progress = flightProgress(flight, now)
            val stateText = if (progress.estimated || flight.status == null) context.progressText(progress)
            else context.flightStatus(flight.status, flight.statusRaw).orEmpty()
            val airborne = flight.hasDeparted(now) || flight.hasLandedAtDestination(now)
            val endpoint = if (airborne) flight.arrival else flight.departure
            val dotColor = statusDotColor(flight)

            // Header bar in airline brand color
            Row(
                modifier = GlanceModifier.fillMaxWidth().background(ColorProvider(hdrBg))
                    .clickable(actionStartActivity(intent))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    displayFlightNumber(flight.flightNumber),
                    style = TextStyle(color = ColorProvider(hdrFg), fontSize = 14.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
                Spacer(GlanceModifier.defaultWeight())
                Text(
                    stateText,
                    style = TextStyle(color = ColorProvider(hdrFg), fontSize = 11.sp, fontWeight = FontWeight.Medium),
                    maxLines = 1,
                )
            }

            Column(
                modifier = GlanceModifier.fillMaxSize().clickable(actionStartActivity(intent)).padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                val route = listOfNotNull(flight.departure?.iata, flight.arrival?.iata).joinToString(" → ")
                Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        route.ifBlank { displayFlightNumber(flight.flightNumber) },
                        style = TextStyle(color = WidgetTone.TEXT.ink(), fontSize = 20.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                    )
                    Spacer(GlanceModifier.defaultWeight())
                    widgetCountdown(flight, now)?.let { mins ->
                        Text(
                            context.countdownDuration(mins),
                            style = TextStyle(color = dotColor.ink(), fontSize = 13.sp, fontWeight = FontWeight.Bold),
                            maxLines = 1,
                        )
                    }
                }
                Spacer(GlanceModifier.height(5.dp))
                LinearProgressIndicator(
                    progress = progress.fraction.coerceIn(0f, 1f),
                    modifier = GlanceModifier.fillMaxWidth().height(5.dp),
                    color = dotColor.ink(),
                    backgroundColor = WidgetTone.TRACK.ink(),
                )
                Spacer(GlanceModifier.height(7.dp))
                Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val gateOrBelt = if (airborne) {
                        endpoint?.baggageBelt?.let { context.getString(R.string.w_belt_short) to it }
                    } else {
                        endpoint?.displayGate?.let { context.getString(R.string.w_gate_short) to it }
                    }
                    gateOrBelt?.let { (label, valText) ->
                        WidgetBadge("$label $valText", dotColor)
                        Spacer(GlanceModifier.width(6.dp))
                    }
                    endpoint?.displayTerminal?.let { term ->
                        WidgetBadge("${context.getString(R.string.w_term_short)} $term", WidgetTone.MUTED)
                        Spacer(GlanceModifier.width(6.dp))
                    }
                    val delayMin = flight.departure?.delayMinutes ?: 0
                    if (!airborne && delayMin >= DELAY_THRESHOLD_MIN) {
                        WidgetBadge(context.getString(R.string.w_delay_plus, delayMin), WidgetTone.WARN)
                        Spacer(GlanceModifier.width(6.dp))
                    }
                    Spacer(GlanceModifier.defaultWeight())
                    val freshTs = flight.statusUpdatedAt ?: flight.lastUpdated ?: now
                    formatClock(freshTs)?.let { clk ->
                        Text(
                            context.getString(R.string.w_updated_clock, clk),
                            style = TextStyle(color = WidgetTone.MUTED.ink(), fontSize = 10.sp),
                            maxLines = 1,
                        )
                    }
                }
                if (size.height >= 130.dp) {
                    Spacer(GlanceModifier.height(4.dp))
                    val clocks = listOfNotNull(flight.departure?.departureClock(), flight.arrival?.departureClock()).joinToString(" → ")
                    if (clocks.isNotBlank()) {
                        Text(
                            clocks,
                            style = TextStyle(color = WidgetTone.MUTED.ink(), fontSize = 11.sp),
                            maxLines = 1,
                        )
                    }
                }
                Spacer(GlanceModifier.defaultWeight())
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (count > 1) {
                        WidgetChip("‹", GlanceModifier.clickable(actionRunCallback<PrevFlightAction>()))
                        Spacer(GlanceModifier.width(4.dp))
                        Text(
                            "${index + 1}/$count",
                            style = TextStyle(color = WidgetTone.MUTED.ink(), fontSize = 10.sp),
                        )
                        Spacer(GlanceModifier.width(4.dp))
                        WidgetChip("›", GlanceModifier.clickable(actionRunCallback<NextFlightAction>()))
                    }
                    Spacer(GlanceModifier.defaultWeight())
                    if (pass != null) {
                        WidgetChip(
                            context.getString(R.string.w_pass),
                            GlanceModifier.clickable(actionStartActivity(flightOpenIntent(context, flight, pass))),
                            highlight = true,
                        )
                        Spacer(GlanceModifier.width(6.dp))
                    }
                    WidgetChip("↻", GlanceModifier.clickable(actionRunCallback<RefreshWidgetAction>()))
                }
            }
        }
    }
}

class SkyGuardCoverReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SkyGuardCoverWidget()
}

class SkyGuardCoverWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val repo = SkyGuardRepository(context)
        val flights = repo.getSavedFlights()
        val passes = repo.getSavedBoardingPasses()
        provideContent {
            val now = System.currentTimeMillis()
            val flight = orderedWidgetFlights(flights, now).firstOrNull()
            val pass = flight?.livePassShortcut(passes)
            GlanceTheme { CoverContent(flight, pass, now) }
        }
    }

    @Composable
    private fun CoverContent(flight: TrackedFlight?, pass: FlightPassShortcut?, now: Long) {
        val context = LocalContext.current
        val size = LocalSize.current
        val wide = size.width >= 200.dp
        if (flight == null) {
            Box(
                modifier = GlanceModifier.fillMaxSize().appWidgetBackground().background(WidgetTone.BACK.ink()).cornerRadius(18.dp)
                    .clickable(actionStartActivity(Intent(context, MainActivity::class.java))).padding(10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    context.getString(R.string.w_empty_short),
                    style = TextStyle(color = WidgetTone.MUTED.ink(), fontSize = 12.sp),
                )
            }
            return
        }
        val (hdrBg, hdrFg) = carrierWidgetHeader(flight)
        val dotColor = statusDotColor(flight)
        val airborne = flight.hasDeparted(now) || flight.hasLandedAtDestination(now)
        val endpoint = if (airborne) flight.arrival else flight.departure
        val primaryIntent = flightOpenIntent(context, flight, pass)
        val progress = flightProgress(flight, now)
        val route = listOfNotNull(flight.departure?.iata, flight.arrival?.iata).joinToString(" → ")
        val countdown = widgetCountdown(flight, now)?.let { context.countdownDuration(it) }
        val slot = if (airborne) {
            endpoint?.baggageBelt?.let { "${context.getString(R.string.w_belt_short)} $it" }
                ?: endpoint?.displayTerminal?.let { "${context.getString(R.string.w_term_short)} $it" }
        } else {
            endpoint?.displayGate?.let { "${context.getString(R.string.w_gate_short)} $it" }
                ?: endpoint?.displayTerminal?.let { "${context.getString(R.string.w_term_short)} $it" }
        }

        Column(
            modifier = GlanceModifier.fillMaxSize().appWidgetBackground().background(WidgetTone.BACK.ink()).cornerRadius(18.dp),
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth().background(ColorProvider(hdrBg))
                    .clickable(actionStartActivity(primaryIntent))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    displayFlightNumber(flight.flightNumber),
                    style = TextStyle(color = ColorProvider(hdrFg), fontSize = 12.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
                Spacer(GlanceModifier.defaultWeight())
                if (wide) {
                    val stateText = context.flightStatus(flight.status, flight.statusRaw).orEmpty()
                    Text(
                        stateText,
                        style = TextStyle(color = ColorProvider(hdrFg), fontSize = 10.sp),
                        maxLines = 1,
                    )
                } else {
                    Text("●", style = TextStyle(color = ColorProvider(dotColor.over(hdrFg)), fontSize = 10.sp))
                }
            }
            Column(
                modifier = GlanceModifier.fillMaxSize().clickable(actionStartActivity(primaryIntent)).padding(10.dp),
            ) {
                Text(
                    route.ifBlank { displayFlightNumber(flight.flightNumber) },
                    style = TextStyle(color = WidgetTone.TEXT.ink(), fontSize = if (wide) 20.sp else 17.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
                if (wide) {
                    Spacer(GlanceModifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = progress.fraction.coerceIn(0f, 1f),
                        modifier = GlanceModifier.fillMaxWidth().height(4.dp),
                        color = dotColor.ink(),
                        backgroundColor = WidgetTone.TRACK.ink(),
                    )
                }
                Spacer(GlanceModifier.height(4.dp))
                countdown?.let {
                    Text(
                        it,
                        style = TextStyle(color = dotColor.ink(), fontSize = if (wide) 16.sp else 15.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                    )
                }
                Spacer(GlanceModifier.defaultWeight())
                Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    slot?.let {
                        WidgetBadge(it, dotColor)
                    }
                    Spacer(GlanceModifier.defaultWeight())
                    if (wide) {
                        if (pass != null) {
                            WidgetChip(
                                context.getString(R.string.w_pass),
                                GlanceModifier.clickable(actionStartActivity(primaryIntent)),
                                highlight = true,
                            )
                            Spacer(GlanceModifier.width(4.dp))
                        }
                        WidgetChip("↻", GlanceModifier.clickable(actionRunCallback<RefreshWidgetAction>()))
                    } else if (pass != null) {
                        WidgetBadge(context.getString(R.string.w_pass), WidgetTone.ACCENT)
                    }
                }
            }
        }
    }
}

class SkyGuardTransferReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SkyGuardTransferWidget()
}

class SkyGuardTransferWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val repo = SkyGuardRepository(context)
        val flights = repo.getSavedFlights()
        val archive = repo.getArchivedFlights()
        provideContent {
            val now = System.currentTimeMillis()
            val item = automaticTransfers(flights, now, archive).firstOrNull { it.info.remainingMinutes != null }
            val intent = Intent(context, MainActivity::class.java)
            if (item != null) intent.setAction(SkyGuardNotifications.ACTION_OPEN_FLIGHT)
                .setIdentifier("widget-transfer:${item.outbound.reference.id}")
                .putExtra(SkyGuardNotifications.EXTRA_FLIGHT_ID, item.outbound.reference.id)
            GlanceTheme {
                Column(
                    modifier = GlanceModifier.fillMaxSize().appWidgetBackground().background(WidgetTone.BACK.ink()).cornerRadius(18.dp),
                ) {
                    if (item == null) {
                        Box(
                            modifier = GlanceModifier.fillMaxSize().clickable(actionStartActivity(intent)).padding(14.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                context.getString(R.string.transfer_empty),
                                style = TextStyle(color = WidgetTone.MUTED.ink(), fontSize = 13.sp),
                            )
                        }
                    } else {
                        val c = item.info
                        val next = item.outbound.flight?.departure
                        val airport = listOfNotNull(c.arrivalAirport, c.departureAirport).distinct().joinToString(" → ")
                        val gate = c.gateMinutes
                        val left = minOf(gate ?: Long.MAX_VALUE, c.remainingMinutes!!)
                        val warning = when {
                            left <= 0 -> R.string.w_check
                            c.changesAirport -> R.string.w_change
                            c.belowBuffer || c.belowMct -> R.string.w_buffer
                            else -> null
                        }
                        val tone = when {
                            left <= 0 || c.changesAirport -> WidgetTone.BAD
                            warning != null -> WidgetTone.WARN
                            else -> WidgetTone.GOOD
                        }
                        val totalPlanned = (c.plannedMinutes ?: c.minutes ?: 120L).coerceAtLeast(1L)
                        val barProgress = (left.toFloat() / totalPlanned.toFloat()).coerceIn(0f, 1f)

                        Row(
                            modifier = GlanceModifier.fillMaxWidth().background(tone.ink())
                                .clickable(actionStartActivity(intent))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "${displayFlightNumber(item.inbound.reference.flightNumber)} → ${displayFlightNumber(item.outbound.reference.flightNumber)}",
                                style = TextStyle(color = WidgetTone.ON_TONE.ink(), fontSize = 12.sp, fontWeight = FontWeight.Bold),
                                maxLines = 1,
                            )
                            Spacer(GlanceModifier.defaultWeight())
                            Text(
                                airport,
                                style = TextStyle(color = WidgetTone.ON_TONE.ink(), fontSize = 11.sp, fontWeight = FontWeight.Medium),
                                maxLines = 1,
                            )
                        }
                        Column(
                            modifier = GlanceModifier.fillMaxSize().clickable(actionStartActivity(intent)).padding(12.dp),
                        ) {
                            if (left > 0) {
                                Text(
                                    context.getString(if (gate == left) R.string.w_gate else R.string.w_left, context.countdownDuration(left.toInt())),
                                    style = TextStyle(color = tone.ink(), fontSize = 16.sp, fontWeight = FontWeight.Bold),
                                    maxLines = 1,
                                )
                            }
                            if (warning != null) {
                                Text(
                                    context.getString(warning),
                                    style = TextStyle(color = tone.ink(), fontSize = 11.sp, fontWeight = FontWeight.Medium),
                                    maxLines = 1,
                                )
                            }
                            Spacer(GlanceModifier.height(5.dp))
                            LinearProgressIndicator(
                                progress = barProgress,
                                modifier = GlanceModifier.fillMaxWidth().height(5.dp),
                                color = tone.ink(),
                                backgroundColor = WidgetTone.TRACK.ink(),
                            )
                            Spacer(GlanceModifier.defaultWeight())
                            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                next?.displayGate?.let {
                                    WidgetBadge("${context.getString(R.string.w_gate_short)} $it", WidgetTone.ACCENT)
                                    Spacer(GlanceModifier.width(6.dp))
                                }
                                next?.displayTerminal?.let {
                                    WidgetBadge("${context.getString(R.string.w_term_short)} $it", WidgetTone.MUTED)
                                }
                                Spacer(GlanceModifier.defaultWeight())
                                WidgetChip("↻", GlanceModifier.clickable(actionRunCallback<RefreshWidgetAction>()))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WidgetBadge(text: String, accent: WidgetTone) {
    Box(
        modifier = GlanceModifier.background(WidgetTone.RAISED.ink()).cornerRadius(6.dp)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text,
            style = TextStyle(color = accent.ink(), fontSize = 10.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
    }
}

@Composable
private fun WidgetChip(text: String, modifier: GlanceModifier, highlight: Boolean = false) {
    Box(
        modifier = modifier
            .background((if (highlight) WidgetTone.ACCENT else WidgetTone.RAISED).ink())
            .cornerRadius(8.dp)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = TextStyle(
                color = (if (highlight) WidgetTone.ON_TONE else WidgetTone.TEXT).ink(),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )
    }
}

internal suspend fun updateSkyWidgets(context: Context) {
    SkyGuardFlightWidget().updateAll(context)
    SkyGuardTransferWidget().updateAll(context)
    SkyGuardCoverWidget().updateAll(context)
}
