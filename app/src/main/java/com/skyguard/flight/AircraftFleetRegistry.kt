package com.skyguard.flight

import java.time.Year

/**
 * Подробные метаданные конкретного воздушного судна: тип, заводской номер (MSN),
 * год первого полёта, дата поставки и автоматический расчёт возраста борта.
 */
data class AircraftDetails(
    val reg: String,
    val model: String,
    val manufacturer: String? = null,
    val msn: String? = null,
    val firstFlightYear: Int? = null,
    val deliveryDate: String? = null,
    val firstFlightDate: String? = null,
    val sourceUrl: String? = null,
) {
    val ageYears: Int?
        get() = firstFlightYear?.let { Year.now().value - it }

    val ageLabel: String?
        get() {
            val years = ageYears ?: return null
            return ageFromFirstFlight(firstFlightDate) ?: formatAircraftAge(years, firstFlightYear)
        }
}

fun formatAircraftAge(years: Int, firstFlightYear: Int? = null): String {
    val clamped = years.coerceAtLeast(0)
    val yearText = when {
        clamped <= 0 -> tr("Новый борт (< 1 года)", "New aircraft (under 1 year)")
        clamped % 100 in 11..14 -> tr("%1\$s лет", "%1\$s years").format(java.util.Locale.ROOT, clamped)
        clamped == 1 || (clamped % 10 == 1 && activeUiLang() !in setOf("en", "de", "es")) -> tr("%1\$s год", "%1\$s year").format(java.util.Locale.ROOT, clamped)
        clamped % 10 in 2..4 -> tr("%1\$s года", "%1\$s years").format(java.util.Locale.ROOT, clamped)
        else -> tr("%1\$s лет", "%1\$s years").format(java.util.Locale.ROOT, clamped)
    }
    return if (firstFlightYear != null) tr("%1\$s (выпущен в %2\$s г.)", "%1\$s (built in %2\$s)").format(java.util.Locale.ROOT, yearText, firstFlightYear) else yearText
}

internal fun ageFromFirstFlight(raw: String?, today: java.time.LocalDate = java.time.LocalDate.now()): String? {
    val date = raw?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() } ?: return null
    if (date.year < 1950 || date.isAfter(today)) return null
    return formatAircraftAge(java.time.Period.between(date, today).years) +
        tr(" (первый полёт в %1\$s г.)", " (first flight in %1\$s)").format(java.util.Locale.ROOT, date.year)
}

fun ageFromYear(year: Int?): String? {
    val currentYear = Year.now().value
    if (year == null || year !in 1950..currentYear) return null
    return formatAircraftAge(currentYear - year, year)
}

object AircraftFleetRegistry {

    private val FLEET = if (Edition.play) emptyList() else listOf(
        AircraftDetails("TC-JJZ", "Boeing 777-3F2ER", msn = "44122", firstFlightYear = 2015,
            firstFlightDate = "2015-03-23", sourceUrl = "https://www.airfleets.fr/ficheapp/plane-b777-44122.htm"),
        AircraftDetails("RA-89015", "Sukhoi Superjet 100-95B", msn = "95029", firstFlightYear = 2013,
            firstFlightDate = "2013-07-02", sourceUrl = "https://www.airfleets.fr/ficheapp/plane-ssj-95029.htm"),
        AircraftDetails("RA-73700", "Airbus A330-343X", msn = "1264", firstFlightYear = 2011,
            firstFlightDate = "2011-09-28", sourceUrl = "https://www.airfleets.fr/ficheapp/plane-a330-1264.htm"),
        AircraftDetails("RA-73241", "Boeing 737-8LJ", msn = "41226", firstFlightYear = 2018,
            firstFlightDate = "2018-06-05", sourceUrl = "https://www.airfleets.fr/ficheapp/plane-b737ng-41226.htm"),
        AircraftDetails("TC-LNC", "Airbus A330-303", msn = "1696", firstFlightYear = 2016,
            firstFlightDate = "2016-01-22", sourceUrl = "https://www.airfleets.fr/ficheapp/plane-a330-1696.htm"),
    )

    private val legacyRegistrations = setOf(
        "RA89015", "RA89001", "RA89014", "RA89028", "RA89041", "RA89059",
        "RA89098", "RA89112", "RA89174", "RA89190", "RA73700", "RA73701",
        "RA73702", "RA73240", "RA73241", "RA73242", "RA73801", "RA73802",
        "RA73080", "RA73081", "VPBKG", "VQBTA", "RA73130", "RA73131",
        "RA73000", "RA73100", "RA73101", "RA73400", "RA73401", "RA73660",
        "TCLNB", "TCLNC", "A6EEO", "A6EPD", "A6FDB",
    )

    internal fun withoutUnverifiedAge(flight: TrackedFlight): TrackedFlight {
        val key = flight.aircraftReg?.let(::normalizeReg) ?: return flight
        if (key !in legacyRegistrations || !flight.aircraftAgeSource.isNullOrBlank()) return flight
        return flight.copy(
            aircraftAgeText = null,
            aircraftReferenceYear = null,
            aircraftFirstFlightDate = null,
            aircraftMsn = null,
            aircraftMetadataUpdatedAt = null,
        )
    }

    private val byNormalizedReg = FLEET.associateBy { normalizeReg(it.reg) }

    fun find(reg: String?): AircraftDetails? {
        if (reg.isNullOrBlank()) return null
        return byNormalizedReg[normalizeReg(reg)]
    }

    private fun normalizeReg(raw: String): String = raw.uppercase().replace(Regex("[^A-Z0-9]"), "")
}
