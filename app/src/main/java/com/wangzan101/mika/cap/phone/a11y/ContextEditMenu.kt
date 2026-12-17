package com.wangzan101.mika.cap.phone.a11y

/** Recognize the platform's Paste command without relying on any app's text. */
internal class ContextEditMenu(
    private val pasteLabel: String,
    private val extraLabels: Set<String> = emptySet(),
    private val pasteRoles: Set<String> = setOf("Button"),
    private val ignoreCase: Boolean = false,
) {
    fun isPaste(resourceId: String?, role: String?, label: String?): Boolean {
        if (resourceId == "android:id/paste" || resourceId == "android:id/floating_toolbar_menu_item_paste") return true
        if (role !in pasteRoles || label.isNullOrBlank()) return false
        val trimmed = label.trim()
        if (trimmed.equals(pasteLabel, ignoreCase = ignoreCase)) return true
        return extraLabels.any { trimmed.equals(it, ignoreCase = true) }
    }

    /** Other new controls can indicate a selection or an unrelated menu. */
    fun <T> freshPaste(before: Set<T>, nearby: List<T>, isPaste: (T) -> Boolean, containers: Set<T> = emptySet()): T? {
        val commands = nearby.filterNot { it in containers }
        val candidate = commands.filterNot { it in before }.singleOrNull() ?: return null
        return candidate.takeIf(isPaste)?.takeIf { commands.count(isPaste) == 1 }
    }

    companion object {
        private val EXTENDED_PASTE_ROLES = setOf("Button", "TextView", "View")
        private val FALLBACK_PASTE_LABELS = setOf("dán", "paste")

        /** Matches localized system paste label plus Vietnamese ("Dán") and English ("Paste") across custom popup roles. */
        fun withVietnameseFallbacks(pasteLabel: String): ContextEditMenu = ContextEditMenu(
            pasteLabel = pasteLabel,
            extraLabels = FALLBACK_PASTE_LABELS,
            pasteRoles = EXTENDED_PASTE_ROLES,
            ignoreCase = true,
        )
    }
}
