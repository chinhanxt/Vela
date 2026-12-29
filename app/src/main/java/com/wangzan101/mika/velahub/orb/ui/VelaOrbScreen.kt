package com.wangzan101.mika.velahub.orb.ui

import android.Manifest
import android.app.Activity
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.wangzan101.mika.BuildConfig
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.R
import com.wangzan101.mika.chat.ui.ExchangeStatus
import com.wangzan101.mika.settings.Prerequisites
import com.wangzan101.mika.settings.Problem
import com.wangzan101.mika.ui.theme.MikaIcons
import com.wangzan101.mika.ui.theme.MikaTheme
import com.wangzan101.mika.ui.theme.systemBarsFor
import com.wangzan101.mika.velahub.callscam.VelaCallScamGuardian
import com.wangzan101.mika.velahub.orb.AnswerButtons
import com.wangzan101.mika.velahub.orb.Lean
import com.wangzan101.mika.velahub.orb.PillButton
import com.wangzan101.mika.velahub.orb.RoundButton
import com.wangzan101.mika.velahub.orb.VelaGrey
import com.wangzan101.mika.velahub.orb.VelaInk
import com.wangzan101.mika.velahub.orb.VelaInkSoft
import com.wangzan101.mika.velahub.orb.VelaMicRed
import com.wangzan101.mika.velahub.orb.VelaMoment
import com.wangzan101.mika.velahub.orb.VelaNeed
import com.wangzan101.mika.velahub.orb.VelaOrb
import com.wangzan101.mika.velahub.orb.VelaRed
import com.wangzan101.mika.velahub.orb.VelaScene
import com.wangzan101.mika.velahub.orb.VelaTalk
import com.wangzan101.mika.velahub.orb.VelaWork
import com.wangzan101.mika.velahub.orb.appNames
import com.wangzan101.mika.velahub.orb.velaScene
import com.wangzan101.mika.velahub.orb.velaWork
import com.wangzan101.mika.voice.HoldToTalk
import com.wangzan101.mika.voice.VoicePlayback
import com.wangzan101.mika.voice.ui.MicDenial
import com.wangzan101.mika.voice.ui.VoiceCopy
import com.wangzan101.mika.voice.ui.VoiceSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where the pages that need hands (not words) are opened from this screen. */
internal class VelaExits(
    val settings: () -> Unit, val addModel: () -> Unit, val accessibility: () -> Unit,
    val speech: () -> Unit, val voicePacks: () -> Unit,
)

/**
 * The whole of Vela: one orb, one caption, a microphone and a way out. Everything else is asked for in plain words.
 *
 * One tap on the microphone starts a conversation: Vela answers aloud and then listens again by itself, until nobody
 * speaks, the X is pressed or the screen is left. [showLast] rises when a conversation was opened from a notification.
 */
@Composable
internal fun VelaOrbScreen(app: MikaApp, check: Prerequisites.Check, exits: VelaExits, showLast: Int = 0) {
    val vm = app.chat
    val ui by vm.ui.collectAsState()
    val talk = app.talk
    val playback by vm.voice.collectAsState()
    val phoneVoice by app.reflex.systemSpeaking.collectAsState()
    val work by remember(app) { app.taskState.velaWork(appNames(app)) }.collectAsState(VelaWork())
    val still = MikaTheme.reduceMotion
    val activity = LocalContext.current.let { c -> generateSequence(c) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull() }
    val view = LocalView.current
    var typing by remember { mutableStateOf(false) }
    val last = ui.exchanges.lastOrNull()?.takeIf { ui.exchanges.size > talk.from }
    val speaking = phoneVoice || playback is VoicePlayback.Playing
    val voice by talk.hold.state.collectAsState()
    val live = talk.live.view
    val listening = live?.phase == com.wangzan101.mika.velahub.live.LivePhase.Listening || voice is HoldToTalk.State.Listening
    val busy = last?.status == ExchangeStatus.Working || work.running

    SideEffect { vm.sending.reflex = app.reflex; talk.check = check }
    LaunchedEffect(Unit) {
        app.voiceSettings.setAutoRead(true)
        withContext(Dispatchers.IO) { VelaCallScamGuardian.get(app) }
    }
    LaunchedEffect(showLast) { if (showLast > 0) talk.from = 0 }

    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        MicDenial.InputBar.record(view.context, denied = !granted)
        if (granted) talk.mic() else talk.sheet = VoiceSheet.Permission
    }
    fun leave() { activity?.moveTaskToBack(true) }
    DisposableEffect(talk) {
        val mine = VelaTalk.Screen(
            allowMic = {
                when {
                    view.context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> true
                    MicDenial.InputBar.blocked(view.context) -> { talk.sheet = VoiceSheet.Permission; false }
                    else -> { askMic.launch(Manifest.permission.RECORD_AUDIO); false }
                }
            },
            leave = ::leave, settings = exits.settings,
        )
        talk.screen = mine
        onDispose { if (talk.screen === mine) talk.screen = null }
    }
    // the live voice brings its own brain; another one is only needed for work of many steps and without a network
    val noBrain = Problem.NoModel in check.problems && !talk.live.settings.on
    val ready by rememberUpdatedState(ui.blocked == null && !noBrain)
    val scope = rememberCoroutineScope()
    LifecycleStartEffect(talk) {
        // opening Vela is all it takes: it answers and listens, and goes on listening once the screen is left
        talk.shown()
        val hello = scope.launch { delay(ARRIVE_MS); if (ready) { talk.present(); talk.arrive() } }
        onStopOrDispose { hello.cancel(); talk.depart() }
    }

    // a phone the server has not met yet: its code is shown until somebody has entered it, then the page goes by itself
    val unmet = talk.live.settings.on && talk.live.code != null
    LifecycleStartEffect(talk.live) {
        val asking = scope.launch { if (talk.live.settings.on && talk.live.settings.access == null) while (!talk.live.check()) delay(PAIR_LOOK_MS) }
        onStopOrDispose { asking.cancel() }
    }

    val setup = when {
        unmet -> VelaSetup("Lần đầu dùng, máy này cần được ghép.\n\nMã: ${talk.live.code!!.toList().joinToString(" ")}\n\nNgười cài đặt nhập mã này trên trang xiaozhi. Khi trò chuyện, giọng nói được gửi qua mạng tới máy chủ đó.", "Thử lại") { scope.launch { talk.live.check() } }
        talk.sheet != null -> micSetup(talk.sheet!!, exits) { runCatching { view.context.startActivity(it) } }
        ui.blocked != null || noBrain -> VelaSetup("Vela cần được cài bộ não AI trước khi trò chuyện.", "Cài đặt", exits.addModel)
        check.problems.any { it is Problem.Accessibility } -> VelaSetup("Để Vela bấm giúp trên điện thoại, hãy bật quyền Trợ năng.", "Bật ngay", exits.accessibility)
        else -> null
    }
    // the phone's state is read a moment after the screen appears
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(700); settled = true }
    val hideAiText by remember { com.wangzan101.mika.velahub.orb.VelaDisplayPrefs.hideAiText(view.context) }.collectAsState()
    val scene = velaScene(
        VelaMoment(
            voice, speaking, last, work.need, if (work.running) work.line else null, talk.remark, setup?.text?.takeIf { settled },
            blocked = talk.sheet != null || ui.blocked != null, begun = talk.begun, hideReply = hideAiText, live = live,
        ),
    )

    fun close() {
        val active = live != null || listening || speaking || busy || typing
        typing = false
        talk.quit()
        when {
            talk.sheet != null -> talk.sheet = null
            active -> talk.stopAll()
            scene.caption.isNotEmpty() && scene.key != "setup" -> talk.clear()
            else -> leave()
        }
    }
    BackHandler { close() }

    val awake = talk.engaged || busy
    DisposableEffect(awake) { view.keepScreenOn = awake; onDispose { view.keepScreenOn = false } }
    val dark = com.wangzan101.mika.ui.theme.appearanceDark()
    LaunchedEffect(dark) {
        // after the app's own choice for the rest of its pages, which is made in the first frame
        withFrameNanos { }
        val clear = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        (activity as? ComponentActivity)?.enableEdgeToEdge(clear, clear)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) activity?.window?.isNavigationBarContrastEnforced = false
    }
    DisposableEffect(dark) {
        onDispose { (activity as? ComponentActivity)?.systemBarsFor(dark) }
    }

    MikaTheme(dark = false, reduceMotion = still) {
        VelaFace(
            scene, level = { if (talk.live.active) talk.live.level else (talk.hold.state.value as? HoldToTalk.State.Listening)?.level ?: 0f }, listening = listening, still = still, typing = typing,
            need = work.need, lean = talk.lean, cue = talk.cue, fix = setup?.takeIf { scene.key == "setup" },
            onMic = { typing = false; talk.mic() }, onClose = ::close, onLabel = { typing = !typing }, onTyped = { typing = false; if (it.isNotBlank()) talk.typed(it) },
            onYes = { talk.press(it, true) }, onNo = { talk.press(it, false) },
            onPick = talk::pick, onLogo = exits.settings,
        )
        // what they usually ask for at this time, one press away; never said aloud, and gone as soon as they talk
        val usual = remember(live == null) { com.wangzan101.mika.velahub.HabitStore.usual(view.context) }
        if (usual != null && !typing && setup == null && work.need == null && !busy && (live == null || live.phase == com.wangzan101.mika.velahub.live.LivePhase.Listening && live.heard.isEmpty() && live.reply.isEmpty())) {
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 150.dp), contentAlignment = Alignment.BottomCenter) {
                Text(
                    "«$usual»",
                    Modifier.padding(horizontal = 24.dp).clip(RoundedCornerShape(28.dp)).background(Color.White.copy(alpha = .92f))
                        .clickable(onClickLabel = "Nhờ Vela làm việc này") { talk.quit(); talk.typed(usual) }.padding(horizontal = 24.dp, vertical = 16.dp),
                    color = Color(0xFF15171A), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 2,
                )
            }
        }
    }
}

private const val PAIR_LOOK_MS = 8_000L

internal class VelaSetup(val text: String, val button: String, val run: () -> Unit)

/** Why Vela cannot hear, in one sentence, and the one thing that helps. */
private fun micSetup(why: VoiceSheet, exits: VelaExits, open: (Intent) -> Unit): VelaSetup = when (why) {
    VoiceSheet.Permission, VoiceSheet.MicBlocked ->
        VelaSetup("Vela chưa được phép dùng micro nên không nghe được.", "Cho phép") { open(micPage(BuildConfig.APPLICATION_ID)) }
    is VoiceSheet.ServicePermission ->
        VelaSetup("Bộ nhận giọng nói của điện thoại chưa được phép dùng micro.", "Cho phép") { open(micPage(why.service.packageName)) }
    is VoiceSheet.Unavailable ->
        if (VoiceCopy.offersVoicePacks(why.why)) VelaSetup("Vela chưa nghe được. Cần tải gói nghe tiếng Việt về máy.", "Tải về", exits.voicePacks)
        else VelaSetup("Vela chưa nghe được lúc này. Bấm nút đỏ để thử lại, hoặc chọn cách nghe khác.", "Chọn cách nghe", exits.speech)
}

private fun micPage(packageName: String) =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

/** The picture only: everything it shows comes in, every touch goes out. */
@Composable
internal fun VelaFace(
    scene: VelaScene, level: () -> Float, listening: Boolean, still: Boolean, typing: Boolean,
    need: VelaNeed?, fix: VelaSetup?, lean: Lean? = null, cue: Boolean? = null,
    onMic: () -> Unit, onClose: () -> Unit, onLabel: () -> Unit, onTyped: (String) -> Unit,
    onYes: (VelaNeed) -> Unit, onNo: (VelaNeed) -> Unit, onPick: (VelaNeed.Ask, String) -> Unit, onLogo: () -> Unit,
) {
    val told = scene.caption.isNotEmpty() || scene.tail.isNotEmpty() || typing
    val lift by animateFloatAsState(if (told) 1f else 0f, if (still) snap() else spring(.80f, 110f), label = "lift")
    BoxWithConstraints(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(0f to Color(0xFFBFC1C6), .30f to Color(0xFFDEDEDF), .55f to Color(0xFFF6F3EF), .78f to Color(0xFFDADADC), 1f to Color(0xFFB4B6BC)),
        ),
    ) {
        val tall = maxHeight
        val box = min(maxWidth * .78f, tall * .46f)
        VelaOrb(
            scene.mood, level, still,
            Modifier.align(Alignment.TopCenter).offset(y = tall * .445f - box / 2).requiredSize(box)
                .graphicsLayer {
                    translationY = -tall.toPx() * .20f * lift
                    val s = 1f - .22f * lift
                    scaleX = s; scaleY = s
                }
                .clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Nói với Vela", role = Role.Button, onClick = onMic),
        )
        Box(
            Modifier.statusBarsPadding().padding(start = 12.dp, top = 6.dp).size(56.dp)
                .clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Mở cài đặt", role = Role.Button, onClick = onLogo),
            contentAlignment = Alignment.Center,
        ) {
            Image(painterResource(R.drawable.vela_mark), "Cài đặt Vela", Modifier.requiredSize(44.dp))
        }
        Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding().padding(horizontal = 26.dp)) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(top = tall * .40f), contentAlignment = Alignment.TopCenter) {
                if (typing) Typed(onTyped) else Caption(scene, still)
            }
            Choices(need, fix, listening, lean, cue, still, onYes, onNo, onPick)
            Row(
                Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 26.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
            ) {
                RoundButton(MikaIcons.Mic, if (listening) "Nói xong" else "Nói", VelaMicRed, Color.White, onMic, level = { if (listening) .22f + level() * .78f else 0f })
                Box(
                    Modifier.weight(1f).height(84.dp).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Gõ chữ", role = Role.Button, onClick = onLabel),
                    contentAlignment = Alignment.Center,
                ) {
                    AnimatedContent(scene.label, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(140)) }, label = "label") {
                        Text(it, style = TextStyle(fontSize = 21.sp, fontWeight = FontWeight.Medium, color = VelaInk, textAlign = TextAlign.Center))
                    }
                }
                RoundButton(MikaIcons.Close, "Đóng", VelaGrey, VelaInk, onClose)
            }
        }
    }
}

/** The one caption. New words of the same thing grow in place; a new thing rises in as the old one leaves. */
@Composable
private fun Caption(scene: VelaScene, still: Boolean) {
    AnimatedContent(
        scene, contentKey = { it.key }, contentAlignment = Alignment.TopCenter, label = "caption",
        transitionSpec = {
            if (still) fadeIn(snap()) togetherWith fadeOut(snap())
            else (fadeIn(tween(320, 90)) + slideInVertically(spring(.85f, 260f)) { 48 }) togetherWith (fadeOut(tween(150)) + slideOutVertically(tween(190)) { -30 })
        },
    ) { s ->
        val scroll = rememberScrollState()
        val long = s.caption.length + s.tail.length > LONG_TEXT
        // live speech keeps its newest words in view; an answer is read from its beginning
        if (s.key == "hear") LaunchedEffect(scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
        Text(
            buildAnnotatedString {
                append(s.caption)
                if (s.tail.isNotEmpty()) withStyle(SpanStyle(color = VelaInkSoft)) { append(s.tail) }
            },
            Modifier.fillMaxWidth().fadeEdges(scroll).verticalScroll(scroll).padding(bottom = 24.dp).semantics { if (s.key != "hear") liveRegion = LiveRegionMode.Polite },
            style = TextStyle(
                fontSize = if (long) 23.sp else 29.sp, lineHeight = if (long) 32.sp else 38.sp,
                fontWeight = FontWeight.Medium, color = VelaInk, textAlign = if (long) TextAlign.Start else TextAlign.Center,
            ),
        )
    }
}

/** Text that goes on past an edge melts into it, which also says there is more to scroll to. */
private fun Modifier.fadeEdges(scroll: ScrollState): Modifier =
    graphicsLayer { compositingStrategy = if (scroll.maxValue > 0) CompositingStrategy.Offscreen else CompositingStrategy.Auto }.drawWithContent {
        drawContent()
        if (scroll.maxValue <= 0) return@drawWithContent
        val edge = 40.dp.toPx()
        val above = (scroll.value / edge).coerceAtMost(1f)
        val below = ((scroll.maxValue - scroll.value) / edge).coerceAtMost(1f)
        drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 1f - above), Color.Black), 0f, edge), blendMode = BlendMode.DstIn)
        drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Black.copy(alpha = 1f - below)), size.height - edge, size.height), blendMode = BlendMode.DstIn)
    }

/** For a noisy or a silent room: tapping the label lets the question be typed instead. */
@Composable
private fun Typed(onTyped: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val style = TextStyle(fontSize = 27.sp, lineHeight = 36.sp, fontWeight = FontWeight.Medium, color = VelaInk, textAlign = TextAlign.Center)
    BasicTextField(
        text, { text = it }, Modifier.fillMaxWidth().focusRequester(focus), textStyle = style, cursorBrush = SolidColor(VelaMicRed), maxLines = 4,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { onTyped(text) }),
        decorationBox = { field ->
            Box(contentAlignment = Alignment.TopCenter) {
                if (text.isEmpty()) Text("Gõ điều cần hỏi", style = style.copy(color = VelaInkSoft))
                field()
            }
        },
    )
}

@Composable
private fun Choices(
    need: VelaNeed?, fix: VelaSetup?, listening: Boolean, lean: Lean?, cue: Boolean?, still: Boolean,
    onYes: (VelaNeed) -> Unit, onNo: (VelaNeed) -> Unit, onPick: (VelaNeed.Ask, String) -> Unit,
) {
    AnimatedVisibility(
        need != null || fix != null,
        enter = fadeIn(tween(240)) + slideInVertically(spring(.8f, 300f)) { it / 2 }, exit = fadeOut(tween(140)),
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when {
                need is VelaNeed.Ask -> need.options.take(MAX_OPTIONS).forEach { PillButton(it, Color.White, VelaInk, { onPick(need, it) }, Modifier.fillMaxWidth()) }
                need != null -> AnswerButtons(need, lean, cue, still, Color.White, { onYes(need) }, { onNo(need) }, Modifier.padding(vertical = 8.dp))
                fix != null && !listening -> PillButton(fix.button, VelaInk, Color.White, fix.run, Modifier.fillMaxWidth())
            }
        }
    }
}

private const val MAX_OPTIONS = 4
private const val LONG_TEXT = 110
private const val ARRIVE_MS = 450L
