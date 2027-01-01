package com.skyguard.flight

import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

internal val BrandDarkInk = Color(0xFF0C1B2C)

internal enum class LiveryPatternKind {
    NONE,
    BA_UNION_JACK,
    AA_STRIPES,
    EY_FACETS,
    AF_TRICOLOR,
    WORDMARK_SPEEDLINES,
}

internal data class LiveryPatternPalette(
    val kind: LiveryPatternKind,
    val c1: Color,
    val c2: Color,
    val c3: Color,
)

internal fun liveryPatternFor(brandCode: String?, wordmark: Boolean, foreground: Color): LiveryPatternPalette =
    when (brandCode?.uppercase()) {
        "BA", "BAW" -> LiveryPatternPalette(LiveryPatternKind.BA_UNION_JACK, Color.White, Color(0xFFEF3340), Color(0xFF1D52B3))
        "AA", "AAL" -> LiveryPatternPalette(LiveryPatternKind.AA_STRIPES, Color(0xFF0078D2), Color(0xFFE2E8F0), Color(0xFFC8102E))
        "EY", "ETD" -> LiveryPatternPalette(LiveryPatternKind.EY_FACETS, Color.White, Color(0xFF7A4B06), Color(0xFF1F1608))
        "AF", "AFR" -> LiveryPatternPalette(LiveryPatternKind.AF_TRICOLOR, Color(0xFF1D52B3), Color.White, Color(0xFFED1B24))
        else -> if (wordmark) LiveryPatternPalette(LiveryPatternKind.WORDMARK_SPEEDLINES, foreground, foreground, foreground)
        else LiveryPatternPalette(LiveryPatternKind.NONE, foreground, foreground, foreground)
    }

internal data class CarrierPalette(
    val primary: Long,
    val accent: Long,
    @param:DrawableRes val mark: Int? = null,
    val gradient: List<Long> = emptyList(),
    val knockoutLogo: Boolean = false,
    val wordmark: Boolean = false,
) {
    fun headerBrush(): Brush? = gradient.takeIf { it.size >= 2 }?.let { stops ->
        Brush.linearGradient(stops.map(::Color))
    }
}

internal data class FlightBrandStyle(
    val brandCode: String?,
    @param:DrawableRes val mark: Int?,
    val background: Color,
    val foreground: Color,
    val accent: Color?,
    val gradient: List<Color> = emptyList(),
    val knockoutLogo: Boolean? = null,
) {
    fun headerBrush(): Brush? = gradient.takeIf { it.size >= 2 }?.let { Brush.linearGradient(it) }
}

internal fun isLightBrandSurface(primary: Color, gradient: List<Color> = emptyList()): Boolean {
    val effLum = if (gradient.size >= 3) {
        0.35f * gradient[0].luminance() + 0.45f * gradient[1].luminance() + 0.20f * gradient[2].luminance()
    } else if (gradient.size == 2) {
        0.5f * gradient[0].luminance() + 0.5f * gradient[1].luminance()
    } else {
        primary.luminance()
    }
    return effLum > 0.28f
}

private val wizz = CarrierPalette(
    primary = 0xFFC6007E,
    accent = 0xFF312782,
    mark = carrierMark("wizzair"),
    gradient = listOf(0xFFC6007E, 0xFF87117F, 0xFF312782),
    wordmark = true,
)
private val ryanair = CarrierPalette(
    primary = 0xFF073590,
    accent = 0xFFF1C933,
    mark = carrierMark("ryanair"),
    gradient = listOf(0xFF062A73, 0xFF0940AD, 0xFF0E51CC),
)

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

private fun liveryVectorMark(iata: String?): Int? = when (iata) {
    "W6" -> carrierMark("wizzair")
    "FR" -> carrierMark("ryanair")
    "TK", "THY" -> carrierMark("turkishairlines")
    "LH", "DLH" -> carrierMark("lufthansa")
    "U2" -> carrierMark("easyjet")
    "QR", "QTR" -> carrierMark("qatarairways")
    "SU", "AFL" -> carrierMark("aeroflot")
    "EK", "UAE" -> carrierMark("emirates")
    else -> null
}

private fun canonicalLiveryIata(id: String?): String? = when (id) {
    "THY" -> "TK"
    "DLH" -> "LH"
    "QTR" -> "QR"
    "AFL" -> "SU"
    "UAE" -> "EK"
    "ASL" -> "JU"
    "BAW" -> "BA"
    "SBI" -> "S7"
    else -> if (id != null && id.length == 3) AviationRegistry.findAirline(id)?.iata ?: id else id
}

internal fun carrierPalette(code: String?, name: String?): CarrierPalette? {
    val id = boardingBrand(code, name)
    if (id == "4O" || id == "MNE") {
        if (name?.contains("Interjet", true) == true) return null
        if (id != "MNE" && name?.contains("Air Montenegro", true) != true) return null
        return CarrierPalette(0xFF25265E, 0xFFFFFFFF, gradient = listOf(0xFF1C1D4A, 0xFF2A2C6E, 0xFF393C8A), knockoutLogo = true)
    }
    val iata = canonicalLiveryIata(id)
    val spec = iata?.let { AirlineLiveryRegistry.byCode[it] }
    if (spec != null) {
        return CarrierPalette(
            primary = spec.primary,
            accent = spec.accent,
            mark = liveryVectorMark(iata),
            gradient = spec.gradient,
            knockoutLogo = spec.knockoutLogo,
            wordmark = spec.wordmark,
        )
    }
    return when (id) {
        "W6" -> wizz
        "FR" -> ryanair
        "TK", "THY" -> CarrierPalette(0xFFC70A0C, 0xFFFFFFFF, carrierMark("turkishairlines"))
        "LH", "DLH" -> CarrierPalette(0xFF05164D, 0xFFFFAD00, carrierMark("lufthansa"), gradient = listOf(0xFF05164D, 0xFF0B236E, 0xFF13328A), knockoutLogo = true)
        "U2" -> CarrierPalette(0xFFFF6600, 0xFFFFFFFF, carrierMark("easyjet"), gradient = listOf(0xFFFF7700, 0xFFFF5E00, 0xFFDC4200))
        "QR", "QTR" -> CarrierPalette(0xFF5C0D34, 0xFFD5D5D5, carrierMark("qatarairways"), gradient = listOf(0xFF4A092A, 0xFF6B113E, 0xFF82194D), knockoutLogo = true)
        "SU", "AFL" -> CarrierPalette(0xFF02458D, 0xFFFF8200, carrierMark("aeroflot"), gradient = listOf(0xFF013570, 0xFF044E9E, 0xFF1562B5), knockoutLogo = true)
        "EK", "UAE" -> CarrierPalette(0xFFD71921, 0xFFFFFFFF, carrierMark("emirates"), knockoutLogo = true)
        "JU", "ASL" -> CarrierPalette(0xFF002E5D, 0xFFE3001F, gradient = listOf(0xFF00234A, 0xFF063A73, 0xFF144B8A), knockoutLogo = true)
        "BA", "BAW" -> CarrierPalette(0xFF153D75, 0xFFEB2226, gradient = listOf(0xFF0F2B57, 0xFF194787, 0xFF2359A3))
        "S7", "SBI" -> CarrierPalette(0xFF99CA3C, 0xFF242B1E, gradient = listOf(0xFFA8D941, 0xFF86BC32, 0xFF5C9829))
        else -> null
    }
}

internal fun TrackedFlight.brandStyle(accents: Map<String, AirlineBrandAccent>): FlightBrandStyle? {
    val clean = flightNumber.trim().uppercase()
    val rawCode = if (FlightIdentity.rossiyaLeg(clean) != null) "FV" else clean.takeWhile(Char::isLetter).takeIf { it.length == 3 } ?: clean.take(2)
    if (rawCode.isBlank()) return null
    val brandCode = boardingBrand(rawCode, airlineName)
    val colors = carrierPalette(brandCode, airlineName)
    val ambiguous = rawCode in setOf("4O", "MNE")
    val primary = colors?.primary ?: AviationRegistry.airlineBrandColor(brandCode, accents)?.takeUnless { ambiguous }
        ?: return null
    val bg = Color(primary)
    val gradient = colors?.gradient?.map(::Color).orEmpty()
    val fg = if (isLightBrandSurface(bg, gradient)) BrandDarkInk else Color.White
    val accent = colors?.let { Color(it.accent) }?.takeUnless { it == bg }
    return FlightBrandStyle(brandCode, colors?.mark, bg, fg, accent, gradient, colors?.knockoutLogo)
}
