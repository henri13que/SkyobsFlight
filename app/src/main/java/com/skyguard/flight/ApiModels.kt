package com.skyguard.flight

import com.google.gson.annotations.SerializedName
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

// ===================== AeroDataBox (RapidAPI) =====================

data class AdbFlightDto(
    val number: String? = null,
    val callSign: String? = null,
    val status: String? = null,
    val codeshareStatus: String? = null,
    val isCargo: Boolean? = null,
    val lastUpdatedUtc: String? = null,
    val departure: AdbMovementDto? = null,
    val arrival: AdbMovementDto? = null,
    val aircraft: AdbAircraftDto? = null,
    val airline: AdbAirlineDto? = null,
    val location: AdbLocationDto? = null,
)

data class AdbMovementDto(
    val airport: AdbAirportDto? = null,
    val scheduledTime: AdbTimeDto? = null,
    val revisedTime: AdbTimeDto? = null,
    val predictedTime: AdbTimeDto? = null,
    val runwayTime: AdbTimeDto? = null,
    val gateTime: AdbTimeDto? = null,
    val terminal: String? = null,
    val gate: String? = null,
    val checkInDesk: String? = null,
    val baggageBelt: String? = null,
)

data class AdbAirportDto(
    val icao: String? = null,
    val iata: String? = null,
    val name: String? = null,
    val shortName: String? = null,
    val municipalityName: String? = null,
    val countryCode: String? = null,
    val timeZone: String? = null,
    val location: AdbGeoDto? = null,
)

data class AdbGeoDto(val lat: Double? = null, val lon: Double? = null)
data class AdbTimeDto(val utc: String? = null, val local: String? = null)
data class AdbAircraftDto(
    val reg: String? = null,
    val modeS: String? = null,
    val model: String? = null,
    val image: AdbImageDto? = null,
)

data class AdbImageDto(val url: String? = null)

data class AdbAircraftDetailsDto(
    val reg: String? = null,
    val serial: String? = null,
    val hexIcao: String? = null,
    val model: String? = null,
    val typeName: String? = null,
    val productionLine: String? = null,
    val rolloutDate: String? = null,
    val firstFlightDate: String? = null,
    val deliveryDate: String? = null,
    val ageYears: Double? = null,
    val airlineName: String? = null,
)
data class AdbAirlineDto(val name: String? = null, val iata: String? = null, val icao: String? = null)
data class AdbLocationDto(
    val lat: Double? = null,
    val lon: Double? = null,
    val pressureAltitude: AdbAltitudeDto? = null,
    val altitude: AdbAltitudeDto? = null,
    val groundSpeed: AdbSpeedDto? = null,
    val trueTrack: AdbTrackDto? = null,
    val reportedAtUtc: String? = null,
)

data class AdbAltitudeDto(val meter: Double? = null, val feet: Double? = null)
data class AdbSpeedDto(val kmPerHour: Double? = null, val kt: Double? = null)
data class AdbTrackDto(val deg: Double? = null)

data class AdbFidsResponseDto(
    val departures: List<AdbFidsItemDto>? = null,
    val arrivals: List<AdbFidsItemDto>? = null,
)

/** Элемент табло. movement = «другой конец» рейса + время в ЭТОМ аэропорту. */
data class AdbFidsItemDto(
    val number: String? = null,
    val oppositeScheduledTime: String? = null,
    @Transient val receivedAt: Long? = null,
    val yandexThreadUid: String? = null,
    @Transient val fromAeroBoard: Boolean = false,
    @Transient val fromVariFlightBoard: Boolean = false,
    val callSign: String? = null,
    val status: String? = null,
    val codeshareStatus: String? = null,
    val movement: AdbMovementDto? = null,
    val aircraft: AdbAircraftDto? = null,
    val airline: AdbAirlineDto? = null,
)

interface AeroDataBoxApi {
    @GET("flights/number/{number}/{date}")
    suspend fun flightByNumber(
        @Path("number") number: String,
        @Path("date") date: String,
        @Query("dateLocalRole") dateLocalRole: String = "Departure",
        @Query("withAircraftImage") withAircraftImage: Boolean = false,
        @Query("withLocation") withLocation: Boolean = true,
    ): Response<List<AdbFlightDto>>

    @GET("flights/number/{number}/{dateFrom}/{dateTo}")
    suspend fun flightHistory(
        @Path("number") number: String,
        @Path("dateFrom") dateFrom: String,
        @Path("dateTo") dateTo: String,
        @Query("dateLocalRole") dateLocalRole: String = "Departure",
        @Query("withAircraftImage") withAircraftImage: Boolean = false,
        @Query("withLocation") withLocation: Boolean = false,
    ): Response<List<AdbFlightDto>>

    @GET("flights/airports/iata/{code}")
    suspend fun airportFids(
        @Path("code") code: String,
        @Query("offsetMinutes") offsetMinutes: Int = -120,
        @Query("durationMinutes") durationMinutes: Int = 720,
        @Query("withLeg") withLeg: Boolean = false,
        @Query("direction") direction: String = "Both",
        @Query("withCancelled") withCancelled: Boolean = true,
        @Query("withCodeshared") withCodeshared: Boolean = false,
        @Query("withCargo") withCargo: Boolean = false,
        @Query("withPrivate") withPrivate: Boolean = false,
        @Query("withLocation") withLocation: Boolean = false,
    ): Response<AdbFidsResponseDto>

    @GET("flights/reg/{registration}/{dateFrom}/{dateTo}")
    suspend fun flightsByRegistration(
        @Path("registration") registration: String,
        @Path("dateFrom") firstDay: String,
        @Path("dateTo") lastDay: String,
        @Query("dateLocalRole") role: String = "Arrival",
        @Query("withAircraftImage") withAircraftImage: Boolean = false,
        @Query("withLocation") withLocation: Boolean = false,
    ): Response<List<AdbFlightDto>>

    @GET("aircrafts/{searchBy}/{searchParam}")
    suspend fun aircraft(
        @Path("searchBy") searchBy: String,
        @Path("searchParam") searchParam: String,
    ): Response<AdbAircraftDetailsDto>
}

// ===================== airplanes.live (ADS-B) =====================

data class AirplanesLiveResponse(val ac: List<AdsbAircraftDto>? = null, val now: Double? = null)

data class AdsbAircraftDto(
    val hex: String? = null,
    val r: String? = null,
    val t: String? = null,
    val desc: String? = null,
    val year: String? = null,
    @SerializedName("alt_baro") val altBaro: Any? = null,
    val gs: Double? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    @SerializedName("rr_lat") val rrLat: Double? = null,
    @SerializedName("rr_lon") val rrLon: Double? = null,
    val seen: Double? = null,
    @SerializedName("seen_pos") val seenPos: Double? = null,
    @SerializedName("baro_rate") val baroRate: Double? = null,
    val track: Double? = null,
    val squawk: String? = null,
    val flight: String? = null,
)

interface AirplanesLiveApi {
    @GET("v2/callsign/{callsign}")
    suspend fun byCallsign(@Path("callsign") callsign: String): Response<AirplanesLiveResponse>

    @GET("v2/registration/{reg}")
    suspend fun byRegistration(@Path("reg") reg: String): Response<AirplanesLiveResponse>
}

interface AdsbLolApi {
    @GET("v2/reg/{reg}")
    suspend fun byRegistration(@Path("reg") reg: String): Response<AirplanesLiveResponse>

    @GET("v2/hex/{hex}")
    suspend fun byHex(@Path("hex") hex: String): Response<AirplanesLiveResponse>

    @GET("v2/callsign/{callsign}")
    suspend fun byCallsign(@Path("callsign") callsign: String): Response<AirplanesLiveResponse>
}

interface AdsbFiApi {
    @GET("v2/registration/{reg}")
    suspend fun byRegistration(@Path("reg") reg: String): Response<AirplanesLiveResponse>

    @GET("v2/hex/{hex}")
    suspend fun byHex(@Path("hex") hex: String): Response<AirplanesLiveResponse>

    @GET("v2/callsign/{callsign}")
    suspend fun byCallsign(@Path("callsign") callsign: String): Response<AirplanesLiveResponse>
}

// ===================== Яндекс.Расписания =====================

data class YandexSearchResponse(
    val segments: List<YandexSegmentDto?>? = null,
    val schedule: List<YandexSegmentDto?>? = null,
    val error: YandexErrorDto? = null,
    val pagination: YandexPaginationDto? = null,
)

internal fun YandexSearchResponse.routeSegments(): List<YandexSegmentDto> =
    segments.orEmpty().filterNotNull().distinct()

data class YandexPaginationDto(val total: Int? = null, val offset: Int? = null)

data class YandexErrorDto(val text: String? = null)

data class YandexCopyrightResponse(val copyright: YandexCopyright? = null)

data class YandexCopyright(
    val url: String? = null,
    val text: String? = null,
    @SerializedName("logo_hy") val logoHorizontalColor: String? = null,
    @SerializedName("logo_hd") val logoHorizontalMono: String? = null,
    @SerializedName("logo_vy") val logoVerticalColor: String? = null,
    @SerializedName("logo_vd") val logoVerticalMono: String? = null,
)

data class YandexSegmentDto(
    val thread: YandexThreadDto? = null,
    val from: YandexStationDto? = null,
    val to: YandexStationDto? = null,
    val departure: String? = null,
    val arrival: String? = null,
    @SerializedName("departure_terminal") val departureTerminal: String? = null,
    @SerializedName("arrival_terminal") val arrivalTerminal: String? = null,
    val duration: Double? = null,
    val terminal: String? = null,
    @Transient val receivedAt: Long? = null,
)

data class YandexStationDto(
    val code: String? = null,
    val title: String? = null,
    val codes: Map<String, String?>? = null,
)

data class YandexRouteResponse(
    val number: String? = null,
    val stops: List<YandexRouteStop?>? = null,
    val error: YandexErrorDto? = null,
    val vehicle: String? = null,
    val carrier: YandexCarrierDto? = null,
)

data class YandexRouteStop(
    val station: YandexStationDto? = null,
    val departure: String? = null,
    val arrival: String? = null,
    val terminal: String? = null,
)

data class YandexThreadDto(
    val uid: String? = null,
    val title: String? = null,
    @SerializedName("short_title") val shortTitle: String? = null,
    val number: String? = null,
    val carrier: YandexCarrierDto? = null,
    val vehicle: String? = null,
)

data class YandexCarrierDto(val title: String? = null)

interface YandexSchedulesApi {
    @GET("copyright/")
    suspend fun copyright(
        @Query("apikey") apikey: String,
        @Query("format") format: String = "json",
    ): Response<YandexCopyrightResponse>

    @GET("thread/")
    suspend fun thread(
        @Query("apikey") apikey: String,
        @Query("uid") uid: String,
        @Query("date") date: String,
        @Query("show_systems") showSystems: String = "all",
    ): Response<YandexRouteResponse>

    @GET("search/")
    suspend fun search(
        @Query("apikey") apikey: String,
        @Query("from") from: String,
        @Query("to") to: String,
        @Query("date") date: String,
        @Query("format") format: String = "json",
        @Query("transport_types") transportTypes: String = "plane",
        @Query("system") system: String = "iata",
        @Query("show_systems") showSystems: String = "all",
        @Query("limit") limit: Int = 200,
    ): Response<YandexSearchResponse>

    @GET("schedule/")
    suspend fun schedule(
        @Query("apikey") apikey: String,
        @Query("station") station: String,
        @Query("date") date: String,
        @Query("event") event: String,
        @Query("format") format: String = "json",
        @Query("transport_types") transportTypes: String = "plane",
        @Query("system") system: String = "iata",
        @Query("show_systems") showSystems: String = "all",
        @Query("limit") limit: Int = 200,
        @Query("offset") offset: Int = 0,
    ): Response<YandexSearchResponse>
}

// ===================== Planespotters / METAR =====================

data class PlanespottersResponse(val photos: List<PlanespottersPhotoDto?>? = null)
data class PlanespottersPhotoDto(
    val thumbnail: PlanespottersImageDto? = null,
    val photographer: String? = null,
    val link: String? = null,
    @com.google.gson.annotations.SerializedName("thumbnail_large") val large: PlanespottersImageDto? = null,
)

data class AircraftPicture(val registration: String, val url: String, val author: String, val page: String, val license: String? = null,
    /** Когда ответ получен от сервиса. */ val fetchedAt: Long? = null)

internal fun PlanespottersResponse.picture(reg: String) = pictures(reg).firstOrNull()

internal fun PlanespottersResponse.pictures(reg: String): List<AircraftPicture> =
    photos.orEmpty().filterNotNull().take(3).flatMap { photo ->
        val author = photo.photographer?.trim()?.takeIf(String::isNotBlank) ?: return@flatMap emptyList()
        val page = photo.link?.takeIf { it.startsWith("https://www.planespotters.net/photo/") } ?: return@flatMap emptyList()
        listOfNotNull(photo.large?.src, photo.thumbnail?.src).filter { it.startsWith("https://") }.distinct().map {
            AircraftPicture(SkyGuardRepository.normalizeRegKey(reg), it, author, page)
        }
    }

internal val TrackedFlight.providerPhoto: String?
    get() = aircraftPhotoUrl?.takeIf { it.startsWith("https://") && !it.contains("planespotters", true) }

internal val TrackedFlight.matchedPicture: AircraftPicture?
    get() = aircraftPicture?.takeIf { !aircraftReg.isNullOrBlank() &&
        it.registration == SkyGuardRepository.normalizeRegKey(aircraftReg) && !it.expired() }

/** Planespotters разрешает хранить ответ не дольше суток, а сами снимки не разрешает хранить совсем. */
internal const val SPOTTERS_LIMIT = 24 * 3_600_000L
internal val AircraftPicture.fromSpotters: Boolean get() = page.startsWith("https://www.planespotters.net/")
internal fun AircraftPicture.expired(now: Long = System.currentTimeMillis(), play: Boolean = Edition.play): Boolean =
    play && fromSpotters && (fetchedAt == null || now - fetchedAt !in 0 until SPOTTERS_LIMIT)
internal fun TrackedFlight.withoutExpiredPicture(): TrackedFlight =
    if (aircraftPicture?.expired() == true) copy(aircraftPicture = null) else this

/** Запрос снимка: чужие снимки из Planespotters не попадают ни в файлы, ни в память после показа. */
internal fun photoRequest(context: android.content.Context, picture: AircraftPicture): coil.request.ImageRequest =
    coil.request.ImageRequest.Builder(context).data(picture.url).apply {
        if (Edition.play && picture.fromSpotters) {
            diskCachePolicy(coil.request.CachePolicy.DISABLED)
            memoryCachePolicy(coil.request.CachePolicy.DISABLED)
            setHeader("User-Agent", Edition.photoAgent)
        }
    }.build()

data class PlanespottersImageDto(val src: String? = null)

interface PlanespottersApi {
    @retrofit2.http.Headers("User-Agent: SkyObs/3.3.4 (+https://github.com/henri13que/SkyobsFlight)")
    @GET("pub/photos/reg/{reg}")
    suspend fun photosByReg(@Path("reg") reg: String): Response<PlanespottersResponse>
}

data class MetarDto(
    val icaoId: String? = null,
    val reportTime: String? = null,
    val temp: Double? = null,
    val wspd: Double? = null,
    val wgst: Double? = null,
    val visib: Any? = null,
    val wxString: String? = null,
    val rawOb: String? = null,
)

interface AviationWeatherApi {
    @GET("api/data/metar")
    suspend fun metar(
        @Query("ids") icaoCodes: String,
        @Query("format") format: String = "json",
    ): retrofit2.Response<List<MetarDto>>
}
