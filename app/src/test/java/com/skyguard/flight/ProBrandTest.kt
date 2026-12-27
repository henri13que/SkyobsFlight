package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Личная версия (debug) называется SkyObs Pro и имеет красный значок. Остальные сборки остаются SkyObs. */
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

    /** Папка logos общая с версией для Google Play: красный значок оттуда попал бы и в неё. */
    @Test fun `the red icon never reaches the Google Play build`() {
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
        assertTrue("#FF2A54" in File("src/debug/$symbol").readText())
        assertFalse("#FF2A54" in File("src/main/$symbol").readText())
        assertTrue("transparent" in File("src/debug/res/drawable/ic_launcher_background.xml").readText())
        listOf("ic_launcher", "ic_launcher_round").forEach {
            assertFalse("<monochrome" in File("src/debug/res/mipmap-anydpi/$it.xml").readText())
        }
    }
}
