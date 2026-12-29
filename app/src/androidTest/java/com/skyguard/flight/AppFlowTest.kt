package com.skyguard.flight

import android.Manifest
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.net.Uri
import android.os.LocaleList
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Главные пути по экранам: приложение открывается, а кнопки нажимает тест. Ключей и сети здесь нет.
 * Порядок по имени: первый сценарий добавляет рейс, пока справочник аэропортов ещё загружается.
 */
@OptIn(ExperimentalTestApi::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
@RunWith(AndroidJUnit4::class)
class AppFlowTest {
    @get:Rule val screen = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app: Context = instrumentation.targetContext.applicationContext
    private val locales = app.getSystemService(LocaleManager::class.java)
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before fun prepare() {
        // Без этого разрешения первый запуск закрывает экран системным вопросом.
        instrumentation.uiAutomation.grantRuntimePermission(app.packageName, Manifest.permission.POST_NOTIFICATIONS)
        shell("cmd connectivity airplane-mode enable")
        eraseAppData()
    }

    @After fun finish() {
        scenario?.close()
        AppTheme.select(app, AppTheme.SYSTEM)
        locales.applicationLocales = LocaleList.getEmptyLocaleList()
        eraseAppData()
        shell("cmd connectivity airplane-mode disable")
    }

    private fun shell(command: String) {
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes() }
    }

    private fun eraseAppData() {
        File(app.dataDir, "shared_prefs").list().orEmpty().filter { it.endsWith(".xml") }.forEach {
            app.getSharedPreferences(it.removeSuffix(".xml"), Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    private fun open() {
        scenario?.close()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitFor(tab(R.string.tab_flights))
        Log.i("AppFlowTest", "Screen opened, airports loaded: ${AviationRegistry.hasImportedAirports}")
    }

    /** Подписи берутся из открытого экрана, поэтому язык эмулятора не важен. */
    private fun text(id: Int): String {
        var value = ""
        requireNotNull(scenario).onActivity { value = it.getString(id) }
        return value
    }

    private fun tab(id: Int) = hasText(text(id)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)
    private fun button(id: Int) = hasText(text(id)) and hasClickAction()

    /** Если нужного не дождались, в отчёт попадают надписи, которые были на экране. */
    private fun waitFor(matcher: SemanticsMatcher) = try {
        screen.waitUntilAtLeastOneExists(matcher, 15_000)
    } catch (timeout: ComposeTimeoutException) {
        val shown = screen.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).fetchSemanticsNodes()
            .flatMap { it.config[SemanticsProperties.Text] }.joinToString(" | ") { it.text }
        throw AssertionError("No ${matcher.description}. On screen: $shown", timeout)
    }
    private fun press(matcher: SemanticsMatcher) {
        waitFor(matcher)
        screen.onNode(matcher).performClick()
    }

    /** Номер рейса на экране бывает с пробелом и без него. */
    private fun showsFlight(number: String) = SemanticsMatcher("shows $number") { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { number in it.text.replace(Regex("\\s"), "") }
    }

    private val day = LocalDate.now().plusDays(3).toString()

    /** Часовые пояса аэропортов берутся из справочника, поэтому сначала он загружается. */
    private fun trackedFlight(): TrackedFlight {
        val started = SystemClock.elapsedRealtime()
        runBlocking { SkyGuardRepository(app).loadCachedAirportRegistry() }
        Log.i("AppFlowTest", "Airports loaded in ${SystemClock.elapsedRealtime() - started} ms")
        return requireNotNull(manualFlight("SU1234", day, "SVO", "LED", "10:00", day, "11:30"))
    }

    @Test fun addedFlightStaysAfterRestart() {
        open()
        press(button(R.string.add_title))
        waitFor(button(R.string.add_manual))
        screen.onNode(button(R.string.add_manual)).performScrollTo().performClick()
        waitFor(hasText(text(R.string.flight_manual_hint)))
        val form = screen.onNode(hasScrollToNodeAction() and hasAnyAncestor(isDialog()))
        for ((label, value) in listOf(
            R.string.ui_flight_number to "SU1234",
            R.string.flight_manual_departure_airport to "SVO",
            R.string.flight_manual_arrival_airport to "LED",
            R.string.flight_manual_departure_date to text(R.string.text_day_tomorrow),
            R.string.flight_manual_departure_time to "10:00",
            R.string.flight_manual_arrival_date to text(R.string.text_day_tomorrow),
            R.string.flight_manual_arrival_time to "11:30",
        )) {
            if (label == R.string.flight_manual_departure_date || label == R.string.flight_manual_arrival_date) {
                val tag = if (label == R.string.flight_manual_departure_date) "departureDate" else "arrivalDate"
                form.performScrollToNode(hasTestTag(tag))
                screen.onNodeWithText(text(label)).assertIsDisplayed()
                val tomorrow = hasText(value) and hasAnyAncestor(hasTestTag(tag))
                screen.onNode(tomorrow).performScrollTo().performClick().assertIsSelected()
                continue
            }
            val field = hasText(text(label)) and hasSetTextAction()
            form.performScrollToNode(field)
            screen.onNode(field).performTextReplacement(value)
        }
        val save = button(R.string.ui_track) and hasAnyAncestor(isDialog())
        form.performScrollToNode(save)
        screen.onNode(save).performClick()
        waitFor(showsFlight("SU1234"))
        open()
        waitFor(showsFlight("SU1234"))
        val saved = SkyGuardRepository(app).getSavedFlights().single { it.flightNumber == "SU1234" }
        assertEquals(LocalDate.now().plusDays(1).toString(), saved.departure?.scheduledDate?.toString())
        assertEquals(saved.departure?.scheduledDate, saved.arrival?.scheduledDate)
    }

    @Test fun boardingPassFileIsSavedToWallet() {
        val file = File(app.cacheDir, "ui-test.pkpass")
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("pass.json"))
            zip.write("""{"description":"Flight pass","boardingPass":{"transitType":"PKTransitTypeAir"},
                "semantics":{"airlineCode":"BA","flightNumber":125,"departureAirportCode":"LGW","destinationAirportCode":"TGD",
                "originalDepartureDate":"${day}T10:15:00Z","departureLocationTimeZone":"Europe/London"},
                "barcodes":[{"format":"PKBarcodeFormatAztec","message":"UI test","messageEncoding":"iso-8859-1"}]}""".toByteArray())
        }
        open()
        requireNotNull(scenario).onActivity {
            ViewModelProvider(it)[FlightDashboardViewModel::class.java].importSharedBoardingPass(Uri.fromFile(file), true)
        }
        press(button(R.string.ui_save) and hasAnyAncestor(isDialog()))
        file.delete()
        open()
        press(tab(R.string.tab_wallet))
        // Талон показывает номер из четырёх цифр, как он печатается на посадочном.
        waitFor(showsFlight("BA0125"))
    }

    @Test fun backupRestoresFlightsAfterDataIsErased() {
        val first = SkyGuardRepository(app)
        runBlocking { first.addFlight(trackedFlight()) }
        val copy = first.exportBackupJson()
        eraseAppData()
        open()
        screen.onAllNodes(showsFlight("SU1234")).assertCountEquals(0)
        scenario?.close()
        assertTrue(runBlocking { SkyGuardRepository(app).importBackupJson(copy) })
        open()
        waitFor(showsFlight("SU1234"))
    }

    @Test fun everySectionOpensWithoutKeysAndNetwork() {
        runBlocking { SkyGuardRepository(app).addFlight(trackedFlight()) }
        open()
        for (id in listOf(R.string.tab_schedule, R.string.tab_wallet, R.string.tab_airports, R.string.tab_stats, R.string.tab_flights)) {
            press(tab(id))
            waitFor(tab(id) and isSelected())
        }
        waitFor(showsFlight("SU1234"))
    }

    @Test fun cyrillicTotalsOpen() {
        for (tag in listOf("sr", "sr-ME")) {
            locales.applicationLocales = LocaleList.forLanguageTags(tag)
            open()
            press(tab(R.string.tab_stats))
            waitFor(tab(R.string.tab_stats) and isSelected())
            requireNotNull(scenario).onActivity { activity ->
                assertEquals("sr", activity.uiLocale().language)
                assertEquals("Београд", cyrillicCity("Belgrad", "Белград"))
                check(tr("≈ %,d км", "≈ %,d km").format(uiTextLocale(), 12000L).contains("000"))
            }
            scenario?.close()
            scenario = null
        }
    }

    @Test fun visaTileExplainsUnavailableLanguage() {
        locales.applicationLocales = LocaleList.forLanguageTags("sr-Latn")
        open()
        val minimum = text(R.string.fl_mct_line)
        assertTrue(minimum.startsWith("Minimalno vreme presedanja"))
        assertEquals("Letovi", text(R.string.legs321))
        press(hasContentDescription(text(R.string.ui_settings)) and hasClickAction())
        val tile = hasText(text(R.string.visa_scope_title)) and isToggleable()
        waitFor(tile)
        screen.onNode(tile).performScrollTo().assertIsDisplayed().assertIsNotEnabled().assertIsOff()
            .assert(hasText(text(R.string.visa_scope_citizens), substring = true))
            .assert(hasText(text(R.string.visa_scope_languages), substring = true))
            .assert(hasText(text(R.string.visa_scope_notice)))
    }

    @Test fun languageAndThemeAreRemembered() {
        open()
        choose(R.string.theme_dark)
        choose(R.string.language_russian)
        screen.waitUntil(15_000) { !locales.applicationLocales.isEmpty }
        open()
        assertEquals("Рейсы", text(R.string.tab_flights))
        var night = 0
        requireNotNull(scenario).onActivity { night = it.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK }
        assertEquals(Configuration.UI_MODE_NIGHT_YES, night)
        assertEquals(AppTheme.DARK, AppTheme.current(app))
    }

    /** После смены темы или языка экран создаётся заново, поэтому настройки каждый раз открываются с начала. */
    private fun choose(option: Int) {
        open()
        press(hasContentDescription(text(R.string.ui_settings)) and hasClickAction())
        if (option == R.string.language_russian) {
            val languageMenu = button(R.string.language_system)
            waitFor(languageMenu)
            screen.onNode(languageMenu).performScrollTo().performClick()
        }
        waitFor(button(option))
        screen.onNode(button(option)).performScrollTo().performClick()
        screen.waitForIdle()
    }
}
