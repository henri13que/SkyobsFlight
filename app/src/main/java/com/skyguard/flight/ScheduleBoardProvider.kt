package com.skyguard.flight

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.util.concurrent.CancellationException

internal data class ScheduleCoverage(
    val source: String,
    val airportCodeSystem: String,
    val horizonDays: Int?, // null means the provider has no verified fixed horizon
    val boardPageSize: Int,
    val requiresAttribution: Boolean,
)

internal interface AirportBoardProvider {
    val coverage: ScheduleCoverage
    suspend fun board(iata: String, date: String, isDeparture: Boolean, offset: Int,
                      bypassCache: Boolean = false): ScheduleResult<AirportBoardPage>
}

internal interface ScheduleBoardProvider : AirportBoardProvider {
    suspend fun route(from: String, to: String, date: String): ScheduleResult<List<YandexSegmentDto>>
}

internal enum class ScheduleOutcome {
    Supported, Unsupported, EmptyConfirmed, PartialPage, AuthOrQuotaError, RateLimited, Timeout, Failure
}

internal data class ScheduleResult<T>(
    val outcome: ScheduleOutcome,
    val value: T? = null,
    val error: String? = null,
)

internal fun <T> scheduleFailure(status: Int?, error: String?): ScheduleResult<T> =
    ScheduleResult(when (status) {
        401, 402, 403 -> ScheduleOutcome.AuthOrQuotaError
        429 -> ScheduleOutcome.RateLimited
        408, 504 -> ScheduleOutcome.Timeout
        else -> ScheduleOutcome.Failure
    }, error = error)

// One instance per provider, credential and operation. Never hold the lock during I/O.
internal class ScheduleRequests<K, T>(private val now: () -> Long) {
    private data class Entry<T>(val result: ScheduleResult<T>, val expires: Long)
    private val cache = LinkedHashMap<K, Entry<T>>(32, 0.75f, true)
    private val pending = mutableMapOf<K, CompletableDeferred<ScheduleResult<T>>>()

    suspend fun get(key: K, refresh: Boolean = false, load: suspend () -> ScheduleResult<T>): ScheduleResult<T> {
        while (true) {
            currentCoroutineContext().ensureActive()
            val mine = CompletableDeferred<ScheduleResult<T>>()
            val active = synchronized(cache) {
                val entry = cache[key]
                if (entry != null && now() < entry.expires &&
                    (!refresh || entry.result.value == null)) return entry.result
                pending.getOrPut(key) { mine }
            }
            if (active !== mine) {
                try {
                    return active.await()
                } catch (e: CancellationException) {
                    // The owner may have left the screen. An active waiter can take over.
                    currentCoroutineContext().ensureActive()
                    continue
                }
            }
            try {
                val result = load()
                val ttl = when (result.outcome) {
                    ScheduleOutcome.Supported, ScheduleOutcome.EmptyConfirmed, ScheduleOutcome.PartialPage -> 300_000L
                    ScheduleOutcome.AuthOrQuotaError, ScheduleOutcome.RateLimited -> 60_000L
                    ScheduleOutcome.Timeout -> 5_000L
                    else -> 0L
                }
                synchronized(cache) {
                    if (ttl > 0) cache[key] = Entry(result, now() + ttl)
                    if (cache.size > 32) cache.remove(cache.keys.first())
                    pending.remove(key)
                }
                mine.complete(result)
                return result
            } catch (t: Throwable) {
                synchronized(cache) { pending.remove(key) }
                mine.completeExceptionally(t)
                throw t
            }
        }
    }
}
