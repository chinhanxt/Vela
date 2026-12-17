package com.wangzan101.mika.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.wangzan101.mika.ui.theme.LocalReduceMotion
import com.wangzan101.mika.ui.theme.MikaIcons
import com.wangzan101.mika.ui.theme.MikaMotion
import com.wangzan101.mika.ui.theme.MikaShapes
import com.wangzan101.mika.ui.theme.MikaSize
import com.wangzan101.mika.ui.theme.MikaTheme
import com.wangzan101.mika.ui.theme.MikaType
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private val PressScaleSpring = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 650f)

/** Subtle tactile press scale for interactive controls, automatically disabled when reduceMotion is active. */
fun Modifier.pressScale(
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
    targetScale: Float = 0.97f,
): Modifier = this then PressScaleElement(enabled, interactionSource, targetScale)

private data class PressScaleElement(
    val enabled: Boolean,
    val interactionSource: MutableInteractionSource?,
    val targetScale: Float,
) : ModifierNodeElement<PressScaleNode>() {
    override fun create() = PressScaleNode(enabled, interactionSource, targetScale)

    override fun update(node: PressScaleNode) {
        node.update(enabled, interactionSource, targetScale)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "pressScale"
        properties["enabled"] = enabled
        properties["interactionSource"] = interactionSource
        properties["targetScale"] = targetScale
    }
}

private class PressScaleNode(
    private var enabled: Boolean,
    private var interactionSource: MutableInteractionSource?,
    private var targetScale: Float,
) : Modifier.Node(),
    LayoutModifierNode,
    PointerInputModifierNode,
    CompositionLocalConsumerModifierNode {

    override val shouldAutoInvalidate: Boolean get() = false

    private val scale = Animatable(1f)
    private var isPressed = false
    private var interactionJob: Job? = null
    private var animationJob: Job? = null

    override fun onAttach() {
        restartInteractionCollection()
        if (!isPressed && scale.value != 1f) {
            coroutineScope.launch { scale.snapTo(1f) }
        }
    }

    override fun onDetach() {
        interactionJob?.cancel()
        interactionJob = null
        animationJob?.cancel()
        animationJob = null
        isPressed = false
    }

    override fun onReset() {
        isPressed = false
        animationJob?.cancel()
        animationJob = null
        if (isAttached && scale.value != 1f) {
            coroutineScope.launch { scale.snapTo(1f) }
        }
    }

    fun update(
        enabled: Boolean,
        interactionSource: MutableInteractionSource?,
        targetScale: Float,
    ) {
        val sourceChanged = this.interactionSource !== interactionSource
        val paramsChanged = this.enabled != enabled || this.targetScale != targetScale
        this.enabled = enabled
        this.interactionSource = interactionSource
        this.targetScale = targetScale
        if (sourceChanged) {
            isPressed = false
            restartInteractionCollection()
        }
        if (sourceChanged || paramsChanged) {
            updateScaleAnimation()
        }
    }

    private fun restartInteractionCollection() {
        interactionJob?.cancel()
        interactionJob = null
        val source = interactionSource ?: return
        if (!isAttached) return
        interactionJob = coroutineScope.launch {
            val presses = mutableListOf<PressInteraction.Press>()
            source.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> presses.add(interaction)
                    is PressInteraction.Release -> presses.remove(interaction.press)
                    is PressInteraction.Cancel -> presses.remove(interaction.press)
                }
                val nextPressed = presses.isNotEmpty()
                if (isPressed != nextPressed) {
                    isPressed = nextPressed
                    updateScaleAnimation()
                }
            }
        }
    }

    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize,
    ) {
        if (interactionSource != null || pass != PointerEventPass.Final) return
        val nextPressed = when (pointerEvent.type) {
            PointerEventType.Press -> enabled && pointerEvent.changes.any { it.pressed }
            PointerEventType.Move -> isPressed && enabled &&
                pointerEvent.changes.any { c ->
                    c.pressed &&
                        c.position.x >= 0f && c.position.x <= bounds.width.toFloat() &&
                        c.position.y >= 0f && c.position.y <= bounds.height.toFloat()
                } &&
                !pointerEvent.changes.all { it.isConsumed }
            PointerEventType.Release -> enabled && pointerEvent.changes.any { it.pressed }
            PointerEventType.Exit -> false
            else -> return
        }
        if (isPressed != nextPressed) {
            isPressed = nextPressed
            updateScaleAnimation()
        }
    }

    override fun onCancelPointerInput() {
        if (interactionSource != null) return
        if (isPressed) {
            isPressed = false
            updateScaleAnimation()
        }
    }

    private fun updateScaleAnimation() {
        if (!isAttached) return
        val reduce = currentValueOf(LocalReduceMotion)
        val target = if (isPressed && enabled && !reduce) targetScale else 1f
        if (scale.targetValue == target && (!reduce || scale.value == target)) return
        animationJob?.cancel()
        animationJob = coroutineScope.launch {
            if (reduce) {
                scale.snapTo(target)
            } else {
                scale.animateTo(targetValue = target, animationSpec = PressScaleSpring)
            }
        }
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0) {
                val s = scale.value
                scaleX = s
                scaleY = s
            }
        }
    }
}

// ---------- 开关 ----------

/**
 * 开关:可视轨道 46×28、触控热区 >= 48dp,打开时采用鲜亮硬件余烬色([MikaTheme.colors.accentVivid])。
 * 透明度延迟至绘制阶段(`graphicsLayer`),系统关了动画时直接到位。
 * [onCheckedChange] 为空时只显示(整行可点时用)。
 */
@Composable
fun MikaSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = MikaTheme.colors
    val reduce = MikaTheme.reduceMotion
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val position by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = if (reduce) snap() else spring(dampingRatio = 0.86f, stiffness = 500f),
        label = "switch",
    )
    val thumbStretch by animateFloatAsState(
        targetValue = if (pressed && enabled && !reduce) 1.22f else 1f,
        animationSpec = if (reduce) snap() else spring(dampingRatio = 0.8f, stiffness = 600f),
        label = "switch-stretch",
    )
    val track by animateColorAsState(if (checked) c.accentVivid else c.greySoft, MikaMotion.switch(reduce), label = "switch-track")
    val thumb = if (checked && c.onAccent != Color.White) c.onAccent else c.thumb
    val ring = c.floatShadow.copy(alpha = 0.14f)
    Box(
        modifier
            .then(
                if (onCheckedChange != null) {
                    Modifier.minimumInteractiveComponentSize()
                        .toggleable(
                            value = checked,
                            enabled = enabled,
                            role = Role.Switch,
                            interactionSource = interactionSource,
                            indication = null,
                            onValueChange = onCheckedChange,
                        )
                } else {
                    Modifier
                },
            )
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(46.dp, 28.dp)
                .drawBehind {
                    drawRoundRect(track, cornerRadius = CornerRadius(size.height / 2))
                    val r = 11.5.dp.toPx()
                    val inset = 2.5.dp.toPx()
                    val cx = inset + r + (size.width - 2 * (inset + r)) * position
                    val center = Offset(cx, size.height / 2)
                    val w = r * 2 * thumbStretch
                    val h = r * 2
                    val thumbLeft = (center.x - w / 2).coerceIn(inset, size.width - inset - w)
                    drawRoundRect(
                        color = ring,
                        topLeft = Offset(thumbLeft - 0.6.dp.toPx(), center.y - h / 2 - 0.1.dp.toPx()),
                        size = Size(w + 1.2.dp.toPx(), h + 1.2.dp.toPx()),
                        cornerRadius = CornerRadius(h / 2),
                    )
                    drawRoundRect(
                        color = thumb,
                        topLeft = Offset(thumbLeft, center.y - h / 2),
                        size = Size(w, h),
                        cornerRadius = CornerRadius(h / 2),
                    )
                },
        )
    }
}

// ---------- 胶囊 ----------

enum class PillTone { Ok, Warn, Neutral, Accent }

/** 状态胶囊:可用、需要你、已停用;强调色的文字采用 WCAG AA 校验的 [MikaTheme.colors.accentInk]。 */
@Composable
fun StatusPill(text: String, tone: PillTone = PillTone.Neutral, modifier: Modifier = Modifier) {
    val c = MikaTheme.colors
    if (LocalPlainList.current) {
        Text(text, modifier, style = MikaType.Value, color = if (tone == PillTone.Warn) c.warn else c.ink3, maxLines = 1)
        return
    }
    val (bg, fg) = when (tone) {
        PillTone.Ok -> c.okSoft to c.ok
        PillTone.Warn -> c.warnSoft to c.warn
        PillTone.Accent -> c.accentSoft to c.accentInk
        PillTone.Neutral -> c.greySoft to c.ink2
    }
    Text(
        text, modifier.background(bg, MikaShapes.Pill).padding(horizontal = 9.dp, vertical = 3.dp),
        style = PillText, color = fg, maxLines = 1,
    )
}

private val PillText = MikaType.Hint.copy(fontWeight = FontWeight.SemiBold)

// ---------- 按钮 ----------

/** 主按钮(余烬胶囊实底 + 顶部 accentVivid 高光边)、次按钮(卡片底 + accentInk 字)、浅填充按钮、文字按钮。 */
enum class ButtonKind { Primary, Secondary, Tonal, Text }

/** 大:页面底部 56dp;中:卡片里并排 48dp;小:行内紧凑视觉 36dp(仍带 48dp 最小触控热区)。 */
enum class ButtonSize(val height: Dp, val shape: RoundedCornerShape, val text: TextStyle, val padding: Dp) {
    Large(MikaSize.Button, MikaShapes.Pill, MikaType.BodyStrong, 22.dp),
    Medium(48.dp, MikaShapes.SegmentInner, MikaType.Body.copy(fontWeight = FontWeight.SemiBold), 16.dp),
    Small(36.dp, MikaShapes.Chip, MikaType.Caption.copy(fontWeight = FontWeight.SemiBold), 14.dp),
}

/** 按钮。主按钮默认采用胶囊圆角与顶部 [MikaTheme.colors.accentVivid] 立体边缘,触控热区 >= 48.dp。 */
@Composable
fun MikaButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.Primary,
    size: ButtonSize = ButtonSize.Large,
    enabled: Boolean = true,
    maxLines: Int = 1,
) {
    val c = MikaTheme.colors
    val reduce = MikaTheme.reduceMotion
    val shape: Shape = if (kind == ButtonKind.Primary) MikaShapes.Pill else size.shape
    val interactionSource = remember { MutableInteractionSource() }
    val (targetBg, targetFg) = when (kind) {
        ButtonKind.Primary -> c.accent to c.onAccent
        ButtonKind.Secondary -> c.surface to c.accentInk
        ButtonKind.Tonal -> c.fill to c.ink
        ButtonKind.Text -> Color.Transparent to c.accentInk
    }
    val bg by animateColorAsState(targetBg, MikaMotion.switch(reduce), label = "btn-bg")
    val fg by animateColorAsState(targetFg, MikaMotion.switch(reduce), label = "btn-fg")
    val primaryRim = remember(c.accentVivid, c.accent) {
        Brush.verticalGradient(listOf(c.accentVivid, c.accent))
    }
    Box(
        modifier
            .minimumInteractiveComponentSize()
            .pressScale(enabled = enabled, interactionSource = interactionSource)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .then(
                when (kind) {
                    ButtonKind.Primary -> Modifier
                        .background(bg, shape)
                        .border(1.dp, primaryRim, shape)
                    ButtonKind.Secondary -> Modifier.cardSurface(c, shape)
                    else -> Modifier.background(bg, shape)
                },
            )
            .clip(shape)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .then(
                if (maxLines == 1) Modifier.heightIn(min = size.height).padding(horizontal = size.padding)
                else Modifier.heightIn(min = size.height).padding(horizontal = size.padding, vertical = 6.dp),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = size.text,
            color = fg,
            textAlign = TextAlign.Center,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ---------- 分段控件 ----------

/** 分段控件:>= 48.dp 烟熏胶囊凹槽,激活段浮起([MikaTheme.colors.activeSegment])带顶部高光边。[tags] 是各段的测试标签。 */
@Composable
fun SegmentedControl(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    tags: List<String>? = null,
) {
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
            .background(c.fill, SegmentOuter)
            .border(0.5.dp, c.edge, SegmentOuter)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            val interactionSource = remember { MutableInteractionSource() }
            val pillBg by animateColorAsState(if (on) c.activeSegment else Color.Transparent, MikaMotion.switch(reduce), label = "seg-bg")
            val labelColor by animateColorAsState(if (on) c.ink else c.ink2, MikaMotion.switch(reduce), label = "seg-fg")
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .pressScale(interactionSource = interactionSource, targetScale = 0.98f)
                    .then(
                        if (on && !c.isDark && c.cardShadow.alpha > 0f) {
                            Modifier.shadow(2.dp, SegmentInner, clip = false, ambientColor = c.cardShadow.copy(alpha = 0.12f), spotColor = c.cardShadow.copy(alpha = 0.10f))
                        } else {
                            Modifier
                        },
                    )
                    .background(pillBg, SegmentInner)
                    .then(if (on) Modifier.border(0.75.dp, activeRim, SegmentInner) else Modifier)
                    .clip(SegmentInner)
                    .selectable(on, interactionSource = interactionSource, indication = LocalIndication.current, role = Role.Tab) { onSelect(i) }
                    .padding(horizontal = 6.dp, vertical = 6.dp)
                    .then(if (tags != null) Modifier.testTag(tags[i]) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = if (on) SegmentActiveText else SegmentText,
                    color = labelColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private val SegmentOuter = MikaShapes.SegmentOuter
private val SegmentInner = MikaShapes.SegmentInner
private val SegmentText = MikaType.Caption.copy(fontWeight = FontWeight.Medium)
private val SegmentActiveText = MikaType.Caption.copy(fontWeight = FontWeight.SemiBold)

/** Mirrors horizontal navigation symbols in RTL while leaving non-directional artwork unchanged. */
@Composable
fun DirectionalIcon(icon: ImageVector, contentDescription: String?, modifier: Modifier = Modifier, tint: Color) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val mirror = rtl && (icon == MikaIcons.Back || icon == MikaIcons.Forward || icon == MikaIcons.Chevron)
    Icon(icon, contentDescription, modifier.graphicsLayer { if (mirror) scaleX = -1f }, tint = tint)
}

// ---------- 顶栏 ----------

/**
 * 圆形图标按钮,48dp([MikaSize.IconButton]),顶栏和列表行末尾的操作都用它。
 * [badge] 为真时右上角一个鲜亮余烬小圆点;[enabled] 为假时经 `graphicsLayer` 变淡。
 */
@Composable
fun BarIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    glass: Boolean = false,
    enabled: Boolean = true,
    badge: Boolean = false,
    modifier: Modifier = Modifier,
    tint: Color = Color.Unspecified,
    iconSize: Dp = MikaSize.Icon,
) {
    val c = MikaTheme.colors
    Box(
        modifier
            .size(MikaSize.IconButton)
            .then(if (glass) Modifier.floatShadow(c, CircleShape).background(c.surface, CircleShape) else Modifier)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClickLabel = label, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        DirectionalIcon(
            icon = icon,
            contentDescription = label,
            modifier = Modifier.size(iconSize).graphicsLayer { alpha = if (enabled) 1f else 0.35f },
            tint = tint.takeOrElse { c.ink },
        )
        if (badge) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 10.dp, end = 9.dp)
                    .size(8.dp)
                    .background(c.bg, CircleShape)
                    .padding(1.dp)
                    .background(c.accentVivid, CircleShape),
            )
        }
    }
}

/**
 * 顶栏:56 高,左右各一个 48dp 图标按钮位,标题居中,可带一行副标题。
 * 底色默认是页面底色,内容在它下面滚动时不透字。
 */
@Composable
fun TopBar(
    title: String,
    left: ImageVector? = null,
    onLeft: () -> Unit = {},
    leftLabel: String = "",
    /** 左边按钮上的小圆点,见 [BarIconButton]。 */
    leftBadge: Boolean = false,
    right: (@Composable RowScope.() -> Unit)? = null,
    subtitle: String? = null,
    subtitleColor: Color = Color.Unspecified,
    background: Color = MikaTheme.colors.bg,
    titleModifier: Modifier = Modifier,
) {
    val c = MikaTheme.colors
    Box(Modifier.fillMaxWidth().pageBackground(background).windowInsetsPadding(WindowInsets.statusBars)) {
        Row(
            Modifier.fillMaxWidth().height(MikaSize.TopBar).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (left != null) BarIconButton(left, leftLabel, onLeft, badge = leftBadge) else Spacer(Modifier.size(MikaSize.IconButton))
            Column(
                Modifier.weight(1f).padding(horizontal = 4.dp).then(titleModifier),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(title, style = MikaType.Title, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!subtitle.isNullOrEmpty()) {
                    Text(
                        subtitle,
                        style = MikaType.Hint,
                        fontWeight = FontWeight.Medium,
                        color = if (subtitleColor == Color.Unspecified) c.ink3 else subtitleColor,
                        maxLines = 1,
                    )
                }
            }
            if (right != null) Row(verticalAlignment = Alignment.CenterVertically, content = right)
            else Spacer(Modifier.size(MikaSize.IconButton))
        }
    }
}

// ---------- 选择胶囊 ----------

/** 可选的胶囊(服务商、接口类型):带 >= 48dp 触控热区;选中时高对比实底、反色字。[small] 是行内的小号。 */
@Composable
fun SelectChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    small: Boolean = false,
    enabled: Boolean = true,
) {
    val c = MikaTheme.colors
    val reduce = MikaTheme.reduceMotion
    val shape = if (small) SmallChipShape else MikaShapes.Pill
    val interactionSource = remember { MutableInteractionSource() }
    val targetBg = when {
        selected -> c.accent
        small -> c.fill
        else -> c.surface
    }
    val targetFg = when {
        selected -> c.onAccent
        else -> c.ink
    }
    val bg by animateColorAsState(targetBg, MikaMotion.switch(reduce), label = "chip-bg")
    val fg by animateColorAsState(targetFg, MikaMotion.switch(reduce), label = "chip-fg")
    Box(
        modifier
            .minimumInteractiveComponentSize()
            .pressScale(enabled = enabled, interactionSource = interactionSource)
            .graphicsLayer { alpha = if (enabled) 1f else 0.38f },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .then(
                    when {
                        selected || small -> Modifier.background(bg, shape)
                        else -> Modifier.cardSurface(c, shape)
                    },
                )
                .clip(shape)
                .selectable(
                    selected = selected,
                    interactionSource = interactionSource,
                    indication = LocalIndication.current,
                    enabled = enabled,
                    role = Role.RadioButton,
                    onClick = onClick,
                )
                .heightIn(min = if (small) 30.dp else 36.dp)
                .padding(horizontal = if (small) 12.dp else 16.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                style = if (small) SmallChipText else ChipText,
                maxLines = 1,
                softWrap = false,
                color = fg,
            )
        }
    }
}

private val SmallChipShape = MikaShapes.Tile
private val ChipText = MikaType.Body.copy(fontWeight = FontWeight.Medium)
private val SmallChipText = MikaType.Hint.copy(fontWeight = FontWeight.Medium)

// ---------- 小标签 ----------

enum class TagTone { Neutral, Accent }

/** 能力小标签(工具调用、看图、64K):11 / 600,强调态使用 WCAG AA 校验的 [MikaTheme.colors.accentInk]。 */
@Composable
fun CapabilityTag(text: String, tone: TagTone = TagTone.Neutral) {
    val c = MikaTheme.colors
    val (bg, fg) = if (tone == TagTone.Accent) c.accentSoft to c.accentInk else c.greySoft to c.ink2
    Text(text, Modifier.background(bg, TagShape).padding(horizontal = 7.dp, vertical = 2.dp), style = TagText, color = fg, maxLines = 1)
}

private val TagShape = MikaShapes.Tile
private val TagText = MikaType.Micro.copy(fontWeight = FontWeight.SemiBold)

// ---------- 分页点 ----------

/** 上手流程底部的分页点:当前一步是 18 宽的余烬色短条,其余是 6 的灰点。 */
@Composable
fun ProgressDots(count: Int, current: Int, modifier: Modifier = Modifier) {
    val c = MikaTheme.colors
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
        repeat(count) { i ->
            Box(Modifier.size(if (i == current) 18.dp else 6.dp, 6.dp).background(if (i == current) c.accentVivid else c.hair, CircleShape))
        }
    }
}
