package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Личная версия (debug) называется SkyObs Pro и имеет радужный значок. Остальные сборки остаются SkyObs. */
class ProBrandTest {
    private fun strings(dir: String) = File(dir).listFiles().orEmpty().filter { it.extension == "xml" }
        .flatMap { file -> Regex("<string name=\"([^\"]+)\"[^>]*>([^<]*)<").findAll(file.readText()).map { it.groupValues[1] to it.groupValues[2] } }
        .toMap()

    @Test fun `only the personal build is called Pro`() {
        listOf("values", "values-en").forEach { dir ->
            assertEquals("SkyObs Pro", strings("src/debug/res/$dir")["app_name"])
            assertEquals("SkyObs", strings("src/main/res/$dir")["app_name"])
        }
        val shared = File("src").walk().onEnter { it.name !in setOf("debug", "test", "androidTest") }
            .filter { it.extension == "xml" && "SkyObs Pro" in it.readText() }.map { it.path }.toList()
        assertTrue(shared.toString(), shared.isEmpty())
    }

    /** Папка logos общая с версией для Google Play: значок Pro оттуда попал бы и в неё. */
    @Test fun `the Pro icon never reaches the Google Play build`() {
        val leaked = listOf("logos", "play").flatMap { dir -> File("src/$dir/res").walk().toList() }
            .filter { it.name.startsWith("ic_launcher") || it.name == "ic_skyguard_symbol.xml" }
        assertTrue(leaked.toString(), leaked.isEmpty())
    }

    /** Новое название виджета или подсказка с именем приложения должны появиться и в личной версии. */
    @Test fun `widget names and share hints use the Pro name`() {
        listOf("values", "values-en").forEach { dir ->
            val pro = strings("src/debug/res/$dir")
            val named = strings("src/main/res/$dir").filter { (key, text) ->
                "SkyObs" in text && (key.endsWith("_widget_name") || key.startsWith("wallet_"))
            }
            assertFalse(named.isEmpty())
            named.forEach { (key, text) -> assertEquals(text.replace("SkyObs", "SkyObs Pro"), pro[key]) }
        }
    }

    @Test fun `the personal icon has its own background and keeps its colour`() {
        val symbol = "res/drawable/ic_skyguard_symbol.xml"
        val debugSymbol = File("src/debug/$symbol").readText()
        val mainSymbol = File("src/main/$symbol").readText()
        // A · Pro prismatic rainbow ring stays isolated in debug; C · Release Teget+Red stays in main.
        listOf("#FF6B81", "#34D399", "#B388FF").forEach { hex ->
            assertTrue("Pro icon missing rainbow accent $hex", hex in debugSymbol)
            assertFalse("Pro rainbow accent $hex leaked into main/Play", hex in mainSymbol)
        }
        assertTrue("#5A94E8" in mainSymbol && "#E32643" in mainSymbol)
        val debugBg = File("src/debug/res/drawable/ic_launcher_background.xml").readText()
        val mainBg = File("src/main/res/drawable/ic_launcher_background.xml").readText()
        assertTrue("#271F52" in debugBg)
        assertTrue("#194B96" in mainBg)
        assertFalse(debugBg == mainBg)
        listOf("ic_launcher", "ic_launcher_round").forEach {
            assertFalse("<monochrome" in File("src/debug/res/mipmap-anydpi/$it.xml").readText())
        }
    }

    @Test fun liveNotificationsUseDistinctAppAndStageIcons() {
        val source = File("src/main/java/com/skyguard/flight")
        val live = source.resolve("FlightLiveNotifications.kt").readText()
        val smallIcon = ".setSmallIcon(R.drawable.ic_stat_skyobs)"
        val largeIcon = ".setLargeIcon(Icon.createWithResource(context, stageIcon))"
        assertEquals(2, live.split(smallIcon).size - 1)
        assertEquals(2, live.split(largeIcon).size - 1)
        assertTrue(".setProgressTrackerIcon(dotIcon)" in live)
        assertTrue("R.drawable.ic_stat_boarding" in live)
        assertTrue(File("src/main/res/drawable/ic_stat_boarding.xml").isFile)
        assertFalse("R.drawable.ic_skyobs_mark" in live)
        assertTrue(smallIcon in source.resolve("Notifications.kt").readText())
        assertTrue(File("src/main/res/drawable/ic_stat_skyobs.xml").isFile)
        val mark = "res/drawable/ic_skyobs_mark.xml"
        assertFalse(File("src/main/$mark").readText() == File("src/debug/$mark").readText())
    }
}
