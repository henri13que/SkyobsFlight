package com.skyguard.flight

internal class SkyRegistrySchema(header: String) {
    private val columns = parseCsvFields(header).map { it.trim().removePrefix("\uFEFF").lowercase() }
    init { require(columns.containsAll(listOf("registration","icao24","model","built","status","firstflightdate"))) }
    fun row(line: String): String? {
        val cells = parseCsvFields(line)
        if (cells.size != columns.size) return null
        fun field(name: String) = cells[columns.indexOf(name)].trim().replace('\t',' ')
        val reg = SkyGuardRepository.normalizeRegKey(field("registration"))
        val hex = field("icao24").openSkyHex().orEmpty()
        if (reg.isEmpty() && hex.isEmpty()) return null
        val year = field("built").take(4).toIntOrNull()?.takeIf { it in 1900..java.time.Year.now().value }
        val first = field("firstflightdate").take(10)
        return listOf(reg,hex,year?.toString().orEmpty(),field("model"),
            first.takeIf { it.length == 10 && runCatching { java.time.LocalDate.parse(it) }.isSuccess }.orEmpty(),
            field("status")).joinToString("\t")
    }
}

internal fun sourceUtc(value: String?, now: Long) =
    airportInstant(null, value, null)?.toEpochMilli()?.takeIf { it in 1..now }

internal fun TrackedFlight.landingAnchor(now: Long) = arrivalAnchor ?: sourceUtc(touchdownUtc, now)
    ?: arrival?.actualInstant?.toEpochMilli()?.takeIf { it <= now } ?: statusUpdatedAt ?: lastUpdated

internal fun TrackedFlight.needsArrivalDetails(now: Long): Boolean =
    hasLandedAtDestination(now) && (touchdownUtc != null || statusRaw.equals("landed", true) && statusSource.equals("OAG Flight Info", true)) &&
        (atGateUtc == null || arrival?.baggageBelt.isNullOrBlank() || arrival?.gate.isNullOrBlank()) &&
        landingAnchor(now)?.let { now - it in 0 until 1_800_000L } == true

internal class PendingRequests<T> {
    private val running = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.CompletableDeferred<T>>()
    suspend fun get(key: String, request: suspend () -> T): T {
        val result = kotlinx.coroutines.CompletableDeferred<T>()
        running.putIfAbsent(key, result)?.let { return it.await() }
        try {
            return request().also { result.complete(it) }
        } catch (failure: Throwable) {
            result.completeExceptionally(failure)
            throw failure
        } finally {
            running.remove(key, result)
        }
    }
}

internal fun AdbLocationDto.problem(now: Long): String? {
    val at = sourceUtc(reportedAtUtc, now) ?: return tr("Нет достоверного времени измерения", "No reliable measurement time")
    if (now - at > 120_000L) return tr("Измерение старше двух минут", "The measurement is over two minutes old")
    if (lat == null || lon == null || lat !in -90.0..90.0 || lon !in -180.0..180.0) return tr("Некорректные координаты", "Invalid coordinates")
    return null
}
