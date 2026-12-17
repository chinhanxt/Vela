package com.wangzan101.mika.core.agent

import com.wangzan101.mika.core.model.Author
import com.wangzan101.mika.core.model.ChatModel
import com.wangzan101.mika.core.model.Message
import com.wangzan101.mika.core.model.Part
import com.wangzan101.mika.core.model.Role
import com.wangzan101.mika.core.prompt.Prompts
import com.wangzan101.mika.core.model.decision.DecisionModel
import com.wangzan101.mika.core.model.decision.DecisionPolicy
import com.wangzan101.mika.core.reflex.VietnameseNormalizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** 只在准备调用本轮第一个工具时，独立判断用户是在讨论，还是要读取或操作。 */
internal class IntentGate(
    private val judge: ChatModel,
    private val fallback: ChatModel? = null,
    private val decision: DecisionModel? = null,
    private val onDecision: (String) -> Unit = {},
) {
    enum class Intent { Discuss, Read, Act }

    suspend fun assess(task: String, priorTurns: List<Turn>): Intent? {
        fastPassVietnamese(task)?.let { fast ->
            onDecision("fast_vi:${fast.name}")
            return fast
        }
        val prior = Conversation.context(priorTurns, maxTurns = 3, maxTokens = 800)
            ?.parts?.filterIsInstance<Part.Text>()?.joinToString("\n") { it.text }.orEmpty()
        if (decision != null) {
            val picked = try {
                withTimeoutOrNull(DECISION_TIMEOUT_MS) {
                    decision.choose(buildJsonObject {
                        put("currentMessage", task)
                        put("recentContext", prior)
                    }, Prompts.role("intent_decision"), OPTIONS, applicability = null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            val intent = picked?.takeIf { it.probability.isFinite() && it.probability in DecisionPolicy.MIN_PROBABILITY..1.0 }
                ?.choice?.takeIf { it in OPTIONS }?.let(::parse)
            onDecision(intent?.let { "selected:${it.name}" } ?: "fallback")
            if (intent != null) return intent
        }
        val input = buildString {
            if (prior.isNotEmpty()) appendLine(prior).appendLine()
            append("The user's current message:\n").append(task)
        }
        val messages = listOf(Message(Role.User, listOf(Part.Text(input)), Author.User))
        for (candidate in listOfNotNull(judge, fallback)) {
            val result = try {
                val reply = candidate.complete(Prompts.role("intent_gate"), messages, emptyList())
                parse(reply.parts.filterIsInstance<Part.Text>().joinToString("") { it.text })
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (result != null) return result
        }
        return null
    }

    companion object {
        const val DECISION_TIMEOUT_MS = 10_000L
        private val OPTIONS = linkedMapOf(
            "DISCUSS" to "Explain, assess, plan, or discuss. No current app or website state is needed.",
            "READ" to "Fetch current information from an app, website, file, or other live source. Navigation to read is allowed.",
            "ACT" to "Create, change, send, purchase, schedule, or otherwise perform an action now.",
        )
        fun parse(raw: String): Intent? = when (raw.trim().removePrefix("`").removeSuffix("`").trim().uppercase()) {
            "DISCUSS" -> Intent.Discuss
            "READ" -> Intent.Read
            "ACT" -> Intent.Act
            else -> null
        }

        private val VN_DIACRITIC = Regex(
            """[àáảãạăằắẳẵặâầấẩẫậđèéẻẽẹêềếểễệìíỉĩịòóỏõọôồốổỗộơờớởỡợùúủũụưừứửữựỳýỷỹỵ]""",
            RegexOption.IGNORE_CASE,
        )
        private val VN_HYPOTHETICAL_CLEANED = Regex(
            """(?<![\p{L}\p{N}])(?:nếu|giả sử|tại sao|vì sao|sao lại|có nên|nên không|làm sao|như thế nào|bằng cách nào|sau này|là gì|nghĩa là)(?![\p{L}\p{N}])""",
        )
        private val VN_HYPOTHETICAL_ASCII = Regex(
            """\b(?:neu|gia su|tai sao|vi sao|sao lai|co nen|nen khong|lam sao|nhu the nao|bang cach nao|sau nay|nghia la)\b""",
        )
        private val VN_ACT_CLEANED = Regex(
            """^(?:hãy\s+|hay\s+)?(?:mở|bật|tắt|gọi|nhắn|gửi|đặt|tạo|chụp|nhắc(?:\s+nhở)?|ghi\s+chú)\s+\S+""",
        )
        private val VN_READ_CLEANED = Regex(
            """^(?:hãy\s+|hay\s+)?(?:kiểm tra|tra cứu|tìm(?:\s+kiếm)?|xem|đọc|dịch|tính(?:\s+toán)?)\s+\S+""",
        )
        private val VN_ACT_ASCII_COLLOCATION = Regex(
            """^(?:hay\s+)?(?:(?:mo\s+(?:zalo|youtube|grab|xanh sm|momo|vneid|facebook|messenger|tiktok|ban do|chrome|may anh|tin nhan|cai dat|ung dung)|bat\s+(?:den|wifi|bluetooth|4g|5g|dinh vi)|tat\s+(?:den|wifi|bluetooth|4g|5g|tieng)|goi\s+(?:cho|dien|so)|nhan\s+(?:tin|cho)|gui\s+(?:tin|email|anh|cho)|dat\s+(?:bao thuc|hen gio|xe|lich|phong|ve)|tao\s+(?:ghi chu|lich|nhac nho|su kien)|chup\s+(?:anh|hinh|man hinh)|nhac\s+(?:nho|lich|toi|minh|em|bac|me|bo|ong|ba|uong|lam|di|hop|gio|giup))\b|ghi\s+chu\s+\S+)""",
        )
        private val VN_READ_ASCII_COLLOCATION = Regex(
            """^(?:hay\s+)?(?:(?:kiem tra|tra cuu|tim kiem|tim giup|xem)\s+\S+|(?:doc\s+(?:tin nhan|bao|thong bao|email|mail|truyen|sach|van ban|tai lieu|giup|ho)|dich\s+(?:sang|tu|cau|doan|bai|van ban|tieng|giup|ho)|tinh\s+(?:toan|tien|tong|hieu|tich|thuong|phan tram|thue|luong|lai|chi phi|gia|khoang cach|giup|ho|\d+))\b)""",
        )

        /**
         * < 0.5ms local fast-pass for unambiguous Vietnamese imperative commands so System 2 skips an extra LLM
         * classification round-trip when the user clearly starts with an action/lookup verb without hypothetical markers.
         */
        fun fastPassVietnamese(task: String): Intent? {
            val plain = QuoteMessage.words(task).trim()
            if (plain.isEmpty() || plain.contains('\n')) return null
            val norm = VietnameseNormalizer.analyze(plain)
            if (norm.cleaned.isEmpty()) return null
            if (VN_HYPOTHETICAL_CLEANED.containsMatchIn(norm.cleaned) || VN_HYPOTHETICAL_ASCII.containsMatchIn(norm.ascii)) {
                return null
            }
            val hasDiacritics = VN_DIACRITIC.containsMatchIn(plain)
            if (hasDiacritics) {
                if (VN_ACT_CLEANED.containsMatchIn(norm.cleaned)) return Intent.Act
                if (VN_READ_CLEANED.containsMatchIn(norm.cleaned)) return Intent.Read
            }
            if (VN_ACT_ASCII_COLLOCATION.containsMatchIn(norm.ascii)) return Intent.Act
            if (VN_READ_ASCII_COLLOCATION.containsMatchIn(norm.ascii)) return Intent.Read
            return null
        }
    }
}
