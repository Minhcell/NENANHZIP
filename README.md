# Nén Ảnh ZIP (Android + iPhone)

Chọn nhiều ảnh → nén thành 1 file .zip → Lưu vào Tệp / gửi Zalo, Mail. Chạy offline, không gửi ảnh đi đâu.

- **Giữ ảnh gốc**: đóng gói nguyên bản, không giảm chất lượng.
- **Nén giảm dung lượng**: thu nhỏ cạnh dài (2048 px…) + chất lượng JPG tùy chỉnh.
- Đổi tên ảnh theo thứ tự (Anh_001…), tự xử lý trùng tên, giữ tên tiếng Việt.

## Build
Đẩy code lên nhánh `main` → GitHub Actions tự build:
1. Bản web lên GitHub Pages (nhánh `gh-pages`).
2. `NenAnhZIP.apk` (có khóa mã kích hoạt, ký cố định), `NenAnhZIP.ipa` (chưa ký) + `NenAnhZIP_web.zip` trong mục **Releases**.

Mã kích hoạt APK: luôn bật, dùng chung khóa với Đo Sóng CGI / Gọi Mã Hóa — mã mở khóa tạo bằng TaoMaKhoa như các app khác.

Lần đầu: Settings → Pages → Source: *Deploy from a branch* → `gh-pages` / `(root)` → Save.
