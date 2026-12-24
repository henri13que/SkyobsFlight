package com.skyguard.flight

import android.content.Context
import java.time.Instant
import java.util.concurrent.TimeUnit

/** Режим «Экономно»: частые проверки только в день вылета, а последние запросы берегутся для ближайшего рейса. */
internal object Economy {
    private const val PREFS = "skyobs_economy"
    private const val KEY = "enabled"

    /** Доля лимита, которую фоновые обновления оставляют ближайшему рейсу. */
    private const val RESERVE_SHARE = 4

    /** Запрос статуса в AeroDataBox стоит две единицы лимита. */
    const val UNITS_PER_CHECK = 2

    @Volatile var on: Boolean = Edition.play
        private set

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun start(context: Context) {
        on = Edition.play && prefs(context).getBoolean(KEY, true)
    }

    fun save(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY, enabled).apply()
        on = Edition.play && enabled
    }

    fun inReserve(quota: ProviderQuotaObservation?): Boolean =
        quota != null && quota.remaining <= quota.limit / RESERVE_SHARE

    /** Рейс, вылет или прилёт которого наступит раньше остальных. */
    fun nearestFlight(flights: List<TrackedFlight>, now: Long): String? = flights
        .filter { !it.isDemo && it.status?.isFinal != true && !it.hasLandedAtDestination(now) }
        .mapNotNull { flight ->
            val next = (if (flight.hasDeparted(now)) flight.arrival else flight.departure)?.expectedInstant?.toEpochMilli()
            next?.let { flight.id to it }
        }.minByOrNull { it.second }?.first

    /** Сколько раз приложение само спросит статус рейса за сутки до вылета и в полёте. */
    fun expectedChecks(economy: Boolean, flightHours: Long = 3): Int {
        val departure = TimeUnit.DAYS.toMillis(10)
        val arrival = departure + TimeUnit.HOURS.toMillis(flightHours)
        fun at(time: Long) = FlightEndpoint(scheduledUtc = Instant.ofEpochMilli(time).toString())
        val planned = TrackedFlight("estimate", "XX100", departure = at(departure), arrival = at(arrival), status = FlightStatus.EXPECTED)
        var time = departure - TimeUnit.HOURS.toMillis(24)
        var checks = 0
        while (time < arrival) {
            checks++
            val flight = if (time < departure) planned else planned.copy(status = FlightStatus.EN_ROUTE)
            time += FlightPolling.intervalMillis(flight, time, economy = economy) ?: break
        }
        return checks
    }

    /** На сколько рейсов хватит остатка. */
    fun flightsLeft(remaining: Long, economy: Boolean): Long =
        remaining / (expectedChecks(economy) * UNITS_PER_CHECK).coerceAtLeast(1)
}
