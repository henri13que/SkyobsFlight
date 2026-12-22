package com.skyguard.flight

enum class AirportIdentityConfidence {
    EXACT_CODE_PAIR,
    EXACT_IATA,
    EXACT_ICAO,
    EXACT_IDENT,
    EXACT_AIRPORT_NAME,
    UNIQUE_CITY,
    UNRESOLVED,
    AMBIGUOUS,
    CONFLICT,
}

data class AirportIdentityEvidence(
    val rawIata: String? = null,
    val rawIcao: String? = null,
    val rawName: String? = null,
    val canonicalIata: String? = null,
    val canonicalIcao: String? = null,
    val confidence: AirportIdentityConfidence,
    val source: String? = null,
    val rawStationCode: String? = null,
)

internal data class AirportIdentityResolution(
    val airport: AirportEntry? = null,
    val confidence: AirportIdentityConfidence,
    val candidates: List<AirportEntry> = emptyList(),
    val rawIata: String? = null,
    val rawIcao: String? = null,
    val rawName: String? = null,
    val rawStationCode: String? = null,
) {
    val isResolved: Boolean
        get() = airport != null && confidence !in setOf(
            AirportIdentityConfidence.AMBIGUOUS,
            AirportIdentityConfidence.CONFLICT,
            AirportIdentityConfidence.UNRESOLVED,
        )

    fun evidence(source: String?): AirportIdentityEvidence = AirportIdentityEvidence(
        rawIata = rawIata,
        rawIcao = rawIcao,
        rawName = rawName,
        canonicalIata = airport?.iata?.takeIf(String::isNotBlank),
        canonicalIcao = airport?.icao?.takeIf(String::isNotBlank),
        confidence = confidence,
        source = source?.takeIf(String::isNotBlank),
        rawStationCode = rawStationCode,
    )
}

/** Resolves airport identity without treating a city or an unknown 3-letter value as an airport. */
internal object AirportIdentityResolver {
    private data class Index(
        val revision: Int,
        val iata: Map<String, List<AirportEntry>>,
        val icao: Map<String, List<AirportEntry>>,
        val ident: Map<String, List<AirportEntry>>,
        private val airportEntries: List<AirportEntry>,
    ) {
        val names by lazy { labels { listOf(it.nameRu, it.nameEn) } }
        val cities by lazy { labels { listOf(it.cityRu, it.cityEn) } }
        val aliases by lazy { labels(AirportEntry::searchKeywords) }

        private fun labels(values: (AirportEntry) -> List<String>): Map<String, List<AirportEntry>> =
            buildMap<String, MutableList<AirportEntry>> {
                for (airport in airportEntries) {
                    values(airport).asSequence().map(::airportSearchText).filter(String::isNotEmpty).distinct().forEach { label ->
                        getOrPut(label) { mutableListOf() }.add(airport)
                    }
                }
            }
    }

    @Volatile
    private var cachedIndex: Index? = null

    private fun index(): Index {
        val revision = AviationRegistry.airportRevision.value
        cachedIndex?.takeIf { it.revision == revision }?.let { return it }
        return synchronized(this) {
            cachedIndex?.takeIf { it.revision == revision } ?: run {
                val entries = AviationRegistry.AIRPORTS
                fun mapBy(key: (AirportEntry) -> List<String>): Map<String, List<AirportEntry>> =
                    entries.flatMap { airport -> key(airport).map { it to airport } }
                        .groupBy({ it.first }, { it.second })
                        .mapValues { (_, airports) -> airports.distinctBy(AirportEntry::registryKey) }
                Index(
                    revision = revision,
                    iata = mapBy { listOfNotNull(it.iata.trim().uppercase().takeIf(String::isNotEmpty)) },
                    icao = mapBy { listOfNotNull(it.icao.trim().uppercase().takeIf(String::isNotEmpty)) },
                    ident = mapBy { listOfNotNull(it.ident?.trim()?.uppercase()?.takeIf(String::isNotEmpty)) },
                    airportEntries = entries,
                ).also { cachedIndex = it }
            }
        }
    }

    fun resolve(
        rawIata: String?,
        rawIcao: String?,
        rawName: String? = null,
    ): AirportIdentityResolution {
        val index = index()
        val codes = listOfNotNull(rawIata, rawIcao).map { it.trim().uppercase() }.distinct()
        val iataMatches = codes.filter(AviationRegistry::isValidIata)
            .flatMap { index.iata[it].orEmpty() }
            .distinctBy(AirportEntry::registryKey)
        val icaoMatches = codes.filter(AviationRegistry::isValidIcao)
            .flatMap { index.icao[it].orEmpty() }
            .distinctBy(AirportEntry::registryKey)
        val iataAirport = iataMatches.singleOrNull()
        val icaoAirport = icaoMatches.singleOrNull()
        val knownCodes = listOfNotNull(iataAirport, icaoAirport).distinctBy(AirportEntry::registryKey)
        if (knownCodes.size > 1) {
            return AirportIdentityResolution(
                confidence = AirportIdentityConfidence.CONFLICT,
                candidates = knownCodes,
                rawIata = rawIata,
                rawIcao = rawIcao,
                rawName = rawName,
            )
        }
        if (knownCodes.isEmpty() && (iataMatches.size > 1 || icaoMatches.size > 1)) {
            return AirportIdentityResolution(
                confidence = AirportIdentityConfidence.AMBIGUOUS,
                candidates = (iataMatches + icaoMatches).distinctBy(AirportEntry::registryKey),
                rawIata = rawIata,
                rawIcao = rawIcao,
                rawName = rawName,
            )
        }

        val known = knownCodes.singleOrNull()
        if (known != null) {
            val confidence = when {
                iataAirport != null && icaoAirport != null -> AirportIdentityConfidence.EXACT_CODE_PAIR
                iataAirport != null -> AirportIdentityConfidence.EXACT_IATA
                else -> AirportIdentityConfidence.EXACT_ICAO
            }
            return AirportIdentityResolution(known, confidence, listOf(known), rawIata, rawIcao, rawName)
        }
        if (codes.any { AviationRegistry.isValidIata(it) || AviationRegistry.isValidIcao(it) }) {
            return AirportIdentityResolution(
                confidence = AirportIdentityConfidence.UNRESOLVED,
                rawIata = rawIata,
                rawIcao = rawIcao,
                rawName = rawName,
            )
        }

        val exactNames = rawName?.let { index.names[airportSearchText(it)] }.orEmpty()
        val exactName = exactNames.singleOrNull()
        if (exactNames.size > 1) {
            return AirportIdentityResolution(
                confidence = AirportIdentityConfidence.AMBIGUOUS,
                candidates = exactNames,
                rawIata = rawIata,
                rawIcao = rawIcao,
                rawName = rawName,
            )
        }
        if (exactName != null) {
            return AirportIdentityResolution(
                airport = exactName,
                confidence = AirportIdentityConfidence.EXACT_AIRPORT_NAME,
                candidates = listOf(exactName),
                rawIata = rawIata,
                rawIcao = rawIcao,
                rawName = rawName,
            )
        }

        val identCandidates = listOfNotNull(rawIata, rawIcao)
            .flatMap { index.ident[it.trim().uppercase()].orEmpty() }
            .distinctBy(AirportEntry::registryKey)
        if (identCandidates.size == 1) {
            return AirportIdentityResolution(
                airport = identCandidates.single(),
                confidence = AirportIdentityConfidence.EXACT_IDENT,
                candidates = identCandidates,
                rawIata = rawIata,
                rawIcao = rawIcao,
                rawName = rawName,
            )
        }
        val confidence = when {
            iataMatches.size > 1 || icaoMatches.size > 1 || identCandidates.size > 1 -> AirportIdentityConfidence.AMBIGUOUS
            else -> AirportIdentityConfidence.UNRESOLVED
        }
        return AirportIdentityResolution(
            confidence = confidence,
            candidates = (iataMatches + icaoMatches + identCandidates).distinctBy(AirportEntry::registryKey),
            rawIata = rawIata,
            rawIcao = rawIcao,
            rawName = rawName,
        )
    }

    fun resolveProviderCode(rawCode: String?, rawName: String? = null): AirportIdentityResolution {
        val code = rawCode?.trim()?.uppercase()
        val direct = resolve(
            rawIata = code?.takeIf(AviationRegistry::isValidIata),
            rawIcao = code?.takeIf(AviationRegistry::isValidIcao),
            rawName = rawName,
        )
        if (direct.isResolved || direct.confidence == AirportIdentityConfidence.CONFLICT ||
            code != null && (AviationRegistry.isValidIata(code) || AviationRegistry.isValidIcao(code))
        ) return direct
        val ident = code?.let { index().ident[it].orEmpty() }.orEmpty()
        return when (ident.size) {
            1 -> AirportIdentityResolution(
                airport = ident.single(),
                confidence = AirportIdentityConfidence.EXACT_IDENT,
                candidates = ident,
                rawIata = rawCode,
                rawName = rawName,
            )
            else -> direct
        }
    }

    fun resolveProviderStation(
        rawIata: String?,
        rawIcao: String?,
        stationCode: String?,
        title: String?,
    ): AirportIdentityResolution {
        val direct = resolve(rawIata, rawIcao, title)
        if (direct.confidence == AirportIdentityConfidence.CONFLICT) return direct.copy(rawStationCode = stationCode)
        val byStationCode = resolveProviderCode(stationCode).takeIf { it.isResolved }
        if (direct.isResolved && byStationCode != null &&
            direct.airport?.registryKey != byStationCode.airport?.registryKey
        ) {
            return AirportIdentityResolution(
                confidence = AirportIdentityConfidence.CONFLICT,
                candidates = listOfNotNull(direct.airport, byStationCode.airport).distinctBy(AirportEntry::registryKey),
                rawIata = rawIata,
                rawIcao = rawIcao,
                rawName = title,
                rawStationCode = stationCode,
            )
        }
        val resolved = when {
            direct.isResolved -> direct
            byStationCode != null -> byStationCode
            else -> direct
        }
        return resolved.copy(
            rawIata = rawIata ?: resolved.rawIata,
            rawIcao = rawIcao ?: resolved.rawIcao,
            rawName = title ?: resolved.rawName,
            rawStationCode = stationCode,
        )
    }

    fun resolveBoardAirportLabel(query: String): AirportEntry? {
        val label = airportSearchText(query).takeIf(String::isNotBlank) ?: return null
        val index = index()
        val code = label.uppercase()
        val codeMatches = index.iata[code] ?: index.icao[code]
        if (codeMatches != null) return codeMatches.singleOrNull()?.takeIf { AviationRegistry.isValidIata(it.iata) }
        val candidates = sequenceOf(index.cities[label], index.names[label], index.aliases[label])
            .map { matches -> matches.orEmpty().filter { AviationRegistry.isValidIata(it.iata) } }
            .firstOrNull { it.isNotEmpty() }
        return candidates?.singleOrNull()
    }

    fun resolveSearchInput(query: String): AirportIdentityResolution {
        val value = query.trim()
        if (value.isBlank()) return unresolved(value)
        val code = value.uppercase()
        if (AviationRegistry.isValidIata(code)) {
            val matches = index().iata[code].orEmpty()
            return resolutionForCandidates(
                matches,
                when (matches.size) {
                    0 -> AirportIdentityConfidence.UNRESOLVED
                    1 -> AirportIdentityConfidence.EXACT_IATA
                    else -> AirportIdentityConfidence.AMBIGUOUS
                },
                value,
            )
        }
        if (AviationRegistry.isValidIcao(code)) {
            val matches = index().icao[code].orEmpty()
            return resolutionForCandidates(
                matches,
                when (matches.size) {
                    0 -> AirportIdentityConfidence.UNRESOLVED
                    1 -> AirportIdentityConfidence.EXACT_ICAO
                    else -> AirportIdentityConfidence.AMBIGUOUS
                },
                value,
            )
        }

        val normalized = airportSearchText(value)
        val candidates = AviationRegistry.searchAirports(value)
        val cities = candidates.filter {
            airportSearchText(it.cityRu) == normalized || airportSearchText(it.cityEn) == normalized
        }.distinctBy(AirportEntry::registryKey)
        if (cities.size > 1) return resolutionForCandidates(cities, AirportIdentityConfidence.AMBIGUOUS, value)
        if (cities.size == 1) return resolutionForCandidates(cities, AirportIdentityConfidence.UNIQUE_CITY, value)

        val names = candidates.filter {
            airportSearchText(it.nameRu) == normalized || airportSearchText(it.nameEn) == normalized
        }.distinctBy(AirportEntry::registryKey)
        if (names.size == 1) return resolutionForCandidates(names, AirportIdentityConfidence.EXACT_AIRPORT_NAME, value)
        if (names.size > 1) return resolutionForCandidates(names, AirportIdentityConfidence.AMBIGUOUS, value)

        val aliases = candidates.filter { airport ->
            airport.searchKeywords.any { airportSearchText(it) == normalized }
        }.distinctBy(AirportEntry::registryKey)
        if (aliases.size == 1) return resolutionForCandidates(aliases, AirportIdentityConfidence.EXACT_AIRPORT_NAME, value)
        if (aliases.size > 1) return resolutionForCandidates(aliases, AirportIdentityConfidence.AMBIGUOUS, value)

        return unresolved(value)
    }

    private fun resolutionForCandidates(
        candidates: List<AirportEntry>,
        confidence: AirportIdentityConfidence,
        rawName: String,
    ) = AirportIdentityResolution(
        airport = candidates.singleOrNull(),
        confidence = confidence,
        candidates = candidates,
        rawName = rawName,
    )

    private fun unresolved(value: String) = AirportIdentityResolution(
        confidence = AirportIdentityConfidence.UNRESOLVED,
        rawName = value,
    )
}