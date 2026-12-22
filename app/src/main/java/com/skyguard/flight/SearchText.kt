package com.skyguard.flight

import java.text.Normalizer

private val cyrillic = "абвгдежзийклмнопрстуфхцчшщъыьэюя"
private val latin = listOf(
    "a", "b", "v", "g", "d", "e", "zh", "z", "i", "i", "k", "l", "m", "n", "o", "p", "r",
    "s", "t", "u", "f", "h", "ts", "ch", "sh", "shch", "", "y", "", "e", "yu", "ya",
)
private val accents = Regex("\\p{M}+")
private val separators = Regex("[^\\p{L}\\p{Nd}]+")

private fun latinSearchText(value: String): String = buildString {
    value.lowercase().replace('ё', 'е').forEach { ch ->
        val index = cyrillic.indexOf(ch)
        if (index < 0) append(ch) else append(latin[index])
    }
}

internal fun searchText(value: String): String =
    Normalizer.normalize(latinSearchText(value), Normalizer.Form.NFD)
        .replace(accents, "")
        .replace(separators, " ")
        .trim()

internal fun airportSearchText(value: String): String = searchText(value)
    .replace("ye", "e").replace("kh", "h").replace("ts", "c")

private const val cyrillicLookalikes = "АВЕКМНОРСТУХ"
private const val latinLookalikes = "ABEKMHOPCTYX"

private val flightLabel = Regex("""^(?:рейс|flight)\s*[:#]?\s*""", RegexOption.IGNORE_CASE)
private val copyFormatting = Regex("""[\u200B\u200E\u200F\u2066-\u2069\uFEFF]""")

private val cyrillicAirlineMap = mapOf(
    "СУ" to "SU", "С7" to "S7", "ДП" to "DP", "У6" to "U6", "УТ" to "UT",
    "ФВ" to "FV", "Н4" to "N4", "ВЗ" to "WZ", "А4" to "A4", "5Н" to "5N",
    "7Р" to "7R", "И8" to "I8", "Р3" to "R3", "6Р" to "6R", "ИО" to "IO",
    "ТК" to "TK", "ЛХ" to "LH", "АФЛ" to "SU", "СБИ" to "S7", "ПБД" to "DP",
    "СВР" to "U6", "УТА" to "UT", "СДМ" to "FV", "НВС" to "N4", "РВЗ" to "WZ",
    "АЗО" to "A4", "ТХЫ" to "TK", "ТХИ" to "TK",
)

private fun cleanFlightNumberInput(value: String): String = Normalizer.normalize(
    value.replace('№', ' ').replace(Regex("""[/_.\#:]"""), " "), Normalizer.Form.NFKC,
).replace(copyFormatting, "").trim().replaceFirst(flightLabel, "").trimStart()

private fun visualFlightNumberInput(value: String): String = value.uppercase().map { ch ->
    val index = cyrillicLookalikes.indexOf(ch)
    if (index < 0) ch else latinLookalikes[index]
}.joinToString("")

/** Accept common keyboard spellings while keeping provider input strict. */
internal fun flightNumberFromSearch(value: String): String {
    val input = cleanFlightNumberInput(value)
    SkyGuardRepository.normalizeFlightNumber(input).takeIf(String::isNotEmpty)?.let { return it }

    val parts = input.split(Regex("\\s+"), limit = 2)
    if (parts.size == 2) {
        val mappedCarrier = cyrillicAirlineMap[parts[0].uppercase()]
        if (mappedCarrier != null) {
            SkyGuardRepository.normalizeFlightNumber(mappedCarrier + parts[1]).takeIf(String::isNotEmpty)?.let { return it }
        }
    }

    val phonetic = SkyGuardRepository.normalizeFlightNumber(latinSearchText(input))
    if (AviationRegistry.findAirline(phonetic.take(2)) != null) return phonetic

    val visual = SkyGuardRepository.normalizeFlightNumber(visualFlightNumberInput(input))
    return visual.takeIf { AviationRegistry.findAirline(it.take(2)) != null } ?: phonetic
}

internal fun flightNumberForVariFlight(value: String): String? {
    val input = cleanFlightNumberInput(value)
    val parts = FlightIdentity.parse(input)
        ?: FlightIdentity.parse(visualFlightNumberInput(input))
        ?: FlightIdentity.parse(latinSearchText(input))
            ?.takeIf { AviationRegistry.findAirline(it.iataCarrier) != null }
        ?: FlightIdentity.parse(flightNumberFromSearch(input))
    return parts?.takeIf { it.digits.any { digit -> digit != '0' } }
        ?.let { it.iataCarrier + it.digits + it.suffix }
}

internal fun providerFlightNumberVariants(raw: String): List<String> = FlightIdentity.providerVariants(raw)

internal fun flightNumberFormats(raw: String): List<String> = FlightIdentity.formats(raw)

internal suspend fun lookupFlightNumberVariants(
    number: String,
    fetch: suspend (String) -> Fetch<List<TrackedFlight>>,
): Fetch<List<TrackedFlight>> {
    var result = Fetch<List<TrackedFlight>>(emptyList())
    for (variant in providerFlightNumberVariants(number)) {
        result = fetch(variant)
        if (!result.value.isNullOrEmpty() || (result.error != null && !result.isMissingFlight())) break
    }
    return result
}

internal suspend fun firstFlightSearchResults(
    sources: List<suspend () -> Fetch<List<TrackedFlight>>>,
): SearchOutcome {
    val messages = mutableListOf<String>()
    val aggregated = mutableListOf<TrackedFlight>()
    for (source in sources) {
        val response = source()
        val flights = response.value.orEmpty()
            .map { it.withNormalizedFlightIdentity() }
            .distinctBy(TrackedFlight::movementKey)
        for (candidate in flights) {
            val matches = aggregated.indices.filter { index ->
                aggregated[index].sameFlightInstanceCandidate(candidate)
            }
            if (matches.size == 1) {
                val index = matches.single()
                aggregated[index] = SkyGuardRepository.mergeFresh(aggregated[index], candidate)
            } else {
                aggregated += candidate
            }
        }
        if (!response.isMissingFlight()) response.error?.let(messages::add)
        response.diagnostic?.let(messages::add)
    }
    val uniqueFlights = mutableListOf<TrackedFlight>()
    aggregated.sortedBy { it.departure?.scheduledInstant }.forEach { flight ->
        uniqueFlights += flight.withUniqueInstanceId(uniqueFlights.mapTo(mutableSetOf(), TrackedFlight::id))
    }
    return SearchOutcome(uniqueFlights, messages.distinct())
}

private fun Fetch<*>.isMissingFlight(): Boolean = statusCode == 204 || statusCode == 404
