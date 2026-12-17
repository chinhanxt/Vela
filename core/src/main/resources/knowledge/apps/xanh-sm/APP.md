---
name: xanh-sm
display: Xanh SM
description: Đặt xe điện Xanh SM: taxi, xe máy, giao hàng
packages: ["com.gsm.customer"]
aliases: ["Xanh SM", "GSM", "Taxi Xanh SM", "XanhSM"]
open: Xanh SM
---
## Là gì
Xanh SM là ứng dụng gọi xe điện (ô tô điện, xe máy điện) và giao hàng phổ biến tại Việt Nam (`com.gsm.customer`).

## Giao diện
- **Trang chủ**: hiển thị các biểu tượng dịch vụ chính gồm **Ô tô** (`Xanh SM Car` / `Xanh SM Luxury`), **Xe máy** (`Xanh SM Bike`), **Giao hàng** (`Xanh SM Express`), **Thuê xe** / **Đường dài**; phía dưới có ô tìm điểm đến **Bạn muốn đi đâu?**.
- **Thanh điều hướng dưới**: **Trang chủ**, **Hoạt động** (chuyến đang đi và lịch sử chuyến), **Thông báo** và **Tài khoản**.
- **Màn hình chọn lộ trình và giá cước**: hai ô **Điểm đón** (mặc định vị trí GPS hiện tại) và **Điểm đến**, danh sách hạng xe kèm giá cước (`₫` / `VNĐ`), mục **Ưu đãi** (mã giảm giá), **Phương thức thanh toán** (Tiền mặt, thẻ, ví điện tử) và nút **Đặt xe** ở đáy màn hình.

## Chức năng
- **Xem giá và đặt chuyến**: chạm dịch vụ **Ô tô** hoặc **Xe máy** (hoặc chạm thẳng ô **Bạn muốn đi đâu?**), nhập địa chỉ tiếng Việt có dấu rồi chọn đúng địa điểm từ danh sách gợi ý. Kiểm tra kỹ **Điểm đón** để tránh ghim lệch sang bên kia đường.
- **Chọn ưu đãi & thanh toán**: chạm mục **Ưu đãi** để áp mã khuyến mãi hợp lệ, kiểm tra **Phương thức thanh toán** và tổng cước hiển thị trước khi bấm **Đặt xe**.
- **Giao hàng (Xanh SM Express)**: nhập địa chỉ người gửi, người nhận, số điện thoại liên hệ và loại hàng hóa trước khi xác nhận đơn.
- **Theo dõi chuyến**: vào **Hoạt động** để xem biển số xe, vị trí tài xế hoặc lịch sử biên lai.

## Lưu ý
- Nút **Đặt xe** sẽ tạo chuyến thật và điều tài xế tới điểm đón: luôn đối chiếu điểm đón, điểm đến, hạng xe và giá tiền trước khi xác nhận.
- Nếu mở ứng dụng hiện banner khuyến mãi nổi, chạm nút **×** góc trên của banner để đóng trước khi thao tác.
