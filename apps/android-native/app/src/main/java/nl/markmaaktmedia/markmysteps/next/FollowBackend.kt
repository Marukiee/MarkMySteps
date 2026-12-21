package nl.markmaaktmedia.markmysteps.next

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * The server line of a followed trip (docs/VOLGEN.md section 3), as LocalBackend is the one of the phone alone.
 * Api.request, Api.bytes and Api.stream hand every path that names a followed trip or photo (FollowIds.isFollowPath)
 * to this object, which asks the link's own public API (`<base>/api/share/<slug>/...`, header x-share-token) and
 * puts the answer in the shape the app reads. What it does not know it refuses with a Failure of its own: such a
 * request never goes to the user's own server, never to LocalBackend and never into the offline queue.
 */
object FollowBackend {
    private fun fail(status: Int, text: String): Nothing = throw Api.Failure(text, status)
    private fun blocked(): Nothing = fail(403, Lang.text(R.string.follow_blocked))
    private fun unreachable(): Nothing = fail(0, Lang.text(R.string.common_unreachable))

    private class Reply(val code: Int, val text: String)

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** One call to a link's API. IOException when the server cannot be reached. */
    private fun raw(base: String, slug: String, sub: String, method: String = "GET", token: String? = null, body: String? = null, reactor: Boolean = false): Reply {
        val c = URL("$base/api/share/$slug$sub").openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 15_000; c.readTimeout = 30_000
            c.setRequestProperty("Accept", "application/json")
            token?.let { c.setRequestProperty("x-share-token", it) }
            if (reactor) c.setRequestProperty("x-reactor", FollowStore.reactor())
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            return Reply(code, stream?.bufferedReader()?.readText().orEmpty())
        } finally { c.disconnect() }
    }

    private fun message(reply: Reply): String =
        runCatching { JSONObject(reply.text).optString("message") }.getOrNull()?.takeIf { it.isNotBlank() } ?: Lang.text(R.string.common_server_gave, reply.code)

    // ---- Sessions ----------------------------------------------------------------------------------------

    /**
     * A new token for a follow: silently, with the saved password when the link has one. A link that is gone (404)
     * is marked so; a password that no longer fits makes the trip ask for it again when it is opened. [usedToken]
     * is the token the caller found stale: when another request already renewed it, that one is used.
     */
    @Synchronized
    private fun renew(key: String, usedToken: String?): FollowRecord {
        val r = FollowStore.find(key) ?: fail(404, Lang.text(R.string.follow_gone))
        if (usedToken != null && r.token != usedToken && r.token.isNotBlank() && !FollowRules.tokenStale(r.tokenAt, System.currentTimeMillis())) return r
        val password = if (r.hasPassword) FollowStore.password(key) else null
        if (r.hasPassword && password == null) {
            FollowStore.update(key) { it.copy(needsPassword = true) }
            fail(401, Lang.text(R.string.follow_wrong_password))
        }
        val reply = try { raw(r.base, r.slug, "/session", "POST", body = JSONObject().apply { password?.let { put("password", it) } }.toString()) } catch (_: java.io.IOException) { unreachable() }
        return when {
            reply.code in 200..299 -> {
                val token = JSONObject(reply.text).getString("token")
                FollowStore.update(key) { it.copy(token = token, tokenAt = System.currentTimeMillis(), needsPassword = false, gone = false) }
                FollowStore.find(key) ?: r
            }
            reply.code == 404 -> { FollowStore.update(key) { it.copy(gone = true) }; fail(404, Lang.text(R.string.follow_gone)) }
            // Another password now, or one where there was none. The kept one goes: sent along with every photo that asked,
            // it used up the ten tries the server gives and locked the link for everybody who follows it.
            reply.code == 401 -> {
                FollowStore.setPassword(key, null)
                FollowStore.update(key) { it.copy(needsPassword = true, hasPassword = true) }
                fail(401, Lang.text(R.string.follow_wrong_password))
            }
            r.hasPassword && reply.code == 403 -> { FollowStore.update(key) { it.copy(needsPassword = true) }; fail(401, Lang.text(R.string.follow_wrong_password)) }
            else -> fail(reply.code, message(reply))
        }
    }

    /** The follow with a token that is good now. */
    private fun fresh(key: String): FollowRecord {
        val r = FollowStore.find(key) ?: fail(404, Lang.text(R.string.follow_gone))
        return if (r.needsPassword || r.token.isBlank() || FollowRules.tokenStale(r.tokenAt, System.currentTimeMillis())) renew(key, r.token) else r
    }

    /** A request to a follow's API with its token; one renewal and a second try on a 401. The body of the answer. */
    private fun call(key: String, sub: String, method: String = "GET", body: String? = null, reactor: Boolean = false): String {
        var r = fresh(key)
        for (attempt in 0..1) {
            val reply = try { raw(r.base, r.slug, sub, method, r.token, body, reactor) } catch (_: java.io.IOException) { unreachable() }
            if (reply.code == 401 && attempt == 0) { r = renew(key, r.token); continue }
            if (reply.code !in 200..299) fail(reply.code, message(reply))
            return reply.text
        }
        unreachable()
    }

    // ---- The answers --------------------------------------------------------------------------------------

    /** One request of the app for a followed trip. */
    fun handle(method: String, path: String, body: String?): String {
        val route = FollowRoutes.decide(method, path)
        if (route is FollowRoute.Blocked) blocked()
        if (FollowStore.find(route.key) == null) fail(404, Lang.text(R.string.follow_gone))
        val key = route.key
        val b = body?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()
        return when (route) {
            is FollowRoute.Trip -> {
                val o = JSONObject(call(key, "/trip"))
                val updated = applyTrip(FollowStore.find(key)!!, o)
                FollowStore.update(key) { updated }
                tripJson(updated).toString()
            }
            is FollowRoute.Stops -> mapStops(key, JSONArray(call(key, "/stops"))).toString()
            is FollowRoute.Media -> {
                val list = mapMedia(key, JSONArray(call(key, "/media")))
                FollowStore.update(key) { it.copy(lastCount = list.length()) }
                list.toString()
            }
            is FollowRoute.Route -> call(key, "/route")
            is FollowRoute.Days -> days(JSONArray(call(key, "/media"))).toString()
            is FollowRoute.Notes -> call(key, "/notes")
            is FollowRoute.Comments -> mapComments(key, JSONArray(call(key, "/comments"))).toString()
            is FollowRoute.Reactions -> mapReactions(key, JSONObject(call(key, "/reactions", reactor = true))).toString()
            is FollowRoute.AddMediaComment -> mapComment(key, JSONObject(call(key, "/media/${route.mediaId}/comments", "POST", commentBody(b), reactor = true))).toString()
            is FollowRoute.AddDayComment -> mapComment(key, JSONObject(call(key, "/days/${route.day}/comments", "POST", commentBody(b), reactor = true))).toString()
            is FollowRoute.MediaReaction -> { call(key, "/media/${route.mediaId}/reaction", "PUT", reactionBody(b), reactor = true); "{}" }
            is FollowRoute.CommentReaction -> { call(key, "/comments/${route.commentId}/reaction", "PUT", reactionBody(b), reactor = true); "{}" }
            is FollowRoute.VideoUrl -> JSONObject().put("url", videoUrl(key, route.mediaId)).toString()
            FollowRoute.Blocked -> blocked()
        }
    }

    /**
     * A like as the share API takes it: the kind, and the name this visitor last commented under when the device
     * remembers one. A like never asks for a name; without one it stays out of the body.
     */
    private fun reactionBody(b: JSONObject): String {
        val o = JSONObject().put("kind", b.opt("kind") ?: JSONObject.NULL)
        FollowStore.guestName.takeIf { it.isNotBlank() }?.let { o.put("name", it.take(60)) }
        return o.toString()
    }

    /** The comment as the share API takes it: the visitor's name (asked once) and the words. */
    private fun commentBody(b: JSONObject): String {
        val name = GuestName.ensure() ?: fail(428, Lang.text(R.string.follow_name_needed))
        return JSONObject().put("name", name.take(60)).put("body", b.optString("body")).toString()
    }

    /** The address that plays a video of a followed trip (the token in the query, as the share page does). */
    private fun videoUrl(key: String, shareId: String): String {
        val r = fresh(key)
        return "${r.base}/api/share/${r.slug}/media/${enc(shareId)}/video?t=${enc(r.token)}"
    }

    /** For the viewer: the playable address of the video with this app id. Blocking. */
    fun videoUrlOf(appId: String): String {
        val (key, media) = FollowIds.parse(appId) ?: blocked()
        return videoUrl(key, media ?: blocked())
    }

    /** A photo's bytes, or null (also for everything that is no photo address of a followed trip). Blocking. */
    fun bytes(path: String, opened: ((HttpURLConnection) -> Unit)? = null, step: ((Int, Int) -> Boolean)? = null): ByteArray? = file(path, opened) { c -> c.inputStream.use { it.readSteps(c.contentLength, step) } }

    /** A file read as a stream (the original of a photo to save), or null. Blocking. */
    fun <T> stream(path: String, block: (HttpURLConnection) -> T): T? = file(path, null, block)

    private fun <T> file(path: String, opened: ((HttpURLConnection) -> Unit)?, block: (HttpURLConnection) -> T): T? {
        val f = FollowRoutes.file(path) ?: return null
        var r = FollowStore.find(f.key)?.takeIf { !it.gone } ?: return null
        for (attempt in 0..1) {
            if (r.needsPassword || r.token.isBlank() || FollowRules.tokenStale(r.tokenAt, System.currentTimeMillis())) r = runCatching { renew(f.key, r.token) }.getOrNull() ?: return null
            val c = try {
                (URL("${r.base}/api/share/${r.slug}/media/${enc(f.mediaId)}/thumbnail?size=${f.size}&t=${enc(r.token)}").openConnection() as HttpURLConnection)
            } catch (_: java.io.IOException) { return null }
            try {
                c.connectTimeout = 15_000; c.readTimeout = 60_000
                opened?.invoke(c)
                val code = c.responseCode
                if (code == 401 && attempt == 0) { r = runCatching { renew(f.key, r.token) }.getOrNull() ?: return null; continue }
                return if (code in 200..299) block(c) else null
            } catch (_: java.io.IOException) { return null } finally { c.disconnect() }
        }
        return null
    }

    // ---- Following and checking, for the screens and the hourly job ----------------------------------------

    class Info(val title: String, val hasPassword: Boolean, val server: String? = null)

    /** What a link says before anything is kept: its trip's title and whether it has a password. 404 is [Api.Failure] "gone". */
    suspend fun info(link: FollowLink): Info = withContext(Dispatchers.IO) {
        val reply = try { raw(link.base, link.slug, "/info") } catch (_: java.io.IOException) { unreachable() }
        when {
            reply.code in 200..299 -> JSONObject(reply.text).let { Info(it.optString("title"), it.optBoolean("hasPassword"), it.optString("server")) }
            reply.code == 404 -> fail(404, Lang.text(R.string.follow_gone))
            else -> fail(reply.code, message(reply))
        }
    }

    /** Starts following: a session (with the password when the link has one), the trip, and the record. Wrong password: [Api.Failure] 401. */
    suspend fun follow(link: FollowLink, hasPassword: Boolean, password: String?): FollowRecord = withContext(Dispatchers.IO) {
        val session = try { raw(link.base, link.slug, "/session", "POST", body = JSONObject().apply { if (hasPassword && !password.isNullOrEmpty()) put("password", password) }.toString()) } catch (_: java.io.IOException) { unreachable() }
        when {
            session.code in 200..299 -> Unit
            session.code == 404 -> fail(404, Lang.text(R.string.follow_gone))
            hasPassword && (session.code == 401 || session.code == 403) -> fail(401, Lang.text(R.string.follow_wrong_password))
            else -> fail(session.code, message(session))
        }
        val token = JSONObject(session.text).getString("token")
        // Kept on the server's own lasting address, not the link's: following goes on if that domain ever goes.
        val home = FollowLink.home(link, JSONObject(session.text).optString("server"))
        val trip = try { raw(home.base, home.slug, "/trip", token = token) } catch (_: java.io.IOException) { unreachable() }
        if (trip.code !in 200..299) fail(trip.code, message(trip))
        val now = System.currentTimeMillis()
        val base = FollowRecord(home.key, home.base, home.slug, home.url, token, now, hasPassword, "", null, "", "", null, now)
        val record = applyTrip(base, JSONObject(trip.text)).let { it.copy(seenCount = it.lastCount, notifiedCount = it.lastCount) }
        FollowStore.setPassword(home.key, if (hasPassword) password else null)
        FollowStore.add(record)
        record
    }

    /** A followed trip whose link wants its password again: a new session with it, and the password kept. */
    suspend fun unlock(key: String, password: String): FollowRecord = withContext(Dispatchers.IO) {
        val r = FollowStore.find(key) ?: fail(404, Lang.text(R.string.follow_gone))
        val reply = try { raw(r.base, r.slug, "/session", "POST", body = JSONObject().put("password", password).toString()) } catch (_: java.io.IOException) { unreachable() }
        when {
            reply.code in 200..299 -> Unit
            reply.code == 404 -> { FollowStore.update(key) { it.copy(gone = true) }; fail(404, Lang.text(R.string.follow_gone)) }
            reply.code == 401 || reply.code == 403 -> fail(401, Lang.text(R.string.follow_wrong_password))
            else -> fail(reply.code, message(reply))
        }
        val token = JSONObject(reply.text).getString("token")
        FollowStore.setPassword(key, password)
        FollowStore.update(key) { it.copy(token = token, tokenAt = System.currentTimeMillis(), needsPassword = false, gone = false) }
        FollowStore.find(key)!!
    }

    /** A followed trip read again (title, cover, photo count), when the home page shows it; failures change nothing. */
    suspend fun refresh(key: String) = withContext(Dispatchers.IO) {
        val before = FollowStore.find(key)?.lastCount
        runCatching { handle("GET", "/api/trips/${FollowIds.tripId(key)}", null) }
        runCatching { latestCount(key) }.getOrNull()?.let { c -> FollowStore.update(key) { it.copy(lastCount = c) } }
        // The line and the stops for the globe and Nu onderweg: when missing, or every few hours while the trip goes on.
        val r = FollowStore.find(key)
        // Also straight away when photos came in (the strip shows the new ones) or are missing (a follow from before
        // they were kept).
        val grew = before != null && r != null && r.lastCount != before
        if (r != null && (grew || System.currentTimeMillis() - r.shapeAt > ShapeEvery || ((r.recent == "[]" || r.spots == "[]") && r.lastCount > 0))) runCatching { shape(key) }
    }

    private const val ShapeEvery = 4 * 60 * 60 * 1000L

    /** Reads the owner's line (thinned) and the located stops of a followed trip and keeps them with it. Blocking. */
    private fun shape(key: String) {
        val lines = mutableListOf<List<LonLat>>()
        val features = JSONObject(call(key, "/route")).optJSONArray("features") ?: JSONArray()
        for (i in 0 until features.length()) {
            val g = features.getJSONObject(i).optJSONObject("geometry") ?: continue
            val c = g.optJSONArray("coordinates") ?: continue
            val parts = when (g.optString("type")) {
                "LineString" -> listOf(c)
                "MultiLineString" -> (0 until c.length()).map { c.getJSONArray(it) }
                else -> emptyList()
            }
            for (line in parts) {
                val pts = (0 until line.length()).map { line.getJSONArray(it).let { p -> p.getDouble(0) to p.getDouble(1) } }
                if (pts.size >= 2) lines += pts
            }
        }
        // About six hundred points in all, however many pieces the line has.
        val each = (600 / lines.size.coerceAtLeast(1)).coerceAtLeast(12)
        val route = JSONArray()
        for (pts in lines) route.put(JSONArray().also { a -> FollowNow.thin(pts, each).forEach { (x, y) -> a.put(JSONArray().put(Math.round(x * 1e5) / 1e5).put(Math.round(y * 1e5) / 1e5)) } })
        val raw = JSONArray(call(key, "/stops"))
        val stops = JSONArray()
        for (i in 0 until raw.length()) {
            val s = raw.getJSONObject(i)
            if (s.isNull("latitude") || s.isNull("longitude")) continue
            stops.put(
                JSONObject().put("name", s.optString("name")).put("lon", s.getDouble("longitude")).put("lat", s.getDouble("latitude"))
                    .put("from", s.optString("arrivalDate").take(10)).put("to", s.optString("departureDate").take(10))
                    .put("dayTrip", if (s.isNull("dayTripDate")) "" else s.optString("dayTripDate").take(10))
                    .put("child", !s.isNull("parentStopId") && s.optString("parentStopId").isNotBlank()),
            )
        }
        // The twelve newest photos, with where they were taken.
        val media = JSONArray(call(key, "/media"))
        val all = (0 until media.length()).map { media.getJSONObject(it) }.sortedByDescending { it.optString("takenAt") }
        fun photo(m: JSONObject) = FollowNow.Photo(
            m.getString("id"), m.optDouble("longitude").takeIf { !m.isNull("longitude") && !it.isNaN() }, m.optDouble("latitude").takeIf { !m.isNull("latitude") && !it.isNaN() }, m.optString("takenAt"),
        )
        fun json(list: List<FollowNow.Photo>) = JSONArray().also { a ->
            list.forEach { p -> a.put(JSONObject().put("id", p.id).put("t", p.takenAt).put("lon", p.lon ?: JSONObject.NULL).put("lat", p.lat ?: JSONObject.NULL)) }
        }
        val recent = json(all.take(12).map(::photo))
        // For the globe the whole trip, not only today's photos (all taken at one place): the newest at four places.
        val spots = json(FollowNow.spread(all.filter { it.optString("assetType", "IMAGE") == "IMAGE" }.map(::photo), max = 4))
        FollowStore.update(key) { it.copy(route = route.toString(), stops = stops.toString(), recent = recent.toString(), spots = spots.toString(), shapeAt = System.currentTimeMillis()) }
    }

    /** How many photos the trip has now: /latest, or on an older server (404) the list counted. Blocking. */
    fun latestCount(key: String): Int {
        val answer = try { call(key, "/latest") } catch (e: Api.Failure) {
            if (e.status != 404) throw e
            return JSONArray(call(key, "/media")).length()
        }
        return JSONObject(answer).optInt("count")
    }

    // ---- Shapes -------------------------------------------------------------------------------------------

    /** The record updated from the answer of GET /trip. */
    private fun applyTrip(r: FollowRecord, o: JSONObject): FollowRecord {
        val members = o.optJSONArray("members") ?: JSONArray()
        val mapped = JSONArray()
        var owner = r.ownerId
        for (i in 0 until members.length()) {
            val m = members.getJSONObject(i)
            if (m.optString("role") == "OWNER") owner = m.optString("userId")
            // No avatar: the pictures of people live on their own server, and the app must not ask its own for them.
            mapped.put(JSONObject().put("userId", m.optString("userId")).put("role", m.optString("role")).put("canTrack", false)
                .put("user", JSONObject().put("displayName", m.optJSONObject("user")?.optString("displayName").orEmpty()).put("username", "").put("hasAvatar", false)))
        }
        fun str(k: String) = if (o.isNull(k)) null else o.optString(k).takeIf { it.isNotBlank() }
        val stats = o.optJSONObject("stats")
        return r.copy(
            title = str("title") ?: r.title, startDate = (str("startDate") ?: r.startDate).take(10), endDate = (str("endDate") ?: r.endDate).take(10),
            color = str("color")?.takeIf { it.startsWith("#") } ?: r.color, coverId = str("resolvedCoverId"),
            ownerId = owner, members = mapped.toString(), km = stats?.optDouble("distanceKm", r.km) ?: r.km,
            lastCount = stats?.optInt("photoCount", r.lastCount) ?: r.lastCount, gone = false,
        )
    }

    /** The trip as GET /api/trips/<id> gives it, the shape of one entry of the trip list. */
    private fun tripJson(r: FollowRecord): JSONObject {
        return JSONObject().put("id", FollowIds.tripId(r.key)).put("title", r.title).put("startDate", r.startDate).put("endDate", r.endDate)
            .put("color", r.color ?: JSONObject.NULL).put("resolvedCoverId", r.coverId?.let { FollowIds.mediaId(r.key, it) } ?: JSONObject.NULL)
            .put("ownerId", r.ownerId).put("members", runCatching { JSONArray(r.members) }.getOrDefault(JSONArray())).put("distanceKm", r.km)
    }

    private fun mapMedia(key: String, a: JSONArray): JSONArray {
        val out = JSONArray()
        for (i in 0 until a.length()) out.put(JSONObject(a.getJSONObject(i).toString()).also { it.put("id", FollowIds.mediaId(key, it.getString("id"))) })
        return out
    }

    private fun mapStops(key: String, a: JSONArray): JSONArray {
        val out = JSONArray()
        for (i in 0 until a.length()) out.put(JSONObject(a.getJSONObject(i).toString()).also { s ->
            if (!s.isNull("coverMediaId") && s.has("coverMediaId")) s.put("coverMediaId", FollowIds.mediaId(key, s.getString("coverMediaId")))
        })
        return out
    }

    private fun mapComment(key: String, c: JSONObject): JSONObject = JSONObject(c.toString()).also {
        if (!it.isNull("mediaId") && it.has("mediaId")) it.put("mediaId", FollowIds.mediaId(key, it.getString("mediaId")))
        it.put("canDelete", false)
    }

    private fun mapComments(key: String, a: JSONArray): JSONArray {
        val out = JSONArray()
        for (i in 0 until a.length()) out.put(mapComment(key, a.getJSONObject(i)))
        return out
    }

    private fun mapTarget(key: String, t: String) = if (t.startsWith("c:")) t else FollowIds.mediaId(key, t)

    private fun mapReactions(key: String, o: JSONObject): JSONObject {
        val counts = JSONArray()
        o.optJSONArray("counts")?.let { a -> for (i in 0 until a.length()) counts.put(JSONObject(a.getJSONObject(i).toString()).also { c -> c.put("target", mapTarget(key, c.getString("target"))) }) }
        val mine = JSONObject()
        o.optJSONObject("mine")?.let { m -> m.keys().forEach { k -> mine.put(mapTarget(key, k), m.get(k)) } }
        val names = JSONObject()
        o.optJSONObject("names")?.let { m -> m.keys().forEach { k -> names.put(mapTarget(key, k), m.get(k)) } }
        return JSONObject().put("counts", counts).put("mine", mine).put("names", names)
    }

    /** The days that have photos, worked out from the photos: [{day, points, photos}]. */
    private fun days(media: JSONArray): JSONArray {
        val perDay = java.util.TreeMap<String, Int>()
        for (i in 0 until media.length()) {
            val o = media.getJSONObject(i)
            val day = runCatching { PhotoDay.of(o.getString("takenAt"), o.optString("takenAtLocal").takeIf { !o.isNull("takenAtLocal") }).toString() }.getOrNull() ?: continue
            perDay[day] = (perDay[day] ?: 0) + 1
        }
        val out = JSONArray()
        perDay.forEach { (d, n) -> out.put(JSONObject().put("day", d).put("points", 0).put("photos", n)) }
        return out
    }
}

/**
 * About every hour, also without an account: asks every followed trip how many photos it has (GET /latest, on an
 * older server the photo list) and tells when there are new ones (FollowRules.notice). Tapping the notification
 * opens the app on that trip.
 */
class FollowJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters): Boolean {
        Api.init(applicationContext)
        FollowStore.init(applicationContext)
        if (FollowStore.items.isEmpty()) return false
        scope.launch {
            runCatching { check(applicationContext) }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true

    private fun check(context: Context) {
        for (r in FollowStore.items.filter { !it.gone }) {
            val count = runCatching { FollowBackend.latestCount(r.key) }.getOrNull() ?: continue
            val now = FollowStore.find(r.key) ?: continue
            val notice = FollowRules.notice(count, now.seenCount, now.notifiedCount)
            FollowStore.update(r.key) { it.copy(lastCount = count, notifiedCount = notice.notifiedAfter) }
            if (notice.announce > 0) announce(context, now, notice.announce)
        }
    }

    private fun announce(context: Context, r: FollowRecord, n: Int) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, Lang.text(R.string.follow_channel), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context, noticeId(r.key),
            Intent(Intent.ACTION_VIEW, Uri.parse("markmysteps://follow?open=${r.key}"), context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = Lang.plural(R.plurals.follow_new_photos, n, n)
        nm.notify(noticeId(r.key), Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_stat_compass)
            .setContentTitle(r.title).setContentText(text).setContentIntent(open).setAutoCancel(true).build())
    }

    companion object {
        private const val ID = 42
        private const val CHANNEL = "follow"
        private fun noticeId(key: String) = ("follow$key").hashCode()

        /** Every hour, once there is a follow; scheduling again leaves a job that is already waiting alone. */
        fun schedule(context: Context) {
            val js = context.getSystemService(JobScheduler::class.java)
            if (js.getPendingJob(ID) != null) return
            js.schedule(JobInfo.Builder(ID, ComponentName(context, FollowJob::class.java))
                .setPeriodic(60 * 60_000L).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build())
        }

        fun cancel(context: Context) { context.getSystemService(JobScheduler::class.java).cancel(ID) }

        /** The trip was opened: its notification is no longer needed. */
        fun cancelNotice(context: Context, key: String) { context.getSystemService(NotificationManager::class.java).cancel(noticeId(key)) }
    }
}
