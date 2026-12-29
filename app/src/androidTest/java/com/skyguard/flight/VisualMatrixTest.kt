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

// Opt-in diagnostic for an isolated API 33+ AVD with synthetic data only.
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class VisualMatrixTest {
    @get:Rule val screen = createEmptyComposeRule()

    @Test fun capture() {
        val args = InstrumentationRegistry.getArguments()
        if (args.getString("visualMatrix") != "true") return
        check(android.os.Build.MODEL.contains("sdk", true))
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = inst.targetContext
        val automation = inst.uiAutomation
        automation.grantRuntimePermission(app.packageName, Manifest.permission.POST_NOTIFICATIONS)
        val locales = app.getSystemService(LocaleManager::class.java)
        val dest = File(app.getExternalFilesDir(null), "matrix").apply { mkdirs() }
        val day = LocalDate.now().plusDays(3).toString()
        val repo = SkyGuardRepository(app)
        runBlocking { repo.loadCachedAirportRegistry() }
        val flight = requireNotNull(manualFlight("SU1234", day, "SVO", "LED", "10:00", day, "11:30"))
        runBlocking { repo.addFlight(flight) }
        val tags = listOf("sr-Latn","ru","de","es","en","bs","hr","sr","bs-ME","sr-ME")
        for (scale in listOf(1.5f, 1f)) {
            ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(
                "settings put system font_scale $scale")).use { it.readBytes() }
            SystemClock.sleep(900)
            for (theme in listOf(AppTheme.LIGHT, AppTheme.DARK)) {
                AppTheme.select(app, theme)
                for (tag in tags) {
                    locales.applicationLocales = LocaleList.forLanguageTags(tag)
                    for (shape in listOf("clean","soft")) {
                        app.getSharedPreferences("skyobs_appearance", Context.MODE_PRIVATE)
                            .edit().putBoolean("soft_forms", shape == "soft").commit()
                        val lang = when(tag) { "bs-ME" -> "cnr-Latn"; "sr-ME" -> "cnr-Cyrl"; else -> tag }
                        val prefix = "$lang-${theme.name.lowercase()}-$shape-${(scale*100).toInt()}"
                        Log.i("VisualMatrix", prefix)
                        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                            lateinit var vm: FlightDashboardViewModel
                            scenario.onActivity {
                                vm = ViewModelProvider(it)[FlightDashboardViewModel::class.java]
                                val cfg = it.resources.configuration
                                check(cfg.fontScale == scale && cfg.locales[0].toLanguageTag() == tag &&
                                    AppTheme.isDark(it) == (theme == AppTheme.DARK)) { cfg.toString() }
                            }
                            fun shot(name: String) {
                                screen.waitForIdle()
                                SystemClock.sleep(140)
                                val bitmap = requireNotNull(automation.takeScreenshot())
                                File(dest, "$prefix-$name.jpg").outputStream().use {
                                    check(bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, it))
                                }
                                bitmap.recycle()
                            }
                            screen.waitUntil(10000) { vm.uiState.value.flights.isNotEmpty() }
                            for (tab in AppTab.entries) {
                                scenario.onActivity { vm.selectTab(tab) }
                                shot(tab.name.lowercase())
                            }
                            scenario.onActivity { vm.selectTab(AppTab.FLIGHTS); vm.selectFlight(flight.id) }
                            shot("detail")
                            scenario.onActivity { vm.selectFlight(null); vm.openSettings(true) }
                            shot("settings")
                            scenario.onActivity { vm.openSettings(false); vm.openAirportByIata("SVO") }
                            shot("airport")
                        }
                    }
                }
            }
        }
    }
}
