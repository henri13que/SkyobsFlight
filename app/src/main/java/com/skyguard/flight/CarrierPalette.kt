package com.skyguard.flight

import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

internal data class CarrierPalette(val primary: Long, val accent: Long, @param:DrawableRes val mark: Int? = null)

internal data class FlightBrandStyle(
    val brandCode: String?,
    @param:DrawableRes val mark: Int?,
    val background: Color,
    val foreground: Color,
    val accent: Color?,
)

private val wizz = CarrierPalette(0xFFC6007E, 0xFF312782, carrierMark("wizzair"))
private val ryanair = CarrierPalette(0xFF073590, 0xFFF1C933, carrierMark("ryanair"))

// Presentation only. Never replace flight identifiers, operating carrier or BCBP data.
internal fun boardingBrand(code: String?, name: String?): String? {
    val id = code?.trim()?.uppercase()
    return when (id) {
        "W6", "W4", "W9", "5W", "WZZ", "WMT", "WUK", "WAZ" -> "W6"
        "FR", "RK", "RYR", "RUK" -> "FR"
        "AL", "MAY", "RR", "RYS", "LW", "LDA" ->
            if (name?.contains("Ryanair", ignoreCase = true) == true) "FR" else id
        "U2", "EC", "DS", "EZY", "EJU", "EZS" -> "U2"
        "DY", "D8", "NAX", "NSZ" -> "DY"
        "HV", "TO", "TRA", "TVF" -> "HV"
        "JQ", "GK", "3K", "JST", "JJP", "JSA" -> "JQ"
        "AK", "D7", "FD", "QZ", "XJ", "Z2", "AXM", "XAX", "AIQ", "AWQ", "TAX", "APG" -> "AK"
        "LA", "LP", "LU", "PZ", "XL", "JJ", "LAN", "LPE", "LXP", "LAP", "LNE", "TAM" -> "LA"
        else -> id
    }
}

internal fun carrierPalette(code: String?, name: String?): CarrierPalette? {
    val id = boardingBrand(code, name)
    if (id == "4O" || id == "MNE") {
        if (name?.contains("Interjet", true) == true) return null
        if (id != "MNE" && name?.contains("Air Montenegro", true) != true) return null
        return CarrierPalette(0xFF25265E, 0xFFFFFFFF)
    }
    return when (id) {
        "W6" -> wizz
        "FR" -> ryanair
        "TK", "THY" -> CarrierPalette(0xFFC70A0C, 0xFFFFFFFF, carrierMark("turkishairlines"))
        "LH", "DLH" -> CarrierPalette(0xFF05164D, 0xFFFFAD00, carrierMark("lufthansa"))
        "U2" -> CarrierPalette(0xFFFF6600, 0xFFFFFFFF, carrierMark("easyjet"))
        "QR", "QTR" -> CarrierPalette(0xFF5C0D34, 0xFFD5D5D5, carrierMark("qatarairways"))
        "SU", "AFL" -> CarrierPalette(0xFF02458D, 0xFFFF8200, carrierMark("aeroflot"))
        "EK", "UAE" -> CarrierPalette(0xFFD71921, 0xFFFFFFFF, carrierMark("emirates"))
        "JU", "ASL" -> CarrierPalette(0xFF002E5D, 0xFFE3001F)
        "BA", "BAW" -> CarrierPalette(0xFF153D75, 0xFFEB2226)
        "S7", "SBI" -> CarrierPalette(0xFF99CA3C, 0xFF242B1E)
        else -> null
    }
}

internal fun TrackedFlight.brandStyle(accents: Map<String, AirlineBrandAccent>): FlightBrandStyle? {
    val clean = flightNumber.trim().uppercase()
    val rawCode = clean.takeWhile(Char::isLetter).takeIf { it.length == 3 } ?: clean.take(2)
    if (rawCode.isBlank()) return null
    val brandCode = boardingBrand(rawCode, airlineName)
    val colors = carrierPalette(brandCode, airlineName)
    val ambiguous = rawCode in setOf("4O", "MNE")
    val primary = colors?.primary ?: AviationRegistry.airlineBrandColor(brandCode, accents)?.takeUnless { ambiguous }
        ?: return null
    val bg = Color(primary)
    val fg = if (bg.luminance() > 0.179f) Color(0xFF0C1B2C) else Color.White
    val accent = colors?.let { Color(it.accent) }?.takeUnless { it == bg }
    return FlightBrandStyle(brandCode, colors?.mark, bg, fg, accent)
}
