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
    /** The cover's colour to tint with, or [fallback] when the cover is nearly grey (its hue would be noise). */
    fun toneOf(cover: Color?, fallback: Color): Color {
        if (cover == null) return fallback
        val hsl = FloatArray(3)
        androidx.core.graphics.ColorUtils.colorToHSL(cover.toArgb(), hsl)
        return if (hsl[1] < 0.12f) fallback else cover
    }

    /**
     * The colour a trip's row is tinted with: the cover's, or the trip's own when the cover is nearly grey, brought
     * to one fixed lightness (hue and saturation kept, saturation at least 0.4) so a dark cover never makes the row
     * darker than the plain surface. Colour, not darker.
     */
    fun rowTint(cover: Color?, fallback: Color): Color {
        val hsl = FloatArray(3)
        androidx.core.graphics.ColorUtils.colorToHSL(toneOf(cover, fallback).toArgb(), hsl)
        hsl[1] = hsl[1].coerceAtLeast(0.4f)
        hsl[2] = 0.62f
        return Color(androidx.core.graphics.ColorUtils.HSLToColor(hsl))
    }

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
}

/** The warm, soft shadow that lifts a cream button off the map (Mark's choice D, as on the web). */
fun Modifier.mapLift(shape: Shape, dark: Boolean = false, lift: Float = 1f): Modifier =
    if (dark || lift <= 0.01f) this else shadow(7.dp * lift, shape, clip = false, ambientColor = Color(0xFF46301A), spotColor = Color(0xFF46301A))

/**
 * Round icon buttons and the chips beside them (back, close, bell, edit, a page's own actions): the app's lively
 * tonal colour with a deep ink, instead of a darker beige under a dark icon. One pair, so every screen matches.
 */
val androidx.compose.material3.ColorScheme.button: Color get() = primaryContainer
val androidx.compose.material3.ColorScheme.onButton: Color get() = onPrimaryContainer

/**
 * A filled tonal button in the app's own tonal pair (Niet nu, Annuleren, Later, a second action on a card): a lively
 * tint with its deep ink, never Material's pale secondary container (Mark).
 */
@androidx.compose.runtime.Composable
fun tonalButtonColors(): androidx.compose.material3.ButtonColors {
    val cs = androidx.compose.material3.MaterialTheme.colorScheme
    return androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(containerColor = cs.button, contentColor = cs.onButton)
}
