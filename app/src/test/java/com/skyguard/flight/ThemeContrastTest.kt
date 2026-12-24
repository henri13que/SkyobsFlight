package com.skyguard.flight

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.skyguard.flight.ui.theme.DarkSky
import com.skyguard.flight.ui.theme.LightSky
import com.skyguard.flight.ui.theme.OnUrgentAction
import com.skyguard.flight.ui.theme.SkyColors
import com.skyguard.flight.ui.theme.UrgentAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeContrastTest {
    private fun ratio(a: Color, b: Color): Float {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }

    private fun check(name: String, sky: SkyColors) {
        val inks = mapOf("heading" to sky.heading, "body" to sky.body, "muted" to sky.muted, "accent" to sky.accent,
            "good" to sky.good, "warn" to sky.warn, "bad" to sky.bad, "violet" to sky.violet)
        val pairs = buildMap {
            for ((ink, color) in inks) {
                put("$ink on screen", color to sky.screen)
                put("$ink on card", color to sky.card)
                put("$ink on raised", color to sky.raised)
            }
            for ((ink, color) in inks.filterKeys { it == "heading" || it == "body" }) put("$ink on track", color to sky.track)
            put("good notice", sky.good to sky.goodBg)
            put("good notice text", sky.onGoodBg to sky.goodBg)
            put("warn notice", sky.warn to sky.warnBg)
            put("warn notice text", sky.onWarnBg to sky.warnBg)
            put("bad notice", sky.bad to sky.badBg)
            put("bad notice text", sky.onBadBg to sky.badBg)
            put("info notice", sky.accent to sky.infoBg)
            put("info notice text", sky.onInfoBg to sky.infoBg)
            for ((ink, color) in mapOf("route from" to sky.routeFrom, "route to" to sky.routeTo)) {
                put("$ink on card", color to sky.card)
                put("$ink on map", color to sky.map)
            }
            put("button", sky.onAccent to sky.accent)
            put("selected", sky.heading to sky.accentSoft)
            put("transfer good", sky.onAccent to sky.good)
            put("transfer warn", sky.onAccent to sky.warn)
            put("transfer bad", sky.onAccent to sky.bad)
            sky.header.forEachIndexed { i, bg -> put("header $i", sky.onHeader to bg) }
        }
        val weak = pairs.mapValues { ratio(it.value.first, it.value.second) }.filterValues { it < 4.5f }
        assertTrue("$name: $weak", weak.isEmpty())
    }

    @Test fun `light theme text is readable`() = check("light", LightSky)
    @Test fun `dark theme text is readable`() = check("dark", DarkSky)
    @Test fun `urgent button is readable`() = assertTrue(ratio(OnUrgentAction, UrgentAction) >= 4.5f)

    @Test fun `light has dark text and dark has light text`() {
        for (ink in listOf(LightSky.heading, LightSky.body, LightSky.muted)) assertTrue(ink.luminance() < 0.2f)
        for (ink in listOf(DarkSky.heading, DarkSky.body, DarkSky.muted)) assertTrue(ink.luminance() > 0.3f)
    }

    @Test fun `themes do not share colours except map markers`() {
        fun SkyColors.all() = listOf(screen, card, raised, track, line, outline, heading, body, muted, accent, accentSoft,
            violet, good, goodBg, onGoodBg, warn, warnBg, onWarnBg, bad, badBg, onBadBg, infoBg, infoLine, onInfoBg, onHeader, map, routeFrom, routeTo) + header
        assertEquals(emptySet<Color>(), LightSky.all().toSet() intersect DarkSky.all().toSet())
    }

    @Test fun `saved choice falls back to the system theme`() {
        assertEquals(AppTheme.SYSTEM, AppTheme.parse(null))
        assertEquals(AppTheme.SYSTEM, AppTheme.parse("junk"))
        assertEquals(AppTheme.DARK, AppTheme.parse("DARK"))
    }
}
