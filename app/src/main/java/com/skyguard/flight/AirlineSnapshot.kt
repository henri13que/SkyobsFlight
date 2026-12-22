package com.skyguard.flight

import android.content.Context
import java.time.LocalDate

internal data class AirlineBrandAccent(val iata: String, val icao: String, val rgb: Long, val fleet: Int)

internal object AirlineSnapshot {
    private const val ASSET = "optd_airline_best_known_so_far.csv"

    fun loadBrandAccents(context: Context): List<AirlineBrandAccent> =
        context.assets.open("airline-brand-accents.txt").bufferedReader().useLines(::parseBrandAccents)

    fun parseBrandAccents(lines: Sequence<String>): List<AirlineBrandAccent> {
        val iataPattern = Regex("[A-Z0-9]{2}")
        val icaoPattern = Regex("[A-Z]{3}")
        val rgbPattern = Regex("[0-9A-F]{6}")
        return lines.filterNot { it.startsWith('#') }.mapNotNull { line ->
            val fields = line.split('|')
            if (fields.size != 4) return@mapNotNull null
            val (iata, icao, hex, count) = fields
            if (!iataPattern.matches(iata) || !icaoPattern.matches(icao) || !rgbPattern.matches(hex)) return@mapNotNull null
            val fleet = count.toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
            AirlineBrandAccent(iata, icao, hex.toLong(16), fleet)
        }.toList()
    }

    fun load(context: Context): List<AirlineEntry> {
        val asOf = LocalDate.now()
        val optd = context.assets.open(ASSET).bufferedReader().useLines { parseOptdAirlinesCsv(it, asOf) }
        val defunct = context.assets.open(ASSET).bufferedReader().useLines { parseDefunctIataCodes(it, asOf) }
        val generated = context.assets.open("airline-registry-optd.csv").bufferedReader().useLines(::parse)
        return mergeSupplementalMappings(optd, generated, defunct)
    }

    fun parseDefunctIataCodes(lines: Sequence<String>, asOf: LocalDate): Set<String> {
        val iterator = lines.iterator()
        if (!iterator.hasNext()) return emptySet()
        val columns = iterator.next().split('^').mapIndexed { index, name -> name.trim() to index }.toMap()
        fun field(values: List<String>, name: String): String =
            columns[name]?.let(values::getOrNull).orEmpty().trim()
        val active = mutableSetOf<String>()
        val expired = mutableSetOf<String>()
        while (iterator.hasNext()) {
            val values = iterator.next().split('^')
            if (!field(values, "pk").startsWith("air-")) continue
            val iata = field(values, "2char_code").uppercase()
                .takeIf { it.matches(Regex("[A-Z0-9]{2,3}")) } ?: continue
            val validityFrom = field(values, "validity_from").toLocalDateOrNull()
            val validityTo = field(values, "validity_to").toLocalDateOrNull()
            if (validityFrom?.isAfter(asOf) == true) continue
            if (validityTo?.isBefore(asOf) == true) expired += iata else active += iata
        }
        return expired - active
    }

    fun mergeSupplementalMappings(
        primary: List<AirlineEntry>,
        supplemental: List<AirlineEntry>,
        defunctIataCodes: Set<String> = emptySet(),
    ): List<AirlineEntry> {
        val knownIataCodes = primary.map(AirlineEntry::iata).filter(String::isNotBlank).toSet()
        val knownIcaoCodes = primary.map(AirlineEntry::icao).filter(String::isNotBlank).toSet()
        val fallback = supplemental.filter { entry ->
            entry.iata !in knownIataCodes &&
                entry.iata !in defunctIataCodes &&
                (entry.icao.isBlank() || entry.icao !in knownIcaoCodes)
        }
        return (primary + fallback).distinctBy { "${it.iata}|${it.icao}" }
    }

    fun parseOptdAirlinesCsv(lines: Sequence<String>, asOf: LocalDate): List<AirlineEntry> {
        val iterator = lines.iterator()
        if (!iterator.hasNext()) return emptyList()
        val columns = iterator.next().split('^').mapIndexed { index, name -> name.trim() to index }.toMap()
        fun field(values: List<String>, name: String): String =
            columns[name]?.let(values::getOrNull).orEmpty().trim()

        return buildList {
            while (iterator.hasNext()) {
                val values = iterator.next().split('^')
                if (!field(values, "pk").startsWith("air-")) continue
                val validityFrom = field(values, "validity_from").toLocalDateOrNull()
                val validityTo = field(values, "validity_to").toLocalDateOrNull()
                if (validityFrom?.isAfter(asOf) == true || validityTo?.isBefore(asOf) == true) continue
                val iata = field(values, "2char_code").uppercase()
                    .takeIf { it.matches(Regex("[A-Z0-9]{2,3}")) }.orEmpty()
                val icao = field(values, "3char_code").uppercase()
                    .takeIf { it.matches(Regex("[A-Z]{3}")) }.orEmpty()
                val name = field(values, "name").ifBlank { field(values, "name2") }
                if ((iata.isBlank() && icao.isBlank()) || name.isBlank()) continue
                val aliases = field(values, "alt_names").split('|')
                    .filter { it.isNotBlank() && !it.matches(Regex("(?:[a-z]{2}|[=hp][a-z]{2})")) }
                add(
                    AirlineEntry(
                        iata = iata,
                        icao = icao,
                        nameRu = name,
                        nameEn = name,
                        callsignPrefix = icao.takeIf(String::isNotBlank),
                        aliases = aliases,
                    ),
                )
            }
        }.distinctBy { "${it.iata}|${it.icao}" }
    }

    fun parse(lines: Sequence<String>): List<AirlineEntry> = lines
        .drop(1)
        .mapNotNull { line ->
            val fields = line.split('^', limit = 4)
            if (fields.size < 3) return@mapNotNull null
            val iata = fields[0].trim().uppercase()
                .takeIf { it.matches(Regex("[A-Z0-9]{2,3}")) }.orEmpty()
            val icao = fields[1].trim().uppercase()
                .takeIf { it.matches(Regex("[A-Z]{3}")) }.orEmpty()
            val name = fields[2].trim()
            if ((iata.isBlank() && icao.isBlank()) || name.isBlank()) return@mapNotNull null
            val aliases = fields.getOrNull(3).orEmpty().split('|', ';').map(String::trim).filter(String::isNotBlank)
            AirlineEntry(
                iata = iata,
                icao = icao,
                nameRu = name,
                nameEn = name,
                callsignPrefix = icao.takeIf(String::isNotBlank),
                aliases = aliases,
            )
        }
        .distinctBy { "${it.iata}|${it.icao}" }
        .toList()

    private fun String.toLocalDateOrNull(): LocalDate? =
        takeIf(String::isNotBlank)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
}