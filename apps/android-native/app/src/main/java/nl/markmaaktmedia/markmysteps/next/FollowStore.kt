package nl.markmaaktmedia.markmysteps.next

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** One followed trip, as kept on this device (docs/VOLGEN.md section 1). The password of its link is kept apart. */
data class FollowRecord(
    val key: String, val base: String, val slug: String, val url: String,
    val token: String, val tokenAt: Long, val hasPassword: Boolean,
    val title: String, /** The photo on the link that is the cover, not yet the app's id. */ val coverId: String?,
    val startDate: String, val endDate: String, val color: String?,
    val addedAt: Long, val seenCount: Int = 0, val seenTakenAt: String? = null, val notifiedCount: Int = 0,
    val gone: Boolean = false,
    /** The number of photos as last heard (the trip's list, or the hourly check): what the badge counts against. */
    val lastCount: Int = 0,
    /** The saved password does not open the link any more: the trip asks for it again when it is opened. */
    val needsPassword: Boolean = false,
    val ownerId: String = "", val members: String = "[]", val km: Double = 0.0,
    /** The owner's line, thinned (FollowNow.thin), as the trip list's routePath: what the globe draws. */
    val route: String = "[]",
    /** The located stops, small (FollowNow.Place as JSON): the dots on the globe and where they are today. */
    val stops: String = "[]",
    /** When [route] and [stops] were last read: they are read again only after some hours, not on every look. */
    val shapeAt: Long = 0L,
    /** The newest photos (FollowNow.Photo as JSON, newest first): the strip in Nu onderweg and the photos on the globe. */
    val recent: String = "[]",
    /** Photos for the globe, picked from the whole trip: the newest at each of a few different places. */
    val spots: String = "[]",
) {
    fun recentPhotos(): List<FollowNow.Photo> = photos(recent)
    fun spotPhotos(): List<FollowNow.Photo> = photos(spots)

    private fun photos(json: String): List<FollowNow.Photo> = runCatching {
        val a = JSONArray(json)
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            FollowNow.Photo(o.getString("id"), o.optDouble("lon").takeIf { !it.isNaN() }, o.optDouble("lat").takeIf { !it.isNaN() }, o.optString("t"))
        }
    }.getOrDefault(emptyList())

    /** The stops as kept, for the globe and Nu onderweg. */
    fun places(): List<FollowNow.Place> = runCatching {
        val a = JSONArray(stops)
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            FollowNow.Place(o.getString("name"), o.getDouble("lon"), o.getDouble("lat"), o.optString("from"), o.optString("to"),
                o.optString("dayTrip").takeIf { it.length == 10 }, o.optBoolean("child"))
        }
    }.getOrDefault(emptyList())

    fun toJson(): JSONObject = JSONObject().put("key", key).put("base", base).put("slug", slug).put("url", url).put("token", token).put("tokenAt", tokenAt)
        .put("hasPassword", hasPassword).put("title", title).put("coverId", coverId ?: JSONObject.NULL).put("startDate", startDate).put("endDate", endDate)
        .put("color", color ?: JSONObject.NULL).put("addedAt", addedAt).put("seenCount", seenCount).put("seenTakenAt", seenTakenAt ?: JSONObject.NULL)
        .put("notifiedCount", notifiedCount).put("gone", gone).put("lastCount", lastCount).put("needsPassword", needsPassword)
        .put("ownerId", ownerId).put("members", members).put("km", km).put("route", route).put("stops", stops).put("shapeAt", shapeAt).put("recent", recent).put("spots", spots)

    companion object {
        private fun JSONObject.str(k: String): String? = if (isNull(k) || !has(k)) null else optString(k).takeIf { it.isNotBlank() && it != "null" }

        fun fromJson(o: JSONObject) = FollowRecord(
            o.getString("key"), o.getString("base"), o.getString("slug"), o.optString("url"), o.optString("token"), o.optLong("tokenAt"), o.optBoolean("hasPassword"),
            o.optString("title"), o.str("coverId"), o.optString("startDate"), o.optString("endDate"), o.str("color"),
            o.optLong("addedAt"), o.optInt("seenCount"), o.str("seenTakenAt"), o.optInt("notifiedCount"), o.optBoolean("gone"),
            o.optInt("lastCount"), o.optBoolean("needsPassword"), o.optString("ownerId"), o.optString("members", "[]"), o.optDouble("km", 0.0),
            o.optString("route", "[]"), o.optString("stops", "[]"), o.optLong("shapeAt"), o.optString("recent", "[]"), o.optString("spots", "[]"),
        )
    }
}

/**
 * The trips this device follows. They belong to the device, not to an account: signing out and a session that
 * ends leave them (and their photos, PhotoDisk) alone. Kept as JSON in its own preferences file; a link's password
 * is kept next to it the way the app keeps its own refresh token (Api: plain preferences of the app, which only
 * the app can read).
 */
object FollowStore {
    private var prefs: android.content.SharedPreferences? = null
    private var app: Context? = null

    var items by mutableStateOf<List<FollowRecord>>(emptyList())
        private set
    /** The followed trips as the app's own trips (cards, the trip page), newest follow first. */
    var trips by mutableStateOf<List<Trip>>(emptyList())
        private set
    /** Keys of trips that were just taken off: their card folds away first, then they are gone. */
    val leaving = mutableStateListOf<String>()

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        app = context.applicationContext
        val p = context.applicationContext.getSharedPreferences("mms.next.follow", Context.MODE_PRIVATE)
        prefs = p
        items = runCatching {
            val a = JSONArray(p.getString("items", "[]") ?: "[]")
            (0 until a.length()).mapNotNull { runCatching { FollowRecord.fromJson(a.getJSONObject(it)) }.getOrNull() }
        }.getOrDefault(emptyList())
        publish()
    }

    private fun publish() {
        val sorted = items.sortedByDescending { it.addedAt }
        trips = sorted.mapNotNull { runCatching { tripOf(it) }.getOrNull() }
    }

    private fun write() { prefs?.edit()?.putString("items", JSONArray(items.map { it.toJson() }).toString())?.apply(); publish() }

    fun find(key: String): FollowRecord? = items.firstOrNull { it.key == key }

    /** Whether the link of the followed trip or photo [id] waits for its password. */
    fun locked(id: String): Boolean = FollowIds.parse(id)?.let { find(it.first)?.needsPassword } == true

    /** The trip of a followed trip's id ("follow~key"), or null. */
    fun trip(id: String): Trip? = trips.firstOrNull { it.id == id }

    /** The server of the trip followed last: whoever came in through a share link signs in there without typing it. */
    fun lastServer(): String? = items.lastOrNull()?.base?.takeIf { it.isNotBlank() }

    @Synchronized
    fun add(r: FollowRecord) {
        items = items.filter { it.key != r.key } + r
        write()
        app?.let { FollowJob.schedule(it) }
    }

    @Synchronized
    fun update(key: String, change: (FollowRecord) -> FollowRecord) {
        if (items.none { it.key == key }) return
        items = items.map { if (it.key == key) change(it) else it }
        write()
    }

    /** Takes a trip off for good: its record, its password and its photos on this phone. */
    @Synchronized
    fun remove(key: String) {
        items = items.filter { it.key != key }
        prefs?.edit()?.remove("pw.$key")?.apply()
        write()
        PhotoDisk.removeFollow(key)
        Originals.clear()
        TripKeep.forget(FollowIds.tripId(key))
        CardSizePref.set(FollowIds.tripId(key), null)
        app?.let { if (items.isEmpty()) FollowJob.cancel(it) }
        leaving.remove(key)
    }

    /** Takes a trip off with its card folding away first: gone from the list a moment later. */
    fun unfollow(key: String) {
        if (key in leaving) return
        leaving.add(key)
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch { kotlinx.coroutines.delay(420); remove(key) }
    }

    fun password(key: String): String? = prefs?.getString("pw.$key", null)
    fun setPassword(key: String, password: String?) { prefs?.edit()?.apply { if (password.isNullOrEmpty()) remove("pw.$key") else putString("pw.$key", password) }?.apply() }

    /** The one key of this install that stands for who likes on the shared trips (x-reactor), made once. */
    @Synchronized
    fun reactor(): String {
        val p = prefs ?: return java.util.UUID.randomUUID().toString()
        return p.getString("reactor", null) ?: java.util.UUID.randomUUID().toString().also { p.edit().putString("reactor", it).apply() }
    }

    var guestName: String
        get() = prefs?.getString("guestName", "").orEmpty()
        set(v) { prefs?.edit()?.putString("guestName", v.trim())?.apply() }

    /** The system's question about notifications is asked once, after the first follow. */
    /** The timestamp of the clipboard when it was last looked at, so an unchanged clipboard is never read again. */
    var lastClip: Long
        get() = prefs?.getLong("lastClip", 0L) ?: 0L
        set(v) { prefs?.edit()?.putLong("lastClip", v)?.apply() }

    /** Links the clipboard never asks about (again): answered with the cross, or your own, copied in this app. */
    fun dismissedKeys(): Set<String> = prefs?.getStringSet("dismissed", emptySet()).orEmpty().toSet()
    fun dismiss(key: String) { prefs?.edit()?.putStringSet("dismissed", dismissedKeys() + key)?.apply() }

    var askedNotifications: Boolean
        get() = prefs?.getBoolean("askedNotifications", false) == true
        set(v) { prefs?.edit()?.putBoolean("askedNotifications", v)?.apply() }

    /** The trip was opened and its photos counted: what is there now is seen, and its notification goes away. */
    fun markSeen(key: String, count: Int, newestTakenAt: String?) {
        update(key) { it.copy(seenCount = count, seenTakenAt = newestTakenAt ?: it.seenTakenAt, lastCount = count, notifiedCount = maxOf(it.notifiedCount, count)) }
        app?.let { FollowJob.cancelNotice(it, key) }
    }

    /** The number on a card: photos beyond what the trip showed when it was last opened. */
    fun badge(tripId: String): Int {
        val key = FollowIds.parse(tripId)?.first ?: return 0
        val r = find(key) ?: return 0
        return if (r.gone) 0 else FollowRules.badge(r.lastCount, r.seenCount)
    }

    private val palette = listOf(0xE8613C, 0x2BB6A8, 0xD08A2A, 0x7A5BD6, 0xE34B8A, 0x5B8DEF, 0xC9772E, 0x7DA7D9)

    /** The followed trip as the app's own Trip, through the parser of the trip list so every field is read the same way. */
    fun tripOf(r: FollowRecord): Trip {
        val color = r.color?.takeIf { it.startsWith("#") } ?: "#%06X".format(palette[(r.key.hashCode() and 0x7fffffff) % palette.size])
        val o = JSONObject().put("id", FollowIds.tripId(r.key)).put("title", r.title).put("startDate", r.startDate).put("endDate", r.endDate)
            .put("color", color).put("resolvedCoverId", r.coverId?.let { FollowIds.mediaId(r.key, it) } ?: JSONObject.NULL)
            .put("ownerId", r.ownerId).put("members", runCatching { JSONArray(r.members) }.getOrDefault(JSONArray())).put("distanceKm", r.km)
            // The line and the stop dots, as the trip list gives them for your own trips: the guest's globe draws them.
            .put("routePath", runCatching { JSONArray(r.route) }.getOrDefault(JSONArray()))
            .put("stopPoints", JSONArray().also { a -> r.places().filter { !it.child && !FollowNow.isLeg(it.name) }.forEach { a.put(JSONArray().put(it.lon).put(it.lat)) } })
        return Remote.parseTrips(JSONArray().put(o).toString()).first().copy(photos = r.lastCount, shared = false)
    }
}

/** "Als gast": the app without an account, showing only the trips you follow. Kept over restarts. */
object GuestMode {
    private var prefs: android.content.SharedPreferences? = null
    var on by androidx.compose.runtime.mutableStateOf(false); private set
    fun init(context: android.content.Context) {
        prefs = context.getSharedPreferences("mms.next.guest", android.content.Context.MODE_PRIVATE)
        on = prefs?.getBoolean("on", false) == true
    }
    fun start() { on = true; prefs?.edit()?.putBoolean("on", true)?.apply() }
    fun stop() { on = false; prefs?.edit()?.putBoolean("on", false)?.apply() }
}

/**
 * The name a visitor comments under, asked once: the same for every followed trip, kept on this device. The
 * request that needs it waits (on its own thread) for [GuestNameHost] to ask and the answer to come back.
 */
object GuestName {
    var request by mutableStateOf<CompletableDeferred<String?>?>(null)
        private set

    /** The name, asking for it first when there is none yet; null when the question was dismissed. Blocking. */
    fun ensure(): String? {
        FollowStore.guestName.takeIf { it.isNotBlank() }?.let { return it }
        val ask = CompletableDeferred<String?>()
        request = ask
        val name = try {
            kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(5 * 60_000L) { ask.await() } }
        } finally { request = null }
        return name?.trim()?.takeIf { it.isNotBlank() }?.also { FollowStore.guestName = it }
    }

    fun answer(name: String?) { request?.complete(name) }
}
