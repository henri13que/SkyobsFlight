package com.skyguard.flight

import org.jsoup.nodes.Document
import java.time.Year

/**
 * Parse detail pages only, never the mixed results of a search.
 * A registration in navigation, a photograph caption or an unrelated link is insufficient.
 */
internal object AircraftMetadataParser {
    fun matchesRegistration(text: String, registration: String): Boolean {
        val key = SkyGuardRepository.normalizeRegKey(registration)
        if (key.isBlank()) return false
        return Regex("[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*").findAll(text).any {
            SkyGuardRepository.normalizeRegKey(it.value) == key
        }
    }

    fun parseDetail(document: Document, registration: String, sourceUrl: String): SkyGuardRepository.AircraftMeta? {
        val heading = document.selectFirst("h1")?.text()?.takeIf(String::isNotBlank) ?: document.title()
        if (!matchesRegistration(heading, registration)) return null
        val text = java.text.Normalizer.normalize(document.text(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
        val msn = Regex("""(?:Manufacturer Serial Number|Serial Number|MSN|Construction Number)\s*:?\s*([A-Za-z0-9-]+)""",
            RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)?.takeIf { it.any(Char::isDigit) }
        val firstFlight = Regex("""(?:Date premier vol|Fecha(?: del?)? primer vuelo|First Flight(?: Date)?)\s*:?\s*((?:\d{1,2}[ /.-])?(?:[A-Za-z]{3,9}[ /.-]|\d{1,2}[ /.-])?\d{4})(?!\d)""",
            RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)
        val built = Regex("""(?:Year Built|Manufactured|Production Date)\s*:?\s*(\d{4})(?!\d)""",
            RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)
        val year = (firstFlight?.takeLast(4) ?: built)?.toIntOrNull()?.takeIf { it in 1950..Year.now().value }
        val date = firstFlight?.let { raw ->
            listOf("d/M/uuuu", "d-M-uuuu", "d MMM uuuu", "d MMMM uuuu").firstNotNullOfOrNull { pattern ->
                runCatching { java.time.LocalDate.parse(raw, java.time.format.DateTimeFormatter.ofPattern(pattern, java.util.Locale.ENGLISH)
                    .withResolverStyle(java.time.format.ResolverStyle.STRICT)) }.getOrNull()
            }?.toString()?.takeIf { ageFromFirstFlight(it) != null }
        }
        val years = Regex("""\b(?:Age de l['’]avion|Edad del avion|Age)\s*:?\s*(\d+(?:[.,]\d+)?)\s*(?:years?|ans?|anos?)\b""", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.0..100.0 }?.toInt()
        val age = ageFromFirstFlight(date) ?: year?.let(::ageFromYear) ?: years?.let { formatAircraftAge(it) }
        if (age == null && msn == null) return null
        return SkyGuardRepository.AircraftMeta(
            ageLabel = age, msn = msn, referenceYear = year, firstFlightDate = date,
            sourceUrl = sourceUrl, checkedAt = System.currentTimeMillis(),
        )
    }
}
