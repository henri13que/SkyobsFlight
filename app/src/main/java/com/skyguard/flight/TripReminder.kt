package com.skyguard.flight

import android.content.Context
import androidx.core.content.edit
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class TripReminderKind { CHECK_IN, LEAVE, BOARD, NEXT_FLIGHT }
enum class TripReminderBasis { FIXED, SCHEDULE, ESTIMATE }

data class TripReminder(
    val id: String,
    val tripId: String,
    val kind: TripReminderKind,
    val basis: TripReminderBasis,
    val fixedAt: Long? = null,
    val flightId: String? = null,
    val minutesBefore: Int? = null,
) {
    internal fun dueAt(trip: PassengerTrip, flights: List<TrackedFlight>): Long? {
        if (trip.id != tripId || trip.archivedAt != null) return null
        if (basis == TripReminderBasis.FIXED) return fixedAt
        val ref = trip.legs.firstOrNull { it.id == flightId } ?: return null
        val flight = flights.firstOrNull { it.id == ref.id }
            ?: flights.singleOrNull { it.legKey == ref.legKey }
            ?: return null
        if (flight.archivedByEstimate == true || flight.status?.isFinal == true ||
            flight.departure?.actualInstant != null || flight.hasDeparted(System.currentTimeMillis())
        ) return null
        val endpoint = flight.departure ?: return null
        val moment = when (basis) {
            TripReminderBasis.FIXED -> return fixedAt
            TripReminderBasis.SCHEDULE -> endpoint.scheduledInstant
            TripReminderBasis.ESTIMATE -> endpoint.expectedInstant
        } ?: return null
        val minutes = minutesBefore?.takeIf { it in 0..10080 } ?: return null
        return moment.minusSeconds(minutes * 60L).toEpochMilli()
    }
}

internal fun TripReminderKind.title(context: Context): String = context.getString(when (this) {
    TripReminderKind.CHECK_IN -> R.string.trip_reminder_checkin
    TripReminderKind.LEAVE -> R.string.trip_reminder_leave
    TripReminderKind.BOARD -> R.string.trip_reminder_board
    TripReminderKind.NEXT_FLIGHT -> R.string.trip_reminder_next
})

internal fun Context.reminderClock(at: Long): String =
    DateTimeFormatter.ofPattern("d MMM HH:mm", uiLocale()).format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()))

/** Each timed work item is keyed by reminder and exact due time. Its worker rechecks current saved state. */
internal object TripReminderScheduler {
    private const val STORE = "skyguard_trip_reminder_delivery"
    const val EXTRA_ID = "reminder_id"
    const val EXTRA_DUE = "reminder_due"
    private const val WORK_PREFIX = "skyguard_trip_reminder_"
    private const val SCHEDULE_PREFIX = "scheduled_"
    suspend fun sync(context: Context) = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences(STORE, Context.MODE_PRIVATE)
        val pending = prefs.all.filterKeys { it.startsWith(SCHEDULE_PREFIX) }
        pending.forEach { (key,due) ->
            val id = key.removePrefix(SCHEDULE_PREFIX)
            WorkManager.getInstance(context).cancelUniqueWork("$WORK_PREFIX${id}_$due")
            prefs.edit { remove(key) }
        }
    }
}

// Acknowledge work scheduled by versions with manually managed trips.
class TripReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = Result.success()
}
