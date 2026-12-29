package com.wangzan101.mika.core.reflex.live

import com.wangzan101.mika.core.reflex.ReflexIntent
import com.wangzan101.mika.core.reflex.VietnameseReflexClassifier

/**
 * The model now and then answers "con đã ghi lại rồi ạ" without giving the command. For a medicine or a reminder that
 * kind word is worse than an error: nobody finds out until the dose is missed. The phone then does it by itself.
 */
object LiveKept {
    private val CLAIMED = Regex("""\b(?:da|se|vua)\s+(?:\S+\s+)?(?:ghi|dat|nhac|luu|hen|cai)\b|\b(?:ghi|dat|luu|hen|cai)\s+(?:\S+\s+){0,2}(?:xong|roi)\b""")

    /** What was asked for in [heard] and only promised in [reply]; asked only of a turn in which no command came. */
    fun forgotten(heard: String, reply: String): ReflexIntent? = when (val i = VietnameseReflexClassifier.classify(heard)) {
        ReflexIntent.MedicineTaken -> i
        is ReflexIntent.MedicineRemind, is ReflexIntent.SetAlarm, is ReflexIntent.SetTimer -> i.takeIf { CLAIMED.containsMatchIn(LiveSteps.fold(reply)) }
        else -> null
    }
}
