package nl.markmaaktmedia.markmysteps.next

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.BreakIterator
import java.util.Locale

/**
 * How long a name may get while it is typed: the same numbers in the web, Android and iPhone app (docs/DESIGN.md).
 * The server allows more on purpose. Names from before, imports and backups stay as they are, so nothing but a field
 * someone types in may use these.
 */
object NameLimit {
    const val Trip = 40
    const val Username = 20
    const val Person = 30
    const val Guest = 30
    const val Stop = 50
    const val Summary = 40
    const val Subtitle = 60

    /** The counter only shows for the last so many characters. */
    const val CounterFrom = 10
}

/** The characters as you see them: an emoji of a family or a flag is one, as on the iPhone. */
fun characters(text: String): List<String> {
    val edges = BreakIterator.getCharacterInstance(Locale.ROOT).apply { setText(text) }
    return buildList {
        var from = edges.first()
        var to = edges.next()
        while (to != BreakIterator.DONE) { add(text.substring(from, to)); from = to; to = edges.next() }
    }
}

/** [caret] is where the cursor belongs when the edit was cut short; null when it was kept whole. */
data class FittedName(val text: String, val caret: Int? = null)

/**
 * What a field keeps of an edit. Taking something away is always fine, also in a name from before that is too long.
 * What is put in only goes as far as there is room: typing stops, and a paste is cut, never the text that was there.
 */
fun fitName(before: String, after: String, limit: Int): FittedName {
    val was = characters(before)
    val now = characters(after)
    if (now.size <= limit) return FittedName(after)
    var head = 0
    while (head < was.size && head < now.size && was[head] == now[head]) head++
    var tail = 0
    while (tail < was.size - head && tail < now.size - head && was[was.size - 1 - tail] == now[now.size - 1 - tail]) tail++
    val put = now.subList(head, now.size - tail)
    if (put.isEmpty()) return FittedName(after)
    val start = now.subList(0, head).joinToString("")
    val room = limit - head - tail
    if (room <= 0) return FittedName(before, start.length)
    val kept = put.take(room).joinToString("")
    return FittedName(start + kept + now.subList(now.size - tail, now.size).joinToString(""), start.length + kept.length)
}

/** A name inside a sentence (a dialog, a notice). One from before the limits is cut there, so the rest can be read. */
fun inSentence(name: String, most: Int = NameLimit.Trip): String =
    characters(name).let { c -> if (c.size <= most) name else c.take(most - 1).joinToString("").trimEnd() + "\u2026" }

/** "34/40" once the end is near (or past it, for a name from before), else nothing. */
fun nameCounter(text: String, limit: Int): String? =
    characters(text).size.let { n -> if (n >= limit - NameLimit.CounterFrom) "$n/$limit" else null }

/**
 * The line you type a name on. Every edit goes through [fitName], and the cursor stays where it was when an
 * edit does not fit.
 */
@Composable
fun NameLine(
    value: String, onChange: (String) -> Unit, limit: Int, style: TextStyle, modifier: Modifier = Modifier, enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default, keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    var kept by remember { mutableStateOf(TextFieldValue(value)) }
    // What the field holds now, also between two keys that come before the next frame.
    var last by remember(value) { mutableStateOf(value) }
    BasicTextField(
        kept.copy(text = value),
        { next ->
            val fit = fitName(last, next.text, limit)
            kept = if (fit.caret == null) next else TextFieldValue(fit.text, TextRange(fit.caret))
            if (fit.text != last) { last = fit.text; onChange(fit.text) }
        },
        singleLine = true, enabled = enabled, textStyle = style, cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = keyboardOptions, keyboardActions = keyboardActions, modifier = modifier,
    )
}

/** "34/40" at the end of a field while you type the last ten characters. In the field, so nothing around it moves. */
@Composable
fun NameCounter(value: String, limit: Int, typing: Boolean) {
    val count = nameCounter(value, limit)
    // The last count stays there while it fades out.
    var last by remember { mutableStateOf("") }
    if (count != null) last = count
    val motion = MaterialTheme.motionScheme
    AnimatedVisibility(
        typing && count != null,
        enter = fadeIn(motion.defaultEffectsSpec()) + expandHorizontally(motion.defaultSpatialSpec(), expandFrom = Alignment.End),
        exit = fadeOut(motion.fastEffectsSpec()) + shrinkHorizontally(motion.fastSpatialSpec(), shrinkTowards = Alignment.End),
    ) {
        Text(
            last, maxLines = 1, softWrap = false,
            style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = 12.5.sp, fontFeatureSettings = "tnum", color = MaterialTheme.colorScheme.onSurfaceVariant),
            modifier = Modifier.padding(start = 10.dp),
        )
    }
}
