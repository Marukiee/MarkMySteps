package nl.markmaaktmedia.markmysteps.next

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FollowTest {
    private val key = FollowIds.key("https://trips.example.org", "abc123")

    @Test
    fun keyIsTwelveHexAndStable() {
        assertEquals(12, key.length)
        assertTrue(FollowIds.validKey(key))
        assertEquals(key, FollowIds.key("https://trips.example.org/", "abc123"))
        assertNotEquals(key, FollowIds.key("https://trips.example.org", "abc124"))
        assertNotEquals(key, FollowIds.key("https://other.example.org", "abc123"))
        // SHA-256 of "https://trips.example.org|abc123", first 12 hex characters.
        val expected = java.security.MessageDigest.getInstance("SHA-256").digest("https://trips.example.org|abc123".toByteArray())
            .joinToString("") { "%02x".format(it) }.take(12)
        assertEquals(expected, key)
    }

    @Test
    fun parsesAnHttpsLink() {
        val l = FollowLink.parse("https://trips.example.org/s/abc123")!!
        assertEquals("https://trips.example.org", l.base)
        assertEquals("abc123", l.slug)
        assertEquals(key, l.key)
        assertEquals("https://trips.example.org/s/abc123", l.url)
        assertEquals("https://trips.example.org:8443", FollowLink.parse("https://trips.example.org:8443/s/x_y-1")!!.base)
        assertEquals("https://trips.example.org", FollowLink.parse("https://trips.example.org:443/s/x")!!.base)
    }

    @Test
    fun parsesTheCustomScheme() {
        val enc = java.net.URLEncoder.encode("https://trips.example.org/s/abc123", "UTF-8")
        assertEquals(key, FollowLink.parse("markmysteps://follow?link=$enc")!!.key)
        assertNull(FollowLink.parse("markmysteps://follow?link=" + java.net.URLEncoder.encode("ftp://trips.example.org/s/abc", "UTF-8")))
        assertNull(FollowLink.parse("markmysteps://follow?link=" + java.net.URLEncoder.encode("markmysteps://follow?link=x", "UTF-8")))
        assertNull(FollowLink.parse("markmysteps://other?link=$enc"))
        assertNull(FollowLink.parse("markmysteps://follow"))
    }

    @Test
    fun parsesPastedTextWithWords() {
        assertEquals(key, FollowLink.parse("Kijk mee met onze reis: https://trips.example.org/s/abc123. Veel plezier!")!!.key)
        assertEquals(key, FollowLink.parse("(https://trips.example.org/s/abc123)")!!.key)
        assertEquals(key, FollowLink.parse("https://nope.example.com/x en dan https://trips.example.org/s/abc123")!!.key)
    }

    @Test
    fun rejectsLinksThatAreNoTrips() {
        assertNull(FollowLink.parse(""))
        assertNull(FollowLink.parse("geen link hier"))
        assertNull(FollowLink.parse("https://trips.example.org/trips/6f1c2b1e-0000-4000-8000-000000000000"))
        assertNull(FollowLink.parse("https://trips.example.org/s/"))
        assertNull(FollowLink.parse("https://trips.example.org/s/abc/extra"))
        assertNull(FollowLink.parse("https://trips.example.org/x/abc"))
        assertNull(FollowLink.parse("http://trips.example.org/s/abc"))
        assertNull(FollowLink.parse("ftp://trips.example.org/s/abc"))
    }

    @Test
    fun cleartextOnlyForLocalTesting() {
        assertEquals("http://10.0.2.2:3000", FollowLink.parse("http://10.0.2.2:3000/s/abc")!!.base)
        assertEquals("http://localhost:3000", FollowLink.parse("http://localhost:3000/s/abc")!!.base)
        assertNull(FollowLink.parse("http://192.168.1.5/s/abc"))
    }

    @Test
    fun openKeyOnlyFromTheAppsOwnLink() {
        assertEquals(key, FollowLink.openKey("markmysteps://follow?open=$key"))
        assertNull(FollowLink.openKey("markmysteps://follow?open=nothex"))
        assertNull(FollowLink.openKey("https://trips.example.org/s/abc123"))
        assertNull(FollowLink.openKey("markmysteps://follow?link=x"))
    }

    @Test
    fun idsMapBothWays() {
        assertEquals("follow~$key", FollowIds.tripId(key))
        val photo = FollowIds.mediaId(key, "m-1")
        assertEquals("follow~$key~m-1", photo)
        assertEquals(key to null, FollowIds.parse(FollowIds.tripId(key)))
        assertEquals(key to "m-1", FollowIds.parse(photo))
        assertEquals("m-1", FollowIds.shareMediaId(key, photo))
        // A photo of another follow, a trip id, or something that is no follow id at all.
        val other = FollowIds.key("https://trips.example.org", "zzz")
        assertNull(FollowIds.shareMediaId(key, FollowIds.mediaId(other, "m-1")))
        assertNull(FollowIds.shareMediaId(key, FollowIds.tripId(key)))
        assertNull(FollowIds.parse("follow~short"))
        assertNull(FollowIds.parse("follow~$key~"))
        assertNull(FollowIds.parse("6f1c2b1e-0000-4000-8000-000000000000"))
        assertTrue(FollowIds.isFollow(photo))
        assertFalse(FollowIds.isFollow("6f1c2b1e"))
    }

    @Test
    fun knownRequestsAreMapped() {
        val t = FollowIds.tripId(key)
        assertEquals(FollowRoute.Trip(key), FollowRoutes.decide("GET", "/api/trips/$t"))
        assertEquals(FollowRoute.Stops(key), FollowRoutes.decide("GET", "/api/trips/$t/stops"))
        assertEquals(FollowRoute.Media(key), FollowRoutes.decide("GET", "/api/trips/$t/media?limit=5"))
        assertEquals(FollowRoute.Route(key), FollowRoutes.decide("GET", "/api/trips/$t/route"))
        assertEquals(FollowRoute.Days(key), FollowRoutes.decide("GET", "/api/trips/$t/days"))
        assertEquals(FollowRoute.Notes(key), FollowRoutes.decide("GET", "/api/trips/$t/notes"))
        assertEquals(FollowRoute.Comments(key), FollowRoutes.decide("GET", "/api/trips/$t/comments"))
        assertEquals(FollowRoute.Reactions(key), FollowRoutes.decide("GET", "/api/trips/$t/reactions"))
        val p = FollowIds.mediaId(key, "m1")
        assertEquals(FollowRoute.AddMediaComment(key, "m1"), FollowRoutes.decide("POST", "/api/trips/$t/media/$p/comments"))
        assertEquals(FollowRoute.AddDayComment(key, "2026-07-01"), FollowRoutes.decide("POST", "/api/trips/$t/days/2026-07-01/comments"))
        assertEquals(FollowRoute.MediaReaction(key, "m1"), FollowRoutes.decide("PUT", "/api/trips/$t/media/$p/reaction"))
        assertEquals(FollowRoute.CommentReaction(key, "c9"), FollowRoutes.decide("PUT", "/api/trips/$t/comments/c9/reaction"))
        assertEquals(FollowRoute.VideoUrl(key, "m1"), FollowRoutes.decide("GET", "/api/media/$p/video-url"))
    }

    @Test
    fun everythingElseFailsClosed() {
        val t = FollowIds.tripId(key)
        val p = FollowIds.mediaId(key, "m1")
        val other = FollowIds.mediaId(FollowIds.key("https://x.example.org", "q"), "m1")
        val blocked = listOf(
            "PATCH" to "/api/trips/$t",
            "DELETE" to "/api/trips/$t",
            "POST" to "/api/trips/$t/stops",
            "PUT" to "/api/trips/$t/stops",
            "GET" to "/api/trips/$t/members",
            "GET" to "/api/trips/$t/share",
            "POST" to "/api/trips/$t/share",
            "GET" to "/api/trips/$t/live",
            "POST" to "/api/trips/$t/points",
            "POST" to "/api/trips/$t/summaries",
            "POST" to "/api/trips/$t/notes",
            "DELETE" to "/api/trips/$t/comments/c9",
            "DELETE" to "/api/trips/$t/media/$p",
            "POST" to "/api/trips/$t/media",
            "POST" to "/api/trips/$t/media/$other/comments",
            "PUT" to "/api/trips/$t/media/$other/reaction",
            "POST" to "/api/trips/$t/media/$p/reaction",
            "POST" to "/api/trips/$t/days/not-a-day/comments",
            "GET" to "/api/trips/follow~zz/stops",
            "GET" to "/api/trips/$p",
        )
        blocked.forEach { (m, path) -> assertEquals("$m $path", FollowRoute.Blocked, FollowRoutes.decide(m, path)) }
    }

    @Test
    fun fileAddresses() {
        val p = FollowIds.mediaId(key, "m1")
        assertEquals(FollowFile(key, "m1", "preview", false), FollowRoutes.file("/api/media/$p/thumbnail?size=preview"))
        assertEquals(FollowFile(key, "m1", "thumbnail", false), FollowRoutes.file("/api/media/$p/thumbnail"))
        assertEquals(FollowFile(key, "m1", "original", false), FollowRoutes.file("/api/media/$p/thumbnail?size=original"))
        assertNull(FollowRoutes.file("/api/media/$p/thumbnail?size=huge"))
        assertNull(FollowRoutes.file("/api/media/${FollowIds.tripId(key)}/thumbnail"))
        assertNull(FollowRoutes.file("/api/media/$p/download"))
    }

    @Test
    fun followedRequestsAreNeverQueued() {
        assertFalse(FollowRoutes.mayQueue("/api/trips/follow~$key/media/x/comments"))
        assertFalse(FollowRoutes.mayQueue("/api/trips/follow~garbage"))
        assertTrue(FollowRoutes.mayQueue("/api/trips/6f1c2b1e/media/x/comments"))
        assertTrue(FollowIds.isFollowPath("/api/trips/follow~garbage"))
    }

    @Test
    fun tokenStaleAfterSixDays() {
        val day = 24L * 3600 * 1000
        assertFalse(FollowRules.tokenStale(0, 6 * day))
        assertTrue(FollowRules.tokenStale(0, 6 * day + 1))
    }

    @Test
    fun noticeDecision() {
        // First check: nothing new.
        assertEquals(FollowRules.Notice(0, 10), FollowRules.notice(10, 10, 10))
        // Three new photos, none seen or told yet.
        assertEquals(FollowRules.Notice(3, 13), FollowRules.notice(13, 10, 10))
        // Already told about those: quiet.
        assertEquals(FollowRules.Notice(0, 13), FollowRules.notice(13, 10, 13))
        // Seen when opening the trip: no notification.
        assertEquals(FollowRules.Notice(0, 10), FollowRules.notice(13, 13, 10))
        // More arrived after the last telling: only the new ones are counted.
        assertEquals(FollowRules.Notice(2, 15), FollowRules.notice(15, 10, 13))
        // Photos removed: the told count goes down, so later ones are told again.
        assertEquals(FollowRules.Notice(0, 8), FollowRules.notice(8, 8, 13))
        assertEquals(FollowRules.Notice(1, 9), FollowRules.notice(9, 8, 8))
    }

    @Test
    fun badge() {
        assertEquals(0, FollowRules.badge(10, 10))
        assertEquals(4, FollowRules.badge(14, 10))
        assertEquals(0, FollowRules.badge(5, 10))
        assertNotNull(FollowLink.parse("https://a.example.org/s/x"))
    }

    @Test
    fun clipboardDecision() {
        // Only read when the timestamp changed (and exists).
        assertTrue(FollowClip.changed(200L, 100L))
        assertFalse(FollowClip.changed(100L, 100L))
        assertFalse(FollowClip.changed(0L, 100L))
        val text = "Kijk mee: https://trips.example.org/s/abc123"
        assertEquals(key, FollowClip.candidate(text, emptySet(), emptySet())!!.key)
        // Already followed, or answered "Niet nu": no question.
        assertNull(FollowClip.candidate(text, setOf(key), emptySet()))
        assertNull(FollowClip.candidate(text, emptySet(), setOf(key)))
        // Not a trip link, or nothing there.
        assertNull(FollowClip.candidate("https://example.org/page", emptySet(), emptySet()))
        assertNull(FollowClip.candidate(null, emptySet(), emptySet()))
        // Another link is still asked about.
        assertNotNull(FollowClip.candidate(text, setOf("000000000000"), setOf("111111111111")))
    }

    // ---- FollowNow: the same place and day as the share page -------------------------------------------------

    private val trip = listOf(
        FollowNow.Place("Heenvlucht", 4.76, 52.31, "2026-12-01", "2026-12-01"),
        FollowNow.Place("Rabat", -6.84, 34.02, "2026-12-01", "2026-12-03"),
        FollowNow.Place("Marrakesh", -7.99, 31.63, "2026-12-03", "2026-12-06"),
        FollowNow.Place("Imi n'Ifri", -6.97, 31.72, "2026-12-05", "2026-12-05", dayTrip = "2026-12-05", child = true),
        FollowNow.Place("Fes", -5.0, 34.03, "2026-12-07", "2026-12-09"),
    )
    private fun d(day: Int) = java.time.LocalDate.of(2026, 12, day)

    @Test
    fun placeIsTodaysDayTripThenTheBedThenTheLastReached() {
        assertEquals("Imi n'Ifri", FollowNow.place(trip, d(5))?.name)
        assertEquals("Marrakesh", FollowNow.place(trip, d(4))?.name)
        // The day they move on: the new place, not the one they leave.
        assertEquals("Marrakesh", FollowNow.place(trip, d(3))?.name)
        // A day between two stops (6 Dec, Marrakesh left, Fes not yet): the last place reached.
        assertEquals("Marrakesh", FollowNow.place(trip, d(6))?.name)
        // After the last departure: still the last place reached.
        assertEquals("Fes", FollowNow.place(trip, d(12))?.name)
        // The flight out is a leg, not a place.
        assertEquals("Rabat", FollowNow.place(trip, d(1))?.name)
        assertEquals(null, FollowNow.place(trip, java.time.LocalDate.of(2026, 11, 30)))
    }

    @Test
    fun dayCountsOnlyWhileTheTripIsOn() {
        assertEquals(10 to 19, FollowNow.day(d(1), d(19), d(10)))
        assertEquals(1 to 19, FollowNow.day(d(1), d(19), d(1)))
        assertEquals(19 to 19, FollowNow.day(d(1), d(19), d(19)))
        assertEquals(null, FollowNow.day(d(1), d(19), d(20)))
        assertEquals(null, FollowNow.day(d(2), d(19), d(1)))
    }

    @Test
    fun thinKeepsBothEndsAndTheCount() {
        val line = (0 until 1000).map { it.toDouble() to -it.toDouble() }
        val thin = FollowNow.thin(line, 50)
        assertEquals(50, thin.size)
        assertEquals(line.first(), thin.first())
        assertEquals(line.last(), thin.last())
        assertEquals(line.take(10), FollowNow.thin(line.take(10), 50))
    }

    @Test
    fun spreadPicksNewestPhotosAtDifferentPlaces() {
        val photos = listOf(
            FollowNow.Photo("a", -3.60, 37.18, "2026-12-10T10:00"),
            FollowNow.Photo("b", -3.61, 37.19, "2026-12-10T09:00"), // next to a: skipped
            FollowNow.Photo("c", null, null, "2026-12-10T08:00"), // no place: skipped
            FollowNow.Photo("d", -5.00, 34.03, "2026-12-08T10:00"),
            FollowNow.Photo("e", -7.99, 31.63, "2026-12-04T10:00"),
            FollowNow.Photo("f", -6.84, 34.02, "2026-12-02T10:00"),
        )
        assertEquals(listOf("a", "d", "e"), FollowNow.spread(photos).map { it.id })
        assertEquals(listOf("a"), FollowNow.spread(photos, max = 1).map { it.id })
        assertEquals(emptyList<String>(), FollowNow.spread(emptyList()).map { it.id })
        // More asked than there are places: the newest of the rest fill up, the spread ones first.
        assertEquals(listOf("a", "d", "e", "f", "b"), FollowNow.spread(photos, max = 5).map { it.id })
    }

    @Test
    fun spreadOnOnePlaceStillGivesTheNewestPhotos() {
        val photos = (1..6).map { FollowNow.Photo("p$it", 2.35 + it * 0.001, 48.85, "2026-12-0${it}T10:00") }
        assertEquals(listOf("p6", "p5", "p4", "p3"), FollowNow.spread(photos, max = 4).map { it.id })
    }

    @Test
    fun aLinkOnAnotherAddressIsKeptOnTheServersOwn() {
        val link = FollowLink.parse("https://share.example.com/s/abc123")!!
        val home = FollowLink.home(link, "https://trips.example.org/")
        assertEquals("https://trips.example.org", home.base)
        assertEquals("abc123", home.slug)
        assertEquals("https://trips.example.org/s/abc123", home.url)
        // The same trip through either address is one follow.
        assertEquals(FollowLink.parse("https://trips.example.org/s/abc123")!!.key, home.key)
    }

    @Test
    fun withoutAServerAddressTheLinkStaysAsItIs() {
        val link = FollowLink.parse("https://share.example.com/s/abc123")!!
        assertEquals(link, FollowLink.home(link, null))
        assertEquals(link, FollowLink.home(link, ""))
        assertEquals(link, FollowLink.home(link, "null"))
        // Never to a plain http address or something that is no address.
        assertEquals(link, FollowLink.home(link, "http://trips.example.org"))
        assertEquals(link, FollowLink.home(link, "not an address"))
    }
}
