package com.skyguard.flight

import android.content.Context
import androidx.core.content.edit
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Фоновый мониторинг (каждые 15 минут):
 *  • рейсы — статус, задержка, выход/терминал (OAG / AeroDataBox / OpenSky);
 *  • аэропорты из подписки — ограничения @favt_info и опасная погода METAR.
 */
class SkyGuardWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    companion object {
        internal const val MONITOR_WORK_NAME = "SkyGuardMonitorWork"
        internal const val KEY_FORCE = "force"
        internal const val KEY_FLIGHT_ID = "flight_id"
        internal const val WEATHER_ALERT_COOLDOWN_MS = 3L * 60 * 60 * 1000L

        internal fun shouldRunBackgroundMonitor(
            flights: List<TrackedFlight>,
            notifyAirports: Boolean,
            subscribedAirports: Set<String>,
            now: Long = System.currentTimeMillis(),
            notificationsAllowed: Boolean = true,
        ): Boolean {
            if (!notificationsAllowed) return false
            val activeFlights = flights.filter { f ->
                !f.isDemo && f.status != FlightStatus.CANCELED &&
                    (!f.hasLandedAtDestination(now) || f.needsArrivalDetails(now))
            }
            if (activeFlights.isNotEmpty()) return true
            return notifyAirports && subscribedAirports.isNotEmpty()
        }

        internal fun syncMonitorSchedule(context: Context, repo: SkyGuardRepository, now: Long = System.currentTimeMillis()) {
            val wm = runCatching { WorkManager.getInstance(context) }.getOrNull() ?: return
            val flights = repo.getSavedFlights()
            val allowed = canPostNotifications(context)
            val needed = shouldRunBackgroundMonitor(
                flights = flights,
                notifyAirports = repo.getNotifyAirports(),
                subscribedAirports = repo.getSubscribedAirports(),
                now = now,
                notificationsAllowed = allowed,
            )
            if (needed) {
                wm.enqueueUniquePeriodicWork(
                    MONITOR_WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    PeriodicWorkRequestBuilder<SkyGuardWorker>(15, TimeUnit.MINUTES)
                        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                        .build(),
                )
            } else {
                wm.cancelUniqueWork(MONITOR_WORK_NAME)
                if (flights.none { !it.isDemo }) OpenSkyPollWorker.cancel(context)
            }
        }
    }

    override suspend fun doWork(): Result {
        return try {
            val repo = SkyGuardRepository(applicationContext)
            val force = inputData.getBoolean(KEY_FORCE, false)
            val targetFlightId = inputData.getString(KEY_FLIGHT_ID)?.trim()?.takeIf(String::isNotEmpty)
            val realFlights = repo.getSavedFlights().filterNot { it.isDemo }

            // B-02: Targeted single-flight Live Updates refresh never refreshes unrelated flights or airports.
            if (targetFlightId != null) {
                if (realFlights.none { it.id == targetFlightId }) {
                    FlightLiveNotifications.sync(applicationContext, repo)
                    return Result.success()
                }
                repo.loadCachedAirportRegistry()
                val (_, changes) = repo.refreshSingleTracked(targetFlightId, force = force)
                SkyGuardNotifications.notifyFlightChanges(applicationContext, changes)
                repo.notifyKnownAircraft()
                FlightLiveNotifications.sync(applicationContext, repo)
                return Result.success()
            }

            val watchAirports = repo.getNotifyAirports() && (repo.getSubscribedAirports().isNotEmpty() || realFlights.isNotEmpty())
            val now = System.currentTimeMillis()
            val shouldContinue = shouldRunBackgroundMonitor(
                flights = realFlights,
                notifyAirports = repo.getNotifyAirports(),
                subscribedAirports = repo.getSubscribedAirports(),
                now = now,
                notificationsAllowed = canPostNotifications(applicationContext),
            )

            // Fast idle exit before loading the heavy airport registry when nothing needs background monitoring.
            if (!force && !shouldContinue) {
                syncMonitorSchedule(applicationContext, repo, now)
                FlightLiveNotifications.syncLiveWorkerSchedule(applicationContext, emptyList(), now, liveEnabled = false)
                OpenSkyPollWorker.cancel(applicationContext)
                return Result.success()
            }

            repo.loadCachedAirportRegistry()

            if (realFlights.isNotEmpty()) {
                val (_, changes) = repo.refreshTracked(force = force)
                SkyGuardNotifications.notifyFlightChanges(applicationContext, changes)
                repo.notifyKnownAircraft()
                FlightLiveNotifications.sync(applicationContext, repo)
            }

            if (watchAirports) {
                checkAirports(repo)
            }
            syncMonitorSchedule(applicationContext, repo)
            Result.success()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Result.retry()
        }
    }

    /** Уведомляем об аэропорте только при смене его состояния, с кулдауном на погоду (3ч) и очисткой старых ключей. */
    private suspend fun checkAirports(repo: SkyGuardRepository) {
        val prefs = applicationContext.getSharedPreferences("skyguard_worker", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val monitored = repo.fetchAirportsStatus(subscribedRussianOnly = true).filter { it.isRussianAirport }
        val activeIatas = monitored.mapTo(mutableSetOf()) { it.iata }
        // Prune stale airport states for airports no longer monitored to avoid false diffs months later.
        val staleKeys = prefs.all.keys.filter { k ->
            (k.startsWith("airport_state_") && k.removePrefix("airport_state_") !in activeIatas) ||
                (k.startsWith("airport_weather_ts_") && k.removePrefix("airport_weather_ts_") !in activeIatas)
        }
        if (staleKeys.isNotEmpty()) {
            prefs.edit { staleKeys.forEach(::remove) }
        }
        monitored.forEach { ap ->
            val key = "airport_state_${ap.iata}"
            val wxTsKey = "airport_weather_ts_${ap.iata}"
            val previous = prefs.getString(key, null)
            val previousAirspace = previous?.substringBefore('|')
            val wasRestricted = previousAirspace == AirspaceStatus.CLOSED.name ||
                previousAirspace == AirspaceStatus.RESTRICTED.name
            val status = ap.airspaceStatus
            val reportedStatus = status?.name?.takeUnless {
                status == AirspaceStatus.OPEN && wasRestricted && !ap.hasAirspaceReopeningNotice
            }
            val wasSevere = previous?.substringAfter('|') == "true"
            val severeWeather = ap.weatherSeverity?.let { it == WeatherSeverity.SEVERE } ?: wasSevere
            prefs.edit { putString(key, "${reportedStatus ?: previousAirspace}|$severeWeather") }

            when (status.takeIf { reportedStatus != null && reportedStatus != previousAirspace }) {
                AirspaceStatus.CLOSED -> SkyGuardNotifications.notifyAirport(
                    applicationContext, ap.iata.hashCode(),
                    applicationContext.getString(R.string.restricted_title, ap.cityName, ap.iata),
                    ap.koverDetails ?: applicationContext.getString(R.string.restricted_notice),
                )
                AirspaceStatus.RESTRICTED -> SkyGuardNotifications.notifyAirport(
                    applicationContext, ap.iata.hashCode(),
                    applicationContext.getString(R.string.coordinated_title, ap.cityName, ap.iata),
                    ap.koverDetails ?: applicationContext.getString(R.string.coordinated_notice),
                )
                AirspaceStatus.OPEN -> if (wasRestricted && ap.hasAirspaceReopeningNotice) {
                    SkyGuardNotifications.notifyAirportInfo(
                        applicationContext, ap.iata.hashCode(),
                        applicationContext.getString(R.string.restrictions_lifted_title, ap.cityName, ap.iata),
                        applicationContext.getString(R.string.normal_operations),
                    )
                }
                null -> Unit
            }
            val lastWxAt = prefs.getLong(wxTsKey, 0L)
            if (severeWeather && !wasSevere && now - lastWxAt >= WEATHER_ALERT_COOLDOWN_MS) {
                if (SkyGuardNotifications.notifyAirport(
                        applicationContext, ap.iata.hashCode() + 1,
                        applicationContext.getString(R.string.severe_weather_title, ap.cityName, ap.iata),
                        formatSevereWeatherNoticeRu(ap),
                    )
                ) {
                    prefs.edit { putLong(wxTsKey, now) }
                }
            }
        }
    }
}
