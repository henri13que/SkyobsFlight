package com.skyguard.flight

import java.time.LocalDate
import java.time.format.DateTimeFormatter

internal fun documentSummary(text: String, date: String?): String {
    val fields = Mrz.parse(text) ?: return tr("Не удалось проверить MRZ. Выберите чёткое фото всех строк со знаками <.", "Couldn't check the MRZ. Choose a sharp photo that shows every line with < characters.")
    val expiry = LocalDate.parse(fields[4], DateTimeFormatter.ofPattern("dd.MM.uuuu", java.util.Locale.ROOT))
    val flight = date?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val note = when {
        flight == null -> tr("Дата рейса неизвестна", "Flight date unknown")
        expiry < flight -> tr("Срок истекает до рейса", "Expires before the flight")
        expiry == flight -> tr("Срок истекает в день рейса", "Expires on the day of the flight")
        else -> tr("На дату рейса останется %1\$s дн.", "Days left on the flight date: %1\$s").format(java.util.Locale.ROOT, flight.until(expiry, java.time.temporal.ChronoUnit.DAYS))
    }
    return tr("%1\$s %2\$s\nДействителен до %3\$s · %4\$s", "%1\$s %2\$s\nValid until %3\$s · %4\$s").format(java.util.Locale.ROOT, fields[1], fields[0], fields[4], note)
}

internal fun verifiedFields(text: String): List<String?>? = runCatching { Mrz.parse(text)?.toList() }.getOrNull()
