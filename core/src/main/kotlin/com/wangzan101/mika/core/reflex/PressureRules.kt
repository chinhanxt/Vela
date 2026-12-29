package com.wangzan101.mika.core.reflex

import kotlin.math.roundToInt

/** One reading of a blood pressure meter; [at] in milliseconds. */
data class Pressure(val sys: Int, val dia: Int, val pulse: Int?, val at: Long)

/**
 * What is said about a reading. The limits are the ones Vietnamese doctors use for hypertension (140/90) and for a crisis
 * (180/120). Vela names no illness and never speaks about changing a medicine.
 */
object PressureRules {
    /** Numbers a meter can show; anything else was misheard and is asked about again. */
    fun plausible(sys: Int, dia: Int): Boolean = sys in 60..260 && dia in 30..160 && sys > dia

    fun advice(p: Pressure): String = when {
        p.sys >= 180 || p.dia >= 120 -> "Số này rất cao. Bác ngồi nghỉ, đo lại sau 5 phút. Nếu đau ngực, khó thở, yếu tay chân thì gọi 115 ngay."
        p.sys >= 140 || p.dia >= 90 -> "Số này cao hơn mức nên có. Bác nghỉ một lúc rồi đo lại, nếu vẫn vậy thì nên hỏi bác sĩ."
        p.sys < 90 || p.dia < 60 -> "Số này hơi thấp. Bác ngồi nghỉ, uống nước, đứng dậy chậm thôi. Nếu chóng mặt thì báo con cháu."
        else -> "Số này trong mức bình thường."
    }

    fun recent(all: List<Pressure>, now: Long): String {
        val last = all.maxByOrNull { it.at } ?: return "Chưa ghi lần đo huyết áp nào."
        val week = all.filter { now - it.at in 0..WEEK_MS }
        val first = "Lần gần nhất là ${last.sys} trên ${last.dia}."
        if (week.size < 2) return first
        return "$first Trung bình ${week.size} lần đo trong 7 ngày qua là ${week.map { it.sys }.average().roundToInt()} trên ${week.map { it.dia }.average().roundToInt()}."
    }

    private const val WEEK_MS = 7 * 86_400_000L
}
