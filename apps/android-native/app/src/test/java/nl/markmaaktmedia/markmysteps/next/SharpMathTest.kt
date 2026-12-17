package nl.markmaaktmedia.markmysteps.next

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which piece of a photo file is read when zooming in, whichever way the phone was held. */
class SharpMathTest {
    private fun near(a: Offset, b: Offset) { assertEquals(a.x, b.x, 1e-4f); assertEquals(a.y, b.y, 1e-4f) }
    private fun near(a: Rect, b: Rect) { near(a.topLeft, b.topLeft); near(a.bottomRight, b.bottomRight) }

    @Test fun aPortraitPhotoLiesDownInItsFile() {
        // EXIF 6: the first row of the file is the right side of the photo, its first column the top.
        near(Offset(0f, 1f), SharpMath.toFile(Offset(0f, 0f), 6))
        near(Offset(0f, 0f), SharpMath.toFile(Offset(1f, 0f), 6))
        // EXIF 8: the first row is the left side, the first column the bottom.
        near(Offset(1f, 0f), SharpMath.toFile(Offset(0f, 0f), 8))
        near(Offset(0f, 0f), SharpMath.toFile(Offset(0f, 1f), 8))
        // EXIF 3: upside down.
        near(Offset(1f, 1f), SharpMath.toFile(Offset(0f, 0f), 3))
        near(Offset(0.2f, 0.7f), SharpMath.toFile(Offset(0.2f, 0.7f), 1))
    }

    @Test fun thereAndBackIsTheSamePieceForEveryTurn() {
        val r = Rect(0.1f, 0.2f, 0.4f, 0.9f)
        for (o in 1..8) near(r, SharpMath.toView(SharpMath.toFile(r, o), o))
    }

    @Test fun theWholePhotoIsInViewAtItsNormalSize() = near(Rect(0f, 0f, 1f, 1f), SharpMath.inView(Size(1080f, 2340f), Size(1080f, 1440f), 1f, Offset.Zero)!!)

    @Test fun zoomedInTheMiddleIsInView() = near(Rect(0.375f, 0.296875f, 0.625f, 0.703125f), SharpMath.inView(Size(1080f, 2340f), Size(1080f, 1440f), 4f, Offset.Zero)!!)

    @Test fun movedToTheCornerTheCornerIsInView() {
        val box = Size(1080f, 2340f); val photo = Size(1080f, 1440f)
        val pan = SharpMath.clamp(Offset(9999f, 9999f), box, photo, 4f)
        val v = SharpMath.inView(box, photo, 4f, pan)!!
        near(Offset.Zero, v.topLeft)
    }

    @Test fun nothingIsInViewOfAPhotoMovedAway() = assertNull(SharpMath.inView(Size(100f, 100f), Size(100f, 100f), 2f, Offset(500f, 0f)))

    @Test fun aPhotoThatFitsDoesNotMove() = near(Offset.Zero, SharpMath.clamp(Offset(40f, -80f), Size(1080f, 2340f), Size(1080f, 1440f), 1f))

    @Test fun atLeastOnePixelOfTheFileForEachOnScreen() {
        assertEquals(1, SharpMath.sample(0.5f)); assertEquals(1, SharpMath.sample(1.9f))
        assertEquals(2, SharpMath.sample(2f)); assertEquals(2, SharpMath.sample(3.9f)); assertEquals(4, SharpMath.sample(4f))
    }

    @Test fun aPieceForAVeryLargeScreenIsReadSmaller() {
        assertEquals(1, SharpMath.sample(1.9f, 15_000_000f)); assertEquals(2, SharpMath.sample(1.9f, 30_000_000f))
    }

    @Test fun aHundredMegapixelsMayBeZoomedDeeperThanASmallPhoto() {
        assertEquals(6f, SharpMath.deepest(3000, 1080f), 0f)
        assertEquals(21.57f, SharpMath.deepest(11648, 1080f), 0.01f)
        assertEquals(24f, SharpMath.deepest(40000, 1080f), 0f)
    }

    @Test fun theLimitIsKnownBeforeTheFileIsIn() {
        assertEquals(SharpMath.deepest(11648, 1080f), SharpMath.limit(11648, 1080f), 0f)
        assertEquals(6f, SharpMath.limit(400, 1080f), 0f)
        assertEquals(24f, SharpMath.limit(0, 1080f), 0f)
    }

    @Test fun aFileIsReadToItsEndAndStopsWhenNobodyWaitsForIt() {
        val data = ByteArray(300_000) { (it * 31).toByte() }
        for (all in listOf(300_000, -1, 1000, 500_000)) {
            var last = 0
            org.junit.Assert.assertArrayEquals(data, data.inputStream().readSteps(all) { got, _ -> last = got; true })
            assertEquals(300_000, last)
        }
        org.junit.Assert.assertNull(data.inputStream().readSteps(300_000) { got, _ -> got < 100_000 })
    }

    @Test fun whatIsUnderTheFingersStaysThere() {
        val at = Offset(200f, -300f); val pan = Offset(50f, 20f)
        val moved = SharpMath.around(at, pan, 2f, 5f)
        near((at - pan) / 2f, (at - moved) / 5f)
    }

    @Test fun aPieceWithAMarginStaysInsideThePhoto() {
        val m = SharpMath.withMargin(Rect(0f, 0.4f, 0.5f, 1f))
        assertEquals(0f, m.left, 0f); assertEquals(1f, m.bottom, 0f)
        assertTrue(SharpMath.covers(m, Rect(0f, 0.4f, 0.5f, 1f))); assertFalse(SharpMath.covers(Rect(0f, 0.4f, 0.5f, 1f), m))
    }
}
