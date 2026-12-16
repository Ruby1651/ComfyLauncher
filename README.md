# COMFY Launcher — V1

Launcher Android lấy cảm hứng từ Microsoft Launcher.

## Có gì trong V1
- **Màn hình chính**: đồng hồ lớn + ngày, thanh tìm kiếm, lưới ứng dụng do bạn chọn, thanh **dock** 5 ô.
- **Ngăn ứng dụng** (vuốt lên): xếp A–Z, tìm kiếm không cần gõ dấu ("tin nhan" → "Tin nhắn"), bấm Enter mở ngay kết quả đầu.
- **Nhấn giữ ứng dụng**: lối tắt của app (ví dụ "Soạn tin mới"), thêm/gỡ khỏi màn hình chính và dock, dời trái/phải, ẩn app, thông tin app, gỡ cài đặt.
- **Trang Tin tức** (vuốt sang phải): lời chào, thời tiết + chỉ số bụi mịn PM2.5/AQI theo vị trí, ứng dụng hay dùng, việc cần làm, ghi chú nhanh.
- **Cử chỉ**: vuốt lên mở ngăn ứng dụng, vuốt xuống mở thông báo, chạm 2 lần để khóa màn hình, nhấn giữ chỗ trống để mở menu nhanh.
- **Hình nền Bing hôm nay**, chọn hình nền riêng, làm tối hình nền.
- **Cài đặt**: số cột 4/5/6, cỡ biểu tượng, hiện/ẩn tên, giao diện tối/sáng, bật/tắt trang Tin tức, quản lý app ẩn.
- Hỗ trợ hồ sơ Công việc (Work profile).

## Cách build APK (không cần máy tính mạnh)
1. Tạo repo mới trên GitHub, ví dụ `ComfyLauncher`.
2. Tải toàn bộ nội dung thư mục này lên repo (giữ nguyên thư mục `.github`).
3. Vào tab **Actions** → đợi "Build COMFY Launcher APK" chạy xong (dấu ✅).
4. Bấm vào lần chạy đó → mục **Artifacts** → tải `COMFY-Launcher-V1` → giải nén ra file APK → cài lên điện thoại.

## Sau khi cài
1. Mở app **COMFY Launcher** (biểu tượng chú lừa) → bấm "Đặt COMFY làm launcher mặc định" → chọn COMFY Launcher.
2. Muốn dùng "chạm 2 lần để khóa": bật COMFY Launcher trong Cài đặt → Hỗ trợ tiếp cận.
3. Lối tắt khi nhấn giữ chỉ hiện khi COMFY đã là launcher mặc định.

## Lưu ý
`app/comfy-key.jks` là khóa ký app. Giữ nguyên file này để các bản V2, V3… cài đè được mà không mất bố cục màn hình chính.
