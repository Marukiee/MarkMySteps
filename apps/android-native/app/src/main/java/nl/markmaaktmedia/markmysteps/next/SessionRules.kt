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
     * Whose a token is: the server and the account id in it, "https://example.org|id"; null without a readable token. The
     * points and changes kept when the server ended a session belong to that (Api.sessionOver).
     */
    fun owner(base: String, token: String?): String? {
        val part = token?.split('.')?.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        val json = runCatching { String(java.util.Base64.getUrlDecoder().decode(part.trimEnd('='))) }.getOrNull() ?: return null
        val sub = Regex("\"sub\"\\s*:\\s*\"?([^\",}]+)").find(json)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return base.trimEnd('/') + "|" + sub
    }

    /**
     * Whether what waited from an ended session may go out with the account signed in now. The same server is the same
     * with or without "www." and in capitals: signing in may take either (Api.firstCall).
     */
    fun keepsHeld(held: String?, now: String?): Boolean = held != null && now != null && '|' in held && plain(held) == plain(now)

    /** [owner] with its server in one way of writing it; the account is left as it is. */
    private fun plain(owner: String): String {
        val at = owner.lastIndexOf('|').takeIf { it >= 0 } ?: return owner
        return owner.substring(0, at).trimEnd('/').lowercase(java.util.Locale.ROOT).replaceFirst("://www.", "://") + owner.substring(at)
    }

    /** Whether an answer to the first call says there is no MarkMySteps at that address: none at all, or a page that knows no such call. */
    fun noServerThere(status: Int): Boolean = status == 0 || status == 404 || status == 405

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
     * The same server name with "www." put in front or taken off, for a sign-in whose typed address cannot be reached
     * or has no MarkMySteps on it: "example.org" and "www.example.org" are then both fine to type. Null for a
     * number address, localhost or a name without a dot, where that means nothing.
     */
    fun otherBase(base: String): String? {
        val scheme = base.substringBefore("://", "").ifEmpty { return null }
        val rest = base.substringAfter("://")
        if (rest.startsWith("[")) return null
        val host = rest.substringBefore('/').substringBefore(':')
        if ('.' !in host || host.all { it.isDigit() || it == '.' }) return null
        val other = if (host.startsWith("www.", ignoreCase = true)) host.substring(4) else "www.$host"
        if ('.' !in other) return null
        return "$scheme://$other${rest.removePrefix(host)}"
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


/**
 * Weather (Open-Meteo) and place names (Photon), asked through your own server first (Mark): the phone then only
 * talks to your server, which keeps the answers, so the places and days of a trip do not go to third parties and
 * nothing is asked twice. When the server does not answer (down, an older version) the address is asked directly.
 */
object Relay {
    val routes = listOf(
        "https://api.open-meteo.com/v1/forecast" to "/api/proxy/weather/forecast",
        "https://archive-api.open-meteo.com/v1/archive" to "/api/proxy/weather/archive",
        "https://photon.komoot.io/api/" to "/api/proxy/places/search",
        "https://photon.komoot.io/reverse" to "/api/proxy/places/reverse",
    )

    /** The answer's text; throws an IOException when neither your server nor the service answered. Blocking. */
    fun text(url: String, timeoutMs: Int = 8_000, own: Boolean = true): String {
        // [own] false: a followed trip's places and weather are asked directly, never through your own server.
        if (own) Api.viaServer(url)?.let { return it }
        val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        try {
            c.connectTimeout = timeoutMs; c.readTimeout = timeoutMs
            c.setRequestProperty("Accept", "application/json")
            if (c.responseCode !in 200..299) throw java.io.IOException("${java.net.URL(url).host} ${c.responseCode}")
            return c.inputStream.bufferedReader().readText()
        } finally { c.disconnect() }
    }
}
