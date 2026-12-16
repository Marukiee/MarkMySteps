package nl.markmaaktmedia.markmysteps.next

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class PhotoStoriesTest {
    private fun photo(id: String, caption: String?) = Media(id, LocalDate.of(2026, 12, 16), false, 1f, caption = caption, captions = true)

    @Test fun shownAtOnceWhileTheListIsStillTheOldOne() {
        PhotoStories.keep(photo("a", null), "In de trein")
        assertEquals("In de trein", PhotoStories.of(photo("a", null)))
    }

    @Test fun aNewerListCounts() {
        PhotoStories.keep(photo("b", "oud"), "nieuw")
        assertEquals("nieuw", PhotoStories.of(photo("b", "nieuw")))
        assertEquals("van een reisgenoot", PhotoStories.of(photo("b", "van een reisgenoot")))
    }

    @Test fun takenAwayIsGoneAtOnce() {
        PhotoStories.keep(photo("c", "weg ermee"), null)
        assertNull(PhotoStories.of(photo("c", "weg ermee")))
    }
}
