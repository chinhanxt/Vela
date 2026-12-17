package com.wangzan101.mika.settings

/**
 * 强调色(主按钮、选中、开关、用户消息、链接):默认余烬橙([Ember]),和深浅色([ThemeMode])任意搭配。
 * 各色在深浅色下都经过 WCAG AA 对比度校验,取值见 `ui/theme/Colors.kt` 的 `palette`。
 */
enum class ThemeAccent {
    Ember, Blue, Indigo, Purple, Pink, Teal, Graphite;

    companion object {
        fun parse(s: String?): ThemeAccent = entries.firstOrNull { it.name == s } ?: Ember
    }
}
