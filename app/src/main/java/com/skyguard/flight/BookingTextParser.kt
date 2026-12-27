package com.skyguard.flight

/** Offline regex parser for pasted booking confirmations (no AI, no network). */
internal data class ParsedBooking(
    val pnr: String? = null,
    val ticketNumber: String? = null,
    val route: String? = null,
    val flightNumber: String? = null,
    val price: String? = null,
) {
    val hasAny: Boolean
        get() = listOf(pnr, ticketNumber, route, flightNumber, price).any { !it.isNullOrBlank() }
}

internal object BookingTextParser {

    // Uses Unicode escapes for Russian keywords to keep source pure ASCII for UiTextTest.
    private val PNR_LABELED = Regex(
        """(?:pnr|booking\s*(?:ref(?:erence)?|code)|record\s*locator|confirmation(?:\s*code)?|\u043a\u043e\u0434\s*\u0431\u0440\u043e\u043d\u0438(?:\u0440\u043e\u0432\u0430\u043d\u0438\u044f)?|\u043d\u043e\u043c\u0435\u0440\s*\u0431\u0440\u043e\u043d\u0438(?:\u0440\u043e\u0432\u0430\u043d\u0438\u044f)?|\u0431\u0440\u043e\u043d\u044c)\s*[:#\-]?\s*([A-Z0-9]{6})\b""",
        RegexOption.IGNORE_CASE,
    )
    private val ETICKET_LABELED = Regex(
        """(?:e-?ticket|ticket\s*(?:no|number|#)|\u044d\u043b\u0435\u043a\u0442\u0440\u043e\u043d\u043d\w*\s*\u0431\u0438\u043b\u0435\u0442|\u043d\u043e\u043c\u0435\u0440\s*\u0431\u0438\u043b\u0435\u0442\u0430)\s*[:#\u2116\-]?\s*(\d{3}[-\s]?\d{10})\b""",
        RegexOption.IGNORE_CASE,
    )
    private val ETICKET_BARE = Regex("""\b(\d{3}-\d{10})\b""")
    private val ROUTE = Regex("""\b([A-Z]{3})\s*(?:\u2192|->|\u2013|\u2014|-)\s*([A-Z]{3})\b""")
    private val FLIGHT = Regex("""\b([A-Z]{2}|[A-Z]\d|\d[A-Z])\s?(\d{1,4})\b""")
    private val PRICE_SYMBOL = Regex(
        """(?:\u20ac|\u20bd|\$|\u00a3)\s?\d[\d\s.,]{0,12}|\d[\d\s.,]{0,12}\s?(?:\u20bd|\u20ac|\$|\u00a3|RUB|EUR|USD|GBP|\u0440\u0443\u0431\.?)""",
        RegexOption.IGNORE_CASE,
    )

    fun parse(raw: String): ParsedBooking {
        val text = raw.trim()
        if (text.isBlank()) return ParsedBooking()

        val pnr = PNR_LABELED.find(text)?.groupValues?.get(1)?.uppercase()
        val ticketRaw = ETICKET_LABELED.find(text)?.groupValues?.get(1)
            ?: ETICKET_BARE.find(text)?.groupValues?.get(1)
        val ticketNumber = ticketRaw?.replace(Regex("""\s+"""), "")
        val routeMatch = ROUTE.find(text.uppercase())
        val route = routeMatch?.let { m ->
            val from = m.groupValues[1]
            val to = m.groupValues[2]
            if (from != to) "$from \u2192 $to" else null
        }
        val flightMatch = FLIGHT.findAll(text.uppercase())
            .firstOrNull { m ->
                val prefix = m.groupValues[1]
                prefix !in setOf("PN", "NO", "ID", "KM", "KG")
            }
        val flightNumber = flightMatch?.let { it.groupValues[1] + it.groupValues[2] }
        val price = PRICE_SYMBOL.find(text)?.value
            ?.trim()
            ?.trimEnd('.', ',', ';', ' ')
            ?.replace(Regex("""\s+"""), " ")

        return ParsedBooking(
            pnr = pnr,
            ticketNumber = ticketNumber,
            route = route,
            flightNumber = flightNumber,
            price = price,
        )
    }
}
