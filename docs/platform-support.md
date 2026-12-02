# Hỗ trợ nền tảng & Phạm vi cài đặt

| Nền tảng | Nội dung hỗ trợ | Giới hạn & Trạng thái kiểm thử |
|---|---|---|
| **Android 5.0+ (TV, Điện thoại, Máy tính bảng)** | Đầy đủ ngân hàng câu hỏi, quy tắc học tập, máy chủ LAN và quản lý thời gian sử dụng | Hỗ trợ build TV, Mobile, Parent và Offline Local-Only; firmware từng hãng TV cần kiểm tra thực tế trên máy |
| **Màn hình lớn Android (MAXHUB…)** | Dùng bản Android tương ứng (TV APK nếu dùng remote, Mobile APK nếu cảm ứng) | Cần Android 5.0+ và cho phép cài APK ngoài |
| **Máy tính Windows / OPS** | Trang luyện tập trên trình duyệt | Windows không chạy trực tiếp APK Android và không có khóa hệ thống Windows |
| **Android 4.0–4.4 (API 14–20)** | Gói `legacy` riêng: luyện tập offline + PoC giới hạn thời gian | Hỗ trợ ngân hàng đề cục bộ, `single`/`multiple`/`boolean`/`text`, lịch sử luyện tập. Chi tiết tại [legacy-control.md](./legacy-control.md) |
| **iPad / iPhone Safari** | Trang luyện tập cục bộ trên trình duyệt; mở bảng quản trị để quản lý thiết bị Android | Không khóa được các app iOS khác do không tích hợp Screen Time / Family Controls của Apple |

## Bản luyện tập cho Android 4 (`legacy`)

Gói độc lập `com.studyontv.legacy`, dữ liệu tách riêng với bản hiện đại (`minSdk 14`, `targetSdk 34`):

```sh
gradle -p app/native :legacy:assembleDebug
```

Tệp xuất ra: `app/native/legacy/build/outputs/apk/debug/legacy-debug.apk`. Tài nguyên luyện tập đóng gói sẵn trong APK để chạy offline; có thể dán trực tiếp JSON đề thi khi WebView cũ không mở được trình chọn tệp.

## Luyện tập trên iPad & Trình duyệt

Trong cùng mạng Wi-Fi LAN với thiết bị Android đang chạy ứng dụng, mở địa chỉ:

```text
http://<IP-thiết-bị-Android>:8099/practice
```

Trang này không cần mật khẩu quản trị và không ghi vào máy chủ; phụ huynh có thể xuất JSON từ bảng quản trị rồi nhập hoặc dán vào trình duyệt trên iPad để trẻ làm bài độc lập (hỗ trợ thêm vào Màn hình chính của iPad).
