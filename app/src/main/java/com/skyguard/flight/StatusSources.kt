package com.skyguard.flight

import com.google.gson.Gson
import com.skyguard.flight.SkyGuardRepository.Companion.mergeFresh
import com.skyguard.flight.SkyGuardRepository.Companion.normalizeFlightNumber
import com.skyguard.flight.SkyGuardRepository.Companion.sameAircraftIdentity
import com.skyguard.flight.SkyGuardRepository.Companion.selectRefreshLeg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.Response
import kotlin.math.roundToInt

/** Обращение к источнику: данные или понятная причина отказа. Тексты приходят снаружи, поэтому класс проверяется без Android. */
internal class ProviderCalls(
    private val log: (String) -> Unit,
    private val text: (Int, Array<out Any>) -> String,
) {
    private val gson = Gson()

    suspend fun <T> call(provider: String, block: suspend () -> Response<T>): Fetch<T> =
        withContext(Dispatchers.IO) {
            val source = sourceName(provider)
            try {
                val r = block()
                when {
                    r.code() == 204 -> Fetch(
                        null, text(R.string.network_no_data, arrayOf(source)), r.code(),
                        r.raw().receivedResponseAtMillis.takeIf { it > 0 },
                    )
                    r.isSuccessful -> Fetch(r.body(),
                        if (r.body() == null) text(R.string.network_empty, arrayOf(source)) else null,
                        r.code(), r.raw().receivedResponseAtMillis.takeIf { it > 0 })
                    else -> {
                        val proxyError = if (source == "VariFlight") {
                            r.errorBody()?.string()?.let { body ->
                                runCatching { gson.fromJson(body, VariFlightSearchEnvelope::class.java) }.getOrNull()
                            }
                        } else null
                        val proxyMessage = safeVariFlightProxyError(proxyError?.error)
                        val providerStatus = proxyError?.providerStatus ?: proxyError?.diagnostic?.providerStatus
                        val providerStatusMessage = providerStatus?.let {
                            text(R.string.api_variflight_provider_status, arrayOf(it))
                        }
                        val reason = listOfNotNull("$source: ${httpReason(r.code())}", proxyMessage, providerStatusMessage)
                            .joinToString(" — ")
                        Fetch(null, reason, r.code(), diagnostic = proxyMessage,
                            providerStatus = providerStatus, providerDiagnostic = proxyError?.diagnostic)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: RequestDeferredException) {
                Fetch(null, "$source: ${e.message}", if (e.message?.endsWith("429") == true) 429 else null)
            } catch (e: Exception) {
                val errorType = e.javaClass.simpleName
                log("$source failed ($errorType)")
                Fetch(null, text(R.string.network_unreachable, arrayOf(source, errorType)),
                    if (e is java.net.SocketTimeoutException) 408 else null)
            }
        }

    private fun safeVariFlightProxyError(message: String?): String? {
        val safeMessages = setOf(
            "VariFlight provider returned an HTTP error",
            "VariFlight search tool returned an error",
            "VariFlight MCP returned an error",
            "VariFlight MCP transport failed",
            "VariFlight MCP response could not be parsed",
            "VariFlight search failed",
        )
        return message?.takeIf { it in safeMessages || it.matches(Regex("VariFlight HTTP [1-5][0-9]{2}")) }
    }

    private fun httpReason(code: Int): String = when (code) {
        400 -> text(R.string.http_bad_request, emptyArray())
        401 -> text(R.string.http_bad_key, emptyArray())
        403 -> text(R.string.http_denied, emptyArray())
        404 -> text(R.string.http_not_found, emptyArray())
        429 -> text(R.string.http_rate_limited, emptyArray())
        in 500..599 -> text(R.string.http_unavailable, arrayOf(code))
        else -> text(R.string.http_failure, arrayOf(code))
    }

    fun flightSearchDiagnostic(provider: String, statusCode: Int?, rows: Int, matches: Int): String? {
        if (!BuildConfig.DEBUG || statusCode == null) return null
        return text(R.string.text_flight_search_source_diagnostic, arrayOf(provider, statusCode, rows, matches))
    }
}

/**
 * Статус рейса: сначала OAG, затем AeroDataBox. API передаются снаружи, чтобы сбои источников проверялись на тестовом сервере.
 * Выбор ключей, лимиты и расписание Яндекса остаются в [SkyGuardRepository].
 */
internal class StatusSources(
    private val oag: OagFlightInfoApi,
    private val aeroDataBox: AeroDataBoxApi,
    private val calls: ProviderCalls,
) {
    suspend fun askOag(key: String, designator: OagDesignator, date: String, departure: String, arrival: String): Fetch<OagFlightResponse> {
        val response = calls.call(OAG_SOURCE) {
            oag.flight(key, designator.carrier, designator.number, date, departure, arrival)
        }
        val value = response.value ?: return response
        if (!value.paging?.next.isNullOrBlank()) return Fetch(null, statusCode = 422)
        return response.copy(value = value.copy(receivedAt = response.receivedAt))
    }

    suspend fun findAeroFlights(
        number: String,
        date: String,
        allowNetwork: () -> Boolean = { true },
        accept: (TrackedFlight) -> Boolean = { true },
    ): Fetch<List<TrackedFlight>> = lookupFlightNumberVariants(number) { query ->
        if (!allowNetwork()) return@lookupFlightNumberVariants Fetch(null)
        val response = calls.call("AeroDataBox") { aeroDataBox.flightByNumber(query, date) }
        val providerRows = response.value.orEmpty().filterNotNull()
        val flights = providerRows.asSequence()
            .filter { it.isCargo != true }
            .map { it.toTracked(date, response.receivedAt) }
            .filter { it.matchesFlightNumber(number) && it.date == date && accept(it) }
            .toList()
        Fetch(
            flights, response.error, response.statusCode, response.receivedAt,
            calls.flightSearchDiagnostic("AeroDataBox", response.statusCode, providerRows.size, flights.size),
        )
    }

    /** @param askOag null, если OAG сейчас спрашивать не нужно. */
    suspend fun refresh(
        flight: TrackedFlight,
        number: String,
        date: String,
        now: Long,
        oagChannel: String,
        oagConfigured: Boolean,
        aeroConfigured: Boolean,
        refreshStatus: Boolean,
        preferYandex: Boolean,
        reuseSchedule: Boolean,
        askOag: (suspend (TrackedFlight) -> Fetch<OagFlightResponse>?)?,
        allowAero: () -> Boolean,
        pausedUntil: () -> Long?,
        onAeroAttempt: () -> Unit = {},
    ): TrackedFlight {
        var original = flight
        val oagResponse = askOag?.invoke(original)
        val oagData = oagResponse?.value
        val designator = OagDesignator.from(number)
        val oag = if (oagData?.receivedAt != null && designator != null) {
            selectRefreshLeg(
                oagData.data.orEmpty().mapNotNull { it.toTrackedFlight(original, designator, oagData.receivedAt) },
                original,
            )
        } else null
        original = original.checked(oagChannel, oagResponse, oagData?.data?.size, oag != null)
        if (oag != null) {
            val updated = mergeFresh(original, oag).copy(statusIssue = null, statusAttemptedAt = now, statusErrorDetail = null)
            original = if (preferYandex) updated.copy(dataSource = "$YANDEX_SOURCE · $OAG_SOURCE") else updated
            if (original.hasLandedAtDestination(now)) {
                if (!original.needsArrivalDetails(now)) return original
            } else if (!original.aircraftReg.isNullOrBlank() && !original.departure?.gate.isNullOrBlank()) return original
        }

        val aeroResult = if (refreshStatus && aeroConfigured && allowAero()) {
            onAeroAttempt()
            findAeroFlights(number, date, allowNetwork = allowAero) { it.sameRoute(original) }
        } else null
        val aero = aeroResult?.let { selectRefreshLeg(it.value.orEmpty(), original) }
        original = original.checked("AeroDataBox", aeroResult, aeroResult?.value?.size, aero != null)
        val status = if (oag?.aircraftReg.isNullOrBlank() || aero?.aircraftReg.isNullOrBlank() ||
            sameAircraftIdentity(requireNotNull(oag), requireNotNull(aero))) aero
        else aero?.copy(aircraftReg = null, aircraftModeS = null, aircraftPhotoUrl = null, aircraftModel = null,
            live = null, aircraftPicture = null, operationalCallsign = null, callsign = null)
        // Between two early OAG checks nothing was asked, so the last answer still stands.
        val waitingForOag = askOag == null && aeroResult == null && original.statusAttemptedAt != null &&
            oagConfigured
        val issue = if (!refreshStatus || waitingForOag) original.statusIssue else if (oag != null || status?.hasRecognizedStatus == true) null else statusSourceIssue(
            configured = oagResponse != null || aeroConfigured,
            results = listOfNotNull(oagResponse, aeroResult),
        )
        val statusAttempted = refreshStatus && (oagResponse != null || aeroResult != null)
        val detail = if (issue == null || !statusAttempted) null else statusErrorDetail(
            listOf(
                "OAG" to oagResponse,
                "AeroDataBox" to aeroResult,
            )
        )
        val withStatus = (status?.let { mergeFresh(original, it.preserveUnknownStatusAsMissing()) } ?: original)
            .copy(
                statusIssue = issue,
                statusAttemptedAt = if (statusAttempted) now else original.statusAttemptedAt,
                statusErrorDetail = if (issue == null) null else (detail ?: original.statusErrorDetail),
                retryAt = pausedUntil(),
            )
        if (original.hasLandedAtDestination(now)) return withStatus.copy(
            status = original.status, statusSource = original.statusSource, statusRaw = original.statusRaw,
            statusUpdatedAt = original.statusUpdatedAt, arrivalAnchor = original.landingAnchor(now), live = null
        )
        return if (reuseSchedule && preferYandex && status != null)
            withStatus.copy(dataSource = "$YANDEX_SOURCE · ${status.dataSource}") else withStatus
    }
}

private fun AdbMovementDto.toEndpoint(): FlightEndpoint {
    val iataCode = airport?.iata
    val icaoCode = airport?.icao
    val localAirport = AviationRegistry.findAirport(
        iataCode = iataCode,
        icaoCode = icaoCode,
        title = airport?.shortName ?: airport?.name,
    )
    val estimate = revisedTime?.takeIf { !it.local.isNullOrBlank() || !it.utc.isNullOrBlank() } ?: predictedTime
    val actual = gateTime?.takeIf { !it.local.isNullOrBlank() || !it.utc.isNullOrBlank() } ?: runwayTime
    return FlightEndpoint(
        iata = localAirport?.iata ?: iataCode?.takeIf(AviationRegistry::isValidIata),
        icao = icaoCode?.takeIf(AviationRegistry::isValidIcao) ?: localAirport?.icao,
        airportName = localAirport?.nameRu ?: airport?.shortName ?: airport?.name,
        city = localAirport?.cityRu ?: airport?.municipalityName,
        lat = airport?.location?.lat ?: localAirport?.lat,
        lon = airport?.location?.lon ?: localAirport?.lon,
        timeZoneId = localAirport?.timeZoneId ?: airport?.timeZone,
        scheduled = scheduledTime?.local,
        revised = estimate?.local,
        actual = actual?.local,
        scheduledUtc = scheduledTime?.utc,
        revisedUtc = estimate?.utc,
        actualUtc = actual?.utc,
        terminal = terminal,
        gate = gate,
        checkInDesk = checkInDesk,
        baggageBelt = baggageBelt,
    )
}

internal fun AdbFlightDto.toTracked(requestDate: String, receivedAt: Long? = null): TrackedFlight {
    val now = receivedAt ?: System.currentTimeMillis()
    val dep = departure?.toEndpoint()?.withAssignmentObservation(AirportAssignmentSource.AERODATABOX, now)
    val arr = arrival?.toEndpoint()?.withAssignmentObservation(AirportAssignmentSource.AERODATABOX, now)
    val num = normalizeFlightNumber(number.orEmpty()).ifBlank { normalizeFlightNumber(callSign.orEmpty()) }
    val flightDate = dep?.scheduledDate ?: requestDate
    val live = location?.let { loc ->
        if (loc.problem(now) != null || loc.lat == null || loc.lon == null) return@let null
        val measured = sourceUtc(loc.reportedAtUtc, now) ?: return@let null
        LiveTelemetry(
            lat = loc.lat,
            lon = loc.lon,
            altitudeM = (loc.pressureAltitude?.meter ?: loc.altitude?.meter)?.roundToInt(),
            speedKmh = loc.groundSpeed?.kmPerHour?.roundToInt(),
            headingDeg = loc.trueTrack?.deg,
            source = "AeroDataBox",
            fetchedAt = measured,
        )
    }
    val airlineTitle = airline?.name ?: AviationRegistry.findAirline(airline?.iata ?: airline?.icao)?.nameRu
    val operatingCarrierIata = if (codeshareStatus.equals("IsOperator", ignoreCase = true)) {
        airline?.iata?.uppercase()?.takeIf { it.length == 2 }
            ?: AviationRegistry.findAirline(airline?.icao ?: num.takeWhile(Char::isLetter))?.iata
            ?: num.take(2).takeIf { num.length >= 6 && !num[2].isLetter() }
    } else null
    val callsignFallback = FlightIdentity.withCarrier(num, operatingCarrierIata) ?: num
    return TrackedFlight(
        id = flightLegId(num, flightDate, dep.airportKey(), arr.airportKey()),
        flightNumber = num,
        date = flightDate,
        callsign = FlightIdentity.callsign(callSign, callsignFallback),
        operationalCallsign = FlightIdentity.operational(callSign),
        airlineName = airlineTitle,
        operatingCarrierIata = operatingCarrierIata,
        status = FlightStatus.fromAeroDataBox(knownField(status)),
        statusRaw = knownField(status),
        departure = dep,
        arrival = arr,
        aircraftReg = aircraft?.reg,
        aircraftModeS = aircraft?.modeS,
        aircraftModel = aircraft?.model,
        aircraftPhotoUrl = aircraft?.image?.url,
        locationIssue = location?.problem(now),
        live = live,
        dataSource = "AeroDataBox",
        lastUpdated = now,
        scheduleUpdatedAt = now,
        statusUpdatedAt = (sourceUtc(lastUpdatedUtc, now) ?: now).takeIf { knownField(status) != null },
        scheduleSource = "AeroDataBox",
        statusSource = "AeroDataBox".takeIf { knownField(status) != null },
    )
}
