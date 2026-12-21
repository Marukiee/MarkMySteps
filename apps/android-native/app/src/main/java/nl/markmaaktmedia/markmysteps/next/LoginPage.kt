package nl.markmaaktmedia.markmysteps.next

import dev.chrisbanes.haze.hazeSource
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/*
 * Signing in: the globe turning above, the app's name, and one card with the
 * server, the name and the password. An account with an authenticator app
 * gets a second step for its code. "Bekijk met voorbeelden" opens the app on
 * the invented trips instead.
 */

@Composable
fun LoginPage(
    dark: Boolean, onDone: () -> Unit, onDemo: () -> Unit, mfaPreview: Boolean = false,
    onApproved: () -> Unit = {}, onPending: () -> Unit = {}, onGuest: () -> Unit = {}, onLocal: () -> Unit = {},
    /** Which way in is chosen first: 0 sign in, 1 create account, 2 as a guest. */
    startMode: Int = 0,
    /** Back on signing in itself, when there is somewhere to go back to (the guest's app); otherwise back leaves the app. */
    onLeave: (() -> Unit)? = null,
) {
    var mode by rememberSaveable { androidx.compose.runtime.mutableIntStateOf(startMode) }
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    // Nobody signed in here yet: the server of the share link this person came in through (the trip followed last),
    // else the one the build was given (never in the repo), else empty. So most people only type name and password.
    var server by rememberSaveable { mutableStateOf(Api.base.ifBlank { FollowStore.lastServer() ?: BuildConfig.DEFAULT_SERVER }) }
    var name by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    // A test can open the second step straight away (adb extra mfaPreview) to look at it; that step then never sends anything.
    var mfaToken by remember { mutableStateOf(if (mfaPreview) PreviewToken else null) }
    // No phone at hand: one of the recovery codes instead of the app's code, as on the web.
    var recovery by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    // After the server ended the session it says so here, as on the iPhone.
    var error by remember { mutableStateOf(if (Data.sessionEnded) Lang.text(R.string.login_session_over) else null) }

    fun submit() {
        if (busy) return
        error = null
        busy = true
        scope.launch {
            try {
                val token = mfaToken
                if (token == PreviewToken) { error = Lang.text(R.string.login_preview_note); return@launch }
                if (token == null) {
                    when (val answer = Api.login(server, name, password)) {
                        is Api.Login.NeedsCode -> mfaToken = answer.mfaToken
                        Api.Login.Done -> { password = ""; onDone() }
                    }
                } else {
                    Api.loginCode(token, code)
                    password = ""; code = ""
                    onDone()
                }
            } catch (e: Api.Failure) {
                error = when (e.status) {
                    401 -> if (mfaToken == null) Lang.text(R.string.login_wrong) else {
                        // A wrong code: the boxes empty again, ready for the next one. A recovery code stays to be fixed.
                        if (!recovery) code = ""
                        Lang.text(R.string.login_code_wrong)
                    }
                    429 -> Lang.text(R.string.login_too_often)
                    else -> e.message
                }
            } finally {
                busy = false
            }
        }
    }

    // Back goes a step back, never straight out of the app: from the code to signing in, from creating an account or
    // the guest choice to signing in. The card follows the thumb (predictive), letting go steps back.
    // From the code step back to the password: by the back gesture or the button at the top.
    fun leaveCode() { mfaToken = null; code = ""; recovery = false; error = null }
    val stepBack = rememberPredictiveBack(mfaToken != null || mode != 0 || onLeave != null) {
        when {
            mfaToken != null -> leaveCode()
            mode != 0 -> { mode = 0; error = null }
            else -> onLeave?.invoke()
        }
    }
    // The server is set once and rarely changed: shown as one line you can tap to change, a field only then.
    var editServer by rememberSaveable { mutableStateOf(server.isBlank()) }
    // Sent here by a share page to download the app: that page copied its link (ShareExtras.tsx), so its server is
    // filled in. Only while the field is still empty; the home later offers to follow that trip, without reading again.
    val clipContext = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (server.isNotBlank()) return@LaunchedEffect
        kotlinx.coroutines.delay(500)
        val link = FollowClip.text(clipContext)?.second?.let { FollowLink.parse(it) } ?: return@LaunchedEffect
        // The link may be on an address of its own for sharing: the server says which one is its own.
        val home = runCatching { FollowLink.home(link, FollowBackend.info(link).server).base }.getOrDefault(link.base)
        if (server.isBlank()) { server = home; editServer = false }
    }
    // imePadding shrinks the page above the keyboard, so the focused field is scrolled into view.
    val pageScroll = rememberScrollState()
    val haze = dev.chrisbanes.haze.rememberHazeState()
    Box(Modifier.fillMaxSize().background(cs.background)) {
    Column(Modifier.fillMaxSize().hazeSource(haze).imePadding().verticalScroll(pageScroll)) {
        Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
        // No globe: the brand on its own, the compass in a slowly turning expressive shape, the name and one line.
        Column(Modifier.fillMaxWidth().padding(top = 44.dp, bottom = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val spin = androidx.compose.animation.core.rememberInfiniteTransition(label = "medal")
            val turn by spin.animateFloat(0f, 360f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(40_000, easing = androidx.compose.animation.core.LinearEasing)), label = "turn")
            Box(Modifier.size(120.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.matchParentSize().graphicsLayer { rotationZ = turn }.clip(MaterialShapes.Cookie9Sided.toShape()).background(cs.primaryContainer))
                LineIcon(Glyphs.logo, cs.onPrimaryContainer, size = 58.dp, stroke = 2f)
            }
            Text(
                "MarkMySteps",
                style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(700), fontSize = 34.sp, letterSpacing = (-0.02).em, color = cs.onBackground),
                modifier = Modifier.padding(top = 22.dp),
            )
            Text(
                androidx.compose.ui.res.stringResource(R.string.login_tagline),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = 15.sp, lineHeight = 21.sp, color = cs.onSurfaceVariant),
                modifier = Modifier.padding(top = 6.dp, start = 32.dp, end = 32.dp),
            )
        }
        Column(Modifier.padding(horizontal = 20.dp).followsBack(stepBack)) {
            // The three ways in, as one connected group like Tijdlijn and Routeplanner: the chosen one in colour. The
            // content under it changes with it. On the second step of signing in the group is away.
            val haptics0 = rememberHaptics()
            AnimatedVisibility(mfaToken == null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(androidx.compose.material3.ButtonGroupDefaults.ConnectedSpaceBetween)) {
                    listOf(
                        androidx.compose.ui.res.stringResource(R.string.login_tab_account),
                        androidx.compose.ui.res.stringResource(R.string.local_title),
                    ).forEachIndexed { i, label ->
                        androidx.compose.material3.ToggleButton(
                            // Two choices: with an account (signing in or creating one, in the same place) or as a guest.
                            checked = (mode == 2) == (i == 1),
                            onCheckedChange = { if ((mode == 2) != (i == 1)) { haptics0(Haptic.Tick); error = null; mode = if (i == 1) 2 else 0 } },
                            modifier = Modifier.weight(1f).height(48.dp),
                            shapes = if (i == 0) androidx.compose.material3.ButtonGroupDefaults.connectedLeadingButtonShapes() else androidx.compose.material3.ButtonGroupDefaults.connectedTrailingButtonShapes(),
                            colors = androidx.compose.material3.ToggleButtonDefaults.toggleButtonColors(
                                containerColor = cs.surfaceContainerHigh, contentColor = cs.onSurfaceVariant,
                                checkedContainerColor = cs.primary, checkedContentColor = cs.onPrimary,
                            ),
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) { Text(label, maxLines = 1, style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(600), fontSize = 14.5.sp)) }
                    }
                }
            }
            AnimatedContent(
                if (mfaToken != null) 0 else mode,
                transitionSpec = {
                    // Sign in and create account share the card: only its content and size change, no slide.
                    val inCard = initialState != 2 && targetState != 2
                    val dir = if (targetState > initialState) 1 else -1
                    // What was there goes at once; the new content comes in from the side of the chosen half. A fixed
                    // time and a longer way, the same every tap: the quick spring over an eighth of the width was over
                    // before the eye caught it, so it seemed to slide only some of the time (Mark). iOS does the same.
                    val glide = androidx.compose.animation.core.tween<androidx.compose.ui.unit.IntOffset>(380, easing = androidx.compose.animation.core.CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f))
                    (fadeIn(androidx.compose.animation.core.tween(220)) + slideInHorizontally(glide) { w -> if (inCard) 0 else dir * w / 5 }) togetherWith
                        fadeOut(androidx.compose.animation.core.tween(90)) using androidx.compose.animation.SizeTransform(clip = false)
                },
                label = "loginMode",
            ) { which ->
                Column {
                    when (which) {
                        1 -> RegisterForm(preview = false, onApproved = onApproved, onPending = onPending, onSwitch = { mode = 0 })
                        2 -> GuestCard(onGuest, onLocal)
                        else -> Column {
                Column(
                    // A tap on a field lifts the whole card above the keyboard, not only that field (Mark).
                    Modifier.fillMaxWidth().wholeClearOfKeyboard(room = if (mfaToken != null) CodeLinkRoom else 16.dp).clip(RoundedCornerShape(30.dp)).background(cs.surfaceContainerLow).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AnimatedContent(
                        mfaToken != null,
                        transitionSpec = {
                            (slideInHorizontally { it / 4 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 4 } + fadeOut())
                        },
                        label = "step",
                    ) { second ->
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (!second) {
                                AnimatedContent(editServer, transitionSpec = { fadeIn() togetherWith fadeOut() using androidx.compose.animation.SizeTransform(clip = false) }, label = "server") { editing ->
                                    if (editing) Field(androidx.compose.ui.res.stringResource(R.string.auth_server), server, { server = it }, androidx.compose.ui.res.stringResource(R.string.auth_server_hint), KeyboardType.Uri)
                                    else Row(
                                        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(cs.surfaceContainerHigh).clickable { editServer = true }.padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        LineIcon(Glyphs.cloud, cs.primary, size = 20.dp, stroke = 2f)
                                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                            Text(androidx.compose.ui.res.stringResource(R.string.auth_server), style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(600), fontSize = 12.5.sp, color = cs.onSurfaceVariant))
                                            Text(server.removePrefix("https://").removePrefix("http://"), maxLines = 1, style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = 15.sp, color = cs.onSurface))
                                        }
                                        LineIcon(Glyphs.pencil, cs.onSurfaceVariant, size = 18.dp, stroke = 2f)
                                    }
                                }
                                Field(androidx.compose.ui.res.stringResource(R.string.login_identifier), name, { name = it }, "", KeyboardType.Email, autofill = androidx.compose.ui.autofill.ContentType.Username)
                                Field(androidx.compose.ui.res.stringResource(R.string.auth_password), password, { password = it }, "", KeyboardType.Password, secret = true, done = ::submit, autofill = androidx.compose.ui.autofill.ContentType.Password)
                            } else {
                                // The app's code or a recovery code: each its own words and field, sliding into place.
                                AnimatedContent(recovery, transitionSpec = { (fadeIn() + slideInHorizontally { it / 6 }) togetherWith fadeOut() }, label = "codeKind") { useRecovery ->
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Text(
                                            if (useRecovery) androidx.compose.ui.res.stringResource(R.string.login_recovery_hint)
                                            else androidx.compose.ui.res.stringResource(R.string.login_app_hint),
                                            style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = 14.sp, lineHeight = 20.sp, color = cs.onSurfaceVariant),
                                        )
                                        if (useRecovery) Field(androidx.compose.ui.res.stringResource(R.string.login_recovery_label), code, { v ->
                                            // As typed (the server drops spaces and dashes and ignores case); changing it here fights the keyboard. Never sent by itself.
                                            code = v.take(24)
                                        }, "XXXX-XXXX-XXXX-XXXX", KeyboardType.Ascii, done = ::submit, focusNow = true, room = CodeStepRoom)
                                        // Six boxes, focus at once, and sign in by itself on the sixth digit, as on the web.
                                        else CodeBoxes(code, { code = it }, label = androidx.compose.ui.res.stringResource(R.string.login_code_label),
                                            onComplete = { code = it; submit() }, focusNow = true, room = CodeStepRoom)
                                    }
                                }
                            }
                        }
                    }
                    AnimatedVisibility(error != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                        Text(
                            error ?: "",
                            style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(600), fontSize = 14.sp, color = cs.error),
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                    Button(
                        onClick = ::submit,
                        enabled = !busy && (if (mfaToken == null) server.isNotBlank() && name.isNotBlank() && password.isNotEmpty() else code.count(Char::isLetterOrDigit) >= 6),
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = PaddingValues(vertical = 16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (busy) LoadingIndicator(Modifier.size(24.dp), color = cs.onPrimary)
                        else Text(if (mfaToken == null) androidx.compose.ui.res.stringResource(R.string.login_sign_in) else androidx.compose.ui.res.stringResource(R.string.login_confirm), style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(650), fontSize = 16.sp))
                    }
                    // Not signed up yet: the same card turns into the registration form.
                    AnimatedVisibility(mfaToken == null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                        SwitchLine(androidx.compose.ui.res.stringResource(R.string.login_no_account), androidx.compose.ui.res.stringResource(R.string.auth_create_account)) { mode = 1 }
                    }
                    // On the second step the app's code or a recovery code, in the same place, as on the web.
                    AnimatedVisibility(mfaToken != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CodeKindLink(recovery) { recovery = !recovery; code = ""; error = null } }
                    }
                }
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
        }
    }
        // What scrolls up under the clock for the keyboard blurs softly, as on every other page.
        StatusScrim(pageScroll, haze)
        // On the code step a way back to the password you can see, in the place and look of the back button in
        // Instellingen (Mark). Fixed under the status bar, over the brand's own top margin, so nothing moves when it
        // comes and it stays put when the page scrolls up for the keyboard.
        val motion = MaterialTheme.motionScheme
        androidx.compose.animation.AnimatedVisibility(
            mfaToken != null,
            Modifier.align(Alignment.TopStart).windowInsetsPadding(WindowInsets.statusBars).padding(start = 16.dp, top = 8.dp),
            enter = fadeIn(motion.defaultEffectsSpec()) + androidx.compose.animation.scaleIn(motion.defaultSpatialSpec(), initialScale = 0.85f),
            exit = fadeOut(motion.fastEffectsSpec()) + androidx.compose.animation.scaleOut(motion.fastSpatialSpec(), targetScale = 0.85f),
        ) {
            Box(
                Modifier.size(48.dp).clip(androidx.compose.foundation.shape.CircleShape).background(cs.button).dip { leaveCode() }
                    .semantics { contentDescription = Lang.text(R.string.common_back) },
                contentAlignment = Alignment.Center,
            ) { LineIcon(listOf(P("M19 12H5"), P("m12 19-7-7 7-7")), cs.onButton, size = 22.dp, stroke = 2.2f) }
        }
    }
}

@Composable
private fun Field(
    label: String, value: String, onChange: (String) -> Unit, hint: String, type: KeyboardType,
    secret: Boolean = false, done: (() -> Unit)? = null,
    autofill: androidx.compose.ui.autofill.ContentType? = null, focusNow: Boolean = false,
    room: androidx.compose.ui.unit.Dp = 40.dp,
) {
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    if (focusNow) androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.delay(250); focus.requestFocus() }
    val cs = MaterialTheme.colorScheme
    var show by remember { mutableStateOf(false) }
    Column {
        Text(label, style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(600), fontSize = 14.sp, color = cs.onSurfaceVariant), modifier = Modifier.padding(start = 6.dp, bottom = 6.dp))
        Row(
            Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(18.dp)).background(cs.surfaceContainerHighest).padding(start = 16.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                if (value.isEmpty() && hint.isNotEmpty()) Text(hint, style = TextStyle(fontFamily = Inter, fontSize = 16.sp, color = cs.onSurfaceVariant.copy(alpha = 0.7f)))
                BasicTextField(
                    value, onChange, singleLine = true,
                    textStyle = TextStyle(fontFamily = Inter, fontSize = 16.sp, color = cs.onSurface),
                    cursorBrush = SolidColor(cs.primary),
                    visualTransformation = if (secret && !show) PasswordVisualTransformation() else VisualTransformation.None,
                    keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = if (done != null) ImeAction.Done else ImeAction.Next, autoCorrectEnabled = false),
                    keyboardActions = KeyboardActions(onDone = { done?.invoke() }),
                    // Tells password managers what this field is, so they offer to fill it.
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).clearOfKeyboard(room = room)
                        .then(if (autofill != null) Modifier.semantics { contentType = autofill } else Modifier),
                )
            }
            if (secret) {
                Box(Modifier.size(42.dp).clip(CircleShape).clickable { show = !show }, contentAlignment = Alignment.Center) {
                    LineIcon(
                        if (show) listOf(P("M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12Z"), C(12f, 12f, 3f))
                        else listOf(P("M3 3l18 18"), P("M10.6 5.1A10 10 0 0 1 12 5c6.5 0 10 7 10 7a17 17 0 0 1-3 3.9M6.6 6.6A17 17 0 0 0 2 12s3.5 7 10 7a9.6 9.6 0 0 0 5.4-1.6"), P("M9.9 9.9a3 3 0 0 0 4.2 4.2")),
                        cs.onSurfaceVariant, size = 20.dp,
                    )
                }
            } else Spacer(Modifier.size(10.dp))
        }
    }
}

/** Under the code field: the button and the switch to a recovery code, all kept above the keyboard. */
private val CodeStepRoom = 150.dp

/** Under the card on the code step: the switch to a recovery code (its 10 dp, a 40 dp button) and some air. */
private val CodeLinkRoom = 70.dp

/** The second step opened by a test to look at it: nothing is ever sent with it. */
private const val PreviewToken = "preview"
