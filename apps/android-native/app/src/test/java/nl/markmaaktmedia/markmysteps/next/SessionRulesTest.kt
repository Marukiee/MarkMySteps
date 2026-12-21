package nl.markmaaktmedia.markmysteps.next

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionRulesTest {
    @Test
    fun onlyAServerThatTurnsTheRefreshDownEndsTheSession() {
        assertEquals(false, SessionRules.refreshFailed(401))
        assertEquals(false, SessionRules.refreshFailed(403))
        assertEquals(false, SessionRules.refreshFailed(400))
        // No connection, server trouble, a captive portal: not a verdict on the session.
        assertNull(SessionRules.refreshFailed(0))
        assertNull(SessionRules.refreshFailed(null))
        assertNull(SessionRules.refreshFailed(502))
        assertNull(SessionRules.refreshFailed(503))
    }

    @Test
    fun aQueuedChangeIsKeptWhenTheSessionIsOver() {
        assertEquals(SessionRules.Replay.Keep, SessionRules.replay(failed = true, status = 401, tries = 0))
    }

    @Test
    fun aQueuedChangeWaitsForTheNetworkAndForABusyServer() {
        assertEquals(SessionRules.Replay.Keep, SessionRules.replay(true, 0, 0))
        assertEquals(SessionRules.Replay.Keep, SessionRules.replay(true, null, 0))
        assertEquals(SessionRules.Replay.Keep, SessionRules.replay(true, 429, 0))
        assertEquals(SessionRules.Replay.Keep, SessionRules.replay(true, 500, 0))
    }

    @Test
    fun aChangeTheServerKeepsFailingOnStopsBlockingTheRest() {
        assertEquals(SessionRules.Replay.Keep, SessionRules.replay(true, 500, SessionRules.MAX_SERVER_TRIES - 2))
        assertEquals(SessionRules.Replay.Drop, SessionRules.replay(true, 500, SessionRules.MAX_SERVER_TRIES - 1))
    }

    @Test
    fun aRejectedChangeIsDroppedAndASentOneIsDone() {
        assertEquals(SessionRules.Replay.Drop, SessionRules.replay(true, 400, 0))
        assertEquals(SessionRules.Replay.Drop, SessionRules.replay(true, 404, 0))
        assertEquals(SessionRules.Replay.Done, SessionRules.replay(false, null, 0))
    }

    @Test
    fun aServerNameThatStartsWithHttpStillGetsHttps() {
        assertEquals("https://httpbin.example.org", SessionRules.serverBase("httpbin.example.org"))
        assertEquals("https://http-server.example", SessionRules.serverBase(" http-server.example/ "))
        assertEquals("https://my.server", SessionRules.serverBase("https://my.server/"))
        assertEquals("http://192.168.1.2:3000", SessionRules.serverBase("http://192.168.1.2:3000"))
    }

    @Test
    fun aServerNameIsAlsoTriedWithOrWithoutWww() {
        assertEquals("https://www.example.org", SessionRules.otherBase("https://example.org"))
        assertEquals("https://example.org", SessionRules.otherBase("https://www.example.org"))
        assertEquals("https://example.org", SessionRules.otherBase("https://WWW.example.org"))
        assertEquals("http://www.example.org:3000/mms", SessionRules.otherBase("http://example.org:3000/mms"))
        assertEquals(null, SessionRules.otherBase("http://192.168.1.2:3000"))
        assertEquals(null, SessionRules.otherBase("http://localhost:3921"))
        assertEquals(null, SessionRules.otherBase("http://[::1]:3000"))
        assertEquals(null, SessionRules.otherBase("https://www.com"))
        assertEquals(null, SessionRules.otherBase("example.org"))
    }

    @Test
    fun aTrackBatchTheServerWillNeverTakeIsDropped() {
        assertEquals(true, SessionRules.dropTrackBatch(403))
        assertEquals(true, SessionRules.dropTrackBatch(404))
        assertEquals(true, SessionRules.dropTrackBatch(400))
        assertEquals(false, SessionRules.dropTrackBatch(401))
        assertEquals(false, SessionRules.dropTrackBatch(408))
        assertEquals(false, SessionRules.dropTrackBatch(429))
        assertEquals(false, SessionRules.dropTrackBatch(0))
        assertEquals(false, SessionRules.dropTrackBatch(503))
    }
}

class TrackBatchesTest {
    @Test
    fun pointsGoToTheTripTheyWereRecordedFor() {
        // Trip A's points still waiting when trip B started: A's go to A first, B's after.
        assertEquals("A" to 0..1, TrackBatches.next(listOf("A", "A", "B"), fallback = "B", max = 400))
    }

    @Test
    fun oldPointsWithoutATripUseTheTripTheBufferWasFor() {
        assertEquals("A" to 0..2, TrackBatches.next(listOf(null, null, null), fallback = "A", max = 400))
        assertEquals("A" to 0..1, TrackBatches.next(listOf(null, "A", "B"), fallback = "A", max = 400))
    }

    @Test
    fun aBatchIsAtMostTheMaximum() {
        assertEquals("A" to 0..1, TrackBatches.next(listOf("A", "A", "A"), fallback = null, max = 2))
    }

    @Test
    fun nothingWaitingOrNoTripMeansNoBatch() {
        assertNull(TrackBatches.next(emptyList(), fallback = "A", max = 400))
        assertNull(TrackBatches.next(listOf(null), fallback = null, max = 400))
    }
}

class TailRuleTest {
    @Test
    fun atAStopTheTailRunsIntoTheHeadInsteadOfHanging() {
        var tail = 4.0
        val head = 10.0
        repeat(10) { tail = TailRule.next(tail, head, trail = 6.0, waiting = true, sweep = 1.0) }
        assertEquals(10.0, tail, 1e-9)
    }

    @Test
    fun leavingTheStopTheTailGrowsOutOfItAgain() {
        // Head moved 2 degrees on from the stop where the tail ended up.
        assertEquals(10.0, TailRule.next(10.0, 12.0, trail = 6.0, waiting = false, sweep = 1.0), 1e-9)
        // Once a full trail ahead, the tail follows at that distance.
        assertEquals(11.0, TailRule.next(10.0, 17.0, trail = 6.0, waiting = false, sweep = 1.0), 1e-9)
    }

    @Test
    fun theTailIsNeverAheadOfTheHead() {
        assertEquals(3.0, TailRule.next(5.0, 3.0, trail = 6.0, waiting = false, sweep = 1.0), 1e-9)
    }

    private fun token(payload: String) = "x." + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(payload.toByteArray()) + ".y"

    @Test
    fun theOwnerOfATokenIsItsServerAndAccount() {
        assertEquals("https://example.org|u-1", SessionRules.owner("https://example.org/", token("""{"sub":"u-1","email":"a@b.c"}""")))
        assertEquals("https://example.org|42", SessionRules.owner("https://example.org", token("""{"sub": 42}""")))
        assertNull(SessionRules.owner("https://example.org", null))
        assertNull(SessionRules.owner("https://example.org", "not-a-token"))
        assertNull(SessionRules.owner("https://example.org", token("""{"email":"a@b.c"}""")))
    }

    @Test
    fun keptPointsGoOutOnlyWithTheSameAccount() {
        assertEquals(true, SessionRules.keepsHeld("https://example.org|u-1", "https://example.org|u-1"))
        assertEquals(false, SessionRules.keepsHeld("https://example.org|u-1", "https://example.org|u-2"))
        assertEquals(false, SessionRules.keepsHeld("https://example.org|u-1", "https://other.org|u-1"))
        assertEquals(false, SessionRules.keepsHeld("?", "https://example.org|u-1"))
        assertEquals(false, SessionRules.keepsHeld(null, "https://example.org|u-1"))
        // The same server typed another way: with "www.", in capitals, with a slash behind it.
        assertEquals(true, SessionRules.keepsHeld("https://example.org|u-1", "https://www.example.org|u-1"))
        assertEquals(true, SessionRules.keepsHeld("https://WWW.Example.org/|u-1", "https://example.org|u-1"))
        assertEquals(false, SessionRules.keepsHeld("https://www.example.org|u-1", "https://example.org|u-2"))
        assertEquals(false, SessionRules.keepsHeld("https://www.example.org|U-1", "https://example.org|u-1"))
        assertEquals(false, SessionRules.keepsHeld("?", "?"))
    }

    @Test fun `an address without MarkMySteps is told from one that answers`() {
        listOf(0, 404, 405).forEach { assertEquals(true, SessionRules.noServerThere(it)) }
        listOf(400, 401, 403, 429, 500).forEach { assertEquals(false, SessionRules.noServerThere(it)) }
    }
}
