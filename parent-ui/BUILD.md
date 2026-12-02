# Đóng gói & Bảng điều khiển quản trị tĩnh

## Hai gói Android

| Phiên bản | Tên gói (Package) | Tác vụ build |
|---|---|---|
| TV | `com.studyontv.tv` | `assembleTvRelease` |
| Điện thoại / Máy tính bảng | `com.studyontv.mobile` | `assembleMobileRelease` |

Cả hai đều yêu cầu Android 5.0+. Gói TV giữ nguyên tên gói và chữ ký để cài đè nâng cấp trực tiếp. Bản điện thoại và máy tính bảng có thể sao lưu/khôi phục toàn bộ dữ liệu sang máy khác qua mục «Cài đặt → Thiết bị → Sao lưu dữ liệu & chuyển máy».

```bash
cd app/native
./gradlew assembleTvRelease assembleMobileRelease
```

Tệp đầu ra nằm tại `app/build/outputs/apk/tv/release/` và `app/build/outputs/apk/mobile/release/`. Khóa ký chính thức đọc từ `local.properties` trên máy (không đưa khóa vào Git).

### Gói kèm giao diện màn hình chính TV (đã ngừng phát hành)

`assembleTvDesktop` xuất riêng gói TV có tính năng «Đặt Học Trước Xem Sau làm màn hình chính TV» (cùng tên gói và chữ ký với bản mặc định). **Hiện không phát hành theo bản chính thức**: một số kho ứng dụng / trình cài đặt TV từ chối gói khai báo quyền `HOME`. Tác vụ này vẫn giữ ở cục bộ nếu cần tự biên dịch.

Activity, alias và Manifest liên quan đều nằm trong `app/native/app/src/desktop/`, chỉ biên dịch khi chọn biến thể `desktop`.

```bash
cd app/native
./gradlew assembleTvDesktop
```

Bản TV không biên dịch Activity nhận dạng giọng nói và viết tay; trang học tập thông thường chỉ nạp thư viện công thức khi gặp công thức toán và giải phóng WebView khi xuống nền. Tệp giao diện quản trị của phụ huynh được TV phục vụ cho trình duyệt trên thiết bị phụ huynh.

## Bảng điều khiển quản trị

Xây dựng bằng React 19, shadcn/ui, Radix, React Hook Form, Zod và TanStack Query, tham khảo cấu trúc của [shadcn-admin](https://github.com/satnaing/shadcn-admin).

Mã nguồn React nằm ở `parent-ui/`; sản phẩm build xuất ra `admin/` (đã thêm vào `.gitignore`). Trước khi biên dịch APK cần build bảng điều khiển quản trị trước, Gradle sẽ tự động đồng bộ `admin/`, `app/web/`, `shared/` và bộ đề tích hợp vào thư mục `assets/` của Android.

Sau khi chỉnh sửa mã nguồn bảng điều khiển:

```bash
cd parent-ui
npm ci
npm test
npm run build
```

Công tắc «Cả ngày» là trường boolean độc lập; khi tắt phải chọn giờ bắt đầu và kết thúc hợp lệ và khác nhau (hỗ trợ qua nửa đêm). Cả frontend và backend đều kiểm tra quy tắc này.

## Tệp phát hành

Các tệp APK phát hành chính thức:

- `StudyOnTV-Android-TV-v<phiên_bản>.apk`
- `StudyOnTV-Mobile-v<phiên_bản>.apk`

## Kiểm tra

```bash
cd app/native
./gradlew lintTvDebug lintMobileDebug
```

Trang học tập và thư viện công thức giữ nguyên cú pháp ES5 để tương thích WebView TV cũ. Thông tin bản quyền bên thứ ba xem tại [THIRD_PARTY_NOTICES.md](../THIRD_PARTY_NOTICES.md).
