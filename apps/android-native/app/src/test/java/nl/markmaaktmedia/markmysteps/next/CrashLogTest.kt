package nl.markmaaktmedia.markmysteps.next

import org.junit.Assert.assertEquals
import org.junit.Test

/** What may not be in a crash log you share, and what is taken out of Android's own notes. */
class CrashLogTest {
    @Test fun addressesStayOut() {
        assertEquals("at <address> by <mail>: no", CrashLog.clean("at https://photos.example.org/api/media/1?key=abc by someone@example.org: no"))
        assertEquals("Api.kt:120) Photos.load", CrashLog.clean("Api.kt:120) Photos.load"))
    }

    @Test fun theMainThreadOfANote() {
        assertEquals(" prio=5 tid=1 Native\n  at a.b(C.kt:1)", CrashLog.mainThread("\"Signal\" prio=1\n  at x\n\n\"main\" prio=5 tid=1 Native\n  at a.b(C.kt:1)\n\n\"Other\" x"))
        assertEquals("", CrashLog.mainThread("nothing"))
    }

    @Test fun theReadablePartOfANote() {
        val raw = byteArrayOf(1, 2) + "SIGSEGV".toByteArray() + byteArrayOf(0) + "some text of no use".toByteArray() + byteArrayOf(0) + "libhwui.so".toByteArray()
        assertEquals("SIGSEGV\nlibhwui.so", CrashLog.names(raw))
    }
}
