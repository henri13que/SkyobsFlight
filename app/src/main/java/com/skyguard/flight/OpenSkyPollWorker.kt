package com.skyguard.flight

import android.content.Context
import androidx.work.*
import java.util.concurrent.TimeUnit

class OpenSkyPollWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val repo = SkyGuardRepository(applicationContext)
        if (repo.getSavedFlights().none { !it.isDemo }) {
            cancel(applicationContext)
            return Result.success()
        }
        return try {
            repo.loadCachedAirportRegistry()
            repo.pollAirborne()
            Result.success()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        internal const val WORK_NAME = "opensky.poll.next"

        internal fun schedule(context: Context, at: Long) {
            val request = OneTimeWorkRequestBuilder<OpenSkyPollWorker>()
                .setInitialDelay((at - System.currentTimeMillis()).coerceAtLeast(0L), TimeUnit.MILLISECONDS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        }

        internal fun cancel(context: Context) {
            runCatching { WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME) }
        }
    }
}

internal fun TrackedFlight.registrationMatch(rows: List<AdsbAircraftDto?>): AdsbAircraftDto? {
    val reg = aircraftReg?.let { SkyGuardRepository.normalizeRegKey(it) }?.takeIf(String::isNotEmpty) ?: return null
    val expected = FlightIdentity.callsign(operationalCallsign ?: callsign, flightNumber)
    return rows.filterNotNull().singleOrNull { row ->
        SkyGuardRepository.normalizeRegKey(row.r.orEmpty()) == reg &&
            row.hex.openSkyHex() != null &&
            (aircraftModeS.openSkyHex() == null || row.hex.openSkyHex() == aircraftModeS.openSkyHex())
    }?.takeIf { row ->
        val actual = FlightIdentity.operational(row.flight)
        actual == null && row.flight.isNullOrBlank() || FlightIdentity.callsignsMatch(expected, actual) ||
            (operationalCallsign == null && actual != null && expected != null &&
                actual.take(3) == expected.take(3) && actual.drop(3).any(Char::isLetter) &&
                (row.altBaro as? Number)?.toDouble()?.let { it > 0 } == true)
    }
}