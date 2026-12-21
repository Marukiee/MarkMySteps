package nl.markmaaktmedia.markmysteps.next

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * What went wrong when the app stopped, kept on the phone and nowhere else: you share it yourself, from Settings ›
 * About. Our own note of a crash, and what Android remembers of the last times it ended (also when it was stopped for
 * memory or no longer answered). Addresses and e-mail addresses are left out.
 */
object CrashLog {
    private const val MOST = 60_000
    private var file: File? = null
    /** The last things that happened before a crash, such as coming back to the front. */
    private val steps = ArrayDeque<String>()

    fun init(app: Application) {
        file = File(app.noBackupFilesDir, "crash.txt")
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { write(thread, error) }
            before?.uncaughtException(thread, error)
        }
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(a: Activity, state: Bundle?) = note(if (state == null) "screen made" else "screen made again")
            override fun onActivityStarted(a: Activity) = note("to the front")
            override fun onActivityResumed(a: Activity) = Unit
            override fun onActivityPaused(a: Activity) = Unit
            override fun onActivityStopped(a: Activity) = note("to the background")
            override fun onActivitySaveInstanceState(a: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(a: Activity) = note("screen gone")
        })
        app.registerComponentCallbacks(object : ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) {
                note("memory asked back ($level)")
                // Far in the background: what the photos take goes back, so Android has less reason to stop the app.
                if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) Photos.letGo()
            }
            override fun onConfigurationChanged(c: Configuration) = Unit
            @Deprecated("Deprecated in Java") override fun onLowMemory() = Unit
        })
    }

    fun note(what: String) = synchronized(steps) {
        steps.addLast("${time(System.currentTimeMillis())} $what, ${memory()}")
        while (steps.size > 30) steps.removeFirst()
    }

    private fun memory(): String = Runtime.getRuntime().let { "${(it.totalMemory() - it.freeMemory()) shr 20} + ${android.os.Debug.getNativeHeapAllocatedSize() shr 20} MB" }

    private fun time(at: Long): String = LocalDateTime.ofInstant(Instant.ofEpochMilli(at), ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd-MM HH:mm:ss"))

    private fun write(thread: Thread, error: Throwable) {
        val f = file ?: return
        val entry = buildString {
            append("== ${time(System.currentTimeMillis())} crash on ${thread.name}, ${memory()}\n")
            synchronized(steps) { steps.forEach { append("   $it\n") } }
            append(error.stackTraceToString().take(MOST / 4)).append('\n')
        }
        // The newest first, the oldest fall off the end.
        f.writeText((clean(entry) + (if (f.exists()) f.readText() else "")).take(MOST))
    }

    internal fun clean(text: String): String = text
        .replace(Regex("""https?://[^\s"')>]+"""), "<address>")
        .replace(Regex("""[\w.+-]+@[\w-]+(\.[\w-]+)+"""), "<mail>")
        .let { t -> Api.base.substringAfter("://").substringBefore('/').substringBefore(':').takeIf { it.length > 3 }?.let { t.replace(it, "<server>") } ?: t }

    private fun reason(of: Int): String = when (of) {
        ApplicationExitInfo.REASON_CRASH -> "crash"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "crash outside our own code"
        ApplicationExitInfo.REASON_ANR -> "no longer answered"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "stopped for memory"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "used too much"
        ApplicationExitInfo.REASON_SIGNALED -> "stopped by a signal"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "closed by you, or an update"
        ApplicationExitInfo.REASON_EXIT_SELF -> "closed itself"
        else -> "other ($of)"
    }

    /** Everything there is, as a text. */
    fun read(context: Context): String = buildString {
        val info = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
        append("MarkMySteps ${info?.versionName} (${info?.longVersionCode}), Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}\n\n")
        append("Last times the app ended, newest first:\n")
        val exits = runCatching { context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 12) }.getOrDefault(emptyList())
        exits.forEach { e ->
            append("- ${time(e.timestamp)} ${reason(e.reason)}, status ${e.status}, importance ${e.importance}, ${e.rss / 1024} MB${e.description?.let { ", $it" } ?: ""}\n")
        }
        exits.filter { it.reason == ApplicationExitInfo.REASON_ANR || it.reason == ApplicationExitInfo.REASON_CRASH_NATIVE }.take(3).forEach { e ->
            val raw = runCatching { e.traceInputStream?.use { it.readBytes() } }.getOrNull() ?: return@forEach
            append("\n== ${time(e.timestamp)} ${reason(e.reason)}\n")
            append(if (e.reason == ApplicationExitInfo.REASON_ANR) mainThread(String(raw)) else names(raw)).append('\n')
        }
        append("\n").append(runCatching { file?.takeIf { it.exists() }?.readText() }.getOrNull() ?: "No crash of our own code noted.\n")
    }.let(::clean)

    /** What the main thread was doing, out of Android's note of every thread. */
    internal fun mainThread(trace: String): String = trace.substringAfter("\"main\"", "").substringBefore("\n\n").take(6_000)

    /** The readable part of Android's note of a crash in a library: the signal and the functions it was in. */
    internal fun names(raw: ByteArray): String = Regex("""[\x20-\x7e]{5,200}""").findAll(String(raw, Charsets.ISO_8859_1)).map { it.value }
        .filter { it.startsWith("SIG") || it.startsWith("_Z") || it.endsWith(".so") || "bort" in it || "(" in it }.take(150).joinToString("\n")

    /** The share sheet with the log as a small text file. Reading what Android kept can take a moment, so not on the main thread. */
    suspend fun share(context: Context) {
        runCatching {
            val out = withContext(Dispatchers.IO) {
                File(File(context.cacheDir, "shared").apply { mkdirs() }, "markmysteps-log.txt").also { it.writeText(read(context)) }
            }
            ViewerApi.share(context, FileProvider.getUriForFile(context, context.packageName + ".files", out), "text/plain")
        }
    }
}
