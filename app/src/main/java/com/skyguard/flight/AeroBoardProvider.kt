package com.skyguard.flight

import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.ZoneId

internal val pilotAirports = setOf("LHR", "LGW", "TGD", "TIV", "IST", "SAW")

internal fun pilotDay(airport: String, now: Long, zone: String?): String? {
    if (airport !in pilotAirports || zone == null) return null
    return runCatching { Instant.ofEpochMilli(now).atZone(ZoneId.of(zone)).toLocalDate().toString() }.getOrNull()
}

internal fun AdbFidsResponseDto.pilotPage(
    departure: Boolean, date: String, zone: String, received: Long,
): AirportBoardPage? {
    val rows = (if (departure) departures else arrivals) ?: return null
    val selected = rows.filterNotNull().filter {
        val time = it.movement?.scheduledTime ?: return@filter false
        airportLocalDate(time.local, time.utc, zone) == date
    }.distinct().map { it.copy(receivedAt = received, fromAeroBoard = true, yandexThreadUid = null) }
    return AirportBoardPage(selected, null, selected.size, received)
}

// Both directions share one rolling-window response. Never page it as a complete local day.
internal class AeroBoardProvider(
    private val quota: () -> ProviderQuota,
    private val fetch: suspend (String) -> Fetch<AdbFidsResponseDto>,
    private val message: (Int) -> String,
    private val zone: (String) -> String? = { AviationRegistry.findAirport(it)?.timeZoneId },
    private val now: () -> Long = System::currentTimeMillis,
) : AirportBoardProvider {
    override val coverage = ScheduleCoverage("AeroDataBox", "IATA", 0, 0, true)
    private val windows = ScheduleRequests<Pair<String, String>, Fetch<AdbFidsResponseDto>> {
        System.nanoTime() / 1_000_000
    }

    override suspend fun board(iata: String, date: String, isDeparture: Boolean, offset: Int,
                               bypassCache: Boolean): ScheduleResult<AirportBoardPage> {
        val tz = zone(iata)
        if (tz == null || offset != 0 || date != pilotDay(iata, now(), tz)) {
            return ScheduleResult(ScheduleOutcome.Unsupported, error = message(R.string.sg_window_only))
        }
        val result = windows.get(iata to date, bypassCache) {
            if (quota() in setOf(ProviderQuota.LOW, ProviderQuota.EXHAUSTED)) {
                return@get ScheduleResult(ScheduleOutcome.AuthOrQuotaError, error = message(R.string.sg_low_quota))
            }
            val response = withTimeoutOrNull(25_000) { fetch(iata) }
                ?: return@get ScheduleResult(ScheduleOutcome.Timeout, error = message(R.string.sg_aero_error))
            if (response.value == null) {
                return@get scheduleFailure(response.statusCode, response.error ?: message(R.string.sg_aero_error))
            }
            ScheduleResult(ScheduleOutcome.Supported, response.copy(receivedAt = response.receivedAt ?: now()))
        }
        val response = result.value ?: return ScheduleResult(result.outcome, error = result.error)
        val page = response.value?.pilotPage(isDeparture, date, tz, response.receivedAt ?: now())
        if (page == null || page.items.isEmpty()) {
            return ScheduleResult(ScheduleOutcome.Failure, error = message(R.string.sg_aero_empty))
        }
        return ScheduleResult(ScheduleOutcome.Supported, page)
    }
}
