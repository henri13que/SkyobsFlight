package com.skyguard.flight

// Inverse of the public allocation ranges documented at
// https://github.com/wiedehopf/tar1090/blob/master/html/registrations.js
// A computed address is a search candidate only. Never use this to assign a flight.
private const val LETTERS = "ABCDEFGHJKLMNPQRSTUVWXYZ"
private val series = mapOf(
    "FB" to 0x380000, "FI" to 0x388000, "FG" to 0x390000, "FH" to 0x398000, "FO" to 0x3a0000,
    "OO" to 0x448421, "OY" to 0x458421, "SX" to 0x468421, "CS" to 0x490421, "YR" to 0x4a0421,
    "TC" to 0x4b8421, "JY" to 0x740421, "AP" to 0x760421, "9V" to 0x768421, "YK" to 0x778421,
    "DC" to 0x3cc000, "DE" to 0x3d04a8, "DF" to 0x3d4950, "DG" to 0x3d8df8,
    "DH" to 0x3dd2a0, "DI" to 0x3e1748, "OH" to 0x460000, "CF" to 0xc00001, "CG" to 0xc044a9,
    "LV" to 0xe01041,
)

internal fun allocationCandidate(raw: String?): String? {
    russianAddressCandidate(raw)?.let { return it }
    val text = java.text.Normalizer.normalize(raw.orEmpty(), java.text.Normalizer.Form.NFKC).trim().uppercase()
    if (!text.matches(Regex("""[A-Z0-9]+(?:[\p{Pd} ][A-Z0-9]+)?"""))) return null
    val reg = SkyGuardRepository.normalizeRegKey(text)
    val prefix = reg.take(2)
    val suffix = reg.drop(2)
    val address = when {
        reg.startsWith("N") -> usAddress(reg.drop(1)) ?: return null
        prefix == "JA" -> japanAddress(suffix) ?: return null
        reg.matches(Regex("CUT1[0-9]{3}")) -> 0x0b03e8 + reg.takeLast(3).toInt()
        reg.matches(Regex("HL[0-9]{4}")) -> {
            val number = suffix.toInt(16)
            when (number) {
                in 0x7200..0x7799 -> 0x71ba00 + number - 0x7200
                in 0x8000..0x8099 -> 0x71c000 + number - 0x8000
                in 0x8200..0x8299 -> 0x71c200 + number - 0x8200
                else -> return null
            }
        }
        suffix.matches(Regex("[A-Z]{3}")) -> {
            val split = prefix == "DA" || prefix == "DB"
            val late = split && suffix[0] >= 'P'
            val base = when (prefix) {
                "DA" -> if (late) 0x3c0001 else 0x3c4421
                "DB" -> if (late) 0x3c2001 else 0x3c8421
                else -> series[prefix] ?: return null
            }
            val radix = when {
                prefix == "LV" -> 64
                late || prefix in setOf("OH", "CF", "CG") || (prefix.startsWith("D") && !split) -> 26
                else -> 32
            }
            base + (suffix[0] - (if (late) 'P' else 'A')) * radix * radix +
                (suffix[1] - 'A') * radix + (suffix[2] - 'A')
        }
        else -> return null
    }
    return address.toString(16).padStart(6, '0')
}

private fun usAddress(number: String): Int? {
    if (!number.matches(Regex("[1-9][0-9]{0,4}[A-HJ-NP-Z]{0,2}")) || number.length > 5) return null
    val digits = number.takeWhile { it.isDigit() }
    val letters = number.drop(digits.length)
    var value = 0xa00001 + (digits.first() - '1') * 101711
    val widths = intArrayOf(10111, 951, 35, 1)
    for (i in 1 until digits.length) value += (if (i == 4) 25 else 601) + (digits[i] - '0') * widths[i - 1]
    if (letters.isNotEmpty()) value += 1 + LETTERS.indexOf(letters[0]) * (if (digits.length == 4) 1 else 25)
    if (letters.length == 2) value += 1 + LETTERS.indexOf(letters[1])
    return value
}

private fun japanAddress(number: String): Int? {
    if (!number.matches(Regex("[0-9]{2}([0-9][0-9A-HJ-NP-Z]|[A-HJ-NP-Z]{2})"))) return null
    val base = 0x840000 + (number[0] - '0') * 22984 + (number[1] - '0') * 916
    return if (number[2].isDigit()) base + (number[2] - '0') * 34 + ("0123456789" + LETTERS).indexOf(number[3])
        else base + 340 + LETTERS.indexOf(number[2]) * 24 + LETTERS.indexOf(number[3])
}
