package nl.markmaaktmedia.markmysteps.next

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * The app-wide switches of Weergave and Gegevens that the web keeps in its own storage: the navigation bar,
 * the size of the photo cache, how many photos a timeline row holds after a pinch, and whether the hidden
 * developer page is unlocked.
 */
object AppPrefs {
    private var prefs: android.content.SharedPreferences? = null

    /** The bar stays on the trip page too ("Altijd"), instead of sliding away there ("Automatisch"). */
    var navBarAlways by mutableStateOf(false); private set
    /** Megabytes the photos on disk may take; 0 is no limit. 250 as on the web. */
    var photoCacheMb by mutableIntStateOf(250); private set
    /** Photos per row in a timeline, as the last pinch left it. */
    var timelinePerRow by mutableIntStateOf(2); private set
    /** Five taps on the version in Over opened the developer page. */
    var developer by mutableStateOf(false); private set

    fun init(context: Context) {
        val p = context.getSharedPreferences("mms.next.ui", Context.MODE_PRIVATE)
        prefs = p
        navBarAlways = p.getBoolean("navBarAlways", false)
        photoCacheMb = p.getInt("photoCacheMb", 250)
        timelinePerRow = p.getInt("timelinePerRow", 2)
        developer = p.getBoolean("developer", false)
    }

    fun changeNavBarAlways(v: Boolean) { navBarAlways = v; prefs?.edit()?.putBoolean("navBarAlways", v)?.apply() }
    fun changePhotoCacheMb(v: Int) {
        photoCacheMb = v.coerceAtLeast(0)
        prefs?.edit()?.putInt("photoCacheMb", photoCacheMb)?.apply()
        PhotoDisk.trimSoon()
    }
    fun changeTimelinePerRow(v: Int) { timelinePerRow = v; prefs?.edit()?.putInt("timelinePerRow", v)?.apply() }
    fun changeDeveloper(v: Boolean) { developer = v; prefs?.edit()?.putBoolean("developer", v)?.apply() }
}

/**
 * Whether something full screen is open over the app (the photo viewer, the big map, the photo book, the
 * summary). With the navigation bar on "Altijd" it still never lies over those.
 */
object Chrome {
    var immersive by mutableIntStateOf(0); private set

    @Composable
    fun Immersive(on: Boolean = true) {
        DisposableEffect(on) {
            if (on) immersive++
            onDispose { if (on) immersive-- }
        }
    }
}

/** A screen of a new user opened from the developer page as a preview: it changes and sends nothing. */
object ScreenPreview {
    var open by mutableStateOf<String?>(null)
}

/**
 * Photos kept on disk, as the web keeps them in its cache storage: thumbnails, previews and faces you looked at
 * stay on the phone across restarts, so they show at once and without a connection. Originals are big and have a
 * place of their own with a part of the limit (SharpZoom.kt). When the folder grows past the limit in Gegevens, the photos looked at
 * longest ago go first.
 */
object PhotoDisk {
    private var dir: File? = null
    /** Photos of followed trips: a folder per follow, outside the cache that signing out and "Cache leegmaken" empty. */
    private var followDir: File? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var trimQueued = false
    @Volatile private var followTrimQueued = false
    private const val FOLLOW_LIMIT = 300L * 1024 * 1024

    fun init(context: Context) {
        dir = File(context.noBackupFilesDir, "photos").apply { mkdirs() }
        followDir = File(context.noBackupFilesDir, "follow-photos").apply { mkdirs() }
    }

    /** A photo of a followed trip lives in that follow's own folder (its key is in the photo's id). */
    private fun followFolder(key: String): File? {
        val k = (if (key.startsWith(FollowIds.PREFIX)) FollowIds.parse(key.substringBefore('/'))?.first else null) ?: return null
        return followDir?.let { File(it, k).apply { mkdirs() } }
    }

    /** A follow ends: its photos on the phone go with it. */
    fun removeFollow(key: String) { followDir?.let { File(it, key).deleteRecursively() } }

    fun wanted(key: String): Boolean = !key.endsWith("/original") && !key.startsWith("device:")

    private fun file(key: String): File? = if (key.startsWith(FollowIds.PREFIX)) followFolder(key)?.let { File(it, sha1(key)) } else dir?.let { File(it, sha1(key)) }

    private fun sha1(s: String): String = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    fun get(key: String): ByteArray? {
        if (!wanted(key)) return null
        val f = file(key) ?: return null
        if (!f.exists()) return null
        return runCatching { f.readBytes().also { f.setLastModified(System.currentTimeMillis()) } }.getOrNull()
    }

    fun put(key: String, data: ByteArray) {
        if (!wanted(key) || AppPrefs.photoCacheMb == -1) return
        val f = file(key) ?: return
        runCatching {
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeBytes(data)
            tmp.renameTo(f)
        }
        if (key.startsWith(FollowIds.PREFIX)) trimFollowSoon() else trimSoon()
    }

    /** The photos of followed trips stay under their own limit, the ones looked at longest ago going first. */
    private fun trimFollowSoon() {
        if (followTrimQueued) return
        followTrimQueued = true
        scope.launch {
            kotlinx.coroutines.delay(3000)
            followTrimQueued = false
            runCatching {
                val files = (followDir?.walkTopDown()?.filter { it.isFile }?.toList() ?: return@launch).map { Triple(it, it.lastModified(), it.length()) }.sortedBy { it.second }
                var total = files.sumOf { it.third }
                for ((f, _, size) in files) { if (total <= FOLLOW_LIMIT) break; total -= size; f.delete() }
            }
        }
    }

    fun remove(key: String) { file(key)?.delete() }

    fun usedBytes(): Long = dir?.listFiles()?.sumOf { it.length() } ?: 0L

    fun clear() { dir?.listFiles()?.forEach { it.delete() } }

    /** Brings the folder under the limit, a moment after the last photo came in. */
    fun trimSoon() {
        if (trimQueued) return
        trimQueued = true
        scope.launch {
            kotlinx.coroutines.delay(1500)
            trimQueued = false
            trim()
        }
    }

    private fun trim() {
        if (AppPrefs.photoCacheMb <= 0) return
        // The originals take their part of it, never all: after the limit was made smaller they may still be over theirs.
        val limit = (AppPrefs.photoCacheMb.toLong() * 1024 * 1024).let { it - minOf(Originals.usedBytes(), it / 2) }
        // Sorted on a snapshot of the times: photos are written, touched and removed while this runs, and a
        // time that changes in the middle of a sort makes the sort itself fail. A cleanup never takes the app down.
        runCatching {
            val files = (dir?.listFiles() ?: return).map { Triple(it, it.lastModified(), it.length()) }.sortedBy { it.second }
            var total = files.sumOf { it.third }
            for ((f, _, size) in files) {
                if (total <= limit) break
                total -= size
                f.delete()
            }
        }
    }
}

/**
 * Changes made without a connection, kept until there is one, as the web's pendingWrites.ts: the planner's
 * edits (stops added, moved, deleted, nights and transport changed) are queued when the server cannot be
 * reached and replayed in the order they were made, oldest first, once it can again. A rejected change
 * (4xx) is dropped so it cannot block everything behind it; a network failure, a rate limit, a server
 * error or a session that is over stops the run and keeps the rest, and a change a server error keeps
 * failing on is given up after a few runs (SessionRules.replay). Kept on the phone, so it survives a restart.
 *
 * Dry run: writes never leave the phone and are never queued, and the queue is never replayed, so a test
 * can neither send nor lose a real queued change.
 */
object Offline {
    private const val KEY = "queue"
    private var prefs: android.content.SharedPreferences? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()

    /** Changes waiting for a connection. */
    var count by mutableIntStateOf(0); private set
    /** Whether the server answered the last time it was asked. */
    var reachable by mutableStateOf(true); private set
    /** Whether the phone has a connection at all. */
    private var online by mutableStateOf(true)
    /**
     * Whether asking again makes sense for the trip or photo [id]: a followed one is not on your own server, and waits
     * for its password when the link got another one.
     */
    fun canTry(id: String): Boolean = if (FollowIds.isFollow(id)) online && !FollowStore.locked(id) else reachable

    /** The paths the web queues: the planner's writes on a trip's stops. */
    private val queueable = Regex("^/api/trips/[^/]+/stops(/.*)?$")
    // Never a followed trip's request (a trip id like follow~k also fits [^/]+): that is not the user's server to wait for.
    fun queues(method: String, path: String) = method != "GET" && FollowRoutes.mayQueue(path) && queueable.matches(path.substringBefore('?'))

    fun init(context: Context) {
        prefs = context.getSharedPreferences("mms.next.pending", Context.MODE_PRIVATE)
        count = read().length()
        val cm = context.getSystemService(ConnectivityManager::class.java)
        runCatching {
            cm?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    online = true
                    // Without an account there is no server to ask: a connection is all there is to know.
                    if (!Api.signedIn) reachable = true
                    scope.launch { kotlinx.coroutines.delay(800); probe(); flush() }
                }
                override fun onLost(network: Network) { if (cm.activeNetwork == null) { reachable = false; online = false } }
            })
        }
        if (cm?.activeNetwork == null) { reachable = false; online = false }
    }

    private fun read(): JSONArray = runCatching { JSONArray(prefs?.getString(KEY, "[]") ?: "[]") }.getOrDefault(JSONArray())

    private fun write(a: JSONArray) {
        prefs?.edit()?.putString(KEY, a.toString())?.apply()
        count = a.length()
    }

    /** Called by Api for every answer or failure, so the banner knows. */
    fun heard(ok: Boolean) {
        if (reachable != ok) reachable = ok
        if (ok && count > 0) scope.launch { flush() }
    }

    fun enqueue(method: String, path: String, body: String?) {
        if (!FollowRoutes.mayQueue(path)) return
        synchronized(this) {
            val a = read()
            a.put(JSONObject().put("id", java.util.UUID.randomUUID().toString()).put("method", method).put("path", path)
                .put("body", body ?: JSONObject.NULL).put("at", System.currentTimeMillis()))
            write(a)
        }
    }

    /** For the developer page: throw the queue away. */
    fun clear() = synchronized(this) { write(JSONArray()) }

    /** Asks the server something tiny when it was unreachable, so the banner goes as soon as it answers. */
    suspend fun probe() {
        if (reachable || !Api.signedIn) return
        runCatching { Api.get("/api/notifications/count") }
    }

    suspend fun flush() {
        if (Api.dryRun || !Api.signedIn || Api.holding || count == 0) return
        if (!lock.tryLock()) return
        try {
            while (true) {
                val next = synchronized(this) { read().optJSONObject(0) } ?: break
                val body = next.opt("body").takeIf { it is String } as String?
                val outcome = runCatching { Api.replay(next.getString("method"), next.getString("path"), body) }
                val status = (outcome.exceptionOrNull() as? Api.Failure)?.status
                val tries = next.optInt("tries", 0)
                val verdict = SessionRules.replay(outcome.isFailure, status, tries)
                if (verdict == SessionRules.Replay.Keep) {
                    // A server error counts against the change, so one it keeps failing on is given up after a
                    // few runs (SessionRules) instead of blocking every change queued behind it forever.
                    if (status != null && status >= 500) synchronized(this) {
                        val a = read()
                        for (i in 0 until a.length()) a.optJSONObject(i)?.takeIf { it.optString("id") == next.optString("id") }?.put("tries", tries + 1)
                        write(a)
                    }
                    break
                }
                synchronized(this) {
                    val a = read()
                    val rest = JSONArray()
                    for (i in 0 until a.length()) a.optJSONObject(i)?.takeIf { it.optString("id") != next.optString("id") }?.let { rest.put(it) }
                    write(rest)
                }
            }
        } finally {
            lock.unlock()
        }
        if (count == 0) runCatching { Data.load() }
    }
}

/**
 * The last things that went wrong between the app and the server, for the developer page: when, the method,
 * the path without its query, the status and the server's message. Never a token, a password or a body.
 */
object ApiLog {
    private val lines = ArrayDeque<String>()

    fun add(method: String, path: String, status: Int, message: String?) {
        val at = java.time.LocalTime.now().withNano(0)
        val line = "$at $method ${path.substringBefore('?')} ${if (status == 0) "no connection" else status.toString()}${message?.let { ": " + it.take(160) } ?: ""}"
        synchronized(lines) {
            lines.addLast(line)
            while (lines.size > 40) lines.removeFirst()
        }
    }

    fun text(): String = synchronized(lines) { lines.reversed().joinToString("\n") }
}
