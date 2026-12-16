package nl.markmaaktmedia.markmysteps.next

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** How many digits a code from an authenticator app has. */
const val CodeLength = 6

/** Only the digits of what was typed or pasted, at most six: "123 456" and "12-34-56" both give 123456. */
fun codeDigits(raw: String): String = raw.filter { it in '0'..'9' }.take(CodeLength)

/**
 * The code after an edit. A whole code that arrives at once (pasted, filled in by a password manager, the keyboard's
 * suggestion) replaces what was there, wherever it landed; otherwise the digits as they stand. So pasting into the
 * fourth box after three typed digits gives the pasted code, not three old digits and the first three pasted.
 */
fun nextCode(old: String, new: String): String {
    var start = 0
    while (start < old.length && start < new.length && old[start] == new[start]) start++
    var end = 0
    while (end < old.length - start && end < new.length - start && old[old.length - 1 - end] == new[new.length - 1 - end]) end++
    val added = codeDigits(new.substring(start, new.length - end))
    return if (added.length == CodeLength) added else codeDigits(new)
}

/**
 * A code from an authenticator app as six boxes, one digit each, so you see it is six digits (Mark). Underneath it is
 * one field: typing moves on a box, deleting goes a box back and clears it, and a pasted or filled code spreads over all
 * six at once. The box being filled has the accent edge. [onComplete] gets the code the moment the sixth digit is in.
 */
@Composable
fun CodeBoxes(
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    onComplete: ((String) -> Unit)? = null,
    focusNow: Boolean = false,
    enabled: Boolean = true,
    room: Dp = 24.dp,
) {
    val cs = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    if (focusNow) LaunchedEffect(Unit) { kotlinx.coroutines.delay(250); focus.requestFocus() }
    // The caret always after the last digit: a tap anywhere means "go on here", as in the code fields people know.
    val field = TextFieldValue(value, TextRange(value.length))
    // The real text and its handles stay out of sight: the boxes show it.
    CompositionLocalProvider(LocalTextSelectionColors provides TextSelectionColors(Color.Transparent, Color.Transparent)) {
        Column(modifier) {
            if (label != null) {
                Text(label, style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(600), fontSize = 14.sp, color = cs.onSurfaceVariant), modifier = Modifier.padding(start = 6.dp, bottom = 6.dp))
            }
            BasicTextField(
                field,
                { v ->
                    val next = nextCode(value, v.text)
                    if (next != value) {
                        onChange(next)
                        if (next.length == CodeLength && value.length < CodeLength) onComplete?.invoke(next)
                    }
                },
                enabled = enabled,
                singleLine = true,
                textStyle = TextStyle(color = Color.Transparent, fontSize = 1.sp),
                cursorBrush = SolidColor(Color.Transparent),
                // Number, not NumberPassword: the keyboard only offers a copied code on a field that is not a password.
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done, autoCorrectEnabled = false),
                keyboardActions = KeyboardActions(onDone = { if (value.length == CodeLength) onComplete?.invoke(value) }),
                // Tells password managers and the keyboard this wants a one-time code, so they offer to fill it.
                modifier = Modifier.fillMaxWidth().clearOfKeyboard(room).focusRequester(focus).onFocusChanged { focused = it.isFocused }
                    .semantics { contentType = androidx.compose.ui.autofill.ContentType.SmsOtpCode },
                decorationBox = { inner ->
                    androidx.compose.foundation.layout.BoxWithConstraints {
                        // As tall as the fields around them (54 dp), lower only where six get narrow, as in a dialog.
                        val gap = 8.dp
                        val boxHeight = ((maxWidth - gap * (CodeLength - 1)) / CodeLength / 0.8f).coerceIn(44.dp, 54.dp)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                            for (i in 0 until CodeLength) {
                                val here = focused && i == value.length.coerceAtMost(CodeLength - 1)
                                val edge by animateColorAsState(if (here) cs.primary else Color.Transparent, MaterialTheme.motionScheme.fastEffectsSpec(), label = "box")
                                Box(
                                    Modifier.weight(1f).height(boxHeight).clip(RoundedCornerShape(16.dp)).background(cs.surfaceContainerHighest)
                                        .border(2.dp, edge, RoundedCornerShape(16.dp)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        value.getOrNull(i)?.toString() ?: "",
                                        style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(600), fontSize = 24.sp, color = cs.onSurface),
                                    )
                                }
                            }
                        }
                        Box(Modifier.matchParentSize()) { inner() }
                    }
                },
            )
        }
    }
}

/**
 * Where a code from the app or a recovery code will do: the six boxes, and under them the switch to a recovery code in
 * a plain field, as on the sign-in screen. Switching empties what was typed.
 */
@Composable
fun CodeOrRecovery(value: String, onChange: (String) -> Unit, recovery: Boolean, onRecovery: (Boolean) -> Unit, room: Dp = 24.dp) {
    val haptics = rememberHaptics()
    Column {
        if (recovery) FormField(
            androidx.compose.ui.res.stringResource(R.string.login_recovery_label), value, { onChange(it.take(24)) },
            hint = "XXXX-XXXX-XXXX-XXXX", type = KeyboardType.Password, secret = true, room = room,
        )
        else CodeBoxes(value, onChange, label = androidx.compose.ui.res.stringResource(R.string.account_2fa_code), room = room)
        // The words start where the label above the field starts.
        androidx.compose.material3.TextButton(
            onClick = { haptics(Haptic.Tick); onChange(""); onRecovery(!recovery) },
            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 6.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            modifier = Modifier.padding(top = 2.dp),
        ) {
            Text(
                androidx.compose.ui.res.stringResource(if (recovery) R.string.auth_use_app_code else R.string.auth_use_recovery),
                style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(600), fontSize = 15.sp),
            )
        }
    }
}
