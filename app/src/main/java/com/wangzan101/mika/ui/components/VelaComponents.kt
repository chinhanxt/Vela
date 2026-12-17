package com.wangzan101.mika.ui.components

import android.graphics.BitmapFactory
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.wangzan101.mika.R
import com.wangzan101.mika.ui.theme.MikaColors
import com.wangzan101.mika.ui.theme.MikaIcons
import com.wangzan101.mika.ui.theme.MikaMotion
import com.wangzan101.mika.ui.theme.MikaShapes
import com.wangzan101.mika.ui.theme.MikaSize
import com.wangzan101.mika.ui.theme.MikaTheme
import com.wangzan101.mika.ui.theme.MikaType
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Vela 烟熏黑曜石立体硬件卡片表面:
 * 深色下无模糊大投影,依靠 #1A1D22 实体面与顶部高光边缘(14% 白 -> 卡片边)区分层级;
 * 浅色下在暖石底上附带柔和实体抬升投影与细描边。无 subcomposition(不使用 Modifier.composed)。
 */
fun Modifier.velaElevatedCard(
    colors: MikaColors,
    shape: Shape = RoundedCornerShape(24.dp),
): Modifier {
    return (if (!colors.isDark && colors.cardShadow.alpha > 0f) {
        this.shadow(
            elevation = 6.dp,
            shape = shape,
            clip = false,
            ambientColor = colors.cardShadow.copy(alpha = 0.14f),
            spotColor = colors.cardShadow.copy(alpha = 0.10f),
        )
    } else {
        this
    })
        .background(colors.surface, shape)
        .drawWithCache {
            val rimBrush = Brush.verticalGradient(
                colors = if (colors.isDark) {
                    listOf(Color.White.copy(alpha = 0.14f), colors.edge)
                } else {
                    listOf(Color.White.copy(alpha = 0.85f), colors.edge)
                },
            )
            val strokePx = 0.75.dp.toPx()
            val halfStroke = strokePx * 0.5f
            val rimStroke = Stroke(width = strokePx)
            val outline = shape.createOutline(size, layoutDirection, this)
            val roundRect = (outline as? Outline.Rounded)?.roundRect
            val insetTopLeft = Offset(halfStroke, halfStroke)
            val insetSize = Size(
                (size.width - strokePx).coerceAtLeast(0f),
                (size.height - strokePx).coerceAtLeast(0f),
            )
            val uniformRoundRect = roundRect != null &&
                roundRect.topLeftCornerRadius == roundRect.topRightCornerRadius &&
                roundRect.topLeftCornerRadius == roundRect.bottomLeftCornerRadius &&
                roundRect.topLeftCornerRadius == roundRect.bottomRightCornerRadius
            val cornerRadius = if (uniformRoundRect && roundRect != null) {
                CornerRadius(
                    (roundRect.topLeftCornerRadius.x - halfStroke).coerceAtLeast(0f),
                    (roundRect.topLeftCornerRadius.y - halfStroke).coerceAtLeast(0f),
                )
            } else {
                CornerRadius.Zero
            }

            onDrawWithContent {
                drawContent()
                if (uniformRoundRect) {
                    drawRoundRect(
                        brush = rimBrush,
                        topLeft = insetTopLeft,
                        size = insetSize,
                        cornerRadius = cornerRadius,
                        style = rimStroke,
                    )
                } else {
                    drawOutline(
                        outline = outline,
                        brush = rimBrush,
                        style = rimStroke,
                    )
                }
            }
        }
}

/** 分段胶囊栏单项配置。 */
data class VelaSegmentOption(
    val label: String,
    val icon: ImageVector? = null,
    val tag: String? = null,
)

/**
 * Vela 硬件分段胶囊切换栏:
 * 外槽为凹陷烟熏底([MikaColors.fill],24dp 圆角),激活项浮起([MikaColors.activeSegment],18dp 同心圆角 + 顶部高光边),
 * 每段最小触控高度 >= 48.dp,便于长辈与单手盲操。
 */
@Composable
fun VelaSegmentedPillBar(
    options: List<VelaSegmentOption>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (options.isEmpty()) return
    val c = MikaTheme.colors
    val reduce = MikaTheme.reduceMotion
    val activeRim = remember(c.isDark, c.edge) {
        Brush.verticalGradient(
            if (c.isDark) listOf(Color.White.copy(alpha = 0.18f), c.edge)
            else listOf(Color.White, c.edge),
        )
    }
    Row(
        modifier
            .fillMaxWidth()
            .background(c.fill, MikaShapes.SegmentOuter)
            .border(0.5.dp, c.edge, MikaShapes.SegmentOuter)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val largeFont = androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.2f
        options.forEachIndexed { index, option ->
            val selected = index == selectedIndex
            val interactionSource = remember { MutableInteractionSource() }
            val bg by animateColorAsState(
                targetValue = if (selected) c.activeSegment else Color.Transparent,
                animationSpec = MikaMotion.switch(reduce),
                label = "vela-seg-bg",
            )
            val fg by animateColorAsState(
                targetValue = if (selected) c.ink else c.ink2,
                animationSpec = MikaMotion.switch(reduce),
                label = "vela-seg-fg",
            )
            val iconTint by animateColorAsState(
                targetValue = if (selected) c.accentInk else c.ink2,
                animationSpec = MikaMotion.switch(reduce),
                label = "vela-seg-icon",
            )
            val segModifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .pressScale(interactionSource = interactionSource, targetScale = 0.98f)
                .then(
                    if (selected && !c.isDark && c.cardShadow.alpha > 0f) {
                        Modifier.shadow(
                            2.dp,
                            MikaShapes.SegmentInner,
                            clip = false,
                            ambientColor = c.cardShadow.copy(alpha = 0.12f),
                            spotColor = c.cardShadow.copy(alpha = 0.10f),
                        )
                    } else {
                        Modifier
                    },
                )
                .background(bg, MikaShapes.SegmentInner)
                .then(
                    if (selected) Modifier.border(0.75.dp, activeRim, MikaShapes.SegmentInner)
                    else Modifier,
                )
                .clip(MikaShapes.SegmentInner)
                .selectable(
                    selected = selected,
                    interactionSource = interactionSource,
                    indication = LocalIndication.current,
                    role = Role.Tab,
                    onClick = { onSelect(index) },
                )
                .padding(horizontal = if (largeFont) 4.dp else 10.dp, vertical = if (largeFont) 6.dp else 8.dp)
                .then(if (!option.tag.isNullOrEmpty()) Modifier.testTag(option.tag) else Modifier)

            if (largeFont) {
                Column(
                    modifier = segModifier,
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                ) {
                    if (option.icon != null) {
                        Icon(
                            imageVector = option.icon,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = iconTint,
                        )
                    }
                    Text(
                        text = option.label,
                        style = MikaType.Caption.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
                        color = fg,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Row(
                    modifier = segModifier,
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (option.icon != null) {
                        Icon(
                            imageVector = option.icon,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = iconTint,
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = option.label,
                        style = MikaType.Body.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
                        color = fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Volatile
private var cachedAcousticOrbBitmap: ImageBitmap? = null

@Composable
private fun rememberVelaAcousticOrb(): ImageBitmap? {
    val context = LocalContext.current.applicationContext
    val bitmap by produceState<ImageBitmap?>(initialValue = cachedAcousticOrbBitmap, context) {
        if (value == null) {
            value = withContext(Dispatchers.IO) {
                cachedAcousticOrbBitmap ?: runCatching {
                    BitmapFactory.decodeResource(context.resources, R.drawable.vela_acoustic_orb)?.asImageBitmap()
                }.getOrNull()?.also { cachedAcousticOrbBitmap = it }
            }
        }
    }
    return bitmap
}

/**
 * Vela 核心声学语音控制台:
 * 中心为 3D 烟熏黑曜石声学扬声器核心(后台线程解码缓存,零主线程卡顿),
 * 静置时无任何无意义循环闪烁(遵守 Antislop R-19);仅在 [listening] 或 [speaking] 为真时,
 * 通过 `graphicsLayer` 在绘制阶段驱动声波光环缩放与透明度。下方集成大触控音量推子。
 */
@Composable
fun VelaAcousticVoiceCore(
    listening: Boolean,
    speaking: Boolean,
    statusLabel: String,
    volumePercent: Int,
    onToggleListen: () -> Unit,
    onVolumeChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MikaTheme.colors
    val reduce = MikaTheme.reduceMotion
    val active = listening || speaking
    val orbBitmap = rememberVelaAcousticOrb()
    val interactionSource = remember { MutableInteractionSource() }

    val activeColor = when {
        listening -> c.accentVivid
        speaking -> c.ok
        else -> c.accentVivid
    }
    val ringTintState = animateColorAsState(
        targetValue = if (active) activeColor else c.edge,
        animationSpec = MikaMotion.switch(reduce),
        label = "vela-orb-ring-tint",
    )

    val pulseState: State<Float>? = if (active && !reduce) {
        rememberInfiniteTransition(label = "vela-acoustic-wave").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = if (speaking) 1100 else 1500, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "vela-wave-phase",
        )
    } else {
        null
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .velaElevatedCard(c, MikaShapes.HeroSheet)
            .clip(MikaShapes.HeroSheet)
            .padding(horizontal = 20.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            modifier = Modifier.size(164.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (active) {
                Box(
                    Modifier
                        .size(152.dp)
                        .graphicsLayer {
                            val phase = pulseState?.value ?: 0f
                            val s = if (reduce) 1.04f else 0.94f + phase * 0.16f
                            scaleX = s
                            scaleY = s
                            alpha = if (reduce) 0.45f else (1f - phase) * 0.55f
                        }
                        .drawWithCache {
                            val pulseStroke = Stroke(width = 2.dp.toPx())
                            val pulseRadius = size.minDimension * 0.5f - pulseStroke.width * 0.5f
                            onDrawBehind {
                                drawCircle(
                                    color = ringTintState.value,
                                    radius = pulseRadius,
                                    style = pulseStroke,
                                )
                            }
                        },
                )
            }

            Box(
                Modifier
                    .size(136.dp)
                    .pressScale(interactionSource = interactionSource, targetScale = 0.96f)
                    .graphicsLayer {
                        shadowElevation = (if (active) 14.dp else 8.dp).toPx()
                        shape = CircleShape
                        clip = false
                        ambientShadowColor = if (active) ringTintState.value.copy(alpha = 0.35f) else Color.Black.copy(alpha = 0.35f)
                        spotShadowColor = if (active) ringTintState.value.copy(alpha = 0.45f) else Color.Black.copy(alpha = 0.45f)
                    }
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = interactionSource,
                        indication = LocalIndication.current,
                        role = Role.Button,
                        onClickLabel = statusLabel,
                        onClick = onToggleListen,
                    )
                    .drawWithCache {
                        val fallbackBrush = Brush.radialGradient(
                            colors = listOf(Color(0xFF2B303A), Color(0xFF171A1F), Color(0xFF101215)),
                            center = Offset(size.width * 0.44f, size.height * 0.38f),
                            radius = size.minDimension * 0.62f,
                        )
                        val orb = orbBitmap
                        val inset = if (orb != null) (orb.width * 0.168f).roundToInt() else 0
                        val srcSpan = if (orb != null) (orb.width - inset * 2).coerceAtLeast(1) else 1
                        val dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt())
                        val centerRadius = size.minDimension * 0.175f
                        val ringStroke = Stroke(width = 2.2.dp.toPx())
                        val rimStroke = Stroke(width = 1.25.dp.toPx())

                        onDrawBehind {
                            if (orb != null) {
                                drawImage(
                                    image = orb,
                                    srcOffset = IntOffset(inset, inset),
                                    srcSize = IntSize(srcSpan, srcSpan),
                                    dstOffset = IntOffset.Zero,
                                    dstSize = dstSize,
                                    filterQuality = FilterQuality.Medium,
                                )
                            } else {
                                drawCircle(fallbackBrush)
                                drawCircle(
                                    color = c.accentVivid,
                                    radius = centerRadius,
                                    style = ringStroke,
                                )
                            }
                            drawCircle(
                                color = ringTintState.value.copy(alpha = if (active) 0.85f else 0.35f),
                                radius = size.minDimension * 0.5f - rimStroke.width * 0.5f,
                                style = rimStroke,
                            )
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(44.dp)
                        .drawBehind {
                            drawCircle(
                                color = if (active) ringTintState.value.copy(alpha = 0.22f) else Color(0xFF1A1D22).copy(alpha = 0.72f),
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (speaking) MikaIcons.Sound else MikaIcons.Mic,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                        tint = if (active) Color.White else c.accentVivid,
                    )
                }
            }
        }

        Text(
            text = statusLabel,
            style = MikaType.Title,
            color = if (active) (if (speaking) c.ok else c.accentInk) else c.ink,
            textAlign = TextAlign.Center,
            modifier = if (!listening) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier,
        )

        VelaTactileFillSlider(
            percent = volumePercent,
            onPercentChange = onVolumeChange,
            label = "Âm lượng loa",
            icon = if (volumePercent <= 0) MikaIcons.Mute else MikaIcons.Sound,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * Vela 实体触感填充推子:
 * 标题与百分比置于轨道上方独立高对比行(杜绝文字跨越填充边界导致局部对比度跌落,遵守 Antislop R-25);
 * 下方 48.dp 高凹陷推子轨道支持单点跳转、水平拖拽与无障碍步进调节(`setProgress`),绘制对象经 `drawWithCache` 缓存。
 */
@Composable
fun VelaTactileFillSlider(
    percent: Int,
    onPercentChange: (Int) -> Unit,
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
) {
    val c = MikaTheme.colors
    val reduce = MikaTheme.reduceMotion
    val clamped = percent.coerceIn(0, 100)
    val latestOnChange by rememberUpdatedState(onPercentChange)
    val animatedFraction = animateFloatAsState(
        targetValue = clamped / 100f,
        animationSpec = if (reduce) snap() else tween(durationMillis = 120, easing = MikaMotion.Decelerate),
        label = "vela-slider-fill",
    )
    val trackShape = MikaShapes.SegmentInner

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = c.ink2,
                )
                Text(
                    text = label,
                    style = MikaType.BodyStrong,
                    color = c.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "$clamped%",
                style = MikaType.Value.copy(fontWeight = FontWeight.SemiBold),
                color = c.ink2,
                maxLines = 1,
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(trackShape)
                .background(c.fill, trackShape)
                .border(0.75.dp, c.edge, trackShape)
                .semantics {
                    contentDescription = "$label, $clamped%"
                    setProgress { target ->
                        val next = (target * 100f).roundToInt().coerceIn(0, 100)
                        latestOnChange(next)
                        true
                    }
                }
                .progressSemantics(
                    value = clamped / 100f,
                    valueRange = 0f..1f,
                    steps = 19,
                )
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        if (size.width > 0) {
                            val next = ((offset.x / size.width.toFloat()) * 100f).roundToInt().coerceIn(0, 100)
                            latestOnChange(next)
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        if (size.width > 0) {
                            val next = ((change.position.x / size.width.toFloat()) * 100f).roundToInt().coerceIn(0, 100)
                            latestOnChange(next)
                        }
                    }
                }
                .drawWithCache {
                    val fillBrush = Brush.horizontalGradient(
                        colors = if (c.isDark) {
                            listOf(c.activeSegment, Color(0xFF434C5B))
                        } else {
                            listOf(Color(0xFFD6D2C9), Color(0xFFC4BFB4))
                        },
                    )
                    val corner = CornerRadius(18.dp.toPx())
                    val thumbCorner = CornerRadius(2.dp.toPx())
                    val thumbW = 3.dp.toPx()
                    val thumbPadV = 10.dp.toPx()
                    val tickRadius = 1.5.dp.toPx()
                    val tickColor = c.ink3.copy(alpha = 0.35f)

                    onDrawBehind {
                        // 绘制 4 个微刻度锚点(20% / 40% / 60% / 80%)
                        val cy = size.height * 0.5f
                        for (step in 1..4) {
                            val tx = size.width * (step * 0.2f)
                            drawCircle(color = tickColor, radius = tickRadius, center = Offset(tx, cy))
                        }

                        val fillW = (size.width * animatedFraction.value.coerceIn(0f, 1f))
                        if (fillW > 1f) {
                            drawRoundRect(
                                brush = fillBrush,
                                topLeft = Offset.Zero,
                                size = Size(fillW, size.height),
                                cornerRadius = corner,
                            )
                        }

                        val thumbX = (fillW - thumbW - 6.dp.toPx()).coerceIn(6.dp.toPx(), (size.width - thumbW - 6.dp.toPx()).coerceAtLeast(6.dp.toPx()))
                        drawRoundRect(
                            color = c.ink.copy(alpha = 0.94f),
                            topLeft = Offset(thumbX, thumbPadV),
                            size = Size(thumbW, (size.height - thumbPadV * 2f).coerceAtLeast(8f)),
                            cornerRadius = thumbCorner,
                        )
                    }
                },
        )
    }
}

/**
 * Vela 精密微刻度遥测卡片:
 * 顶部展示图标块、标题、副标题与可选展开入口(>= 48.dp 热区);
 * 中部采用 `drawWithCache` 零分配绘制 28 格硬件微刻度进度表;底部展示下限刻度与当前读数。
 */
@Composable
fun VelaMicroTickTelemetryCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    progress: Float,
    minLabel: String,
    valueLabel: String,
    onExpand: (() -> Unit)? = null,
    expandLabel: String = "",
    modifier: Modifier = Modifier,
) {
    val c = MikaTheme.colors
    val reduce = MikaTheme.reduceMotion
    val clampedProgress = progress.coerceIn(0f, 1f)
    val animatedProgress = animateFloatAsState(
        targetValue = clampedProgress,
        animationSpec = MikaMotion.switch(reduce),
        label = "vela-telemetry-progress",
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .velaElevatedCard(c, MikaShapes.Card)
            .clip(MikaShapes.Card)
            .then(
                if (onExpand != null && expandLabel.isEmpty()) {
                    Modifier.clickable(role = Role.Button, onClick = onExpand)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 16.dp, vertical = 15.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .background(c.fill, MikaShapes.Chip)
                    .border(0.5.dp, c.edge, MikaShapes.Chip),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(19.dp),
                    tint = c.ink,
                )
            }
            if (onExpand != null) {
                val a11yLabel = expandLabel.ifBlank { title }
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(c.fill, CircleShape)
                        .border(0.5.dp, c.edge, CircleShape)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = a11yLabel,
                            onClick = onExpand,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    DirectionalIcon(
                        icon = MikaIcons.Chevron,
                        contentDescription = a11yLabel,
                        modifier = Modifier.size(MikaSize.SmallIcon),
                        tint = c.ink2,
                    )
                }
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MikaType.BodyStrong,
                color = c.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MikaType.Caption,
                    color = c.ink2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .drawWithCache {
                    val ticks = 22
                    val tickW = 2.dp.toPx()
                    val corner = CornerRadius(1.dp.toPx())
                    val majorH = size.height * 0.72f
                    val minorH = size.height * 0.48f
                    val litColor = c.ink2
                    val unlitColor = c.fill
                    val needleW = 3.dp.toPx()
                    val needleCorner = CornerRadius(1.5.dp.toPx())

                    onDrawBehind {
                        val gap = if (ticks > 1) (size.width - tickW * ticks) / (ticks - 1) else 0f
                        val litCount = (animatedProgress.value * ticks).roundToInt().coerceIn(0, ticks)
                        for (i in 0 until ticks) {
                            val isMajor = i % 7 == 0 || i == ticks - 1
                            val th = if (isMajor) majorH else minorH
                            val top = (size.height - th) * 0.5f
                            val x = i * (tickW + gap)
                            val color = if (i < litCount) litColor else unlitColor
                            drawRoundRect(
                                color = color,
                                topLeft = Offset(x, top),
                                size = Size(tickW, th),
                                cornerRadius = corner,
                            )
                        }
                        val needleX = (size.width * animatedProgress.value).coerceIn(needleW * 0.5f, (size.width - needleW * 0.5f).coerceAtLeast(needleW * 0.5f))
                        drawRoundRect(
                            color = c.ink,
                            topLeft = Offset(needleX - needleW * 0.5f, 0f),
                            size = Size(needleW, size.height),
                            cornerRadius = needleCorner,
                        )
                    }
                },
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = minLabel,
                style = MikaType.Hint,
                color = c.ink3,
                maxLines = 1,
            )
            Text(
                text = valueLabel,
                style = MikaType.Value.copy(fontWeight = FontWeight.SemiBold),
                color = c.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 场景快速设置清单中的单步说明。 */
data class VelaSetupStep(
    val icon: ImageVector,
    val text: String,
)

/**
 * Vela 余烬橙主行动胶囊按钮:
 * 高度 >= 56.dp([MikaSize.Button]),底色使用 WCAG AA 校验的 [MikaColors.accent](#CC450E / #C8430E),
 * 顶部带 1.dp [MikaColors.accentVivid](#F05A1A) 高光边缘,禁用透明度与按压缩放均延迟到绘制阶段(`graphicsLayer`)。
 */
@Composable
fun VelaEmberCtaPill(
    text: String,
    leadingIcon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = MikaTheme.colors
    val reduce = MikaTheme.reduceMotion
    val interactionSource = remember { MutableInteractionSource() }
    val bg by animateColorAsState(
        targetValue = c.accent,
        animationSpec = MikaMotion.switch(reduce),
        label = "vela-cta-bg",
    )
    val rimBrush = remember(c.accentVivid, c.accent) {
        Brush.verticalGradient(listOf(c.accentVivid, c.accent))
    }

    Row(
        modifier = modifier
            .heightIn(min = MikaSize.Button)
            .pressScale(enabled = enabled, interactionSource = interactionSource)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .shadow(
                elevation = if (enabled) 8.dp else 0.dp,
                shape = MikaShapes.Pill,
                clip = false,
                ambientColor = c.accentVivid.copy(alpha = 0.25f),
                spotColor = c.accentVivid.copy(alpha = 0.35f),
            )
            .background(bg, MikaShapes.Pill)
            .border(1.dp, rimBrush, MikaShapes.Pill)
            .clip(MikaShapes.Pill)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 22.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = leadingIcon,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = c.onAccent,
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = text,
            style = MikaType.BodyStrong,
            color = c.onAccent,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Vela 免提场景一键引导卡(驾驶、厨房、长辈语音助手等):
 * 按实际流程步数动态渲染 [steps](绝不硬编码 3 步模板,遵守 Antislop R-05),底部配备余烬主行动胶囊按钮。
 */
@Composable
fun VelaScenarioQuickSetupCard(
    heroIcon: ImageVector,
    title: String,
    description: String,
    setupHeading: String,
    steps: List<VelaSetupStep>,
    ctaText: String,
    onActivate: () -> Unit,
    onClose: (() -> Unit)? = null,
    closeLabel: String = "",
    modifier: Modifier = Modifier,
) {
    val c = MikaTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .velaElevatedCard(c, MikaShapes.HeroSheet)
            .clip(MikaShapes.HeroSheet)
            .padding(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(c.accentSoft, CircleShape)
                    .border(1.dp, c.accentVivid.copy(alpha = 0.42f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = heroIcon,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    tint = c.accentInk,
                )
            }
            Text(
                text = title,
                style = MikaType.Title,
                color = c.ink,
                modifier = Modifier.weight(1f),
            )
            if (onClose != null) {
                BarIconButton(
                    icon = MikaIcons.Close,
                    label = closeLabel,
                    onClick = onClose,
                    tint = c.ink2,
                    iconSize = 18.dp,
                )
            }
        }

        if (description.isNotBlank()) {
            Text(
                text = description,
                style = MikaType.Body,
                color = c.ink2,
            )
        }

        if (steps.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(c.surfaceElevated, MikaShapes.SegmentInner)
                    .border(0.5.dp, c.edge, MikaShapes.SegmentInner)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (setupHeading.isNotBlank()) {
                    Text(
                        text = setupHeading,
                        style = MikaType.Label,
                        color = c.ink3,
                    )
                }
                steps.forEach { step ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .background(c.fill, MikaShapes.Tile),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = step.icon,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = c.accentInk,
                            )
                        }
                        Text(
                            text = step.text,
                            style = MikaType.Body,
                            color = c.inkSoft,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        VelaEmberCtaPill(
            text = ctaText,
            leadingIcon = heroIcon,
            onClick = onActivate,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
