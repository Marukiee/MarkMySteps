package nl.markmaaktmedia.markmysteps.next

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/**
 * The files of photos opened in the viewer, as they were taken. A photo on screen is a smaller copy in memory (a
 * 100 megapixel one would take 400 MB); zooming in reads the piece in view from here at full size. The last ones stay on
 * the phone, so a photo opened before is in HDR and sharp at once; they take at most a part of the photo cache's limit.
 */
object Originals {
    private const val MOST = 400L * 1024 * 1024
    private val limit get() = AppPrefs.photoCacheMb.let { if (it <= 0) MOST else minOf(MOST, it * 1024L * 1024 * 2 / 5) }
    private var dir: File? = null

    fun init(context: Context) {
        dir = File(context.cacheDir, "originals").apply { mkdirs() }
        // Left behind when the app was closed while one was being written.
        Thread { dir?.listFiles()?.forEach { if (it.name.endsWith(".tmp")) it.delete() } }.start()
    }

    fun wanted(key: String): Boolean = key.endsWith("/original") && !key.startsWith("device:")

    private fun at(key: String): File? = dir?.let { d -> File(d, MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }) }

    fun file(key: String): File? = if (!wanted(key)) null else at(key)?.takeIf { it.exists() }?.also { it.setLastModified(System.currentTimeMillis()) }

    fun put(key: String, data: ByteArray) {
        if (!wanted(key)) return
        val f = at(key) ?: return
        runCatching {
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeBytes(data)
            tmp.renameTo(f)
            trim()
        }
    }

    /** The last three always stay: the photo on show and the ones either side of it, however large they are. */
    private fun trim() {
        val files = (dir?.listFiles() ?: return).map { Triple(it, it.lastModified(), it.length()) }.sortedByDescending { it.second }
        var total = 0L
        files.forEachIndexed { i, (f, _, size) -> total += size; if (i > 2 && total > limit) f.delete() }
    }

    fun usedBytes(): Long = dir?.listFiles()?.sumOf { it.length() } ?: 0L

    /** Goes up when everything is thrown away: a file that was on its way then belongs to nobody any more. */
    @Volatile var round = 0; private set

    fun clear() { round++; dir?.listFiles()?.forEach { it.delete() } }

    /** How far the files on their way are, 0 to 1 (-1 when the server did not say how large it is), for the small ring in the viewer. */
    val progress = MutableStateFlow<Map<String, Float>>(emptyMap())

    fun coming(key: String, got: Int, all: Int) {
        val part = if (all > 0) (got.toFloat() / all).coerceIn(0f, 1f) else -1f
        // By whole percents: a file comes in thousands of small pieces.
        if (progress.value[key]?.let { (it * 100).toInt() == (part * 100).toInt() } != true) progress.update { it + (key to part) }
    }

    fun came(key: String) = progress.update { it - key }
}

/**
 * Reads this to its end. [step] hears how much is in, and of how much (-1 when the server did not say); when it answers
 * false the reading stops there and there is nothing.
 */
internal fun InputStream.readSteps(all: Int, step: ((Int, Int) -> Boolean)?): ByteArray? {
    if (step == null) return readBytes()
    var buffer = ByteArray(if (all > 0) all else 256 * 1024)
    var got = 0
    while (true) {
        if (!step(got, all)) return null
        if (got == buffer.size) {
            val more = read()
            if (more < 0) return buffer
            buffer = buffer.copyOf(buffer.size * 2)
            buffer[got++] = more.toByte()
        }
        val n = read(buffer, got, minOf(64 * 1024, buffer.size - got))
        if (n < 0) return if (got == buffer.size) buffer else buffer.copyOf(got)
        got += n
    }
}

/** The sums behind zooming in sharply, apart from Android so they can be tested. Places are fractions, 0 to 1. */
internal object SharpMath {
    /** How deep a photo may be zoomed at least, also when it has no more to show. */
    const val ZOOM = 6f
    private const val DEEPEST = 24f
    /** Let go of below this, a photo goes back to its normal size: hardly zoomed in, a swipe would move it and not page. */
    const val NEARLY_FIT = 1.15f
    /** How much around the view is read along with it, so a small move needs nothing new. */
    private const val MARGIN = 0.15f

    /** A point of the photo as you look at it, as a point of the file it was written in (the note of how to turn it: EXIF 1 to 8). */
    fun toFile(p: Offset, orientation: Int): Offset = when (orientation) {
        2 -> Offset(1 - p.x, p.y)
        3 -> Offset(1 - p.x, 1 - p.y)
        4 -> Offset(p.x, 1 - p.y)
        5 -> Offset(p.y, p.x)
        6 -> Offset(p.y, 1 - p.x)
        7 -> Offset(1 - p.y, 1 - p.x)
        8 -> Offset(1 - p.y, p.x)
        else -> p
    }

    fun toFile(r: Rect, orientation: Int): Rect {
        val a = toFile(r.topLeft, orientation); val b = toFile(r.bottomRight, orientation)
        return Rect(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y))
    }

    /** The other way round: a piece of the file, as a part of the photo as you look at it. */
    fun toView(r: Rect, orientation: Int): Rect = toFile(r, when (orientation) { 6 -> 8; 8 -> 6; else -> orientation })

    fun turned(orientation: Int): Boolean = orientation in 5..8

    /** The part of the photo in view: [photo] is its size at zoom 1, in the middle of [box] and moved by [pan]. Null when none of it is. */
    fun inView(box: Size, photo: Size, zoom: Float, pan: Offset): Rect? {
        val w = photo.width * zoom; val h = photo.height * zoom
        if (w <= 0f || h <= 0f) return null
        val left = box.width / 2 + pan.x - w / 2; val top = box.height / 2 + pan.y - h / 2
        val r = Rect((-left / w).coerceIn(0f, 1f), (-top / h).coerceIn(0f, 1f), ((box.width - left) / w).coerceIn(0f, 1f), ((box.height - top) / h).coerceIn(0f, 1f))
        return r.takeIf { it.width > 0f && it.height > 0f }
    }

    fun withMargin(r: Rect): Rect = Rect(
        (r.left - r.width * MARGIN).coerceAtLeast(0f), (r.top - r.height * MARGIN).coerceAtLeast(0f),
        (r.right + r.width * MARGIN).coerceAtMost(1f), (r.bottom + r.height * MARGIN).coerceAtMost(1f),
    )

    fun covers(outer: Rect, inner: Rect): Boolean =
        outer.left <= inner.left + 1e-4f && outer.top <= inner.top + 1e-4f && outer.right >= inner.right - 1e-4f && outer.bottom >= inner.bottom - 1e-4f

    /** At most this many pixels in one piece (four bytes each): a phone stays well under it, a large tablet may not. */
    private const val MOST = 24_000_000f

    /** Every how many pixels of the file to read, in powers of two, with at least one for each pixel on screen. [filePixels]: how many the piece has. */
    fun sample(filePixelsPerScreenPixel: Float, filePixels: Float = 0f): Int {
        var s = 1
        while (filePixelsPerScreenPixel / (s * 2) >= 1f || filePixels / (s * s) > MOST) s *= 2
        return s
    }

    /** As far as the photo has something to show: each of its pixels two wide on screen, and never less than six times. */
    fun deepest(fileWidth: Int, photoWidth: Float): Float =
        if (photoWidth <= 0f) ZOOM else (2 * fileWidth / photoWidth).coerceIn(ZOOM, DEEPEST)

    /** The same, while the file may still be on its way: by the size the server gave, and as far as any when it gave none (0). */
    fun limit(knownWidth: Int, photoWidth: Float): Float = if (knownWidth > 0) deepest(knownWidth, photoWidth) else DEEPEST

    /** Keeps the edges of the photo out of the view: moved no further than what sticks out at each side. */
    fun clamp(pan: Offset, box: Size, photo: Size, zoom: Float): Offset {
        val x = ((photo.width * zoom - box.width) / 2).coerceAtLeast(0f); val y = ((photo.height * zoom - box.height) / 2).coerceAtLeast(0f)
        return Offset(pan.x.coerceIn(-x, x), pan.y.coerceIn(-y, y))
    }

    /** The move that keeps what is under [at] (from the middle of the box) in place while the zoom goes from [from] to [to]. */
    fun around(at: Offset, pan: Offset, from: Float, to: Float): Offset = at - (at - pan) * (to / from)
}

/** A piece of a photo at full size: [part] is where it goes on the photo as you look at it. */
internal class SharpPiece(val bitmap: Bitmap, val part: Rect, private val orientation: Int, val sample: Int) {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val matrix = Matrix()

    /** Over the photo, which fills this scope. Turned while drawing, so the HDR gain map turns along. */
    fun draw(scope: DrawScope) = with(scope) {
        val inFile = SharpMath.toFile(part, orientation)
        fun at(x: Float, y: Float): Offset { // a corner of the photo in view, in pixels of the piece
            val p = SharpMath.toFile(Offset(x, y), orientation)
            return Offset((p.x - inFile.left) / inFile.width * bitmap.width, (p.y - inFile.top) / inFile.height * bitmap.height)
        }
        val from = floatArrayOf(
            at(part.left, part.top).x, at(part.left, part.top).y, at(part.right, part.top).x, at(part.right, part.top).y, at(part.left, part.bottom).x, at(part.left, part.bottom).y,
        )
        val to = floatArrayOf(
            part.left * size.width, part.top * size.height, part.right * size.width, part.top * size.height, part.left * size.width, part.bottom * size.height,
        )
        matrix.setPolyToPoly(from, 0, to, 0, 3)
        drawIntoCanvas { it.nativeCanvas.drawBitmap(bitmap, matrix, paint) }
    }
}

/** A photo file opened to read pieces from. Width and height are of the photo as you look at it. */
internal class SharpSource private constructor(private val decoder: BitmapRegionDecoder, private val orientation: Int) {
    val width = if (SharpMath.turned(orientation)) decoder.height else decoder.width
    val height = if (SharpMath.turned(orientation)) decoder.width else decoder.height

    /** The piece [part] read at one in [sample] pixels; null when the file cannot give it. */
    fun piece(part: Rect, sample: Int): SharpPiece? = runCatching {
        val f = SharpMath.toFile(part, orientation)
        // On whole steps of the sample, so the piece lies exactly where its pixels do.
        fun down(v: Float) = v.toInt() / sample * sample
        val r = android.graphics.Rect(
            down(f.left * decoder.width), down(f.top * decoder.height),
            kotlin.math.ceil(f.right * decoder.width).toInt().coerceAtMost(decoder.width), kotlin.math.ceil(f.bottom * decoder.height).toInt().coerceAtMost(decoder.height),
        )
        // A hardware picture goes to the screen's memory right here, not on the thread that draws.
        val bitmap = decoder.decodeRegion(r, BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.HARDWARE }) ?: return null
        val real = Rect(r.left.toFloat() / decoder.width, r.top.toFloat() / decoder.height, r.right.toFloat() / decoder.width, r.bottom.toFloat() / decoder.height)
        SharpPiece(bitmap, SharpMath.toView(real, orientation), orientation, sample)
    }.getOrNull()

    fun close() = decoder.recycle()

    companion object {
        /**
         * The file behind photo [id], fetched when the phone has not kept it; [fetching] hears from when until when that
         * takes. Null without a connection, or when it cannot be read in pieces.
         */
        suspend fun open(id: String, fetching: (Boolean) -> Unit): SharpSource? = withContext(Dispatchers.IO) {
            runCatching {
                if (DeviceMedia.isDevice(id)) {
                    // Opened anew for each reader: they share no place in the file.
                    val turn = DeviceMedia.open(id)?.use { orientation(it) } ?: return@runCatching null
                    return@runCatching DeviceMedia.open(id)?.use { SharpSource(BitmapRegionDecoder.newInstance(it) ?: return@runCatching null, turn) }
                }
                val file = Originals.file("$id/original") ?: run {
                    fetching(true)
                    try { Photos.originalFile(id) } finally { fetching(false) }
                } ?: return@runCatching null
                SharpSource(BitmapRegionDecoder.newInstance(file.path), file.inputStream().use { orientation(it) })
            }.getOrNull()
        }

        private fun orientation(file: java.io.InputStream): Int {
            val s = file.buffered().apply { mark(64) }
            val head = ByteArray(12).also { s.read(it) }
            s.reset()
            // HEIC is turned by the reader itself; a JPEG only carries the note.
            if (String(head, 4, 4, Charsets.ISO_8859_1) == "ftyp") return 1
            return ExifInterface(s).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1).takeIf { it in 1..8 } ?: 1
        }
    }
}
