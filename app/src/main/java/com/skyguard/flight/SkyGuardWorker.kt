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

    override suspend fun doWork(): Result = try {
        val repo = SkyGuardRepository(applicationContext)
        repo.loadCachedAirportRegistry()

        val (_, changes) = repo.refreshTracked(force = false)
        SkyGuardNotifications.notifyFlightChanges(applicationContext, changes)
        repo.notifyKnownAircraft()
        repo.syncTripReminders()

        if (repo.getNotifyAirports()) {
            checkAirports(repo)
        }
        Result.success()
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        Result.retry()
    }

    /** Уведомляем об аэропорте только при смене его состояния, а не каждые 15 минут. */
    private suspend fun checkAirports(repo: SkyGuardRepository) {
        val prefs = applicationContext.getSharedPreferences("skyguard_worker", Context.MODE_PRIVATE)
        repo.fetchAirportsStatus(subscribedRussianOnly = true).filter { it.isRussianAirport }.forEach { ap ->
            val key = "airport_state_${ap.iata}"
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
                    SkyGuardNotifications.notifyAirport(
                        applicationContext, ap.iata.hashCode(),
                        applicationContext.getString(R.string.restrictions_lifted_title, ap.cityName, ap.iata),
                        applicationContext.getString(R.string.normal_operations),
                    )
                }
                null -> Unit
            }
            if (severeWeather && !wasSevere) {
                SkyGuardNotifications.notifyAirport(
                    applicationContext, ap.iata.hashCode() + 1,
                    applicationContext.getString(R.string.severe_weather_title, ap.cityName, ap.iata),
                    ap.metarRaw ?: applicationContext.getString(R.string.severe_weather),
                )
            }
        }
    }
}
