package nl.markmaaktmedia.markmysteps.next

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class BowFadeTest {
    @Test fun wholeOnOurSide() {
        for (k in listOf(1.0, 1.1, 1.22)) assertEquals(1.0, bowShow(0.5, k), 1e-9)
    }

    @Test fun nothingBehindTheGlobe() {
        // Behind the disc: past the horizon and no higher than the rim.
        for (k in listOf(1.0, 1.02, 1.1, 1.22)) for (i in 1..100) {
            val near = -i / 100.0
            if (sqrt(1 - near * near) * k <= 1) assertEquals(0.0, bowShow(near, k), 1e-9)
        }
    }

    @Test fun goneShortlyPastTheHorizon() {
        assertEquals(0.0, bowShow(-0.18, 1.22), 1e-9)
        assertTrue(bowShow(0.0, 1.22) in 0.3..0.7)
    }

    @Test fun fadesWithoutAJump() {
        for (k in listOf(1.0, 1.05, 1.22)) {
            var was = bowShow(1.0, k)
            for (i in 999 downTo -1000) {
                val now = bowShow(i / 1000.0, k)
                assertTrue(now <= was && was - now < 0.01)
                was = now
            }
        }
    }

    @Test fun dashesKeepTheirDistanceAndStopBehindTheGlobe() {
        val starts = mutableListOf<Float>()
        val levels = mutableListOf<Int>()
        // A straight line of 100, whole up to 50 and gone at 80, in uneven steps.
        fadingDashes(floatArrayOf(0f, 0f, 50f, 0f, 80f, 0f, 100f, 0f), floatArrayOf(1f, 1f, 0f, 0f), 4, 2f, 7f) { level, x1, _, x2, _ ->
            starts += x1
            levels += level
            assertEquals(2f, x2 - x1, 1e-3f)
        }
        assertEquals(0f, starts.first(), 1e-3f)
        for (i in 1 until starts.size) assertEquals(7f, starts[i] - starts[i - 1], 1e-3f)
        assertTrue(starts.last() < 80f)
        assertEquals(BOW_LEVELS, levels.first())
        assertEquals(levels.sortedDescending(), levels)
    }
}
