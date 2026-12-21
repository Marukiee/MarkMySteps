package nl.markmaaktmedia.markmysteps.next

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

/**
 * The day the newest photos of [photos] (oldest first) were taken, when there is something to skip: with every photo
 * on one day that day already stands at the top, and a button to it would go nowhere.
 */
fun newestDayToJump(photos: List<Media>): LocalDate? =
    photos.lastOrNull()?.takenAt?.takeIf { it != photos.first().takenAt }

/**
 * On a trip that is under way: one button to the newest photos in the timeline, with the three newest as small round
 * photos at its start, as on a shared trip's page on the web (Mark). A step fuller than the figures' tint, so it reads
 * as the button it is.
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
