package nl.markmaaktmedia.markmysteps.next

import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest

/*
 * Following a shared trip without an account (docs/VOLGEN.md). This file holds only the pure rules, with no
 * Android in them, so they can be tested on the JVM: reading a link, the ids of a followed trip and its photos,
 * which requests of the app a followed trip answers (and that everything else is refused), when a token is old
 * and when a notification is due. FollowStore keeps the follows, FollowBackend answers the requests.
 */

/** A link to a shared trip: where its server is and the slug of the link. */
data class FollowLink(val base: String, val slug: String) {
    /** The link itself, as it is shared. */
    val url: String get() = "$base/s/$slug"
    val key: String get() = FollowIds.key(base, slug)

    companion object {
        private val slugPattern = Regex("[A-Za-z0-9_-]{1,128}")
        private val urlPattern = Regex("(?i)(?:https?|markmysteps)://[^\\s<>\"']+")
        /** Hosts that may be reached without https: only the emulator's view of the Mac and the phone itself, for testing. */
        private val cleartextHosts = setOf("10.0.2.2", "localhost")

        /**
         * The trip link in a text: a link as it is, the app's own `markmysteps://follow?link=<link>` or a link
         * with words around it (as pasted from a message). The first one that is a link to a trip counts; null
         * when there is none (a link to anything else is no link to a trip).
         */
        /**
         * The same link on the server's own lasting address (SERVER_URL, which the share API names): followed there,
         * a trip keeps coming in when the domain of the link itself goes (Mark). The link as it is without one.
         */
        fun home(link: FollowLink, server: String?): FollowLink =
            server?.takeIf { it.isNotBlank() && it != "null" }?.let { parse("${it.trimEnd('/')}/s/${link.slug}") } ?: link

        fun parse(text: String): FollowLink? =
            urlPattern.findAll(text).firstNotNullOfOrNull { one(it.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}')) }

        private fun one(raw: String): FollowLink? {
            val uri = try { URI(raw) } catch (_: Exception) { return null }
            if (uri.scheme?.lowercase() == "markmysteps") {
                if (uri.host?.lowercase() != "follow") return null
                val inner = queryValue(uri.rawQuery, "link") ?: return null
                // The link inside must be a web link itself: never the app's scheme again.
                return if (inner.lowercase().startsWith("http://") || inner.lowercase().startsWith("https://")) web(inner) else null
            }
            return web(raw)
        }

        private fun web(raw: String): FollowLink? {
            val uri = try { URI(raw) } catch (_: Exception) { return null }
            val scheme = uri.scheme?.lowercase() ?: return null
            val host = uri.host?.lowercase() ?: return null
            if (scheme != "https" && !(scheme == "http" && host in cleartextHosts)) return null
            val port = uri.port.takeIf { it != -1 && !(scheme == "https" && it == 443) && !(scheme == "http" && it == 80) }
            val parts = (uri.path ?: "").split('/').filter { it.isNotEmpty() }
            if (parts.size != 2 || parts[0] != "s" || !slugPattern.matches(parts[1])) return null
            return FollowLink("$scheme://$host" + (port?.let { ":$it" } ?: ""), parts[1])
        }

        private fun queryValue(rawQuery: String?, name: String): String? =
            rawQuery?.split('&')?.firstNotNullOfOrNull { pair ->
                val i = pair.indexOf('=')
                if (i > 0 && pair.substring(0, i) == name) runCatching { URLDecoder.decode(pair.substring(i + 1), "UTF-8") }.getOrNull() else null
            }

        /** The key of a followed trip in a `markmysteps://follow?open=<key>` link (a tapped notification); null for anything else. */
        fun openKey(raw: String): String? {
            val uri = try { URI(raw) } catch (_: Exception) { return null }
            if (uri.scheme?.lowercase() != "markmysteps" || uri.host?.lowercase() != "follow") return null
            return queryValue(uri.rawQuery, "open")?.takeIf { FollowIds.validKey(it) }
        }
    }
}

object FollowIds {
    const val PREFIX = "follow~"
    private val keyPattern = Regex("[0-9a-f]{12}")

    /** The first 12 hex characters of SHA-256 of "<base>|<slug>". */
    fun key(base: String, slug: String): String =
        MessageDigest.getInstance("SHA-256").digest("${base.trimEnd('/')}|$slug".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }.take(12)

    fun validKey(key: String) = keyPattern.matches(key)

    fun tripId(key: String) = "$PREFIX$key"
    /** A photo of a followed trip: the app's id for the photo [shareId] of the link. */
    fun mediaId(key: String, shareId: String) = "$PREFIX$key~$shareId"

    fun isFollow(id: String) = id.startsWith(PREFIX)

    /**
     * Whether a path of the app's server line names a followed trip or photo. Any path that holds the prefix
     * counts, valid or not: such a request is answered by the follow backend or refused, and never goes anywhere else.
     */
    fun isFollowPath(path: String) = path.contains(PREFIX)

    /** The key and (for a photo) the photo's id on the link, from a trip id or a photo id; null when it is neither. */
    fun parse(id: String): Pair<String, String?>? {
        if (!id.startsWith(PREFIX)) return null
        val parts = id.removePrefix(PREFIX).split('~', limit = 2)
        if (!validKey(parts[0])) return null
        val media = parts.getOrNull(1)
        if (parts.size == 2 && media.isNullOrEmpty()) return null
        return parts[0] to media
    }

    /** The id on the link of a photo of this follow, from the app's id; null for anything else (another follow's photo, a trip id). */
    fun shareMediaId(key: String, appId: String): String? = parse(appId)?.takeIf { it.first == key }?.second
}

/** What a request of the app means for a followed trip. */
sealed interface FollowRoute {
    val key: String
    data class Trip(override val key: String) : FollowRoute
    data class Stops(override val key: String) : FollowRoute
    data class Media(override val key: String) : FollowRoute
    data class Route(override val key: String) : FollowRoute
    data class Days(override val key: String) : FollowRoute
    data class Notes(override val key: String) : FollowRoute
    data class Comments(override val key: String) : FollowRoute
    data class Reactions(override val key: String) : FollowRoute
    data class AddMediaComment(override val key: String, val mediaId: String) : FollowRoute
    data class AddDayComment(override val key: String, val day: String) : FollowRoute
    data class MediaReaction(override val key: String, val mediaId: String) : FollowRoute
    data class CommentReaction(override val key: String, val commentId: String) : FollowRoute
    data class VideoUrl(override val key: String, val mediaId: String) : FollowRoute
    /** Everything else: refused on the phone. */
    data object Blocked : FollowRoute { override val key: String = "" }
}

/** A photo or video file of a followed trip, asked as bytes. */
data class FollowFile(val key: String, val mediaId: String, val size: String, val video: Boolean)

object FollowRoutes {
    private val dayPattern = Regex("\\d{4}-\\d{2}-\\d{2}")
    private val commentPattern = Regex("[A-Za-z0-9-]{1,64}")
    private val sizes = setOf("thumbnail", "preview", "original")

    /**
     * Which request of the app a followed trip answers. [path] is the app's own path ("/api/trips/follow~k/stops").
     * Only the requests listed in docs/VOLGEN.md are known; every other request that names a followed trip or
     * photo is [FollowRoute.Blocked], whatever its method. A photo id of another follow in the path is blocked too.
     */
    fun decide(method: String, path: String): FollowRoute {
        val parts = path.substringBefore('?').removePrefix("/api").trim('/').split('/')
        if (parts.size >= 3 && parts[0] == "media" && parts[2] == "video-url" && parts.size == 3 && method == "GET") {
            val (key, media) = FollowIds.parse(parts[1]) ?: return FollowRoute.Blocked
            return if (media != null) FollowRoute.VideoUrl(key, media) else FollowRoute.Blocked
        }
        if (parts.size < 2 || parts[0] != "trips") return FollowRoute.Blocked
        val key = FollowIds.parse(parts[1])?.takeIf { it.second == null }?.first ?: return FollowRoute.Blocked
        fun media(i: Int) = FollowIds.shareMediaId(key, parts[i])
        return when {
            parts.size == 2 && method == "GET" -> FollowRoute.Trip(key)
            parts.size == 3 && method == "GET" -> when (parts[2]) {
                "stops" -> FollowRoute.Stops(key)
                "media" -> FollowRoute.Media(key)
                "route" -> FollowRoute.Route(key)
                "days" -> FollowRoute.Days(key)
                "notes" -> FollowRoute.Notes(key)
                "comments" -> FollowRoute.Comments(key)
                "reactions" -> FollowRoute.Reactions(key)
                else -> FollowRoute.Blocked
            }
            parts.size == 5 && parts[2] == "media" && parts[4] == "comments" && method == "POST" ->
                media(3)?.let { FollowRoute.AddMediaComment(key, it) } ?: FollowRoute.Blocked
            parts.size == 5 && parts[2] == "days" && parts[4] == "comments" && method == "POST" ->
                if (dayPattern.matches(parts[3])) FollowRoute.AddDayComment(key, parts[3]) else FollowRoute.Blocked
            parts.size == 5 && parts[2] == "media" && parts[4] == "reaction" && method == "PUT" ->
                media(3)?.let { FollowRoute.MediaReaction(key, it) } ?: FollowRoute.Blocked
            parts.size == 5 && parts[2] == "comments" && parts[4] == "reaction" && method == "PUT" ->
                if (commentPattern.matches(parts[3])) FollowRoute.CommentReaction(key, parts[3]) else FollowRoute.Blocked
            else -> FollowRoute.Blocked
        }
    }

    /**
     * The file a photo address of the app asks for ("/api/media/follow~k~id/thumbnail?size=preview"), or null when
     * the address is none (then nothing is fetched at all).
     */
    fun file(path: String): FollowFile? {
        val parts = path.substringBefore('?').removePrefix("/api").trim('/').split('/')
        if (parts.size != 3 || parts[0] != "media" || parts[2] != "thumbnail") return null
        val (key, media) = FollowIds.parse(parts[1]) ?: return null
        if (media == null) return null
        val size = path.substringAfter('?', "").split('&').firstOrNull { it.startsWith("size=") }?.removePrefix("size=") ?: "thumbnail"
        return if (size in sizes) FollowFile(key, media, size, video = false) else null
    }

    /** Whether a request of the app may be put in the queue for later: never one of a followed trip. */
    fun mayQueue(path: String) = !FollowIds.isFollowPath(path)
}

/** The clipboard rules (docs/VOLGEN.md 10.3). */
object FollowClip {
    /** The clipboard is only read when it changed since the last look (its description's timestamp differs). */
    fun changed(stamp: Long, last: Long) = stamp != 0L && stamp != last

    /** The trip link on the clipboard to ask about, or null: no link, already followed, or answered "Niet nu". */
    fun candidate(text: String?, followed: Set<String>, dismissed: Set<String>): FollowLink? {
        val link = FollowLink.parse(text ?: return null) ?: return null
        return link.takeIf { it.key !in followed && it.key !in dismissed }
    }

    /** What the sign-in page read, kept so the home does not read the same clipboard again (one system notice). */
    private var read: Pair<Long, String>? = null

    /**
     * The clipboard's text when it changed since the home last looked, or null. Read at most once per clipboard: the
     * sign-in page and the home share it. Only once the window has focus (Android gives nothing before).
     */
    fun text(context: android.content.Context): Pair<Long, String>? {
        val cm = context.getSystemService(android.content.ClipboardManager::class.java) ?: return null
        val stamp = runCatching { cm.primaryClipDescription?.timestamp }.getOrNull() ?: return null
        if (!changed(stamp, FollowStore.lastClip)) return null
        read?.takeIf { it.first == stamp }?.let { return it }
        val text = runCatching { cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString() }.getOrNull() ?: return null
        return (stamp to text).also { read = it }
    }
}

/** When the share token is renewed, and the notification rule. */
object FollowRules {
    const val TOKEN_DAYS = 6L

    /** A token older than 6 days (it lives 7) is renewed before it is used. */
    fun tokenStale(tokenAtMs: Long, nowMs: Long) = nowMs - tokenAtMs > TOKEN_DAYS * 24 * 3600 * 1000

    /** What to tell about a followed trip: [announce] new photos (0 is nothing), and the count to keep as told. */
    data class Notice(val announce: Int, val notifiedAfter: Int)

    /**
     * A notification is due when there are more photos than were told and than were seen on opening the trip. The
     * number is what is new to you: the photos beyond the larger of the two counts. Afterwards the count is
     * kept as told; when photos went away it is lowered too, so the next new ones are told again.
     */
    fun notice(count: Int, seenCount: Int, notifiedCount: Int): Notice =
        if (count > notifiedCount && count > seenCount) Notice(count - maxOf(seenCount, notifiedCount), count)
        else Notice(0, minOf(notifiedCount, count))

    /** The "<n> nieuw" badge of a card: photos beyond what was there when the trip was last opened. */
    fun badge(count: Int, seenCount: Int) = maxOf(0, count - seenCount)
}

/**
 * Where a followed trip is today and how its line is kept small. The place is chosen exactly as the share page
 * does (SharePage.tsx nowPlace), so the app and the web never name a different town on the same day.
 */
object FollowNow {
    /** One located stop as kept with a followed trip: dates as yyyy-mm-dd, [child] for a day trip from a stop. */
    data class Place(val name: String, val lon: Double, val lat: Double, val from: String, val to: String, val dayTrip: String? = null, val child: Boolean = false)

    /** The travel legs of a trip, not places (Api.kt LegNames). */
    private val legs = setOf("Heenreis", "Terugreis", "Heenvlucht", "Terugvlucht")

    fun isLeg(name: String) = name in legs

    /** Today's day trip, else the place they sleep tonight, else the last place they reached. */
    fun place(stops: List<Place>, today: java.time.LocalDate): Place? {
        val day = today.toString()
        val located = stops.filter { it.name !in legs }
        return located.firstOrNull { it.child && (it.dayTrip ?: it.from) == day }
            ?: located.firstOrNull { !it.child && it.from <= day && day < it.to }
            ?: located.lastOrNull { !it.child && it.from <= day }
    }

    /** Which day of the trip today is and how many it has, only while it is on. */
    fun day(start: java.time.LocalDate, end: java.time.LocalDate, today: java.time.LocalDate): Pair<Int, Int>? =
        if (today.isBefore(start) || today.isAfter(end)) null
        else (java.time.temporal.ChronoUnit.DAYS.between(start, today) + 1).toInt() to (java.time.temporal.ChronoUnit.DAYS.between(start, end) + 1).toInt()

    /** One of the newest photos of a followed trip as kept with it; where it was taken, if known. */
    data class Photo(val id: String, val lon: Double?, val lat: Double?, val takenAt: String)

    /**
     * Up to [max] photos for the globe, newest first, each a fair way from the ones already picked, so they stand at
     * different places of the trip instead of on top of each other. The way is a quarter of the trip's size (at
     * least 0.4 degrees): on a globe framing the whole trip, photos closer than that cover each other. Photos without
     * a place are left out.
     */
    fun spread(photos: List<Photo>, max: Int = 3, apart: Double? = null): List<Photo> {
        val placed = photos.filter { it.lon != null && it.lat != null }
        if (placed.isEmpty()) return emptyList()
        val span = kotlin.math.max(placed.maxOf { it.lon!! } - placed.minOf { it.lon!! }, placed.maxOf { it.lat!! } - placed.minOf { it.lat!! })
        val gap = apart ?: kotlin.math.max(0.4, span / 4)
        val picked = mutableListOf<Photo>()
        val newest = placed.sortedByDescending { it.takenAt }
        for (p in newest) {
            if (picked.all { q -> kotlin.math.hypot(q.lon!! - p.lon!!, q.lat!! - p.lat!!) >= gap }) picked += p
            if (picked.size == max) break
        }
        // Fewer places than photos asked for (a trip to one place): the newest of the rest, so it still shows a few.
        if (picked.size < max) picked += newest.filter { it !in picked }.take(max - picked.size)
        return picked
    }

    /** At most [max] points of a line, evenly picked with both ends kept: plenty for the globe, small to keep. */
    fun thin(points: List<LonLat>, max: Int): List<LonLat> {
        if (points.size <= max || max < 2) return points
        val step = (points.size - 1).toDouble() / (max - 1)
        return (0 until max).map { points[kotlin.math.round(it * step).toInt().coerceAtMost(points.lastIndex)] }
    }
}
