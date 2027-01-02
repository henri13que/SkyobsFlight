package com.skyguard.flight

import java.text.Normalizer

internal data class FlightNumberParts(
    val iataNumber: String,
    val iataCarrier: String,
    val digits: String,
    val suffix: String,
    val icaoCallsign: String?,
)

enum class FlightIdentityConfidence { REGISTERED_CARRIER, UNREGISTERED_CARRIER }

data class FlightIdentityEvidence(
    val rawFlightNumber: String? = null,
    val rawCallsign: String? = null,
    val operatingCarrierIata: String? = null,
    val canonicalIataNumber: String? = null,
    val canonicalIcaoCallsign: String? = null,
    val aliases: List<String> = emptyList(),
    val confidence: FlightIdentityConfidence,
    val source: String? = null,
)

internal data class ResolvedFlightIdentity(
    val canonicalIataNumber: String?,
    val canonicalIcaoCallsign: String?,
    val aliases: Set<String>,
    val evidence: FlightIdentityEvidence,
)

internal object FlightIdentity {
    private val pattern = Regex(
        """([A-Za-z]{3}|[A-Za-z][A-Za-z0-9]|[0-9][A-Za-z])[\s\p{Zs}]*[\p{Pd}\u2212]?[\s\p{Zs}]*(0[0-9]{4}|[0-9]{1,4})(?:[\s\p{Zs}]*([A-Za-z]))?""",
    )
    private val bareNumberPattern = Regex("""(0[0-9]{4}|[0-9]{1,4})([A-Z])?""")
    private val prefixedNumberPattern = Regex("""(?:[A-Z0-9]{2,3})?(0[0-9]{4}|[0-9]{1,4})([A-Z])?""")
    private val invisible = Regex("""[\u200B-\u200F\u2066-\u2069\uFEFF]""")
    private val fallbackIataToIcao = mapOf(
        "SU" to "AFL", "U6" to "SVR", "S7" to "SBI", "DP" to "PBD", "UT" to "UTA",
        "FV" to "SDM", "N4" to "NWS", "WZ" to "RWZ", "YC" to "LLM", "A4" to "AZO",
        "5N" to "AUL", "7R" to "RLU", "I8" to "IZA", "R3" to "SYL", "6R" to "DRU",
        "TK" to "THY", "EK" to "UAE", "QR" to "QTR", "LH" to "DLH", "AF" to "AFR",
        "BA" to "BAW", "AA" to "AAL", "DL" to "DAL", "UA" to "UAL", "FZ" to "FDB",
        "HY" to "UZB", "KC" to "KZR", "PC" to "PGT", "J2" to "AHY", "B2" to "BRU",
        "W6" to "WZZ", "W9" to "WUK", "W4" to "WMT", "FR" to "RYR", "U2" to "EZY",
        "RK" to "RUK", "JU" to "ASL", "LO" to "LOT", "OS" to "AUA", "LX" to "SWR",
        "KL" to "KLM", "IB" to "IBE", "AY" to "FIN", "SK" to "SAS", "AZ" to "ITY",
        "EY" to "ETD", "SQ" to "SIA", "CX" to "CPA", "NH" to "ANA", "JL" to "JAL",
        "KE" to "KAL", "OZ" to "AAR", "TG" to "THA", "QF" to "QFA", "NZ" to "ANZ",
        "AC" to "ACA", "AI" to "AIC", "A3" to "AEE", "2S" to "STW",
    )
    private val fallbackIcaoToIata = fallbackIataToIcao.entries.associate { (iata, icao) -> icao to iata }

    // Display and pass matching only. Keep the published flight number and callsign intact.
    private val rossiyaSeries = Regex("""(?:SU|AFL|FV|SDM)[\s\p{Zs}]*[\p{Pd}\u2212]?[\s\p{Zs}]*0?(6[0-9]{3}[A-Z]?)""")
    fun rossiyaLeg(raw: String?): String? =
        raw?.trim()?.uppercase()?.let { rossiyaSeries.matchEntire(it)?.groupValues?.get(1) }

    fun normalize(raw: String): String = parse(raw)?.iataNumber.orEmpty()

    fun parse(raw: String): FlightNumberParts? {
        val input = Normalizer.normalize(raw, Normalizer.Form.NFKC).replace(invisible, "").trim()
        val match = pattern.matchEntire(input) ?: return null
        val carrier = match.groupValues[1].uppercase()
        val digits = match.groupValues[2].takeLast(4)
        val suffix = match.groupValues[3].uppercase()
        val airline = AviationRegistry.findAirline(carrier)
        val iataCarrier = when {
            carrier.length == 2 -> carrier
            airline != null -> airline.iata
            else -> fallbackIcaoToIata[carrier] ?: return null
        }
        val icaoCarrier = airline?.let { it.callsignPrefix?.uppercase() ?: it.icao.uppercase() }
            ?: fallbackIataToIcao[iataCarrier]
        val normalizedDigits = digits.padStart(4, '0')
        val callSignDigits = digits.trimStart('0').ifEmpty { "0" }
        return FlightNumberParts(
            iataNumber = iataCarrier + normalizedDigits + suffix,
            iataCarrier = iataCarrier,
            digits = digits,
            suffix = suffix,
            icaoCallsign = icaoCarrier?.let { it + callSignDigits + suffix },
        )
    }

    fun resolve(
        rawFlightNumber: String?,
        rawCallsign: String? = null,
        operatingCarrierIata: String? = null,
        source: String? = null,
    ): ResolvedFlightIdentity {
        val numberParts = rawFlightNumber?.let(::parse)
        val callsignParts = rawCallsign?.let(::parse)
        val operatingNumber = operatingCarrierIata?.let { withCarrier(rawFlightNumber, it) }?.let(::parse)
        val aliases = buildSet {
            listOfNotNull(numberParts, callsignParts, operatingNumber).forEach { add(it.iataNumber) }
        }
        val canonicalNumber = numberParts?.iataNumber ?: operatingNumber?.iataNumber ?: callsignParts?.iataNumber
        val canonicalCallsign = callsignParts?.icaoCallsign ?: operational(rawCallsign)
            ?: numberParts?.icaoCallsign ?: operatingNumber?.icaoCallsign
        val carrier = numberParts?.iataCarrier ?: operatingNumber?.iataCarrier ?: callsignParts?.iataCarrier
        val confidence = if (carrier != null && AviationRegistry.findAirline(carrier) != null) {
            FlightIdentityConfidence.REGISTERED_CARRIER
        } else {
            FlightIdentityConfidence.UNREGISTERED_CARRIER
        }
        val evidence = FlightIdentityEvidence(
            rawFlightNumber = rawFlightNumber?.trim()?.takeIf(String::isNotEmpty),
            rawCallsign = rawCallsign?.trim()?.takeIf(String::isNotEmpty),
            operatingCarrierIata = operatingCarrierIata?.trim()?.uppercase()?.takeIf(String::isNotEmpty),
            canonicalIataNumber = canonicalNumber,
            canonicalIcaoCallsign = canonicalCallsign,
            aliases = aliases.toList(),
            confidence = confidence,
            source = source?.takeIf(String::isNotBlank),
        )
        return ResolvedFlightIdentity(canonicalNumber, canonicalCallsign, aliases, evidence)
    }

    // An ATC identifier may contain several trailing letters. It is not a ticket number.
    fun operational(raw: String?): String? = cleanCallsign(raw).takeIf {
        it.matches(Regex("[A-Z]{3}[A-Z0-9]{1,5}")) && it.any(Char::isDigit)
    }

    fun callsign(raw: String?, fallbackFlightNumber: String? = null): String? {
        val input = cleanCallsign(raw)
        if (input.isNotEmpty()) return parse(input)?.icaoCallsign ?: input
        return parse(fallbackFlightNumber.orEmpty())?.icaoCallsign
    }

    fun icaoCallsign(raw: String): String? = parse(raw)?.icaoCallsign

    fun callsignsMatch(first: String?, second: String?): Boolean {
        val firstClean = cleanCallsign(first)
        val secondClean = cleanCallsign(second)
        if (firstClean.isEmpty() || secondClean.isEmpty()) return false
        val firstNumber = normalize(firstClean)
        val secondNumber = normalize(secondClean)
        return if (firstNumber.isNotEmpty() && secondNumber.isNotEmpty()) {
            firstNumber == secondNumber
        } else {
            firstClean == secondClean
        }
    }

    /**
     * Unified flight/callsign compatibility check (A-05).
     * Properly parses alphanumeric carrier prefixes (S7, W6, W9, 2S, etc.), validates allowed
     * operating carriers (including Rossiya SU6xxx <-> SDM6xxx), and never uses naive first-digits regex.
     */
    fun radarCallsignsCompatible(
        callsign: String?,
        flightNumber: String?,
        operatingCarrierIata: String? = null,
        operationalCallsign: String? = null,
    ): Boolean {
        val csClean = cleanCallsign(callsign)
        val fnClean = cleanCallsign(flightNumber)
        if (csClean.isEmpty() || fnClean.isEmpty()) return true
        val opClean = cleanCallsign(operationalCallsign)
        if (opClean.isNotEmpty() && csClean == opClean) return true

        val csParts = parse(csClean)
        val fnParts = parse(fnClean)
        val allowedIata = mutableSetOf<String>()
        val allowedIcao = mutableSetOf<String>()
        fun addCarrier(code: String?) {
            val c = cleanCallsign(code)
            if (c.isEmpty()) return
            val airline = AviationRegistry.findAirline(c)
            if (c.length == 2) {
                allowedIata += c
                (airline?.callsignPrefix?.uppercase() ?: airline?.icao?.uppercase() ?: fallbackIataToIcao[c])?.let { allowedIcao += it }
            } else if (c.length == 3) {
                allowedIcao += c
                (airline?.iata?.uppercase() ?: fallbackIcaoToIata[c])?.let { allowedIata += it }
            }
        }
        fnParts?.let {
            addCarrier(it.iataCarrier)
            it.icaoCallsign?.take(3)?.let(::addCarrier)
        }
        addCarrier(operatingCarrierIata)
        if (rossiyaLeg(fnClean) != null) {
            addCarrier("FV")
            addCarrier("SDM")
            addCarrier("SU")
            addCarrier("AFL")
        }

        if (csParts != null && fnParts != null) {
            val csDigits = csParts.digits.trimStart('0').ifEmpty { "0" }
            val fnDigits = fnParts.digits.trimStart('0').ifEmpty { "0" }
            if (csDigits != fnDigits) return false
            if (fnParts.suffix.isNotEmpty() && csParts.suffix.isNotEmpty() && csParts.suffix != fnParts.suffix) return false
            val csIcao = csParts.icaoCallsign?.take(3)
            if (csIcao != null && csIcao in allowedIcao) return true
            if (csParts.iataCarrier in allowedIata) return true
            return false
        }
        val csOp = operational(csClean)
        if (csOp != null && fnParts != null) {
            val prefix = csOp.take(3)
            return prefix in allowedIcao
        }
        return csClean == fnClean
    }

    fun withCarrier(rawFlightIdentifier: String?, carrier: String?): String? {
        val carrierCode = carrier?.trim()?.uppercase()?.takeIf { it.length in 2..3 } ?: return null
        val canonicalCarrier = parse(carrierCode + "1")?.iataCarrier ?: return null
        val input = Normalizer.normalize(rawFlightIdentifier.orEmpty(), Normalizer.Form.NFKC)
            .replace(invisible, "").uppercase().filter(Char::isLetterOrDigit)
        val parts = parse(input)
        if (parts != null && parts.iataCarrier != canonicalCarrier) return null
        val numberParts = parts?.let { it.digits to it.suffix }
            ?: prefixedNumberPattern.matchEntire(input)?.let { it.groupValues[1] to it.groupValues[2] }
            ?: bareNumberPattern.matchEntire(input)?.let { it.groupValues[1] to it.groupValues[2] }
            ?: return null
        return normalize(canonicalCarrier + numberParts.first + numberParts.second).takeIf(String::isNotBlank)
    }

    fun providerVariants(raw: String): List<String> {
        val parts = parse(raw) ?: return emptyList()
        val digits = parts.digits.trimStart('0').ifEmpty { "0" }
        return (digits.length..4).map { width ->
            parts.iataCarrier + digits.padStart(width, '0') + parts.suffix
        }
    }

    fun formats(raw: String): List<String> {
        val parts = parse(raw) ?: return emptyList()
        val iataVariants = providerVariants(raw)
        val icaoCarrier = parts.icaoCallsign?.dropLast(parts.digits.trimStart('0').ifEmpty { "0" }.length + parts.suffix.length)
        val digits = parts.digits.trimStart('0').ifEmpty { "0" }
        val icaoVariants = icaoCarrier?.let { carrier ->
            (digits.length..4).map { width -> carrier + digits.padStart(width, '0') + parts.suffix }
        }.orEmpty()
        return (iataVariants + icaoVariants).distinct()
    }

    private fun cleanCallsign(raw: String?): String = Normalizer.normalize(
        raw.orEmpty(), Normalizer.Form.NFKC,
    ).replace(invisible, "").uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }
}