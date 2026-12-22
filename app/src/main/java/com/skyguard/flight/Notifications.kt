package com.skyguard.flight

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/** Событие по рейсу, о котором стоит уведомить. */
data class FlightChange(val flightId: String, val kind: Kind, val title: String, val text: String) {
    enum class Kind { STATUS, DELAY, DEPARTURE_TIME, GATE, TERMINAL, AIRCRAFT, CONNECTION }
}

/** Сравнивает старое и новое состояние рейсов. Чистая функция — покрыта unit-тестом. */
object FlightChangeDetector {

    fun detect(old: List<TrackedFlight>, new: List<TrackedFlight>, context: Context? = null): List<FlightChange> {
        val oldById = old.associateBy { it.id }
        return new.flatMap { n -> oldById[n.id]?.let { o -> detect(o, n, context) }.orEmpty() }
    }

    fun detect(o: TrackedFlight, n: TrackedFlight, context: Context? = null): List<FlightChange> = buildList {
        val name = n.flightNumber
        val route = listOfNotNull(n.departure?.iata, n.arrival?.iata).joinToString(" → ")
        fun status(status: FlightStatus) = context?.flightStatus(status) ?: status.title

        if (n.status != null && n.status != o.status && n.status != FlightStatus.UNKNOWN) {
            val to = status(n.status)
            val transition = o.status?.let { "${status(it)} → $to" } ?: to
            add(FlightChange(n.id, FlightChange.Kind.STATUS, "$name · $to",
                listOf(route, transition).filter(String::isNotBlank).joinToString(" · ")))
        }

        val departure = n.departure
        val newDelay = departure?.delayMinutes ?: 0
        val oldDelay = o.departure?.delayMinutes ?: 0
        val delayAlert = newDelay >= DELAY_THRESHOLD_MIN &&
            (oldDelay < DELAY_THRESHOLD_MIN || newDelay - oldDelay >= DELAY_THRESHOLD_MIN)
        if (delayAlert) {
            val duration = context?.durationText(newDelay) ?: formatDelay(newDelay)
            val expectedId = if (departure?.actualInstant != null || !departure?.actual.isNullOrBlank()) {
                R.string.notification_actual
            } else R.string.notification_expected
            val time = departure?.departureClock()
            val info = listOfNotNull(
                route.takeIf(String::isNotBlank),
                departure?.scheduledClock()?.let { context?.getString(R.string.notification_planned, it) ?: "по плану $it" },
                time?.let { context?.getString(expectedId, it) ?: it },
            ).joinToString(" · ")
            val title = context?.getString(R.string.notification_delay, name, duration) ?: "$name задерживается на $duration"
            add(FlightChange(n.id, FlightChange.Kind.DELAY, title, info))
        }

        val previous = o.departure
        if (previous != null && departure != null) {
            fun changed(before: java.time.Instant?, after: java.time.Instant?): Boolean =
                before != null && after != null && Math.floorDiv(before.epochSecond, 60L) != Math.floorDiv(after.epochSecond, 60L)
            fun timestamp(point: FlightEndpoint, date: java.time.Instant?, clock: String?): String? {
                val day = date?.let {
                    val zone = point.effectiveTimeZoneId
                    if (zone == null) null else it.atZone(java.time.ZoneId.of(zone)).toLocalDate().toString()
                }
                return clock?.let { listOfNotNull(day?.let { value -> context?.dateText(value) ?: value }, it).joinToString(" ") }
            }
            val planned = changed(previous.scheduledInstant, departure.scheduledInstant)
            val estimated = departure.actualInstant == null &&
                changed(previous.expectedInstant, departure.expectedInstant) && !delayAlert
            val actual = departure.actualInstant != null && previous.actualInstant == null && !delayAlert
            val update = when {
                planned -> {
                    val before = timestamp(previous, previous.scheduledInstant, previous.scheduledClock()).orEmpty()
                    val after = timestamp(departure, departure.scheduledInstant, departure.scheduledClock()).orEmpty()
                    context?.getString(R.string.live_scheduled_changed, before, after) ?: "По расписанию: $before → $after"
                }
                estimated -> {
                    val before = timestamp(previous, previous.expectedInstant, previous.departureClock()).orEmpty()
                    val after = timestamp(departure, departure.expectedInstant, departure.departureClock()).orEmpty()
                    context?.getString(R.string.live_estimated_changed, before, after) ?: "Ожидаемый вылет: $before → $after"
                }
                actual -> {
                    val time = departure.departureClock().orEmpty()
                    context?.getString(R.string.live_actual_departure, time) ?: "Фактический вылет: $time"
                }
                else -> null
            }
            if (update != null) {
                val title = context?.getString(R.string.live_departure_changed, name) ?: "$name · изменилось время вылета"
                add(FlightChange(n.id, FlightChange.Kind.DEPARTURE_TIME, title,
                    listOf(route, update).filter(String::isNotBlank).joinToString(" · ")))
            }
        }

        val oldGate = o.departure?.displayGate
        val newGate = departure?.displayGate
        if (!newGate.isNullOrBlank() && newGate != oldGate) {
            val title = context?.getString(R.string.notification_gate, name, newGate) ?: "$name · выход $newGate"
            val changed = oldGate?.takeIf(String::isNotBlank)?.let {
                context?.getString(R.string.notification_gate_changed, it, newGate) ?: "$it → $newGate"
            }
            add(FlightChange(n.id, FlightChange.Kind.GATE, title, listOfNotNull(route, changed).joinToString(" · ")))
        }

        val oldTerminal = o.departure?.displayTerminal
        val newTerminal = departure?.displayTerminal
        if (!newTerminal.isNullOrBlank() && newTerminal != oldTerminal) {
            val title = context?.getString(R.string.notification_terminal, name, newTerminal)
                ?: "$name · терминал $newTerminal"
            val changed = oldTerminal?.takeIf(String::isNotBlank)?.let {
                context?.getString(R.string.notification_terminal_changed, it, newTerminal) ?: "$it → $newTerminal"
            }
            add(FlightChange(n.id, FlightChange.Kind.TERMINAL, title, listOfNotNull(route, changed).joinToString(" · ")))
        }
    }
}

object SkyGuardNotifications {
    internal const val ACTION_OPEN_FLIGHT = "com.skyguard.flight.ACTION_OPEN_FLIGHT"
    internal const val EXTRA_FLIGHT_ID = "flight_id"
    internal const val ACTION_OPEN_TRIP = "com.skyguard.flight.ACTION_OPEN_TRIP"
    internal const val EXTRA_TRIP_ID = "trip_id"
    private const val CHANNEL_REMINDERS = "skyguard_trip_reminders"
    private const val CHANNEL_FLIGHTS = "skyguard_flights"
    private const val CHANNEL_AIRPORTS = "skyguard_airports"

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_FLIGHTS, context.getString(R.string.channel_flights), NotificationManager.IMPORTANCE_HIGH).apply {
                description = context.getString(R.string.channel_flights_description)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_REMINDERS, context.getString(R.string.trip_reminder_channel), NotificationManager.IMPORTANCE_HIGH).apply {
                description = context.getString(R.string.trip_reminder_channel_summary)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_AIRPORTS, context.getString(R.string.channel_airports), NotificationManager.IMPORTANCE_HIGH).apply {
                description = context.getString(R.string.channel_airports_description)
            }
        )
    }

    internal fun aircraftAssignment(flight: TrackedFlight, context: Context? = null): FlightChange? {
        if (flight.status?.isFinal == true) return null
        val registration = flight.aircraftReg?.takeIf { SkyGuardRepository.normalizeRegKey(it).isNotBlank() } ?: return null
        val age = (context?.localizedAircraftAge(flight) ?: flight.ageLabel)?.takeIf(String::isNotBlank) ?: return null
        return FlightChange(
            flight.id, FlightChange.Kind.AIRCRAFT,
            context?.getString(R.string.notification_aircraft, flight.flightNumber, registration)
                ?: "${flight.flightNumber} · назначен борт $registration",
            listOfNotNull(flight.effectiveAircraftModel, age).joinToString(" · "),
        )
    }

    internal fun postAircraftAssignment(context: Context, change: FlightChange): Boolean =
        post(context, CHANNEL_FLIGHTS, (change.flightId + change.kind.name).hashCode(), change.title, change.text, change.flightId)

    fun notifyFlightChanges(context: Context, changes: List<FlightChange>) {
        flightAlertSummaries(changes).forEach { (flightId, alert) ->
            post(context, CHANNEL_FLIGHTS, ("changes:" + flightId).hashCode(), alert.first, alert.second, flightId)
        }
    }

    fun notifyAirport(context: Context, id: Int, title: String, text: String) =
        post(context, CHANNEL_AIRPORTS, id, title, text)

    internal fun tripReminderAllowed(context: Context): Boolean {
        val manager = NotificationManagerCompat.from(context)
        return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED &&
            manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL_REMINDERS)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    internal fun notifyTripReminder(context: Context, trip: PassengerTrip, reminder: TripReminder): Boolean =
        post(context, CHANNEL_REMINDERS, ("trip_" + reminder.id).hashCode(),
            reminder.kind.title(context), trip.name, tripId = trip.id)

    private fun post(
        context: Context, channel: String, id: Int, title: String, text: String,
        flightId: String? = null, tripId: String? = null,
    ): Boolean {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return false
        ensureChannels(context)
        if (manager.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE) return false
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
        val intent = PendingIntent.getActivity(context, id, destination, PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_plane)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(intent)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .build()
        return runCatching { manager.notify(id, n) }.isSuccess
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
