package com.skyguard.flight

import android.content.Context
import java.time.ZoneId
import kotlin.math.roundToInt

/** Bundled airport identities and metadata, available offline on first launch. */
internal object AirportSnapshot {
    private const val BUNDLED_IATA_ASSET = "airport-registry-2026-12.txt"
    private const val OUR_AIRPORTS_ASSET = "ourairports-airports.csv"

    fun findCuratedAirport(context: Context, iata: String): AirportEntry? =
        context.assets.open(BUNDLED_IATA_ASSET).bufferedReader().useLines { lines ->
            parse(lines.filter { it.startsWith("$iata|") }).singleOrNull()?.let(AviationRegistry::withRussianAirportLabels)
        }

    /** Airports with IATA codes and time zones. A small file, so it is ready long before the full directory. */
    fun loadCurated(context: Context): List<AirportEntry> =
        context.assets.open(BUNDLED_IATA_ASSET).bufferedReader().useLines(::parse)

    fun load(context: Context): List<AirportEntry> {
        val curated = loadCurated(context)
        val global = context.assets.open(OUR_AIRPORTS_ASSET).bufferedReader().useLines(::parseOurAirportsCsv)
        return merge(curated, global)
    }

    fun merge(primary: List<AirportEntry>, supplemental: List<AirportEntry>): List<AirportEntry> {
        if (primary.isEmpty()) return supplemental
        val supplementalByIcao = supplemental.filter { it.icao.isNotBlank() }.associateBy(AirportEntry::icao)
        val byKey = LinkedHashMap<String, AirportEntry>()
        for (airport in primary) {
            // OurAirports may put the ICAO code in ident while leaving icao_code empty.
            val known = supplementalByIcao[airport.ident]
            val resolved = if (airport.icao.isBlank() && airport.iata.isNotBlank() && known != null && airport.iata == known.iata) {
                airport.copy(icao = known.icao)
            } else {
                airport
            }
            byKey.putIfAbsent(resolved.registryKey, resolved)
        }
        for (extra in supplemental) {
            val key = extra.registryKey
            val airport = byKey[key]
            if (airport == extra) continue
            byKey[key] = if (airport == null) extra else airport.copy(
                iata = airport.iata.ifBlank { extra.iata },
                ident = airport.ident ?: extra.ident,
                runwaysCount = airport.runwaysCount ?: extra.runwaysCount,
                elevationMeters = airport.elevationMeters ?: extra.elevationMeters,
                timeZoneId = airport.timeZoneId ?: extra.timeZoneId,
                searchKeywords = (airport.searchKeywords + extra.searchKeywords).distinct(),
            )
        }
        return byKey.values.toList()
    }

    fun parse(lines: Sequence<String>): List<AirportEntry> = lines
        .filterNot { it.isBlank() || it.startsWith('#') }
        .mapNotNull { line ->
            val values = line.split('|')
            if (values.size != 11) return@mapNotNull null
            val (iata, icao, name, city, country) = values
            val latitude = values[5].toDoubleOrNull()?.takeIf { it in -90.0..90.0 }
            val longitude = values[6].toDoubleOrNull()?.takeIf { it in -180.0..180.0 }
            if (!AviationRegistry.isValidIata(iata) || name.isBlank() || city.isBlank() ||
                latitude == null || longitude == null || !country.matches(Regex("[A-Z]{2}"))
            ) return@mapNotNull null
            AirportEntry(
                iata = iata,
                icao = icao.takeIf(AviationRegistry::isValidIcao).orEmpty(),
                nameRu = name,
                nameEn = name,
                cityRu = city,
                cityEn = city,
                country = country,
                lat = latitude,
                lon = longitude,
                elevationMeters = values[7].toDoubleOrNull()?.takeIf(Double::isFinite)?.let { (it * 0.3048).roundToInt() },
                timeZoneId = runCatching { ZoneId.of(values[8]).id }.getOrNull(),
                runwaysCount = values[9].toIntOrNull()?.takeIf { it > 0 },
                searchKeywords = listOf(values[10], country).filter(String::isNotBlank),
            )
        }.distinctBy(AirportEntry::registryKey)
        .toList()

    fun parseOurAirportsCsv(lines: Sequence<String>): List<AirportEntry> {
        val iterator = lines.iterator()
        if (!iterator.hasNext()) return emptyList()
        val columns = parseCsvFields(iterator.next()).mapIndexed { index, name -> name.trim() to index }.toMap()
        fun field(values: List<String>, vararg names: String): String =
            names.firstNotNullOfOrNull { name -> columns[name]?.let(values::getOrNull) }.orEmpty().trim()

        return buildList {
            while (iterator.hasNext()) {
                val values = parseCsvFields(iterator.next())
                val iata = field(values, "iata_code").uppercase().takeIf(AviationRegistry::isValidIata).orEmpty()
                val icao = field(values, "icao_code").uppercase().takeIf(AviationRegistry::isValidIcao).orEmpty()
                val ident = field(values, "ident").uppercase()
                    .takeIf { it.matches(Regex("[A-Z0-9-]{2,10}")) }
                val name = field(values, "name")
                val city = field(values, "municipality").ifBlank { name }
                val country = field(values, "iso_country").uppercase()
                val latitude = field(values, "latitude_deg").toDoubleOrNull()
                    ?.takeIf { it.isFinite() && it in -90.0..90.0 }
                val longitude = field(values, "longitude_deg").toDoubleOrNull()
                    ?.takeIf { it.isFinite() && it in -180.0..180.0 }
                if ((iata.isNotBlank() || icao.isNotBlank() || ident != null) && name.isNotBlank() && city.isNotBlank() &&
                    country.matches(Regex("[A-Z]{2}")) && latitude != null && longitude != null
                ) {
                    val elevationMeters = field(values, "elevation_ft").toDoubleOrNull()
                        ?.takeIf(Double::isFinite)?.let { (it * 0.3048).roundToInt() }
                    val keywords = listOf(
                        field(values, "iso_region"),
                        field(values, "local_code"),
                        field(values, "keywords"),
                        country,
                    ).filter(String::isNotBlank)
                    add(
                        AirportEntry(
                            iata = iata,
                            icao = icao,
                            nameRu = name,
                            nameEn = name,
                            cityRu = city,
                            cityEn = city,
                            country = country,
                            lat = latitude,
                            lon = longitude,
                            searchKeywords = keywords,
                            elevationMeters = elevationMeters,
                            ident = ident,
                        ),
                    )
                }
            }
        }.distinctBy(AirportEntry::registryKey)
    }
}

internal fun parseCsvFields(line: String): List<String> {
    val fields = mutableListOf<String>()
    val field = StringBuilder()
    var quoted = false
    var index = 0
    while (index < line.length) {
        val char = line[index]
        when {
            char == '"' && quoted && line.getOrNull(index + 1) == '"' -> {
                field.append('"')
                index++
            }
            char == '"' -> quoted = !quoted
            char == ',' && !quoted -> {
                fields += field.toString()
                field.clear()
            }
            else -> field.append(char)
        }
        index++
    }
    fields += field.toString()
    return fields
}
