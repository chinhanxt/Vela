package com.wangzan101.mika.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import com.wangzan101.mika.settings.ThemeAccent

/**
 * 界面用到的全部颜色。页面一律从 [MikaTheme.colors] 取,不写死色值。
 * 默认深色为烟熏黑曜石(Smoked Obsidian),浅色为暖石纸(Warm Stone Paper),配余烬橙([ThemeAccent.Ember])。
 */
@Immutable
class MikaColors(
    /** 页面背景。 */
    val bg: Color,
    /** 卡片、分组。 */
    val surface: Color,
    /** 凹陷填充:次按钮、分段控件底槽、代码块底。 */
    val fill: Color,
    /** 文字三级:正文、次要、辅助。 */
    val ink: Color,
    val ink2: Color,
    val ink3: Color,
    /** 正文与辅助之间:比正文略柔和的说明字。 */
    val inkSoft: Color,
    /** 分隔线。 */
    val hair: Color,
    /** 卡片描边。 */
    val edge: Color,
    /** 主按钮实底强调色(保证 [onAccent] 对比度 >= 4.5:1)。 */
    val accent: Color,
    val accentSoft: Color,
    /** 强调色上的文字和图标。 */
    val onAccent: Color,
    val ok: Color,
    val okSoft: Color,
    /** 「需要你」:[warn] 用于文字,[warnSolid] 用于圆点、描边。 */
    val warn: Color,
    val warnSolid: Color,
    val warnSoft: Color,
    val bad: Color,
    val badSoft: Color,
    /** 图标块的底。 */
    val neutralSoft: Color,
    /** 助手回答的底:比页面背景高半阶的实色气泡。 */
    val answer: Color,
    /** 灰色胶囊、关着的开关。 */
    val greySoft: Color,
    /** 悬浮玻璃(输入栏、浮在内容上的按钮)的底和描边。 */
    val glass: Color,
    val glassEdge: Color,
    /** 卡片阴影;深色下卡片靠层级与高光边区分,为透明。 */
    val cardShadow: Color,
    /** 悬浮元素的阴影。 */
    val floatShadow: Color,
    /** 开关的圆钮。 */
    val thumb: Color,
    /**
     * 图表里分类的颜色(例如每家服务商一种),按固定的先后取;超出的归到 [seriesOther]。
     * 只给图形上色,文字一律用 ink 三级。
     */
    val series: List<Color>,
    val seriesOther: Color,
    /** 图表的网格线。 */
    val grid: Color,
    val isDark: Boolean,
    /** 抬升一层的高阶容器(弹窗、内嵌高亮块)。 */
    val surfaceElevated: Color = surface,
    /** 分段胶囊激活态浮块。 */
    val activeSegment: Color = surface,
    /** 鲜亮硬件强调色(激活开关轨道、按钮顶部高光边、抽屉把手、焦点徽标)。 */
    val accentVivid: Color = accent,
    /** 放在深/浅卡片底上的强调文字与小图标色(保证在卡片与激活段上对比度 >= 4.5:1)。 */
    val accentInk: Color = accent,
) {
    /** 换一种强调色,其余表面与文字层级不变;淡底透明度保持浅色 10%、深色 16%。 */
    fun withAccent(
        accent: Color,
        onAccent: Color,
        accentVivid: Color = accent,
        accentInk: Color = accent,
    ) = MikaColors(
        bg = bg, surface = surface, fill = fill, ink = ink, ink2 = ink2, ink3 = ink3, inkSoft = inkSoft, hair = hair, edge = edge,
        accent = accent, accentSoft = accent.copy(alpha = if (isDark) 0x29 / 255f else 0x1A / 255f), onAccent = onAccent,
        ok = ok, okSoft = okSoft, warn = warn, warnSolid = warnSolid, warnSoft = warnSoft, bad = bad, badSoft = badSoft,
        neutralSoft = neutralSoft, answer = answer, greySoft = greySoft, glass = glass, glassEdge = glassEdge,
        cardShadow = cardShadow, floatShadow = floatShadow, thumb = thumb, series = series, seriesOther = seriesOther,
        grid = grid, isDark = isDark,
        surfaceElevated = surfaceElevated, activeSegment = activeSegment,
        accentVivid = accentVivid, accentInk = accentInk,
    )

    /**
     * 聊天页用的颜色:深色下保持烟熏黑曜石 #111316 页面底与 #1E2229 实色回答气泡;
     * 浅色下页面为纯白、回答为暖石实色气泡 #EFECE6。实色不叠透明黑,避免发灰发脏。
     */
    fun forChat(): MikaColors {
        val page = if (isDark) bg else surface
        return MikaColors(
            bg = page, surface = surface, fill = fill, ink = ink, ink2 = ink2, ink3 = ink3, inkSoft = inkSoft, hair = hair, edge = edge,
            accent = accent, accentSoft = accentSoft, onAccent = onAccent,
            ok = ok, okSoft = okSoft, warn = warn, warnSolid = warnSolid, warnSoft = warnSoft, bad = bad, badSoft = badSoft,
            neutralSoft = neutralSoft, answer = if (isDark) Color(0xFF1E2229) else Color(0xFFEFECE6), greySoft = greySoft,
            glass = if (isDark) glass else Color(0xF5FFFFFF), glassEdge = glassEdge,
            cardShadow = cardShadow, floatShadow = floatShadow, thumb = thumb, series = series, seriesOther = seriesOther,
            grid = grid, isDark = isDark,
            surfaceElevated = surfaceElevated, activeSegment = activeSegment,
            accentVivid = accentVivid, accentInk = accentInk,
        )
    }

    /**
     * 简约列表页(设置、模型、用量、关于、AI 电话)的配色:
     * 深色下保持烟熏黑曜石 #111316 / #1A1D22 / #23272E 层级(绝不用死黑 #000000);
     * 浅色下暖石纸 #F6F5F2 页面上放纯白分组 #FFFFFF。
     */
    fun forPlainList(): MikaColors = MikaColors(
        bg = if (isDark) Color(0xFF111316) else Color(0xFFF6F5F2),
        surface = if (isDark) Color(0xFF1A1D22) else Color(0xFFFFFFFF),
        fill = fill, ink = ink, ink2 = ink2, ink3 = ink3, inkSoft = inkSoft, hair = hair,
        edge = if (isDark) edge else Color.Transparent,
        accent = accent, accentSoft = accentSoft, onAccent = onAccent,
        ok = ok, okSoft = okSoft, warn = warn, warnSolid = warnSolid, warnSoft = warnSoft, bad = bad, badSoft = badSoft,
        neutralSoft = neutralSoft, answer = answer, greySoft = greySoft, glass = glass, glassEdge = glassEdge,
        cardShadow = Color.Transparent, floatShadow = floatShadow, thumb = thumb, series = series, seriesOther = seriesOther,
        grid = grid, isDark = isDark,
        surfaceElevated = if (isDark) Color(0xFF23272E) else Color(0xFFFFFFFF),
        activeSegment = activeSegment,
        accentVivid = accentVivid,
        accentInk = accentInk,
    )

    /** 用户气泡的底:淡强调色压成实色。 */
    val userBubble: Color
        get() = accent.copy(alpha = if (isDark) 0.24f else 0.10f).compositeOver(if (isDark) bg else surface)
}

/** 暖石纸浅色主题(Warm Stone Paper),全层级通过 WCAG 2.x AA 校验。 */
val LightColors = MikaColors(
    bg = Color(0xFFF6F5F2),
    surface = Color(0xFFFFFFFF),
    fill = Color(0xFFE8E5DF),
    ink = Color(0xFF16181C),
    ink2 = Color(0xFF4C525D),
    ink3 = Color(0xFF5C6370),
    inkSoft = Color(0xFF343940),
    hair = Color(0x1616181C),
    edge = Color(0x1216181C),
    accent = Color(0xFFC8430E),
    accentSoft = Color(0x1AC8430E),
    onAccent = Color(0xFFFFFFFF),
    ok = Color(0xFF188244),
    okSoft = Color(0x1F188244),
    warn = Color(0xFFA35F00),
    warnSolid = Color(0xFFFF9F0A),
    warnSoft = Color(0x1FFF9F0A),
    bad = Color(0xFFD1342A),
    badSoft = Color(0x1AD1342A),
    neutralSoft = Color(0xFFEFECE6),
    answer = Color(0xFFEFECE6),
    greySoft = Color(0xFFE4E0D8),
    glass = Color(0xCCFFFFFF),
    glassEdge = Color(0x1616181C),
    cardShadow = Color(0xFF16181C),
    floatShadow = Color(0xFF16181C),
    thumb = Color(0xFFFFFFFF),
    series = listOf(Color(0xFFF05A1A), Color(0xFF8690A2), Color(0xFF3ED57F)),
    seriesOther = Color(0xFF687285),
    grid = Color(0x1216181C),
    isDark = false,
    surfaceElevated = Color(0xFFFFFFFF),
    activeSegment = Color(0xFFFFFFFF),
    accentVivid = Color(0xFFD94E14),
    accentInk = Color(0xFFB53A09),
)

/** 烟熏黑曜石深色主题(Smoked Obsidian),Vela 默认主题,全层级通过 WCAG 2.x AA 校验。 */
val DarkColors = MikaColors(
    bg = Color(0xFF111316),
    surface = Color(0xFF1A1D22),
    fill = Color(0xFF2A2F38),
    ink = Color(0xFFF4F5F7),
    ink2 = Color(0xFFAEB6C3),
    ink3 = Color(0xFF99A2B0),
    inkSoft = Color(0xFFD6DAE2),
    hair = Color(0x1AFFFFFF),
    edge = Color(0x17FFFFFF),
    accent = Color(0xFFCC450E),
    accentSoft = Color(0x29CC450E),
    onAccent = Color(0xFFFFFFFF),
    ok = Color(0xFF3ED57F),
    okSoft = Color(0x243ED57F),
    warn = Color(0xFFFFB340),
    warnSolid = Color(0xFFFF9F0A),
    warnSoft = Color(0x29FF9F0A),
    bad = Color(0xFFFF6E66),
    badSoft = Color(0x24FF6E66),
    neutralSoft = Color(0xFF23272E),
    answer = Color(0xFF1E2229),
    greySoft = Color(0xFF2A2F38),
    glass = Color(0xCC1A1D22),
    glassEdge = Color(0x22FFFFFF),
    cardShadow = Color.Transparent,
    floatShadow = Color(0xFF000000),
    thumb = Color(0xFFFFFFFF),
    series = listOf(Color(0xFFF05A1A), Color(0xFF8690A2), Color(0xFF3ED57F)),
    seriesOther = Color(0xFF656E7D),
    grid = Color(0x16FFFFFF),
    isDark = true,
    surfaceElevated = Color(0xFF23272E),
    activeSegment = Color(0xFF323843),
    accentVivid = Color(0xFFF05A1A),
    accentInk = Color(0xFFFF7A42),
)

/** 按深浅色和强调色取整套颜色。余烬橙([ThemeAccent.Ember])就是 [LightColors] / [DarkColors] 本身。 */
fun palette(dark: Boolean, accent: ThemeAccent): MikaColors {
    val base = if (dark) DarkColors else LightColors
    if (accent == ThemeAccent.Ember) return base
    val (color, on) = accentTone(accent, dark)
    val (vivid, inkTone) = accentVariants(accent, dark)
    return base.withAccent(color, on, accentVivid = vivid, accentInk = inkTone)
}

/**
 * 七种可选强调色在浅色 / 深色下的主色与上方文字图标色。
 * 每组文字对比度 >= 4.75:1(深色) / 4.92:1(浅色),均满足 WCAG AA >= 4.5:1,且与页面背景对比度 >= 3.0:1(见 `AccentPaletteTest`)。
 */
fun accentTone(accent: ThemeAccent, dark: Boolean): Pair<Color, Color> = when (accent) {
    ThemeAccent.Ember -> (if (dark) DarkColors else LightColors).let { it.accent to it.onAccent }
    ThemeAccent.Blue -> Color(if (dark) 0xFF1469D9 else 0xFF0B63CE) to Color.White
    ThemeAccent.Indigo -> Color(if (dark) 0xFF5350E8 else 0xFF4E4BC4) to Color.White
    ThemeAccent.Purple -> Color(if (dark) 0xFF943ED4 else 0xFF8E35C9) to Color.White
    ThemeAccent.Pink -> Color(if (dark) 0xFFCC295C else 0xFFC42355) to Color.White
    ThemeAccent.Teal -> Color(if (dark) 0xFF0D7B75 else 0xFF097570) to Color.White
    ThemeAccent.Graphite -> if (dark) Color(0xFFE5E7EC) to Color(0xFF16181C) else Color(0xFF343940) to Color.White
}

/** 各强调色对应的 [MikaColors.accentVivid] 与 [MikaColors.accentInk]。 */
internal fun accentVariants(accent: ThemeAccent, dark: Boolean): Pair<Color, Color> = when (accent) {
    ThemeAccent.Ember -> (if (dark) DarkColors else LightColors).let { it.accentVivid to it.accentInk }
    ThemeAccent.Blue -> if (dark) Color(0xFF3D97FF) to Color(0xFF6EB2FF) else Color(0xFF1B75E8) to Color(0xFF0958B8)
    ThemeAccent.Indigo -> if (dark) Color(0xFF7D7AFF) to Color(0xFFA19FFF) else Color(0xFF5E5CE6) to Color(0xFF4340AD)
    ThemeAccent.Purple -> if (dark) Color(0xFFBF5AF2) to Color(0xFFD488FF) else Color(0xFFA448E0) to Color(0xFF7D2BB3)
    ThemeAccent.Pink -> if (dark) Color(0xFFFF4F80) to Color(0xFFFF80A3) else Color(0xFFDF3167) to Color(0xFFAD1D4A)
    ThemeAccent.Teal -> if (dark) Color(0xFF26B5AD) to Color(0xFF4DD4CC) else Color(0xFF0F8F89) to Color(0xFF076661)
    ThemeAccent.Graphite -> if (dark) Color(0xFFF4F5F7) to Color(0xFFE5E7EC) else Color(0xFF4C525D) to Color(0xFF343940)
}

/** 没有包在 [MikaTheme] 里时默认采用烟熏黑曜石深色([DarkColors])。 */
val LocalMikaColors = staticCompositionLocalOf { DarkColors }
