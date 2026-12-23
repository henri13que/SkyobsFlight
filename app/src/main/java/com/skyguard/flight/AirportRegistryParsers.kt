package com.skyguard.flight

import java.io.File
import kotlin.math.roundToInt

/**
 * Pure CSV parsers for the OurAirports runway and airport registry files,
 * extracted from SkyGuardRepository.
 */
internal object AirportRegistryParsers {
    fun readRunwayCounts(file: File): Map<String, Int> {
        if (!file.exists()) return emptyMap()
        return runCatching {
            file.bufferedReader().useLines { lines ->
                val iterator = lines.iterator()
                if (!iterator.hasNext()) return@useLines emptyMap()
                val header = parseCsvFields(iterator.next()).withIndex().associate { it.value to it.index }
                val identIndex = header["airport_ident"] ?: return@useLines emptyMap()
                val closedIndex = header["closed"] ?: return@useLines emptyMap()
                val lowEndIndex = header["le_ident"]
                val highEndIndex = header["he_ident"]
                val counts = mutableMapOf<String, Int>()
                while (iterator.hasNext()) {
                    val fields = parseCsvFields(iterator.next())
                    val ident = fields.getOrNull(identIndex).orEmpty()
                    val closed = fields.getOrNull(closedIndex)
                    val hasRunwayEnds = fields.getOrNull(lowEndIndex ?: -1).orEmpty().isNotBlank() ||
                        fields.getOrNull(highEndIndex ?: -1).orEmpty().isNotBlank()
                    if (ident.isNotBlank() && closed != "1" && hasRunwayEnds) {
                        counts[ident] = (counts[ident] ?: 0) + 1
                    }
                }
                counts
            }
        }.getOrDefault(emptyMap())
    }

    fun readAirportEntries(file: File, runwayCounts: Map<String, Int>): List<AirportEntry> {
        if (!file.exists()) return emptyList()
        return runCatching {
            file.bufferedReader().useLines { lines ->
                val iterator = lines.iterator()
                if (!iterator.hasNext()) return@useLines emptyList()
                val header = parseCsvFields(iterator.next()).withIndex().associate { it.value to it.index }
                val result = mutableListOf<AirportEntry>()
                while (iterator.hasNext()) {
                    val fields = parseCsvFields(iterator.next())
                    fun value(vararg names: String) = names.firstNotNullOfOrNull { name ->
                        header[name]?.let(fields::getOrNull)?.trim()
                    }.orEmpty()
                    val iata = value("iata_code", "iata").uppercase()
                        .takeIf(AviationRegistry::isValidIata).orEmpty()
                    val icao = value("icao_code", "icao").uppercase()
                        .takeIf(AviationRegistry::isValidIcao).orEmpty()
                    val ident = value("ident").uppercase()
                        .takeIf { it.matches(Regex("[A-Z0-9-]{2,10}")) }
                    val lat = value("latitude_deg", "lat").toDoubleOrNull()
                    val lon = value("longitude_deg", "lon").toDoubleOrNull()
                    val city = value("municipality", "city").ifBlank { value("name") }
                    val name = value("name")
                    val timezone = value("tz").takeIf { zone ->
                        zone.isNotBlank() && runCatching { java.time.ZoneId.of(zone) }.isSuccess
                    }
                    if ((iata.isNotBlank() || icao.isNotBlank() || ident != null) &&
                        lat != null && lat in -90.0..90.0 &&
                        lon != null && lon in -180.0..180.0 &&
                        city.isNotBlank() && name.isNotBlank()
                    ) {
                        val elevationMeters = value("elevation_ft", "elevation").toDoubleOrNull()
                            ?.let { (it * 0.3048).roundToInt() }
                        val rawIdent = value("ident")
                        result += AirportEntry(
                            iata = iata,
                            icao = icao,
                            nameRu = name,
                            nameEn = name,
                            cityRu = city,
                            cityEn = city,
                            country = value("iso_country", "country"),
                            lat = lat,
                            lon = lon,
                            runwaysCount = runwayCounts[icao] ?: runwayCounts[rawIdent],
                            elevationMeters = elevationMeters,
                            timeZoneId = timezone,
                            ident = rawIdent,
                            searchKeywords = listOf(
                                value("iso_region", "subd"), value("local_code"), value("keywords"),
                                value("iso_country", "country"),
                            ).filter(String::isNotBlank),
                        )
                    }
                }
                result
            }
        }.getOrDefault(emptyList())
    }
}
