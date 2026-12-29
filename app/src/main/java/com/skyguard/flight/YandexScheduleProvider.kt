package com.skyguard.flight

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal class YandexScheduleProvider(
    private val apiKey: String,
    private val api: YandexSchedulesApi,
    private val request: suspend (suspend () -> retrofit2.Response<YandexSearchResponse>) -> Fetch<YandexSearchResponse>,
    private val message: (Int) -> String,
    private val now: () -> Long = { android.os.SystemClock.elapsedRealtime() },
    private val log: (String) -> Unit = {},
) : ScheduleBoardProvider {
    override val coverage = ScheduleCoverage(tr("Яндекс Расписания", "Yandex Schedules"), "IATA", null, 100, true)

    private data class BoardKey(val station: String, val date: String, val departure: Boolean, val offset: Int)
    private data class RouteKey(val from: String, val to: String, val date: String)
    private val boards = ScheduleRequests<BoardKey, AirportBoardPage>(now)
    private val routes = ScheduleRequests<RouteKey, List<YandexSegmentDto>>(now)

    override suspend fun board(iata: String, date: String, isDeparture: Boolean, offset: Int,
                               bypassCache: Boolean): ScheduleResult<AirportBoardPage> {
        if (apiKey.isBlank()) return ScheduleResult(ScheduleOutcome.AuthOrQuotaError,
            error = message(R.string.board_source_missing))
        val station = iata.trim().uppercase()
        if (!AviationRegistry.isValidIata(station)) return ScheduleResult(ScheduleOutcome.Unsupported,
            error = message(R.string.board_iata_required))
        return boards.get(BoardKey(station, date, isDeparture, offset), bypassCache) {
            withContext(Dispatchers.IO) { loadBoard(station, date, isDeparture, offset) }
        }
    }

    private suspend fun loadBoard(station: String, date: String, departure: Boolean, offset: Int): ScheduleResult<AirportBoardPage> {
        val event = if (departure) "departure" else "arrival"
        val started = now()
        val result = withTimeoutOrNull(25_000) {
            request { api.schedule(apiKey, station, date, event, limit = coverage.boardPageSize, offset = offset) }
        } ?: return ScheduleResult(ScheduleOutcome.Timeout, error = message(R.string.board_yandex_timeout))
        val received = now()
        if (result.statusCode == 204 && offset == 0) return ScheduleResult(ScheduleOutcome.EmptyConfirmed,
            AirportBoardPage(emptyList(), null, 0, result.receivedAt))
        val response = result.value ?: return scheduleFailure(result.statusCode, result.error)
        response.error?.text?.let { return scheduleFailure(null, tr("Яндекс: %1\$s", "Yandex: %1\$s").format(java.util.Locale.ROOT, it)) }
        val total = response.pagination?.total
        val rows = response.schedule ?: response.segments ?: if (total == 0) emptyList() else return badPage()
        val next = offset + rows.size
        if (response.pagination?.offset?.let { it != offset } == true ||
            total != null && (next > total || rows.isEmpty() && offset < total) ||
            rows.isNotEmpty() && rows.all { it == null }) return badPage()
        val more = total?.let { next < it } ?: (rows.size >= coverage.boardPageSize)
        val page = AirportBoardPage(
            rows.filterNotNull().map { toFidsItem(it, departure).copy(receivedAt = result.receivedAt) },
            next.takeIf { more }, total, result.receivedAt,
        )
        log("Yandex board $station $event offset=$offset rows=${page.items.size} requestMs=${received-started} mappingMs=${now()-received}")
        return ScheduleResult(when {
            more -> ScheduleOutcome.PartialPage
            next == 0 -> ScheduleOutcome.EmptyConfirmed
            else -> ScheduleOutcome.Supported
        }, page)
    }

    private fun badPage() = ScheduleResult<AirportBoardPage>(ScheduleOutcome.Failure,
        error = message(R.string.board_page_error))

    override suspend fun route(from: String, to: String, date: String): ScheduleResult<List<YandexSegmentDto>> {
        if (apiKey.isBlank()) return ScheduleResult(ScheduleOutcome.AuthOrQuotaError,
            error = tr("Задайте ключ Яндекс.Расписаний в настройках", "Add a Yandex Schedules key in the settings"))
        val origin = selectedYandexAirport(from)
        val destination = selectedYandexAirport(to)
        if (origin == null || destination == null || origin == destination) {
            return ScheduleResult(ScheduleOutcome.Unsupported,
                error = tr("Для поиска маршрута выберите два конкретных аэропорта из реестра.", "To search a route, choose two specific airports from the list."))
        }
        return routes.get(RouteKey(origin, destination, date)) {
            val result = withTimeoutOrNull(25_000) {
                request { api.search(apiKey, origin, destination, date) }
            } ?: return@get ScheduleResult(ScheduleOutcome.Timeout, error = message(R.string.board_yandex_timeout))
            if (result.statusCode == 204) return@get ScheduleResult(ScheduleOutcome.EmptyConfirmed, emptyList())
            val response = result.value ?: return@get scheduleFailure(result.statusCode, result.error)
            response.error?.text?.let { return@get scheduleFailure(null, tr("Яндекс: %1\$s", "Yandex: %1\$s").format(java.util.Locale.ROOT, it)) }
            if (response.segments == null) return@get scheduleFailure(null, message(R.string.network_empty))
            val segments = withContext(Dispatchers.Default) {
                response.routeSegments()
                    .filter { !it.thread?.number.isNullOrBlank() && dateOf(it.departure) == date }
                    .filter { yandexAirportCode(it.from) == origin && yandexAirportCode(it.to) == destination }
                    .map { it.copy(receivedAt = result.receivedAt) }
            }
            ScheduleResult(if (segments.isEmpty()) ScheduleOutcome.EmptyConfirmed else ScheduleOutcome.Supported, segments)
        }
    }

    private fun yandexOtherAirport(seg: YandexSegmentDto, isDeparture: Boolean): AdbAirportDto? {
        val station = if (isDeparture) seg.to else seg.from
        val routeSeparator = Regex("""\s*(?:[-–—→]|\s{2,})\s*""")
        val title = station?.title?.takeIf(String::isNotBlank)
            ?: sequenceOf(seg.thread?.title, seg.thread?.shortTitle)
                .filterNotNull()
                .map { it.trim().split(routeSeparator, limit = 3) }
                .firstOrNull { it.size == 2 && it.none(String::isBlank) }
                ?.let { if (isDeparture) it.last() else it.first() }
        val nameForLookup = title
            ?.replaceFirst(Regex("""(?iu)^(аэропорт|а/п|airport)\s+"""), "")
            ?.replace(Regex("""\s*\([^)]*\)\s*$"""), "")
            ?.trim()
        val qualifier = title?.substringAfterLast('(', "")?.substringBefore(')')?.trim()?.takeIf(String::isNotBlank)
        val rawIata = station?.codes?.get("iata")?.trim()?.uppercase()?.takeIf(AviationRegistry::isValidIata)
        val rawIcao = station?.codes?.get("icao")?.trim()?.uppercase()?.takeIf(AviationRegistry::isValidIcao)
        // Guard against Yandex returning OSH (Oshkosh, USA) instead of OSS (Osh, Kyrgyzstan) for Russian/CIS flights.
        val oshFixedIata = if (rawIata == "OSH" && (
                title?.contains("ош", ignoreCase = true) == true && title.contains("oshkosh", ignoreCase = true).not() ||
                seg.thread?.number?.trim()?.uppercase()?.let { Regex("^(U6|SU|S7|DP|FV|UT|N4|WZ|EO|YC|YK|HY|KC|DV|SZ|QH|JQ)").containsMatchIn(it) } == true
            )
        ) "OSS" else rawIata
        val stationIdentity = station?.let {
            AirportIdentityResolver.resolveProviderStation(
                rawIata = oshFixedIata,
                rawIcao = rawIcao,
                stationCode = it.code,
                title = it.title,
            )
        }
        val airport = when {
            stationIdentity?.isResolved == true -> stationIdentity.airport
            oshFixedIata == "OSS" -> AviationRegistry.findAirport("OSS")
            stationIdentity?.confidence == AirportIdentityConfidence.CONFLICT || oshFixedIata != null || rawIcao != null -> null
            else -> nameForLookup?.let(AirportIdentityResolver::resolveBoardAirportLabel)
                ?: title?.let(AirportIdentityResolver::resolveBoardAirportLabel)
                ?: qualifier?.let(AirportIdentityResolver::resolveBoardAirportLabel)
        }
        if (airport != null) return AdbAirportDto(
            iata = airport.iata.takeIf(AviationRegistry::isValidIata),
            icao = airport.icao.takeIf(AviationRegistry::isValidIcao),
            name = airport.nameRu,
            municipalityName = airport.cityRu,
        )

        val hasConflict = stationIdentity?.confidence == AirportIdentityConfidence.CONFLICT
        if (title == null && (hasConflict || oshFixedIata == null && rawIcao == null)) return null
        return AdbAirportDto(iata = oshFixedIata.takeUnless { hasConflict }, icao = rawIcao.takeUnless { hasConflict }, name = title)
    }

    private fun toFidsItem(seg: YandexSegmentDto, isDeparture: Boolean): AdbFidsItemDto {
        val movement = AdbMovementDto(
            airport = yandexOtherAirport(seg, isDeparture),
            scheduledTime = AdbTimeDto(local = if (isDeparture) seg.departure else seg.arrival),
            terminal = knownTerminal((if (isDeparture) seg.departureTerminal else seg.arrivalTerminal) ?: seg.terminal),
        )
        return AdbFidsItemDto(
            number = seg.thread?.number,
            yandexThreadUid = seg.thread?.uid,
            oppositeScheduledTime = if (isDeparture) seg.arrival.takeIf { seg.to != null }
                else seg.departure.takeIf { seg.from != null },
            movement = movement,
            airline = AdbAirlineDto(name = seg.thread?.carrier?.title),
            aircraft = AdbAircraftDto(model = seg.thread?.vehicle),
        )
    }

    private fun yandexAirportCode(point: YandexStationDto?): String? =
        yandexAirportIdentity(point)?.airport?.iata?.takeIf(AviationRegistry::isValidIata)

    private fun selectedYandexAirport(code: String): String? {
        val selection = AirportIdentityResolver.resolveSearchInput(code)
        return selection.airport?.iata?.takeIf { selection.isResolved && AviationRegistry.isValidIata(it) }
    }

}

internal fun yandexAirportIdentity(point: YandexStationDto?): AirportIdentityResolution? {
    point ?: return null
    val resolution = AirportIdentityResolver.resolveProviderStation(
        rawIata = point.codes?.get("iata"),
        rawIcao = point.codes?.get("icao"),
        stationCode = point.code,
        title = point.title,
    )
    return resolution.takeIf(AirportIdentityResolution::isResolved)
}
