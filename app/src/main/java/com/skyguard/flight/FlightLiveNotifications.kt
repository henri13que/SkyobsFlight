package com.skyguard.flight

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class FlightLiveWindow(
    val offerPass: Boolean,
    val promote: Boolean,
    val expiresAt: Long,
    val postArrival: Boolean = false,
)

internal enum class PreDepartureLivePhase { BEFORE_BOARDING, BOARDING, BEFORE_DEPARTURE, AWAITING_DEPARTURE }

internal data class PreDepartureLiveState(
    val phase: PreDepartureLivePhase,
    val countdownTargetMs: Long?,
    val nextPhaseBoundaryMs: Long? = countdownTargetMs,
)

internal fun TrackedFlight.preDepartureLiveState(now: Long): PreDepartureLiveState {
    val expected = departure?.expectedInstant?.toEpochMilli()
        ?: return PreDepartureLiveState(PreDepartureLivePhase.AWAITING_DEPARTURE, null, null)
    val boardingStart = expected - TimeUnit.MINUTES.toMillis(40)
    val boardingEnd = expected - TimeUnit.MINUTES.toMillis(20)
    val freshLiveStatus = statusUpdatedAt == null || (now - statusUpdatedAt) in 0L..TimeUnit.HOURS.toMillis(3)
    return when {
        now >= expected -> PreDepartureLiveState(PreDepartureLivePhase.AWAITING_DEPARTURE, null, null)
        // B-09: Confirmed live status takes priority over estimated -20m / -40m schedule cutoffs.
        freshLiveStatus && status == FlightStatus.GATE_CLOSED ->
            PreDepartureLiveState(PreDepartureLivePhase.BEFORE_DEPARTURE, expected, expected)
        freshLiveStatus && status == FlightStatus.BOARDING ->
            PreDepartureLiveState(PreDepartureLivePhase.BOARDING, expected, expected)
        now >= boardingEnd -> PreDepartureLiveState(PreDepartureLivePhase.BEFORE_DEPARTURE, expected, expected)
        // B-08: Countdown targets departure, while the next phase alarm must fire at T-20m (boardingEnd).
        now >= boardingStart -> PreDepartureLiveState(PreDepartureLivePhase.BOARDING, expected, boardingEnd)
        else -> PreDepartureLiveState(PreDepartureLivePhase.BEFORE_BOARDING, boardingStart, boardingStart)
    }
}

internal fun nextPhaseAlarmBoundaryMs(
    windows: List<Pair<TrackedFlight, FlightLiveWindow>>,
    now: Long,
): Long? = windows.flatMap { (flight, window) ->
    val preState = if (!flight.hasDeparted(now)) flight.preDepartureLiveState(now) else null
    listOfNotNull(
        window.expiresAt.takeIf { it > now },
        flight.arrival?.expectedInstant?.toEpochMilli()?.takeIf { it > now },
        preState?.nextPhaseBoundaryMs?.takeIf { it > now },
        preState?.countdownTargetMs?.takeIf { it > now },
    )
}.minOrNull()

internal data class LiveTimelineGeometry(
    val preBoardingLen: Int,
    val boardingLen: Int,
    val flightLen: Int,
    val postArrivalLen: Int,
    val boardingPoint: Int?,
    val departurePoint: Int,
    val arrivalPoint: Int,
    val progress: Int,
    val total: Int,
    val zoomedPreDeparture: Boolean,
)

/**
 * Chronological, flight-duration-proportional timeline for Android Live Updates (`Notification.ProgressStyle`).
 *
 * - Before boarding: suitcase icon moves steadily right from `0` to `boardingPoint` as boarding approaches.
 * - Boarding window: ticket micro-symbol crosses `boardingPoint -> departurePoint`.
 * - In flight: aircraft crosses `departurePoint -> arrivalPoint` proportional to real flight duration.
 * - Post-arrival (35 min): short tail `arrivalPoint -> total` for baggage collection.
 *
 * On short flights (e.g. 1h), the 3h airport phase is naturally longer than the flight.
 * On long-haul flights (e.g. 12h), before departure we gently zoom into the airport phase so the moving
 * suitcase and boarding tick remain clearly legible; once airborne, true chronological proportions apply
 * and the boarding tick is omitted if it would crowd the departure tick.
 */
internal fun computeLiveTimeline(
    flight: TrackedFlight,
    now: Long,
    preWindowMinutes: Long = 180L,
    postArrivalMinutes: Long = 35L,
): LiveTimelineGeometry {
    val totalUnits = 1000
    val depMs = flight.departure?.expectedInstant?.toEpochMilli()
    val arrMs = flight.arrival?.expectedInstant?.toEpochMilli()
    if (depMs == null || arrMs == null || arrMs <= depMs) {
        val pct = (flightProgress(flight, now).fraction * totalUnits).toInt().coerceIn(0, totalUnits)
        return LiveTimelineGeometry(
            preBoardingLen = 150,
            boardingLen = 50,
            flightLen = 700,
            postArrivalLen = 100,
            boardingPoint = 150,
            departurePoint = 200,
            arrivalPoint = 900,
            progress = pct,
            total = totalUnits,
            zoomedPreDeparture = false,
        )
    }

    val departed = flight.hasDeparted(now) || flight.status == FlightStatus.ARRIVED || flight.status == FlightStatus.EN_ROUTE
    val preMin = preWindowMinutes.coerceAtLeast(60L)
    val preState = flight.preDepartureLiveState(now)
    val rawBoardMs = if (preState.phase == PreDepartureLivePhase.BEFORE_BOARDING) {
        preState.countdownTargetMs ?: (depMs - TimeUnit.MINUTES.toMillis(40))
    } else {
        depMs - TimeUnit.MINUTES.toMillis(40)
    }
    val boardingLeadMin = ((depMs - rawBoardMs) / 60_000L).coerceIn(15L, (preMin - 15L).coerceAtLeast(20L))
    val preBoardMin = (preMin - boardingLeadMin).coerceAtLeast(15L)
    val actualFlightMin = ((arrMs - depMs) / 60_000L).coerceAtLeast(30L)
    val postMin = postArrivalMinutes.coerceAtLeast(15L)

    // Before departure on long-haul (>5h), zoom the airport portion by capping displayed flight weight to 240 min
    // so the suitcase glide and boarding tick stay readable; once airborne, show full chronological proportions.
    val zoomed = !departed && actualFlightMin > 300L
    val displayFlightMin = if (zoomed) 240L else actualFlightMin
    val totalMin = (preBoardMin + boardingLeadMin + displayFlightMin + postMin).toDouble()

    var preBoardLen = ((preBoardMin / totalMin) * totalUnits).toInt().coerceAtLeast(10)
    var boardLen = ((boardingLeadMin / totalMin) * totalUnits).toInt().coerceAtLeast(10)
    var postLen = ((postMin / totalMin) * totalUnits).toInt().coerceAtLeast(15)
    var flightLen = (totalUnits - preBoardLen - boardLen - postLen).coerceAtLeast(40)
    // Normalize exact sum == totalUnits
    val diff = totalUnits - (preBoardLen + boardLen + flightLen + postLen)
    flightLen += diff

    val depPoint = preBoardLen + boardLen
    val arrPoint = depPoint + flightLen
    // Omit boarding tick if boarding segment is too narrow (< 55 / 1000 = 5.5%) to avoid crowding departure tick
    val showBoardingTick = boardLen >= 55
    val boardingPoint = if (showBoardingTick) preBoardLen else null

    val startMs = depMs - TimeUnit.MINUTES.toMillis(preMin)
    val boardMs = depMs - TimeUnit.MINUTES.toMillis(boardingLeadMin)
    val endMs = arrMs + TimeUnit.MINUTES.toMillis(postMin)

    val progress = when {
        now <= startMs -> 0
        !departed && flight.status == FlightStatus.BOARDING && now < boardMs -> preBoardLen
        !departed && now < boardMs -> {
            val f = (now - startMs).toDouble() / (boardMs - startMs).coerceAtLeast(1L).toDouble()
            (f * preBoardLen).toInt().coerceIn(0, preBoardLen)
        }
        !departed -> {
            val f = (now - boardMs).toDouble() / (depMs - boardMs).coerceAtLeast(1L).toDouble()
            (preBoardLen + (f * boardLen).toInt()).coerceIn(preBoardLen, depPoint)
        }
        now < arrMs -> {
            val f = flightProgress(flight, now).fraction.toDouble().coerceIn(0.0, 1.0)
            (depPoint + (f * flightLen).toInt()).coerceIn(depPoint, arrPoint)
        }
        now < endMs -> {
            val f = (now - arrMs).toDouble() / (endMs - arrMs).coerceAtLeast(1L).toDouble()
            (arrPoint + (f * postLen).toInt()).coerceIn(arrPoint, totalUnits)
        }
        else -> totalUnits
    }

    return LiveTimelineGeometry(
        preBoardingLen = preBoardLen,
        boardingLen = boardLen,
        flightLen = flightLen,
        postArrivalLen = postLen,
        boardingPoint = boardingPoint,
        departurePoint = depPoint,
        arrivalPoint = arrPoint,
        progress = progress,
        total = totalUnits,
        zoomedPreDeparture = zoomed,
    )
}

internal fun liveCountdownHeaderLabel(
    departed: Boolean,
    hasEta: Boolean,
    preState: PreDepartureLiveState?,
    hasDepTarget: Boolean,
): String? = when {
    departed && hasEta -> tr("До прилёта", "Until arrival")
    !departed && hasDepTarget -> when (preState?.phase) {
        PreDepartureLivePhase.BEFORE_BOARDING -> tr("До начала посадки", "Until boarding starts")
        PreDepartureLivePhase.BOARDING -> tr("Посадка", "Boarding") + " · " + tr("До вылета", "Until departure")
        PreDepartureLivePhase.BEFORE_DEPARTURE -> tr("До вылета", "Until departure")
        PreDepartureLivePhase.AWAITING_DEPARTURE, null -> null
    }
    else -> null
}

internal fun TrackedFlight.liveWindow(now: Long): FlightLiveWindow? {
    if (isDemo || status == FlightStatus.CANCELED || status == FlightStatus.DIVERTED) return null
    if (status == FlightStatus.ARRIVED || hasLandedAtDestination(now)) {
        val expectedArr = arrival?.expectedInstant?.toEpochMilli()
        // B-07: Prefer confirmed landing anchors (actualUtc, touchdownUtc, atGateUtc, persisted arrivalAnchor)
        // without clamping them to ETA+30m, so genuine late landings keep their full 35-min post-arrival window.
        val confirmedAnchor = arrival?.actualInstant?.toEpochMilli()?.takeIf { it > 0L }
            ?: sourceUtc(touchdownUtc, now)
            ?: sourceUtc(atGateUtc, now)
            ?: arrivalAnchor?.takeIf { it > 0L }
        val landedAt = confirmedAnchor
            ?: statusUpdatedAt?.takeIf { it > 0L }?.let { updated ->
                when {
                    expectedArr == null -> updated
                    // Honor genuine late landings up to 2h after ETA even without actualUtc,
                    // while still preventing stale 3h+ ARRIVED snapshots from resurrecting an expired bar.
                    updated <= expectedArr + TimeUnit.HOURS.toMillis(2) -> updated
                    else -> null
                }
            }
        if (landedAt != null) {
            val postExpiry = landedAt + TimeUnit.MINUTES.toMillis(35)
            if (now in landedAt until postExpiry) {
                return FlightLiveWindow(offerPass = false, promote = false, expiresAt = postExpiry, postArrival = true)
            }
        }
        return null
    }
    if (status?.isFinal == true) return null
    val expected = departure?.expectedInstant?.toEpochMilli()
    val departed = hasDeparted(now)
    if (!departed && (expected == null || now < expected - TimeUnit.HOURS.toMillis(3))) return null
    val start = departure?.actualInstant?.toEpochMilli() ?: expected
    val end = arrival?.expectedInstant?.toEpochMilli() ?: start?.plus(TimeUnit.HOURS.toMillis(12))
    val anchor = maxOf(end ?: 0L, start ?: 0L).takeIf { it > 0 } ?: return null
    val freshAirborne = live?.let {
        !it.receiverArea && it.onGround == false && now - it.fetchedAt in 0..TimeUnit.MINUTES.toMillis(5)
    } == true
    val graceMs = when {
        freshAirborne -> TimeUnit.HOURS.toMillis(2)
        departed -> TimeUnit.MINUTES.toMillis(35)
        else -> TimeUnit.MINUTES.toMillis(15)
    }
    val expiresAt = anchor + graceMs
    if (now >= expiresAt) return null
    val pastExpectedArrival = end != null && now >= end
    val promote = !pastExpectedArrival || freshAirborne
    val waiting = status == FlightStatus.CHECK_IN || status == FlightStatus.BOARDING ||
        status == FlightStatus.GATE_CLOSED || status == FlightStatus.DELAYED
    val offerPass = !departed && expected != null && (now < expected || waiting)
    // Promote live status bar across the 3-hour pre-departure window and active flight;
    // drop promotion once expected arrival has passed without fresh airborne telemetry.
    return FlightLiveWindow(offerPass, promote, expiresAt)
}

internal data class FlightPassShortcut(val passId: String, val segment: Int)

internal fun TrackedFlight.livePassShortcut(passes: List<BoardingPass>): FlightPassShortcut? = passes.asSequence()
    .flatMap { pass ->
        (0 until (pass.segments?.size?.coerceAtLeast(1) ?: 1)).asSequence().mapNotNull { segment ->
            if (matchesBoardingPass(pass.forSegment(segment))) FlightPassShortcut(pass.id, segment) else null
        }
    }.take(2).toList().singleOrNull()

internal fun formatLiveSeatBadge(seat: String, aircraftModel: String?): String {
    val clean = seat.trim().uppercase().trimStart('0').ifBlank { seat.trim() }
    return if (SeatHint.isConfirmedWindowSeat(clean, aircraftModel)) "\uD83D\uDCBA\uD83E\uDE9F $clean" else "\uD83D\uDCBA $clean"
}

internal fun formatLiveChipText(gate: String?, depClock: String?, displayNum: String, departed: Boolean): String {
    if (!departed) {
        val cleanGate = gate?.trim()?.takeIf(String::isNotEmpty)
        if (cleanGate != null && cleanGate.length <= 7) return cleanGate
        val cleanClock = depClock?.trim()?.takeIf { it.isNotEmpty() && it.length <= 7 }
        if (cleanClock != null) return cleanClock
    }
    return displayNum.take(7)
}

internal fun hasNearTermLiveFlight(flights: List<TrackedFlight>, now: Long): Boolean {
    val sixHours = TimeUnit.HOURS.toMillis(6)
    return flights.any { f ->
        if (f.isDemo || f.status?.isFinal == true || f.hasLandedAtDestination(now)) return@any false
        if (f.liveWindow(now) != null) return@any true
        val exp = f.departure?.expectedInstant?.toEpochMilli() ?: return@any false
        exp in now..(now + sixHours)
    }
}

internal data class NextConnectionInfo(
    val flightNumber: String,
    val gapMinutes: Long,
    val isTight: Boolean,
    val nextGate: String? = null,
    val nextTerminal: String? = null,
    val nextStatus: FlightStatus? = null,
    val flightId: String? = null,
)

internal fun liveConnectionSignature(nextConn: NextConnectionInfo?): String =
    if (nextConn == null) "" else listOf(
        nextConn.flightId.orEmpty(),
        nextConn.flightNumber,
        nextConn.gapMinutes.toString(),
        nextConn.isTight.toString(),
        nextConn.nextGate.orEmpty(),
        nextConn.nextTerminal.orEmpty(),
        nextConn.nextStatus?.name.orEmpty(),
    ).joinToString(":")

internal fun findNextConnection(
    flight: TrackedFlight,
    allFlights: List<TrackedFlight>,
    detachedIds: Set<String> = emptySet(),
): NextConnectionInfo? {
    if (flight.id in detachedIds) return null
    val arrCode = flight.arrival.airportKey() ?: return null
    val arrMs = flight.arrival?.expectedInstant?.toEpochMilli() ?: return null
    val next = allFlights.asSequence()
        .filter { it.id != flight.id && it.id !in detachedIds && !it.isDemo && it.status != FlightStatus.CANCELED }
        .filter { it.departure.airportKey() == arrCode }
        .mapNotNull { candidate ->
            val depMs = candidate.departure?.expectedInstant?.toEpochMilli() ?: return@mapNotNull null
            val gapMin = (depMs - arrMs) / 60_000L
            if (gapMin in 20L..720L) candidate to gapMin else null
        }
        .minByOrNull { it.second } ?: return null
    return NextConnectionInfo(
        flightNumber = displayFlightNumber(next.first.flightNumber),
        gapMinutes = next.second,
        isTight = next.second < 60L,
        nextGate = next.first.departure?.displayGate?.takeIf(String::isNotBlank),
        nextTerminal = next.first.departure?.displayTerminal?.takeIf(String::isNotBlank),
        nextStatus = next.first.status,
        flightId = next.first.id,
    )
}

internal fun arrivalTzDeltaLabel(flight: TrackedFlight): String? {
    val depZone = flight.departure?.effectiveTimeZoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: return null
    val arrZone = flight.arrival?.effectiveTimeZoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: return null
    val instant = flight.arrival?.expectedInstant ?: flight.departure?.expectedInstant ?: return null
    val diffSec = arrZone.rules.getOffset(instant).totalSeconds - depZone.rules.getOffset(instant).totalSeconds
    if (diffSec == 0) return null
    val hours = diffSec / 3600
    val remMin = kotlin.math.abs((diffSec % 3600) / 60)
    val sign = if (diffSec > 0) "+" else "-"
    val absH = kotlin.math.abs(hours)
    return if (remMin == 0) "($sign$absH" + tr("ч", "h") + ")" else "($sign$absH:${"%02d".format(remMin)})"
}

internal fun gateCloseClock(flight: TrackedFlight, now: Long): String? {
    val depInstant = flight.departure?.expectedInstant ?: return null
    val diffMin = (depInstant.toEpochMilli() - now) / 60_000L
    if (diffMin !in 15L..60L) return null
    val zone = flight.departure?.effectiveTimeZoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: return null
    val closeAt = depInstant.minusSeconds(20L * 60L).atZone(zone).toLocalTime()
    return "%02d:%02d".format(closeAt.hour, closeAt.minute)
}

internal fun incomingAircraftDelayLabel(flight: TrackedFlight, inbound: InboundAircraftLeg?): String? {
    if (inbound == null || inbound.actual) return null
    val clock = inbound.arrivalClock?.takeIf(String::isNotBlank) ?: return null
    val tightTurnaround = inbound.turnaroundMinutes != null && inbound.turnaroundMinutes < 45L
    if (inbound.status != FlightStatus.DELAYED && !tightTurnaround) return null
    return tr("Борт прилетит в %1\$s", "Aircraft arrives at %1\$s").format(java.util.Locale.ROOT, clock)
}

internal object FlightLiveNotifications {
    private const val CHANNEL = "skyguard_flight_live"
    internal const val LIVE_WORK_NAME = "SkyGuardFlightLiveWork"
    const val ACTION_OPEN_PASS = "com.skyguard.flight.ACTION_OPEN_PASS_FROM_LIVE"
    const val ACTION_REFRESH_LIVE = "com.skyguard.flight.ACTION_REFRESH_LIVE"
    const val ACTION_PHASE_TICK = "com.skyguard.flight.ACTION_PHASE_TICK_LIVE"
    const val EXTRA_PASS_ID = "boarding_pass_id"
    const val EXTRA_SEGMENT = "boarding_pass_segment"
    private const val TAG_PREFIX = "flight_live:"
    private const val NOTIFICATION_ID = 1
    private const val PHASE_ALARM_REQUEST_CODE = 7410
    private val syncMutex = Mutex()
    private val lastSignatureByTag = mutableMapOf<String, String>()

    internal fun syncLiveWorkerSchedule(
        context: Context,
        flights: List<TrackedFlight>,
        now: Long = System.currentTimeMillis(),
        liveEnabled: Boolean = true,
        notificationsAllowed: Boolean = canPostNotifications(context),
    ) {
        val wm = runCatching { WorkManager.getInstance(context) }.getOrNull() ?: return
        if (liveEnabled && notificationsAllowed && hasNearTermLiveFlight(flights, now)) {
            wm.enqueueUniquePeriodicWork(
                LIVE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<FlightLiveWorker>(15, TimeUnit.MINUTES).build(),
            )
        } else {
            wm.cancelUniqueWork(LIVE_WORK_NAME)
            schedulePhaseBoundaryAlarm(context, null)
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun sync(context: Context, repository: SkyGuardRepository) = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            val now = System.currentTimeMillis()
            val online = context.hasFlightInternet()
            val weatherEnabled = AppModule.WEATHER in AppModules.observe(context).value
            val liveEnabled = repository.getLiveStatusBarEnabled()
            val notificationsAllowed = canPostNotifications(context)
            val savedFlights = if (liveEnabled) repository.getSavedFlights() else emptyList()
            syncLiveWorkerSchedule(context, savedFlights, now, liveEnabled, notificationsAllowed)
            val manager = context.getSystemService(NotificationManager::class.java) ?: return@withLock
            if (!notificationsAllowed) {
                LiveConnectivity.watch(context, false)
                LiveChipRotation.clear()
                lastSignatureByTag.clear()
                schedulePhaseBoundaryAlarm(context, null)
                return@withLock
            }
            val windows = if (liveEnabled) savedFlights.mapNotNull { flight -> flight.liveWindow(now)?.let { flight to it } } else emptyList()
            LiveConnectivity.watch(context, windows.isNotEmpty())
            val activeTags = manager.activeNotifications.mapNotNull { it.tag?.takeIf { tag -> tag.startsWith(TAG_PREFIX) } }.toSet()
            if (windows.isEmpty() && activeTags.isEmpty()) {
                LiveChipRotation.clear()
                lastSignatureByTag.clear()
                schedulePhaseBoundaryAlarm(context, null)
                return@withLock
            }
            manager.createNotificationChannel(NotificationChannel(
                CHANNEL, context.getString(R.string.live_channel_name), NotificationManager.IMPORTANCE_LOW,
            ).apply { description = context.getString(R.string.live_channel_description) })
            if (manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) {
                LiveConnectivity.watch(context, false)
                LiveChipRotation.clear()
                lastSignatureByTag.clear()
                syncLiveWorkerSchedule(context, emptyList(), now, liveEnabled = false, notificationsAllowed = false)
                return@withLock
            }
            val detachedIds = runCatching { ManualTripGroupStore.load(context).detachedIds }.getOrDefault(emptySet())
            val passes = if (windows.any { it.second.offerPass }) repository.getSavedBoardingPasses() else emptyList()
            val useMetricStyle = repository.getLiveMetricStyle()
            val desired = windows.mapTo(mutableSetOf()) { (flight, _) -> TAG_PREFIX + flight.id }
            manager.activeNotifications.filter { entry ->
                entry.tag?.let { it.startsWith(TAG_PREFIX) && it !in desired } == true
            }.forEach {
                it.tag?.let(LiveChipRotation::cancel)
                manager.cancel(it.tag, it.id)
                lastSignatureByTag.remove(it.tag)
            }
            lastSignatureByTag.keys.retainAll(desired)
            for ((flight, window) in windows) {
                val tag = TAG_PREFIX + flight.id
                val shortcut = if (window.offerPass) flight.livePassShortcut(passes) else null
                val passSeat = shortcut?.let { sc ->
                    val rec = passes.firstOrNull { it.id == sc.passId }
                    (rec?.segments?.getOrNull(sc.segment)?.seat ?: rec?.seat)
                        ?.trim()?.trimStart('0')?.takeIf { it.isNotBlank() && it != "-" }
                }
                val timeline = computeLiveTimeline(flight, now)
                val progressBucket = timeline.progress / 10
                val prePhase = if (flight.hasDeparted(now)) null else flight.preDepartureLiveState(now).phase
                val nextConn = if (flight.hasDeparted(now)) findNextConnection(flight, savedFlights, detachedIds) else null
                val depFavt = if (!flight.hasDeparted(now)) repository.cachedFavtRestriction(flight.departure.airportKey()) else null
                val gateClose = if (!flight.hasDeparted(now)) gateCloseClock(flight, now) else null
                val incomingDelay = if (!flight.hasDeparted(now)) {
                    incomingAircraftDelayLabel(flight, repository.cachedInboundAircraftLeg(flight, now))
                } else null
                val seatChip = boardingSeatChip(flight.departure?.displayGate, passSeat,
                    window.promote && flight.status == FlightStatus.BOARDING && !flight.hasDeparted(now) &&
                        flight.departure?.expectedInstant?.toEpochMilli()?.let { it > now } == true)
                val sig = listOf(
                    activeUiLang(context.uiLocale()), weatherEnabled, online, flight.liveDataNote(online, now), seatChip,
                    flight.depWeather?.liveWords(now, !online), flight.arrWeather?.liveWords(now, !online),
                    flight.status?.name, flight.statusRaw, progressBucket, prePhase?.name,
                    flight.departure?.displayGate, flight.departure?.displayTerminal, flight.departure?.checkInDesk,
                    flight.departure?.departureClock(), flight.departure?.delayMinutes,
                    flight.arrival?.departureClock(), flight.arrival?.displayTerminal, flight.arrival?.baggageBelt,
                    flight.arrWeather?.tempC, flight.effectiveAircraftModel,
                    liveConnectionSignature(nextConn), depFavt?.name, gateClose, incomingDelay,
                    flight.departure?.expectedInstant?.epochSecond, flight.arrival?.expectedInstant?.epochSecond,
                    window.offerPass, window.promote, shortcut?.passId, shortcut?.segment, passSeat, useMetricStyle,
                ).joinToString("|")
                if (tag in activeTags && lastSignatureByTag[tag] == sig) continue
                val notification = build(context, flight, window, shortcut, passSeat, nextConn, depFavt, gateClose, incomingDelay, now, useMetricStyle, online)
                LiveChipRotation.cancel(tag)
                if (runCatching { manager.notify(tag, NOTIFICATION_ID, notification) }.isSuccess) {
                    LiveChipRotation.start(context, manager, tag, NOTIFICATION_ID, notification, seatChip,
                        minOf(window.expiresAt, flight.departure?.expectedInstant?.toEpochMilli() ?: now))
                    lastSignatureByTag[tag] = sig
                }
            }
            val nextBoundaryMs = nextPhaseAlarmBoundaryMs(windows, now)
            schedulePhaseBoundaryAlarm(context, nextBoundaryMs)
        }
    }

    private fun schedulePhaseBoundaryAlarm(context: Context, boundaryMs: Long?) {
        val alarm = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            context,
            PHASE_ALARM_REQUEST_CODE,
            Intent(context, LiveRefreshReceiver::class.java).setAction(ACTION_PHASE_TICK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (boundaryMs == null) {
            runCatching { alarm.cancel(pi) }
            return
        }
        // Fire ~1.5s after boundary so now > boundary when FlightLiveWorker rebuilds the notification.
        val triggerAt = boundaryMs + 1_500L
        runCatching { alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi) }
    }

    private fun build(
        context: Context,
        flight: TrackedFlight,
        window: FlightLiveWindow,
        pass: FlightPassShortcut?,
        passSeat: String?,
        nextConn: NextConnectionInfo?,
        depFavt: AirspaceStatus?,
        gateClose: String?,
        incomingDelay: String?,
        now: Long,
        useMetricStyle: Boolean,
        online: Boolean,
    ): Notification {
        val route = listOfNotNull(flight.departure, flight.arrival).mapNotNull {
            context.localizedAirportCity(it)?.takeIf(String::isNotBlank) ?: it.airportKey()
        }.joinToString(" → ")
        val progress = flightProgress(flight, now)
        val percentage = (progress.fraction * 100).toInt().coerceIn(0, 100)
        val departed = flight.hasDeparted(now) || flight.status == FlightStatus.ARRIVED || flight.status == FlightStatus.EN_ROUTE
        val remaining = flight.journeyRemaining(now)
        val preState = if (departed) null else flight.preDepartureLiveState(now)
        val eta = flight.arrival?.expectedInstant?.toEpochMilli()?.takeIf { departed && !window.postArrival && it > now }
        val depTarget = preState?.countdownTargetMs?.takeIf { it > now }
        val arrivingSoon = remaining?.minutes?.let { it <= 45 } == true
        val stageIcon = when {
            window.postArrival -> R.drawable.ic_stat_luggage
            departed && arrivingSoon -> R.drawable.ic_stat_landing
            departed -> R.drawable.ic_stat_cruise
            flight.status == FlightStatus.BOARDING -> R.drawable.ic_stat_boarding
            preState?.phase == PreDepartureLivePhase.BEFORE_BOARDING -> R.drawable.ic_stat_luggage
            else -> R.drawable.ic_stat_ticket
        }
        val prePhaseLabel = when (preState?.phase) {
            PreDepartureLivePhase.BEFORE_BOARDING -> tr("До начала посадки", "Until boarding starts")
            PreDepartureLivePhase.BOARDING -> tr("Посадка", "Boarding")
            PreDepartureLivePhase.BEFORE_DEPARTURE -> tr("До вылета", "Until departure")
            PreDepartureLivePhase.AWAITING_DEPARTURE -> tr("Ожидает вылет", "Awaiting departure")
            null -> null
        }
        val weather = if (AppModule.WEATHER in AppModules.observe(context).value) {
            (if (departed) flight.arrWeather else flight.depWeather)?.liveWords(now, !online)
        } else null
        val dataNote = flight.liveDataNote(online, now)
        val delayMin = flight.departure?.delayMinutes?.takeIf { it >= DELAY_THRESHOLD_MIN }
        val depClockText = flight.departure?.departureClock()?.let { clock ->
            val base = context.getString(R.string.widget_departure, clock)
            if (delayMin != null) "$base (+${context.durationText(delayMin)})" else base
        }
        val passTag = when {
            pass != null && !passSeat.isNullOrBlank() -> tr("Место", "Seat") + " " + passSeat
            pass != null -> "\uD83C\uDFAB " + context.getString(R.string.live_open_pass)
            else -> null
        }
        val connText = nextConn?.let {
            val locParts = listOfNotNull(
                it.nextTerminal?.let { t -> context.getString(R.string.widget_terminal, t) },
                it.nextGate,
            ).joinToString(" · ")
            val locPart = if (locParts.isNotEmpty()) " · $locParts" else ""
            tr("Пересадка ", "Connection ") + context.durationText(it.gapMinutes.toInt()) + " → " + it.flightNumber + locPart
        }
        val favtText = depFavt?.let {
            val code = flight.departure.airportKey().orEmpty()
            if (it == AirspaceStatus.CLOSED) "\u26A0\uFE0F $code: " + tr("ограничения", "restrictions")
            else "\u26A0\uFE0F $code: " + tr("по согласованию", "by approval")
        }
        val gateCloseText = gateClose?.let { tr("Гейт до ", "Gate until ") + it }
        val arrClock = flight.arrival?.departureClock()?.let { context.getString(R.string.widget_arrival, it) }
        val countdownLabel = liveCountdownHeaderLabel(departed, eta != null, preState, depTarget != null)
            ?.let { label ->
                val estimatedBoarding = !departed && preState?.phase == PreDepartureLivePhase.BEFORE_BOARDING
                val estimatedStart = preState?.phase == PreDepartureLivePhase.BOARDING && flight.status != FlightStatus.BOARDING
                val target = if (estimatedStart) tr("До вылета", "Until departure") else label
                if (estimatedBoarding || dataNote != null) "≈ $target" else target
            }
        val detail = if (window.postArrival) {
            listOfNotNull(
                context.flightStatus(FlightStatus.ARRIVED, flight.statusRaw),
                flight.arrival?.displayTerminal?.let { context.getString(R.string.widget_terminal, it) },
                flight.arrival?.baggageBelt?.let { context.getString(R.string.w_belt, it) },
                weather,
            ).distinct().joinToString(" · ")
        } else if (departed) {
            listOfNotNull(
                connText,
                arrClock,
                weather,
                flight.arrival?.displayTerminal?.let { context.getString(R.string.widget_terminal, it) },
                flight.arrival?.baggageBelt?.let { context.getString(R.string.w_belt, it) },
                if (eta == null) context.flightStatus(flight.status, flight.statusRaw) else null,
            ).distinct().joinToString(" · ")
        } else {
            listOfNotNull(
                favtText,
                incomingDelay,
                prePhaseLabel.takeIf { countdownLabel == null },
                gateCloseText,
                flight.departure?.displayTerminal?.let { context.getString(R.string.widget_terminal, it) },
                flight.departure?.checkInDesk?.takeIf {
                    preState?.phase == PreDepartureLivePhase.BEFORE_BOARDING && it.isNotBlank()
                }?.let { tr("Стойки ", "Desks ") + it.trim() },
                flight.departure?.displayGate?.let {
                    context.getString(R.string.widget_gate, context.airportAssignmentValue(it, flight.departure?.gateEvidence, now))
                },
                passTag,
                depClockText,
                weather,
            ).distinct().joinToString(" · ")
        }
        val subLine = listOfNotNull(countdownLabel, dataNote).joinToString(" · ").takeIf(String::isNotBlank)
        val displayNum = displayFlightNumber(flight.flightNumber)
        val delayed = flight.status == FlightStatus.DELAYED || (flight.departure?.delayMinutes ?: 0) >= DELAY_THRESHOLD_MIN
        val disrupted = flight.status == FlightStatus.CANCELED || flight.status == FlightStatus.DIVERTED
        val accentColor = when {
            disrupted || depFavt == AirspaceStatus.CLOSED -> 0xFFFF6B6B.toInt()
            delayed || flight.status == FlightStatus.GATE_CLOSED || nextConn?.isTight == true || depFavt == AirspaceStatus.RESTRICTED || incomingDelay != null -> 0xFFFFB547.toInt()
            flight.status == FlightStatus.BOARDING || arrivingSoon -> 0xFF4ADE80.toInt()
            else -> 0xFF4CC2FF.toInt()
        }
        val titleText = listOf(displayNum, route).filter(String::isNotBlank).joinToString(" · ")
        val publicStatus = context.flightStatus(flight.status, flight.statusRaw) ?: context.progressText(progress)
        val publicVersion = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_skyobs)
            .setLargeIcon(Icon.createWithResource(context, stageIcon))
            .setCategory(Notification.CATEGORY_STATUS)
            .setColor(accentColor)
            .setContentTitle(titleText)
            .setContentText(publicStatus)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .build()
        val builder = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_skyobs)
            .setLargeIcon(Icon.createWithResource(context, stageIcon))
            .setCategory(Notification.CATEGORY_STATUS)
            .setColor(accentColor)
            .setContentTitle(titleText)
            .setContentText(detail)
            .setSubText(subLine)
            .setOngoing(!window.postArrival && window.promote)
            .setAutoCancel(window.postArrival || !window.promote)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setLocalOnly(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setTimeoutAfter((window.expiresAt - now).coerceAtLeast(1))
            .setContentIntent(flightPendingIntent(context, flight.id, null))
        val activeCountdown = eta ?: depTarget
        if (activeCountdown != null) {
            // Android renders the countdown locally (to boarding, departure, or arrival).
            builder.setWhen(activeCountdown).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
        }
        if (pass != null && !departed) {
            val action = Notification.Action.Builder(
                Icon.createWithResource(context, R.drawable.ic_stat_ticket),
                context.getString(R.string.live_open_pass),
                flightPendingIntent(context, flight.id, pass),
            )
            if (Build.VERSION.SDK_INT >= 31) action.setAuthenticationRequired(true)
            builder.addAction(action.build())
        } else if (departed) {
            builder.addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(context, R.drawable.ic_stat_cruise),
                    tr("Карта", "Map"),
                    flightPendingIntent(context, flight.id, null),
                ).build(),
            )
        }
        val refreshBroadcast = Intent(context, LiveRefreshReceiver::class.java)
            .setAction(ACTION_REFRESH_LIVE)
            .setIdentifier("live-refresh:${flight.id}")
            .putExtra(SkyGuardNotifications.EXTRA_FLIGHT_ID, flight.id)
        val refreshIntent = PendingIntent.getBroadcast(
            context,
            ("refresh:" + flight.id).hashCode(),
            refreshBroadcast,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        builder.addAction(
            Notification.Action.Builder(
                Icon.createWithResource(context, R.drawable.ic_stat_refresh),
                context.getString(R.string.live_refresh),
                refreshIntent,
            ).build(),
        )
        if (Build.VERSION.SDK_INT >= 36) {
            val appliedMetric = if (Build.VERSION.SDK_INT >= 37 && useMetricStyle) {
                applyMetricStyle(builder, context, flight, departed, arrivingSoon, eta, depTarget, now)
            } else {
                false
            }
            if (!appliedMetric) {
                applyProgressStyle(builder, context, flight, departed, arrivingSoon, now)
            }
            if (window.promote) {
                if (eta == null) {
                    val chip = formatLiveChipText(
                        flight.departure?.displayGate,
                        flight.departure?.departureClock(),
                        displayNum,
                        departed,
                    )
                    builder.setShortCriticalText(chip)
                }
                builder.setRequestPromotedOngoing(true)
            }
        } else {
            val timeline = computeLiveTimeline(flight, now)
            builder.setProgress(timeline.total, timeline.progress, false)
        }
        return builder.build()
    }

    private fun applyProgressStyle(
        builder: Notification.Builder,
        context: Context,
        flight: TrackedFlight,
        departed: Boolean,
        arrivingSoon: Boolean,
        now: Long,
    ) {
        if (Build.VERSION.SDK_INT < 36) return
        val delayed = flight.status == FlightStatus.DELAYED || (flight.departure?.delayMinutes ?: 0) >= DELAY_THRESHOLD_MIN
        val disrupted = flight.status == FlightStatus.CANCELED || flight.status == FlightStatus.DIVERTED
        val tl = computeLiveTimeline(flight, now)
        val preBoarding = Notification.ProgressStyle.Segment(tl.preBoardingLen)
        val boardingSeg = Notification.ProgressStyle.Segment(tl.boardingLen)
        val cruiseSeg = Notification.ProgressStyle.Segment(tl.flightLen)
        val postSeg = Notification.ProgressStyle.Segment(tl.postArrivalLen)
        val boardingPt = tl.boardingPoint?.let { Notification.ProgressStyle.Point(it) }
        val depPoint = Notification.ProgressStyle.Point(tl.departurePoint)
        val arrPoint = Notification.ProgressStyle.Point(tl.arrivalPoint)
        if (Build.VERSION.SDK_INT >= 37) {
            val activeTone = when {
                disrupted -> Notification.SEMANTIC_STYLE_DANGER
                delayed || flight.status == FlightStatus.GATE_CLOSED -> Notification.SEMANTIC_STYLE_CAUTION
                else -> Notification.SEMANTIC_STYLE_INFO
            }
            val inBoarding = !departed && tl.progress >= tl.preBoardingLen
            preBoarding.setSemanticStyle(if (departed || inBoarding) Notification.SEMANTIC_STYLE_SAFE else activeTone)
            boardingSeg.setSemanticStyle(if (departed) Notification.SEMANTIC_STYLE_SAFE else activeTone)
            cruiseSeg.setSemanticStyle(if (arrivingSoon) Notification.SEMANTIC_STYLE_SAFE else activeTone)
            postSeg.setSemanticStyle(if (tl.progress >= tl.arrivalPoint) Notification.SEMANTIC_STYLE_INFO else Notification.SEMANTIC_STYLE_UNSPECIFIED)
            boardingPt?.setSemanticStyle(if (departed || inBoarding) Notification.SEMANTIC_STYLE_SAFE else activeTone)
            depPoint.setSemanticStyle(if (departed) Notification.SEMANTIC_STYLE_SAFE else activeTone)
            arrPoint.setSemanticStyle(if (arrivingSoon || tl.progress >= tl.arrivalPoint) Notification.SEMANTIC_STYLE_INFO else Notification.SEMANTIC_STYLE_UNSPECIFIED)
        }
        val dotIcon = Icon.createWithResource(context, R.drawable.ic_stat_dot)
        val points = listOfNotNull(boardingPt, depPoint, arrPoint)
        val style = Notification.ProgressStyle()
            .setProgressSegments(listOf(preBoarding, boardingSeg, cruiseSeg, postSeg))
            .setProgressPoints(points)
            .setProgress(tl.progress)
            .setStyledByProgress(true)
            .setProgressStartIcon(dotIcon)
            .setProgressEndIcon(dotIcon)
            .setProgressTrackerIcon(dotIcon)
        builder.setStyle(style)
    }

    private fun applyMetricStyle(
        builder: Notification.Builder,
        context: Context,
        flight: TrackedFlight,
        departed: Boolean,
        arrivingSoon: Boolean,
        eta: Long?,
        depTarget: Long?,
        now: Long,
    ): Boolean {
        if (Build.VERSION.SDK_INT < 37) return false
        val delayed = flight.status == FlightStatus.DELAYED || (flight.departure?.delayMinutes ?: 0) >= DELAY_THRESHOLD_MIN
        val metrics = mutableListOf<Notification.Metric>()
        val targetEndpoint = if (departed) flight.arrival else flight.departure
        val targetInstant = targetEndpoint?.expectedInstant
        val targetZone = targetEndpoint?.effectiveTimeZoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() }
        if (targetInstant != null && targetZone != null) {
            val label = context.getString(if (departed) R.string.live_metric_eta else R.string.live_metric_dep).take(10)
            metrics += Notification.Metric(
                Notification.Metric.FixedTime(targetInstant.atZone(targetZone).toLocalTime()),
                label,
                if (delayed && !departed) Notification.SEMANTIC_STYLE_CAUTION else Notification.SEMANTIC_STYLE_INFO,
            )
        }
        val slot = if (departed) {
            flight.arrival?.baggageBelt?.let { context.getString(R.string.live_metric_belt).take(10) to it }
                ?: flight.arrival?.displayTerminal?.let { context.getString(R.string.live_metric_term).take(10) to it }
        } else {
            flight.departure?.displayGate?.let { context.getString(R.string.live_metric_gate).take(10) to it }
                ?: flight.departure?.displayTerminal?.let { context.getString(R.string.live_metric_term).take(10) to it }
        }
        if (slot != null && metrics.size < 3) {
            metrics += Notification.Metric(
                Notification.Metric.FixedText(slot.second),
                slot.first,
                Notification.SEMANTIC_STYLE_INFO,
            )
        }
        if (metrics.isEmpty()) return false
        val style = Notification.MetricStyle().setMetrics(metrics.take(3))
        builder.setStyle(style)
        return true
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
        val requestCode = if (pass == null) flightId.hashCode() else (flightId + ":" + pass.passId + ":" + pass.segment).hashCode()
        return PendingIntent.getActivity(context, requestCode, destination, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}

class LiveRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            FlightLiveNotifications.ACTION_REFRESH_LIVE -> {
                val flightId = intent.getStringExtra(SkyGuardNotifications.EXTRA_FLIGHT_ID)?.takeIf(String::isNotBlank)
                enqueueQuickFlightRefresh(context, flightId)
            }
            FlightLiveNotifications.ACTION_PHASE_TICK -> enqueueLiveNotificationRebuild(context)
        }
    }
}

internal fun enqueueLiveNotificationRebuild(context: Context) {
    val live = OneTimeWorkRequestBuilder<FlightLiveWorker>().build()
    WorkManager.getInstance(context).enqueueUniqueWork("SkyGuardLivePhaseRebuild", ExistingWorkPolicy.REPLACE, live)
}

internal fun enqueueQuickFlightRefresh(context: Context, flightId: String? = null) {
    val wm = WorkManager.getInstance(context)
    val cleanId = flightId?.trim()?.takeIf(String::isNotEmpty)
    val workName = if (cleanId != null) "SkyGuardQuickRefresh:$cleanId" else "SkyGuardQuickRefresh"
    val input = if (cleanId != null) {
        workDataOf(SkyGuardWorker.KEY_FORCE to true, SkyGuardWorker.KEY_FLIGHT_ID to cleanId)
    } else {
        workDataOf(SkyGuardWorker.KEY_FORCE to true)
    }
    val monitor = OneTimeWorkRequestBuilder<SkyGuardWorker>()
        .setInputData(input)
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .build()
    val live = OneTimeWorkRequestBuilder<FlightLiveWorker>().build()
    wm.beginUniqueWork(workName, ExistingWorkPolicy.KEEP, monitor)
        .then(live)
        .enqueue()
}

class FlightLiveWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        FlightLiveNotifications.sync(applicationContext, SkyGuardRepository(applicationContext))
        updateSkyWidgets(applicationContext)
        return Result.success()
    }
}
