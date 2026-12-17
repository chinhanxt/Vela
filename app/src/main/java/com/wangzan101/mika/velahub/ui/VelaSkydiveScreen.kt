package com.wangzan101.mika.velahub.ui

import android.app.Activity
import android.view.WindowManager
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.wangzan101.mika.core.screen.skydive.SkydiveAnnotation
import com.wangzan101.mika.core.screen.skydive.SkydivePhase
import com.wangzan101.mika.core.screen.skydive.SkydiveTier
import com.wangzan101.mika.ui.components.VelaSegmentOption
import com.wangzan101.mika.ui.components.VelaSegmentedPillBar
import com.wangzan101.mika.ui.components.pressScale
import com.wangzan101.mika.ui.components.velaElevatedCard
import com.wangzan101.mika.ui.theme.DarkColors
import com.wangzan101.mika.ui.theme.LocalMikaColors
import com.wangzan101.mika.ui.theme.MikaIcons
import com.wangzan101.mika.ui.theme.MikaShapes
import com.wangzan101.mika.ui.theme.MikaTheme
import com.wangzan101.mika.ui.theme.MikaType
import com.wangzan101.mika.velahub.skydive.VelaSkydiveController
import com.wangzan101.mika.velahub.skydive.VelaSkydiveUiState
import kotlin.math.roundToInt

private val SkydiveViewportBg = Color(0xFF14171C)
private val SkydiveEdgeStrong = Color(0xFF656E7D)
private val SkydiveDangerRed = Color(0xFFFF6961)
private val SkydiveDangerSurface = Color(0xFF281619)
private val SkydiveDangerButtonBg = Color(0xFFC82820)

/**
 * Full-screen Smoked-Obsidian & Ember 60fps App Skydive live screen collaborator cockpit.
 * Renders continuous cursor trails and target rings in a hardware-accelerated Canvas without
 * triggering Composition recompositions on animation ticks, and supports instant human takeover.
 */
@Composable
fun VelaSkydiveScreen(
    visible: Boolean,
    onDismiss: () -> Unit,
    speaker: VelaSpeaker = rememberVelaSpeaker(),
) {
    if (!visible) return

    val context = LocalContext.current
    val controller = remember(context) { VelaSkydiveController.get(context) }
    val uiState: VelaSkydiveUiState by controller.state.collectAsState()
    val cockpitColors = remember { DarkColors }

    Dialog(
        onDismissRequest = {
            controller.stopAll()
            speaker.stop()
            onDismiss()
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val view = LocalView.current
        DisposableEffect(view) {
            val dialogWindow = (view.parent as? DialogWindowProvider)?.window
            val activityWindow = (view.context as? Activity)?.window
            dialogWindow?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            @Suppress("DEPRECATION")
            dialogWindow?.statusBarColor = android.graphics.Color.parseColor("#0D0F12")
            @Suppress("DEPRECATION")
            dialogWindow?.navigationBarColor = android.graphics.Color.parseColor("#0D0F12")
            activityWindow?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            onDispose {
                dialogWindow?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                activityWindow?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }

        CompositionLocalProvider(LocalMikaColors provides cockpitColors) {
            VelaSkydiveCockpitContent(
                uiState = uiState,
                onSelectTier = controller::setTier,
                onToggleMic = controller::toggleLiveMic,
                onSubmitCommand = controller::submitLiveCommand,
                onRunCoachDemo = controller::runGuidedCoachDemo,
                onHumanTakeover = { controller.triggerHumanTakeover() },
                onConfirmSafety = controller::clearSafetyPause,
                onCancelSafety = { controller.triggerHumanTakeover("Đã hủy thao tác nhạy cảm.") },
                onExit = {
                    controller.stopAll()
                    speaker.stop()
                    onDismiss()
                },
            )
        }
    }
}

@Composable
private fun VelaSkydiveCockpitContent(
    uiState: VelaSkydiveUiState,
    onSelectTier: (SkydiveTier) -> Unit,
    onToggleMic: () -> Unit,
    onSubmitCommand: (String) -> Unit,
    onRunCoachDemo: (String) -> Unit,
    onHumanTakeover: () -> Unit,
    onConfirmSafety: () -> Unit,
    onCancelSafety: () -> Unit,
    onExit: () -> Unit,
) {
    val c = MikaTheme.colors
    val reduceMotion = MikaTheme.reduceMotion
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    val safeTop = with(density) { WindowInsets.safeDrawing.getTop(this).toDp().coerceAtLeast(36.dp) }
    val safeBottom = with(density) { WindowInsets.safeDrawing.getBottom(this).toDp() }
    val bottomPad = maxOf(safeBottom, 42.dp)
    val stackSingleColumn = configuration.screenWidthDp < 365 || density.fontScale >= 1.25f

    // Keep State<Float> un-delegated here so 60fps ticks never recompose Composition.
    val pulseState: State<Float> = if (reduceMotion) {
        remember { mutableFloatStateOf(0.35f) }
    } else {
        rememberInfiniteTransition(label = "vela-skydive-pulse").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "vela-skydive-phase",
        )
    }

    var commandDraft by remember { mutableStateOf("") }
    val sendDraft: () -> Unit = {
        val text = commandDraft.trim()
        if (text.isNotEmpty()) {
            commandDraft = ""
            focusManager.clearFocus()
            keyboard?.hide()
            onSubmitCommand(text)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg)
            .imePadding()
            .padding(start = 16.dp, end = 16.dp, top = safeTop + 8.dp, bottom = bottomPad + 8.dp)
            .testTag("vela-skydive-screen"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 1. Top Collaborator Header
        SkydiveTopHeader(
            uiState = uiState,
            pulseState = pulseState,
            stackBadges = stackSingleColumn,
            onExit = onExit,
        )

        // 2. Speed Tier Segmented Switch
        val tierOptions = remember {
            listOf(
                VelaSegmentOption(
                    label = SkydiveTier.DEFAULT_COACH.speedMultiplierLabel,
                    icon = MikaIcons.Eye,
                    tag = "vela-skydive-tier-coach",
                ),
                VelaSegmentOption(
                    label = SkydiveTier.FASTEST_AUTO.speedMultiplierLabel,
                    icon = MikaIcons.Spark,
                    tag = "vela-skydive-tier-fast",
                ),
            )
        }
        VelaSegmentedPillBar(
            options = tierOptions,
            selectedIndex = if (uiState.tier == SkydiveTier.DEFAULT_COACH) 0 else 1,
            onSelect = { idx ->
                onSelectTier(if (idx == 0) SkydiveTier.DEFAULT_COACH else SkydiveTier.FASTEST_AUTO)
            },
        )

        // Scrollable Middle Cockpit Body: Safety Gate (if active) + Radar Canvas + Status + 1-Tap Scenarios + Log Ticker
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Synchronous Safety Alert Gate (top of body for immediate panic visibility without scrolling)
            val safetyMessage = uiState.safetyAlert
            if (!safetyMessage.isNullOrBlank()) {
                SkydiveSafetyGateCard(
                    message = safetyMessage,
                    requiresConfirm = uiState.safetyRequiresConfirm,
                    stackButtons = stackSingleColumn,
                    onConfirm = onConfirmSafety,
                    onCancel = onCancelSafety,
                )
            }

            // 3. Interactive 60fps Live Screen Collaborator Radar Canvas
            SkydiveRadarViewport(
                uiState = uiState,
                pulseState = pulseState,
                onTakeoverTap = onHumanTakeover,
            )

            // Live Status Headline + Streaming Transcript
            SkydiveStatusCard(uiState = uiState)

            // 4. 1-Tap Quick Vietnamese Skydive Scenarios + Recent Action Log
            SkydiveQuickScenariosSection(
                stackSingleColumn = stackSingleColumn,
                onCoachAlarm = { onRunCoachDemo("Chỉ dẫn đặt báo thức 7 giờ sáng uống thuốc") },
                onCheckBatteryNet = { onSubmitCommand("Pin còn bao nhiêu phần trăm") },
                onOpenWifi = { onSubmitCommand("Mở cài đặt Wi-Fi") },
            )

            if (uiState.actionLog.isNotEmpty()) {
                SkydiveActionLogTicker(entries = uiState.actionLog.take(3))
            }
        }

        // 5. Bottom Dual-Stream Voice + Text + Instant Takeover Bar
        SkydiveBottomControlBar(
            draft = commandDraft,
            onDraftChange = { commandDraft = it },
            onSend = sendDraft,
            isListening = uiState.phase == SkydivePhase.LISTENING_LIVE,
            stackButtons = stackSingleColumn,
            onToggleMic = onToggleMic,
            onTakeover = onHumanTakeover,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SkydiveTopHeader(
    uiState: VelaSkydiveUiState,
    pulseState: State<Float>,
    stackBadges: Boolean,
    onExit: () -> Unit,
) {
    val c = MikaTheme.colors
    val isLive = uiState.phase == SkydivePhase.LISTENING_LIVE ||
        uiState.phase == SkydivePhase.ACTING_LIVE ||
        uiState.phase == SkydivePhase.COACH_HIGHLIGHT ||
        uiState.phase == SkydivePhase.SAFETY_PAUSED

    val dotColor = when (uiState.phase) {
        SkydivePhase.SAFETY_PAUSED -> SkydiveDangerRed
        SkydivePhase.HUMAN_TAKEOVER -> c.ok
        else -> c.accentVivid
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .graphicsLayer {
                            if (isLive) {
                                val p = pulseState.value
                                val s = 0.88f + p * 0.32f
                                scaleX = s
                                scaleY = s
                                alpha = 0.55f + (1f - p) * 0.45f
                            } else {
                                scaleX = 1f
                                scaleY = 1f
                                alpha = 1f
                            }
                        }
                        .background(dotColor, CircleShape),
                )
                Text(
                    text = "VELA SKYDIVE · ĐIỀU KHIỂN TRỰC TIẾP",
                    style = MikaType.Label.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.35.sp),
                    color = c.accentInk,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (stackBadges) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    HeaderMetaBadge(text = uiState.fpsLabel, highlighted = false)
                    HeaderMetaBadge(text = uiState.currentAppLabel, highlighted = uiState.overlayActive)
                }
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    HeaderMetaBadge(
                        text = uiState.fpsLabel,
                        highlighted = false,
                    )
                    HeaderMetaBadge(
                        text = uiState.currentAppLabel,
                        highlighted = uiState.overlayActive,
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .pressScale()
                .clip(RoundedCornerShape(16.dp))
                .background(c.surfaceElevated)
                .border(1.dp, SkydiveEdgeStrong, RoundedCornerShape(16.dp))
                .clickable(
                    role = Role.Button,
                    onClickLabel = "Thoát Vela Skydive",
                    onClick = onExit,
                )
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .testTag("vela-skydive-close"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = MikaIcons.Close,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = c.ink,
            )
            Text(
                text = "Thoát",
                style = MikaType.BodyStrong,
                color = c.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun HeaderMetaBadge(
    text: String,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
) {
    val c = MikaTheme.colors
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (highlighted) c.accentSoft else c.surfaceElevated)
            .border(
                width = 0.75.dp,
                color = if (highlighted) c.accentVivid else c.edge,
                shape = RoundedCornerShape(999.dp),
            )
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = MikaType.Micro.copy(fontWeight = FontWeight.SemiBold),
            color = if (highlighted) c.accentInk else c.inkSoft,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SkydiveRadarViewport(
    uiState: VelaSkydiveUiState,
    pulseState: State<Float>,
    onTakeoverTap: () -> Unit,
) {
    val c = MikaTheme.colors
    val density = LocalDensity.current
    val shape = MikaShapes.Card
    val isActing = uiState.phase == SkydivePhase.ACTING_LIVE
    val canTapTakeover = isActing || uiState.phase == SkydivePhase.COACH_HIGHLIGHT
    val isSafetyPaused = uiState.phase == SkydivePhase.SAFETY_PAUSED
    val viewportHeight = if (density.fontScale >= 1.3f) 196.dp else 236.dp

    val borderColor = when (uiState.phase) {
        SkydivePhase.SAFETY_PAUSED -> SkydiveDangerRed
        SkydivePhase.ACTING_LIVE,
        SkydivePhase.LISTENING_LIVE,
        SkydivePhase.COACH_HIGHLIGHT,
        -> c.accentVivid
        SkydivePhase.HUMAN_TAKEOVER -> c.ok
        SkydivePhase.IDLE -> SkydiveEdgeStrong
    }

    val previewImage: ImageBitmap? = remember(uiState.previewBitmap) {
        uiState.previewBitmap?.takeUnless { it.isRecycled }?.asImageBitmap()
    }

    val rings = remember(uiState.annotations) {
        uiState.annotations.filterIsInstance<SkydiveAnnotation.TargetRing>()
    }
    val trails = remember(uiState.annotations) {
        uiState.annotations.filterIsInstance<SkydiveAnnotation.CursorTrail>()
    }

    val trailPath = remember { Path() }
    val trailGlowStroke = remember(density) {
        Stroke(width = with(density) { 10.dp.toPx() }, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }
    val trailCoreStroke = remember(density) {
        Stroke(width = with(density) { 3.2.dp.toPx() }, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }
    val rippleStroke = remember(density) {
        Stroke(width = with(density) { 2.2.dp.toPx() })
    }
    val ringStroke = remember(density) {
        Stroke(width = with(density) { 2.4.dp.toPx() })
    }

    val srcW = uiState.screenWidth.coerceAtLeast(1).toFloat()
    val srcH = uiState.screenHeight.coerceAtLeast(1).toFloat()

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 188.dp)
            .height(viewportHeight)
            .clip(shape)
            .background(SkydiveViewportBg, shape)
            .border(1.25.dp, borderColor, shape)
            .clickable(
                enabled = canTapTakeover,
                role = Role.Button,
                onClickLabel = "Chạm trực tiếp vào màn hình để giành lại quyền điều khiển",
                onClick = onTakeoverTap,
            )
            .semantics {
                contentDescription = "Khung quan sát trực tiếp Skydive, ${phaseStatusText(uiState.phase)}"
            }
            .testTag("vela-skydive-canvas"),
    ) {
        val canvasWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val canvasHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)

        Canvas(modifier = Modifier.fillMaxSize()) {
            // 1. Optional live screen keyframe preview
            if (previewImage != null) {
                drawImage(
                    image = previewImage,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(previewImage.width, previewImage.height),
                    dstOffset = IntOffset.Zero,
                    dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                    alpha = 0.42f,
                    filterQuality = FilterQuality.Low,
                )
            }

            // 2. Subtle precision radar grid lines
            val gridColor = Color.White.copy(alpha = 0.055f)
            val cols = 6
            val rows = 5
            for (col in 1 until cols) {
                val gx = size.width * (col.toFloat() / cols)
                drawLine(
                    color = gridColor,
                    start = Offset(gx, 0f),
                    end = Offset(gx, size.height),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            for (row in 1 until rows) {
                val gy = size.height * (row.toFloat() / rows)
                drawLine(
                    color = gridColor,
                    start = Offset(0f, gy),
                    end = Offset(size.width, gy),
                    strokeWidth = 1.dp.toPx(),
                )
            }

            // Corner radar brackets
            val bracketLen = 14.dp.toPx()
            val bracketPad = 10.dp.toPx()
            val bracketColor = (if (isSafetyPaused) SkydiveDangerRed else c.accentVivid).copy(alpha = 0.35f)
            val bracketStroke = 1.5.dp.toPx()
            drawLine(bracketColor, Offset(bracketPad, bracketPad), Offset(bracketPad + bracketLen, bracketPad), bracketStroke)
            drawLine(bracketColor, Offset(bracketPad, bracketPad), Offset(bracketPad, bracketPad + bracketLen), bracketStroke)
            drawLine(bracketColor, Offset(size.width - bracketPad, bracketPad), Offset(size.width - bracketPad - bracketLen, bracketPad), bracketStroke)
            drawLine(bracketColor, Offset(size.width - bracketPad, bracketPad), Offset(size.width - bracketPad, bracketPad + bracketLen), bracketStroke)
            drawLine(bracketColor, Offset(bracketPad, size.height - bracketPad), Offset(bracketPad + bracketLen, size.height - bracketPad), bracketStroke)
            drawLine(bracketColor, Offset(bracketPad, size.height - bracketPad), Offset(bracketPad, size.height - bracketPad - bracketLen), bracketStroke)
            drawLine(bracketColor, Offset(size.width - bracketPad, size.height - bracketPad), Offset(size.width - bracketPad - bracketLen, size.height - bracketPad), bracketStroke)
            drawLine(bracketColor, Offset(size.width - bracketPad, size.height - bracketPad), Offset(size.width - bracketPad, size.height - bracketPad - bracketLen), bracketStroke)

            val pulse = pulseState.value

            // 3. Draw CursorTrail (glowing Ember bezier/polyline + animated click ripple, zero per-frame alloc)
            for (i in 0 until trails.size) {
                val trail = trails[i]
                val pts = trail.points
                if (pts.isEmpty()) continue

                if (pts.size >= 2) {
                    trailPath.rewind()
                    val firstPt = pts[0]
                    val x0 = ((firstPt.first.toFloat() / srcW) * size.width).coerceIn(8f, size.width - 8f)
                    val y0 = ((firstPt.second.toFloat() / srcH) * size.height).coerceIn(8f, size.height - 8f)
                    trailPath.moveTo(x0, y0)
                    for (j in 1 until pts.size - 1) {
                        val curr = pts[j]
                        val next = pts[j + 1]
                        val cx = ((curr.first.toFloat() / srcW) * size.width).coerceIn(8f, size.width - 8f)
                        val cy = ((curr.second.toFloat() / srcH) * size.height).coerceIn(8f, size.height - 8f)
                        val nx = ((next.first.toFloat() / srcW) * size.width).coerceIn(8f, size.width - 8f)
                        val ny = ((next.second.toFloat() / srcH) * size.height).coerceIn(8f, size.height - 8f)
                        trailPath.quadraticTo(cx, cy, (cx + nx) * 0.5f, (cy + ny) * 0.5f)
                    }
                    val lastPt = pts[pts.size - 1]
                    val xLast = ((lastPt.first.toFloat() / srcW) * size.width).coerceIn(8f, size.width - 8f)
                    val yLast = ((lastPt.second.toFloat() / srcH) * size.height).coerceIn(8f, size.height - 8f)
                    trailPath.lineTo(xLast, yLast)

                    drawPath(
                        path = trailPath,
                        color = c.accentVivid.copy(alpha = 0.28f),
                        style = trailGlowStroke,
                    )
                    drawPath(
                        path = trailPath,
                        color = c.accentInk,
                        style = trailCoreStroke,
                    )
                }

                val tipPt = pts[pts.size - 1]
                val tip = Offset(
                    x = ((tipPt.first.toFloat() / srcW) * size.width).coerceIn(8f, size.width - 8f),
                    y = ((tipPt.second.toFloat() / srcH) * size.height).coerceIn(8f, size.height - 8f),
                )
                if (trail.clicking || isActing) {
                    val rippleRadius = 10.dp.toPx() + pulse * 18.dp.toPx()
                    val rippleAlpha = (1f - pulse) * 0.7f
                    drawCircle(
                        color = c.accentVivid.copy(alpha = rippleAlpha),
                        radius = rippleRadius,
                        center = tip,
                        style = rippleStroke,
                    )
                    drawCircle(
                        color = c.accentVivid.copy(alpha = 0.22f),
                        radius = 12.dp.toPx(),
                        center = tip,
                    )
                }
                drawCircle(
                    color = c.accentVivid,
                    radius = 6.5.dp.toPx(),
                    center = tip,
                )
                drawCircle(
                    color = Color.White,
                    radius = 2.5.dp.toPx(),
                    center = tip,
                )
            }

            // 4. Draw TargetRing reticles (concentric pulsing Ember or Danger Red)
            val minRingW = 36.dp.toPx()
            val minRingH = 26.dp.toPx()
            val corner = 12.dp.toPx()
            for (i in 0 until rings.size) {
                val ring = rings[i]
                val ringColor = if (ring.isDanger) SkydiveDangerRed else c.accentVivid
                val rawLeft = (ring.bounds.left.toFloat() / srcW) * size.width
                val rawTop = (ring.bounds.top.toFloat() / srcH) * size.height
                val rawRight = (ring.bounds.right.toFloat() / srcW) * size.width
                val rawBottom = (ring.bounds.bottom.toFloat() / srcH) * size.height
                val w = (rawRight - rawLeft).coerceAtLeast(minRingW).coerceAtMost(size.width - 16f)
                val h = (rawBottom - rawTop).coerceAtLeast(minRingH).coerceAtMost(size.height - 16f)
                val left = rawLeft.coerceIn(8f, (size.width - w - 8f).coerceAtLeast(8f))
                val top = rawTop.coerceIn(8f, (size.height - h - 8f).coerceAtLeast(8f))

                // Expanding outer pulse ring
                val expand = pulse * 8.dp.toPx()
                val haloAlpha = (1f - pulse) * 0.65f
                drawRoundRect(
                    color = ringColor.copy(alpha = haloAlpha),
                    topLeft = Offset(left - expand, top - expand),
                    size = Size(w + expand * 2f, h + expand * 2f),
                    cornerRadius = CornerRadius(corner + expand, corner + expand),
                    style = ringStroke,
                )

                // Translucent fill + crisp reticle stroke
                drawRoundRect(
                    color = ringColor.copy(alpha = 0.14f),
                    topLeft = Offset(left, top),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(corner, corner),
                )
                drawRoundRect(
                    color = ringColor,
                    topLeft = Offset(left, top),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(corner, corner),
                    style = ringStroke,
                )
            }
        }

        // Floating high-contrast callout badges anchored near each TargetRing
        val edgePadPx = with(density) { 8.dp.roundToPx() }
        val badgeOffsetYGap = with(density) { 6.dp.roundToPx() }
        val estBadgeMaxW = with(density) { 210.dp.roundToPx() }
        val estBadgeH = with(density) { 30.dp.roundToPx() }

        rings.forEach { ring ->
            val ringColor = if (ring.isDanger) SkydiveDangerRed else c.accentVivid
            val rawLeft = ((ring.bounds.left.toFloat() / srcW) * canvasWidthPx).roundToInt()
            val rawBottom = ((ring.bounds.bottom.toFloat() / srcH) * canvasHeightPx).roundToInt()
            val rawTop = ((ring.bounds.top.toFloat() / srcH) * canvasHeightPx).roundToInt()

            val badgeX = rawLeft.coerceIn(
                edgePadPx,
                (canvasWidthPx.roundToInt() - estBadgeMaxW.coerceAtMost(canvasWidthPx.roundToInt() - edgePadPx * 2) - edgePadPx)
                    .coerceAtLeast(edgePadPx),
            )
            val preferBelowY = rawBottom + badgeOffsetYGap
            val badgeY = if (preferBelowY + estBadgeH <= canvasHeightPx.roundToInt() - edgePadPx) {
                preferBelowY
            } else {
                (rawTop - estBadgeH - badgeOffsetYGap).coerceIn(
                    edgePadPx,
                    (canvasHeightPx.roundToInt() - estBadgeH - edgePadPx).coerceAtLeast(edgePadPx),
                )
            }

            Row(
                modifier = Modifier
                    .offset { IntOffset(badgeX, badgeY) }
                    .widthIn(max = 220.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xF0111316))
                    .border(1.dp, ringColor, RoundedCornerShape(999.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (ring.isDanger) {
                    Icon(
                        imageVector = MikaIcons.Exclaim,
                        contentDescription = null,
                        modifier = Modifier.size(13.dp),
                        tint = ringColor,
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(ringColor, CircleShape),
                    )
                }
                Text(
                    text = if (ring.isDanger) "CẢNH BÁO · ${ring.stepIndex}. ${ring.label}" else "${ring.stepIndex}. ${ring.label}",
                    style = MikaType.Micro.copy(fontWeight = FontWeight.Bold),
                    color = c.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Top HUD status & tap-to-takeover prompt inside viewport
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .padding(end = if (canTapTakeover) 6.dp else 0.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xD9111316))
                    .border(0.75.dp, c.edge, RoundedCornerShape(999.dp))
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = phaseStatusIcon(uiState.phase),
                    contentDescription = null,
                    modifier = Modifier.size(13.dp),
                    tint = if (isSafetyPaused) SkydiveDangerRed else c.inkSoft,
                )
                Text(
                    text = phaseStatusText(uiState.phase),
                    style = MikaType.Micro.copy(fontWeight = FontWeight.Bold),
                    color = if (isSafetyPaused) SkydiveDangerRed else c.inkSoft,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (canTapTakeover) {
                Text(
                    text = "Chạm màn hình để dừng",
                    style = MikaType.Micro.copy(fontWeight = FontWeight.SemiBold),
                    color = c.accentInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xE6111316))
                        .border(0.75.dp, c.accentVivid, RoundedCornerShape(999.dp))
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun SkydiveStatusCard(uiState: VelaSkydiveUiState) {
    val c = MikaTheme.colors
    val isListening = uiState.phase == SkydivePhase.LISTENING_LIVE
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .velaElevatedCard(c, MikaShapes.Card)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .then(if (!isListening) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier)
            .testTag("vela-skydive-status"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = uiState.statusHeadline,
            style = MikaType.BodyStrong,
            color = c.ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (uiState.liveTranscript.isNotBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.surfaceElevated)
                    .border(0.75.dp, if (isListening) c.accentVivid else c.edge, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = MikaIcons.Mic,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = c.accentInk,
                )
                Text(
                    text = uiState.liveTranscript,
                    style = MikaType.Caption.copy(fontWeight = FontWeight.Medium),
                    color = c.inkSoft,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun SkydiveSafetyGateCard(
    message: String,
    requiresConfirm: Boolean,
    stackButtons: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    val c = MikaTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MikaShapes.Card)
            .background(SkydiveDangerSurface)
            .border(1.5.dp, SkydiveDangerRed, MikaShapes.Card)
            .padding(14.dp)
            .semantics { liveRegion = LiveRegionMode.Assertive }
            .testTag("vela-skydive-safety-alert"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .background(SkydiveDangerRed.copy(alpha = 0.2f), CircleShape)
                    .border(1.dp, SkydiveDangerRed, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = MikaIcons.Exclaim,
                    contentDescription = "Cảnh báo an toàn",
                    modifier = Modifier.size(16.dp),
                    tint = SkydiveDangerRed,
                )
            }
            Text(
                text = "CỔNG AN TOÀN TỨC THÌ",
                style = MikaType.Label.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp),
                color = SkydiveDangerRed,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Text(
            text = message,
            style = MikaType.Body,
            color = c.ink,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )

        if (!requiresConfirm) {
            SafetyActionButton(
                text = "Đóng & Giữ an toàn",
                isPrimary = false,
                tag = "vela-skydive-safety-cancel",
                onClick = onCancel,
                modifier = Modifier.fillMaxWidth(),
            )
        } else if (stackButtons) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SafetyActionButton(
                    text = "Tiếp tục",
                    isPrimary = true,
                    tag = "vela-skydive-safety-confirm",
                    onClick = onConfirm,
                    modifier = Modifier.fillMaxWidth(),
                )
                SafetyActionButton(
                    text = "Hủy thao tác",
                    isPrimary = false,
                    tag = "vela-skydive-safety-cancel",
                    onClick = onCancel,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SafetyActionButton(
                    text = "Tiếp tục",
                    isPrimary = true,
                    tag = "vela-skydive-safety-confirm",
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f),
                )
                SafetyActionButton(
                    text = "Hủy thao tác",
                    isPrimary = false,
                    tag = "vela-skydive-safety-cancel",
                    onClick = onCancel,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun SafetyActionButton(
    text: String,
    isPrimary: Boolean,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MikaTheme.colors
    val shape = RoundedCornerShape(14.dp)
    val bg = if (isPrimary) c.accent else c.surfaceElevated
    val border = if (isPrimary) c.accentVivid else SkydiveDangerRed
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .pressScale()
            .clip(shape)
            .background(bg, shape)
            .border(1.dp, border, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag(tag),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = MikaType.BodyStrong,
            color = if (isPrimary) c.onAccent else c.ink,
            maxLines = 2,
            textAlign = TextAlign.Center,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SkydiveQuickScenariosSection(
    stackSingleColumn: Boolean,
    onCoachAlarm: () -> Unit,
    onCheckBatteryNet: () -> Unit,
    onOpenWifi: () -> Unit,
) {
    val c = MikaTheme.colors
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "Kịch bản thử nhanh 1 chạm",
            style = MikaType.Label,
            color = c.ink2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        if (stackSingleColumn) {
            ScenarioChip(
                text = "Chỉ nút Đặt báo thức 7h",
                icon = MikaIcons.Alarm,
                tag = "vela-skydive-demo-coach",
                onClick = onCoachAlarm,
                modifier = Modifier.fillMaxWidth(),
            )
            ScenarioChip(
                text = "Kiểm tra Pin & Mạng ngay",
                icon = MikaIcons.Clock,
                tag = "vela-skydive-demo-fast",
                onClick = onCheckBatteryNet,
                modifier = Modifier.fillMaxWidth(),
            )
            ScenarioChip(
                text = "Mở Cài đặt Wi-Fi",
                icon = MikaIcons.Gear,
                tag = "vela-skydive-demo-wifi",
                onClick = onOpenWifi,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ScenarioChip(
                    text = "Chỉ nút Đặt báo thức 7h",
                    icon = MikaIcons.Alarm,
                    tag = "vela-skydive-demo-coach",
                    onClick = onCoachAlarm,
                    modifier = Modifier.weight(1f),
                )
                ScenarioChip(
                    text = "Kiểm tra Pin & Mạng ngay",
                    icon = MikaIcons.Clock,
                    tag = "vela-skydive-demo-fast",
                    onClick = onCheckBatteryNet,
                    modifier = Modifier.weight(1f),
                )
            }
            ScenarioChip(
                text = "Mở Cài đặt Wi-Fi",
                icon = MikaIcons.Gear,
                tag = "vela-skydive-demo-wifi",
                onClick = onOpenWifi,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ScenarioChip(
    text: String,
    icon: ImageVector,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MikaTheme.colors
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .pressScale()
            .clip(shape)
            .background(c.surfaceElevated, shape)
            .border(1.dp, c.edge, shape)
            .clickable(role = Role.Button, onClickLabel = text, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = c.accentInk,
        )
        Text(
            text = text,
            style = MikaType.Caption.copy(fontWeight = FontWeight.SemiBold),
            color = c.ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SkydiveActionLogTicker(entries: List<String>) {
    val c = MikaTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MikaShapes.Chip)
            .background(c.surface)
            .border(0.75.dp, c.edge, MikaShapes.Chip)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("vela-skydive-log"),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            text = "Nhật ký thao tác trực tiếp",
            style = MikaType.Micro.copy(fontWeight = FontWeight.Bold),
            color = c.ink3,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        entries.forEachIndexed { index, entry ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "${index + 1}.",
                    style = MikaType.Micro.copy(fontWeight = FontWeight.Bold),
                    color = c.accentInk,
                )
                Text(
                    text = entry,
                    style = MikaType.Caption,
                    color = c.inkSoft,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun SkydiveBottomControlBar(
    draft: String,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    isListening: Boolean,
    stackButtons: Boolean,
    onToggleMic: () -> Unit,
    onTakeover: () -> Unit,
) {
    val c = MikaTheme.colors
    val hasDraft = draft.isNotBlank()

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Mid-session dual-stream text steering row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = onDraftChange,
                placeholder = {
                    Text(
                        text = "Gõ hoặc nói xen ngang để đổi hướng ngay...",
                        style = MikaType.Caption,
                        color = c.ink3,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() }),
                modifier = Modifier
                    .weight(1f)
                    .testTag("vela-skydive-input"),
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = c.accentVivid,
                    unfocusedBorderColor = SkydiveEdgeStrong,
                    focusedTextColor = c.ink,
                    unfocusedTextColor = c.ink,
                    focusedContainerColor = c.surface,
                    unfocusedContainerColor = c.surface,
                    cursorColor = c.accentInk,
                ),
            )

            Box(
                modifier = Modifier
                    .size(52.dp)
                    .pressScale(enabled = hasDraft)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (hasDraft) c.accent else c.surfaceElevated)
                    .border(
                        width = 1.dp,
                        color = if (hasDraft) c.accentVivid else SkydiveEdgeStrong,
                        shape = RoundedCornerShape(16.dp),
                    )
                    .clickable(
                        enabled = hasDraft,
                        role = Role.Button,
                        onClickLabel = "Gửi lệnh điều khiển",
                        onClick = onSend,
                    )
                    .testTag("vela-skydive-send"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = MikaIcons.Up,
                    contentDescription = "Gửi lệnh",
                    modifier = Modifier.size(22.dp),
                    tint = if (hasDraft) c.onAccent else c.ink3,
                )
            }
        }

        // Giant tactile dual control row (>= 60.dp height)
        if (stackButtons) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LiveMicButton(
                    isListening = isListening,
                    onClick = onToggleMic,
                    modifier = Modifier.fillMaxWidth(),
                )
                TakeoverButton(
                    onClick = onTakeover,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LiveMicButton(
                    isListening = isListening,
                    onClick = onToggleMic,
                    modifier = Modifier.weight(1.35f),
                )
                TakeoverButton(
                    onClick = onTakeover,
                    modifier = Modifier.weight(0.95f),
                )
            }
        }
    }
}

@Composable
private fun LiveMicButton(
    isListening: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MikaTheme.colors
    val shape = RoundedCornerShape(20.dp)
    val brush = remember(isListening, c.accent) {
        if (isListening) {
            Brush.horizontalGradient(listOf(Color(0xFFB83B0A), c.accent))
        } else {
            Brush.horizontalGradient(listOf(Color(0xFF262B34), c.accent))
        }
    }
    val label = if (isListening) "ĐANG NGHE · VỪA NÓI VỪA LÀM" else "NÓI TRỰC TIẾP"

    Row(
        modifier = modifier
            .heightIn(min = 60.dp)
            .pressScale(targetScale = 0.98f)
            .clip(shape)
            .background(brush, shape)
            .border(
                width = 1.5.dp,
                color = if (isListening) Color.White.copy(alpha = 0.65f) else c.accentVivid,
                shape = shape,
            )
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("vela-skydive-mic"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
    ) {
        Icon(
            imageVector = if (isListening) MikaIcons.Stop else MikaIcons.Mic,
            contentDescription = null,
            modifier = Modifier.size(22.dp),
            tint = c.onAccent,
        )
        Text(
            text = label,
            style = MikaType.BodyStrong.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Bold),
            color = c.onAccent,
            maxLines = 2,
            textAlign = TextAlign.Center,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TakeoverButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MikaTheme.colors
    val shape = RoundedCornerShape(20.dp)
    Row(
        modifier = modifier
            .heightIn(min = 60.dp)
            .pressScale(targetScale = 0.98f)
            .clip(shape)
            .background(SkydiveDangerButtonBg, shape)
            .border(1.5.dp, SkydiveDangerRed, shape)
            .clickable(
                role = Role.Button,
                onClickLabel = "Giành quyền điều khiển và dừng ngay",
                onClick = onClick,
            )
            .padding(horizontal = 12.dp, vertical = 12.dp)
            .testTag("vela-skydive-takeover"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        Icon(
            imageVector = MikaIcons.Hand,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = Color.White,
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "GIÀNH QUYỀN",
                style = MikaType.BodyStrong.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "DỪNG (ESC)",
                style = MikaType.Micro.copy(fontWeight = FontWeight.SemiBold),
                color = c.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun phaseStatusText(phase: SkydivePhase): String = when (phase) {
    SkydivePhase.IDLE -> "SẴN SÀNG"
    SkydivePhase.LISTENING_LIVE -> "ĐANG NGHE TRỰC TIẾP"
    SkydivePhase.ACTING_LIVE -> "ĐANG THAO TÁC TRỰC TIẾP"
    SkydivePhase.COACH_HIGHLIGHT -> "ĐANG CHỈ DẪN TRÊN MÀN HÌNH"
    SkydivePhase.SAFETY_PAUSED -> "TẠM DỪNG AN TOÀN"
    SkydivePhase.HUMAN_TAKEOVER -> "BẠN ĐÃ GIÀNH QUYỀN"
}

private fun phaseStatusIcon(phase: SkydivePhase): ImageVector = when (phase) {
    SkydivePhase.IDLE -> MikaIcons.Shield
    SkydivePhase.LISTENING_LIVE -> MikaIcons.Mic
    SkydivePhase.ACTING_LIVE -> MikaIcons.Spark
    SkydivePhase.COACH_HIGHLIGHT -> MikaIcons.Eye
    SkydivePhase.SAFETY_PAUSED -> MikaIcons.Exclaim
    SkydivePhase.HUMAN_TAKEOVER -> MikaIcons.Hand
}
