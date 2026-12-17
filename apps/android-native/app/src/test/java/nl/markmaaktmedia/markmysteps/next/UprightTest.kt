package nl.markmaaktmedia.markmysteps.next

import org.junit.Assert.assertEquals
import org.junit.Test

/** How far a photo file is brought down; the same for a photo standing up as for one lying down. */
class UprightTest {
    @Test fun aSmallPhotoStaysWhole() = assertEquals(1, sampleFor(1600, 1200, 2400))

    @Test fun aLargeOneNeverGoesUnderTheLongSide() {
        assertEquals(1, sampleFor(4000, 3000, 2400))
        assertEquals(2, sampleFor(4800, 3600, 2400))
        assertEquals(2, sampleFor(8160, 6120, 2400))
    }

    @Test fun portraitAndLandscapeAreTheSame() = assertEquals(sampleFor(8160, 6120, 2400), sampleFor(6120, 8160, 2400))
}
