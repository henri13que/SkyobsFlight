package com.skyguard.flight

import java.time.LocalDate
import java.time.format.DateTimeFormatter

internal fun documentSummary(text: String, date: String?): String {
    val fields = Mrz.parse(text) ?: return "Не удалось проверить MRZ. Выберите чёткое фото всех строк со знаками <."
    val expiry = LocalDate.parse(fields[4], DateTimeFormatter.ofPattern("dd.MM.uuuu", java.util.Locale.ROOT))
    val flight = date?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val note = when {
        flight == null -> "Дата рейса неизвестна"
        expiry < flight -> "Срок истекает до рейса"
        expiry == flight -> "Срок истекает в день рейса"
        else -> "На дату рейса останется ${flight.until(expiry, java.time.temporal.ChronoUnit.DAYS)} дн."
    }
    return "${fields[1]} ${fields[0]}\nДействителен до ${fields[4]} · $note"
}

internal fun verifiedFields(text: String): List<String?>? = runCatching { Mrz.parse(text)?.toList() }.getOrNull()
