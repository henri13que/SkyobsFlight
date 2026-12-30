package com.skyguard.flight

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.util.Locale

/** Следит, чтобы русский текст не попадал на экран английской версии в обход tr() и strings.xml. */
class UiTextTest {
    private val before = Locale.getDefault()
    @After fun restore() = Locale.setDefault(before)

    private val cyrillic = Regex("[а-яА-ЯёЁ]")
    private val sources = File("src/main/java/com/skyguard/flight")

    /** Файлы, где русские строки: ключи, разбор документов и поиск, справочники или готовая пара ru/en. */
    private val reviewed = setOf(
        "ApiKeysBackup.kt", "AviationRegistry.kt", "BoardingPassModels.kt", "ClientLinks.kt", "FavtNotices.kt",
        "FlightDashboardViewModel.kt", "FlightMergePolicy.kt", "FlightModels.kt", "FlightPolling.kt",
        "FlightPresentation.kt", "JournalAircraft.kt", "JournalAnalytics.kt", "JournalEnrichment.kt",
        "OpenMeteoWeather.kt", "OpenSkyProxy.kt", "PassEnrichment.kt", "SearchText.kt", "SkyGuardRepository.kt",
        "TimeZoneLabels.kt", "Tr.kt", "TripEvents.kt", "TripImport.kt", "VisaRules.kt", "YandexScheduleProvider.kt",
        "ui/DocsProfileSection.kt", "ui/FlightRoutePreview.kt", "ui/FlightsTab.kt", "ui/ScheduleTab.kt",
    )

    private fun rawRussian(file: File): List<String> {
        val literal = "\"(?:\\\\.|[^\"\\\\\\n])*\""
        val code = Regex("$literal|//[^\\n]*|/\\*[\\s\\S]*?\\*/").replace(file.readText()) {
            if (it.value.startsWith("/")) "" else it.value
        }
        val paired = Regex("\\btr\\(\\s*$literal,\\s*$literal,?\\s*\\)").replace(code, "")
        return paired.lines().map(String::trim).filter { cyrillic.containsMatchIn(it) }
    }

    @Test fun `new code has no Russian text outside tr`() {
        val found = sources.walk().filter { it.extension == "kt" }.associate { it.relativeTo(sources).invariantSeparatorsPath to rawRussian(it) }
            .filter { it.key !in reviewed && it.value.isNotEmpty() }
        assertTrue(found.toString(), found.isEmpty())
    }

    /** В проверенных файлах подпись на экране тоже должна идти через tr() или ресурсы. */
    @Test fun `Text never takes a Russian literal`() {
        val direct = Regex("\\bText\\(\\s*\"[^\"\\n]*[а-яА-ЯёЁ]")
        val found = sources.walk().filter { it.extension == "kt" }
            .flatMap { file -> direct.findAll(file.readText()).map { file.name + ": " + it.value } }.toList()
        assertTrue(found.toString(), found.isEmpty())
    }

    @Test fun `screens take colours from the theme`() {
        val allowed = setOf("CarrierPalette.kt", "ui/WeatherTemperature.kt", "ui/TravelWalletSection.kt",
            "ui/WalletBarcodeComponents.kt", "SkyGuardFlightWidget.kt", "ui/AirportsTab.kt", "ui/FlightMap.kt")
        val found = sources.walk().filter { it.extension == "kt" }.map { it.relativeTo(sources).invariantSeparatorsPath to it.readText() }
            .filter { (path, text) -> !path.startsWith("ui/theme/") && path !in allowed && Regex("\\bColor\\(0x").containsMatchIn(text) }
            .map { it.first }.toList()
        assertTrue(found.toString(), found.isEmpty())
    }

    @Test fun `every string has an English version without Cyrillic`() {
        val name = Regex("<(?:string|plurals)[^>]*name=\"([^\"]+)\"")
        fun names(dir: String) = File("src/main/res/$dir").listFiles().orEmpty().filter { it.extension == "xml" }
            .flatMap { file -> name.findAll(file.readText()).map { it.groupValues[1] } }.toSet()
        val base = names("values")
        for (dir in listOf("values-en", "values-hr", "values-bs", "values-bs-rME", "values-sr-rME", "values-b+sr+Latn", "values-sr", "values-de", "values-es")) {
            assertEquals("Missing strings in $dir", emptySet<String>(), base - names(dir))
        }
        val russian = File("src/main/res/values-en").listFiles().orEmpty().flatMap { it.readLines() }
            .filter { cyrillic.containsMatchIn(it.substringBefore("<!--")) && "language_russian" !in it && "language_serbian" !in it && "language_montenegrin_cyrillic" !in it }
        assertTrue(russian.toString(), russian.isEmpty())
    }

    @Test fun `texts built in code follow the app language`() {
        val storm = AirportMonitorState(iata = "SVO", icao = "UUEE", cityName = "Moscow", phenomena = "TSRA", windMs = 20, gustMs = 25,
            visibilityMeters = 900, cloudCeilingMeters = 90, temperatureC = 5, phenomenaRu = null)
        fun samples() = listOf(formatSevereWeatherNoticeRu(storm), formatDelay(75), formatAircraftAge(5, 2020), profileTime(125),
            AirspaceStatus.CLOSED.title, WeatherSeverity.SEVERE.title, atlasRegions.values.joinToString(), calendarMonths.joinToString(),
            sourceName("Яндекс.Расписания (табло)"), sourceName(SOURCE_ADSB_LOL_APPROX),
            VisaBenefits.forCode("US")!!.points.joinToString(), RU_CONSERVATIVE_CAUTION)
        Locale.setDefault(Locale.UK)
        samples().forEach { assertFalse(it, cyrillic.containsMatchIn(it)) }
        for (tag in listOf("hr", "bs", "bs-ME", "cnr-Latn", "cnr", "sr-Latn", "de", "es")) {
            Locale.setDefault(Locale.forLanguageTag(tag))
            assertTrue("Expected non-Russian activeUiLang for $tag", activeUiLang() != "ru")
            samples().forEach { assertFalse("$tag: $it", cyrillic.containsMatchIn(it)) }
        }
        for (tag in listOf("sr-Cyrl", "sr-ME", "cnr-Cyrl")) {
            Locale.setDefault(Locale.forLanguageTag(tag))
            assertTrue(tr("Отмена", "Cancel").any { it in '\u0400'..'\u04FF' })
        }
        for (locale in listOf("ru-RU", "fr-FR")) {
            Locale.setDefault(Locale.forLanguageTag(locale))
            samples().forEach { assertTrue(it, cyrillic.containsMatchIn(it)) }
        }
    }

    @Test fun `visa check has no Russian in English`() {
        Locale.setDefault(Locale.US)
        val catalog = VisaRules.parseJson(File("src/main/assets/visa-rules.json").readText())
        val profile = DocsProfile(enabled = true, citizenships = setOf("RU"), expiryMonth = "2027-03")
        for (rule in catalog.rules.keys) {
            val country = rule.substringAfter("->")
            VisaRules.evaluateDestination(profile, country, "2026-12-30", catalog, LocalDate.of(2026, 12, 24))?.let {
                val shown = listOf(it.badge, it.detail, it.caution).joinToString(" ")
                assertFalse(shown, cyrillic.containsMatchIn(shown))
            }
        }
        for (hub in catalog.transitHubs.keys) {
            val country = AviationRegistry.findAirport(hub)?.country ?: "DE"
            VisaRules.evaluateTransit(profile, "RS", hub, country, hub, country, "US", catalog)?.let {
                val shown = it.badge + it.detail
                assertFalse(shown, cyrillic.containsMatchIn(shown))
            }
        }
    }
}
