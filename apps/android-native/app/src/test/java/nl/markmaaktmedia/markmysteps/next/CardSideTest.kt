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

    // A screen of 400, so 200 either way, 16 of it margin: nothing further than 184 from the middle.
    private fun shift(dotOff: Float, lo: Float, hi: Float, cardLo: Float, cardHi: Float) =
        CardSide.shift(dotOff, lo, hi, cardLo, cardHi, 184f)

    @Test
    fun aRouteWithRoomForItsCardStandsInTheMiddle() {
        // The route runs 40 to the right of its dot; the card fits on the left as it is.
        assertEquals(0f, shift(-20f, 0f, 40f, -115f, -15f), 0.01f)
        // Its dot in the middle: over to the left by half the route.
        assertEquals(20f, shift(0f, 0f, 40f, -115f, -15f), 0.01f)
    }

    @Test
    fun aLongCardTakesOnlyTheRoomItNeeds() {
        // Card 200 wide left of a dot at -20: it would stand at -235, so the trip goes 51 to the right and no further.
        assertEquals(-51f, shift(-20f, 0f, 40f, -215f, -15f), 0.01f)
        // The same on the right.
        assertEquals(51f, shift(20f, -40f, 0f, 15f, 215f), 0.01f)
    }

    @Test
    fun withNoRoomForBothTheyShareTheMiddle() {
        // Route 300 and card 115 beside it: 415 wide in 368, so the middle of the two goes to the middle.
        val s = shift(-150f, 0f, 300f, -115f, -15f)
        assertEquals(0f, (-150f - 115f - s + (-150f + 300f - s)) / 2f, 0.01f)
    }

    @Test
    fun theTurnPutsTheDotWhereTheShiftSays() {
        val radius = 1000.0
        for (lat in listOf(0.0, 41.0, 62.0)) for (dotOff in listOf(-150f, 0f, 90f)) for (shift in listOf(-120f, 0f, 60f)) {
            val reach = radius * Math.cos(Math.toRadians(lat))
            val before = Math.toDegrees(Math.asin(dotOff / reach))
            val after = before - CardSide.turn(dotOff, shift, lat, radius)
            assertEquals(dotOff - shift, (reach * Math.sin(Math.toRadians(after))).toFloat(), 0.1f)
        }
    }
}
