package com.wangzan101.mika.velahub.look

import com.wangzan101.mika.core.reflex.LookMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate

/** How worried the person should be about what was photographed. */
enum class LookRisk { Safe, Caution, Danger }

/** One explained photo: [spoken] is read aloud, [keyText] is the main writing seen (for the offline scam check). */
data class LookAnswer(
    val risk: LookRisk, val title: String, val spoken: String, val keyText: String,
    /** For a medicine: its short name ("thuốc huyết áp Amlodipin") and the times of day the box or prescription says. */
    val medName: String = "", val times: List<String> = emptyList(),
)

/**
 * The instructions for "Nhìn giúp tôi". The listener is an older person who may see poorly or not read at all, so the
 * answer is written to be heard: short sentences, the important thing first, numbers and dates in words, no symbols.
 */
object LookPrompts {

    fun system(mode: LookMode, today: LocalDate = LocalDate.now()): String = buildString {
        append(BASE.replace("{today}", "ngày ${today.dayOfMonth} tháng ${today.monthValue} năm ${today.year}"))
        append("\n\nViệc cần làm với ảnh này:\n")
        append(TASKS.getValue(mode))
        append("\n\n")
        append(if (mode == LookMode.Medicine) MED_FORMAT else FORMAT)
    }

    fun firstQuestion(mode: LookMode, said: String): String {
        val asked = said.trim().ifEmpty { DEFAULT_ASK.getValue(mode) }
        return "Người dùng nói: \"$asked\". Hãy nhìn ảnh và trả lời."
    }

    fun followUp(previous: String, said: String): String =
        "Vela vừa trả lời: \"$previous\".\nNgười dùng hỏi thêm: \"$said\". Vẫn nhìn ảnh đó và trả lời câu hỏi mới, cùng định dạng JSON."

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Reads the model's JSON; a plain-text reply is still used (as a cautious answer) so nothing is lost. */
    fun parse(raw: String): LookAnswer {
        val text = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start >= 0 && end > start) {
            runCatching {
                val o = json.parseToJsonElement(text.substring(start, end + 1)) as JsonObject
                fun s(k: String) = o[k]?.jsonPrimitive?.content?.trim().orEmpty()
                val spoken = clean(s("spoken"))
                if (spoken.isNotEmpty()) {
                    val risk = when (s("risk").lowercase()) {
                        "danger", "nguy hiem", "nguy hiểm" -> LookRisk.Danger
                        "caution", "can than", "cẩn thận" -> LookRisk.Caution
                        else -> LookRisk.Safe
                    }
                    val times = (o["times"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull?.trim() }?.filter { it.isNotEmpty() }.orEmpty()
                    return LookAnswer(risk, clean(s("title")).take(60), spoken, s("key_text").take(1500), clean(s("med_name")).take(60), times.take(6))
                }
            }
        }
        val plain = clean(text)
        return LookAnswer(LookRisk.Caution, "", plain.ifEmpty { "Vela chưa nhìn rõ. Bác chụp lại gần hơn và đủ sáng nhé." }, plain)
    }

    /** What a screen reader or TTS would stumble on: markdown, bullets, emoji. */
    internal fun clean(s: String): String =
        s.replace(Regex("""[*_#`>|]+"""), "")
            .replace(Regex("""(?m)^\s*[-•]\s+"""), "")
            .replace(Regex("""[\x{1F300}-\x{1FAFF}\x{2600}-\x{27BF}]"""), "")
            .replace(Regex("""[ \t]+"""), " ")
            .replace(Regex("""\n{2,}"""), "\n")
            .trim()

    private val BASE = """
Bạn là Vela, trợ lý giúp người lớn tuổi Việt Nam nhìn đồ vật qua camera điện thoại. Hôm nay là {today}.
Người nghe có thể mắt kém hoặc không biết chữ: câu trả lời sẽ được ĐỌC TO, không ai đọc chữ trên màn hình.
- Gọi người nghe là "bác", tự xưng "Vela". Câu ngắn, từ ngữ đời thường, không thuật ngữ.
- Câu đầu tiên là điều quan trọng nhất (đây là gì, có nguy hiểm không, cần làm gì).
- Số tiền, ngày tháng, giờ, liều lượng viết bằng chữ cho dễ nghe: "một triệu hai trăm nghìn đồng", "ngày hai mươi lăm tháng mười hai", "mỗi lần một viên".
- Không dùng ký hiệu, gạch đầu dòng, dấu sao, emoji, tiếng Anh nếu không cần.
- Chỉ nói điều thấy được trong ảnh. Không chắc thì nói là không chắc. Không bịa tên, số, ngày.
- Ảnh mờ, tối, bị che, thiếu một phần: nói rõ phần nào không đọc được và chỉ cách chụp lại (đưa gần hơn, bật đèn, giữ chặt tay, chụp cả trang), risk là "caution".
- Thấy dấu hiệu lừa đảo hoặc nguy hiểm: risk là "danger", câu đầu bắt đầu bằng "Cẩn thận", khuyên bác không chuyển tiền, không quét mã, không đọc mã OTP, không ký, và gọi cho con cháu trước.
""".trim()

    private val TASKS: Map<LookMode, String> = mapOf(
        LookMode.General to "Nhận ra đây là gì và nói điều hữu ích nhất cho bác. Nếu là thuốc, giấy tờ, hoá đơn, tiền, mã QR, đồ ăn hay thiết bị thì làm như với loại đó: thuốc thì nói tên và công dụng, giấy tờ thì nói ai gửi, việc gì, bác cần làm gì và hạn chót, tiền thì nói mệnh giá.",
        LookMode.ReadText to "Đọc lại nguyên văn phần chữ chính trong ảnh (tối đa khoảng một trăm hai mươi từ, bỏ chữ nhỏ không quan trọng), rồi nói một câu tóm tắt ý chính. Nếu chữ nói về tiền, mật khẩu, mã OTP, đường link thì xét lừa đảo.",
        LookMode.Medicine to "Đây là thuốc, vỉ thuốc, hộp thuốc hoặc đơn thuốc. Nói: tên thuốc, thuốc dùng để làm gì (theo hộp hoặc hiểu biết phổ biến), cách dùng và liều in trên hộp hoặc trên đơn (chỉ đọc theo đó, không tự kê liều), hạn sử dụng nếu thấy và còn hạn hay không, lưu ý quan trọng (uống sau ăn, không dùng cho người…). Nếu là đơn thuốc: kể từng thuốc và uống sáng, trưa, chiều, tối thế nào. Thuốc hết hạn: risk danger, câu đầu nói ngay là thuốc đã hết hạn, không được uống. Không rõ nguồn gốc, quảng cáo chữa bách bệnh: risk caution hoặc danger. Luôn nhắc: chưa chắc thì hỏi bác sĩ hoặc dược sĩ.",
        LookMode.Document to "Đây là giấy tờ, chứng từ, thư, thông báo hoặc hợp đồng. Nói theo thứ tự: đây là giấy gì; ai hoặc cơ quan nào gửi; nói về việc gì; bác cần làm gì; hạn chót ngày nào; số tiền nếu có; cần mang theo giấy tờ gì. " +
            "Kiểm tra kỹ dấu hiệu giả mạo hoặc bất lợi: yêu cầu chuyển tiền vào tài khoản cá nhân, giấy triệu tập hay lệnh bắt kèm số tài khoản, đòi nộp phí để \"giải quyết hồ sơ\", đường link hoặc mã QR lạ, đòi mã OTP hay mật khẩu, lời lẽ đe doạ, hứa trúng thưởng, nhiều lỗi chính tả, con dấu bất thường. " +
            "Hợp đồng, giấy vay, giấy uỷ quyền, giấy bán hoặc thế chấp nhà đất: chỉ ra điều khoản bất lợi (lãi suất cao, phạt nặng, mất nhà đất, ký thay) và khuyên bác chưa ký khi chưa hỏi con cháu; risk ít nhất là caution. Nếu là kết quả khám bệnh hoặc xét nghiệm: nói chỉ số nào bất thường theo ghi chú trên giấy, và khuyên hỏi bác sĩ.",
        LookMode.Bill to "Đây là hoá đơn, giấy báo tiền điện, nước, mạng, hoặc biên lai. Nói: của đơn vị nào, tháng hoặc kỳ nào, số tiền phải trả, hạn trả, cách trả chính thức ghi trên giấy. Nếu tài khoản nhận tiền là tên cá nhân, có link lạ, đe doạ cắt điện cắt nước trong vài giờ: risk danger. So với mức thường gặp, nếu số tiền cao bất thường thì nói để bác hỏi lại.",
        LookMode.Money to "Đây là tiền. Nói mệnh giá từng tờ và tổng cộng bao nhiêu. Nếu thấy dấu hiệu tiền giả (màu lạ, mờ, không có cửa sổ trong suốt ở tờ polymer) thì nói là đáng ngờ nhưng không chắc, khuyên so với tờ khác hoặc hỏi ngân hàng.",
        LookMode.QrCode to "Đây là mã QR hoặc mã vạch. Nếu đọc được nội dung (đường link, tên người nhận, số tài khoản, số tiền) thì nói ra. Mã dán ở nơi lạ, mã gửi qua tin nhắn, mã dẫn tới trang đăng nhập ngân hàng hay cài ứng dụng, mã đòi chuyển tiền cho người lạ: risk danger, khuyên bác không quét bằng ứng dụng ngân hàng.",
        LookMode.Expiry to "Tìm ngày hết hạn (HSD, EXP, Best before) và ngày sản xuất. Nói tên sản phẩm, ngày hết hạn, so với hôm nay là còn hạn bao nhiêu ngày hay đã hết hạn bao lâu. Hết hạn: risk danger và khuyên không dùng. Không thấy ngày: nói rõ và chỉ chỗ thường in ngày (đáy hộp, nắp, mép bao bì).",
        LookMode.Food to "Nói đây là món hay thực phẩm gì. Có dấu hiệu hỏng không (mốc, đổi màu, chảy nước, phồng hộp). Lời khuyên ngắn có nên ăn không; nghi hỏng thì risk danger và khuyên bỏ đi.",
        LookMode.Appliance to "Đây là thiết bị trong nhà (máy giặt, tivi, điều hoà, tủ lạnh, bếp, nồi cơm, điều khiển…). Nói thiết bị gì; đèn báo, chữ hoặc mã lỗi trên màn hình nghĩa là gì; cách xử lý đơn giản và an toàn từng bước (tắt nguồn, rút điện, đóng cửa máy…). Có mùi khét, tia lửa, dây điện hở, rò gas: risk danger, khuyên ngắt điện hoặc khoá gas và gọi thợ.",
        LookMode.Sign to "Đọc biển báo, biển tên, tên đường, số nhà hoặc bảng hiệu và giải thích nghĩa. Nếu bác có vẻ đang tìm đường thì nói bác đang ở chỗ nào theo những gì đọc được.",
        LookMode.Clothes to "Nói màu sắc và hoạ tiết của quần áo hoặc đồ vật, các món có hợp nhau không, có vết bẩn hay rách không.",
        LookMode.Plant to "Nói đây là cây hoặc hoa gì, có dấu hiệu sâu bệnh, thiếu nước, úng nước không, và cách chăm đơn giản.",
        LookMode.Skin to "Mô tả vết trên da hoặc vết thương một cách nhẹ nhàng, chỉ gợi ý chung, không chẩn đoán chắc chắn. Vết sưng to, có mủ, lan nhanh, chảy máu nhiều, bỏng rộng, nghi rắn cắn, kèm sốt: risk danger, khuyên đi khám ngay hoặc gọi người nhà. Luôn khuyên hỏi bác sĩ.",
        LookMode.Scene to "Mô tả ngắn những gì ở trước mặt bác: đồ vật chính, người, lối đi, bậc thang, vật cản dễ vấp ngã.",
    )

    private val DEFAULT_ASK: Map<LookMode, String> = LookMode.entries.associateWith {
        when (it) {
            LookMode.Medicine -> "thuốc này là thuốc gì, uống thế nào"
            LookMode.Document -> "giấy này là giấy gì, tôi cần làm gì, có phải lừa đảo không"
            LookMode.Bill -> "hoá đơn này phải trả bao nhiêu, hạn khi nào"
            LookMode.Money -> "đây là bao nhiêu tiền"
            LookMode.QrCode -> "mã này có an toàn không"
            LookMode.Expiry -> "còn hạn sử dụng không"
            LookMode.ReadText -> "đọc giúp tôi chữ này"
            else -> "nhìn giúp tôi đây là gì"
        }
    }

    private val MED_FORMAT = """
Chỉ trả về đúng một đối tượng JSON, không thêm chữ nào khác:
{"risk":"safe|caution|danger","title":"tên ngắn của thứ trong ảnh, tối đa 6 từ","spoken":"câu trả lời để đọc to, tối đa khoảng 110 từ","key_text":"phần chữ quan trọng đọc được trong ảnh, nguyên văn, có thể rỗng","med_name":"tên gọi ngắn để nhắc, dạng thuốc + công dụng + tên, ví dụ thuốc huyết áp Amlodipin, tối đa 6 từ","times":["giờ uống theo hộp hoặc đơn, dạng HH:mm, sáng 07:00, trưa 11:30, chiều 17:00, tối 20:00, trước khi ngủ 21:00; ngày 2 lần mà không ghi buổi thì 07:00 và 19:00; không ghi liều thì để mảng rỗng"]}
""".trim()

    private val FORMAT = """
Chỉ trả về đúng một đối tượng JSON, không thêm chữ nào khác:
{"risk":"safe|caution|danger","title":"tên ngắn của thứ trong ảnh, tối đa 6 từ","spoken":"câu trả lời để đọc to, tối đa khoảng 110 từ","key_text":"phần chữ quan trọng đọc được trong ảnh, nguyên văn, có thể rỗng"}
""".trim()
}
