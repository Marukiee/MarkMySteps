package nl.markmaaktmedia.markmysteps.next

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * The test app's line to a real MarkMySteps server: sign in, then read the
 * trips, their stops and their photos. It only ever reads; nothing is
 * written back. The tokens stay in this app's own storage on the phone.
 */
/** A spot rounded to about a kilometre: all a town name or the day's weather needs, so the exact place where
 *  someone stood never leaves the phone for an outside service. */
internal fun coarse(v: Double): String = "%.2f".format(java.util.Locale.ROOT, v)

object Api {
    private const val PREFS = "mms.next"
    var base: String = ""
        private set
    private var access: String? = null
    private var refresh: String? = null
    private lateinit var prefs: android.content.SharedPreferences
    private var app: Context? = null

    fun init(context: Context) {
        app = context.applicationContext
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        base = prefs.getString("base", "") ?: ""
        access = prefs.getString("access", null)
        refresh = prefs.getString("refresh", null)
    }

    val signedIn: Boolean get() = access != null && base.isNotEmpty()

    /**
     * Another server, from the settings: kept for the sign-in page, which the caller opens after signing out. The
     * tokens of the old server are dropped first, so they can never be sent to the new one.
     */
    fun setServer(url: String) {
        access = null; refresh = null
        base = url.trim().trimEnd('/')
        save()
    }

    fun remember(key: String, value: String) = prefs.edit().putString("cache.$key", value).apply()
    fun recall(key: String): String? = prefs.getString("cache.$key", null)

    /**
     * Signing out ends the session everywhere: the server forgets the refresh token, tracking stops and its points
     * and log go, the offline queue and every cached answer are cleared, and nothing of this account is left for the
     * next one (or sent with its token).
     */
    fun signOut() {
        prefs.edit().remove("held").apply()
        val oldRefresh = refresh
        val oldBase = base
        if (oldRefresh != null && oldBase.startsWith("https://") && !dryRun) Thread {
            runCatching {
                val c = (URL("$oldBase/api/auth/logout").openConnection() as HttpURLConnection)
                c.requestMethod = "POST"; c.connectTimeout = 8_000; c.readTimeout = 8_000; c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(JSONObject().put("refreshToken", oldRefresh).toString().toByteArray()) }
                c.responseCode; c.disconnect()
            }
        }.start()
        forget(keepUnsent = false)
    }

    /**
     * The server turned the session down (its refresh token is no good any more): signed out as by hand, except for what
     * this account had not sent yet. The waiting route points and planner changes stay, with whose they are: signing in
     * again to that account sends them, another account makes them go first (settleHeld). Signing out by hand, or
     * starting without a server, throws them away as before. They used to go at once (quality report, 23 nov).
     */
    fun sessionOver() {
        // Ended twice before a new sign-in: the first time knew whose they are.
        if (!prefs.contains("held")) prefs.edit().putString("held", SessionRules.owner(base, access) ?: "?").apply()
        forget(keepUnsent = true)
    }

    /** What the last account sent or kept: what goes on any sign-out; with [keepUnsent] the points and queue stay. */
    private fun forget(keepUnsent: Boolean) {
        access = null; refresh = null
        prefs.edit().apply {
            remove("access"); remove("refresh")
            prefs.all.keys.filter { it.startsWith("cache.") }.forEach { remove(it) }
        }.apply()
        Photos.clear()
        app?.let { c ->
            TripKeep.clear(c)
            // The notifications check looks for an account itself, so it can stay for when this one is back.
            if (!keepUnsent) { dropHeld(c); NotifyJob.cancel(c) }
            java.io.File(c.cacheDir, "shared").deleteRecursively()
        }
        ViewerApi.reset()
    }

    /** What was kept for an account that is not coming back: its points and changes, the photos linked from the phone, what it was told about. */
    private fun dropHeld(c: Context) {
        Tracker.wipe(c); Offline.clear()
        listOf("mms.next.notify", "mms.next.device").forEach { c.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().apply() }
    }

    /** Whether points and changes wait for the account whose session ended: they go nowhere until [settleHeld] knows who signed in. */
    val holding: Boolean get() = prefs.contains("held")

    private fun save() {
        prefs.edit().putString("base", base).putString("access", access).putString("refresh", refresh).apply()
    }

    class Failure(message: String, val status: Int = 0) : Exception(message)

    /** What signing in answered: done, or a second step with an authenticator code. */
    sealed interface Login {
        data object Done : Login
        data class NeedsCode(val mfaToken: String) : Login
    }

    /**
     * A screen of a new user opened as a preview from the developer page: signing in or up is refused on the
     * phone, before anything is sent or the server is changed.
     */
    @Volatile var previewing = false

    /** Whether the signed-in account still waits for an admin: its token says so ("pending"). */
    val pending: Boolean get() = access?.let { token ->
        runCatching {
            val part = token.split('.')[1]
            JSONObject(String(android.util.Base64.decode(part, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING))).optBoolean("pending")
        }.getOrDefault(false)
    } ?: false

    /**
     * Asks the server for an account (POST /api/auth/register: email, username, displayName, password). The first
     * account of a server is approved at once, the rest wait for an admin. Never sent in a dry run or a preview.
     */
    suspend fun register(server: String, email: String, username: String, displayName: String, password: String): String = withContext(Dispatchers.IO) {
        if (previewing || dryRun) {
            android.util.Log.i("MmsDryRun", "POST /api/auth/register {email,username,displayName,password}")
            throw Failure(Lang.text(R.string.auth_preview_note), -1)
        }
        val body = JSONObject().put("email", email.trim()).put("username", username.trim()).put("displayName", displayName.trim()).put("password", password)
        val answer = JSONObject(firstCall(server, "/api/auth/register", body.toString()))
        tokens(answer)
        answer.optString("status", "PENDING")
    }

    /** A waiting account asks where it stands (GET /api/auth/status): PENDING, APPROVED or REJECTED, and whether it was just approved. */
    suspend fun approval(): Pair<String, Boolean> = withContext(Dispatchers.IO) {
        val o = JSONObject(request("GET", "/api/auth/status"))
        o.optString("status") to o.optBoolean("justApproved")
    }

    /** Approved: a fresh token without "pending", so the rest of the server opens. */
    suspend fun upgrade(): Boolean = withContext(Dispatchers.IO) { renewOutcome() == true }

    suspend fun login(server: String, identifier: String, password: String): Login = withContext(Dispatchers.IO) {
        if (previewing) throw Failure(Lang.text(R.string.auth_preview_note), -1)
        val body = JSONObject().put("identifier", identifier.trim()).put("password", password)
        val answer = JSONObject(firstCall(server, "/api/auth/login", body.toString()))
        if (answer.optBoolean("mfaRequired")) return@withContext Login.NeedsCode(answer.getString("mfaToken"))
        tokens(answer)
        Login.Done
    }

    /**
     * The first call to a typed server (signing in, a new account). When that address cannot be reached or has no
     * MarkMySteps on it (404 or 405), the same name with or without "www." is tried once (SessionRules.otherBase), so
     * nobody has to know which of the two to type. The address that answered is the one kept.
     */
    private fun firstCall(typed: String, path: String, body: String): String {
        val typedBase = SessionRules.serverBase(typed)
        base = typedBase
        try {
            return request("POST", path, body, auth = false)
        } catch (first: Failure) {
            if (!SessionRules.noServerThere(first.status)) throw first
            base = SessionRules.otherBase(typedBase) ?: throw first
            try {
                return request("POST", path, body, auth = false)
            } catch (second: Failure) {
                // No server there either: the error of what was typed. A real answer (a wrong password): that one.
                if (SessionRules.noServerThere(second.status)) { base = typedBase; throw first }
                throw second
            }
        }
    }

    suspend fun loginCode(mfaToken: String, code: String) = withContext(Dispatchers.IO) {
        if (previewing) throw Failure(Lang.text(R.string.auth_preview_note), -1)
        val body = JSONObject().put("mfaToken", mfaToken).put("code", code.trim())
        tokens(JSONObject(request("POST", "/api/auth/login/mfa", body.toString(), auth = false)))
    }

    private fun tokens(o: JSONObject) {
        access = o.getString("accessToken")
        refresh = o.getString("refreshToken")
        save()
        settleHeld()
    }

    /**
     * Signed in after the server had ended the session: the points and changes that waited go out when this is the same
     * account on the same server, and are thrown away when it is not, before anything of the new account is sent.
     */
    private fun settleHeld() {
        val held = prefs.getString("held", null) ?: return
        val same = SessionRules.keepsHeld(held, SessionRules.owner(base, access))
        // Another account: gone before anything may be sent again (holding).
        if (!same) app?.let(::dropHeld)
        prefs.edit().remove("held").apply()
        if (same) {
            Tracker.flush()
            kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch { Offline.flush() }
        }
    }

    /**
     * Signs in with a refresh token from the old app (OldApp.kt): only over https, and only kept when the server
     * accepts it; otherwise everything is put back as it was and the sign-in page shows as usual.
     */
    /** true: signed in; false: the server turned the token down (it is no good any more); null: the server could
     *  not be reached, so the old sign-in is kept to try again on the next start. */
    fun adopt(server: String, refreshToken: String): Boolean? {
        if (!server.startsWith("https://") || signedIn) return false
        base = server.trimEnd('/')
        refresh = refreshToken
        access = null
        return try {
            when (renewOutcome()) {
                true -> true
                false -> { refresh = null; save(); false }
                null -> null
            }
        } catch (_: Exception) { access = null; refresh = null; save(); null }
    }

    private val renewing = Any()

    /** One refresh at a time: requests that found the token expired together wait for the first refresh and
     *  use its new token, instead of each starting a session of its own. */
    private fun renew(): Boolean = renewOutcome() == true

    /**
     * true: a fresh token. false: the server turned the refresh token down, the session is over. null: nothing
     * is known (no connection, server trouble, an answer that was no answer), so the session stays and the
     * request that needed it counts as unreachable instead of as a sign-out (SessionRules.refreshFailed).
     */
    private fun renewOutcome(): Boolean? {
        val before = access
        synchronized(renewing) {
            if (access != null && access != before) return true
            val r = refresh ?: return false
            return try {
                tokens(JSONObject(request("POST", "/api/auth/refresh", JSONObject().put("refreshToken", r).toString(), auth = false)))
                true
            } catch (e: Failure) {
                SessionRules.refreshFailed(e.status)
            } catch (_: org.json.JSONException) {
                // A 200 that is not a token (a captive portal's page): nothing learned about the session.
                null
            }
        }
    }

    private fun open(method: String, path: String, auth: Boolean): HttpURLConnection {
        // Last line of defence: a followed trip's path never goes to the user's own server, whoever asks.
        if (FollowIds.isFollowPath(path)) throw Failure(Lang.text(R.string.follow_blocked), 403)
        return openChecked(method, path, auth)
    }

    private fun openChecked(method: String, path: String, auth: Boolean): HttpURLConnection =
        (URL(base + path).openConnection() as HttpURLConnection).apply {
            setMethod(this, method)
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("Accept", "application/json")
            if (auth) access?.let { setRequestProperty("Authorization", "Bearer $it") }
        }

    /** HttpURLConnection refuses PATCH; set it on the underlying field, as OkHttp-less apps do. */
    private fun setMethod(c: HttpURLConnection, method: String) {
        try { c.requestMethod = method } catch (_: java.net.ProtocolException) {
            runCatching {
                val f = HttpURLConnection::class.java.getDeclaredField("method"); f.isAccessible = true; f.set(c, method)
            }.onFailure {
                // On Android the real connection is wrapped; reach it through "delegate" when present.
                val d = c.javaClass.getDeclaredField("delegate").apply { isAccessible = true }.get(c) as HttpURLConnection
                val f = HttpURLConnection::class.java.getDeclaredField("method"); f.isAccessible = true; f.set(d, method)
            }
        }
    }

    /** "Doorgaan zonder server": from now on the app's server is the phone itself (Local.kt). */
    fun startLocal() {
        if (holding) { app?.let(::dropHeld); prefs.edit().remove("held").apply() }
        base = LocalMode.BASE
        access = LocalMode.BASE
        refresh = null
        save()
    }

    private fun request(method: String, path: String, body: String? = null, auth: Boolean = true, retried: Boolean = false): String {
        // A followed trip (follow~ in the path) is answered by its own backend or refused there: before anything else,
        // so it never reaches LocalBackend or the user's own server.
        if (FollowIds.isFollowPath(path)) return FollowBackend.handle(method, path, body)
        if (base == LocalMode.BASE) return LocalBackend.handle(method, path, body)
        // Opened inside the handling below: a server address that is no address (a MalformedURLException is
        // an IOException) is "unreachable" for the page, not a crash of the app.
        val c = try { open(method, path, auth) } catch (e: java.io.IOException) {
            ApiLog.add(method, path, 0, e.javaClass.simpleName)
            throw Failure(Lang.text(R.string.common_unreachable))
        }
        try {
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = c.responseCode
            Offline.heard(true)
            if (code == 401 && auth && !retried) {
                when (renewOutcome()) {
                    true -> return request(method, path, body, auth, retried = true)
                    // The refresh could not be made: the session may be fine, the connection is not.
                    null -> throw java.io.IOException("refresh unreachable")
                    false -> Unit
                }
            }
            if (code !in 200..299) {
                val text = c.errorStream?.bufferedReader()?.readText().orEmpty()
                val message = runCatching { JSONObject(text).optString("message") }.getOrNull()?.takeIf { it.isNotBlank() }
                ApiLog.add(method, path, code, message)
                throw Failure(message ?: Lang.text(R.string.common_server_gave, code), code)
            }
            return c.inputStream.bufferedReader().readText()
        } catch (e: java.io.IOException) {
            Offline.heard(false)
            ApiLog.add(method, path, 0, e.javaClass.simpleName)
            throw Failure(Lang.text(R.string.common_unreachable))
        } finally {
            c.disconnect()
        }
    }

    suspend fun get(path: String): String = withContext(Dispatchers.IO) { request("GET", path) }

    /** A weather or place address answered by your own server (Relay); null when it should be asked directly. */
    fun viaServer(url: String): String? {
        if (!signedIn || base == LocalMode.BASE) return null
        val (upstream, relay) = Relay.routes.firstOrNull { url.startsWith(it.first + "?") } ?: return null
        return try { request("GET", relay + url.removePrefix(upstream)) } catch (_: Failure) { null }
    }

    /** A change the user made themselves (a reaction, a comment): sent as it is, nothing else. */
    /**
     * Test mode: started with `--ez dryRun true`, every write is answered here and never leaves the phone, so a
     * test can tap delete, reorder or rename on real data without changing anything. Lives until the app stops.
     */
    @Volatile var dryRun = false

    suspend fun send(method: String, path: String, body: JSONObject? = null): String = withContext(Dispatchers.IO) {
        if (dryRun && method != "GET") {
            // Only the names of the fields: a body can hold a password, a code or a key, and logcat is no place for them.
            android.util.Log.i("MmsDryRun", "$method ${path.substringBefore('?')} ${body?.keys()?.asSequence()?.toList()?.joinToString(",", "{", "}") ?: ""}")
            return@withContext "{}"
        }
        try {
            request(method, path, body?.toString())
        } catch (e: Failure) {
            // No connection: a planner change waits on the phone and goes out once the server is back (AppCore.kt).
            // Never one of a followed trip: that is not the user's server to wait for.
            if (e.status != 0 || FollowIds.isFollowPath(path) || !Offline.queues(method, path)) throw e
            Offline.enqueue(method, path, body?.toString())
            "{}"
        }
    }

    /** A queued change going out at last; never queued again, and never sent in a dry run. */
    suspend fun replay(method: String, path: String, body: String?): String = withContext(Dispatchers.IO) {
        if (dryRun) return@withContext "{}"
        if (FollowIds.isFollowPath(path)) throw Failure(Lang.text(R.string.follow_blocked), 403)
        request(method, path, body)
    }

    /**
     * A file sent as the multipart field [field], as the web's FormData does (a profile photo, a Polarsteps zip,
     * a GPX track). In test mode nothing is opened at all: only the path and the size are logged.
     */
    suspend fun upload(path: String, field: String, filename: String, mime: String, data: ByteArray): String = withContext(Dispatchers.IO) {
        if (FollowIds.isFollowPath(path)) throw Failure(Lang.text(R.string.follow_blocked), 403)
        if (dryRun) {
            android.util.Log.i("MmsDryRun", "POST ${path.substringBefore('?')} [file ${data.size} bytes]")
            return@withContext "{}"
        }
        multipart(path, field, filename, mime, data)
    }

    /**
     * Several files under one field plus plain fields, as the web's FormData for a summary (pages, title, template,
     * scopeLabel, spec, widths, heights). In test mode or without a server nothing is sent.
     */
    suspend fun uploadMany(path: String, field: String, files: List<Pair<String, ByteArray>>, mime: String, fields: Map<String, String>): String = withContext(Dispatchers.IO) {
        if (FollowIds.isFollowPath(path)) throw Failure(Lang.text(R.string.follow_blocked), 403)
        if (dryRun || previewing) {
            android.util.Log.i("MmsDryRun", "POST ${path.substringBefore('?')} [${files.size} files, ${files.sumOf { it.second.size }} bytes] ${fields.keys.joinToString(",", "{", "}")}")
            return@withContext "{}"
        }
        if (base == LocalMode.BASE) throw Failure(Lang.text(R.string.local_unsupported), 501)
        fun send(retried: Boolean): String {
            val boundary = "mms" + java.util.UUID.randomUUID().toString().replace("-", "")
            val c = open("POST", path, auth = true)
            try {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                c.outputStream.use { out ->
                    fields.forEach { (k, v) -> out.write("--$boundary\r\nContent-Disposition: form-data; name=\"$k\"\r\n\r\n$v\r\n".toByteArray()) }
                    files.forEach { (name, data) ->
                        out.write("--$boundary\r\nContent-Disposition: form-data; name=\"$field\"; filename=\"${name.replace(Regex("[\\r\\n\"]"), "_")}\"\r\nContent-Type: $mime\r\n\r\n".toByteArray())
                        out.write(data); out.write("\r\n".toByteArray())
                    }
                    out.write("--$boundary--\r\n".toByteArray())
                }
                val code = c.responseCode
                Offline.heard(true)
                if (code == 401 && !retried && renew()) return send(true)
                if (code !in 200..299) {
                    val text = c.errorStream?.bufferedReader()?.readText().orEmpty()
                    val message = runCatching { JSONObject(text).optString("message") }.getOrNull()?.takeIf { it.isNotBlank() }
                    ApiLog.add("POST", path, code, message)
                    throw Failure(message ?: Lang.text(R.string.common_server_gave, code), code)
                }
                return c.inputStream.bufferedReader().readText()
            } catch (e: java.io.IOException) {
                Offline.heard(false)
                ApiLog.add("POST", path, 0, e.javaClass.simpleName)
                throw Failure(Lang.text(R.string.common_unreachable))
            } finally {
                c.disconnect()
            }
        }
        send(false)
    }

    private fun multipart(path: String, field: String, filename: String, mime: String, data: ByteArray, retried: Boolean = false): String {
        val boundary = "mms" + java.util.UUID.randomUUID().toString().replace("-", "")
        val c = open("POST", path, auth = true)
        try {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            val safeName = filename.replace(Regex("[\\r\\n\"]"), "_")
            c.outputStream.use { out ->
                out.write("--$boundary\r\nContent-Disposition: form-data; name=\"$field\"; filename=\"$safeName\"\r\nContent-Type: $mime\r\n\r\n".toByteArray())
                out.write(data)
                out.write("\r\n--$boundary--\r\n".toByteArray())
            }
            val code = c.responseCode
            if (code == 401 && !retried && renew()) return multipart(path, field, filename, mime, data, retried = true)
            if (code !in 200..299) {
                val text = c.errorStream?.bufferedReader()?.readText().orEmpty()
                val message = runCatching { JSONObject(text).optString("message") }.getOrNull()?.takeIf { it.isNotBlank() }
                throw Failure(message ?: Lang.text(R.string.common_server_gave, code), code)
            }
            return c.inputStream.bufferedReader().readText()
        } catch (e: java.io.IOException) {
            throw Failure(Lang.text(R.string.common_unreachable))
        } finally {
            c.disconnect()
        }
    }

    /** An image from the server, with the token, as bytes. */
    /**
     * A file read as a stream (a download): [block] gets the open connection once the server said yes,
     * so an original of fifty megabytes goes straight to disk and never sits in memory. Blocking.
     */
    fun <T> stream(path: String, retried: Boolean = false, block: (HttpURLConnection) -> T): T? {
        if (FollowIds.isFollowPath(path)) return FollowBackend.stream(path, block)
        if (base == LocalMode.BASE) return null
        val c = open("GET", path, auth = true)
        return try {
            c.readTimeout = 60_000
            val code = c.responseCode
            if (code == 401 && !retried && renew()) return stream(path, true, block)
            if (code !in 200..299) null else block(c)
        } catch (_: java.io.IOException) { null } finally { c.disconnect() }
    }

    /** [opened] gets the connection before the server is asked, for whoever may have to break it off. */
    fun bytes(path: String, retried: Boolean = false, opened: ((HttpURLConnection) -> Unit)? = null, step: ((Int, Int) -> Boolean)? = null): ByteArray? {
        if (FollowIds.isFollowPath(path)) return FollowBackend.bytes(path, opened, step)
        if (base == LocalMode.BASE) return null
        val c = open("GET", path, auth = true)
        opened?.invoke(c)
        return try {
            val code = c.responseCode
            if (code == 401 && !retried && renew()) return bytes(path, true, opened, step)
            if (code !in 200..299) null else c.inputStream.use { it.readSteps(c.contentLength, step) }
        } catch (_: java.io.IOException) { null } finally { c.disconnect() }
    }
}

/** Photos from the server, small ones kept in memory while the app runs. */
object Photos {
    /** A timeline asks for a hundred photos at once; six at a time is what the server likes. */
    private val lanes = kotlinx.coroutines.sync.Semaphore(6)
    /** The photo you just tapped skips that queue: after a fling it would otherwise wait behind hundreds of tiles. */
    private val urgent = kotlinx.coroutines.sync.Semaphore(3)
    /** Faces have a lane of their own: small and on screen at once, they never wait behind the covers fetched ahead. */
    private val faces = kotlinx.coroutines.sync.Semaphore(2)
    // Small grid photos and big ones in separate caches, so a few previews never push the grid out
    // (that made a tapped photo open without its thumbnail to grow from).
    private val maxMem = Runtime.getRuntime().maxMemory()
    private val small = object : LruCache<String, Bitmap>((maxMem / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val large = object : LruCache<String, Bitmap>((maxMem / 6).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val cache = object {
        fun get(key: String): Bitmap? = (if (key.endsWith("/thumbnail") || key.startsWith("avatar/")) small else large).get(key)
        fun put(key: String, b: Bitmap) {
            val to = if (key.endsWith("/thumbnail") || key.startsWith("avatar/")) small else large
            // One that takes more than half the room would push out all the others, and is read from its file as well.
            if (b.allocationByteCount <= to.maxSize() / 2) to.put(key, b)
        }
        fun evictAll() { small.evictAll(); large.evictAll() }
    }

    /** Width over height of photos the server sent no size for, learnt from the picture itself and kept on the phone. */
    val ratios = androidx.compose.runtime.mutableStateMapOf<String, Float>()
    private var ratioPrefs: android.content.SharedPreferences? = null
    fun initRatios(context: android.content.Context) {
        ratioPrefs = context.getSharedPreferences("mms.next.ratios", android.content.Context.MODE_PRIVATE)
        ratioPrefs?.all?.forEach { (k, v) -> (v as? Float)?.let { ratios[k] = it } }
    }
    private fun learn(key: String, b: Bitmap) {
        val id = key.substringBefore('/')
        if (key.startsWith("avatar/") || ratios.containsKey(id) || b.height == 0) return
        val r = b.width.toFloat() / b.height
        // Gathered and handed over a few at a time: each new size reflows the whole timeline, and one reflow
        // per thumbnail (hundreds on a trip whose photos came without sizes) kept the main thread busy.
        synchronized(learnt) {
            learnt[id] = r
            if (!flushing) {
                flushing = true
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    val batch = synchronized(learnt) { flushing = false; HashMap(learnt).also { learnt.clear() } }
                    ratios.putAll(batch)
                }, 400)
            }
        }
        ratioPrefs?.edit()?.putFloat(id, r)?.apply()
    }
    private val learnt = HashMap<String, Float>()
    private var flushing = false

    /** Every photo in memory and on disk (signing out, or Gegevens › Cache leegmaken). */
    fun clear() { cache.evictAll(); PhotoDisk.clear(); Originals.clear() }

    /** The photos in memory only; they are still on disk. */
    fun letGo() = cache.evictAll()

    /** What the photos in memory take now, in bytes. */
    fun usedBytes(): Long = small.size().toLong() + large.size().toLong()

    /** Drops one picture (a profile photo just replaced), so the next look fetches it anew. */
    fun forget(key: String) { small.remove(key); large.remove(key); PhotoDisk.remove(key); if (key.startsWith("avatar/")) avatarStamp++ }

    /** Bumped when a profile photo changed, so every face on screen reads it again. */
    var avatarStamp by androidx.compose.runtime.mutableIntStateOf(0)

    /** A ratio for layout: the server's, or the one learnt from the picture when the server had none. */
    fun ratioOf(m: Media): Float = if (m.sized) m.ratio else ratios[m.id] ?: m.ratio

    fun cached(key: String): Bitmap? = cache.get(key)

    /**
     * Fetches photos ahead into the cache, a few at a time in the background, so they are already there when
     * they scroll into view instead of showing an empty tile first.
     */
    suspend fun prefetch(ids: List<String>, size: String = "thumbnail") = kotlinx.coroutines.coroutineScope {
        ids.distinct().filter { cached("$it/$size") == null }.forEach { id -> launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { load(id, size) } } }
    }

    /**
     * `size` is the server's rendition: "thumbnail" for grids, "preview" for a
     * screen, "original" for the file as taken, which is the one that still
     * carries an HDR gain map.
     */
    suspend fun load(id: String, size: String, now: Boolean = false): Bitmap? = loadPath("$id/$size", "/api/media/$id/thumbnail?size=$size", now)

    /**
     * The file of photo [id] as it was taken, for zooming in; fetched when it is not on the phone. There as soon as it
     * came in, so before the photo on show is unpacked from it.
     */
    suspend fun originalFile(id: String): java.io.File? {
        val key = "$id/original"
        Originals.file(key)?.let { return it }
        original(key, "/api/media/$id/thumbnail?size=original") ?: return null
        return Originals.file(key)
    }

    /** The bytes of an original, fetched once for whoever asks: the photo on show, and zooming in on it. */
    private suspend fun original(key: String, path: String): ByteArray? = once(originals, key) {
        val job = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]
        // Nothing is in while it waits for its turn and for the server to start: not known yet, so the ring turns.
        Originals.coming(key, 0, -1)
        val round = Originals.round
        try {
            urgent.withPermitCompat {
                // Twenty megabytes nobody looks at any more (swiped on) must not hold up the photo on show, also not
                // while the server has yet to answer: a read cannot be stopped, but its line can be closed under it.
                kotlinx.coroutines.coroutineScope {
                    val line = java.util.concurrent.atomic.AtomicReference<HttpURLConnection>()
                    val watch = launch { try { kotlinx.coroutines.awaitCancellation() } finally { if (job?.isActive == false) runCatching { line.get()?.disconnect() } } }
                    try {
                        Api.bytes(path, opened = line::set) { got, all -> Originals.coming(key, got, all); job?.isActive != false }?.also { if (round == Originals.round) Originals.put(key, it) }
                    } catch (_: OutOfMemoryError) {
                        // Larger than the phone has room for right now: the smaller copy stays on show.
                        null
                    } finally { watch.cancel() }
                }
            }
        } finally { Originals.came(key) }
    }
    private val originals = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.CompletableDeferred<ByteArray?>>()

    /** One fetch per key: who asks for what is already on its way waits for that, and takes over when it was stopped. */
    private suspend fun <T> once(running: java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.CompletableDeferred<T>>, key: String, fetch: suspend () -> T): T {
        while (true) {
            val mine = kotlinx.coroutines.CompletableDeferred<T>()
            val other = running.putIfAbsent(key, mine)
            if (other != null) {
                try { return other.await() } catch (e: java.util.concurrent.CancellationException) {
                    if (kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.isActive == false) throw e
                    continue
                }
            }
            try {
                return fetch().also { mine.complete(it) }
            } catch (e: Throwable) {
                mine.completeExceptionally(if (e is java.util.concurrent.CancellationException) e else java.util.concurrent.CancellationException(e.message))
                throw e
            } finally {
                running.remove(key, mine)
            }
        }
    }

    /**
     * Someone's profile photo. A face is small and on screen at once, so it skips the queue the covers and
     * grid photos wait in (at a cold start fifty covers are fetched ahead, and the faces waited behind them),
     * in a lane of its own, so it never holds up a photo you just tapped either.
     */
    suspend fun avatar(userId: String): Bitmap? = loadPath("avatar/$userId", "/api/users/$userId/avatar", lane = faces)

    /**
     * A picture from memory, else straight from the phone's own copy on disk, read right here. Only for a
     * single small picture that must be there in the first frame (your own face at the top of the homepage),
     * never for a list: each call reads a file on the calling thread.
     */
    fun cachedOrDisk(key: String): Bitmap? {
        cache.get(key)?.let { return it }
        val data = PhotoDisk.get(key) ?: return null
        return runCatching { BitmapFactory.decodeByteArray(data, 0, data.size) }.getOrNull()?.also { cache.put(key, it) }
    }

    suspend fun loadPath(key: String, path: String, now: Boolean = false, lane: kotlinx.coroutines.sync.Semaphore? = null): Bitmap? {
        cache.get(key)?.let { return it }
        // A photo already kept on the phone is read straight away: it never waits in the queue behind the photos
        // that still come from the server (on a cold start that queue made every kept cover look like it loaded).
        withContext(Dispatchers.IO) { (DeviceMedia.bytes(key) ?: PhotoDisk.get(key))?.let { decode(key, it) } }?.let { return it }
        // An original straight from its file, never the whole of it in memory first. One this phone cannot read is not
        // fetched again each time: it would not be able to then either.
        withContext(Dispatchers.IO) { Originals.file(key)?.let { listOf(decode(key, ImageDecoder.createSource(it))) } }?.let { return it[0] }
        // One fetch per photo: a tile on screen whose cover is already being fetched ahead waits for that fetch instead
        // of queueing behind fifty others for a second copy (it stayed empty until its turn).
        return once(inflight, key) {
            if (Originals.wanted(key)) {
                cache.get(key) ?: original(key, path)?.let { withContext(Dispatchers.IO) { decode(key, it) } }
            } else (lane ?: if (now) urgent else lanes).withPermitCompat {
                // From the server, and then kept on the phone (AppCore.kt).
                cache.get(key) ?: Api.bytes(path)?.also { PhotoDisk.put(key, it) }?.let { decode(key, it) }
            }
        }
    }
    private val inflight = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.CompletableDeferred<Bitmap?>>()

    private fun decode(key: String, data: ByteArray): Bitmap? = decode(key, ImageDecoder.createSource(java.nio.ByteBuffer.wrap(data)))

    private fun decode(key: String, source: ImageDecoder.Source): Bitmap? {
        // An original can be 50 megapixels: bring it down to about a screen and a half.
        val bitmap = decodeUpright(source, 2400)
        return bitmap?.also { cache.put(key, it); learn(key, it) }
    }

    private suspend fun <T> kotlinx.coroutines.sync.Semaphore.withPermitCompat(block: suspend () -> T): T {
        acquire()
        try { return withContext(Dispatchers.IO) { block() } } finally { release() }
    }
}

/** A photo of a trip, with when it was taken. */
data class Media(
    val id: String, val takenAt: LocalDate, val video: Boolean, val ratio: Float, val sized: Boolean = true,
    /** How many pixels it has as you look at it; 0 when the server does not know. Says how far it may be zoomed before its file is in. */
    val width: Int = 0, val height: Int = 0,
    /** Whose photo it is, and where it sits in their Immich (for "Openen in Immich"). */
    val userId: String = "", val immichAssetId: String? = null,
    /** Where it was taken, when the photo knows: the viewer turns it into a place name. */
    val lat: Double? = null, val lon: Double? = null,
    /** The moment it was taken (epoch ms, 0 when not known), so photos of one day stand in the order they were taken. */
    val at: Long = 0,
    /** The story written with it, as the server's list gave it; what to show is [PhotoStories.of]. */
    val caption: String? = null,
    /** Whether its server keeps stories with photos at all: an older one does not know them. */
    val captions: Boolean = false,
)

/** The order photos stand in: by day, then by the moment they were taken (the server's and the phone's mixed). */
fun List<Media>.inTakenOrder(): List<Media> = sortedWith(compareBy<Media>({ it.takenAt }, { it.at }))

/** The way there and back, by the exact names the apps, the web and the server use. */
val LegNames = setOf("Heenreis", "Terugreis", "Heenvlucht", "Terugvlucht")

/** Reads the signed-in account's trips into the same shapes the demo uses. */
object Remote {
    /** [mustChange]: still on a temporary password an admin set; the app asks for an own one. */
    data class Me(val id: String, val name: String, val username: String, val hasAvatar: Boolean = false, val mustChange: Boolean = false)

    /** Your travelling in numbers, as the web's Reizigers page shows it. */
    data class Stats(
        val trips: Int, val days: Int, val countries: List<String>, val places: Int,
        val flights: Int, val km: Int, val photos: Int, val ongoing: Int,
    )

    data class Friend(val id: String, val name: String, val username: String, val hasAvatar: Boolean, val sharedTrips: Int)

    suspend fun stats(userId: String): Stats {
        val o = JSONObject(Api.get("/api/users/$userId/stats"))
        val c = o.optJSONArray("countries")
        return Stats(
            trips = o.optInt("trips"), days = o.optInt("days"),
            countries = (0 until (c?.length() ?: 0)).map { c!!.getString(it) },
            places = o.optInt("places"), flights = o.optInt("flights"),
            km = o.optDouble("distanceKm", 0.0).toInt(), photos = if (UiPrefs.ownPhotosOnly) o.optInt("ownPhotoCount", o.optInt("photoCount")) else o.optInt("photoCount"), ongoing = o.optInt("ongoing"),
        )
    }

    data class Comment(val id: String, val mediaId: String?, val day: String?, val author: String, val body: String, val at: java.time.Instant, val canDelete: Boolean)

    /** Reactions per target (a media id, or "c:" + comment id): counts, your own pick, and who. */
    data class Reactions(val counts: Map<String, List<Pair<String, Int>>>, val mine: Map<String, String>, val names: Map<String, List<ReactionName>>)

    /** Who gave a reaction; guest is true when a visitor typed the name, so it is no account. */
    data class ReactionName(val kind: String, val name: String, val guest: Boolean = false)

    private fun parseComment(o: JSONObject) = Comment(
        o.getString("id"), o.optString("mediaId").takeIf { it.isNotBlank() && it != "null" }, o.optString("day").takeIf { it.isNotBlank() && it != "null" },
        o.optString("authorName"), o.optString("body"), runCatching { java.time.Instant.parse(o.getString("createdAt")) }.getOrDefault(java.time.Instant.now()),
        o.optBoolean("canDelete"),
    )

    suspend fun comments(trip: Trip): List<Comment> {
        val a = JSONArray(Api.get("/api/trips/${trip.remoteId}/comments"))
        return (0 until a.length()).map { parseComment(a.getJSONObject(it)) }
    }

    suspend fun reactions(trip: Trip): Reactions {
        val o = JSONObject(Api.get("/api/trips/${trip.remoteId}/reactions"))
        val counts = mutableMapOf<String, MutableList<Pair<String, Int>>>()
        o.optJSONArray("counts")?.let { a -> for (i in 0 until a.length()) a.getJSONObject(i).let { c -> counts.getOrPut(c.getString("target")) { mutableListOf() } += c.getString("kind") to c.getInt("count") } }
        val mine = mutableMapOf<String, String>()
        o.optJSONObject("mine")?.let { m -> m.keys().forEach { k -> mine[k] = m.getString(k) } }
        val names = mutableMapOf<String, List<ReactionName>>()
        o.optJSONObject("names")?.let { m -> m.keys().forEach { k -> val a = m.getJSONArray(k); names[k] = (0 until a.length()).map { a.getJSONObject(it).let { n -> ReactionName(n.getString("kind"), n.getString("name"), n.optBoolean("guest", false)) } } } }
        return Reactions(counts.mapValues { (_, v) -> v.sortedByDescending { it.second } }, mine, names)
    }

    suspend fun addComment(trip: Trip, mediaId: String, body: String): Comment =
        parseComment(JSONObject(Api.send("POST", "/api/trips/${trip.remoteId}/media/$mediaId/comments", JSONObject().put("body", body))))

    suspend fun deleteComment(trip: Trip, id: String) { Api.send("DELETE", "/api/trips/${trip.remoteId}/comments/$id") }

    suspend fun setReaction(trip: Trip, mediaId: String, kind: String?) {
        Api.send("PUT", "/api/trips/${trip.remoteId}/media/$mediaId/reaction", JSONObject().put("kind", kind ?: JSONObject.NULL))
    }

    data class ShareLink(val id: String, val url: String, val hasPassword: Boolean, val canManage: Boolean)

    /** The server may answer with a path; a link to copy or send needs the whole address. */
    private fun fullUrl(u: String) = if (u.startsWith("/")) Api.base + u else u

    suspend fun shareLinks(trip: Trip): List<ShareLink> {
        val a = JSONArray(Api.get("/api/trips/${trip.remoteId}/share"))
        return (0 until a.length()).map { a.getJSONObject(it) }.map { ShareLink(it.getString("id"), fullUrl(it.optString("url")), it.optBoolean("hasPassword"), it.optBoolean("canManage", true)) }
    }

    suspend fun createShareLink(trip: Trip, password: String?): ShareLink {
        val o = JSONObject(Api.send("POST", "/api/trips/${trip.remoteId}/share", JSONObject().apply { if (!password.isNullOrBlank()) put("password", password) }))
        return ShareLink(o.getString("id"), fullUrl(o.optString("url")), o.optBoolean("hasPassword"), o.optBoolean("canManage", true))
    }

    suspend fun setSharePassword(trip: Trip, id: String, password: String?) {
        Api.send("PATCH", "/api/trips/${trip.remoteId}/share/$id", JSONObject().put("password", password ?: JSONObject.NULL))
    }

    suspend fun revokeShareLink(trip: Trip, id: String) { Api.send("DELETE", "/api/trips/${trip.remoteId}/share/$id") }

    /** People to add, by name or @username. */
    suspend fun findPeople(query: String): List<Friend> {
        val a = JSONArray(Api.get("/api/users/suggestions?limit=25&q=" + java.net.URLEncoder.encode(query.trim(), "UTF-8")))
        return (0 until a.length()).map { a.getJSONObject(it) }.map { Friend(it.optString("id"), it.optString("displayName"), it.optString("username"), it.optBoolean("hasAvatar"), 0) }
    }

    suspend fun addMembers(trip: Trip, usernames: List<String>, guest: Boolean) {
        Api.send("POST", "/api/trips/${trip.remoteId}/members", JSONObject().put("usernames", JSONArray(usernames)))
        if (guest) {
            // Added as companions by the server; guests get their role straight after.
            val now = trips().firstOrNull { it.remoteId == trip.remoteId }?.members.orEmpty()
            now.filter { it.username in usernames }.forEach { updateMember(trip, it.userId, role = "GUEST") }
        }
    }

    suspend fun updateMember(trip: Trip, userId: String, role: String? = null, canTrack: Boolean? = null) {
        Api.send("PATCH", "/api/trips/${trip.remoteId}/members/$userId", JSONObject().apply {
            role?.let { put("role", it) }; canTrack?.let { put("canTrack", it) }
        })
    }

    suspend fun removeMember(trip: Trip, userId: String) { Api.send("DELETE", "/api/trips/${trip.remoteId}/members/$userId") }

    private fun modeName(m: Mode) = when (m) { Mode.Car -> "GROUND"; Mode.Train -> "TRAIN"; Mode.Bus -> "BUS"; Mode.Boat -> "BOAT"; Mode.Flight -> "FLIGHT" }

    suspend fun updateStop(trip: Trip, stopId: String, nights: Int? = null, mode: Mode? = null) {
        Api.send("PATCH", "/api/trips/${trip.remoteId}/stops/$stopId", JSONObject().apply {
            nights?.let { put("nights", it) }; mode?.let { put("travelMode", modeName(it)) }
        })
    }

    suspend fun deleteStop(trip: Trip, stopId: String) { Api.send("DELETE", "/api/trips/${trip.remoteId}/stops/$stopId") }

    suspend fun reorderStops(trip: Trip, ids: List<String>) {
        Api.send("PUT", "/api/trips/${trip.remoteId}/stops/order", JSONObject().put("stopIds", JSONArray(ids)))
    }

    /** The way there and back are stops on the server too; the planner shows them as legs, but every reorder must name them. */
    val legStopIds = HashMap<String, Pair<String?, String?>>()

    suspend fun addStop(trip: Trip, id: String, place: Place, nights: Int, afterStopId: String? = null) {
        Api.send("POST", "/api/trips/${trip.remoteId}/stops", JSONObject().apply {
            put("id", id); put("name", place.name); put("nights", nights)
            // Before the way back, never after it.
            afterStopId?.let { put("afterStopId", it) }
            put("latitude", place.at.second); put("longitude", place.at.first)
            place.countryCode?.let { put("countryCode", it) }
        })
    }

    data class Place(val name: String, val region: String, val countryCode: String?, val at: LonLat)

    /** Within about 5 km: the same place for a search list. */
    private fun near(a: LonLat, b: LonLat): Boolean {
        val dx = (a.first - b.first) * kotlin.math.cos(Math.toRadians(a.second)); val dy = a.second - b.second
        return kotlin.math.hypot(dx, dy) * 111.2 < 5.0
    }

    /** Towns by name, from Photon like the web app (only what was typed leaves the phone). */
    suspend fun searchPlaces(query: String): List<Place> = withContext(Dispatchers.IO) {
        if (query.trim().length < 2) return@withContext emptyList()
        val url = URL("https://photon.komoot.io/api/?limit=8&lang=en&osm_tag=place&q=" + java.net.URLEncoder.encode(query.trim(), "UTF-8"))
        runCatching {
            val o = JSONObject(Relay.text(url.toString()))
            val f = o.getJSONArray("features")
            (0 until f.length()).map { f.getJSONObject(it) }.mapNotNull { x ->
                val p = x.getJSONObject("properties"); val g = x.getJSONObject("geometry").getJSONArray("coordinates")
                val name = p.optString("name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val cc = p.optString("countrycode").takeIf { it.isNotBlank() }?.uppercase()
                // Photon only speaks English, German and French: the country is named in Dutch from its code, the region stays as given.
                val country = cc?.let { java.util.Locale("", it).getDisplayCountry(Lang.locale) }?.takeIf { it.isNotBlank() && it != cc } ?: p.optString("country")
                Place(name, listOf(p.optString("state"), country).filter { it.isNotBlank() }.joinToString(", "), cc, g.getDouble(0) to g.getDouble(1))
            }.distinctBy { it.name + it.region }
                // One place once: Photon also returns a town's own spelling or its municipality ("Seville" and
                // "Sevilla") a few kilometres apart. The first, best match stays.
                .fold(emptyList<Place>()) { kept, p -> if (kept.any { it.countryCode == p.countryCode && near(it.at, p.at) }) kept else kept + p }
                .take(6)
        }.getOrDefault(emptyList())
    }

    /** A playable address for a video: the server hands out a short-lived token in the URL. */
    suspend fun videoUrl(mediaId: String): String =
        if (DeviceMedia.isDevice(mediaId)) DeviceMedia.videoUri(mediaId)
        // A followed trip's video plays straight from the link's own server (the token in the address).
        else if (FollowIds.isFollow(mediaId)) kotlinx.coroutines.withContext(Dispatchers.IO) { FollowBackend.videoUrlOf(mediaId) }
        else Api.base + JSONObject(Api.get("/api/media/$mediaId/video-url")).getString("url")

    suspend fun renameTrip(trip: Trip, title: String) {
        Api.send("PATCH", "/api/trips/${trip.remoteId}", JSONObject().put("title", title.trim()))
    }

    suspend fun deleteTrip(trip: Trip) { Api.send("DELETE", "/api/trips/${trip.remoteId}") }

    /** Leaving a trip someone else made: you take yourself off its members. */
    suspend fun leaveTrip(trip: Trip) {
        val me = cachedMe()?.id ?: return
        Api.send("DELETE", "/api/trips/${trip.remoteId}/members/$me")
    }

    suspend fun setTripColor(trip: Trip, hex: String?) {
        Api.send("PATCH", "/api/trips/${trip.remoteId}", JSONObject().put("color", hex ?: JSONObject.NULL))
    }

    /** Ask the server to fetch the trip's photos from Immich again now. */
    suspend fun syncPhotos(trip: Trip) { Api.send("POST", "/api/trips/${trip.remoteId}/sync") }

    data class Notice(
        val id: String, val kind: String, val at: java.time.Instant, val read: Boolean,
        val actorId: String?, val actor: String?, val actorAvatar: Boolean, val tripId: String?, val trip: String?,
        val requestId: String?, val requestStatus: String?, val detail: String?, val message: String? = null,
    )

    suspend fun noticeCount(): Int {
        val o = JSONObject(Api.get("/api/notifications/count"))
        return o.optInt("unread") + o.optInt("pending")
    }

    suspend fun notices(): List<Notice> {
        val a = JSONArray(Api.get("/api/notifications"))
        return (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
            val actor = o.optJSONObject("actor"); val trip = o.optJSONObject("trip"); val req = o.optJSONObject("request")
            Notice(
                o.getString("id"), o.optString("kind"), runCatching { java.time.Instant.parse(o.getString("createdAt")) }.getOrDefault(java.time.Instant.now()), o.optBoolean("read"),
                actor?.optString("id"), actor?.optString("displayName"), actor?.optBoolean("hasAvatar") == true, trip?.optString("id"), trip?.optString("title"),
                req?.optString("id"), req?.optString("status"), o.optString("detail").takeIf { it.isNotBlank() && it != "null" },
                req?.optString("message")?.takeIf { it.isNotBlank() && it != "null" },
            )
        }
    }

    suspend fun markNoticesRead() { Api.send("POST", "/api/notifications/read") }

    /** Takes one line off the list; an unanswered request itself stays open, as on the web. */
    suspend fun dismissNotice(id: String) { Api.send("DELETE", "/api/notifications/$id") }

    /** Let someone look along as a guest, or turn them down; making them a companion lives in people and sharing. */
    suspend fun answerAccess(requestId: String, approve: Boolean) {
        Api.send("POST", "/api/access-requests/$requestId/${if (approve) "approve" else "deny"}", if (approve) JSONObject().put("role", "GUEST") else null)
    }

    data class Note(val day: String, val title: String?, val body: String, val author: String)

    suspend fun notes(trip: Trip): List<Note> {
        val a = JSONArray(Api.get("/api/trips/${trip.remoteId}/notes"))
        return (0 until a.length()).map { a.getJSONObject(it) }.map {
            Note(it.optString("day"), it.optString("title").takeIf { t -> t.isNotBlank() && t != "null" }, it.optString("body"), it.optString("authorName"))
        }
    }

    /** A day's weather where you were, as the web reads it: open-meteo, the archive for days older than 90. */
    data class Weather(val maxC: Int, val code: Int)

    // Asked from several IO threads at once (a trip's days in parallel); a plain HashMap can lose entries or
    // break under that. Synchronized rather than concurrent: "no weather" is kept as a null value.
    private val weatherCache: MutableMap<String, Weather?> = java.util.Collections.synchronizedMap(HashMap())

    suspend fun weather(at: LonLat, day: LocalDate, own: Boolean = true): Weather? = withContext(Dispatchers.IO) {
        val key = "%.2f,%.2f,%s".format(java.util.Locale.ROOT, at.second, at.first, day)
        if (weatherCache.containsKey(key)) return@withContext weatherCache[key]
        Api.recall("w.$key")?.split(',')?.let { p -> return@withContext Weather(p[0].toInt(), p[1].toInt()).also { weatherCache[key] = it } }
        if (day.isAfter(LocalDate.now().plusDays(14))) return@withContext null
        // The forecast only reaches a few days back reliably; the archive has everything up to about a week ago.
        val old = java.time.temporal.ChronoUnit.DAYS.between(day, LocalDate.now()) > 7
        val host = if (old) "archive-api.open-meteo.com/v1/archive" else "api.open-meteo.com/v1/forecast"
        val url = URL("https://$host?latitude=${coarse(at.second)}&longitude=${coarse(at.first)}&daily=weather_code,temperature_2m_max,precipitation_sum,precipitation_hours&start_date=$day&end_date=$day&timezone=auto")
        val w = runCatching {
            val d = JSONObject(Relay.text(url.toString(), own = own)).getJSONObject("daily")
            val t = d.getJSONArray("temperature_2m_max").optDouble(0); var code = d.getJSONArray("weather_code").optInt(0, -1)
            val mm = d.optJSONArray("precipitation_sum")?.optDouble(0, 0.0) ?: 0.0
            val hours = d.optJSONArray("precipitation_hours")?.optDouble(0, 0.0) ?: 0.0
            // Under half a millimetre nothing meaningful fell: the day was just clouded over (web dayCondition).
            if (code in 51..86 && code !in 71..77 && code !in 85..86 && (mm < 0.5 || hours < 1)) code = 3
            if (t.isNaN() || code < 0) null else Weather(kotlin.math.round(t).toInt(), code)
        }.getOrNull()
        weatherCache[key] = w
        if (w != null && !day.isAfter(LocalDate.now().minusDays(2))) Api.remember("w.$key", "${w.maxC},${w.code}")
        w
    }

    /** Whether the account has an authenticator app, and how many recovery codes are left. */
    suspend fun twoFactor(): Pair<Boolean, Int> = JSONObject(Api.get("/api/auth/2fa")).let { it.optBoolean("enabled") to it.optInt("recoveryCodesLeft") }

    /** The Immich connection: where, and when photos were last fetched (null when not connected). */
    suspend fun immich(): Pair<String, String?>? = runCatching {
        val o = JSONObject(Api.get("/api/immich/connection"))
        o.optString("serverUrl").takeIf { it.isNotBlank() }?.let { it to o.optString("lastSyncAt").takeIf { s -> s.isNotBlank() && s != "null" } }
    }.getOrNull()

    suspend fun friends(): List<Friend> {
        val a = JSONArray(Api.get("/api/users/friends"))
        return (0 until a.length()).map { a.getJSONObject(it) }.map {
            Friend(it.getString("id"), it.optString("displayName"), it.optString("username"), it.optBoolean("hasAvatar"), it.optInt("sharedTrips"))
        }
    }

    suspend fun me(): Me {
        val raw = Api.get("/api/users/me")
        Api.remember("me", raw)
        return parseMe(raw)
    }

    fun cachedMe(): Me? = Api.recall("me")?.let { runCatching { parseMe(it) }.getOrNull() }

    private fun parseMe(raw: String): Me = JSONObject(raw).let { o -> Me(o.getString("id"), o.optString("displayName"), o.optString("username"), o.optBoolean("hasAvatar"), o.optBoolean("mustChangePassword")) }

    private val Palette = listOf(0xFFE8613C, 0xFF2BB6A8, 0xFFD08A2A, 0xFF7A5BD6, 0xFFE34B8A, 0xFF5B8DEF, 0xFFC9772E, 0xFF7DA7D9)

    private fun points(a: JSONArray?): List<LonLat> =
        if (a == null) emptyList() else (0 until a.length()).map { i -> a.getJSONArray(i).let { it.getDouble(0) to it.getDouble(1) } }

    fun flag(code: String?): String {
        if (code == null || code.length != 2) return "📍"
        val up = code.uppercase()
        return String(Character.toChars(0x1F1E6 + (up[0] - 'A'))) + String(Character.toChars(0x1F1E6 + (up[1] - 'A')))
    }

    private val MonthsShort = listOf("jan", "feb", "mrt", "apr", "mei", "jun", "jul", "aug", "sep", "okt", "nov", "dec")
    private val MonthsLong = listOf("januari", "februari", "maart", "april", "mei", "juni", "juli", "augustus", "september", "oktober", "november", "december")

    private fun range(a: LocalDate, b: LocalDate, withYear: Boolean): String {
        val end = "${b.dayOfMonth} ${MonthsShort[b.monthValue - 1]}" + if (withYear) " ${b.year}" else ""
        if (a == b) return end
        return if (a.month == b.month) "${a.dayOfMonth} t/m $end" else "${a.dayOfMonth} ${MonthsShort[a.monthValue - 1]} t/m $end"
    }

    suspend fun trips(): List<Trip> {
        val raw = Api.get("/api/trips")
        Api.remember("trips", raw)
        return parseTrips(raw).also { list -> withContext(Dispatchers.IO) { TripKeep.only(list.map { it.id }) } }
    }

    /** The trips as last read, so the app opens on them straight away. */
    fun cachedTrips(): List<Trip>? = Api.recall("trips")?.let { runCatching { parseTrips(it) }.getOrNull() }

    internal fun parseTrips(raw: String): List<Trip> {
        val me = cachedMe()?.id
        val list = JSONArray(raw)
        val today = LocalDate.now()
        return (0 until list.length()).map { i ->
            val o = list.getJSONObject(i)
            val start = LocalDate.parse(o.getString("startDate").take(10))
            val end = LocalDate.parse(o.getString("endDate").take(10))
            val segments = o.optJSONArray("routePath")?.let { r -> (0 until r.length()).map { points(r.getJSONArray(it)) }.filter { it.size >= 2 } }.orEmpty()
            val routes = segments.flatten()
            val flightLegs = o.optJSONArray("flightPath")?.let { r -> (0 until r.length()).map { points(r.getJSONArray(it)) }.filter { it.size >= 2 } }.orEmpty()
            val flights = flightLegs.map { it.first() to it.last() }
            val stopPoints = points(o.optJSONArray("stopPoints"))
            val color = o.optString("color").takeIf { it.startsWith("#") }?.let { Color(android.graphics.Color.parseColor(it)) }
                ?: Color(Palette[i % Palette.size])
            val members = o.optJSONArray("members")
            val memberList = (0 until (members?.length() ?: 0)).map { k ->
                val m = members!!.getJSONObject(k); val u = m.getJSONObject("user")
                Member(
                    m.getString("userId"), u.optString("displayName"), u.optString("username"), u.optBoolean("hasAvatar"),
                    m.optString("role"), m.optBoolean("canTrack"),
                    m.optString("fromDate").takeIf { it.isNotBlank() && it != "null" }, m.optString("toDate").takeIf { it.isNotBlank() && it != "null" },
                    pending = m.optBoolean("pending"),
                )
            }
            // Faces are the people who travelled; guests only look along and are not counted.
            // The owner first, as on the web and the iPhone; you are counted like any traveller.
            // Somebody invited who has not joined yet is not a face either.
            val people = memberList.filter { it.role != "GUEST" && !it.pending }.sortedBy { if (it.role == "OWNER") 0 else 1 }.mapIndexed { k, m ->
                Person(m.name.take(1).uppercase(), personColor(m.userId), m.userId, m.hasAvatar, m.name)
            }
            val ongoing = !start.isAfter(today) && !end.isBefore(today)
            Trip(
                id = o.getString("id"),
                title = o.getString("title"),
                month = MonthsLong[start.monthValue - 1],
                year = start.year.toString(),
                dates = range(start, end, withYear = true),
                days = (ChronoUnit.DAYS.between(start, end) + 1).toInt(),
                km = o.optDouble("distanceKm").takeIf { !it.isNaN() }?.toInt(),
                color = color,
                route = routes.ifEmpty { stopPoints },
                stopPoints = stopPoints,
                countryCodes = o.optJSONArray("countryCodes")?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).takeIf { c -> c.length == 2 } } } ?: emptyList(),
                flights = flights,
                upcoming = !end.isBefore(today),
                startsInDays = ChronoUnit.DAYS.between(today, start).toInt().takeIf { it > 0 },
                people = people,
                extraPeople = 0,
                ongoingDay = if (ongoing) (ChronoUnit.DAYS.between(start, today) + 1).toInt() else null,
                remoteId = o.getString("id"),
                coverId = o.optString("resolvedCoverId").takeIf { it.isNotBlank() && it != "null" },
                start = start,
                // As on the web: shared with you means you are a guest on it; a trip you travelled is yours.
                shared = me != null && memberList.any { it.userId == me && it.role == "GUEST" },
                segments = segments,
                flightLegs = flightLegs,
                ownerId = o.optString("ownerId"),
                members = memberList,
                marker = if (o.isNull("markerLng") || o.isNull("markerLat") || !o.has("markerLng")) null
                    else (o.optDouble("markerLng") to o.optDouble("markerLat")).takeIf { !it.first.isNaN() && !it.second.isNaN() },
                journey = o.optJSONArray("journey")?.let { r ->
                    (0 until r.length()).mapNotNull { k -> r.optJSONObject(k)?.let { JourneyPart(it.optBoolean("flight"), points(it.optJSONArray("points"))) } }
                }.orEmpty(),
            )
        }.sortedByDescending { it.start }
    }

    /** The planned stops of a trip, each with its day trips, with their dates worked out from the trip's start. */
    suspend fun stops(trip: Trip): TripKeep.Plan {
        val asked = TripKeep.turn
        val raw = Api.get("/api/trips/${trip.remoteId}/stops")
        return parseStops(trip, raw).also { plan ->
            TripKeep.show(trip.id, asked) { this.plan = plan }
            withContext(Dispatchers.IO) { TripKeep.put(trip.id, TripKeep.Part.Stops, raw, asked) }
        }
    }

    /** The stops as they were read last, from the phone; null when this trip was never read. */
    suspend fun keptStops(trip: Trip): TripKeep.Plan? = withContext(Dispatchers.IO) {
        TripKeep.get(trip.id, TripKeep.Part.Stops)?.let { runCatching { parseStops(trip, it) }.getOrNull() }
    }

    internal fun parseStops(trip: Trip, raw: String): TripKeep.Plan {
        val list = JSONArray(raw)
        val start = trip.start ?: LocalDate.now()
        var day = start
        val stops = mutableListOf<Stop>()
        var outbound: Leg? = null
        var back: Leg? = null
        var outboundId: String? = null
        var backId: String? = null
        val all = (0 until list.length()).map { list.getJSONObject(it) }
        val rows = all.filter { it.isNull("parentStopId") }.sortedBy { it.optInt("orderIndex") }
        // Day trips hang under their stop in the planner; the route, the map and the nights leave them out.
        fun text(o: JSONObject, key: String) = o.optString(key).takeIf { it.isNotBlank() && it != "null" }
        fun vias(o: JSONObject) = o.optJSONArray("viaAirports")?.let { v -> (0 until v.length()).map { v.optString(it) }.filter { it.isNotBlank() } }.orEmpty()
        val dayTrips = all.filter { !it.isNull("parentStopId") }.sortedBy { it.optInt("orderIndex") }.groupBy { it.optString("parentStopId") }.mapValues { (_, list) ->
            list.map { o ->
                val la = o.optDouble("latitude"); val lo = o.optDouble("longitude")
                DayTrip(
                    o.optString("id"), o.optString("name"), flag(text(o, "countryCode")),
                    if (la.isNaN() || lo.isNaN()) null else lo to la,
                    (text(o, "dayTripDate") ?: text(o, "arrivalDate"))?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() },
                    cover = text(o, "coverMediaId"),
                )
            }
        }
        rows.forEachIndexed { index, o ->
            val mode = when (o.optString("travelMode")) {
                "FLIGHT" -> Mode.Flight; "TRAIN" -> Mode.Train; "BUS" -> Mode.Bus; "BOAT" -> Mode.Boat; else -> Mode.Car
            }
            val nights = o.optInt("nights")
            val name = o.optString("name")
            val lat = o.optDouble("latitude"); val lon = o.optDouble("longitude")
            // The way there and back are stops of their own with no nights, at the ends, by the exact names the
            // apps and the web give them (as the server and the web tell them apart): a real first stop called
            // "Heenvliet" is a place, not the way there.
            if (nights == 0 && (index == 0 || index == rows.lastIndex) && name in LegNames) {
                val leg = Leg(
                    mode, o.optString("fromAirport").ifBlank { Lang.text(R.string.leg_home) }, o.optString("toAirport").ifBlank { "" }, 0,
                    id = o.optString("id"), flightNumber = text(o, "flightNumber"), fromAirport = text(o, "fromAirport"), toAirport = text(o, "toAirport"),
                    viaAirports = vias(o), placeName = text(o, "notes"), place = if (lat.isNaN() || lon.isNaN()) null else lon to lat,
                )
                if (index == 0) { outbound = leg; outboundId = o.optString("id") } else { back = leg; backId = o.optString("id") }
                return@forEachIndexed
            }
            // The server's own dates when it gives them, as the iPhone and the web, so a gap in the plan does not
            // shift every stop after it; otherwise counted on from the trip's first day.
            fun date(key: String) = text(o, key)?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
            val from = date("arrivalDate") ?: day
            day = date("departureDate") ?: from.plusDays(nights.toLong())
            stops += Stop(
                name = name,
                flag = flag(o.optString("countryCode").takeIf { it.isNotBlank() && it != "null" }),
                at = if (lat.isNaN() || lon.isNaN()) (trip.route.firstOrNull() ?: (0.0 to 0.0)) else lon to lat,
                nights = nights,
                dates = if (nights == 0) "${from.dayOfMonth} ${MonthsShort[from.monthValue - 1]}" else range(from, day, withYear = false),
                mode = mode,
                start = from,
                id = o.optString("id"),
                flightNumber = text(o, "flightNumber"),
                fromAirport = text(o, "fromAirport"),
                toAirport = text(o, "toAirport"),
                dayTrips = dayTrips[o.optString("id")].orEmpty(),
                viaAirports = vias(o),
                hideLeg = o.optBoolean("hideLeg"),
                cover = text(o, "coverMediaId"),
            )
        }
        trip.remoteId?.let { legStopIds[it] = outboundId to backId }
        return TripKeep.Plan(stops, outbound, back)
    }

    suspend fun media(trip: Trip): List<Media> {
        val asked = TripKeep.turn
        val raw = Api.get("/api/trips/${trip.remoteId}/media")
        return withContext(Dispatchers.IO) {
            withDevice(parseMedia(raw), trip).also {
                TripKeep.show(trip.id, asked) { photos = it }
                TripKeep.put(trip.id, TripKeep.Part.Media, raw, asked)
            }
        }
    }

    /** The photos as they were read last, from the phone; null when this trip was never read. */
    suspend fun keptMedia(trip: Trip): List<Media>? = withContext(Dispatchers.IO) {
        TripKeep.get(trip.id, TripKeep.Part.Media)?.let { runCatching { withDevice(parseMedia(it), trip) }.getOrNull() }
    }

    /** With the photos of this phone's own gallery that were linked to the trip. */
    private fun withDevice(list: List<Media>, trip: Trip): List<Media> = list.plus(DeviceMedia.list(trip)).distinctBy { it.id }.inTakenOrder()

    internal fun parseMedia(raw: String): List<Media> {
        val list = JSONArray(raw)
        return (0 until list.length()).map { list.getJSONObject(it) }.map { o ->
            val w = o.optInt("width", 0); val h = o.optInt("height", 0)
            Media(
                id = o.getString("id"),
                // The day it was taken where it was taken (PhotoDay), else its UTC date.
                takenAt = PhotoDay.of(o.getString("takenAt"), o.optString("takenAtLocal").takeIf { !o.isNull("takenAtLocal") }),
                video = o.optString("assetType") == "VIDEO",
                ratio = if (w > 0 && h > 0) w.toFloat() / h else 1f,
                sized = w > 0 && h > 0,
                width = w, height = h,
                userId = o.optString("userId"),
                immichAssetId = o.optString("immichAssetId").takeIf { it.isNotBlank() && it != "null" },
                lat = o.optDouble("latitude").takeIf { !o.isNull("latitude") && !it.isNaN() },
                lon = o.optDouble("longitude").takeIf { !o.isNull("longitude") && !it.isNaN() },
                at = runCatching { java.time.Instant.parse(o.getString("takenAt")).toEpochMilli() }.getOrDefault(0L),
                caption = o.optString("caption").takeIf { !o.isNull("caption") && it.isNotBlank() },
                captions = o.has("caption"),
            )
        }
    }
}
