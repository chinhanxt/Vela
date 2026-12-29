package com.wangzan101.mika.core.safety.callscam

import java.text.Normalizer
import java.util.ArrayDeque
import java.util.Locale

enum class CallRiskLevel {
    SAFE,
    CAUTION,
    DANGER,
}

enum class CallScamTactic(val titleVi: String) {
    AUTHORITY_IMPERSONATION("Giả danh Công an / Tòa án"),
    ISOLATION_COERCION("Ép giữ bí mật / Cô lập"),
    SCREEN_SHARE_APK("Dụ chia sẻ màn hình / Cài APK"),
    OTP_SAFE_ACCOUNT("Đòi mã OTP / Chuyển tiền xác minh"),
    DEEPFAKE_EMERGENCY("Giả người thân cấp cứu khẩn"),
    UTILITY_SIM_THREAT("Dọa cắt điện / Khóa SIM / Thuế"),
    BANKING_DURING_CALL("Mở Ngân hàng / VNeID khi đang nghe gọi"),
    SUSPICIOUS_NUMBER("Đầu số quốc tế / VoIP lạ"),
}

data class CallScamAssessment(
    val level: CallRiskLevel,
    val score: Int,
    val tactics: List<CallScamTactic>,
    val headlineVi: String,
    val warningVi: String,
    val spokenAlertVi: String,
    val shouldVibrateSos: Boolean,
    val shouldSuggestHangup: Boolean,
)

/**
 * Thread-safe sliding-window multi-turn call scam state machine for live Vietnamese phone and VoIP calls.
 */
class LiveCallScamAnalyzer {
    private val transcriptWindow = ArrayDeque<String>(WINDOW_SIZE)
    private var isSavedContact: Boolean = false
    private var isVoipAppCall: Boolean = false
    private var callerBaseScore: Int = 0
    private var hasSuspiciousNumber: Boolean = false
    private var bankingDuringCallTriggered: Boolean = false
    private val stickyTranscriptTactics = LinkedHashSet<CallScamTactic>()

    @Synchronized
    fun reset() {
        transcriptWindow.clear()
        isSavedContact = false
        isVoipAppCall = false
        callerBaseScore = 0
        hasSuspiciousNumber = false
        bankingDuringCallTriggered = false
        stickyTranscriptTactics.clear()
    }

    @Synchronized
    fun setCallerContext(
        phoneNumber: String?,
        isSavedContact: Boolean,
        isVoipAppCall: Boolean = false,
    ): CallScamAssessment {
        this.isSavedContact = isSavedContact
        this.isVoipAppCall = isVoipAppCall

        if (isSavedContact) {
            callerBaseScore = 0
            hasSuspiciousNumber = false
        } else if (isVoipAppCall || isHighRiskForeignOrSpoofed(phoneNumber)) {
            callerBaseScore = SCORE_SUSPICIOUS_NUMBER
            hasSuspiciousNumber = true
        } else {
            callerBaseScore = SCORE_UNKNOWN_DOMESTIC
            hasSuspiciousNumber = false
        }

        return buildAssessment()
    }

    @Synchronized
    fun onTranscriptChunk(text: String): CallScamAssessment {
        val normalized = normalizeVietnamese(text)
        if (normalized.isEmpty()) {
            return buildAssessment()
        }

        if (transcriptWindow.size >= WINDOW_SIZE) {
            transcriptWindow.removeFirst()
        }
        transcriptWindow.addLast(normalized)

        recomputeTranscriptTactics()
        return buildAssessment()
    }

    @Synchronized
    fun onForegroundAppDuringCall(packageName: String?): CallScamAssessment {
        val hasAnyTactic = hasSuspiciousNumber || stickyTranscriptTactics.isNotEmpty()
        val trimmedPkg = packageName?.trim()
        val isSettingsDuringScam = hasAnyTactic && trimmedPkg.equals("com.android.settings", ignoreCase = true)
        if (isSettingsDuringScam || (isProtectedFinanceOrInstallPackage(trimmedPkg) && (!isSavedContact || hasAnyTactic))) {
            bankingDuringCallTriggered = true
        }
        return buildAssessment()
    }

    @Synchronized
    fun currentAssessment(): CallScamAssessment = buildAssessment()

    private fun recomputeTranscriptTactics() {
        val paddedChunks = transcriptWindow.map { " $it " }
        val joinedPadded = " ${transcriptWindow.joinToString(" ")} "

        for (rule in TRANSCRIPT_RULES) {
            if (rule.tactic in stickyTranscriptTactics) continue
            val matched = rule.keywords.any { keyword ->
                val target = " $keyword "
                paddedChunks.any { it.contains(target) } || joinedPadded.contains(target)
            }
            if (matched) {
                stickyTranscriptTactics.add(rule.tactic)
            }
        }
    }

    private fun buildAssessment(): CallScamAssessment {
        val tactics = LinkedHashSet<CallScamTactic>()
        if (hasSuspiciousNumber) {
            tactics.add(CallScamTactic.SUSPICIOUS_NUMBER)
        }
        tactics.addAll(stickyTranscriptTactics)
        if (bankingDuringCallTriggered) {
            tactics.add(CallScamTactic.BANKING_DURING_CALL)
        }

        var score = callerBaseScore
        for (tactic in stickyTranscriptTactics) {
            score += tacticWeight(tactic)
        }

        val multiTacticCount = (if (hasSuspiciousNumber) 1 else 0) + stickyTranscriptTactics.size
        if (multiTacticCount >= 2) {
            score += COMBO_BONUS
        }

        if (bankingDuringCallTriggered) {
            score = maxOf(score, BANKING_DURING_CALL_MIN_SCORE)
        }

        val clampedScore = score.coerceIn(0, 100)
        val level = when {
            clampedScore >= DANGER_THRESHOLD -> CallRiskLevel.DANGER
            clampedScore >= CAUTION_THRESHOLD -> CallRiskLevel.CAUTION
            else -> CallRiskLevel.SAFE
        }

        val tacticList = tactics.toList()
        val isDanger = level == CallRiskLevel.DANGER

        val (headlineVi, warningVi, spokenAlertVi) = when {
            bankingDuringCallTriggered -> Triple(
                "NGUY HIỂM: Mở Ngân hàng / Cài ứng dụng khi đang gọi",
                BANKING_DURING_CALL_WARNING_VI,
                "Cảnh báo nguy hiểm! Đang trong cuộc gọi mà mở ứng dụng ngân hàng hoặc cài đặt ứng dụng. Hãy cúp máy ngay lập tức để tránh bị mất tiền và lộ mã OTP.",
            )

            level == CallRiskLevel.DANGER -> Triple(
                "NGUY HIỂM: Dấu hiệu lừa đảo qua điện thoại",
                "Phát hiện nhiều dấu hiệu lừa đảo: ${tacticList.joinToString(" · ") { it.titleVi }}. Tuyệt đối không chia sẻ màn hình, không cài tệp APK, không đọc mã OTP hay chuyển tiền. Hãy cúp máy ngay!",
                "Cảnh báo nguy hiểm! Cuộc gọi có dấu hiệu lừa đảo. Tuyệt đối không chuyển tiền, không đọc mã OTP và không chia sẻ màn hình. Hãy cúp máy ngay!",
            )

            level == CallRiskLevel.CAUTION -> Triple(
                "CẢNH BÁO: Cuộc gọi có dấu hiệu bất thường",
                "Ghi nhận dấu hiệu nghi vấn: ${tacticList.joinToString(" · ") { it.titleVi }}. Hãy giữ bình tĩnh, không làm theo yêu cầu cô lập hoặc cài ứng dụng lạ, và gọi kiểm tra lại với người thân.",
                "Lưu ý cảnh báo! Cuộc gọi có dấu hiệu đáng ngờ. Không làm theo yêu cầu bí mật hoặc chuyển tiền khi chưa xác minh.",
            )

            hasSuspiciousNumber -> Triple(
                "Lưu ý: Số quốc tế hoặc VoIP lạ",
                "Cuộc gọi đến từ đầu số quốc tế hoặc VoIP lạ. Hãy cảnh giác nếu người gọi tự xưng cơ quan chức năng hoặc yêu cầu chuyển tiền.",
                "",
            )

            else -> Triple(
                "Cuộc gọi an toàn",
                "Chưa ghi nhận dấu hiệu lừa đảo trong cuộc gọi hiện tại.",
                "",
            )
        }

        return CallScamAssessment(
            level = level,
            score = clampedScore,
            tactics = tacticList,
            headlineVi = headlineVi,
            warningVi = warningVi,
            spokenAlertVi = spokenAlertVi,
            shouldVibrateSos = isDanger,
            shouldSuggestHangup = isDanger,
        )
    }

    private data class TacticRule(
        val tactic: CallScamTactic,
        val weight: Int,
        val keywords: List<String>,
    )

    companion object {
        private const val WINDOW_SIZE = 16
        private const val CAUTION_THRESHOLD = 40
        private const val DANGER_THRESHOLD = 75
        private const val COMBO_BONUS = 20
        private const val SCORE_SUSPICIOUS_NUMBER = 28
        private const val SCORE_UNKNOWN_DOMESTIC = 10
        private const val BANKING_DURING_CALL_MIN_SCORE = 92

        private const val BANKING_DURING_CALL_WARNING_VI =
            "NGUY HIỂM: Đang trong cuộc gọi mà mở Ngân hàng / VNeID / Cài ứng dụng! Kẻ gian thường nhìn trộm mã OTP qua chia sẻ màn hình hoặc giục chuyển tiền. Hãy cúp máy ngay!"

        private val HIGH_RISK_PREFIXES = listOf(
            "+855",
            "+856",
            "+95",
            "0095",
            "+63",
            "0063",
            "00856",
            "+66",
            "+60",
            "+234",
            "+675",
            "+881",
            "+882",
            "+252",
            "00855",
            "0084",
            "+84113",
            "00113",
        )

        private val TRANSCRIPT_RULES = listOf(
            TacticRule(
                tactic = CallScamTactic.AUTHORITY_IMPERSONATION,
                weight = 48,
                keywords = listOf(
                    "cong an",
                    "canh sat dieu tra",
                    "vien kiem sat",
                    "toa an",
                    "bo cong an",
                    "lenh bat",
                    "lenh khoi to",
                    "lenh truy na",
                    "giay trieu tap",
                    "co quan dieu tra",
                    "ho so mat",
                    "duong day rua tien",
                    "buon ban ma tuy",
                    "cuc canh sat",
                ),
            ),
            TacticRule(
                tactic = CallScamTactic.ISOLATION_COERCION,
                weight = 42,
                keywords = listOf(
                    "giu bi mat",
                    "khong duoc noi voi ai",
                    "khong duoc ke",
                    "cam bao nguoi nha",
                    "ra cho vang",
                    "ra cho vang nghe may",
                    "khong duoc cup may",
                    "dang ghi am ho so",
                ),
            ),
            TacticRule(
                tactic = CallScamTactic.SCREEN_SHARE_APK,
                weight = 66,
                keywords = listOf(
                    "chia se man hinh",
                    "bat chia se man hinh",
                    "goi video zalo",
                    "ket ban zalo huong dan",
                    "cai phan mem dich vu cong",
                    "ung dung dich vu cong",
                    "app dich vu cong",
                    "tai file apk",
                    "tep apk",
                    "cong dich vu cong",
                    "cap nhat vneid",
                    "dinh danh muc 2",
                    "cap quyen tro nang",
                    "nhin thang vao camera",
                    "quet khuon mat sinh trac",
                    "xac thuc sinh trac hoc",
                    "cap nhat sinh trac hoc",
                    "bao hiem xa hoi",
                    "bhxh",
                    "vssid",
                    "can cuoc cong dan",
                    "dong bo cccd",
                ),
            ),
            TacticRule(
                tactic = CallScamTactic.OTP_SAFE_ACCOUNT,
                weight = 65,
                keywords = listOf(
                    "tai khoan tam giu",
                    "tai khoan an toan",
                    "chuyen tien xac minh",
                    "chuyen khoan tam thoi",
                    "chung minh trong sach",
                    "doc ma otp",
                    "gui ma otp",
                    "ma xac thuc 6 so",
                    "phong toa tai khoan",
                    "tai khoan ngan hang bi phong toa",
                    "tai khoan bi phong toa",
                ),
            ),
            TacticRule(
                tactic = CallScamTactic.DEEPFAKE_EMERGENCY,
                weight = 46,
                keywords = listOf(
                    "cap cuu benh vien",
                    "chuyen vien phi gap",
                    "chuyen khoan vien phi",
                    "dong vien phi",
                    "chuyen tien cap cuu",
                    "dang bi giu",
                    "cuu con voi",
                    "chuyen tien phau thuat gap",
                ),
            ),
            TacticRule(
                tactic = CallScamTactic.UTILITY_SIM_THREAT,
                weight = 38,
                keywords = listOf(
                    "cat dien",
                    "cat dien sau",
                    "ngung cap dien",
                    "no cuoc dien luc",
                    "khoa sim",
                    "khoa sim hai chieu",
                    "chuan hoa thue bao",
                    "cuc vien thong khoa thue bao",
                    "chi cuc thue",
                    "cuc thue",
                    "hoan thue",
                    "quyet toan thue",
                    "quyet toan thue khan",
                ),
            ),
        )

        private val TACTIC_WEIGHT_MAP: Map<CallScamTactic, Int> =
            TRANSCRIPT_RULES.associate { it.tactic to it.weight }

        val PROTECTED_FINANCE_PACKAGES: Set<String> = setOf(
            "com.VCB",
            "com.vietinbank.ipay",
            "com.vnpay.bidv",
            "vn.com.techcombank.bb.app",
            "com.mbmobile",
            "mobile.acb.com.vn",
            "com.vnpay.Agribank3g",
            "com.tpb.mb.gprsandroid",
            "com.vnpay.vpbankonline",
            "com.sacombank.ewallet",
            "com.sacombank.mbanking",
            "com.vnpay.hdbank",
            "vn.com.msb.smartbanking",
            "com.shb.mbanking",
            "com.vnpay.Eximbank",
            "com.ocb.omni",
            "xyz.be.cake",
            "com.vnpay.wallet",
            "com.beeasy.toppay",
            "com.vn.vib.mobilebanking",
            "com.mservice.momotransfer",
            "vn.com.vng.zalopay",
            "com.bplus.vtpay",
            "com.vnid",
            "com.google.android.packageinstaller",
            "com.android.packageinstaller",
        )

        private val VOIP_CALL_PACKAGES: Set<String> = setOf(
            "com.zing.zalo",
            "com.facebook.orca",
            "org.telegram.messenger",
            "com.viber.voip",
            "com.whatsapp",
        )

        private val CONG_AN_WORK_REGEX = Regex("công\\s+ăn")
        private val COMBINING_MARKS_REGEX = Regex("\\p{M}+")
        private val NON_ALNUM_REGEX = Regex("[^a-z0-9]+")

        fun isProtectedFinanceOrInstallPackage(pkg: String?): Boolean {
            if (pkg.isNullOrBlank()) return false
            val trimmed = pkg.trim()
            if (trimmed in PROTECTED_FINANCE_PACKAGES) return true
            val lower = trimmed.lowercase(Locale.ROOT)
            return PROTECTED_FINANCE_PACKAGES.any { it.equals(trimmed, ignoreCase = true) } ||
                lower.contains("mobilebanking") ||
                lower.contains("packageinstaller") ||
                lower.contains("vneid")
        }

        fun isVoipCallPackage(pkg: String?): Boolean {
            if (pkg.isNullOrBlank()) return false
            return pkg.trim().lowercase(Locale.ROOT) in VOIP_CALL_PACKAGES
        }

        private fun tacticWeight(tactic: CallScamTactic): Int = TACTIC_WEIGHT_MAP[tactic] ?: 0

        private fun isHighRiskForeignOrSpoofed(phoneNumber: String?): Boolean {
            if (phoneNumber.isNullOrBlank()) return false
            val compact = phoneNumber.filter { !it.isWhitespace() && it != '-' && it != '.' && it != '(' && it != ')' }
            if (compact.isEmpty()) return false
            if (HIGH_RISK_PREFIXES.any { compact.startsWith(it) }) return true
            if (compact.startsWith("+") && !compact.startsWith("+84") && compact.any { it.isDigit() }) return true
            val digitCount = compact.count { it.isDigit() }
            return digitCount > 13
        }

        /** Small letters without marks and signs, as the rules are written. */
        fun fold(said: String): String = normalizeVietnamese(said)

        private fun normalizeVietnamese(input: String): String {
            if (input.isBlank()) return ""
            val nfcLower = Normalizer.normalize(input, Normalizer.Form.NFC).lowercase(Locale.ROOT)
            val safeWorkFolded = CONG_AN_WORK_REGEX.replace(nfcLower, "viec lam")
            val dFolded = safeWorkFolded.replace('đ', 'd')
            val nfd = Normalizer.normalize(dFolded, Normalizer.Form.NFD)
            val withoutMarks = COMBINING_MARKS_REGEX.replace(nfd, "")
            return NON_ALNUM_REGEX.replace(withoutMarks, " ").trim()
        }
    }
}
