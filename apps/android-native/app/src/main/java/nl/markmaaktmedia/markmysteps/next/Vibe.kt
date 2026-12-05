package nl.markmaaktmedia.markmysteps.next

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp

/**
 * Standing out by colour, not by darkness (Mark, all apps): a tile or button that has to read better gets a
 * light, lively tint of a colour with a deep ink of the same colour, never a darker beige under dark text.
 */
object Vibe {
    /** Test only: which of the proposals the figure tiles and the pencil show ("cover", "orange", "mix"). */
    var proposal: String = "cover"

    /** A light, saturated container and a deep ink of the same hue, from any colour. */
    fun pair(base: Color, dark: Boolean): Pair<Color, Color> {
        val hsl = FloatArray(3)
        androidx.core.graphics.ColorUtils.colorToHSL(base.toArgb(), hsl)
        val h = hsl[0]
        val s = hsl[1].coerceIn(0.55f, 0.9f)
        return if (!dark) {
            Color(androidx.core.graphics.ColorUtils.HSLToColor(floatArrayOf(h, s, 0.89f))) to
                Color(androidx.core.graphics.ColorUtils.HSLToColor(floatArrayOf(h, (s + 0.1f).coerceAtMost(0.85f), 0.25f)))
        } else {
            Color(androidx.core.graphics.ColorUtils.HSLToColor(floatArrayOf(h, (s * 0.6f), 0.22f))) to
                Color(androidx.core.graphics.ColorUtils.HSLToColor(floatArrayOf(h, s, 0.84f)))
        }
    }

    /** The tile set of the stats, salmon, teal and apricot in turn, as on the web. */
    val mix = listOf(Color(0xFFE8613C), Color(0xFF2A8F85), Color(0xFFE09A2D), Color(0xFFE8613C))
}

/** The warm, soft shadow that lifts a cream button off the map (Mark's choice D, as on the web). */
fun Modifier.mapLift(shape: Shape, dark: Boolean = false): Modifier =
    if (dark) this else shadow(7.dp, shape, clip = false, ambientColor = Color(0xFF46301A), spotColor = Color(0xFF46301A))
