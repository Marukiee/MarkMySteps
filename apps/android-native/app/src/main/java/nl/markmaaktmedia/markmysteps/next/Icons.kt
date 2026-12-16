package nl.markmaaktmedia.markmysteps.next

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The web app's line icons, from the same SVG path data (24 by 24, round
 * caps and joins), so a stroke here is the stroke there.
 */
sealed interface Shape24
data class P(val d: String) : Shape24
data class C(val cx: Float, val cy: Float, val r: Float) : Shape24

object Glyphs {
    val compass = listOf(C(12f, 12f, 9f), P("m15.5 8.5-2 5-5 2 2-5Z"))
    val logo = listOf(C(12f, 12f, 9.4f), P("m16.4 7.6-2.5 6.3-6.3 2.5 2.5-6.3Z"))
    val friends = listOf(C(9f, 8f, 3.2f), P("M2.8 19.5a6.2 6.2 0 0 1 12.4 0"), C(17f, 9.5f, 2.4f), P("M15.4 14.6a5 5 0 0 1 5.8 4.9"))
    val settings = listOf(
        C(12f, 12f, 3f),
        P("M19.4 15a1.7 1.7 0 0 0 .34 1.87l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.7 1.7 0 0 0-1.87-.34 1.7 1.7 0 0 0-1 1.55V21a2 2 0 1 1-4 0v-.09a1.7 1.7 0 0 0-1-1.55 1.7 1.7 0 0 0-1.87.34l-.06.06a2 2 0 1 1-2.83-2.83l.06-.06A1.7 1.7 0 0 0 4.6 15a1.7 1.7 0 0 0-1.55-1H3a2 2 0 1 1 0-4h.09a1.7 1.7 0 0 0 1.55-1 1.7 1.7 0 0 0-.34-1.87l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06a1.7 1.7 0 0 0 1.87.34h.01a1.7 1.7 0 0 0 1-1.55V3a2 2 0 1 1 4 0v.09a1.7 1.7 0 0 0 1 1.55 1.7 1.7 0 0 0 1.87-.34l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06a1.7 1.7 0 0 0-.34 1.87v.01a1.7 1.7 0 0 0 1.55 1H21a2 2 0 1 1 0 4h-.09a1.7 1.7 0 0 0-1.55 1Z"),
    )
    val hourglass = listOf(P("M7 4h10M7 20h10"), P("M7 4c0 4 3 5 5 8 2-3 5-4 5-8"), P("M7 20c0-4 3-5 5-8 2 3 5 4 5 8"))
    val plus = listOf(P("M12 5v14"), P("M5 12h14"))
    val chevronRight = listOf(P("m9 18 6-6-6-6"))
    /** Card sizes in the trip menu: chosen for you, one big card, a row. */
    val cardAuto = listOf(P("M12 3.5l1.9 4.9 4.9 1.9-4.9 1.9L12 17.1l-1.9-4.9-4.9-1.9 4.9-1.9Z"), P("M18.5 15.5l.8 2 2 .8-2 .8-.8 2-.8-2-2-.8 2-.8Z"))
    val cardLarge = listOf(P("M5 4h14a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2Z"), P("M7 16h6"))
    val cardRow = listOf(P("M5 8h14a2 2 0 0 1 2 2v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4a2 2 0 0 1 2-2Z"), P("M7 12h.01"), P("M11 12h6"))
    val check = listOf(P("m5 12 5 5 9-10"))
    /** Opens outside the app, in the browser. */
    val external = listOf(P("M14 4h6v6"), P("M20 4 11 13"), P("M18 14v4a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h4"))
    val signOut = listOf(P("M9 20H6a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2h3"), P("m15 16 4-4-4-4"), P("M19 12H9"))
    val link = listOf(P("M10 13a5 5 0 0 0 7.54.54l3-3a5 5 0 0 0-7.07-7.07l-1.72 1.71"), P("M14 11a5 5 0 0 0-7.54-.54l-3 3a5 5 0 0 0 7.07 7.07l1.71-1.71"))
    val globe = listOf(C(12f, 12f, 9f), P("M3 12h18"), P("M12 3a14 14 0 0 1 0 18a14 14 0 0 1 0-18Z"))
    /** The world: two latitudes and a curved meridian, for a name a visitor gave (Mark: the plain globe was not nice). */
    val world = listOf(C(12f, 12f, 9f), P("M3.6 9h16.8M3.6 15h16.8"), P("M11.5 3a17 17 0 0 0 0 18M12.5 3a17 17 0 0 1 0 18"))
    val distance = listOf(P("M4 6v12"), P("M20 6v12"), P("M4 12h16"), P("m8 9-3 3 3 3"), P("m16 9 3 3-3 3"))
    val pin = listOf(P("M20 10c0 6-8 12-8 12s-8-6-8-12a8 8 0 0 1 16 0Z"), C(12f, 10f, 3f))
    val dotsCircles = listOf(C(5f, 12f, 1.6f), C(12f, 12f, 1.6f), C(19f, 12f, 1.6f))
    val car = listOf(
        P("M2.5 16.4V13.7c0-.6.36-1.14.92-1.36L6 11.2l2.2-2.9c.4-.53 1.03-.85 1.7-.85h4.2c.67 0 1.3.32 1.7.85l2.2 2.9 2.58 1.14c.56.22.92.76.92 1.36v2.7"),
        P("M6 11.2h12"), P("M12 7.45v3.75"), P("M2.5 16.4h2.6M9.1 16.4h5.8M18.9 16.4h2.6"), C(7.1f, 16.5f, 2f), C(16.9f, 16.5f, 2f),
    )
    val train = listOf(
        P("M5 6.5A3.5 3.5 0 0 1 8.5 3h7A3.5 3.5 0 0 1 19 6.5V14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2Z"),
        P("M5.5 10.5h13"), P("M12 3v7.5"), P("M8.6 13.2h.01M15.4 13.2h.01"), P("M8.6 16v3.4M15.4 16v3.4"),
    )
    val plane = listOf(P("M12 2c1.1 0 1.8 1.5 1.8 3.4v3.3l7.7 4.5v2.2l-7.7-2.4v4.2l2.8 1.9v1.9L12 19.9l-4.6 1.1v-1.9l2.8-1.9v-4.2L2.5 15.4v-2.2l7.7-4.5V5.4C10.2 3.5 10.9 2 12 2Z"))
    val person = listOf(C(12f, 8f, 3.6f), P("M5 20c0-3.6 3.1-6 7-6s7 2.4 7 6"))
    val lock = listOf(P("M7 11h10a2 2 0 0 1 2 2v6a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2v-6a2 2 0 0 1 2-2Z"), P("M8 11V7a4 4 0 0 1 8 0v4"))
    val shield = listOf(P("M12 3 5 6v6c0 4 3 6.5 7 9 4-2.5 7-5 7-9V6l-7-3Z"), P("m9 12 2 2 4-4"))
    val bell = listOf(P("M6 9a6 6 0 0 1 12 0c0 5 2 6 2 6H4s2-1 2-6Z"), P("M10 20a2 2 0 0 0 4 0"))
    val sun = listOf(C(12f, 12f, 4f), P("M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"))
    val moon = listOf(P("M20 14.5A8.5 8.5 0 0 1 9.5 4a7.5 7.5 0 1 0 10.5 10.5Z"))
    val sparkle = listOf(P("M12 3c.6 4.6 2.4 6.4 7 7-4.6.6-6.4 2.4-7 7-.6-4.6-2.4-6.4-7-7 4.6-.6 6.4-2.4 7-7Z"), P("M19 16v4M17 18h4"))
    val code = listOf(P("m16 18 6-6-6-6"), P("m8 6-6 6 6 6"))
    val share = listOf(P("M12 15V3"), P("m7 8 5-5 5 5"), P("M5 13v6a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-6"))
    val file = listOf(P("M14 3H7a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V8Z"), P("M14 3v5h5"))
    val download = listOf(P("M12 3v12"), P("m7 11 5 5 5-5"), P("M4 20h16"))
    val help = listOf(C(12f, 12f, 9f), P("M9.5 9.5a2.5 2.5 0 1 1 3.5 2.3c-.7.4-1 .9-1 1.7"), P("M12 17h.01"))
    // Balanced in its box: the tip bottom left, the end top right, nothing sticking out.
    val pencil = listOf(P("M16.6 4.4a2.1 2.1 0 0 1 3 3L8.2 18.8 4 20l1.2-4.2Z"), P("m14.6 6.4 3 3"))
    val photo = listOf(P("M5 4h14a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2Z"), C(9f, 9.5f, 1.8f), P("m21 15-5-5L5 20"))
    val bus = listOf(P("M7 4h10a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2Z"), P("M5 11h14"), P("M8 16v2M16 16v2"), P("M7.5 13.5h.01M16.5 13.5h.01"))
    val boat = listOf(P("M3 15h18l-2 4a2 2 0 0 1-1.8 1H6.8A2 2 0 0 1 5 19l-2-4Z"), P("M5 15V9a2 2 0 0 1 2-2h6l4 4v4"), P("M10 7V4"))
    val minus = listOf(P("M5 12h14"))
    val trash = listOf(P("M4 7h16"), P("M10 11v6M14 11v6"), P("M6 7l1 12a2 2 0 0 0 2 2h6a2 2 0 0 0 2-2l1-12"), P("M9 7V4h6v3"))
    val search = listOf(C(11f, 11f, 7f), P("m20 20-3.5-3.5"))
    val camera = listOf(P("M4 8h3l1.5-2h7L17 8h3a1 1 0 0 1 1 1v9a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V9a1 1 0 0 1 1-1Z"), C(12f, 13f, 3.2f))
    val arrowRight = listOf(P("M5 12h14"), P("m13 6 6 6-6 6"))
    val wifiOff = listOf(P("M12 20h.01"), P("M8.5 16.43a5 5 0 0 1 7 0"), P("M5 12.86a10 10 0 0 1 5.17-2.69"), P("M19 12.86a10 10 0 0 0-2-1.52"), P("M2 8.82a15 15 0 0 1 4.18-2.64"), P("M22 8.82A15 15 0 0 0 10.71 5.06"), P("m2 2 20 20"))
    val cloud = listOf(P("M7 18h10a4 4 0 0 0 .6-7.96A6 6 0 0 0 6.2 9.1 4.5 4.5 0 0 0 7 18Z"))
    // A heart that reads as one at a glance: two round tops and a point (Mark: the old one was a blob), as on the web.
    val heart = listOf(P("M19 14c1.49-1.46 3-3.21 3-5.5A5.5 5.5 0 0 0 16.5 3c-1.76 0-3 .5-4.5 2-1.5-1.5-2.74-2-4.5-2A5.5 5.5 0 0 0 2 8.5c0 2.3 1.5 4.05 3 5.5l7 7Z"))
    /** Lines of text: a photo with a story. */
    val lines = listOf(P("M4.5 7h15"), P("M4.5 12h15"), P("M4.5 17h9"))
    val comment = listOf(P("M20.5 11.6a8.1 8.1 0 0 1-11.7 7.3L3.8 20l1.2-4.7a8.1 8.1 0 1 1 15.5-3.7Z"))
    val send = listOf(P("M4.5 12h11"), P("M3.6 4.4 20.4 12 3.6 19.6l2.6-7.6Z"))
    /** A paper plane flying up and to the right. Most of its weight sits top right, so it is moved 1.2 down and to
     *  the left to look centred in a round shape (Mark: the onboarding's share page). */
    val sendTilted = listOf(
        P("M13.336 22.886a.5.5 0 0 0 .937-.024l6.5-19a.496.496 0 0 0-.635-.635l-19 6.5a.5.5 0 0 0-.024.937l7.93 3.18a2 2 0 0 1 1.112 1.11z"),
        P("m20.654 3.347-10.94 10.939"),
    )
    val rain = listOf(P("M7 15h10a4 4 0 0 0 .6-7.96A6 6 0 0 0 6.2 6.1 4.5 4.5 0 0 0 7 15Z"), P("M9 18l-1 2M13 18l-1 2M17 18l-1 2"))
    val snow = listOf(P("M7 14h10a4 4 0 0 0 .6-7.96A6 6 0 0 0 6.2 5.1 4.5 4.5 0 0 0 7 14Z"), P("M9 18h.01M13 18h.01M11 21h.01M15 21h.01"))
    val storm = listOf(P("M7 14h10a4 4 0 0 0 .6-7.96A6 6 0 0 0 6.2 5.1 4.5 4.5 0 0 0 7 14Z"), P("m12 15-2 4h3l-2 4"))
    val partly = listOf(C(8f, 9f, 3f), P("M8 3v1.5M3 9h1.5M4.5 5.5l1 1"), P("M10 18h8a3.5 3.5 0 0 0 .5-6.97A5 5 0 0 0 9.2 10.2 3.9 3.9 0 0 0 10 18Z"))
    val grip = listOf(C(9f, 6f, 1.3f), C(15f, 6f, 1.3f), C(9f, 12f, 1.3f), C(15f, 12f, 1.3f), C(9f, 18f, 1.3f), C(15f, 18f, 1.3f))
}

private val parsed = HashMap<String, Path>()

private fun pathOf(d: String): Path = parsed.getOrPut(d) { PathParser().parsePathString(d).toPath() }

@Composable
fun LineIcon(
    shapes: List<Shape24>,
    color: Color,
    size: Dp = 24.dp,
    stroke: Float = 2f,
    filled: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val list = remember(shapes) { shapes }
    Canvas(modifier.size(size)) {
        val k = this.size.minDimension / 24f
        scale(k, pivot = Offset.Zero) {
            val style = if (filled) Fill else Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
            for (s in list) when (s) {
                is P -> drawPath(pathOf(s.d), color, style = style)
                is C -> drawCircle(color, radius = s.r, center = Offset(s.cx, s.cy), style = style)
            }
        }
    }
}
