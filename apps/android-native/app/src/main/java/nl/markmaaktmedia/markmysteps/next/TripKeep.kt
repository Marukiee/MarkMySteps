package nl.markmaaktmedia.markmysteps.next

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * What the server last said about a trip you opened: its photos, its stops and its day stories, kept on the phone. The
 * pictures themselves were already kept (PhotoDisk), but not which of them belong to the trip, so without a good
 * connection a trip you had opened ten times stayed empty (Mark). Now it opens on what it showed last time, and the
 * server's answer takes its place once it is there.
 */
object TripKeep {
    enum class Part { Media, Stops, Notes }

    /** The stops of a trip with the way there and back. */
    class Plan(val stops: List<Stop>, val outbound: Leg?, val back: Leg?)

    /** A trip as it showed last while the app runs, so opening it again has everything in the very first frame. */
    class Opened {
        @Volatile var photos: List<Media>? = null
        @Volatile var plan: Plan? = null
        @Volatile var notes: List<SocialRemote.DayNote>? = null
    }

    private var root: File? = null
    private val opened = ConcurrentHashMap<String, Opened>()

    /** Counts up each time something is thrown away: an answer asked for before that is not kept any more. */
    @Volatile var turn = 0
        private set

    fun init(context: Context) = init(home(context))

    internal fun init(home: File) { root = home }

    private fun home(context: Context) = File(context.noBackupFilesDir, "trips")

    fun opened(tripId: String): Opened = opened.getOrPut(tripId) { Opened() }

    /** An answer that just came in, for the next time the trip opens; not when somebody signed out since it was asked. */
    @Synchronized
    fun show(tripId: String, asked: Int, change: Opened.() -> Unit) { if (asked == turn) opened(tripId).change() }

    /** A followed trip has a folder of its own, outside what signing out empties: it is no part of the account. */
    private fun folder(root: File, tripId: String): File =
        FollowIds.parse(tripId)?.first?.let { File(root, "follow/$it") } ?: File(root, "own/" + safe(tripId))

    /** The server makes up the id; as the name of a folder it can only be letters, digits and a hyphen. */
    private fun safe(id: String) = id.filter { it.isLetterOrDigit() || it == '-' }.ifEmpty { "none" }

    private fun file(tripId: String, part: Part): File? = root?.let { File(folder(it, tripId), part.name.lowercase() + ".json") }

    /** Keeps an answer that could be read. [asked] is the [turn] from before it was asked for. */
    @Synchronized
    fun put(tripId: String, part: Part, raw: String, asked: Int) {
        // Without a server everything is on the phone already.
        if (asked != turn || LocalMode.on) return
        val f = file(tripId, part) ?: return
        runCatching {
            f.parentFile?.mkdirs()
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(raw)
            tmp.renameTo(f)
        }
    }

    @Synchronized
    fun get(tripId: String, part: Part): String? = file(tripId, part)?.takeIf { it.exists() }?.let { f -> runCatching { f.readText() }.getOrNull() }

    @Synchronized
    fun drop(tripId: String, part: Part) { turn++; file(tripId, part)?.delete() }

    /** The story you just wrote with a photo, in the kept list too, so it still stands there after a restart without a connection. */
    @Synchronized
    fun story(tripId: String, mediaId: String, text: String?) {
        val raw = get(tripId, Part.Media) ?: return
        withStory(raw, mediaId, text)?.let { put(tripId, Part.Media, it, turn) }
    }

    internal fun withStory(raw: String, mediaId: String, text: String?): String? = runCatching {
        val a = JSONArray(raw)
        for (i in 0 until a.length()) a.getJSONObject(i).let { if (it.optString("id") == mediaId) it.put("caption", text ?: JSONObject.NULL) }
        a.toString()
    }.getOrNull()

    /** A trip that is gone, or a link that does not let you in any more: nothing of it stays. */
    @Synchronized
    fun forget(tripId: String) {
        turn++
        opened.remove(tripId)
        root?.let { folder(it, tripId).deleteRecursively() }
    }

    /** Your own trips are only those on the list the server just gave; what was kept of another one goes. */
    @Synchronized
    fun only(tripIds: List<String>) {
        val keep = tripIds.map(::safe).toSet()
        root?.let { File(it, "own").listFiles() }?.forEach { if (it.name !in keep) it.deleteRecursively() }
    }

    /** Signing out: everything of the account goes, the trips you follow by a link stay. */
    fun clear(context: Context) = clear(home(context))

    @Synchronized
    internal fun clear(home: File) {
        turn++
        opened.keys.filterNot(FollowIds::isFollow).forEach { opened.remove(it) }
        File(home, "own").deleteRecursively()
    }
}
