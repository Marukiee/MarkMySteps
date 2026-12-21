package nl.markmaaktmedia.markmysteps.next

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

/** The newest photo of each trip as it was on this phone's last visit, so the button only comes for photos that are new since. */
object NewestSeen {
    private fun prefs(c: Context) = c.getSharedPreferences("mms.next.ui", Context.MODE_PRIVATE)
    /** Null on the first visit. */
    fun get(c: Context, tripId: String): Long? = prefs(c).getLong("newestSeen.$tripId", 0L).takeIf { it > 0 }
    /** Only ever later: a list that came in short does not make old photos new again. */
    fun raise(c: Context, tripId: String, photos: List<Media>) {
        val now = photos.lastOrNull()?.moment ?: return
        if (now > (get(c, tripId) ?: 0L)) prefs(c).edit().putLong("newestSeen.$tripId", now).apply()
    }
}

/** When it was taken, to tell which is newer: the moment itself, or its day when no more than that is known. */
private val Media.moment: Long get() = if (at > 0) at else takenAt.toEpochDay() * 86_400_000L

/**
 * The day the newest photos of [photos] (oldest first) were taken, when they are new since [seen] (the newest one of the
 * visit before; null is the first visit, when all of them are) and there is something to skip: with every photo on one day
 * that day already stands at the top, and a button to it would go nowhere.
 */
fun newestDayToJump(photos: List<Media>, seen: Long?): LocalDate? =
    photos.lastOrNull()?.takeIf { it.takenAt != photos.first().takenAt && (seen == null || it.moment > seen) }?.takenAt

/**
 * On a trip that is under way with photos you have not seen yet: one button to the newest ones in the timeline, with the
 * three newest as small round photos at its start, above Tijdlijn and Routeplanner (Mark). A step fuller than the figures'
 * tint, so it reads as the button it is.
 */
@Composable
fun NewestPhotosButton(photos: List<Media>, modifier: Modifier = Modifier, onGo: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val haptics = rememberHaptics()
    val (fill, ink) = Vibe.strong(cs.primaryContainer, cs.background.luminance() < 0.5f)
    Row(
        modifier.fillMaxWidth().clip(CircleShape).background(fill).dip { haptics(Haptic.Tap); onGo() }.padding(start = 10.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        PhotoStack(photos.takeLast(3).reversed().map { it.id }, ring = cs.primaryContainer)
        Text(
            stringResource(R.string.timeline_newest), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(650), fontSize = 15.sp, lineHeight = 20.sp, color = ink),
            modifier = Modifier.weight(1f),
        )
        LineIcon(Glyphs.chevronRight, ink, size = 18.dp, stroke = 2.2f)
    }
}
