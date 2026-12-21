package nl.markmaaktmedia.markmysteps.next

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** When the button to the newest photos shows, and to which day it goes. */
class NewestPhotosTest {
    private fun photo(id: String, moment: String, known: Boolean = true) = Media(
        id = id, takenAt = LocalDate.parse(moment.take(10)), video = false, ratio = 1f,
        at = if (known) Instant.parse(moment).toEpochMilli() else 0,
    )
    private fun ms(moment: String) = Instant.parse(moment).toEpochMilli()

    private val trip = listOf(photo("a", "2026-12-19T10:00:00Z"), photo("b", "2026-12-20T09:00:00Z"), photo("c", "2026-12-20T18:00:00Z"))

    @Test fun `the first visit goes to the last day`() = assertEquals(LocalDate.parse("2026-12-20"), newestDayToJump(trip, null))

    @Test fun `nothing new since the last visit`() = assertNull(newestDayToJump(trip, ms("2026-12-20T18:00:00Z")))

    @Test fun `later the same day is new`() = assertEquals(LocalDate.parse("2026-12-20"), newestDayToJump(trip, ms("2026-12-20T09:00:00Z")))

    @Test fun `everything on one day has nothing to skip`() = assertNull(newestDayToJump(trip.drop(1), null))

    @Test fun `no photos`() = assertNull(newestDayToJump(emptyList(), null))

    @Test fun `only the day is known`() {
        val days = listOf(photo("a", "2026-12-19T10:00:00Z", known = false), photo("b", "2026-12-20T09:00:00Z", known = false))
        assertEquals(LocalDate.parse("2026-12-20"), newestDayToJump(days, ms("2026-12-19T00:00:00Z")))
        assertNull(newestDayToJump(days, ms("2026-12-20T00:00:00Z")))
    }
}
