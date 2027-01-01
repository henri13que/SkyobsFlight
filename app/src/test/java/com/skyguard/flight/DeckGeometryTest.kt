package com.skyguard.flight

import com.skyguard.flight.ui.DeckGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckGeometryTest {
    private fun DeckGeometry.tops(count: Int, progress: Float) = (0 until count).map { cardTop(it.toFloat(), progress) } + frontTop(progress)

    @Test fun stackShowsEdgesInOrder() {
        assertEquals(listOf(0f, 30f, 60f), DeckGeometry(2, 30f, 76f).tops(2, 0f))
        assertEquals(listOf(0f, 76f, 152f), DeckGeometry(2, 30f, 76f).tops(2, 1f))
    }

    @Test fun longStackHidesTheFarthestCardsUnderTheFirstEdge() {
        val deck = DeckGeometry(8, 30f, 76f)
        assertEquals(listOf(0f, 0f, 0f, 0f, 30f, 60f, 90f, 120f, 150f), deck.tops(8, 0f))
        assertEquals(8 * 76f, deck.frontTop(1f))
    }

    @Test fun tallExpandedRowsFitWithoutChangingTheCollapsedStack() {
        val count = 5
        val peek = 60f
        val minimumStep = 152f
        val tallRow = 211f
        val deck = DeckGeometry(count, peek, minimumStep, tallRow)
        val baseline = DeckGeometry(count, peek, minimumStep)
        assertEquals(baseline.tops(count, 0f), deck.tops(count, 0f))
        assertTrue(deck.tops(count, 1f).zipWithNext().all { (a, b) -> b - a >= tallRow })
        assertEquals(0f, deck.tilt(2f, 1f), 0.001f)
    }

    @Test fun everyCardMovesDownWhileTheDeckOpens() {
        val deck = DeckGeometry(8, 30f, 76f)
        for (step in 1..20) {
            val before = deck.tops(8, (step - 1) / 20f)
            val after = deck.tops(8, step / 20f)
            assertTrue(before.zip(after).all { (a, b) -> b >= a })
            assertTrue(after.zipWithNext().all { (a, b) -> b >= a })
        }
    }

    @Test fun cardsLieStraightAtRestAndFanOutOnTheWay() {
        val deck = DeckGeometry(3, 30f, 76f)
        for (slot in 0..2) for (rest in listOf(0f, 1f)) assertEquals(0f, deck.tilt(slot.toFloat(), rest), 0.001f)
        assertTrue(deck.tilt(0f, 0.5f) < 0f && deck.tilt(2f, 0.5f) > 0f)
    }
}
