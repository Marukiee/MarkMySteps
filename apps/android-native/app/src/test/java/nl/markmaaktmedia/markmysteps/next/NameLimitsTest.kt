package nl.markmaaktmedia.markmysteps.next

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** The same cases as the web's nameLimits.test.ts. */
class NameLimitsTest {
    private val family = "👨‍👩‍👧"
    private val nl = "🇳🇱"
    private val ge = "🇬🇪"
    private fun a(n: Int) = "a".repeat(n)
    private fun fit(before: String, after: String, limit: Int = 40) = fitName(before, after, limit).text

    @Test fun countsWhatYouSee() {
        assertEquals(1, characters(family).size)
        assertEquals(2, characters(nl + ge).size)
        assertEquals(1, characters("é").size)
        assertEquals(0, characters("").size)
    }

    @Test fun growsUpToTheLimitAndStops() {
        assertEquals(a(40), fit(a(39), a(40)))
        assertEquals(a(40), fit(a(40), a(41)))
    }

    @Test fun cutsAPasteNeverTheTextThatWasThere() {
        assertEquals(a(40), fit("", a(60)))
        assertEquals(FittedName("Begin xyz" + a(30) + " eind", 9), fitName("Begin " + a(30) + " eind", "Begin xyzxyz" + a(30) + " eind", 44))
    }

    @Test fun typingInTheMiddleOfAFullNameLeavesItAndTheCursorAlone() {
        val full = "b" + a(39)
        assertEquals(FittedName(full, 1), fitName(full, "bX" + a(39), 40))
    }

    @Test fun neverSplitsAnEmoji() {
        assertEquals(a(39) + family, fit(a(39), a(39) + family + family))
        assertEquals(a(39) + nl, fit(a(39), a(39) + nl + ge))
        assertEquals(a(40), fit(a(40), a(40) + family))
        assertEquals(a(39) + "é", fit(a(39) + "e", a(39) + "é"))
    }

    @Test fun aLongerNameFromBeforeStaysAndOnlyGetsShorter() {
        val old = "Rondreis " + a(111)
        assertEquals(old, fit(old, old))
        assertEquals(old.dropLast(1), fit(old, old.dropLast(1)))
        assertEquals(old, fit(old, old + "x"))
        assertEquals("Rond" + old.drop(9), fit(old, "Rond" + old.drop(9)))
        // All of it selected and something new pasted over it: a new name, so cut at the limit.
        assertEquals("z".repeat(40), fit(old, "z".repeat(60)))
    }

    @Test fun onlySaysSoWhenSomethingDidNotFit() {
        assertNull(fitName(a(39), a(40), 40).caret)
        assertNotNull(fitName(a(40), a(41), 40).caret)
        assertNotNull(fitName("", a(60), 40).caret)
        assertNull(fitName(a(120), a(119), 40).caret)
    }

    @Test fun inASentenceOnlyANameFromBeforeIsCut() {
        assertEquals(a(40), inSentence(a(40)))
        assertEquals(a(50), inSentence(a(50), NameLimit.Stop))
        assertEquals(a(39) + "\u2026", inSentence(a(120)))
    }

    @Test
    fun theGlobeShowsMarksLongestNameWholeWithThreeCharactersToSpare() {
        for (name in listOf("ZomerZwedenVakantie 2026", "ZomerZwedenVakantie 2026 en")) assertEquals(name, inSentence(name, GLOBE_NAME))
        assertEquals("ZomerZwedenVakantie 2026 m\u2026", inSentence("ZomerZwedenVakantie 2026 met", GLOBE_NAME))
    }

    @Test fun summaryNameStaysWithinItsLimit() {
        assertEquals("Georgie 2026 \u00b7 4 t/m 7 dec", summaryName("Georgie 2026", "4 t/m 7 dec"))
        assertEquals("Georgie 2026", summaryName("Georgie 2026", ""))
        assertEquals("4 t/m 7 dec", summaryName("Een hele lange reisnaam van veertig tek", "4 t/m 7 dec"))
    }
}
