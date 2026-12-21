---
name: android-settings
display: Cài đặt Android
packages: ["com.android.settings"]
aliases: ["Cài đặt", "Cài đặt Android", "Cài đặt hệ thống", "Android Settings", "Settings", "系统设置", "手机设置", "设置"]
sites: []
open: Cài đặt
description: Cài đặt hệ thống: mạng, màn hình, quyền, tài khoản
---
## Là gì
Cài đặt của hệ thống (`com.android.settings`). Wi-Fi, Bluetooth, định vị, độ sáng, âm lượng, đèn pin đã có lệnh nhanh của Vela; chỉ vào đây khi lệnh nhanh không làm được.

## Vào thẳng trang cần
Mở bằng action thay vì đi từng cấp: Wi-Fi `android.settings.WIFI_SETTINGS`, Bluetooth `android.settings.BLUETOOTH_SETTINGS`, định vị `android.settings.LOCATION_SOURCE_SETTINGS`, màn hình `android.settings.DISPLAY_SETTINGS`, âm thanh `android.settings.SOUND_SETTINGS`, thông tin ứng dụng `android.settings.APPLICATION_DETAILS_SETTINGS` (data `package:<gói>`), pin `android.intent.action.POWER_USAGE_SUMMARY`. Không chắc tên mục thì dùng ô tìm kiếm trên cùng của trang đầu.

## Giao diện (máy Samsung One UI)
- Mỗi trang có tiêu đề lớn ở trên; mục là danh sách dọc.
- Công tắc chính của trang (Wi-Fi, Bluetooth…) nằm trên cùng: khung `sesl_switchbar_container` (bấm được), chữ trạng thái `sesl_switchbar_text` (**Bật**/**Tắt**), công tắc `sesl_switchbar_switch`. Các công tắc nhỏ hơn bên dưới là tùy chọn phụ, không phải công tắc chính.
- Máy dùng tiếng Việt: "Kết nối", "Màn hình", "Âm thanh và rung", "Thông báo", "Ứng dụng", "Pin", "Bảo mật và quyền riêng tư", "Hỗ trợ" (trợ năng), "Quản lý chung".

## Lưu ý
- Bấm công tắc là đổi ngay. Chỉ muốn biết trạng thái thì đọc chữ Bật/Tắt hoặc thuộc tính checked, không bấm thử.
- Sau khi bật/tắt, đọc lại trạng thái thật rồi mới báo xong.
- Quyền, tài khoản, khôi phục cài đặt gốc, xóa dữ liệu ứng dụng thay đổi máy thật và khó quay lại: hỏi người dùng trước.
- Trên vài máy (Huawei), bấm thẳng vào mục ở trang đầu không vào được; dùng ô tìm kiếm rồi bấm kết quả.
