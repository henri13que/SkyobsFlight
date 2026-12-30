package com.skyguard.flight

import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

object AirlineTicketPrefix {
    private val map = mapOf(
        "001" to "American Airlines",
        "006" to "Delta Air Lines",
        "014" to "Air Canada",
        "016" to "United Airlines",
        "045" to "LATAM",
        "055" to "ITA Airways",
        "057" to "Air France",
        "064" to "Czech Airlines",
        "074" to "KLM",
        "075" to "Iberia",
        "079" to "Philippine Airlines",
        "080" to "LOT Polish Airlines",
        "081" to "Qantas",
        "086" to "Air New Zealand",
        "098" to "Air India",
        "105" to "Finnair",
        "115" to "Air Serbia",
        "117" to "SAS",
        "125" to "British Airways",
        "131" to "Japan Airlines",
        "157" to "Qatar Airways",
        "160" to "Cathay Pacific",
        "176" to "Emirates",
        "180" to "Korean Air",
        "199" to "El Al",
        "205" to "ANA",
        "216" to "UTair",
        "217" to "Thai Airways",
        "220" to "Lufthansa",
        "232" to "Malaysia Airlines",
        "235" to "Turkish Airlines",
        "250" to "Uzbekistan Airways",
        "257" to "Austrian Airlines",
        "262" to "Ural Airlines",
        "265" to "flydubai",
        "297" to "China Airlines",
        "312" to "IndiGo",
        "421" to "S7 Airlines",
        "462" to "Air Astana",
        "469" to "Pobeda",
        "485" to "Pegasus Airlines",
        "512" to "Royal Jordanian",
        "514" to "Air Arabia",
        "555" to "Аэрофлот",
        "607" to "Etihad Airways",
        "618" to "Singapore Airlines",
        "624" to "Pegasus",
        "628" to "Belavia",
        "695" to "EVA Air",
        "724" to "SWISS",
        "738" to "Vietnam Airlines",
        "774" to "EgyptAir",
        "781" to "China Eastern",
        "784" to "China Southern",
        "825" to "AZAL",
        "876" to "Sichuan Airlines",
        "932" to "Virgin Atlantic",
        "988" to "Asiana Airlines",
        "999" to "Air China",
    )

    fun nameFor(code: String?): String? {
        val clean = code?.filter(Char::isDigit)?.takeIf { it.isNotEmpty() }?.padStart(3, '0')?.takeLast(3) ?: return null
        return map[clean]
    }
}

data class ExtractedPassDetails(
    val eTicket: String? = null,
    val airlineNumericCode: String? = null,
    val validatingCarrier: String? = null,
    val boardingTime: String? = null,
    val boardingGroup: String? = null,
    val baggage: String? = null,
    val carryOn: String? = null,
    val fareCode: String? = null,
    val gate: String? = null,
    val terminal: String? = null,
    val pnr: String? = null,
    val ticketLinkType: String? = null, // "self_transfer" | "single"
    val securityScreening: String? = null,
) {
    fun mergeWith(other: ExtractedPassDetails?): ExtractedPassDetails {
        if (other == null) return this
        return ExtractedPassDetails(
            eTicket = eTicket ?: other.eTicket,
            airlineNumericCode = airlineNumericCode ?: other.airlineNumericCode,
            validatingCarrier = validatingCarrier ?: other.validatingCarrier,
            boardingTime = boardingTime ?: other.boardingTime,
            boardingGroup = boardingGroup ?: other.boardingGroup,
            baggage = baggage ?: other.baggage,
            carryOn = carryOn ?: other.carryOn,
            fareCode = fareCode ?: other.fareCode,
            gate = gate ?: other.gate,
            terminal = terminal ?: other.terminal,
            pnr = pnr ?: other.pnr,
            ticketLinkType = if (ticketLinkType == "self_transfer" || other.ticketLinkType == "self_transfer") {
                "self_transfer"
            } else ticketLinkType ?: other.ticketLinkType,
            securityScreening = securityScreening ?: other.securityScreening,
        )
    }

    fun applyTo(pass: BoardingPass): BoardingPass {
        val current = pass.pkPassFlightFields ?: PkPassFlightFields()
        val safeGate = PassTextExtractor.sanitizeGate(gate, pass.seat)
        val safeTerminal = PassTextExtractor.sanitizeTerminal(terminal)
        val mergedFields = current.copy(
            boardingTime = current.boardingTime ?: boardingTime,
            boardingGroup = current.boardingGroup ?: boardingGroup,
            departureGate = PassTextExtractor.sanitizeGate(current.departureGate, pass.seat) ?: safeGate,
            departureTerminal = PassTextExtractor.sanitizeTerminal(current.departureTerminal) ?: safeTerminal,
            fareClass = current.fareClass ?: fareCode,
            securityScreening = current.securityScreening ?: securityScreening,
        )
        val extraDetails = buildList {
            carryOn?.let { add(PkPassDetail(tr("Ручная кладь", "Carry-on"), it)) }
            eTicket?.let { add(PkPassDetail("e-ticket", it)) }
            validatingCarrier?.let { add(PkPassDetail(tr("Билет выписан", "Ticket issued by"), it)) }
            when (ticketLinkType) {
                "self_transfer" -> add(PkPassDetail(tr("Пересадка", "Transfer"), tr("Самостоятельная пересадка (self-transfer)", "Self-transfer")))
                "single" -> add(PkPassDetail(tr("Пересадка", "Transfer"), tr("Единый билет", "Single ticket")))
            }
        }
        val existingLabels = pass.pkPassDetails.orEmpty().map { it.label.lowercase() }.toSet()
        val mergedDetails = (pass.pkPassDetails.orEmpty() + extraDetails.filter { it.label.lowercase() !in existingLabels })
            .takeIf { it.isNotEmpty() }
        return pass.copy(
            pnr = pass.pnr ?: pnr,
            baggageInfo = pass.baggageInfo ?: baggage,
            airlineNumericCode = pass.airlineNumericCode ?: airlineNumericCode,
            pkPassFlightFields = mergedFields.takeIf { it != PkPassFlightFields() },
            pkPassDetails = mergedDetails,
        )
    }
}

object PassTextExtractor {
    private val eTicketRe = Regex("""\b(\d{3})[\s-]?(\d{10})\b""")
    private val boardRe = Regex("""(?:посадк[аи]\s*(?:до|в|с)?|boarding(?:\s*(?:time|ends|at|starts))?)[:\s]*(\d{1,2}:\d{2})""", RegexOption.IGNORE_CASE)
    private val groupRe = Regex("""(?:групп[аы]\s*посадки|зон[аы]\s*посадки|boarding\s*(?:group|zone)|group|zone)[:\s#-]*([A-Z0-9]{1,4})""", RegexOption.IGNORE_CASE)
    private val bagRe = Regex("""(?:багаж|checked\s*bag(?:gage)?|baggage)[:\s]*([0-9]+\s*(?:x\s*[0-9]+\s*)?(?:кг|kg|pc|шт|мест[ао]?))""", RegexOption.IGNORE_CASE)
    private val bagShortRe = Regex("""\b([1-3]PC|[1-3]\s*[x×]\s*\d{2}\s*(?:кг|kg))\b""", RegexOption.IGNORE_CASE)
    private val carryRe = Regex("""(?:ручная\s*кладь|carry[\s-]*on|cabin\s*bag)[:\s]*(\d{1,2}\s*(?:кг|kg|pc))""", RegexOption.IGNORE_CASE)
    private val fareRe = Regex("""(?:тариф|fare(?:\s*basis|\s*code|\s*class)?)[:\s]*([A-Z0-9]{2,10})""", RegexOption.IGNORE_CASE)
    private val gateRe = Regex("""(?:выход|гейт|gate)[ \t:#-]*([A-Z]?\d{1,3}[A-Z]?)\b""", RegexOption.IGNORE_CASE)
    private val termRe = Regex("""(?:терминал|terminal)[ \t:#-]*([A-Z0-9]{1,4})\b""", RegexOption.IGNORE_CASE)
    private val seatLabelRe = Regex("""(?:место|seat)[ \t:#-]*(\d{1,2}[A-K])\b""", RegexOption.IGNORE_CASE)
    private val pnrRe = Regex("""(?:pnr|код\s*брони(?:рования)?|бронь|booking\s*(?:ref|code)|confirmation)[:\s#-]*([A-Z0-9]{5,8})\b""", RegexOption.IGNORE_CASE)
    private val selfTransferRe = Regex("""(self[\s-]*transfer|самостоятельн\w*\s*пересадк|отдельн\w*\s*билет|separate\s*tickets?|не\s*единый\s*билет|kiwi\.com|re-check\s*baggage|забрать\s*и\s*сдать\s*багаж)""", RegexOption.IGNORE_CASE)
    private val singleTicketRe = Regex("""(единый\s*билет|single\s*ticket|through[\s-]*check|сквозн\w*\s*регистрац|interline)""", RegexOption.IGNORE_CASE)
    private val ssssRe = Regex("""\bSSSS\b""", RegexOption.IGNORE_CASE)

    private val fieldStopWords = setOf(
        "GATE", "SEAT", "TERM", "TERMINAL", "BOARD", "BOARDING", "TIME", "GROUP", "ZONE",
        "FLIGHT", "DATE", "SEQ", "CLASS", "CABIN", "FROM", "TO", "PNR", "PASS", "NAME",
        "BAG", "BAGGAGE", "DESK", "CHECK", "OPEN", "CLOSE", "CLOSES", "INFO", "TBD", "TBA",
        "NONE", "NULL", "ВЫХОД", "ГЕЙТ", "МЕСТО", "ТЕРМ", "ПОСАДКА", "РЕЙС", "ЗОНА", "ГРУППА",
    )
    private val validTerminalRe = Regex("""^(?:T?[0-9]{1,2}[A-Z]?|[A-Z]{1,2}|INTL|DOM)$""")
    private val validGateRe = Regex("""^[A-Z]?\d{1,3}[A-Z]?$""")

    fun sanitizeTerminal(raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf(String::isNotEmpty) ?: return null
        val clean = trimmed.uppercase()
        if (clean in fieldStopWords) return null
        return trimmed.takeIf { validTerminalRe.matches(clean) }
    }

    fun sanitizeGate(raw: String?, seat: String? = null): String? {
        val trimmed = raw?.trim()?.takeIf(String::isNotEmpty) ?: return null
        val clean = trimmed.uppercase()
        if (clean in fieldStopWords) return null
        if (!validGateRe.matches(clean)) return null
        val normSeat = seat?.trim()?.uppercase()?.trimStart('0')
        if (!normSeat.isNullOrBlank() && clean.trimStart('0') == normSeat) return null
        return trimmed
    }

    fun extract(rawText: String?, knownSeat: String? = null): ExtractedPassDetails? {
        val text = rawText?.takeIf(String::isNotBlank) ?: return null
        val et = eTicketRe.find(text)
        val numCode = et?.groupValues?.getOrNull(1)
        val detectedSeat = knownSeat ?: seatLabelRe.find(text)?.groupValues?.getOrNull(1)
        val result = ExtractedPassDetails(
            eTicket = et?.let { "${it.groupValues[1]}-${it.groupValues[2]}" },
            airlineNumericCode = numCode,
            validatingCarrier = AirlineTicketPrefix.nameFor(numCode),
            boardingTime = boardRe.find(text)?.groupValues?.getOrNull(1)?.padStart(5, '0'),
            boardingGroup = groupRe.find(text)?.groupValues?.getOrNull(1)?.uppercase()?.takeUnless { it in fieldStopWords },
            baggage = (bagRe.find(text) ?: bagShortRe.find(text))?.groupValues?.getOrNull(1)?.replace(Regex("""\s+"""), " ")?.trim()?.uppercase(),
            carryOn = carryRe.find(text)?.groupValues?.getOrNull(1)?.replace(Regex("""\s+"""), " ")?.trim()?.uppercase(),
            fareCode = fareRe.find(text)?.groupValues?.getOrNull(1)?.uppercase()?.takeUnless { it in fieldStopWords },
            gate = sanitizeGate(gateRe.find(text)?.groupValues?.getOrNull(1), detectedSeat),
            terminal = sanitizeTerminal(termRe.find(text)?.groupValues?.getOrNull(1)),
            pnr = pnrRe.find(text)?.groupValues?.getOrNull(1)?.uppercase(),
            ticketLinkType = when {
                selfTransferRe.containsMatchIn(text) -> "self_transfer"
                singleTicketRe.containsMatchIn(text) -> "single"
                else -> null
            },
            securityScreening = if (ssssRe.containsMatchIn(text)) tr("SSSS (допконтроль)", "SSSS (extra screening)") else null,
        )
        return if (result == ExtractedPassDetails()) null else result
    }
}

object SeatHint {
    private val seatRe = Regex("""^(\d{1,2})([A-K])$""")

    private enum class CabinLayout { REGIONAL_2_2, REGIONAL_2_3, NARROW_3_3, WIDE_BODY, UNKNOWN }

    private fun detectLayout(model: String?): CabinLayout {
        val m = model?.trim()?.uppercase()?.takeIf(String::isNotBlank) ?: return CabinLayout.UNKNOWN
        return when {
            Regex("""\b(E170|E175|E190|E195|E290|E295|E75|E90|E95|ERJ|CRJ|ATR|DH8|Q400|DHC)\b""").containsMatchIn(m) || m.contains("EMBRAER") -> CabinLayout.REGIONAL_2_2
            Regex("""\b(A220|BCS|RRJ|SSJ|B717|MD-?8|MD-?9)\b""").containsMatchIn(m) || m.contains("SUPERJET") -> CabinLayout.REGIONAL_2_3
            Regex("""\b(A318|A319|A320|A321|318|319|320|321|A19N|A20N|A21N|B73[0-9]|73[3-9]|B3[789]M|737|738|739|B75[237]|75[237]|MC-?21|MS-?21|TU-?204|TU-?214)\b""").containsMatchIn(m) -> CabinLayout.NARROW_3_3
            Regex("""\b(A33[02389]|33[02389]|A34[0-9]|34[0-9]|A35[09K]|35[09K]|A38[08]|38[08]|B74[0-9]|74[478]|B76[0-9]|76[2347]|B77[0-9W]|77[237W]|B78[0-9X]|78[789X])\b""").containsMatchIn(m) -> CabinLayout.WIDE_BODY
            else -> CabinLayout.UNKNOWN
        }
    }

    fun isConfirmedWindowSeat(seat: String?, aircraftModel: String?): Boolean {
        val cleaned = seat?.trim()?.uppercase()?.trimStart('0').orEmpty()
        val m = seatRe.matchEntire(cleaned) ?: return false
        val col = m.groupValues[2][0]
        return when (detectLayout(aircraftModel)) {
            CabinLayout.REGIONAL_2_2 -> col == 'A' || col == 'D'
            CabinLayout.REGIONAL_2_3, CabinLayout.NARROW_3_3 -> col == 'A' || col == 'F'
            CabinLayout.WIDE_BODY -> col == 'A' || col == 'K'
            CabinLayout.UNKNOWN -> false
        }
    }

    fun describe(
        seat: String?,
        fromLat: Double? = null,
        fromLon: Double? = null,
        toLat: Double? = null,
        toLon: Double? = null,
        depInstantMs: Long? = null,
        aircraftModel: String? = null,
        aircraftReg: String? = null,
        english: Boolean = false,
    ): String? {
        val cleaned = seat?.trim()?.uppercase()?.trimStart('0').orEmpty()
        val m = seatRe.matchEntire(cleaned) ?: return null
        val col = m.groupValues[2][0]
        val layout = detectLayout(aircraftModel)
        val position = if (english) when (layout) {
            CabinLayout.REGIONAL_2_2 -> when (col) {
                'A', 'D' -> "window"
                'B', 'C' -> "aisle"
                else -> "seat $col"
            }
            CabinLayout.REGIONAL_2_3 -> when (col) {
                'A', 'F', 'E' -> if (col == 'E') "window / middle" else "window"
                'C', 'D' -> "aisle"
                else -> "middle / aisle"
            }
            CabinLayout.NARROW_3_3 -> when (col) {
                'A', 'F' -> "window"
                'B', 'E' -> "middle"
                'C', 'D' -> "aisle"
                else -> "seat $col"
            }
            CabinLayout.WIDE_BODY -> when (col) {
                'A', 'K' -> "window"
                'C', 'D', 'G', 'H' -> "aisle"
                'E', 'F' -> "middle"
                else -> "middle / window (layout varies)"
            }
            CabinLayout.UNKNOWN -> when (col) {
                'A', 'F', 'K' -> "window"
                'C', 'D', 'G', 'H' -> "aisle (or window on small jets)"
                else -> "middle"
            }
        } else when (layout) {
            CabinLayout.REGIONAL_2_2 -> when (col) {
                'A', 'D' -> "окно"
                'B', 'C' -> "проход"
                else -> "место $col"
            }
            CabinLayout.REGIONAL_2_3 -> when (col) {
                'A', 'F', 'E' -> if (col == 'E') "у окна / середина" else "окно"
                'C', 'D' -> "проход"
                else -> "середина / проход"
            }
            CabinLayout.NARROW_3_3 -> when (col) {
                'A', 'F' -> "окно"
                'B', 'E' -> "середина"
                'C', 'D' -> "проход"
                else -> "место $col"
            }
            CabinLayout.WIDE_BODY -> when (col) {
                'A', 'K' -> "окно"
                'C', 'D', 'G', 'H' -> "проход"
                'E', 'F' -> "середина"
                else -> "середина / окно (зависит от компоновки)"
            }
            CabinLayout.UNKNOWN -> when (col) {
                'A', 'F', 'K' -> "окно"
                'C', 'D', 'G', 'H' -> "проход (или у окна на малых бортах)"
                else -> "середина"
            }
        }
        val side = when (layout) {
            CabinLayout.REGIONAL_2_2 -> if (col <= 'B') "left" else "right"
            CabinLayout.WIDE_BODY -> if (col <= 'C') "left" else if (col >= 'H') "right" else "center"
            else -> if (col <= 'C') "left" else "right"
        }
        val sideLabel = if (english) when (side) {
            "left" -> "left side"
            "right" -> "right side"
            else -> "center block"
        } else when (side) {
            "left" -> "левый борт"
            "right" -> "правый борт"
            else -> "центральный блок"
        }
        val sunNote = if (side != "center" && fromLat != null && fromLon != null && toLat != null && toLon != null && depInstantMs != null && depInstantMs > 0L) {
            val brg = initialBearing(fromLat, fromLon, toLat, toLon)
            val sun = approxSolarAzimuth((fromLat + toLat) / 2.0, (fromLon + toLon) / 2.0, depInstantMs + 3_600_000L)
            if (sun == null) {
                if (english) "night flight" else "в полёте темно"
            } else {
                val rel = ((sun - brg) + 360.0) % 360.0
                when {
                    rel in 20.0..160.0 -> if (english) {
                        if (side == "right") "sun on right (window)" else "shade (sun on opposite side)"
                    } else {
                        if (side == "right") "солнце справа (в окно)" else "тень (солнце с другого борта)"
                    }
                    rel in 200.0..340.0 -> if (english) {
                        if (side == "left") "sun on left (window)" else "shade (sun on opposite side)"
                    } else {
                        if (side == "left") "солнце слева (в окно)" else "тень (солнце с другого борта)"
                    }
                    else -> if (english) "sun ahead / behind" else "солнце по курсу / сзади"
                }
            }
        } else null
        val modelTrim = aircraftModel?.trim()?.takeIf(String::isNotBlank)
        val regTrim = aircraftReg?.trim()?.takeIf(String::isNotBlank)
        val sourceTag = if (english) when {
            regTrim != null && modelTrim != null -> "confirmed: $regTrim ($modelTrim)"
            regTrim != null -> "confirmed tail $regTrim"
            modelTrim != null -> "estimated aircraft: $modelTrim"
            else -> "approx., aircraft type unknown"
        } else when {
            regTrim != null && modelTrim != null -> "подтверждено: $regTrim ($modelTrim)"
            regTrim != null -> "подтверждено по борту $regTrim"
            modelTrim != null -> "предполагаемый борт: $modelTrim"
            else -> "приблизительно, тип борта пока неизвестен"
        }
        return listOfNotNull(position, sideLabel, sunNote).joinToString(" · ") + " · $sourceTag"
    }

    private fun initialBearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = lat1 * PI / 180.0
        val p2 = lat2 * PI / 180.0
        val dl = (lon2 - lon1) * PI / 180.0
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return (atan2(y, x) * 180.0 / PI + 360.0) % 360.0
    }

    private fun approxSolarAzimuth(lat: Double, lon: Double, tsMs: Long): Double? {
        val dt = Instant.ofEpochMilli(tsMs).atOffset(ZoneOffset.UTC)
        val doy = dt.dayOfYear
        val utcHours = dt.hour + dt.minute / 60.0
        val decl = -23.44 * cos(2.0 * PI * (doy + 10) / 365.0) * PI / 180.0
        val solarTime = (utcHours + lon / 15.0 + 24.0) % 24.0
        val hourAngle = (solarTime - 12.0) * 15.0 * PI / 180.0
        val latR = lat * PI / 180.0
        val elev = asin((sin(latR) * sin(decl) + cos(latR) * cos(decl) * cos(hourAngle)).coerceIn(-1.0, 1.0))
        if (elev < -2.0 * PI / 180.0) return null
        val y = -sin(hourAngle)
        val x = kotlin.math.tan(decl) * cos(latR) - sin(latR) * cos(hourAngle)
        return (atan2(y, x) * 180.0 / PI + 360.0) % 360.0
    }
}
