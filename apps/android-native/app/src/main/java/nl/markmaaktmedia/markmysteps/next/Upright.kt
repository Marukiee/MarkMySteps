package nl.markmaaktmedia.markmysteps.next

import android.graphics.Bitmap
import android.graphics.ImageDecoder

/**
 * Reads a photo file as it was taken, the right way up, at most about [longest] to twice [longest] pixels on its long
 * side. A phone writes a portrait photo lying down with a note in the file that says how to turn it. BitmapFactory
 * ignores that note, so the HDR original lay on its side in the viewer while the server's small versions stood
 * upright. ImageDecoder follows it, for the HDR gain map too.
 */
internal fun decodeUpright(source: ImageDecoder.Source, longest: Int): Bitmap? = runCatching {
    ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        // Plain memory: colours are read from it and it is drawn in a PDF, which a hardware bitmap does not allow.
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.setTargetSampleSize(sampleFor(info.size.width, info.size.height, longest))
        // A file that ends too early still shows what it has, as before.
        decoder.setOnPartialImageListener { true }
    }
}.getOrNull()

/** How many times smaller, in powers of two, while the long side stays at least [longest]. */
internal fun sampleFor(width: Int, height: Int, longest: Int): Int {
    var sample = 1
    while (maxOf(width, height) / (sample * 2) >= longest) sample *= 2
    return sample
}
