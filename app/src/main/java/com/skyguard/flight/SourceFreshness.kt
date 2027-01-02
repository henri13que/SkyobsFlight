package com.skyguard.flight

import java.util.concurrent.TimeUnit

enum class SourceIssue { NO_DATA, UNAVAILABLE, NOT_CONFIGURED }

data class WeatherReading(
    val receivedAt: Long? = null,
    val issue: SourceIssue? = null,
) {
    internal fun isSaved(now: Long): Boolean = receivedAt?.let {
        issue != null || now - it >= WEATHER_INTERVAL_MS
    } == true

    internal fun isExpired(now: Long): Boolean =
        receivedAt?.let { now - it > WEATHER_MAX_AGE_MS } == true
}

internal val WEATHER_INTERVAL_MS = TimeUnit.HOURS.toMillis(1)
internal val WEATHER_MAX_AGE_MS = TimeUnit.HOURS.toMillis(3)

internal fun weatherDue(attemptedAt: Long, missing: Boolean, now: Long): Boolean {
    val interval = if (missing) TimeUnit.MINUTES.toMillis(5) else WEATHER_INTERVAL_MS
    return attemptedAt <= 0 || now < attemptedAt || now - attemptedAt >= interval
}

internal fun statusSourceIssue(configured: Boolean, results: List<Fetch<*>>): SourceIssue = when {
    !configured -> SourceIssue.NOT_CONFIGURED
    results.any { it.value == null && it.statusCode != 204 && it.statusCode != 404 } -> SourceIssue.UNAVAILABLE
    else -> SourceIssue.NO_DATA
}

internal fun statusErrorDetail(results: List<Pair<String, Fetch<*>?>>): String? {
    val parts = results.mapNotNull { (label, fetch) ->
        if (fetch == null || (fetch.value != null && fetch.error == null)) return@mapNotNull null
        val code = fetch.statusCode
        when {
            code == 204 || code == 404 -> null
            code != null && code > 0 -> "$label HTTP $code"
            !fetch.error.isNullOrBlank() -> "$label (${fetch.error.take(48)})"
            else -> null
        }
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

internal fun TrackedFlight.isSavedStatus(now: Long): Boolean {
    val received = statusUpdatedAt ?: return false
    if (statusIssue != null) return true
    if (status?.isFinal == true) return false
    val interval = FlightPolling.intervalMillis(this, now) ?: return false
    return now - received >= interval
}

internal fun weatherReading(receivedAt: Long?, issue: SourceIssue?, now: Long): WeatherReading =
    if (receivedAt == null || now - receivedAt !in 0..WEATHER_MAX_AGE_MS) {
        WeatherReading(issue = issue ?: SourceIssue.NO_DATA)
    } else WeatherReading(receivedAt, issue)
