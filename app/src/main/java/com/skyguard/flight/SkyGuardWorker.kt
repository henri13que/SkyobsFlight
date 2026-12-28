package com.skyguard.flight

import android.content.Context
import androidx.core.content.edit
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/**
 * Фоновый мониторинг (каждые 15 минут):
 *  • рейсы — статус, задержка, выход/терминал (OAG / AeroDataBox / OpenSky);
 *  • аэропорты из подписки — ограничения @favt_info и опасная погода METAR.
 */
class SkyGuardWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    companion object {
        internal const val KEY_FORCE = "force"
        internal const val WEATHER_ALERT_COOLDOWN_MS = 3L * 60 * 60 * 1000L
    }

    override suspend fun doWork(): Result {
        return try {
            val repo = SkyGuardRepository(applicationContext)
            val force = inputData.getBoolean(KEY_FORCE, false)
            val realFlights = repo.getSavedFlights().filterNot { it.isDemo }
            val watchAirports = repo.getNotifyAirports() && (repo.getSubscribedAirports().isNotEmpty() || realFlights.isNotEmpty())

            // Fast idle exit before loading the heavy airport registry when nothing needs background monitoring.
            if (!force && realFlights.isEmpty() && !watchAirports) {
                FlightLiveNotifications.syncLiveWorkerSchedule(applicationContext, emptyList())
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
