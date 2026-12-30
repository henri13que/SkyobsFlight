package com.skyguard.flight

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlin.math.abs

/** Проверяет разрешение с учётом Android 10–12 (API 29–32), где runtime POST_NOTIFICATIONS не существует. */
internal fun canPostNotifications(context: Context): Boolean {
    if (Build.VERSION.SDK_INT >= 33 &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) return false
    return NotificationManagerCompat.from(context).areNotificationsEnabled()
}

/** Событие по рейсу, о котором стоит уведомить. */
data class FlightChange(
    val flightId: String,
    val kind: Kind,
    val title: String,
    val text: String,
    val criticalWhenLive: Boolean = false,
) {
    enum class Kind { STATUS, DELAY, DEPARTURE_TIME, GATE, TERMINAL, AIRCRAFT, CONNECTION }
}

/** Сравнивает старое и новое состояние рейсов. Чистая функция — покрыта unit-тестом. */
object FlightChangeDetector {

    fun detect(old: List<TrackedFlight>, new: List<TrackedFlight>, context: Context? = null): List<FlightChange> {
        val oldById = old.associateBy { it.id }
        return new.flatMap { n -> oldById[n.id]?.let { o -> detect(o, n, context) }.orEmpty() }
    }

    private val LEADING_ZERO_RUN = Regex("(?<=^|[A-Z])0+(?=\\d)")
    // Unicode escapes keep source pure ASCII for UiTextTest.
    private val GATE_PREFIX = Regex("^(?:GATE|\\u0412\\u042b\\u0425\\u041e\\u0414|\\u0413\\u0415\\u0419\\u0422)\\s+", RegexOption.IGNORE_CASE)
    private val TERMINAL_PREFIX = Regex("^(?:TERMINAL|TERM\\.?|\\u0422\\u0415\\u0420\\u041c\\u0418\\u041d\\u0410\\u041b|\\u0422\\u0415\\u0420\\u041c\\.?|T)\\s*(?=\\d)", RegexOption.IGNORE_CASE)

    internal fun normalizeGateKey(raw: String?): String = raw.orEmpty()
        .trim().uppercase()
        .replace(GATE_PREFIX, "")
        .replace(Regex("\\s+"), "")
        .replace(LEADING_ZERO_RUN, "")

    internal fun normalizeTerminalKey(raw: String?): String = raw.orEmpty()
        .trim().uppercase()
        .replace(TERMINAL_PREFIX, "")
        .replace(Regex("\\s+"), "")
        .replace(LEADING_ZERO_RUN, "")

    fun detect(o: TrackedFlight, n: TrackedFlight, context: Context? = null): List<FlightChange> = buildList {
        if (o.isDemo || n.isDemo) return@buildList
        if (o.status?.isFinal == true && n.status == o.status) return@buildList

        val name = displayFlightNumber(n.flightNumber)
        val route = listOfNotNull(n.departure?.iata, n.arrival?.iata).joinToString(" → ")
        fun status(status: FlightStatus) = context?.flightStatus(status) ?: status.title

        val initialScheduledHydration = (o.status == null || o.status == FlightStatus.UNKNOWN) && n.status == FlightStatus.EXPECTED
        val statusChanged = n.status != null && n.status != o.status && n.status != FlightStatus.UNKNOWN && !initialScheduledHydration
        if (statusChanged) {
            val to = status(n.status!!)
            val isCritical = n.status == FlightStatus.CANCELED || n.status == FlightStatus.DIVERTED
            add(FlightChange(n.id, FlightChange.Kind.STATUS, "$name · $to", route, criticalWhenLive = isCritical))
        }

        val departure = n.departure
        val newDelay = departure?.delayMinutes ?: 0
        val oldDelay = o.departure?.delayMinutes ?: 0
        // Minor shifts of 10-15 min update the status bar silently; alert only when delay > 15 min.
        val alertDelayThreshold = DELAY_THRESHOLD_MIN + 1
        val delayAlert = n.status != FlightStatus.CANCELED &&
            newDelay >= alertDelayThreshold &&
            (oldDelay < alertDelayThreshold || newDelay - oldDelay >= alertDelayThreshold)
        if (delayAlert) {
            val duration = context?.durationText(newDelay) ?: formatDelay(newDelay)
            val expectedId = if (departure?.actualInstant != null || !departure?.actual.isNullOrBlank()) {
                R.string.notification_actual
            } else R.string.notification_expected
            val time = departure?.departureClock()
            val info = listOfNotNull(
                route.takeIf(String::isNotBlank),
                time?.let { context?.getString(expectedId, it) ?: it },
            ).joinToString(" · ")
            val title = context?.getString(R.string.notification_delay, name, duration) ?: tr("%1\$s · задержан на +%2\$s", "%1\$s · delayed by +%2\$s").format(java.util.Locale.ROOT, name, duration)
            add(FlightChange(n.id, FlightChange.Kind.DELAY, title, info))
        }

        val previous = o.departure
        if (previous != null && departure != null && n.status != FlightStatus.CANCELED) {
            fun changed(before: java.time.Instant?, after: java.time.Instant?, minDiffSec: Long): Boolean =
                before != null && after != null && abs(after.epochSecond - before.epochSecond) >= minDiffSec
            fun timestamp(point: FlightEndpoint, date: java.time.Instant?, clock: String?): String? {
                val day = date?.let {
                    val zone = point.effectiveTimeZoneId
                    if (zone == null) null else it.atZone(java.time.ZoneId.of(zone)).toLocalDate().toString()
                }
                return clock?.let { listOfNotNull(day?.let { value -> context?.dateText(value) ?: value }, it).joinToString(" ") }
            }
            val planned = changed(previous.scheduledInstant, departure.scheduledInstant, 60L)
            // Ignore <= 15 min shifts on estimated departure times; alert only on > 15 min shift.
            val estimated = departure.actualInstant == null &&
                changed(previous.expectedInstant, departure.expectedInstant, 960L) && !delayAlert
            val alreadyNotifiedDeparted = statusChanged && n.status == FlightStatus.DEPARTED
            val actual = departure.actualInstant != null && previous.actualInstant == null && !delayAlert && !alreadyNotifiedDeparted
            val title = when {
                planned -> {
                    val after = timestamp(departure, departure.scheduledInstant, departure.scheduledClock()).orEmpty()
                    context?.getString(R.string.live_departure_time_fact, name, after) ?: tr("%1\$s · вылет %2\$s", "%1\$s · departure %2\$s").format(java.util.Locale.ROOT, name, after)
                }
                estimated -> {
                    val after = timestamp(departure, departure.expectedInstant, departure.departureClock()).orEmpty()
                    context?.getString(R.string.live_departure_time_fact, name, after) ?: tr("%1\$s · вылет %2\$s", "%1\$s · departure %2\$s").format(java.util.Locale.ROOT, name, after)
                }
                actual -> {
                    val time = departure.departureClock().orEmpty()
                    context?.getString(R.string.live_actual_departure_fact, name, time) ?: tr("%1\$s · вылетел %2\$s", "%1\$s · departed %2\$s").format(java.util.Locale.ROOT, name, time)
                }
                else -> null
            }
            if (title != null) {
                add(FlightChange(n.id, FlightChange.Kind.DEPARTURE_TIME, title, route))
            }
        }

        val departureActive = n.status !in setOf(
            FlightStatus.DEPARTED, FlightStatus.EN_ROUTE, FlightStatus.APPROACHING,
            FlightStatus.ARRIVED, FlightStatus.CANCELED,
        ) && o.status?.isFinal != true
        if (departureActive) {
            val oldGate = o.departure?.displayGate
            val newGate = departure?.displayGate
            if (!newGate.isNullOrBlank() && normalizeGateKey(newGate) != normalizeGateKey(oldGate)) {
                val title = context?.getString(R.string.notification_gate, name, newGate) ?: tr("%1\$s · выход %2\$s", "%1\$s · gate %2\$s").format(java.util.Locale.ROOT, name, newGate)
                val changed = oldGate?.takeIf(String::isNotBlank)?.let {
                    context?.getString(R.string.notification_gate_changed, it, newGate) ?: "$it → $newGate"
                }
                add(FlightChange(n.id, FlightChange.Kind.GATE, title, listOfNotNull(route, changed).joinToString(" · ")))
            }

            val oldTerminal = o.departure?.displayTerminal
            val newTerminal = departure?.displayTerminal
            if (!newTerminal.isNullOrBlank() && normalizeTerminalKey(newTerminal) != normalizeTerminalKey(oldTerminal)) {
                val title = context?.getString(R.string.notification_terminal, name, newTerminal)
                    ?: tr("%1\$s · терминал %2\$s", "%1\$s · terminal %2\$s").format(java.util.Locale.ROOT, name, newTerminal)
                val changed = oldTerminal?.takeIf(String::isNotBlank)?.let {
                    context?.getString(R.string.notification_terminal_changed, it, newTerminal) ?: "$it → $newTerminal"
                }
                add(FlightChange(n.id, FlightChange.Kind.TERMINAL, title, listOfNotNull(route, changed).joinToString(" · ")))
            }
        }
    }
}

/** Режим пуш-уведомлений по рейсам. */
enum class FlightAlertMode(val prefValue: String) {
    CRITICAL_ONLY("critical"),
    STATUS_BAR_ONLY("status_bar_only"),
    ALL("all");

    companion object {
        fun fromPref(raw: String?): FlightAlertMode = entries.firstOrNull { it.prefValue == raw } ?: CRITICAL_ONLY
    }
}

object SkyGuardNotifications {
    internal const val ACTION_OPEN_FLIGHT = "com.skyguard.flight.ACTION_OPEN_FLIGHT"
    internal const val EXTRA_FLIGHT_ID = "flight_id"
    internal const val ACTION_OPEN_TRIP = "com.skyguard.flight.ACTION_OPEN_TRIP"
    internal const val EXTRA_TRIP_ID = "trip_id"
    private const val CHANNEL_REMINDERS = "skyguard_trip_reminders"
    private const val CHANNEL_FLIGHTS = "skyguard_flights"
    private const val CHANNEL_FLIGHTS_QUIET = "skyguard_flights_quiet"
    private const val CHANNEL_FLIGHTS_INFO = "skyguard_flights_info"
    private const val CHANNEL_AIRPORTS = "skyguard_airports"
    private const val PREFS_NAME = "skyguard_prefs"
    internal const val KEY_LIVE_STATUS_BAR = "key_live_status_bar"
    internal const val KEY_FLIGHT_ALERT_MODE = "key_flight_alert_mode"
    internal const val KEY_ALERT_VIBRATION = "key_alert_vibration"

    private const val LIVE_ALERT_TIMEOUT_MS = 10L * 60_000L

    internal fun alertMode(context: Context): FlightAlertMode =
        FlightAlertMode.fromPref(context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_FLIGHT_ALERT_MODE, null))

    internal fun vibrationEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_ALERT_VIBRATION, true)

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_FLIGHTS, context.getString(R.string.channel_flights), NotificationManager.IMPORTANCE_HIGH).apply {
                description = context.getString(R.string.channel_flights_description)
                enableVibration(true)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_FLIGHTS_QUIET,
                context.getString(R.string.channel_flights) + " · " + tr("без вибрации", "no vibration"),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.channel_flights_description)
                enableVibration(false)
                vibrationPattern = longArrayOf(0L)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_FLIGHTS_INFO, context.getString(R.string.channel_flights_info), NotificationManager.IMPORTANCE_LOW).apply {
                description = context.getString(R.string.channel_flights_info_description)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_AIRPORTS, context.getString(R.string.channel_airports), NotificationManager.IMPORTANCE_HIGH).apply {
                description = context.getString(R.string.channel_airports_description)
            }
        )
        // Remove retired trip-reminders channel so Settings does not show a dead entry.
        runCatching { nm.deleteNotificationChannel(CHANNEL_REMINDERS) }
    }

    private val AGE_NUMBER_RE = Regex("(\\d+(?:[.,]\\d+)?)")

    internal fun isYoungAircraftAge(ageLabel: String?): Boolean {
        val raw = ageLabel?.trim().orEmpty()
        if (raw.isEmpty()) return false
        val years = AGE_NUMBER_RE.find(raw)?.groupValues?.getOrNull(1)?.replace(',', '.')?.toDoubleOrNull() ?: return false
        return years < 10.0
    }

    internal fun aircraftAssignment(flight: TrackedFlight, context: Context? = null): FlightChange? {
        if (flight.isDemo || flight.status?.isFinal == true) return null
        val registration = flight.aircraftReg?.takeIf { SkyGuardRepository.normalizeRegKey(it).isNotBlank() } ?: return null
        val age = (context?.localizedAircraftAge(flight) ?: flight.ageLabel)?.takeIf(::isYoungAircraftAge) ?: return null
        val name = displayFlightNumber(flight.flightNumber)
        return FlightChange(
            flight.id, FlightChange.Kind.AIRCRAFT,
            context?.getString(R.string.notification_aircraft, name, registration)
                ?: tr("%1\$s · назначен борт %2\$s", "%1\$s · aircraft assigned %2\$s").format(java.util.Locale.ROOT, name, registration),
            listOfNotNull(flight.effectiveAircraftModel, age).joinToString(" · "),
        )
    }

    internal fun postAircraftAssignment(context: Context, change: FlightChange): Boolean =
        post(context, CHANNEL_FLIGHTS_INFO, (change.flightId + change.kind.name).hashCode(), change.title, change.text, change.flightId)

    private fun activeLiveFlightIds(context: Context): Set<String> {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return emptySet()
        return runCatching {
            nm.activeNotifications.mapNotNull { entry ->
                entry.tag?.takeIf { it.startsWith("flight_live:") }?.removePrefix("flight_live:")
            }.toSet()
        }.getOrDefault(emptySet())
    }

    internal fun isCriticalWhenLiveActive(change: FlightChange): Boolean = when (change.kind) {
        FlightChange.Kind.GATE, FlightChange.Kind.TERMINAL, FlightChange.Kind.DELAY, FlightChange.Kind.CONNECTION -> true
        FlightChange.Kind.STATUS -> change.criticalWhenLive
        else -> false
    }

    internal fun shouldPostChange(change: FlightChange, mode: FlightAlertMode, liveActive: Boolean): Boolean = when (mode) {
        FlightAlertMode.STATUS_BAR_ONLY -> false
        FlightAlertMode.ALL -> true
        FlightAlertMode.CRITICAL_ONLY -> !liveActive || isCriticalWhenLiveActive(change)
    }

    fun notifyFlightChanges(context: Context, changes: List<FlightChange>) {
        val mode = alertMode(context)
        if (mode == FlightAlertMode.STATUS_BAR_ONLY) return
        val liveIds = activeLiveFlightIds(context)
        val filtered = changes.filter { change ->
            shouldPostChange(change, mode, change.flightId in liveIds)
        }
        flightAlertSummaries(filtered).forEach { (flightId, alert) ->
            val timeout = if (flightId in liveIds) LIVE_ALERT_TIMEOUT_MS else null
            post(context, CHANNEL_FLIGHTS, ("changes:" + flightId).hashCode(), alert.first, alert.second, flightId, timeoutMs = timeout)
        }
    }

    fun notifyAirport(context: Context, id: Int, title: String, text: String) =
        post(context, CHANNEL_AIRPORTS, id, title, text)

    fun notifyAirportInfo(context: Context, id: Int, title: String, text: String) =
        post(context, CHANNEL_FLIGHTS_INFO, id, title, text)

    internal fun tripReminderAllowed(context: Context): Boolean = canPostNotifications(context)

    internal fun notifyTripReminder(context: Context, trip: PassengerTrip, reminder: TripReminder): Boolean =
        post(context, CHANNEL_FLIGHTS_INFO, ("trip_" + reminder.id).hashCode(),
            reminder.kind.title(context), trip.name, tripId = trip.id)

    private fun post(
        context: Context, channel: String, id: Int, title: String, text: String,
        flightId: String? = null, tripId: String? = null, timeoutMs: Long? = null,
    ): Boolean {
        if (!canPostNotifications(context)) return false
        val manager = NotificationManagerCompat.from(context)
        ensureChannels(context)
        val vibrate = vibrationEnabled(context)
        val effectiveChannel = if (channel == CHANNEL_FLIGHTS && !vibrate) CHANNEL_FLIGHTS_QUIET else channel
        if (manager.getNotificationChannel(effectiveChannel)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        val destination = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (flightId != null) {
            destination.action = ACTION_OPEN_FLIGHT
            destination.identifier = flightId
            destination.putExtra(EXTRA_FLIGHT_ID, flightId)
        } else if (tripId != null) {
            destination.action = ACTION_OPEN_TRIP
            destination.identifier = "trip_$tripId"
            destination.putExtra(EXTRA_TRIP_ID, tripId)
        }
        val intent = PendingIntent.getActivity(
            context, id, destination,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val quiet = effectiveChannel == CHANNEL_FLIGHTS_INFO
        val builder = NotificationCompat.Builder(context, effectiveChannel)
            .setSmallIcon(R.drawable.ic_stat_skyobs)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setGroup(effectiveChannel)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(if (quiet) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_HIGH)
            .setSilent(quiet)
            .setContentIntent(intent)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
        if (!quiet && vibrate) builder.setDefaults(NotificationCompat.DEFAULT_VIBRATE)
        else if (!quiet) builder.setVibrate(longArrayOf(0L))
        if (timeoutMs != null && timeoutMs > 0L) builder.setTimeoutAfter(timeoutMs)
        return runCatching { manager.notify(id, builder.build()) }.isSuccess
    }
}

// One expandable alert per flight per refresh, with connection and gate changes first.
internal fun flightAlertSummaries(changes: List<FlightChange>): Map<String, Pair<String, String>> =
    changes.groupBy { it.flightId }.mapValues { (_, events) ->
        val ordered = events.distinct().sortedBy {
            when (it.kind) {
                FlightChange.Kind.CONNECTION -> 0
                FlightChange.Kind.GATE, FlightChange.Kind.TERMINAL -> 1
                else -> 2
            }
        }
        val title = ordered.first().title
        val seen = mutableSetOf(title)
        val body = ordered.mapNotNull { event ->
            val parts = (listOf(event.title) + event.text.split(" · ")).filter { it.isNotBlank() && seen.add(it) }
            parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
        }.joinToString("\n")
        title to body
    }
