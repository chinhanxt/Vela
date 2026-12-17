package com.wangzan101.mika.velahub

import java.text.Normalizer
import java.util.Locale

enum class RiskLevel {
    DANGER,
    CAUTION,
    SAFE,
}

data class ScamVerdict(
    val level: RiskLevel,
    val headline: String,
    val reasons: List<String>,
    val advice: String,
    val spokenSummary: String,
)

/**
 * Offline 0ms Vietnamese scam and phishing detector covering 6 real-world categories in Vietnam.
 * Normalizes Vietnamese diacritics and leetspeak obfuscations (e.g. "c0ng an", "vne1d", "m4 0tp")
 * while inspecting raw URLs for IP hosts, .apk sideload links, brand spoofing, and shorteners.
 */
object LocalVnScamDetector {

    private val combiningMarks = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val multiSpace = Regex("\\s+")
    private val rawUrlPattern = Regex(
        """(?i)\b(?:https?://[^\s<>()"']+|www\.[^\s<>()"']+|[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+(?:/[^\s<>()"']*)?)""",
    )
    private val ipv4HostPattern = Regex("""^\d{1,3}(?:\.\d{1,3}){3}$""")
    private val standaloneApkPattern = Regex("""(?i)(?:^|[\s:/\\(=])([a-z0-9_.-]{2,}\.apk)(?:$|[\s).,;!?'"\]])""")

    private val shortenerDomains = setOf(
        "bit.ly", "tinyurl.com", "t.co", "cutt.ly", "rb.gy", "shorturl.at",
        "is.gd", "v.gd", "tiny.cc", "ow.ly", "rebrand.ly", "s.net.vn",
        "bom.so", "by.tn", "lnk.ink", "rutgon.me",
    )

    private val highRiskTlds = setOf(
        "xyz", "top", "vip", "icu", "click", "buzz", "loan", "win",
        "monster", "rest", "cfd", "sbs", "cyou", "pw", "tk", "gq", "ml", "cf",
    )

    private val knownValidTlds = setOf(
        "vn", "com", "net", "org", "gov", "edu", "info", "biz", "io", "me", "co",
        "app", "dev", "ai", "online", "site", "shop", "store", "club", "live",
        "tech", "cc", "ly", "at", "gd", "so", "tn", "ink", "gy",
    ) + highRiskTlds

    private val brandOfficialDomains: Map<String, Set<String>> = mapOf(
        "vietcombank" to setOf("vietcombank.com.vn"),
        "vcb" to setOf("vietcombank.com.vn"),
        "vcbdigibank" to setOf("vietcombank.com.vn"),
        "bidv" to setOf("bidv.com.vn"),
        "vietinbank" to setOf("vietinbank.vn"),
        "icb" to setOf("vietinbank.vn"),
        "agribank" to setOf("agribank.com.vn"),
        "techcombank" to setOf("techcombank.com", "techcombank.com.vn"),
        "mbbank" to setOf("mbbank.com.vn"),
        "vpbank" to setOf("vpbank.com.vn"),
        "tpbank" to setOf("tpbank.vn"),
        "sacombank" to setOf("sacombank.com.vn"),
        "acb" to setOf("acb.com.vn"),
        "hdbank" to setOf("hdbank.com.vn"),
        "shb" to setOf("shb.com.vn"),
        "vib" to setOf("vib.com.vn"),
        "msb" to setOf("msb.com.vn"),
        "ocb" to setOf("ocb.com.vn"),
        "seabank" to setOf("seabank.com.vn"),
        "lpbank" to setOf("lpbank.com.vn"),
        "momo" to setOf("momo.vn"),
        "zalopay" to setOf("zalopay.vn"),
        "zalo" to setOf("zalo.me", "zalo.vn"),
        "vneid" to setOf("vneid.gov.vn", "dinhdanhdientu.gov.vn"),
        "dichvucong" to setOf("dichvucong.gov.vn"),
        "thuedientu" to setOf("gdt.gov.vn"),
        "tongcucthue" to setOf("gdt.gov.vn"),
        "evn" to setOf("evn.com.vn"),
        "dienluc" to setOf("evn.com.vn"),
        "bhxh" to setOf("baohiemxahoi.gov.vn"),
        "vssid" to setOf("baohiemxahoi.gov.vn"),
        "shopee" to setOf("shopee.vn"),
        "viettel" to setOf("viettel.vn", "vietteltelecom.vn", "viettelpost.com.vn"),
        "vnpt" to setOf("vnpt.com.vn"),
        "mobifone" to setOf("mobifone.vn"),
    )

    fun analyze(raw: String): ScamVerdict {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return ScamVerdict(
                level = RiskLevel.SAFE,
                headline = "Chưa có nội dung cần kiểm tra",
                reasons = listOf("Bạn hãy dán tin nhắn, số tài khoản hoặc đường dẫn lạ vào ô kiểm tra."),
                advice = "Nếu có người gọi điện thúc giục chuyển tiền hoặc đọc mã OTP, hãy cúp máy và hỏi người thân trước.",
                spokenSummary = "Chưa có tin nhắn nào để kiểm tra. Bạn hãy bấm nút dán tin vừa sao chép để Vela xem giúp nhé.",
            )
        }

        val plain = normalizeForSearch(trimmed, foldLeetspeak = false)
        val leet = normalizeForSearch(trimmed, foldLeetspeak = true)
        val leetAltL = normalizeForSearch(trimmed, foldLeetspeak = true, oneAsL = true)
        val searchSpace = "$plain \n $leet \n $leetAltL"

        val reasons = linkedSetOf<String>()
        val matchedCategories = linkedSetOf<Category>()
        var riskScore = 0

        fun flag(category: Category, score: Int, reason: String) {
            matchedCategories.add(category)
            riskScore = maxOf(riskScore, score)
            reasons.add(reason)
        }

        // --- 6. URL & APK Inspector ---
        val urls = extractUrls(trimmed)
        var hasNonGovUrl = false
        var hasNonEvnUrl = false
        var hasAnyUrl = urls.isNotEmpty()
        var hasSuspiciousUrl = false

        if (standaloneApkPattern.containsMatchIn(trimmed) || standaloneApkPattern.containsMatchIn(plain) || containsAny(
                searchSpace,
                "tai file apk", "cai dat file apk", "cai file apk", "tai tep apk", "mo file apk",
            )
        ) {
            hasSuspiciousUrl = true
            flag(
                Category.URL_APK,
                100,
                "Tin nhắn yêu cầu tải hoặc cài đặt tệp .apk lạ ngoài kho ứng dụng chính thức, rất dễ bị chiếm quyền điều khiển điện thoại và tài khoản ngân hàng.",
            )
        }

        for (url in urls) {
            val host = extractHost(url)
            val lowerUrl = url.lowercase(Locale.ROOT)
            if (!host.endsWith(".gov.vn")) hasNonGovUrl = true
            if (!host.endsWith(".gov.vn") && !isDomainOrSubdomain(host, "evn.com.vn")) hasNonEvnUrl = true

            if (ipv4HostPattern.matches(host)) {
                hasSuspiciousUrl = true
                flag(
                    Category.URL_APK,
                    100,
                    "Đường dẫn dùng địa chỉ số IP trực tiếp ($host) thay vì tên miền chính thức của cơ quan hay ngân hàng.",
                )
            }

            if (lowerUrl.contains(".apk")) {
                hasSuspiciousUrl = true
                flag(
                    Category.URL_APK,
                    100,
                    "Đường dẫn chứa tệp cài đặt .apk ($host), dấu hiệu điển hình của phần mềm giả mạo đánh cắp tiền trong tài khoản.",
                )
            }

            val hostFolded = foldLeetHost(host)
            val hostCollapsed = hostFolded.replace("-", "")
            for ((brand, officialSet) in brandOfficialDomains) {
                val brandMatched = if (brand.length <= 3) {
                    val shortBoundary = Regex("""(^|[.-])$brand(bank|[.-]|$)""")
                    shortBoundary.containsMatchIn(host) ||
                        shortBoundary.containsMatchIn(hostFolded) ||
                        shortBoundary.containsMatchIn(hostCollapsed)
                } else {
                    host.contains(brand) || hostFolded.contains(brand) || hostCollapsed.contains(brand)
                }
                if (brandMatched && officialSet.none { official -> isDomainOrSubdomain(host, official) }) {
                    hasSuspiciousUrl = true
                    flag(
                        Category.URL_APK,
                        100,
                        "Tên miền $host giả mạo thương hiệu quen thuộc (${brand.uppercase(Locale.ROOT)}), không phải trang chính thức.",
                    )
                    break
                }
            }

            if (shortenerDomains.any { s -> isDomainOrSubdomain(host, s) }) {
                hasSuspiciousUrl = true
                flag(
                    Category.URL_APK,
                    65,
                    "Đường dẫn rút gọn ($host) che giấu trang đích thật sự ở phía sau, không nên bấm vào.",
                )
            }

            val tld = host.substringAfterLast('.', "")
            if (tld in highRiskTlds) {
                hasSuspiciousUrl = true
                flag(
                    Category.URL_APK,
                    65,
                    "Đường dẫn sử dụng đuôi tên miền lạ (.$tld) thường bị kẻ xấu dùng để tạo trang giả mạo.",
                )
            }
        }

        // --- 1. Giả danh Công an / Viện kiểm sát / Tòa án ---
        val hasAuthority = containsAny(
            searchSpace,
            "cong an", "bo cong an", "cuc canh sat", "canh sat dieu tra", "canh sat hinh su",
            "vien kiem sat", "toa an", "dieu tra vien", "kiem sat vien", "co quan dieu tra",
        )
        val hasLegalThreat = containsAny(
            searchSpace,
            "lenh bat", "bat tam giam", "tam giam", "khoi to", "trieu tap khan",
            "rua tien", "duong day ma tuy", "buon lau", "toi pham xuyen quoc gia",
            "phong toa tai san", "ho so mat", "lenh phong toa",
        )
        val hasAuthorityCoercion = containsAny(
            searchSpace,
            "tai khoan tam giu", "tai khoan an toan", "tai khoan xac minh", "tai khoan co quan",
            "chuyen tien xac minh", "chuyen tien de xac minh", "chung minh trong sach",
            "phuc vu dieu tra", "giu bi mat", "tuyet doi bi mat", "khong duoc noi voi ai",
            "khong tiet lo", "lam viec qua zalo", "ket ban zalo", "goi video zalo", "ghi am cuoc goi",
        )
        if ((hasAuthority && (hasLegalThreat || hasAuthorityCoercion)) || (hasLegalThreat && hasAuthorityCoercion)) {
            flag(
                Category.POLICE_COURT,
                100,
                "Có dấu hiệu giả danh Công an, Viện kiểm sát hoặc Tòa án để dọa bắt giữ, điều tra rửa tiền hoặc yêu cầu giữ bí mật, chuyển tiền xác minh.",
            )
        }

        // --- 2. Giả mạo VNeID / Dịch vụ công / Thuế / Điện lực EVN ---
        val hasGovOrVneid = containsAny(
            searchSpace,
            "vneid", "dinh danh dien tu", "dinh danh muc 2", "kich hoat muc 2",
            "cap nhat cccd", "dong bo cccd", "tich hop bhyt", "tich hop giay phep lai xe",
            "dich vu cong", "tong cuc thue", "cuc thue", "quyet toan thue", "hoan thue thu nhap",
            "nop thue dien tu", "bhxh", "bao hiem xa hoi", "vssid",
        )
        val hasEvn = containsAny(
            searchSpace,
            "dien luc", "evn", "tam ngung cung cap dien", "cat dien", "no tien dien", "thanh toan tien dien gap",
        )
        val hasGovScamHook = containsAny(
            searchSpace,
            "ket ban zalo can bo", "lien he can bo", "can bo huong dan", "tai ung dung tai",
            "truy cap link", "bam vao link", "cap quyen tro nang", "khoa tai khoan dinh danh",
            "cat dien sau", "nop phat",
        )
        if (hasGovOrVneid && (hasNonGovUrl || hasSuspiciousUrl || hasGovScamHook)) {
            val score = if (hasNonGovUrl || hasSuspiciousUrl || containsAny(searchSpace, "ket ban zalo", "cap quyen tro nang")) 100 else 70
            flag(
                Category.VNEID_GOV_EVN,
                score,
                "Tin nhắn mạo danh VNeID, Dịch vụ công, cơ quan Thuế hoặc Bảo hiểm kèm đường dẫn ngoài tên miền .gov.vn hoặc yêu cầu thao tác từ xa.",
            )
        }
        if (hasEvn && (hasNonEvnUrl || hasSuspiciousUrl || containsAny(searchSpace, "chuyen khoan", "ket ban zalo", "cat dien sau", "bam vao link"))) {
            val score = if (hasNonEvnUrl || hasSuspiciousUrl || containsAny(searchSpace, "cat dien sau", "ket ban zalo")) 100 else 70
            flag(
                Category.VNEID_GOV_EVN,
                score,
                "Tin nhắn dọa cắt điện hoặc thu tiền điện EVN qua đường dẫn lạ, tài khoản cá nhân hoặc Zalo cán bộ giả.",
            )
        }

        // --- 3. Khóa tài khoản ngân hàng / Sinh trắc học giả / Lừa lấy mã OTP, mật khẩu ---
        val isSafetyWarningAboutOtp = containsAny(
            searchSpace,
            "khong cung cap ma otp", "tuyet doi khong cung cap", "khong chia se ma otp",
            "khong gui ma otp", "khong tiet lo ma otp",
        )
        val asksForOtpOrSecret = !isSafetyWarningAboutOtp && containsAny(
            searchSpace,
            "cung cap ma otp", "gui ma otp", "doc ma otp", "nhap ma otp", "xac nhan ma otp",
            "cho xin ma otp", "nhan ma otp", "mat khau ngan hang", "mat khau dang nhap",
            "ma pin the", "so cvv", "ba so mat sau the", "chup hai mat the",
        )
        val hasBankAlert = containsAny(
            searchSpace,
            "khoa tai khoan", "tam khoa tai khoan", "tam khoa the", "dong bang tai khoan",
            "phat hien giao dich bat thuong", "dang nhap bat thuong", "cap nhat sinh trac hoc",
            "xac thuc sinh trac", "sinh trac hoc ngan hang", "het han sinh trac",
            "nang han muc tin dung", "hoan phi thuong nien", "huy phi bao hiem the",
        )
        if (asksForOtpOrSecret) {
            flag(
                Category.BANK_OTP,
                100,
                "Tin nhắn yêu cầu cung cấp hoặc nhập mã OTP, mật khẩu ngân hàng, mã PIN hoặc số thẻ. Nhân viên ngân hàng thật không bao giờ hỏi thông tin này.",
            )
        } else if (hasBankAlert && (hasAnyUrl || hasSuspiciousUrl || containsAny(searchSpace, "truy cap", "bam vao", "lien he zalo", "trong 24h", "ngay lap tuc"))) {
            val score = if (hasAnyUrl || hasSuspiciousUrl) 100 else 70
            flag(
                Category.BANK_OTP,
                score,
                "Tin nhắn báo khóa tài khoản, giao dịch lạ hoặc cập nhật sinh trắc học kèm yêu cầu bấm link hoặc thao tác gấp.",
            )
        } else if (hasBankAlert) {
            flag(
                Category.BANK_OTP,
                65,
                "Tin nhắn thông báo khóa thẻ hoặc cập nhật sinh trắc học. Bạn chỉ nên mở trực tiếp ứng dụng ngân hàng trên máy để tự kiểm tra.",
            )
        }

        // --- 4. Giả người thân mượn tiền gấp / cấp cứu chuyển vào tài khoản lạ ---
        val hasUrgentMoneyAsk = containsAny(
            searchSpace,
            "muon tien gap", "cho muon gap", "chuyen khoan gap", "chuyen gap giup",
            "chuyen tien gap", "chuyen ngay giup", "ban gap cho", "ket tien gap",
            "cho vay gap", "chuyen tam giup",
        )
        val hasEmergencyExcuse = containsAny(
            searchSpace,
            "dang cap cuu", "nhap vien gap", "bi tai nan", "nop vien phi", "tien phau thuat",
            "tai khoan nguoi khac", "tai khoan ban", "chuyen vao tai khoan la",
            "chuyen vao stk nay", "dien thoai hong", "hong mic", "khong goi duoc",
            "dung goi lai", "dang hop khong nghe may", "zalo bi loi",
        )
        if (hasUrgentMoneyAsk && hasEmergencyExcuse) {
            flag(
                Category.FAMILY_EMERGENCY,
                100,
                "Tin nhắn thúc giục chuyển tiền gấp vì cấp cứu, tai nạn, nhờ chuyển vào tài khoản lạ hoặc né tránh gọi điện trực tiếp. Đây là kịch bản cướp Zalo hoặc dùng video giả rất phổ biến.",
            )
        } else if (hasUrgentMoneyAsk || (hasEmergencyExcuse && containsAny(searchSpace, "chuyen khoan", "chuyen tien", "so tai khoan", "stk"))) {
            val score = if (hasEmergencyExcuse) 95 else 68
            flag(
                Category.FAMILY_EMERGENCY,
                score,
                "Tin nhắn hỏi mượn hoặc nhờ chuyển tiền gấp. Bạn cần gọi điện thoại di động trực tiếp cho người thân để xác nhận giọng nói thật.",
            )
        }

        // --- 5. Trúng thưởng / Cộng tác viên chốt đơn hoàn tiền / Việc nhẹ lương cao ---
        val hasPrizeScam = containsAny(
            searchSpace,
            "chuc mung ban da trung", "thong bao trung thuong", "trung giai thuong",
            "qua tang tri an", "nhan qua mien phi", "trung thuong xe", "trung thuong dien thoai",
        ) && (hasAnyUrl || containsAny(
            searchSpace,
            "phi van chuyen", "phi ho so", "dong thue nhan thuong", "nop phi truoc",
            "chuyen phi", "cung cap thong tin tai khoan", "lien he nhan thuong",
        ))
        val hasTaskJobScam = containsAny(
            searchSpace,
            "cong tac vien chot don", "ctv chot don", "tuyen cong tac vien online",
            "lam nhiem vu nhan tien", "nhiem vu tang tuong tac", "tha tim nhan tien",
            "xem video nhan tien", "danh gia 5 sao nhan hoa hong", "hoan tien goc va hoa hong",
            "viec nhe luong cao", "nap tien mo khoa", "sai cu phap can nap bu",
            "ket don hang", "dau tu cam ket lai", "cam ket bao toan von", "loi nhuan 30",
            "loi nhuan 20", "rut tien can dong thue",
        )
        if (hasPrizeScam || hasTaskJobScam) {
            flag(
                Category.PRIZE_TASK_SCAM,
                100,
                "Dấu hiệu lừa đảo trúng thưởng thu phí trước, tuyển cộng tác viên chốt đơn hoàn tiền hoặc đầu tư lợi nhuận cao bất thường.",
            )
        }

        // Escalate shortened / suspicious TLD links when paired with any financial or urgent cue
        if (hasSuspiciousUrl && riskScore in 60..89 && containsAny(
                searchSpace,
                "tai khoan", "ngan hang", "xac minh", "xac thuc", "cap nhat", "chuyen tien",
                "nhan thuong", "otp", "mat khau", "khan cap", "ngay lap tuc",
            )
        ) {
            riskScore = 100
        }

        if (riskScore >= 85) {
            val headline = primaryDangerHeadline(matchedCategories)
            val advice = primaryAdvice(matchedCategories, RiskLevel.DANGER)
            val reasonList = reasons.toList()
            val firstReason = reasonList.firstOrNull().orEmpty()
            return ScamVerdict(
                level = RiskLevel.DANGER,
                headline = headline,
                reasons = reasonList,
                advice = advice,
                spokenSummary = "Cảnh báo nguy cơ lừa đảo rất cao. $headline. $firstReason $advice",
            )
        }

        if (riskScore >= 55) {
            val headline = "Cần cẩn trọng: Tin nhắn có chi tiết đáng ngờ"
            val advice = primaryAdvice(matchedCategories, RiskLevel.CAUTION)
            val reasonList = reasons.toList()
            val firstReason = reasonList.firstOrNull().orEmpty()
            return ScamVerdict(
                level = RiskLevel.CAUTION,
                headline = headline,
                reasons = reasonList,
                advice = advice,
                spokenSummary = "Xin hãy cẩn trọng. $firstReason $advice",
            )
        }

        return ScamVerdict(
            level = RiskLevel.SAFE,
            headline = "Chưa phát hiện dấu hiệu lừa đảo quen thuộc",
            reasons = listOf(
                "Không thấy đường dẫn giả mạo, tệp .apk độc hại hay kịch bản dọa nạt, đòi mã OTP trong nội dung này.",
            ),
            advice = "Dù vậy, nếu người lạ bất ngờ hỏi mượn tiền hoặc xin mã xác nhận ngân hàng ở tin nhắn tiếp theo, bạn vẫn nên gọi điện kiểm tra lại.",
            spokenSummary = "Tin nhắn này hiện chưa thấy dấu hiệu lừa đảo. Nếu sau đó họ nhắc đến chuyện chuyển tiền hoặc mã OTP thì bạn hãy kiểm tra lại nhé.",
        )
    }

    /**
     * Strips Vietnamese accents (including đ/Đ) and optionally folds common leetspeak
     * substitutions (0->o, 1->i/l, 3->e, 4->a, 5->s, 7->t, 8->b, @->a, $->s).
     */
    fun normalizeForSearch(raw: String, foldLeetspeak: Boolean = false, oneAsL: Boolean = false): String {
        val decomposed = Normalizer.normalize(raw.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        val withoutMarks = combiningMarks.replace(decomposed, "")
            .replace('đ', 'd')
            .replace('Đ', 'd')
        val sb = StringBuilder(withoutMarks.length)
        for (ch in withoutMarks) {
            val mapped = if (foldLeetspeak) {
                when (ch) {
                    '0' -> 'o'
                    '1' -> if (oneAsL) 'l' else 'i'
                    '3' -> 'e'
                    '4', '@' -> 'a'
                    '5', '$' -> 's'
                    '7' -> 't'
                    '8' -> 'b'
                    else -> ch
                }
            } else {
                ch
            }
            if (mapped.isLetterOrDigit() || mapped == '.') {
                sb.append(mapped)
            } else {
                sb.append(' ')
            }
        }
        return multiSpace.replace(sb.toString(), " ").trim()
    }

    fun extractUrls(raw: String): List<String> {
        val results = linkedSetOf<String>()
        for (match in rawUrlPattern.findAll(raw)) {
            val cleaned = match.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '"', '\'')
            val host = extractHost(cleaned)
            if (host.isEmpty()) continue
            val hasScheme = cleaned.startsWith("http://", ignoreCase = true) ||
                cleaned.startsWith("https://", ignoreCase = true) ||
                cleaned.startsWith("www.", ignoreCase = true)
            if (ipv4HostPattern.matches(host)) {
                if (hasScheme || cleaned.contains('/')) results.add(cleaned)
                continue
            }
            val tld = host.substringAfterLast('.', "")
            if (hasScheme || tld in knownValidTlds || cleaned.lowercase(Locale.ROOT).contains(".apk")) {
                results.add(cleaned)
            }
        }
        return results.toList()
    }

    private fun extractHost(url: String): String {
        val withoutScheme = url.lowercase(Locale.ROOT)
            .removePrefix("https://")
            .removePrefix("http://")
        val authority = withoutScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        val hostPort = authority.substringAfterLast('@')
        val host = hostPort.substringBefore(':').trim('.')
        return host.removePrefix("www.")
    }

    private fun isDomainOrSubdomain(host: String, official: String): Boolean =
        host == official || host.endsWith(".$official")

    private fun foldLeetHost(host: String): String = buildString(host.length) {
        for (c in host) {
            append(
                when (c) {
                    '0' -> 'o'
                    '1' -> 'i'
                    '3' -> 'e'
                    '4' -> 'a'
                    '5' -> 's'
                    '7' -> 't'
                    '8' -> 'b'
                    else -> c
                },
            )
        }
    }

    private fun containsAny(haystack: String, vararg phrases: String): Boolean =
        phrases.any { phrase -> haystack.contains(phrase) }

    private enum class Category {
        POLICE_COURT,
        VNEID_GOV_EVN,
        BANK_OTP,
        FAMILY_EMERGENCY,
        PRIZE_TASK_SCAM,
        URL_APK,
    }

    private fun primaryDangerHeadline(categories: Set<Category>): String = when {
        Category.POLICE_COURT in categories -> "Nguy hiểm cao: Nghi giả danh Công an, Tòa án"
        Category.VNEID_GOV_EVN in categories -> "Nguy hiểm cao: Giả mạo VNeID, Thuế hoặc Điện lực"
        Category.BANK_OTP in categories -> "Nguy hiểm cao: Lừa đảo tài khoản ngân hàng và mã OTP"
        Category.FAMILY_EMERGENCY in categories -> "Nguy hiểm cao: Nghi giả người thân mượn tiền gấp"
        Category.PRIZE_TASK_SCAM in categories -> "Nguy hiểm cao: Lừa trúng thưởng hoặc việc nhẹ lương cao"
        else -> "Nguy hiểm cao: Phát hiện đường dẫn hoặc tệp cài đặt độc hại"
    }

    private fun primaryAdvice(categories: Set<Category>, level: RiskLevel): String = when {
        Category.POLICE_COURT in categories ->
            "Tuyệt đối không chuyển tiền, không tự khóa máy ở một mình và không làm việc qua Zalo. Cơ quan Công an chỉ mời làm việc trực tiếp bằng giấy mời tại trụ sở."
        Category.VNEID_GOV_EVN in categories ->
            "Tuyệt đối không bấm đường dẫn lạ và không cài đặt tệp .apk. Mọi thủ tục nhà nước chỉ thực hiện trên ứng dụng VNeID sẵn có hoặc trang đuôi .gov.vn."
        Category.BANK_OTP in categories ->
            "Tuyệt đối không nhập hay đọc mã OTP, mật khẩu cho bất kỳ ai. Hãy đóng tin nhắn này và gọi số tổng đài in trên mặt sau thẻ ngân hàng nếu cần kiểm tra."
        Category.FAMILY_EMERGENCY in categories ->
            "Hãy dừng chuyển tiền và bấm gọi trực tiếp vào số điện thoại di động quen thuộc của người thân để nghe rõ giọng nói thật trước khi quyết định."
        Category.PRIZE_TASK_SCAM in categories ->
            "Không đóng bất kỳ khoản phí nhận thưởng hay tiền nạp nhiệm vụ nào. Kẻ lừa đảo thường trả vài chục nghìn đầu tiên rồi giữ toàn bộ số tiền lớn bạn nạp sau đó."
        level == RiskLevel.DANGER ->
            "Tuyệt đối không bấm vào đường dẫn trong tin nhắn, không tải tệp lạ và không nhập mật khẩu hay mã OTP."
        else ->
            "Không bấm vội vào đường dẫn lạ. Hãy gọi điện hỏi lại người thân hoặc tổng đài chính thức trước khi làm theo yêu cầu trong tin nhắn."
    }
}
