package com.skyguard.flight

import java.time.LocalDate
import java.util.Locale

data class MrzDocument(
    val given: String,
    val family: String,
    val birthDate: LocalDate,
    val number: String,
    val expiryDate: LocalDate,
    val format: String,
    val issuer: String,
    val nationality: String,
) {
    val fullName: String get() = "$family $given".trim()
    val isVisa: Boolean get() = format.startsWith("MRV", ignoreCase = true)
    val nationalityIso2: String get() = MrzParser.iso3ToIso2(nationality)
    val issuerIso2: String get() = MrzParser.iso3ToIso2(issuer)
}

/**
 * Pure local ICAO 9303 MRZ parser ported from PassportTap/Mrz.java.
 * Supports TD1, TD2, TD3, MRV-A, MRV-B with 7-3-1 check digits.
 */
object MrzParser {
    private val iso3Map = mapOf(
        "RUS" to "RU", "TUR" to "TR", "ARE" to "AE", "QAT" to "QA", "GBR" to "GB", "FRA" to "FR",
        "DEU" to "DE", "NLD" to "NL", "ESP" to "ES", "ITA" to "IT", "GRC" to "GR", "AUT" to "AT",
        "CHE" to "CH", "PRT" to "PT", "CYP" to "CY", "SRB" to "RS", "MNE" to "ME", "GEO" to "GE",
        "ARM" to "AM", "AZE" to "AZ", "KAZ" to "KZ", "UZB" to "UZ", "BLR" to "BY", "EGY" to "EG",
        "ISR" to "IL", "USA" to "US", "CAN" to "CA", "THA" to "TH", "SGP" to "SG", "HKG" to "HK",
        "JPN" to "JP", "KOR" to "KR", "CHN" to "CN", "VNM" to "VN", "IDN" to "ID", "MDV" to "MV",
        "LKA" to "LK", "IND" to "IN", "AUS" to "AU", "NZL" to "NZ", "FJI" to "FJ", "BRA" to "BR",
        "MEX" to "MX", "FIN" to "FI", "NOR" to "NO", "SWE" to "SE", "ISL" to "IS", "POL" to "PL",
        "CZE" to "CZ", "HUN" to "HU", "HRV" to "HR", "BGR" to "BG", "ROU" to "RO",
    )
    private val schengenIso2 = setOf("FR", "DE", "NL", "ES", "IT", "GR", "AT", "CH", "PT", "FI", "NO", "SE", "IS", "PL", "CZ", "HU", "HR", "BG", "RO")

    fun iso3ToIso2(code: String?): String {
        val c = code?.trim()?.uppercase(Locale.ROOT).orEmpty()
        return iso3Map[c] ?: if (c.length == 2) c else ""
    }

    fun visaFlagForIssuer(issuerIso3: String?): String? {
        val iso2 = iso3ToIso2(issuerIso3)
        if (iso2 in schengenIso2) return "SCHENGEN"
        return iso2.takeIf { it in setOf("US", "GB", "CA", "JP", "AU", "NZ") }
    }
    fun parse(raw: String, today: LocalDate = LocalDate.now()): MrzDocument? {
        val lines = raw.uppercase(Locale.ROOT)
            .split(Regex("\\R"))
            .map { it.replace("«", "<<").replace('‹', '<').replace(Regex("[^A-Z0-9<]"), "") }
            .filter { it.length >= 4 && !it.matches(Regex("<+")) }
        for (i in 0 until lines.size - 1) {
            val a = lines[i]
            val b = lines[i + 1]
            val type = a[0]
            val isCard = type in "IAC"
            if (!isCard && type != 'P' && type != 'V') continue
            if (isCard && a.length >= 15 && b.length >= 15 && i + 2 < lines.size) {
                read(lines[i + 2], a.substring(5, 15), b, 0, 8, "TD1", a.substring(2, 5), if (b.length >= 18) b.substring(15, 18) else "", today)
                    ?.let { return it }
            }
            if (a.length < 8 || b.length < 28) continue
            val format = when {
                isCard -> "TD2"
                type == 'P' -> "TD3"
                maxOf(a.length, b.length) > 36 -> "MRV-A"
                maxOf(a.length, b.length) == 36 -> "MRV-B"
                else -> "MRV"
            }
            read(a.substring(5), b.substring(0, 10), b, 13, 21, format, a.substring(2, 5), b.substring(10, 13), today)
                ?.let { return it }
        }
        return null
    }

    private fun read(
        names: String,
        doc: String,
        line: String,
        dob: Int,
        exp: Int,
        format: String,
        issuer: String,
        nationality: String,
        today: LocalDate,
    ): MrzDocument? {
        val parts = names.split("<<", limit = 3)
        if (parts.size < 2) return null
        val family = clean(parts[0])
        val given = clean(parts[1])
        if (!family.matches(Regex("[A-Z ]+")) || !given.matches(Regex("[A-Z ]+"))) return null
        val number = doc.substring(0, 9)
        val birth = numeric(line.substring(dob, dob + 6))
        val expiry = numeric(line.substring(exp, exp + 6))
        if (!number.matches(Regex("[A-Z0-9]+<*")) || !valid(number, doc[9]) ||
            !valid(birth, line[dob + 6]) || !valid(expiry, line[exp + 6])
        ) return null
        return runCatching {
            MrzDocument(
                given = given,
                family = family,
                birthDate = parseDate(birth, true, today),
                number = number.replace("<", ""),
                expiryDate = parseDate(expiry, false, today),
                format = format,
                issuer = clean(issuer),
                nationality = clean(nationality),
            )
        }.getOrNull()
    }

    private fun clean(s: String): String = s.replace(Regex("<+"), " ").trim()

    private fun numeric(s: String): String =
        s.replace('O', '0').replace('I', '1').replace('B', '8').replace('S', '5').replace('Z', '2')

    private fun valid(s: String, check: Char): Boolean {
        val weights = intArrayOf(7, 3, 1)
        var sum = 0
        for (i in s.indices) {
            val ch = s[i]
            val v = if (ch == '<') 0 else Character.digit(ch, 36)
            if (v < 0) return false
            sum += v * weights[i % 3]
        }
        return numeric(check.toString()) == (sum % 10).toString()
    }

    private fun parseDate(s: String, birth: Boolean, today: LocalDate): LocalDate {
        var y = 2000 + s.substring(0, 2).toInt()
        val m = s.substring(2, 4).toInt()
        val d = s.substring(4).toInt()
        val candidate = LocalDate.of(y, m, d)
        if (if (birth) candidate.isAfter(today) else y > today.year + 30) y -= 100
        return LocalDate.of(y, m, d)
    }
}
