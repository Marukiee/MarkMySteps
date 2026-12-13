package nl.markmaaktmedia.markmysteps.next

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

/** The km page's shares of the earth: whole per cents from 1% up, one figure that counts below it (Mark). */
class ReachPercentTest {
    private val nl = Locale.forLanguageTag("nl-NL")

    @Test fun wholeFromOnePerCentUp() {
        assertEquals("5%", reachPercent(0.0462, nl))
        assertEquals("1%", reachPercent(0.01, nl))
        assertEquals("1%", reachPercent(0.00996, nl))
        assertEquals("21%", reachPercent(0.2093, nl))
    }

    @Test fun oneFigureBelowIt() {
        assertEquals("0,5%", reachPercent(0.0046, nl))
        assertEquals("0,1%", reachPercent(0.00123, nl))
        // Rounded up to the next tenth it says so, not "0,10%".
        assertEquals("0,1%", reachPercent(0.000986, nl))
        assertEquals("0,02%", reachPercent(0.0002, nl))
        assertEquals("0,002%", reachPercent(0.0000154, nl))
    }

    @Test fun tinyAndNothing() {
        assertEquals("<0,001%", reachPercent(0.0000001, nl))
        assertEquals("0%", reachPercent(0.0, nl))
    }

    @Test fun englishUsesAPoint() {
        assertEquals("0.5%", reachPercent(0.0046, Locale.forLanguageTag("en-GB")))
    }
}
