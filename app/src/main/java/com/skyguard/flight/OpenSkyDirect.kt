package com.skyguard.flight

import com.google.gson.JsonArray
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.Response
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Query

internal interface OpenSkyAuthApi {
    @FormUrlEncoded
    @POST("auth/realms/opensky-network/protocol/openid-connect/token")
    suspend fun token(
        @Field("client_id") clientId: String,
        @Field("client_secret") clientSecret: String,
        @Field("grant_type") grant: String = "client_credentials",
    ): Response<OpenSkyAccessToken>
}

internal data class OpenSkyAccessToken(
    @SerializedName("access_token") val accessToken: String? = null,
    @SerializedName("expires_in") val expiresIn: Long? = null,
)

internal object OpenSkyPersonalSession {
    private val mutex = Mutex()
    private var session: Session? = null

    suspend fun invalidate(bearer: String) = mutex.withLock {
        if (session?.bearer == bearer) session = null
    }

    private data class Session(val client: String, val secret: String, val bearer: String, val expiresAt: Long)

    suspend fun authorize(client: String, secret: String, fetch: suspend () -> Fetch<OpenSkyAccessToken>): Fetch<String> =
        mutex.withLock {
            val now = System.currentTimeMillis()
            session?.takeIf { it.client == client && it.secret == secret && now < it.expiresAt }?.let {
                return@withLock Fetch(it.bearer)
            }
            val result = fetch()
            val token = result.value?.accessToken?.takeIf(String::isNotBlank)
            if (token == null) return@withLock Fetch(null, result.error, result.statusCode)
            val bearer = "Bearer $token"
            val lifetime = result.value?.expiresIn ?: 0
            session = Session(client, secret, bearer, now + (lifetime - 30).coerceAtLeast(0L) * 1000)
            Fetch(bearer)
        }
}

internal interface OpenSkyPersonalApi {
    @GET("api/states/all")
    suspend fun states(
        @Header("Authorization") bearer: String?,
        @Query("icao24") aircraft: String,
        @Query("extended") extended: Int = 1,
    ): Response<OpenSkyStateVectors>

    @GET("api/tracks/all")
    suspend fun track(@Header("Authorization") bearer: String, @Query("icao24") hex: String,
        @Query("time") seconds: Long): Response<ArchivedTrack>

    @GET("api/flights/arrival")
    suspend fun arrivals(
        @Header("Authorization") bearer: String,
        @Query("airport") airport: String,
        @Query("begin") begin: Long,
        @Query("end") end: Long,
    ): Response<List<OpenSkyDirectLeg>>
}

internal data class OpenSkyStateVectors(val time: Long? = null, val states: List<JsonArray>? = null) {
    fun stateFor(hex: String): OpenSkyProxyState? {
        val address = hex.openSkyHex() ?: return null
        val row = states.orEmpty().firstOrNull {
            it.getOrNull(0)?.takeIf { field -> field.isJsonPrimitive && field.asJsonPrimitive.isString }
                ?.asString.openSkyHex() == address
        } ?: return null
        fun text(index: Int) = row.getOrNull(index)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
        fun long(index: Int) = row.getOrNull(index)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asLong
        fun double(index: Int) = row.getOrNull(index)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble
        fun flag(index: Int) = row.getOrNull(index)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean
        return OpenSkyProxyState(
            icao24 = address, callsign = text(1), originCountry = text(2), observedAt = long(3),
            lastContact = long(4), longitude = double(5), latitude = double(6), barometricMeters = double(7),
            onGround = flag(8), speedMetersPerSecond = double(9), headingDegrees = double(10),
            sensors = row.getOrNull(12)?.takeIf { it.isJsonArray }?.asJsonArray
                ?.mapNotNull { it.takeIf { value -> value.isJsonPrimitive && value.asJsonPrimitive.isNumber }?.asLong }?.take(128),
            verticalRate = double(11), geometricMeters = double(13), squawk = text(14), spi = flag(15),
            positionSource = long(16)?.toInt(), category = long(17)?.toInt(), snapshotAt = time,
            altitudeMeters = double(13) ?: double(7),
        )
    }
}

private fun JsonArray.getOrNull(index: Int) = if (index < size()) get(index) else null

internal data class OpenSkyDirectLeg(
    val icao24: String? = null,
    val callsign: String? = null,
    val estDepartureAirport: String? = null,
    val estArrivalAirport: String? = null,
    val firstSeen: Long? = null,
    val lastSeen: Long? = null,
    val estDepartureAirportHorizDistance: Long? = null,
    val estDepartureAirportVertDistance: Long? = null,
    val estArrivalAirportHorizDistance: Long? = null,
    val estArrivalAirportVertDistance: Long? = null,
    val departureAirportCandidatesCount: Long? = null,
    val arrivalAirportCandidatesCount: Long? = null,
) {
    private fun estimates() = listOfNotNull(
        estDepartureAirportHorizDistance?.takeIf { it >= 0 }?.let { "estDepartureAirportHorizDistance" to it },
        estDepartureAirportVertDistance?.takeIf { it >= 0 }?.let { "estDepartureAirportVertDistance" to it },
        estArrivalAirportHorizDistance?.takeIf { it >= 0 }?.let { "estArrivalAirportHorizDistance" to it },
        estArrivalAirportVertDistance?.takeIf { it >= 0 }?.let { "estArrivalAirportVertDistance" to it },
        departureAirportCandidatesCount?.takeIf { it >= 0 }?.let { "departureAirportCandidatesCount" to it },
        arrivalAirportCandidatesCount?.takeIf { it >= 0 }?.let { "arrivalAirportCandidatesCount" to it },
    ).toMap().takeIf { it.isNotEmpty() }

    fun history() = OpenSkyProxyHistoryFlight(icao24, callsign, estDepartureAirport, estArrivalAirport, firstSeen, lastSeen, estimates())

    fun inbound() = OpenSkyProxyInbound(icao24, callsign, estDepartureAirport, estArrivalAirport, firstSeen, lastSeen, estimates())
}

internal val ApiKeys.hasPersonalOpenSky: Boolean
    get() = openSkyClientId.isNotBlank() && openSkyClientSecret.isNotBlank()

internal fun uniqueRegistrationHex(lines: Sequence<String>, registration: String): String? =
    lines.filter { it.startsWith(registration + "\t") }
        .mapNotNull { it.substringAfter('\t').substringBefore('\t').openSkyHex() }
        .distinct().take(2).toList().singleOrNull()

internal fun openSkyHint(keys: ApiKeys, flight: TrackedFlight, now: Long): Int = when {
    !keys.openSkyLicenseConfirmed -> R.string.os_license320
    keys.skyChannel == SkyChannel.INVALID -> R.string.os_setup320
    flight.status?.isFinal == true || flight.archivedByEstimate == true || flight.hasLandedAtDestination(now) -> R.string.os_final320
    flight.skyAttempt?.result == "unverified" -> R.string.os_verify321
    !flight.hasDeparted(now) && flight.skyAttempt == null -> R.string.os_wait320
    flight.aircraftModeS.openSkyHex() == null && flight.aircraftReg.isNullOrBlank() -> R.string.os_aircraft320
    flight.skyAttempt?.result == "wrongHex" -> R.string.os_hex_conflict
    flight.skyAttempt?.result == "stale" -> R.string.os_stale320
    flight.skyAttempt?.result == "forbidden" -> R.string.api_opensky_rejected
    flight.skyAttempt?.result == "callsign" -> R.string.os_mismatch321
    flight.skyAttempt?.result == "network" -> R.string.os_network322
    flight.skyAttempt?.result == "auth" -> R.string.api_opensky_rejected
    flight.skyAttempt?.result == "quota" -> R.string.api_opensky_rate_limited
    flight.skyAttempt?.result == "empty" -> R.string.os_empty321
    flight.skyAttempt?.result == "invalid" -> R.string.os_invalid321
    flight.aircraftModeS.openSkyHex() == null -> R.string.os_reg320
    flight.lastOpenSky?.let { flight.validObservation(it, now) && now - it.fetchedAt in 0..120_000L } == true -> R.string.os_live320
    else -> R.string.os_stale320
}

internal enum class SkyChannel { PUBLIC, PERSONAL, PROXY, INVALID }

internal val ApiKeys.skyChannel: SkyChannel
    get() = when {
        openSkyUseProxy -> if (ProxyConfig.from(openSkyProxyUrl, openSkyProxyToken) != null)
            SkyChannel.PROXY else SkyChannel.INVALID
        hasPersonalOpenSky -> SkyChannel.PERSONAL
        openSkyClientId.isBlank() && openSkyClientSecret.isBlank() -> SkyChannel.PUBLIC
        else -> SkyChannel.INVALID
    }

internal fun skyError(code: Int?): String = when (code) {
    401, 403 -> "auth"
    429 -> "quota"
    204, 404, in 200..299 -> "empty"
    else -> "network"
}
