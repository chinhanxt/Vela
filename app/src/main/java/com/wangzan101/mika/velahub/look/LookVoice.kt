package com.wangzan101.mika.velahub.look

import com.wangzan101.mika.core.reflex.ReflexIntent
import com.wangzan101.mika.core.reflex.VietnameseReflexClassifier
import java.text.Normalizer

/** What a person says on the "Nhìn giúp tôi" screen, which has no buttons: everything is asked for by voice. */
sealed interface LookCommand {
    /** Take the photo now; [question] is what to look for when they said more than "chụp". */
    data class Shoot(val question: String?) : LookCommand
    data object ReadAgain : LookCommand
    data object Retake : LookCommand
    data object SendFamily : LookCommand
    data object Gallery : LookCommand
    data object Done : LookCommand
    /** A question about the photo already taken. */
    data class Ask(val question: String) : LookCommand
    data object Unclear : LookCommand
}

object LookVoice {
    private val CALL = Regex("""^(?:vela|ve la|be la)(?:\s+oi)?\s*""")
    private val POLITE = Regex("""\s+(?:di|nhe|nha|a|voi|giup|ho|cho toi|cho tui|cho bac|vela|vela oi|oi|luon|ngay)$""")

    private val SHOOT = Regex("""^(?:chup|chup anh|chup hinh|bam chup|bam|chup no|chup cai nay|ok|oke|okay|duoc roi|san sang)$""")
    /** One short word is what the recognisers get wrong most: with the camera up, these are "chụp" misheard. */
    private val SOUNDS_LIKE_SHOOT = Regex("""^(?:chup|chuc|chut|chub|chup|chu|chot|chop|chum|chung|chuoc|tru|trup|truc|trung|jup|chap)(?: (?:di|nhe|nha|nhai|anh|hinh|giup|dum|cai|luon|ngay|vela))*$""")
    private val AGAIN = Regex("""^(?:doc lai|noi lai|nhac lai|doc lai lan nua|noi lai lan nua|chua nghe ro|nghe lai|lap lai|gi co|sao co|ha|cai gi)$""")
    private val RETAKE = Regex("""^(?:chup lai|chup cai khac|chup tam khac|chup anh khac|chup them|xem cai khac|cai khac|lam lai|chup lai di)$""")
    private val SEND = Regex("""\b(?:gui|chia se)\b.*\b(?:con|chau|nguoi nha|nguoi than|zalo|vo|chong|em|anh|chi|ong|ba)\b|^gui(?: di| no| anh nay| cai nay)?$""")
    private val GALLERY = Regex("""\b(?:anh co san|anh trong may|chon anh|thu vien|anh cu|anh da chup|lay anh)\b""")
    private val DONE = Regex("""^(?:xong|xong roi|thoi|thoi duoc roi|cam on|cam on nhe|cam on vela|tam biet|dong|dong lai|thoat|thoat ra|khong can|khong can nua|het roi|vay thoi|ok cam on|duoc roi cam on|biet roi|hieu roi)$""")

    /** A question or a request to look; other talk in the room is not for Vela. */
    private val ABOUT_IT = Regex("""\b(?:gi|sao|khong|nao|may|bao nhieu|dau|ai|chua|doc|xem|nhin|giai thich|dich|ke|noi|uong|dung|mau|han|gia|lua dao)\b""")

    fun fold(s: String): String =
        Normalizer.normalize(s.lowercase().replace('đ', 'd'), Normalizer.Form.NFD)
            .replace(Regex("""\p{Mn}+"""), "")
            .replace(Regex("""[^a-z0-9 ]+"""), " ")
            .replace(Regex("""\s+"""), " ").trim()

    private fun core(said: String): String {
        var t = fold(said).replace(CALL, "")
        repeat(3) { t = t.replace(POLITE, "") }
        return t.trim()
    }

    /** While the camera is up and nothing has been taken. */
    fun beforePhoto(said: String): LookCommand {
        val t = core(said)
        if (t.isEmpty()) return LookCommand.Unclear
        return when {
            SHOOT.matches(t) || SOUNDS_LIKE_SHOOT.matches(fold(said).replace(CALL, "")) || t.startsWith("chup ") && !GALLERY.containsMatchIn(t) -> LookCommand.Shoot(null)
            GALLERY.containsMatchIn(t) -> LookCommand.Gallery
            t in setOf("thoi", "thoat", "dong", "dong lai", "khong can", "khong can nua", "tam biet", "huy") -> LookCommand.Done
            // "đọc giúp cái này", "thuốc này là gì": asked while pointing, so the photo is taken for it
            t.split(' ').size <= 10 && VietnameseReflexClassifier.classify(said) is ReflexIntent.LookHelp -> LookCommand.Shoot(said.trim())
            else -> LookCommand.Unclear
        }
    }

    /** After an answer was given. */
    fun afterAnswer(said: String): LookCommand {
        val t = core(said)
        if (t.isEmpty()) return LookCommand.Unclear
        return when {
            RETAKE.matches(t) || t == "chup" -> LookCommand.Retake
            AGAIN.matches(t) -> LookCommand.ReadAgain
            SEND.containsMatchIn(t) -> LookCommand.SendFamily
            GALLERY.containsMatchIn(t) -> LookCommand.Gallery
            DONE.matches(t) -> LookCommand.Done
            t.split(' ').size in 2..13 && ABOUT_IT.containsMatchIn(t) -> LookCommand.Ask(said.trim())
            else -> LookCommand.Unclear
        }
    }
}
