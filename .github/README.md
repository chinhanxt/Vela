<div align="center">

<img src="../site/media/vela.svg" alt="Logo Vela" width="84">

# Vela

**Ba mẹ chỉ cần nói. Điện thoại tự làm.**

Trợ lý giọng nói tiếng Việt cho người lớn tuổi, chạy trên Android.

[![CI](https://github.com/chinhanxt/Vela/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/chinhanxt/Vela/actions/workflows/ci.yml)
[![Landing page](https://github.com/chinhanxt/Vela/actions/workflows/pages.yml/badge.svg)](https://chinhanxt.github.io/Vela/)
[![Phiên bản](https://img.shields.io/github/v/release/chinhanxt/Vela?include_prereleases&label=b%E1%BA%A3n&color=F4511E)](https://github.com/chinhanxt/Vela/releases)
[![Giấy phép](https://img.shields.io/badge/gi%E1%BA%A5y%20ph%C3%A9p-Apache%202.0-15171A)](../LICENSE)
![Android 10+](https://img.shields.io/badge/Android-10%2B-1f7a3a)

[Trang giới thiệu](https://chinhanxt.github.io/Vela/) · [Phim demo 2 phút](https://youtu.be/dFM2vxgTkBU) · [Tải về](https://github.com/chinhanxt/Vela/releases/latest) · [Báo lỗi](https://github.com/chinhanxt/Vela/issues/new/choose)

<a href="https://chinhanxt.github.io/Vela/"><img src="../docs/media/vela/phim.webp" width="100%" alt="Phim giới thiệu Vela: một câu hỏi của ba mẹ, vòng cam khoanh nút Hẹn giờ, màn hình nhắc thuốc và thẻ đỏ báo số lạ"></a>

</div>

## Vela làm gì

Vela nghe câu nói đời thường, tự mở ứng dụng, tìm nút, bấm, gõ, rồi trả lời bằng lời. Việc nào có rủi ro thì hỏi trước. Con cháu không phải cài gì, chỉ nhắn Zalo như mọi ngày.

<table>
<tr>
<td align="center" width="25%"><img src="../site/media/khoanh.webp" width="200" alt="Nút Hẹn giờ được khoanh cam"><br><b>“Chỉ mẹ cách hẹn giờ”</b><br><sub>Khoanh đúng nút, mẹ tự bấm</sub></td>
<td align="center" width="25%"><img src="../site/media/thuoc.webp" width="200" alt="Màn hình nhắc uống thuốc"><br><b>“Mẹ uống thuốc rồi”</b><br><sub>Hỏi bằng lời, chưa uống thì hỏi lại</sub></td>
<td align="center" width="25%"><img src="../site/media/cuoc-goi-that.webp" width="200" alt="Thẻ đỏ báo số lạ đang gọi"><br><b>Số lạ đang gọi</b><br><sub>Cuộc gọi thật trên Redmi, đã che số</sub></td>
<td align="center" width="25%"><img src="../site/media/luadao.webp" width="200" alt="Thẻ cảnh báo cuộc gọi giống lừa đảo"><br><b>Cuộc gọi giống lừa đảo</b><br><sub>Chế độ diễn thử</sub></td>
</tr>
</table>

## Chức năng

Tất cả đều có trong bản 0.1.58. Báo ngã và nhận ra lời lừa đảo trong cuộc gọi mới chạy diễn thử, chưa gặp tình huống thật.

**Điều khiển điện thoại**

- ✅ **Mở ứng dụng, tìm và bấm hộ.** Mở YouTube bật cải lương, mở máy ảnh, Cài đặt, Đồng hồ
- ✅ **Khoanh nút để tự bấm.** Vòng cam quanh đúng nút, bấm xong khoanh nút kế tiếp
- ✅ **Dừng lại, đổi ý giữa chừng.** “Dừng lại”, “à không, mở cài đặt” ngay khi Vela đang làm
- ✅ **Kéo thanh, chỉnh cỡ chữ và độ sáng.** Nói “chữ nhỏ quá” hoặc “kéo độ sáng sang trái”
- ✅ **Làm tiếp, quay lại chỗ lúc nãy.** Nhớ bước còn dở và ứng dụng vừa rời

**Gia đình**

- ✅ **Nhắn và đọc Zalo bằng lời.** Soạn, đọc lại, hỏi rồi mới gửi
- ✅ **Đếm ba giây trước khi gửi.** Nói “khoan” là tin không đi
- ✅ **Con nhờ từ xa.** Con nhắn Zalo “Vela ơi nhắc mẹ uống thuốc”
- ✅ **Tìm điện thoại.** Con nhắn “Vela ơi reo lên”, máy mẹ reo

**Sức khỏe**

- ✅ **Nhắc thuốc, hỏi lại.** Hỏi “uống chưa”, chưa uống thì hỏi lại rồi báo con
- ✅ **Đọc hộp thuốc, giấy tờ.** Chụp ảnh, Vela đọc và giải thích
- ✅ **Ghi huyết áp, nhắc giỗ âm lịch.** “Mẹ đo được 145 trên 92”, “nhắc giỗ ông nội”
- ✅ **Báo ngã, gọi khẩn cấp.** Hỏi “bác có sao không”, im lặng thì gọi con

**An toàn**

- ✅ **Báo số lạ trước khi bắt máy.** Thẻ đỏ hiện lúc chuông còn reo
- ✅ **Nhận ra lời lừa đảo trong cuộc gọi.** Mời cúp máy và gọi con. Mới chạy ở chế độ diễn thử
- ✅ **Báo trang web và tin nhắn giả.** Tự lên tiếng, bài báo viết về lừa đảo thì để yên

**Giải trí**

- ✅ **Đọc truyện.** Dừng lúc nào cũng được, “đọc tiếp” là nghe nối
- ✅ **Đọc báo, hỏi thời tiết, âm lịch, tính tiền.** “Ba ký cam bốn mươi lăm nghìn, đưa hai trăm nghìn”

## Số đo

| Đo gì | Kết quả |
|---|---|
| Câu nói được hiểu và làm đúng việc | **94/100** |
| Từ lúc nói xong tới tiếng trả lời đầu tiên | **2,9 giây** (câu ở giữa, trên máy tính), 2,4 tới 7 giây trên Redmi |
| Từ nghe sai khi nói gần như thì thầm | 100% còn **7%** sau khi Vela khuếch đại |
| Bài thử tự động | **11.104** bài, đều qua, gồm cả phần kế thừa từ Mika |

<sub>Đo ngày 29/12/2026 bằng giọng tổng hợp, qua API bên thứ ba xiaozhi. Phần nghe nhỏ đo ngày 28/12/2026 với giọng người thật từ bộ FLEURS. Chưa đo với người cao tuổi.</sub>

## Cách hoạt động

```mermaid
flowchart LR
  A["Câu nói"] --> B["Tai trên máy<br/>Smart Turn, khuếch đại"]
  B --> C["AI bên thứ ba<br/>Qwen qua xiaozhi"]
  C --> D{"Có rủi ro?"}
  D -- "Không" --> E["Tay trên máy<br/>dịch vụ trợ năng"]
  D -- "Gửi, xóa, đặt mua" --> F["Hỏi lại,<br/>đếm ba giây"] --> E
  D -- "Trả tiền" --> G["Từ chối"]
  E --> H["Đọc lại màn hình"] --> I["Trả lời bằng lời"]
```

| Phần | Công nghệ |
|---|---|
| Ứng dụng | Kotlin, Jetpack Compose, Android 10 trở lên |
| Nghe trên máy | sherpa-onnx, Smart Turn v3, zipformer tiếng Việt |
| Hiểu câu và giọng đọc | xiaozhi (Qwen), Gemini API làm dự phòng |
| Bấm hộ | Dịch vụ trợ năng, soát lại nút ngay trước khi bấm |
| Chống lừa đảo, báo ngã, nhắc thuốc | Luật chạy trên máy, không cần mạng |

## Bảo mật và riêng tư

- Vela không bấm trả tiền và không gõ mật khẩu thay người dùng.
- Tin chỉ gửi khi nghe đồng ý, rồi vẫn đếm ba giây.
- Lịch thuốc, huyết áp, sổ lỗi nằm trên điện thoại. Sổ lỗi không chứa tên người hay lời nhắn.
- Lúc trò chuyện, tiếng nói có đi qua máy chủ xiaozhi, chỉ khi có giọng người. Nhóm sẽ chuyển sang máy chủ riêng khi triển khai.

Chi tiết và cách báo lỗ hổng: [SECURITY.md](SECURITY.md).

## Cài đặt

1. Tải APK ở [Releases](https://github.com/chinhanxt/Vela/releases/latest), mở trên điện thoại để cài.
2. Cấp quyền micro, danh bạ và Trợ năng theo hướng dẫn trên màn hình.
3. Lần đầu mở, màn hình hiện một mã sáu số. [Mở issue xin ghép máy](https://github.com/chinhanxt/Vela/issues/new/choose) để nhóm ghép.
4. Thêm ít nhất một người thân. Xong, ba mẹ chỉ việc nói.

## Tự dựng

Cần JDK 17 và Android SDK.

```bash
git clone https://github.com/chinhanxt/Vela.git && cd Vela
./gradlew :app:assembleDebug   # bản thử
tools/check.sh core app        # bài thử tự động
```

`core/` là phần luật thuần Kotlin, `app/` là ứng dụng Android, `site/` là trang giới thiệu. Phần Vela nằm trong các gói `velahub` và `reflex`.

## Nguồn gốc và lời cảm ơn

Vela dựng trên [Mika](https://github.com/wangzan101/Mika) (Apache 2.0), khung điều khiển điện thoại; tài liệu gốc của Mika giữ ở [README.md](../README.md). Cách bay con trỏ và soát nút học từ [freedive](https://github.com/LarryWg/freedive) (MIT). Nhạc phim giới thiệu: “Inspired”, Kevin MacLeod, CC BY 4.0.

Sản phẩm dự thi HUTECH IT Got Talent 2026, đội 797. Giấy phép [Apache 2.0](../LICENSE).
