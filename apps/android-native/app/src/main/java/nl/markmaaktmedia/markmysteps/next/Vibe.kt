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

/**
 * A step livelier than a light tint such as [Vibe.pair]'s: a clear colour of the same hue that stands off a beige card,
 * with a deep ink. For a control that has to be seen on a card, such as the nights stepper (Mark: the light tint melted
 * into the beige). More colour, not a darker grey.
 */
fun Vibe.strong(tint: Color, dark: Boolean): Pair<Color, Color> {
    val hsl = FloatArray(3)
    androidx.core.graphics.ColorUtils.colorToHSL(tint.toArgb(), hsl)
    val h = hsl[0]
    val s = hsl[1].coerceIn(0.5f, 0.85f)
    // A warm cover is the beige card's own hue: there it gets more colour, or it melts into the card again
    // (Grado, Mark). 1 at an orange brown, nothing from yellow green or pink on.
    val near = kotlin.math.cos(Math.toRadians((h - 30f).toDouble())).toFloat().coerceAtLeast(0f)
    return if (!dark) {
        Color(androidx.core.graphics.ColorUtils.HSLToColor(floatArrayOf(h, (s + 0.25f * near).coerceAtMost(0.9f), 0.78f - 0.04f * near))) to
            Color(androidx.core.graphics.ColorUtils.HSLToColor(floatArrayOf(h, (s + 0.1f).coerceAtMost(0.9f), 0.2f)))
    } else {
        Color(androidx.core.graphics.ColorUtils.HSLToColor(floatArrayOf(h, s * 0.7f, 0.3f))) to
            Color(androidx.core.graphics.ColorUtils.HSLToColor(floatArrayOf(h, s, 0.88f)))
    }
}

/**
 * The warm, soft shadow that lifts a cream button off the map (Mark's choice D, as on the web). Lighter since
 * December 2026: at 7 dp it was heavy, and round the single back button it read as a darker colour (Mark).
 */
fun Modifier.mapLift(shape: Shape, dark: Boolean = false, lift: Float = 1f): Modifier =
    if (dark || lift <= 0.01f) this else shadow(4.dp * lift, shape, clip = false, ambientColor = Color(0xA646301A), spotColor = Color(0xA646301A))

/**
 * Round icon buttons and the chips beside them (back, close, bell, edit, a page's own actions): the app's lively
 * tonal colour with a deep ink, instead of a darker beige under a dark icon. One pair, so every screen matches.
 */
val androidx.compose.material3.ColorScheme.button: Color get() = primaryContainer
val androidx.compose.material3.ColorScheme.onButton: Color get() = onPrimaryContainer

/**
 * A second button next to a main one (Niet nu, Annuleren, Later, a second action on a card), in the look of the
 * unselected Routeplanner tab: a calm beige a step darker than what it sits on, with grey-blue text (Mark). Pale peach
 * or orange on light orange melted into the beige around it.
 */
@androidx.compose.runtime.Composable
fun secondaryButtonContainer(): androidx.compose.ui.graphics.Color = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerHighest

@androidx.compose.runtime.Composable
fun secondaryButtonInk(): androidx.compose.ui.graphics.Color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant

@androidx.compose.runtime.Composable
fun tonalButtonColors(): androidx.compose.material3.ButtonColors =
    androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(containerColor = secondaryButtonContainer(), contentColor = secondaryButtonInk())
