package com.wangzan101.mika.settings

/** 界面配色:一直深色(Vela 烟熏黑曜石默认)、跟随系统、一直浅色。 */
enum class ThemeMode {
    System, Light, Dark;

    companion object {
        fun parse(s: String?): ThemeMode = entries.firstOrNull { it.name == s } ?: Dark
    }
}
