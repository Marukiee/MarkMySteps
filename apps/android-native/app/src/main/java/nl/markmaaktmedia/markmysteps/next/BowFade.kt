package nl.markmaaktmedia.markmysteps.next

import kotlin.math.hypot
import kotlin.math.min

/**
 * How much of a flight bow shows at a point [k] times as far from the globe's middle as the ground, with [near] the way it
 * faces (1 straight at us, 0 on the horizon, below 0 past it): whole on our side, fading slowly over the horizon, and
 * nothing from where the globe is in front of it. The higher the bow, the further past the horizon that is, but never
 * further than a short way. The same on iOS (GlobeTour.swift) and the web (bowFade.ts).
 */
internal fun bowShow(near: Double, k: Double): Double {
    // Well before the globe really covers it, so coming down to land past the horizon is a slow fade as well.
    val gone = -0.18 * min(1.0, (k - 1) / 0.1)
    val t = ((near - gone) / 0.36).coerceIn(0.0, 1.0)
    return t * t * (3 - 2 * t)
}

/** In how many steps a bow fades. */
internal const val BOW_LEVELS = 10

/**
 * The dashes of a bow that goes over the horizon, [dash] long and one every [step], laid out one by one from where the
 * flight leaves. [add] gets how much of each shows (1 is hardly there, [BOW_LEVELS] is whole) and its two ends; what is
 * behind the globe is left out. The points are [n] times x, y in [at], with what shows of each in [show].
 */
internal inline fun fadingDashes(
    at: FloatArray, show: FloatArray, n: Int, dash: Float, step: Float,
    add: (level: Int, x1: Float, y1: Float, x2: Float, y2: Float) -> Unit,
) {
    var gone = 0f
    var next = 0f
    for (i in 1 until n) {
        val ax = at[i * 2 - 2]
        val ay = at[i * 2 - 1]
        val len = hypot(at[i * 2] - ax, at[i * 2 + 1] - ay)
        if (len <= 0f) continue
        val ux = (at[i * 2] - ax) / len
        val uy = (at[i * 2 + 1] - ay) / len
        while (next < gone + len) {
            val d = next - gone
            val level = ((show[i - 1] + (show[i] - show[i - 1]) * (d / len)) * BOW_LEVELS + 0.5f).toInt()
            if (level > 0) add(level, ax + ux * d, ay + uy * d, ax + ux * (d + dash), ay + uy * (d + dash))
            next += step
        }
        gone += len
    }
}
