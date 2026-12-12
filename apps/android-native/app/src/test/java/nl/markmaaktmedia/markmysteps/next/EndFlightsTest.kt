package nl.markmaaktmedia.markmysteps.next

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** A planned flight the server left out of the journey goes at the end it belongs to, so the plane still flies home. */
class EndFlightsTest {
    // Airports and cities by their public coordinates, lon to lat.
    private val ams = 4.76 to 52.31
    private val lis = -9.13 to 38.77
    private val lisbon = -9.14 to 38.72
    private val madrid = -3.7 to 40.42
    private val mad = -3.57 to 40.49

    @Test fun fliesHomeFromWhereTheRecordingStops() {
        val out = listOf(ams, lis)
        val home = listOf(mad, ams)
        val journey = listOf(JourneyPart(true, out), JourneyPart(false, listOf(lis, lisbon, madrid, mad)))
        val legs = withEndFlights(journey, listOf(out, home))
        assertEquals(listOf(true, false, true), legs.map { it.flight })
        assertSame(home, legs.last().points)
    }

    @Test fun fliesOutBeforeARecordingThatStartsOnArrival() {
        val out = listOf(ams, lis)
        val home = listOf(lis, ams)
        val journey = listOf(JourneyPart(false, listOf(lis, lisbon, lis)))
        val legs = withEndFlights(journey, listOf(out, home))
        assertEquals(listOf(true, false, true), legs.map { it.flight })
        assertSame(out, legs.first().points)
        assertSame(home, legs.last().points)
    }

    @Test fun putsTheFlightOutFirstWhenDrivenHome() {
        val home = 4.9 to 52.37
        val out = listOf(ams, lis)
        val journey = listOf(JourneyPart(false, listOf(lis, lisbon, madrid, home)))
        val legs = withEndFlights(journey, listOf(out))
        assertEquals(listOf(true, false), legs.map { it.flight })
        assertSame(out, legs.first().points)
    }

    @Test fun leavesAJourneyThatAlreadyFliesBothWays() {
        val out = listOf(ams, lis)
        val home = listOf(mad, ams)
        val journey = listOf(JourneyPart(true, out), JourneyPart(false, listOf(lis, madrid, mad)), JourneyPart(true, home))
        assertEquals(journey, withEndFlights(journey, listOf(out, home)))
    }

    @Test fun aServerTripSnapsOntoItsStopPoints() {
        val istanbul = 28.98 to 41.01
        val trip = Trip(
            id = "t", title = "City", month = "", year = "", dates = "", days = 3, km = null, color = Color.Red,
            route = emptyList(), stopPoints = listOf(istanbul),
        )
        assertEquals(listOf(istanbul), trip.stopDots)
    }
}
