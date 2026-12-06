package nl.markmaaktmedia.markmysteps.next

/**
 * The small decisions that keep a flaky connection from costing work, kept apart so they can be tested on
 * their own: when a session is really over, what happens to a queued change that fails, and how a typed
 * server name becomes an address.
 */
object SessionRules {
    /** A queued change the server answers with an error this many times in a row is given up. */
    const val MAX_SERVER_TRIES = 5

    /**
     * What a failed refresh call means. `false`: the server turned the refresh token down, the session is
     * over. `null`: nothing is known (no connection, a server having a bad minute, a captive portal); the
     * session stays and the request counts as unreachable. Signing out on those threw away the offline queue
     * and the unsent route points of everybody in a tunnel.
     */
    fun refreshFailed(status: Int?): Boolean? = if (status == 400 || status == 401 || status == 403) false else null

    enum class Replay { Done, Keep, Drop }

    /**
     * What to do with a queued change after trying it. Kept (stop the run, try later): no connection, a
     * rate limit, a server error, and a session that is over (the change is fine; it goes out after signing
     * in again). Dropped: a change the server rejected (4xx), and one a server error keeps failing on, so it
     * cannot block everything queued behind it for good.
     */
    fun replay(failed: Boolean, status: Int?, tries: Int): Replay = when {
        !failed -> Replay.Done
        status == null || status == 0 || status == 401 || status == 408 || status == 429 -> Replay.Keep
        status >= 500 -> if (tries + 1 >= MAX_SERVER_TRIES) Replay.Drop else Replay.Keep
        else -> Replay.Drop
    }

    /**
     * The address for a typed server name: https unless a scheme was typed. "httpbin.example.org" starts with
     * "http" but has no scheme, and used to become an address without one that crashed the sign-in.
     */
    fun serverBase(typed: String): String {
        val t = typed.trim().trimEnd('/')
        return if (t.startsWith("https://") || t.startsWith("http://")) t else "https://$t"
    }

    /**
     * Whether a batch of route points the server refused can be thrown away: a trip that is gone (404), one
     * this person may not track (403) or a batch it cannot read (400) never takes it, and keeping it at the
     * head of the buffer blocked every later point. A session that is over, a rate limit, a timeout or a
     * server error are kept for the next try.
     */
    fun dropTrackBatch(status: Int): Boolean = status in 400..499 && status != 401 && status != 408 && status != 429
}

/**
 * Which waiting route points go out together. Every point carries the trip it was recorded for, so points of
 * a trip that were still waiting when another trip started are sent to their own trip and never to the new
 * one. Points from before that field existed use the trip the buffer was kept for.
 */
object TrackBatches {
    /** The trip of the first waiting point and the run of points after it for that same trip, at most [max]. */
    fun next(trips: List<String?>, fallback: String?, max: Int): Pair<String, IntRange>? {
        if (trips.isEmpty()) return null
        val trip = trips[0] ?: fallback ?: return null
        var end = 0
        while (end + 1 < trips.size && end + 1 < max && (trips[end + 1] ?: fallback) == trip) end++
        return trip to 0..end
    }
}
