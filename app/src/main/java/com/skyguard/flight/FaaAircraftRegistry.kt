package com.skyguard.flight

import android.content.Context
import java.time.Year

/** A compact FAA snapshot. Only airframe data is shipped in the asset. */
internal object FaaAircraftRegistry {
    const val SOURCE = "https://www.faa.gov/licenses_certificates/aircraft_certification/aircraft_registry/releasable_aircraft_download/index.cfm"
    private const val ASSET = "aircraft-faa-2026-12.tsv"

    data class Record(
        val registration: String,
        val icao24: String,
        val year: Int,
        val serial: String,
        val manufacturer: String,
        val model: String,
        val maxSeats: Int,
    )

    private var index: Index? = null

    @Synchronized
    fun find(context: Context, reg: String?, hex: String?, model: String?, serial: String?): Record? {
        val local = index ?: context.assets.open(ASSET).bufferedReader().useLines(::parse).also { index = it }
        return local.find(reg, hex, model, serial)
    }

    fun parse(lines: Sequence<String>): Index = Index(lines.mapNotNull(::parseRow).toList())

    private fun parseRow(line: String): Record? {
        if (line.startsWith("#")) return null
        val values = line.split('|')
        if (values.size != 7) return null
        val (reg, hex, rawYear, serial, manufacturer) = values
        val model = values[5]
        val seats = values[6].toIntOrNull()?.takeIf { it > 50 } ?: return null
        val year = rawYear.toIntOrNull()?.takeIf { it in 1950..Year.now().value } ?: return null
        if (!reg.matches(Regex("N[0-9][A-Z0-9]{0,4}")) || !hex.matches(Regex("[A-Fa-f0-9]{6}")) ||
            serial.isBlank() || manufacturer.isBlank() || model.isBlank()
        ) return null
        return Record(reg, hex.uppercase(), year, serial, manufacturer, model, seats)
    }

    class Index(records: List<Record>) {
        private val byReg = records.groupBy { it.registration }
        private val byHex = records.groupBy { it.icao24 }
        private val byFamilyAndSerial = records.mapNotNull { row ->
            modelFamily(row.model)?.let { family -> (family to serialKey(row.serial)) to row }
        }.groupBy({ it.first }, { it.second })

        fun find(reg: String?, hex: String?, model: String?, serial: String?): Record? {
            val registration = reg?.let(SkyGuardRepository::normalizeRegKey)?.takeIf(String::isNotBlank)
            val address = hex?.trim()?.uppercase()?.takeIf { it.matches(Regex("[A-F0-9]{6}")) }
            val serialNumber = serial?.takeIf(String::isNotBlank)?.let(::serialKey)
            val family = modelFamily(model)
            val direct = when {
                registration != null -> byReg[registration].orEmpty()
                address != null -> byHex[address].orEmpty()
                else -> emptyList()
            }.singleOrNull { row ->
                (address == null || row.icao24 == address) &&
                    (serialNumber == null || serialKey(row.serial) == serialNumber) &&
                    (family == null || modelFamily(row.model)?.let { it == family } != false)
            }
            if (direct != null) return direct
            if (family == null || serialNumber == null) return null
            // Airframes can acquire a different registration. Family and serial must both agree.
            return byFamilyAndSerial[family to serialNumber].orEmpty().singleOrNull()
        }
    }

    private fun serialKey(serial: String): String {
        val key = serial.trim().uppercase()
        return if (key.all(Char::isDigit)) key.trimStart('0').ifEmpty { "0" } else key
    }

    internal fun modelFamily(model: String?): String? {
        val text = model?.trim()?.uppercase() ?: return null
        if (Regex("""\bB3[789X]M\b""").containsMatchIn(text)) return "BOEING_73"
        val boeing = Regex("""\bB?(7[1-8])[0-9A-Z]+""").find(text)
        if (boeing != null) return "BOEING_" + boeing.groupValues[1]
        if (Regex("""\b(?:A22[013]|BCS[13]|BD-500)\b""").containsMatchIn(text)) return "AIRBUS_A220"
        val airbus = Regex("""\bA(3[0-9])([0-9N])""").find(text)
        if (airbus != null) {
            val prefix = airbus.groupValues[1]
            return when (prefix) {
                "31" -> if (airbus.groupValues[2] in setOf("8", "9", "N")) "AIRBUS_A320" else "AIRBUS_A310"
                "32" -> "AIRBUS_A320"
                else -> "AIRBUS_A" + prefix + "0"
            }
        }
        if (Regex("""\b(?:CRJ[1297A-Z0-9]*|CL-600-2(?:B19|C10|D15|D24|E25))\b""").containsMatchIn(text)) return "CRJ"
        if (Regex("""\b(?:E170|E75[LS]|E175|E19[05]|E29[05]|ERJ[ -]?1[79][05])\b""").containsMatchIn(text)) return "EMBRAER_EJET"
        if (Regex("""\b(?:E1[34]5|E45X|(?:EMB|ERJ)[ -]?1[34]5)\b""").containsMatchIn(text)) return "EMBRAER_ERJ"
        if (Regex("""\bAT(?:R[ -]?)?7[26]\b""").containsMatchIn(text)) return "ATR72"
        if (Regex("""\bAT(?:R[ -]?)?4[25]\b""").containsMatchIn(text)) return "ATR42"
        if (Regex("""\b(?:DH8D|DHC-8-4[0-9]{2}|Q400)\b""").containsMatchIn(text)) return "DHC8_Q400"
        return null
    }
}
