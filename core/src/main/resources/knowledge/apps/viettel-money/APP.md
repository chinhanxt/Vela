---
name: viettel-money
display: Viettel Money
description: Ví Viettel Money: chuyển tiền, QR, nạp cước, hóa đơn
packages: ["com.bplus.vtpay"]
aliases: ["Viettel Money", "ViettelPay", "Viettel Pay"]
open: Viettel Money
---
## Là gì
Viettel Money là hệ sinh thái tài chính số và ví điện tử của Viettel (`com.bplus.vtpay`, trước đây là ViettelPay), hỗ trợ chuyển tiền, quét mã VietQR, nạp điện thoại, mua gói data và thanh toán hóa đơn.

## Giao diện
- **Trang chủ**: đầu trang có ô tìm kiếm dịch vụ, thông tin tài khoản/số dư (có biểu tượng con mắt ẩn/hiện số dư) và cụm tác vụ nhanh **Chuyển tiền**, **Quét mã QR**, **Nạp/Rút tiền**, **Nạp ĐT / Mua Data**; bên dưới là nhóm dịch vụ **Điện**, **Nước**, **Internet/Truyền hình**, **Tài chính/Bảo hiểm**, **Vé tàu xe**.
- **Thanh điều hướng dưới**: **Trang chủ**, **Ưu đãi**, nút **Quét QR** ở giữa, **Lịch sử** (giao dịch thu/chi) và **Cá nhân**.
- **Luồng giao dịch**: màn hình nhập thông tin người nhận/mã khách hàng và số tiền (`₫` / `VNĐ`) → màn hình xác nhận chi tiết giao dịch & nguồn tiền (Tiền di động Mobile Money hoặc Tài khoản ViettelPay) → màn hình xác thực mã **PIN** / sinh trắc học / **OTP**.

## Chức năng
- **Chuyển tiền**: từ trang chủ chọn **Chuyển tiền** → chọn **Đến số điện thoại**, **Đến số tài khoản** (ngân hàng nội địa) hoặc **Đến số thẻ** → chọn ngân hàng, nhập số tài khoản, kiểm tra tên người thụ hưởng tự động hiển thị, nhập số tiền và nội dung chuyển khoản.
- **Nạp điện thoại / Mua Data**: chọn **Nạp ĐT** hoặc **Mua Data**, kiểm tra đúng số thuê bao nhận, chọn mệnh giá hoặc gói cước.
- **Thanh toán hóa đơn**: chọn **Điện**, **Nước** hoặc **Internet**, chọn nhà cung cấp và nhập mã khách hàng để tra cứu số tiền kỳ hiện tại.
- **Tra cứu giao dịch**: mở tab **Lịch sử** ở thanh dưới để xem trạng thái, mã giao dịch và biên lai.

## Lưu ý
- Mọi bước **Chuyển tiền**, **Nạp tiền**, **Thanh toán** và nhập mã **PIN** / **OTP** đều làm phát sinh giao dịch tiền thật: chỉ chuẩn bị thông tin và phải được người dùng xác nhận/tự nhập PIN ở bước cuối.
