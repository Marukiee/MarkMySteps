package nl.markmaaktmedia.markmysteps.next

import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.BackgroundLayer
import org.maplibre.android.style.layers.FillExtrusionLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.PropertyValue
import org.maplibre.android.style.sources.GeoJsonSource
import kotlin.math.abs

/**
 * The base map in the colour of the trip's cover (Mark): a yellow cover gives a warmer map, a blue one a cooler
 * one. Only the ground moves (land, water, roads, borders), a little; the trip's own layers and every label keep
 * their colours, so the route, the dots and the text read exactly as before. The same as the web's mapTint.ts.
 */
object GroundTint {
    /** How far the ground moves towards the cover's colour: enough to feel, not to colour the map in. */
    const val AMOUNT = 0.16f

    private fun hslToRgb(h: Float, s: Float, l: Float): FloatArray {
        val c = (1 - abs(2 * l - 1)) * s
        val x = c * (1 - abs((h / 60f) % 2 - 1))
        val m = l - c / 2
        val (r, g, b) = when {
            h < 60 -> Triple(c, x, 0f)
            h < 120 -> Triple(x, c, 0f)
            h < 180 -> Triple(0f, c, x)
            h < 240 -> Triple(0f, x, c)
            h < 300 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return floatArrayOf((r + m) * 255, (g + m) * 255, (b + m) * 255)
    }

    /**
     * What the ground is mixed towards for a cover colour (an ARGB int): the cover's hue, light on a light map
     * and deep on a dark one, so the map keeps its brightness and only its temperature follows the photo. Null
     * when there is no usable colour.
     */
    fun target(cover: Int?, dark: Boolean): FloatArray? {
        cover ?: return null
        val r = ((cover shr 16) and 0xFF) / 255f
        val g = ((cover shr 8) and 0xFF) / 255f
        val b = (cover and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val d = max - min
        if (d == 0f) return null
        val l = (max + min) / 2
        val s = d / (1 - abs(2 * l - 1))
        // A nearly grey cover says nothing about warm or cool.
        if (s < 0.12f) return null
        var h = when (max) {
            r -> ((g - b) / d) % 6
            g -> (b - r) / d + 2
            else -> (r - g) / d + 4
        }
        h = (h * 60 + 360) % 360
        return if (dark) hslToRgb(h, s.coerceIn(0.35f, 0.6f), 0.2f) else hslToRgb(h, s.coerceIn(0.45f, 0.75f), 0.82f)
    }

    /** A colour as a style writes it (#rgb, #rrggbb, rgb(), rgba(), hsl(), hsla()) as r, g, b (0..255) and a, or null. */
    fun parse(value: String): FloatArray? {
        val v = value.trim().lowercase()
        Regex("^#([0-9a-f]{3}|[0-9a-f]{6}|[0-9a-f]{8})$").find(v)?.let { m ->
            val h = m.groupValues[1]
            val full = if (h.length == 3) h.map { "$it$it" }.joinToString("") else h
            fun n(i: Int) = full.substring(i, i + 2).toInt(16).toFloat()
            return floatArrayOf(n(0), n(2), n(4), if (full.length == 8) n(6) / 255f else 1f)
        }
        val fn = Regex("^(rgba?|hsla?)\\(([^)]+)\\)$").find(v) ?: return null
        val parts = fn.groupValues[2].split(Regex("[\\s,/]+")).filter { it.isNotEmpty() }
        if (parts.size < 3) return null
        fun num(p: String) = p.trimEnd('%').toFloatOrNull()
        val alpha = parts.getOrNull(3)?.let { p -> num(p)?.let { if (p.endsWith('%')) it / 100f else it } } ?: 1f
        return if (fn.groupValues[1].startsWith("rgb")) {
            fun ch(p: String) = num(p)?.let { if (p.endsWith('%')) it / 100f * 255f else it }
            val r = ch(parts[0]) ?: return null
            val g = ch(parts[1]) ?: return null
            val b = ch(parts[2]) ?: return null
            floatArrayOf(r, g, b, alpha)
        } else {
            val h = num(parts[0]) ?: return null
            val s = num(parts[1]) ?: return null
            val l = num(parts[2]) ?: return null
            val rgb = hslToRgb(((h % 360) + 360) % 360, (s / 100f).coerceIn(0f, 1f), (l / 100f).coerceIn(0f, 1f))
            floatArrayOf(rgb[0], rgb[1], rgb[2], alpha)
        }
    }

    private fun mix(c: FloatArray, t: FloatArray, amount: Float) =
        FloatArray(3) { i -> c[i] + (t[i] - c[i]) * amount }

    private fun f(v: Float): String = Math.round(v).toString()
    private fun a(v: Float): String = (Math.round(v * 1000) / 1000f).toString()

    /** A plain colour mixed towards [target], its own transparency kept; null when it is not a colour. */
    fun tintColor(value: String, target: FloatArray, amount: Float = AMOUNT): String? {
        val c = parse(value) ?: return null
        val m = mix(c, target, amount)
        return "rgba(${f(m[0])}, ${f(m[1])}, ${f(m[2])}, ${a(c[3])})"
    }

    private val rgbaArray = Regex("\\[\\s*\"rgba\"\\s*,\\s*([-\\d.eE+]+)\\s*,\\s*([-\\d.eE+]+)\\s*,\\s*([-\\d.eE+]+)\\s*,\\s*([-\\d.eE+]+)\\s*]")
    private val colourText = Regex("\"(#[0-9a-fA-F]{3,8}|rgba?\\([^)\"]*\\)|hsla?\\([^)\"]*\\))\"")

    /**
     * An expression (as its JSON text) with every colour in it mixed towards [target]: the `["rgba", r, g, b, a]`
     * the map hands back, and colours written as text. Operators, numbers and field names stay as they are.
     */
    fun tintExpression(json: String, target: FloatArray, amount: Float = AMOUNT): String {
        val arrays = rgbaArray.replace(json) { m ->
            val c = floatArrayOf(
                m.groupValues[1].toFloat(), m.groupValues[2].toFloat(), m.groupValues[3].toFloat(),
            )
            val out = mix(c, target, amount)
            "[\"rgba\", ${f(out[0])}, ${f(out[1])}, ${f(out[2])}, ${m.groupValues[4]}]"
        }
        return colourText.replace(arrays) { m -> tintColor(m.groupValues[1], target, amount)?.let { "\"$it\"" } ?: m.value }
    }

    /** One ground colour as the style wrote it: a plain colour or an expression's JSON text. */
    class Paint(val layer: Layer, val prop: String, val value: String?, val expression: String?)

    /** The ground's colours in a style just loaded, before anything is tinted; the trip's own layers left out. */
    fun read(style: Style): List<Paint> {
        val out = mutableListOf<Paint>()
        fun add(layer: Layer, prop: String, pv: PropertyValue<String>?) {
            pv ?: return
            when {
                pv.isExpression -> pv.expression?.toString()?.let { out += Paint(layer, prop, null, it) }
                pv.isValue -> pv.value?.let { out += Paint(layer, prop, it, null) }
            }
        }
        for (layer in style.layers) runCatching {
            val source = when (layer) {
                is FillLayer -> layer.sourceId
                is LineLayer -> layer.sourceId
                is FillExtrusionLayer -> layer.sourceId
                else -> null
            }
            if (source != null && style.getSource(source) is GeoJsonSource) return@runCatching
            when (layer) {
                is BackgroundLayer -> add(layer, "background-color", layer.backgroundColor)
                is FillLayer -> { add(layer, "fill-color", layer.fillColor); add(layer, "fill-outline-color", layer.fillOutlineColor) }
                is LineLayer -> add(layer, "line-color", layer.lineColor)
                is FillExtrusionLayer -> add(layer, "fill-extrusion-color", layer.fillExtrusionColor)
            }
        }
        return out
    }

    private fun property(prop: String, value: String?, expression: Expression?): PropertyValue<*>? = when (prop) {
        "background-color" -> expression?.let { PropertyFactory.backgroundColor(it) } ?: value?.let { PropertyFactory.backgroundColor(it) }
        "fill-color" -> expression?.let { PropertyFactory.fillColor(it) } ?: value?.let { PropertyFactory.fillColor(it) }
        "fill-outline-color" -> expression?.let { PropertyFactory.fillOutlineColor(it) } ?: value?.let { PropertyFactory.fillOutlineColor(it) }
        "line-color" -> expression?.let { PropertyFactory.lineColor(it) } ?: value?.let { PropertyFactory.lineColor(it) }
        "fill-extrusion-color" -> expression?.let { PropertyFactory.fillExtrusionColor(it) } ?: value?.let { PropertyFactory.fillExtrusionColor(it) }
        else -> null
    }

    /** Mixes the ground read by [read] towards the cover's colour, or puts it back when there is none. */
    fun paint(ground: List<Paint>, cover: Int?, dark: Boolean) {
        val t = target(cover, dark)
        for (p in ground) runCatching {
            val prop = if (p.expression != null) {
                val json = if (t != null) tintExpression(p.expression, t) else p.expression
                property(p.prop, null, Expression.Converter.convert(json))
            } else {
                val v = p.value ?: return@runCatching
                property(p.prop, if (t != null) tintColor(v, t) ?: v else v, null)
            }
            prop?.let { p.layer.setProperties(it) }
        }
    }
}
