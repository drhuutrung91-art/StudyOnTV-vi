# Tương thích thiết bị

Các hãng TV và thiết bị Android có chính sách khác nhau về tiến trình nền, cửa sổ nổi (Overlay) và Dịch vụ Trợ năng (Accessibility). Bảng dưới đây tổng hợp kinh nghiệm thực tế từ cộng đồng sử dụng StudyOnTV trên nhiều dòng máy (tham khảo từ các ghi nhận tương thích phần cứng trước khi Việt hóa).

> Trạng thái phụ thuộc vào phiên bản firmware và thiết lập quyền trên từng máy thực tế.

## Ký hiệu trạng thái

| Ký hiệu | Ý nghĩa |
|---|---|
| ✅ Hoạt động tốt | Tính năng chính hoạt động ổn định hoặc đã có bản sửa lỗi |
| ⚠️ Hoạt động một phần | Dùng được nhưng cần thiết lập thêm quyền/tùy chọn hoặc bị giới hạn theo firmware |
| ❌ Không tương thích | Không cài được hoặc firmware chặn hoàn toàn tiến trình giám sát |
| 🧪 Cần kiểm chứng thêm | Mới có ghi nhận ban đầu, chưa đủ kết quả kiểm tra thực tế |

## Tổng hợp theo hãng thiết bị

| Hãng | Dòng máy | Hệ thống | Trạng thái | Ghi chú |
|---|---|---|---|---|
| Hisense / Vidda | 65V3H-X / VIDAA | VIDAA / JUUI | ⚠️ Hoạt động một phần | Cửa sổ nổi có thể bị lớp video đè; nên bật **Buộc dùng màn hình học toàn màn hình**. Nếu launcher và app xem phim dùng chung package, app sẽ dùng trạng thái phát audio/video dự phòng để tính giờ. |
| Skyworth / Coocaa | 55S7E / A5D Pro / 7S77A20 | Coocaa OS / Android 8–13 | ⚠️ Hoạt động một phần | Firmware dễ thu hồi tiến trình nền hoặc cửa sổ nổi; khuyến nghị bật màn hình học toàn màn hình dự phòng. |
| Xiaomi / Redmi TV | Các dòng MIUI TV / HyperOS | Android 9–14 / HyperOS | ⚠️ Hoạt động một phần | Một số firmware không có mục Tự khởi động hoặc tự đóng tiến trình sau vài giây về màn hình chính; cấp `adb shell appops set com.studyontv.tv SYSTEM_ALERT_WINDOW allow` giúp giữ dịch vụ ổn định hơn. Đã khắc phục lỗi mất đáp án khi nhập liệu trên WebView cũ và lỗi sập khi về Home trên Android 14. |
| TCL | Các dòng Android TV / mt5879 | Android TV | ⚠️ Hoạt động một phần | Đã khắc phục lỗi trả về rỗng sau khi nhập đáp án; một số dòng cần bật TTS hoặc kiểm tra âm lượng hệ thống. |
| Philips / Sony | Android TV 2020+ | Android TV | ⚠️ Hoạt động một phần | Một số máy sau khi mất điện hoàn toàn không tự khởi chạy app; cần mở lại app một lần sau khi bật nguồn. |
| OPPO TV | Một số dòng nội địa | — | ❌ Không tương thích | Firmware chặn cài đặt gói APK bên ngoài. |
| Dangbei / JMGO | Android TV / Máy chiếu | Android 11 | ⚠️ Hoạt động một phần | Firmware quản lý tiến trình nền chặt; cần đưa ứng dụng vào danh sách bỏ qua tối ưu pin / tự khởi động. |

## Phạm vi hỗ trợ

- **Android 5.0 trở lên (API 21+)**: Điện thoại, máy tính bảng và Android TV. Android 4.0–4.4 dùng bản `legacy` riêng (xem [Hỗ trợ nền tảng](./platform-support.md)).
- **Không hỗ trợ gốc**: HarmonyOS NEXT, Tizen, webOS, iOS / iPadOS (iPad/iPhone có thể dùng trang luyện tập trên trình duyệt qua LAN).
- **Mạng kết nối**: Thiết bị của trẻ và điện thoại phụ huynh cần cùng mạng Wi-Fi LAN (hoặc tự thiết lập đường hầm như Tailscale).

## Báo cáo tương thích thiết bị mới

Nếu bạn kiểm thử trên dòng TV/điện thoại mới, hãy mở Issue tại [`drhuutrung91-art/StudyOnTV-vi/issues`](https://github.com/drhuutrung91-art/StudyOnTV-vi/issues) và cung cấp:

1. Hãng và mã máy chính xác (trong *Cài đặt → Giới thiệu*).
2. Phiên bản Android / giao diện hãng.
3. File APK đã cài (`HocTruocXemSau-AndroidTV-vi.apk`, bản Offline, v.v.) và cách cài (ADB / USB / App Phụ huynh).
4. Các quyền đã bật (Overlay, Usage Access, Accessibility, Tự khởi động, Tối ưu pin).
5. Hiện tượng thực tế (có bật màn hình học đúng giờ không, có trừ thời gian không, sau khi tắt/bật máy có tự khôi phục không).
