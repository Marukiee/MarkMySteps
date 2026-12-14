package nl.markmaaktmedia.markmysteps.next

import org.junit.Assert.assertEquals
import org.junit.Test

class CodeBoxesTest {
    @Test fun keepsOnlyDigitsAndAtMostSix() {
        assertEquals("123456", codeDigits("123 456"))
        assertEquals("123456", codeDigits("12-34-56 789"))
        assertEquals("", codeDigits("abc"))
    }

    @Test fun typingAddsADigitAndDeletingTakesOneOff() {
        assertEquals("123", nextCode("12", "123"))
        assertEquals("12", nextCode("123", "12"))
        assertEquals("12", nextCode("12", "12a"))
    }

    @Test fun aPastedCodeFillsAllSixWhereverItLands() {
        // In the first box.
        assertEquals("123456", nextCode("", "123456"))
        // In a middle box, after three typed digits.
        assertEquals("654321", nextCode("987", "987654321"))
        // With a space in it.
        assertEquals("123456", nextCode("", "123 456"))
        assertEquals("123456", nextCode("98", "98123 456"))
        // A password manager that replaces the whole field.
        assertEquals("246810", nextCode("13", "246810"))
    }

    @Test fun aShortPasteGoesOnFromTheTypedDigits() {
        assertEquals("1234", nextCode("12", "1234"))
        assertEquals("123456", nextCode("1234", "1234567"))
    }
}
