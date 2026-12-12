package nl.markmaaktmedia.markmysteps.next

import org.junit.Assert.assertEquals
import org.junit.Test

class CardSideTest {
    private val gap = 15f
    private val reach = 150f
    private val halfH = 20f

    private fun pick(vararg runs: FloatArray) = CardSide.pick(runs.toList(), 200f, 100f, gap, reach, halfH)

    @Test
    fun flightFromTheWestPutsTheCardOnTheRight() {
        // Krakow: the dashed flight comes in from the west, level with the dot.
        assertEquals(1, pick(floatArrayOf(0f, 100f, 200f, 100f)))
    }

    @Test
    fun routeLeavingToTheEastPutsTheCardOnTheLeft() {
        assertEquals(-1, pick(floatArrayOf(200f, 100f, 380f, 105f)))
    }

    @Test
    fun linesAboveOrBelowTheCardDoNotCount() {
        assertEquals(0, pick(floatArrayOf(0f, 20f, 200f, 20f), floatArrayOf(200f, 190f, 400f, 190f)))
    }

    @Test
    fun nothingNearGivesNoAnswer() {
        assertEquals(0, pick())
        assertEquals(0, pick(floatArrayOf(600f, 600f, 700f, 650f)))
    }

    @Test
    fun linesOnBothSidesCountedByLength() {
        // Long on the left, a short stub on the right: the card goes right.
        assertEquals(1, pick(floatArrayOf(0f, 100f, 200f, 100f), floatArrayOf(200f, 100f, 240f, 100f)))
        // About equal: left to the caller's own rule.
        assertEquals(0, pick(floatArrayOf(0f, 100f, 200f, 100f), floatArrayOf(200f, 100f, 400f, 100f)))
    }

    @Test
    fun aRunBrokenIntoTwoRunsIsStillMeasured() {
        assertEquals(1, pick(floatArrayOf(50f, 100f, 120f, 100f), floatArrayOf(120f, 100f, 200f, 100f)))
    }
}
