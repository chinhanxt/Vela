---
name: zalo
display: Zalo
description: Nhắn tin, gọi thoại và video, nhóm chat, nhật ký
packages: ["com.zing.zalo"]
aliases: ["Zalo", "zalo", "da lô", "za lô"]
open: Zalo
---
## Là gì
Ứng dụng nhắn tin, gọi thoại/video phổ biến nhất Việt Nam (`com.zing.zalo`). Vela có sẵn lệnh nhanh cho Zalo (đọc tin, nhắn, gọi, gửi đi); chỉ thao tác tay khi lệnh nhanh không làm được.

## Đường nhanh nhất (theo thứ tự)
1. **Người đó vừa nhắn**: mở thẳng từ thông báo của họ, hoặc trả lời ngay trong thông báo (nút Trả lời), không cần mở Zalo.
2. **Có số điện thoại**: mở `https://zalo.me/<số>` bằng gói `com.zing.zalo` là vào thẳng khung chat.
3. **Chỉ có tên**: tab Tin nhắn, tìm dòng có tên đó; không thấy thì ô Tìm kiếm.

## Mã nút (resource-id, đã đo trên máy thật)
- Màn hình chính: `maintab_root_layout`; tab Tin nhắn `maintab_message`; danh sách chat `recycler_view_msgList` (dòng đầu của mỗi mục là tên); nút tìm `action_bar_search_btn`.
- Tìm kiếm: ô nhập `searchEditTxt`, kết quả `contentList`.
- Khung chat: tên người `actionbar_txtTitle`, danh sách tin `chatlinelist`, ô nhập `chatinput_text`, nút gửi `new_chat_input_btn_chat_send` (chỉ hiện khi đã có chữ). Nút trên cùng có mô tả **Gọi điện thoại**, **Gọi video**, **Xem thêm thông tin khác**.
- Đang gọi: nút **End call** / **Kết thúc**, **Change speaker** (loa), **Mute record** (micro).

## Mẹo cho nhanh và mượt
- Gõ chữ bằng cách đặt thẳng nội dung vào `chatinput_text`, không gõ từng phím.
- Chờ đúng nút cần dùng xuất hiện rồi bấm ngay; không chờ cố định nhiều giây.
- Đang ở trong một khung chat thì kiểm tra `actionbar_txtTitle` trước: nếu đúng người thì không cần quay ra ngoài.
- Bấm Quay lại tối đa vài lần để về `maintab_root_layout`; nếu vẫn không thấy thì mở lại Zalo.
- Tin hệ thống (Lịch Zalo, My Documents, Media Box, Official Account) không phải người.

## Lưu ý
- Tab Tin nhắn có thể chia **Ưu tiên** và **Khác**; không thấy người cần tìm thì dùng ô Tìm kiếm.
- Gửi tin, gọi, thu hồi, xóa tin đều tác động ra bên ngoài: đọc lại người nhận và nội dung cho người dùng trước khi bấm gửi.
- Chuyển tiền, mã OTP, đường link lạ trong tin nhắn: không bấm, cảnh báo người dùng.
