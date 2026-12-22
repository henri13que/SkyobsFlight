package com.skyguard.flight

import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Query
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneOffset

internal const val OAG_SOURCE = "OAG Flight Info"

internal interface OagFlightInfoApi {
    @GET("flight-instances/")
    suspend fun flight(
        @Header("Subscription-Key") key: String,
        @Query("CarrierCode") carrier: String,
        @Query("FlightNumber") number: Int,
        @Query("DepartureDateTime") date: String,
        @Query("DepartureAirport") departure: String?,
        @Query("ArrivalAirport") arrival: String?,
        @Query("version") version: String = "v2",
        @Query("Content") content: String = "Status",
        @Query("CodeType") codeType: String = "IATA",
        @Query("Limit") limit: Int = 10,
    ): Response<OagFlightResponse>
}

internal data class OagPaging(val next: String? = null)

internal data class OagFlightResponse(
    val data: List<OagFlight>? = null,
    val receivedAt: Long? = null,
    val paging: OagPaging? = null,
)

internal data class OagFlight(
    val carrier: OagCodes? = null,
    val flightNumber: Int? = null,
    val serviceSuffix: String? = null,
    val departure: OagScheduledEndpoint? = null,
    val arrival: OagScheduledEndpoint? = null,
    val statusDetails: List<OagStatus>? = null,
) {
    fun toSearchFlight(number: String, date: String, designator: OagDesignator, receivedAt: Long): TrackedFlight? {
        val from = departure?.airport?.iata?.takeIf(AviationRegistry::isValidIata) ?: return null
        val to = arrival?.airport?.iata?.takeIf(AviationRegistry::isValidIata) ?: return null
        if (from == to) return null
        val seed = TrackedFlight(
            id = "$number:$date:$from:$to",
            flightNumber = number,
            date = date,
            departure = FlightEndpoint(iata = from),
            arrival = FlightEndpoint(iata = to),
        )
        return toTrackedFlight(seed, designator, receivedAt, requireStatus = false)
    }

    fun toTrackedFlight(
        original: TrackedFlight,
        designator: OagDesignator,
        receivedAt: Long,
        requireStatus: Boolean = true,
    ): TrackedFlight? {
        if (carrier?.iata != designator.carrier || flightNumber != designator.number ||
            serviceSuffix.orEmpty() != designator.suffix || departure?.date?.local != original.date ||
            departure?.airport?.iata != original.departure?.iata || arrival?.airport?.iata != original.arrival?.iata
        ) return null

        val statuses = statusDetails.orEmpty().filterNot { it.irregularOperationType.equals("Recovery", true) }
        val status = statuses.singleOrNull()
        val normalized = when {
            status?.irregularOperationType.equals("Diversion", true) -> FlightStatus.DIVERTED
            else -> when (status?.state?.lowercase()) {
                "scheduled" -> {
                    if (status.departure?.estimatedTime?.outGateTimeliness.equals("Delayed", true)) {
                        FlightStatus.DELAYED
                    } else {
                        FlightStatus.EXPECTED
                    }
                }
                "outgate" -> FlightStatus.EXPECTED
                "inair" -> FlightStatus.EN_ROUTE
                "landed", "ingate" -> FlightStatus.ARRIVED
                "canceled", "cancelled" -> FlightStatus.CANCELED
                else -> null
            }
        }
        if (requireStatus && normalized == null) return null
        if (normalized == FlightStatus.EXPECTED && original.status in setOf(
                FlightStatus.CHECK_IN, FlightStatus.BOARDING, FlightStatus.GATE_CLOSED,
                FlightStatus.DEPARTED, FlightStatus.EN_ROUTE, FlightStatus.APPROACHING
            )
        ) return null

        return TrackedFlight(
            id = original.id,
            flightNumber = original.flightNumber,
            date = original.date,
            departure = departure?.endpoint(status?.departure, receivedAt, departure = true),
            arrival = arrival?.endpoint(
                status?.arrival.takeUnless { normalized == FlightStatus.DIVERTED },
                receivedAt,
                departure = false,
            ),
            takeoffUtc = status?.departure?.actualTime?.offGround?.instant(),
            touchdownUtc = status?.arrival?.actualTime?.onGround?.instant()?.takeUnless { normalized == FlightStatus.DIVERTED },
            atGateUtc = status?.arrival?.actualTime?.inGate?.instant()?.takeUnless { normalized == FlightStatus.DIVERTED },
            status = normalized,
            statusRaw = status?.state,
            aircraftReg = status?.equipment?.aircraftRegistrationNumber,
            dataSource = OAG_SOURCE,
            lastUpdated = receivedAt,
            scheduleUpdatedAt = receivedAt.takeIf {
                departure?.scheduledLocal() != null || departure?.scheduledUtc() != null
            },
            scheduleSource = OAG_SOURCE.takeIf {
                departure?.scheduledLocal() != null || departure?.scheduledUtc() != null
            },
            statusUpdatedAt = receivedAt.takeIf { normalized != null },
            statusSource = OAG_SOURCE.takeIf { normalized != null },
        )
    }
}

internal data class OagDesignator(val carrier: String, val number: Int, val suffix: String) {
    companion object {
        fun from(number: String): OagDesignator? {
            val parts = FlightIdentity.parse(number) ?: return null
            val numeric = parts.digits.toIntOrNull()?.takeIf { it > 0 } ?: return null
            return OagDesignator(parts.iataCarrier, numeric, parts.suffix)
        }
    }
}

internal data class OagCodes(val iata: String? = null, val icao: String? = null)

internal data class OagClock(val local: String? = null, val utc: String? = null) {
    fun instant(): String? {
        val value = utc?.takeIf(String::isNotBlank) ?: return null
        return runCatching { OffsetDateTime.parse(value).toInstant().toString() }.getOrNull()
            ?: runCatching { Instant.parse(value + "Z").toString() }.getOrNull()
    }
}

internal data class OagScheduledEndpoint(
    val airport: OagCodes? = null,
    val date: OagClock? = null,
    val time: OagClock? = null,
) {
    private fun dateTime(day: String?, clock: String?): String? {
        if (day == null || clock == null) return null
        return runCatching { LocalDate.parse(day).atTime(LocalTime.parse(clock)).toString() }.getOrNull()
    }

    fun scheduledLocal(): String? = dateTime(date?.local, time?.local)

    fun scheduledUtc(): String? = dateTime(date?.utc, time?.utc)?.let { value ->
        java.time.LocalDateTime.parse(value).toInstant(ZoneOffset.UTC).toString()
    }

    fun endpoint(status: OagEndpointStatus?, receivedAt: Long, departure: Boolean): FlightEndpoint {
        val estimate = if (departure) status?.estimatedTime?.outGate ?: status?.estimatedTime?.offGround
            else status?.estimatedTime?.inGate ?: status?.estimatedTime?.onGround
        val actual = if (departure) status?.actualTime?.offGround
            else status?.actualTime?.onGround ?: status?.actualTime?.inGate
        val terminal = knownField(status?.actualTerminal)
        val gate = knownField(status?.gate)
        return FlightEndpoint(
            iata = airport?.iata,
            icao = airport?.icao,
            scheduled = scheduledLocal(),
            scheduledUtc = scheduledUtc(),
            revised = estimate?.local,
            revisedUtc = estimate?.instant(),
            actual = actual?.local,
            actualUtc = actual?.instant(),
            terminal = terminal,
            gate = gate,
            checkInDesk = knownField(status?.checkInCounter),
            baggageBelt = knownField(status?.baggage),
            terminalEvidence = terminal?.let { AirportAssignmentEvidence(AirportAssignmentSource.OAG, confirmedAt = receivedAt) },
            gateEvidence = gate?.let { AirportAssignmentEvidence(AirportAssignmentSource.OAG, confirmedAt = receivedAt) },
        )
    }
}

internal data class OagStatus(
    val state: String? = null,
    val irregularOperationType: String? = null,
    val departure: OagEndpointStatus? = null,
    val arrival: OagEndpointStatus? = null,
    val equipment: OagEquipment? = null,
)

internal data class OagEquipment(val aircraftRegistrationNumber: String? = null)

internal data class OagEndpointStatus(
    val gate: String? = null,
    val actualTerminal: String? = null,
    val checkInCounter: String? = null,
    val baggage: String? = null,
    val estimatedTime: OagEventTimes? = null,
    val actualTime: OagEventTimes? = null,
)

internal data class OagEventTimes(
    val outGate: OagClock? = null,
    val offGround: OagClock? = null,
    val inGate: OagClock? = null,
    val onGround: OagClock? = null,
    val outGateTimeliness: String? = null,
)

internal interface OagConnectionsApi {
    @GET("connections/")
    suspend fun connections(
        @Header("Subscription-Key") key: String,
        @Query("OriginAirport") origin: String,
        @Query("DestinationAirport") destination: String,
        @Query("ConnectingAirport") connecting: String,
        @Query("DepartureDate") date: String,
        @Query("version") version: String = "v1",
    ): Response<com.google.gson.JsonElement>
}

internal interface OagMasterDataApi {
    @GET("masterdata/airlines/")
    suspend fun airline(
        @Header("Subscription-Key") key: String,
        @Query("CarrierCode") code: String,
        @Query("version") version: String = "v1",
    ): Response<com.google.gson.JsonElement>
}
