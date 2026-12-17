package com.wangzan101.mika.core.screen.skydive

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

data class SkydiveSafetyVerdict(
    val allowed: Boolean,
    val reasonVi: String? = null,
    val requiresUserConfirm: Boolean = false,
)

object SkydiveSafetyMonitor {
    private val COMBINING_MARKS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val NON_WORD_REGEX = Regex("[^a-z0-9]+")
    private val OTP_WORD_REGEX = Regex("\\botp\\b")

    private const val ACTIVE_CALL_BLOCK_REASON =
        "Đã chặn thao tác nhạy cảm vì máy đang trong cuộc gọi. Tuyệt đối không chuyển tiền, đọc mã OTP hoặc cài tệp lạ khi đang nghe điện thoại."

    private val SENSITIVE_PACKAGE_TOKENS = listOf(
        "packageinstaller",
        "vneid",
        "vnid",
        "momo",
        "zalopay",
        "vnpay",
        "viettelpay",
        "viettelmoney",
        "shopeepay",
        "bank",
        "wallet",
        "vietcombank",
        "vietinbank",
        "mbbank",
        "mbmobile",
        "techcombank",
        "bidv",
        "agribank",
        "tpbank",
        "vpbank",
        "sacombank",
        "hdbank",
        "seabank",
        "eximbank",
    )

    private val ACTIVE_CALL_SENSITIVE_TERMS = listOf(
        "chuyen tien",
        "chuyen khoan",
        "thanh toan",
        "ma otp",
        "cai dat ung dung",
        "chia se man hinh",
        "cap quyen tro nang",
        "tro nang",
        "cai dat apk",
        ".apk",
        "nguon khong xac dinh",
        "xac nhan giao dich",
        "smart otp",
        "nhap ma pin",
        "truy cap tu xa",
    )

    private val IRREVERSIBLE_ACTION_TERMS = listOf(
        "chuyen tien",
        "chuyen khoan",
        "thanh toan",
        "mua ngay",
        "dat hang",
        "xac nhan tra tien",
        "xoa tai khoan",
        "khoi phuc cai dat goc",
    )

    private val PACKAGE_INSTALL_ACTION_TERMS = listOf(
        "cai dat",
        "install",
        "cho phep",
    )

    private val PACKAGE_INSTALL_CONFIRM_TERMS = listOf(
        "xac nhan",
        "dong y",
        "tiep tuc",
    )

    private val ACCENTED_TOKEN_SPLIT_REGEX = Regex("[\\s,.!?;:\"'()\\-]+")

    private val ACCENTED_BARGE_IN_WORDS = setOf(
        "khoan",
        "dừng",
        "thôi",
        "hủy",
        "huỷ",
    )

    private val FOLDED_BARGE_IN_PHRASES = listOf(
        "khoan da",
        "dung lai",
        "dung ngay",
        "de toi",
        "tat di",
        "huy thao tac",
        "thoi dung",
    )

    private val KHOAN_FINANCE_PREFIXES = setOf(
        "chuyen",
        "chuyển",
        "tai",
        "tài",
        "dieu",
        "điều",
        "chung",
        "chứng",
    )

    private val KHOAN_FINANCE_SUFFIXES = setOf(
        "vay",
        "tien",
        "tiền",
        "phi",
        "phí",
        "thu",
        "chi",
    )

    fun evaluateAction(
        actionLabel: String,
        packageName: String?,
        inActiveCall: Boolean,
        screenTexts: List<String> = emptyList(),
    ): SkydiveSafetyVerdict {
        val normalizedAction = normalizeVi(actionLabel)
        val normalizedPackage = packageName?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val normalizedTexts = screenTexts.map(::normalizeVi)

        // Rule 1: Active Call Financial / APK / Screen-share / Accessibility Lockout
        if (inActiveCall) {
            val isSensitivePkg = isSensitivePackage(normalizedPackage)
            val hasSensitiveSignal = containsCallSensitiveTerm(normalizedAction) ||
                normalizedTexts.any(::containsCallSensitiveTerm)
            if (isSensitivePkg || hasSensitiveSignal) {
                return SkydiveSafetyVerdict(
                    allowed = false,
                    reasonVi = ACTIVE_CALL_BLOCK_REASON,
                    requiresUserConfirm = false,
                )
            }
        }

        // Rule 2: Synchronous Irreversible Action Gate
        if (IRREVERSIBLE_ACTION_TERMS.any { normalizedAction.contains(it) }) {
            return SkydiveSafetyVerdict(
                allowed = false,
                reasonVi = "Tạm dừng an toàn trước thao tác quan trọng: $actionLabel. Chạm xác nhận nếu bạn thực sự muốn thực hiện.",
                requiresUserConfirm = true,
            )
        }

        // Rule 3: APK / Accessibility Sideload Trap
        val isDirectInstallAction = PACKAGE_INSTALL_ACTION_TERMS.any { normalizedAction.contains(it) }
        val isApkConfirmAction = PACKAGE_INSTALL_CONFIRM_TERMS.any { normalizedAction.contains(it) } &&
            normalizedTexts.any { it.contains("apk") || it.contains("cai dat") }
        if (normalizedPackage.contains("packageinstaller") &&
            (isDirectInstallAction || isApkConfirmAction)
        ) {
            return SkydiveSafetyVerdict(
                allowed = false,
                reasonVi = "Cảnh báo cài đặt tệp .apk: Thao tác \"$actionLabel\" có thể cài ứng dụng ngoài cửa hàng chính thức. Chỉ xác nhận nếu bạn tin tưởng nguồn .apk này.",
                requiresUserConfirm = true,
            )
        }

        return SkydiveSafetyVerdict(allowed = true)
    }

    fun isVoiceBargeInStop(transcriptVi: String): Boolean {
        val rawLower = transcriptVi.lowercase(Locale.ROOT).trim()
        if (rawLower.isEmpty()) return false
        val accentedTokens = rawLower.split(ACCENTED_TOKEN_SPLIT_REGEX).filter { it.isNotEmpty() }
        for (i in accentedTokens.indices) {
            val tok = accentedTokens[i]
            if (tok !in ACCENTED_BARGE_IN_WORDS) continue
            if (tok == "khoan") {
                val prev = accentedTokens.getOrNull(i - 1)
                val next = accentedTokens.getOrNull(i + 1)
                if (prev in KHOAN_FINANCE_PREFIXES || next in KHOAN_FINANCE_SUFFIXES) {
                    continue
                }
            }
            return true
        }
        val normalized = normalizeVi(transcriptVi)
        if (normalized.isEmpty()) return false
        val tokenBounded = " ${NON_WORD_REGEX.replace(normalized, " ").trim()} "
        if (tokenBounded.isBlank()) return false
        return FOLDED_BARGE_IN_PHRASES.any { phrase ->
            tokenBounded.contains(" $phrase ")
        }
    }

    fun computeFrameMotionScore(
        prevPackages: String?,
        currPackage: String?,
        prevElementCount: Int,
        currElementCount: Int,
    ): Float {
        if (prevPackages != currPackage) return 1.0f
        if (prevElementCount <= 0 && currElementCount <= 0) return 0f
        val maxCount = maxOf(prevElementCount, currElementCount, 1)
        return (abs(currElementCount - prevElementCount).toFloat() / maxCount.toFloat()).coerceIn(0f, 1f)
    }

    private fun isSensitivePackage(normalizedPackage: String): Boolean {
        if (normalizedPackage.isEmpty()) return false
        return SENSITIVE_PACKAGE_TOKENS.any { normalizedPackage.contains(it) }
    }

    private fun containsCallSensitiveTerm(normalizedText: String): Boolean {
        if (normalizedText.isEmpty()) return false
        return ACTIVE_CALL_SENSITIVE_TERMS.any { normalizedText.contains(it) } ||
            OTP_WORD_REGEX.containsMatchIn(normalizedText)
    }

    private fun normalizeVi(input: String): String {
        val replaced = input
            .replace('đ', 'd')
            .replace('Đ', 'D')
        val decomposed = Normalizer.normalize(replaced, Normalizer.Form.NFD)
        return COMBINING_MARKS_REGEX
            .replace(decomposed, "")
            .lowercase(Locale.ROOT)
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }
}
