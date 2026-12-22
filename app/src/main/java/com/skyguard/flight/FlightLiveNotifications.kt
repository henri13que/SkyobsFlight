package com.skyguard.flight

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.glance.appwidget.updateAll
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class FlightLiveWindow(val offerPass: Boolean, val promote: Boolean, val expiresAt: Long)

internal fun TrackedFlight.liveWindow(now: Long): FlightLiveWindow? {
    if (status?.isFinal == true || hasLandedAtDestination(now)) return null
    val expected = departure?.expectedInstant?.toEpochMilli()
    val departed = hasDeparted(now)
    if (!departed && (expected == null || now < expected - TimeUnit.HOURS.toMillis(3))) return null
    val start = departure?.actualInstant?.toEpochMilli() ?: expected
    val end = arrival?.expectedInstant?.toEpochMilli() ?: start?.plus(TimeUnit.HOURS.toMillis(12))
    val latest = maxOf(end ?: 0L, start ?: 0L, statusUpdatedAt.takeIf { departed } ?: 0L)
        .takeIf { it > 0 } ?: return null
    val expiresAt = latest + TimeUnit.HOURS.toMillis(2)
    if (now >= expiresAt) return null
    val waiting = status == FlightStatus.CHECK_IN || status == FlightStatus.BOARDING ||
        status == FlightStatus.GATE_CLOSED || status == FlightStatus.DELAYED
    val offerPass = !departed && expected != null && (now < expected || waiting)
    return FlightLiveWindow(offerPass, departed || status == FlightStatus.BOARDING || status == FlightStatus.GATE_CLOSED, expiresAt)
}

internal data class FlightPassShortcut(val passId: String, val segment: Int)

internal fun TrackedFlight.livePassShortcut(passes: List<BoardingPass>): FlightPassShortcut? = passes.asSequence()
    .flatMap { pass ->
        (0 until (pass.segments?.size?.coerceAtLeast(1) ?: 1)).asSequence().mapNotNull { segment ->
            if (matchesBoardingPass(pass.forSegment(segment))) FlightPassShortcut(pass.id, segment) else null
        }
    }.take(2).toList().singleOrNull()

internal object FlightLiveNotifications {
    private const val CHANNEL = "skyguard_flight_live"
    const val ACTION_OPEN_PASS = "com.skyguard.flight.ACTION_OPEN_PASS_FROM_LIVE"
    const val EXTRA_PASS_ID = "boarding_pass_id"
    const val EXTRA_SEGMENT = "boarding_pass_segment"
    private const val TAG_PREFIX = "flight_live:"
    private const val NOTIFICATION_ID = 1
    private val syncMutex = Mutex()

    @SuppressLint("MissingPermission")
    suspend fun sync(context: Context, repository: SkyGuardRepository) = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return@withLock
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED || !manager.areNotificationsEnabled()
            ) return@withLock
            manager.createNotificationChannel(NotificationChannel(
                CHANNEL, context.getString(R.string.live_channel_name), NotificationManager.IMPORTANCE_LOW,
            ).apply { description = context.getString(R.string.live_channel_description) })
            if (manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return@withLock
            val now = System.currentTimeMillis()
            val windows = repository.getSavedFlights().mapNotNull { flight -> flight.liveWindow(now)?.let { flight to it } }
            val passes = if (windows.any { it.second.offerPass }) repository.getSavedBoardingPasses() else emptyList()
            val desired = windows.mapTo(mutableSetOf()) { (flight, _) -> TAG_PREFIX + flight.id }
            manager.activeNotifications.filter { entry ->
                entry.tag?.let { it.startsWith(TAG_PREFIX) && it !in desired } == true
            }.forEach { manager.cancel(it.tag, it.id) }
            for ((flight, window) in windows) {
                val shortcut = if (window.offerPass) flight.livePassShortcut(passes) else null
                val notification = build(context, flight, window, shortcut, now)
                runCatching { manager.notify(TAG_PREFIX + flight.id, NOTIFICATION_ID, notification) }
            }
        }
    }

    private fun build(context: Context, flight: TrackedFlight, window: FlightLiveWindow, pass: FlightPassShortcut?, now: Long): Notification {
        val route = listOfNotNull(flight.departure.airportKey(), flight.arrival.airportKey()).joinToString(" → ")
        val progress = flightProgress(flight, now)
        val percentage = (progress.fraction * 100).toInt()
        val departed = flight.hasDeparted(now)
        val remaining = flight.journeyRemaining(now)
        val eta = flight.arrival?.expectedInstant?.toEpochMilli()?.takeIf { departed && it > now }
        val arrivingSoon = remaining?.minutes?.let { it <= 45 } == true
        val stageIcon = when {
            arrivingSoon -> R.drawable.ic_stat_landing
            departed -> R.drawable.ic_stat_cruise
            else -> R.drawable.ic_stat_gate
        }
        val detail = if (departed) {
            listOfNotNull(
                flight.arrival?.departureClock()?.let { context.getString(R.string.widget_arrival, it) },
                remaining?.km?.let { context.getString(if (remaining.estimated) R.string.approx322 else R.string.to_airport322, it) },
                flight.arrival?.displayTerminal?.takeIf { arrivingSoon }?.let { context.getString(R.string.ui_arr_terminal) + " " + it },
                if (eta == null) context.flightStatus(flight.status, flight.statusRaw) else null,
            ).joinToString(" · ")
        } else {
            listOfNotNull(
                context.flightStatus(flight.status, flight.statusRaw) ?: context.progressText(progress),
                flight.departure?.departureClock()?.let { context.getString(R.string.widget_departure, it) },
                flight.departure?.displayGate?.let {
                    context.getString(R.string.widget_gate, context.airportAssignmentValue(it, flight.departure?.gateEvidence, now))
                },
            ).distinct().joinToString(" · ")
        }
        val builder = Notification.Builder(context, CHANNEL)
            .setSmallIcon(stageIcon)
            .setContentTitle(listOf(flight.flightNumber, route).filter(String::isNotBlank).joinToString(" · "))
            .setContentText(detail)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setLocalOnly(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setTimeoutAfter((window.expiresAt - now).coerceAtLeast(1))
            .setContentIntent(flightPendingIntent(context, flight.id))
        if (eta != null) {
            // Android renders the countdown locally. Never put a fixed countdown in the chip.
            builder.setWhen(eta).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
        }
        if (pass != null) {
            val action = Notification.Action.Builder(
                android.graphics.drawable.Icon.createWithResource(context, R.drawable.ic_stat_plane),
                context.getString(R.string.live_open_pass), flightPendingIntent(context, flight.id, pass),
            )
            builder.addAction(action.setAuthenticationRequired(true).build())
        }
        if (Build.VERSION.SDK_INT >= 36) {
            builder.setStyle(Notification.ProgressStyle().setProgress(percentage))
            if (window.promote) {
                if (eta == null) {
                    val gate = flight.departure?.displayGate?.takeIf { !departed }
                    builder.setShortCriticalText(gate?.let { context.getString(R.string.widget_gate, it) }
                        ?.takeIf { it.length <= 7 } ?: flight.flightNumber)
                }
                if (Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1) {
                    builder.setRequestPromotedOngoing(true)
                }
            }
        } else {
            builder.setProgress(100, percentage, false)
        }
        return builder.build()
    }

    private fun flightPendingIntent(context: Context, flightId: String, pass: FlightPassShortcut? = null): PendingIntent {
        val destination = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(SkyGuardNotifications.EXTRA_FLIGHT_ID, flightId)
        if (pass == null) {
            destination.action = SkyGuardNotifications.ACTION_OPEN_FLIGHT
            destination.identifier = "live:$flightId"
        } else {
            destination.action = ACTION_OPEN_PASS
            destination.identifier = "live-pass:$flightId"
            destination.putExtra(EXTRA_PASS_ID, pass.passId)
            destination.putExtra(EXTRA_SEGMENT, pass.segment)
        }
        return PendingIntent.getActivity(context, 0, destination, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}

class FlightLiveWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        FlightLiveNotifications.sync(applicationContext, SkyGuardRepository(applicationContext))
        updateSkyWidgets(applicationContext)
        return Result.success()
    }
}
