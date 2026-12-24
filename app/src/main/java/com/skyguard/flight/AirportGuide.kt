package com.skyguard.flight

enum class AirportLinkKind { WEBSITE, TRANSPORT, TERMINAL_MAP }
data class AirportGuideLink(val kind: AirportLinkKind, val url: String)
data class AirportGuide(val checkedOn: String, val links: List<AirportGuideLink>)
data class AirportPersonal(val note: String = "", val savedLinks: Set<AirportLinkKind> = emptySet())

internal fun knownField(value: String?): String? =
    value?.trim()?.takeUnless { it.isEmpty() || it.lowercase() in setOf("null", "n/a", "none", "-", "—") }

/** OAG и Яндекс присылают «0», когда терминал неизвестен: например, для Мадрида, где есть только 1, 2, 3, 4 и 4S. */
internal fun knownTerminal(value: String?): String? = knownField(value)?.takeUnless { it == "0" }

internal fun airportTerminal(iata: String?, value: String?): String? =
    if (iata == "TGD" || iata == "LYPG") null else knownTerminal(value)

internal fun officialAirportBoardUrl(iata: String, departure: Boolean): String? = when (iata) {
    "TGD" -> "https://montenegroairports.com/en/podgorica-airport/"
    "TIV" -> "https://montenegroairports.com/en/tivat-airport/"
    "LED" -> if (departure) "https://pulkovoairport.ru/passengers/departure/?when=0"
        else "https://pulkovoairport.ru/passengers/arrival/?when=0"
    "LGW" -> if (departure) "https://www.gatwickairport.com/flights?destination=D"
        else "https://www.gatwickairport.com/flights?destination=A"
    "LHR" -> if (departure) "https://www.heathrow.com/departures"
        else "https://www.heathrow.com/arrivals"
    "IST" -> if (departure) "https://www.istairport.com/en/flights/flight-info/departure-flights"
        else "https://www.istairport.com/en/flights/flight-info/arriving-flights"
    "SAW" -> "https://www.sabihagokcen.aero/passengers-and-visitors/passenger-guide/flight-info"
    else -> null
}

/** Published airport and transport operator pages, matched by exact IATA code. */
internal object AirportGuides {
    private const val CHECKED_ON = "2026-12-13"

    private fun guide(website: String, transport: String? = null, terminals: String? = null): AirportGuide =
        AirportGuide(CHECKED_ON, listOfNotNull(
            AirportGuideLink(AirportLinkKind.WEBSITE, website),
            transport?.let { AirportGuideLink(AirportLinkKind.TRANSPORT, it) },
            terminals?.let { AirportGuideLink(AirportLinkKind.TERMINAL_MAP, it) },
        ))

    private val byIata = mapOf(
        "TGD" to guide(
            "https://montenegroairports.com/en/podgorica-airport/",
            "https://montenegroairports.com/en/podgorica-airport/parking-and-transportation",
        ),
        "TIV" to guide("https://montenegroairports.com/en/tivat-airport/"),
        "LED" to guide(
            "https://pulkovoairport.ru/passengers/",
            "https://pulkovoairport.ru/transport/car/?category=40&terminal=1",
        ),
        "LGW" to guide("https://www.gatwickairport.com/flights"),
        "LHR" to guide(
            "https://www.heathrow.com/at-the-airport",
            "https://www.heathrow.com/transport-and-directions/by-rail-or-train/london-underground",
            "https://www.heathrow.com/at-the-airport/airport-maps",
        ),
        "IST" to guide("https://www.istairport.com/en/flights/flight-info/departure-flights"),
        "SAW" to guide("https://www.sabihagokcen.aero/passengers-and-visitors/passenger-guide/flight-info"),
        "JFK" to guide(
            "https://www.jfkairport.com/",
            "https://www.jfkairport.com/transportation/public-transport",
            "https://www.jfkairport.com/explore-jfk/airport-map",
        ),
        "HND" to guide(
            "https://tokyo-haneda.com/en/",
            "https://tokyo-haneda.com/en/access/index.html",
            "https://tokyo-haneda.com/en/floor/index.html",
        ),
    )

    fun find(iata: String): AirportGuide? = byIata[iata.trim().uppercase()]
}
