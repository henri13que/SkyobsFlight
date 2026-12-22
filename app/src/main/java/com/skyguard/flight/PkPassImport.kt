package com.skyguard.flight

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.Locale
import java.util.zip.ZipInputStream

internal object PkPassImport {
    const val MIME_TYPE = "application/vnd.apple.pkpass"
    const val SOURCE = "PKPass"
    private const val MAX_PACKAGE = 8 * 1024 * 1024
    private const val MAX_UNPACKED = 24 * 1024 * 1024
    private const val MAX_JSON = 256 * 1024
    private const val MAX_ENTRIES = 128

    class Invalid : IOException()

    fun read(input: InputStream): BoardingPass {
        val archive = input.readNBytes(MAX_PACKAGE + 1)
        if (archive.size > MAX_PACKAGE) throw Invalid()
        val digests = mutableMapOf<String, String>()
        val documents = mutableMapOf<String, ByteArray>()
        var total = 0
        ZipInputStream(ByteArrayInputStream(archive)).use { zip ->
            val buffer = ByteArray(8192)
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name.removeSuffix("/")
                if (digests.size == MAX_ENTRIES || name in digests ||
                    name.contains('\\') || name.contains(':') ||
                    name.split('/').any { it.isEmpty() || it == "." || it == ".." }
                ) throw Invalid()
                val json = if (name == "pass.json" || name == "manifest.json") ByteArrayOutputStream() else null
                val digest = MessageDigest.getInstance("SHA-1")
                while (true) {
                    val count = zip.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_UNPACKED || (json != null && json.size() + count > MAX_JSON)) throw Invalid()
                    digest.update(buffer, 0, count)
                    json?.write(buffer, 0, count)
                }
                if (json != null) documents[name] = json.toByteArray()
                digests[name] = if (entry.isDirectory) "" else digest.digest().joinToString("") { "%02x".format(it) }
            }
        }
        documents["manifest.json"]?.let { bytes ->
            val manifest = jsonObject(bytes)
            val files = digests.filter { (name, hash) -> hash.isNotEmpty() && name != "manifest.json" && name != "signature" }
            if (manifest.keySet() != files.keys || files.any { (name, hash) -> !hash.equals(manifest.string(name), true) }) {
                throw Invalid()
            }
        }
        return parsePass(jsonObject(documents["pass.json"] ?: throw Invalid()))
    }

    private fun parsePass(json: JsonObject): BoardingPass {
        val barcodes = json.get("barcodes")?.takeIf { it.isJsonArray }?.asJsonArray?.asSequence() ?: emptySequence()
        val candidates = barcodes.mapNotNull { it.takeIf { it.isJsonObject }?.asJsonObject } +
            sequenceOf(json.obj("barcode")).filterNotNull()
        for (barcode in candidates) {
            val format = when (barcode.string("format")) {
                "PKBarcodeFormatQR" -> BarcodeDisplayFormat.QR
                "PKBarcodeFormatPDF417" -> BarcodeDisplayFormat.PDF417
                "PKBarcodeFormatAztec" -> BarcodeDisplayFormat.AZTEC
                else -> continue
            }
            val message = barcode.string("message")?.takeIf { it.isNotBlank() && it.length <= 4096 } ?: continue
            val encoding = runCatching { charset(barcode.string("messageEncoding") ?: "UTF-8") }.getOrNull() ?: continue
            if (encoding.name() !in setOf("UTF-8", "ISO-8859-1", "windows-1252", "US-ASCII") ||
                !encoding.newEncoder().canEncode(message)
            ) continue
            return toPass(json, message, format, encoding.name())
        }
        throw Invalid()
    }

    private fun toPass(json: JsonObject, message: String, format: BarcodeDisplayFormat, encoding: String): BoardingPass {
        val semantic = json.obj("semantics")
        val departureZone = semantic?.string("departureLocationTimeZone")
        val departure = semantic?.localDateTime("originalDepartureDate", departureZone)
        val localDate = (departure ?: semantic?.localDateTime("currentDepartureDate", departureZone))?.toLocalDate()
        val parsed = IataBcbpParser.parse(message, format, SOURCE, localDate ?: LocalDate.now())
        val boardingPass = json.obj("boardingPass")
        val isAir = boardingPass?.string("transitType") == "PKTransitTypeAir"
        val semanticFrom = semantic?.airportCode("departureAirportCode")
        val semanticTo = semantic?.airportCode("destinationAirportCode")
        val compatibleRoute = !parsed.isIataBcbp ||
            ((parsed.encodedSegmentCount ?: 1) <= 1 &&
                (semanticFrom == null || semanticFrom == parsed.fromIata) &&
                (semanticTo == null || semanticTo == parsed.toIata))
        val flightFields = if (isAir && semantic != null && compatibleRoute) {
            val arrivalZone = semantic.string("destinationLocationTimeZone")
            val arrival = semantic.offsetDateTime("currentArrivalDate") ?: semantic.offsetDateTime("originalArrivalDate")
            PkPassFlightFields(
                departureTime = (semantic.localDateTime("currentDepartureDate", departureZone) ?: departure)
                    ?.toLocalTime()?.toString()?.take(5),
                arrivalTime = arrival?.localDateTime(arrivalZone)?.toLocalTime()?.toString()?.take(5),
                arrivalInstantIso = arrival?.toInstant()?.toString(),
                boardingTime = (semantic.localDateTime("currentBoardingDate", departureZone)
                    ?: semantic.localDateTime("originalBoardingDate", departureZone))
                    ?.toLocalTime()?.toString()?.take(5),
                departureTerminal = semantic.shortField("departureTerminal"),
                departureGate = semantic.shortField("departureGate"),
                boardingGroup = semantic.shortField("boardingGroup") ?: semantic.shortField("boardingZone"),
                departureCity = semantic.shortField("departureCityName", 80),
                arrivalCity = semantic.shortField("destinationCityName", 80),
                arrivalTerminal = semantic.shortField("destinationTerminal"),
                arrivalGate = semantic.shortField("destinationGate"),
                fareClass = semantic.shortField("ticketFareClass", 60),
                membershipStatus = semantic.shortField("membershipProgramStatus", 60),
                priorityStatus = semantic.shortField("priorityStatus", 60),
                securityScreening = semantic.shortField("securityScreening", 60),
                carrierName = semantic.shortField("airlineName", 80)
                    ?: semantic.shortField("transitProvider", 80),
            )
        } else null
        val pass = parsed.copy(
            rawValue = message,
            pkPassFlightFields = flightFields,
            pkPassDetails = boardingPass?.displayFields(),
            pkPassEncoding = encoding,
            pkPassTitle = json.string("description")?.trim()?.take(100)?.takeIf(String::isNotBlank),
        )
        // Keep the original BCBP segment identities whenever the code supplies them.
        if (pass.isIataBcbp || !isAir) return pass
        val airline = semantic?.string("airlineCode")?.uppercase(Locale.ROOT)?.takeIf { it.matches(Regex("[A-Z0-9]{2}")) }
        val number = semantic?.string("flightNumber")?.uppercase(Locale.ROOT)?.takeIf { it.matches(Regex("[0-9]{1,4}[A-Z]?")) }
        val flightCode = semantic?.string("flightCode")?.uppercase(Locale.ROOT)
            ?.takeIf { it.matches(Regex("[A-Z0-9]{2}[0-9]{1,4}[A-Z]?")) }
            ?: if (airline != null && number != null) airline + number else null
        val seat = semantic?.get("seats")?.takeIf { it.isJsonArray }?.asJsonArray
            ?.singleOrNull()?.takeIf { it.isJsonObject }?.asJsonObject?.string("seatNumber")?.trim()?.take(10)
        val name = semantic?.obj("passengerName")?.let {
            listOfNotNull(it.string("givenName"), it.string("familyName"))
                .joinToString(" ").trim().take(100).takeIf(String::isNotBlank)
        }
        return pass.copy(
            fromIata = semantic?.airportCode("departureAirportCode"),
            toIata = semantic?.airportCode("destinationAirportCode"),
            passengerName = name,
            flightDateIso = localDate?.toString(),
            carrierCode = airline,
            flightNumber = flightCode?.let(::flightNumberFromSearch)?.takeIf(String::isNotBlank),
            pnr = semantic?.string("confirmationNumber")?.trim()?.take(30)?.takeIf(String::isNotBlank),
            seat = seat?.takeIf(String::isNotBlank),
            sequence = semantic?.shortField("boardingSequenceNumber"),
        )
    }

    private fun JsonObject.offsetDateTime(key: String): OffsetDateTime? =
        string(key)?.let { runCatching { OffsetDateTime.parse(it) }.getOrNull() }

    private fun JsonObject.localDateTime(key: String, zone: String?): java.time.LocalDateTime? =
        offsetDateTime(key)?.localDateTime(zone)

    private fun OffsetDateTime.localDateTime(zone: String?): java.time.LocalDateTime? =
        if (zone == null) toLocalDateTime()
        else runCatching { atZoneSameInstant(ZoneId.of(zone)).toLocalDateTime() }.getOrNull()

    private fun JsonObject.shortField(key: String, maxLength: Int = 24): String? =
        string(key)?.trim()?.take(maxLength)?.takeIf(String::isNotBlank)

    private fun JsonObject.displayFields(): List<PkPassDetail>? =
        sequenceOf("headerFields", "primaryFields", "secondaryFields", "auxiliaryFields", "backFields", "additionalInfoFields")
            .flatMap { key -> get(key)?.takeIf { it.isJsonArray }?.asJsonArray?.asSequence() ?: emptySequence() }
            .mapNotNull { element ->
                val field = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                val value = field.shortField("value", 1000) ?: return@mapNotNull null
                val label = field.shortField("label", 100).orEmpty()
                PkPassDetail(label, value)
            }
            .distinct()
            .take(64)
            .toList()
            .takeIf { it.isNotEmpty() }

    private fun jsonObject(bytes: ByteArray): JsonObject =
        JsonParser.parseString(bytes.toString(Charsets.UTF_8)).takeIf { it.isJsonObject }?.asJsonObject ?: throw Invalid()

    private fun JsonObject.obj(key: String): JsonObject? = get(key)?.takeIf { it.isJsonObject }?.asJsonObject

    private fun JsonObject.string(key: String): String? =
        get(key)?.takeIf { it.isJsonPrimitive && (it.asJsonPrimitive.isString || it.asJsonPrimitive.isNumber) }?.asString

    private fun JsonObject.airportCode(key: String): String? =
        string(key)?.uppercase(Locale.ROOT)?.takeIf(AviationRegistry::isValidIata)
}
