package com.skyguard.flight

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DynamicLocaleTest {
    @Test fun valuesAreInsertedAfterChoosingTheLanguage() {
        val previous = appLanguageLocale
        try {
            val hours = mapOf(
                "ru" to "1 ч 15 мин", "en" to "1 h 15 min", "de" to "1 Std. 15 Min.",
                "es" to "1 h 15 min", "hr" to "1 h 15 min", "bs" to "1 h 15 min",
                "sr-Latn" to "1 h 15 min", "bs-ME" to "1 h 15 min",
                "sr" to "1 ч 15 мин", "sr-ME" to "1 ч 15 мин",
            )
            for ((tag, expected) in hours) {
                appLanguageLocale = Locale.forLanguageTag(tag)
                assertEquals(tag, expected, formatDelay(75))
                val age = formatAircraftAge(21, 2005)
                assertFalse(tag, age.contains('$'))
                if (tag != "en") assertFalse(tag, age.contains("built in"))
                if (tag == "de") assertEquals("21 Jahre", formatAircraftAge(21))
                if (tag == "es") assertEquals("21 años", formatAircraftAge(21))
                if (tag == "ru") assertEquals("21 год", formatAircraftAge(21))
            }
        } finally {
            appLanguageLocale = previous
        }
    }

    @Test fun baggageAndBoardingPassLabelsUseEveryAppLocale() {
        val allowances = listOf("NIL", "", "1PC", "2PC", "2X23KG", "50LB")
        val expected = mapOf(
            "ru" to listOf("Без багажа", "Не указан в талоне", "1 место", "2 места", "2 × 23 кг (46 кг)", "50 фунтов (≈ 23 кг)", "Пассажир: Ребёнок без сопровождения", "Переоформлен на другой рейс", "Требуется проверка на стойке", "Киоск саморегистрации", "Маршрутная квитанция"),
            "en" to listOf("No checked bag", "Not listed on pass", "1 piece", "2 pieces", "2 × 23 kg (46 kg)", "50 lb (≈ 23 kg)", "Passenger: Unaccompanied minor", "Rebooked on another flight", "Check required at counter", "Self-service kiosk", "Itinerary receipt"),
            "hr" to listOf("Nema predane prtljage", "Nije navedeno na propusnici", "1 kom.", "2 kom.", "2 × 23 kg (46 kg)", "50 lb (≈ 23 kg)", "Putnik: Maloljetnik bez pratnje", "Prebačeno na drugi let", "Potrebna provjera na šalteru", "Samoposlužni kiosk", "Potvrda itinerera"),
            "bs" to listOf("Nema predatog prtljaga", "Nije navedeno na karti", "1 kom.", "2 kom.", "2 × 23 kg (46 kg)", "50 lb (≈ 23 kg)", "Putnik: Maloljetnik bez pratnje", "Prebačeno na drugi let", "Potrebna provjera na šalteru", "Samouslužni kiosk", "Potvrda itinerera"),
            "bs-ME" to listOf("Nema predatog prtljaga", "Nije navedeno na karti", "1 kom.", "2 kom.", "2 × 23 kg (46 kg)", "50 lb (≈ 23 kg)", "Putnik: Maloljetnik bez pratnje", "Prebačeno na drugi let", "Potrebna provjera na šalteru", "Samouslužni kiosk", "Potvrda itinerera"),
            "sr-ME" to listOf("Нема предатог пртљага", "Није наведено на карти", "1 ком.", "2 ком.", "2 × 23 кг (46 кг)", "50 фунт. (≈ 23 кг)", "Путник: Малољетник без пратње", "Пребачено на други лет", "Потребна провјера на шалтеру", "Самоуслужни киоск", "Потврда итинерера"),
            "sr-Latn" to listOf("Nema predatog prtljaga", "Nije navedeno na karti", "1 kom.", "2 kom.", "2 × 23 kg (46 kg)", "50 lb (≈ 23 kg)", "Putnik: Maloletnik bez pratnje", "Prebačeno na drugi let", "Potrebna provera na šalteru", "Samouslužni kiosk", "Potvrda itinerera"),
            "sr" to listOf("Нема предатог пртљага", "Није наведено на карти", "1 ком.", "2 ком.", "2 × 23 кг (46 кг)", "50 фунт. (≈ 23 кг)", "Путник: Малолетник без пратње", "Пребачено на други лет", "Потребна провера на шалтеру", "Самоуслужни киоск", "Потврда итинерера"),
            "de" to listOf("Kein Aufgabegepäck", "Nicht auf der Bordkarte", "1 Gepäckstück", "2 Gepäckstücke", "2 × 23 kg (46 kg)", "50 lb (≈ 23 kg)", "Passagier: Alleinreisendes Kind", "Auf anderen Flug umgebucht", "Prüfung am Schalter erforderlich", "Check-in-Automat", "Reiseplanbeleg"),
            "es" to listOf("Sin equipaje facturado", "No figura en la tarjeta", "1 pieza", "2 piezas", "2 × 23 kg (46 kg)", "50 lb (≈ 23 kg)", "Pasajero: Menor no acompañado", "Reubicado en otro vuelo", "Revisión en mostrador requerida", "Quiosco de autoservicio", "Recibo de itinerario"),
        )
        for ((tag, labels) in expected) {
            val locale = Locale.forLanguageTag(tag)
            val lang = activeUiLang(locale)
            val decoded = listOf(
                BcbpCodes.passengerDescription("7", lang),
                BcbpCodes.passengerStatus("7", lang),
                BcbpCodes.docCheckStatus("1", lang),
                BcbpCodes.source("K", lang),
                BcbpCodes.docType("I", lang),
            )
            assertEquals(tag, labels, allowances.map { localizedBaggageAllowance(it, locale) } + decoded)
            assertEquals(tag, "Airline-specific", localizedBaggageAllowance("  Airline-specific  ", locale))
            assertEquals(tag, "ZZ", BcbpCodes.passengerDescription("ZZ", lang))
        }
    }
}
