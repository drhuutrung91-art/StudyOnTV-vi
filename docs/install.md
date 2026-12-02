# Hướng dẫn cài đặt

## Tải bộ cài APK tiếng Việt

Bạn có thể tải các file APK từ [GitHub Releases](https://github.com/drhuutrung91-art/StudyOnTV-vi/releases/latest) hoặc tải bản build tự động mới nhất trong mục **Artifacts** (`StudyOnTV-Vietnamese-APKs`) của workflow [Build Vietnamese APK](https://github.com/drhuutrung91-art/StudyOnTV-vi/actions/workflows/build-apk.yml):

| File APK | Dành cho | Ghi chú |
|---|---|---|
| `HocTruocXemSau-AndroidTV-vi.apk` | Android TV / TV Box / Máy chiếu | Bản TV tiêu chuẩn (hỗ trợ điều khiển từ xa) |
| `HocTruocXemSau-Mobile-vi.apk` | Điện thoại & Máy tính bảng Android | Bản Mobile/Tablet tiêu chuẩn (cảm ứng, viết tay) |
| `HocTruocXemSau-PhuHuynh-vi.apk` | Điện thoại Android của phụ huynh | Ứng dụng Phụ huynh: tự tìm thiết bị trong LAN và cài TV qua ADB không dây |
| `HocTruocXemSau-AndroidTV-Offline-vi.apk` | Android TV / TV Box | Bản **Offline Local-Only** (`-PlocalOnly=true`), không kết nối Internet |
| `HocTruocXemSau-Mobile-Offline-vi.apk` | Điện thoại & Máy tính bảng | Bản **Offline Local-Only** (`-PlocalOnly=true`), không kết nối Internet |

---

## Cài đặt lên điện thoại hoặc máy tính bảng

1. Tải `HocTruocXemSau-Mobile-vi.apk` (hoặc `HocTruocXemSau-Mobile-Offline-vi.apk` nếu muốn hoàn toàn ngoại tuyến).
2. Mở file APK để cài đặt (cấp quyền cài ứng dụng từ nguồn này khi hệ thống hỏi). Điện thoại mặc định hiển thị dọc; máy tính bảng hỗ trợ cả ngang và dọc.
3. Lần đầu mở ứng dụng, đặt mật khẩu quản lý (6–64 ký tự). Các quyền hệ thống có thể bật ngay hoặc cấu hình sau.
4. Trên điện thoại phụ huynh, có thể cài thêm `HocTruocXemSau-PhuHuynh-vi.apk` hoặc mở trình duyệt cùng mạng Wi-Fi để quét QR / nhập địa chỉ `http://<IP-thiết-bị>:8099/admin/`.
5. Trên thiết bị của trẻ, chạm vào tiêu đề ứng dụng **5 lần** (hoặc nhấn phím điều hướng **Lên 5 lần** trên remote khi tiêu điểm ở trên cùng) rồi nhập mật khẩu để mở lại màn hình kết nối.

---

## Cài đặt lên Android TV

### Bước 1: Bật gỡ lỗi ADB trên TV

1. **Bật Tùy chọn nhà phát triển**: Vào *Cài đặt → Thiết bị / Giới thiệu →* bấm **7 lần** vào *Số bản dựng (Build number)* → quay lại sẽ thấy *Tùy chọn nhà phát triển*.
2. **Bật gỡ lỗi**: Mở *Tùy chọn nhà phát triển* → bật **Gỡ lỗi USB (USB Debugging)**; nếu cài qua Wi-Fi, bật thêm **Gỡ lỗi mạng / ADB qua mạng (Network debugging)**.
3. **Xem địa chỉ IP của TV**: *Cài đặt → Mạng* (ví dụ `192.168.1.100`).

| Cách kết nối | Cần bật trên TV | Lệnh trên máy tính |
|---|---|---|
| **Không dây (khuyên dùng)** | USB Debugging + Network Debugging | `adb connect 192.168.1.100:5555` |
| **Có dây** | USB Debugging | Nối cáp USB A-A vào máy tính → `adb devices` |
| **Mã ghép nối (Android 11+)** | Gỡ lỗi không dây → Ghép nối bằng mã | `adb pair 192.168.1.100:<cổng>` → nhập mã 6 số → `adb connect 192.168.1.100:<cổng>` |

Lần đầu kết nối, TV sẽ hiện hộp thoại *"Cho phép gỡ lỗi USB / mạng?"* — hãy chọn **Cho phép (Luôn cho phép từ máy tính này)**.

### Bước 2: Cài APK lên TV

#### Cách A: Dùng ứng dụng Phụ huynh (`HocTruocXemSau-PhuHuynh-vi.apk`) — không cần máy tính

1. Cài `HocTruocXemSau-PhuHuynh-vi.apk` trên điện thoại Android cùng Wi-Fi với TV.
2. Tải sẵn `HocTruocXemSau-AndroidTV-vi.apk` (hoặc bản Offline) vào điện thoại.
3. Mở app Phụ huynh → chọn **Cài đặt TV qua ADB không dây**, nhập IP của TV và chọn **Gói cài đặt cục bộ** trỏ tới file `.apk` đã tải.
4. App Phụ huynh tự đẩy file, cài đặt và hỗ trợ bật các quyền cần thiết cho TV.

#### Cách B: Cài thủ công bằng `adb` trên máy tính

```bash
adb connect 192.168.1.100:5555     # Thay bằng IP của TV
adb devices                        # Đảm bảo trạng thái là device
adb install -r HocTruocXemSau-AndroidTV-vi.apk
adb shell monkey -p com.studyontv.tv -c android.intent.category.LAUNCHER 1
```

Sau khi cài xong, nên tắt lại Gỡ lỗi ADB trên TV để tăng bảo mật.

#### Cách C: Cài qua USB (không cần ADB)

1. Chép file `.apk` vào thư mục gốc của USB (định dạng FAT32 hoặc NTFS tùy TV hỗ trợ).
2. Cắm USB vào TV → mở Trình quản lý tệp → chọn file APK để cài đặt.
3. Nếu hệ thống yêu cầu cấp quyền *Cài đặt ứng dụng không xác định*, vào Cài đặt cấp quyền rồi bấm cài lại.

> Lưu ý: Một số dòng TV bị khóa cài đặt từ USB của nhà sản xuất có thể cần cài qua ADB (Cách A hoặc Cách B).

---

## Địa chỉ bảng quản trị phụ huynh

Sau khi mở ứng dụng trên TV/thiết bị, màn hình sẽ hiện mã QR và địa chỉ dạng `http://192.168.1.30:8099/`. Điện thoại hoặc máy tính cùng mạng Wi-Fi mở trình duyệt vào `http://192.168.1.30:8099/` (hoặc `/admin/`) để đăng nhập bảng quản trị.

**Cố định địa chỉ IP để không bị đổi sau khi khởi động lại TV**:

| Cách làm | Áp dụng | Ghi chú |
|---|---|---|
| Gán IP tĩnh theo địa chỉ MAC (DHCP Reservation) trên router Wi-Fi | Mọi dòng TV (khuyên dùng) | Router luôn cấp cùng một IP mỗi lần TV bật |
| Đặt IP tĩnh thủ công trong *Cài đặt → Mạng → Nâng cao* trên TV | Đa số TV Android | Nhớ nhập đúng Gateway và DNS |

Nếu muốn truy cập từ ngoài mạng gia đình (ví dụ khi đi làm), xem hướng dẫn qua Tailscale / Lucky / frp tại [Quản lý TV từ xa](./remote-access.md).

---

## Cấp quyền theo nhu cầu

Ứng dụng vẫn mở được màn hình học và bảng quản trị khi chưa cấp quyền nâng cao. Bật thêm các quyền dưới đây để giám sát thời gian sử dụng và khóa ứng dụng giải trí:

| Quyền | Đường dẫn thường gặp | Tác dụng |
|---|---|---|
| **Hiển thị trên ứng dụng khác (Overlay)** | *Cài đặt → Ứng dụng → Quyền đặc biệt* | Hiển thị màn hình học khi hết giờ ngay cả khi không bật Trợ năng |
| **Truy cập dữ liệu sử dụng (Usage Access)** | *Cài đặt → Ứng dụng → Quyền đặc biệt → Truy cập sử dụng* | Nhận diện chính xác app đang mở và trừ thời gian thực tế (không trừ thời gian ở màn hình chính / Cài đặt) |
| **Dịch vụ Trợ năng (Accessibility)** | *Cài đặt → Trợ năng → Dịch vụ đã tải xuống → Học Trước Xem Sau* | Phát hiện chuyển ứng dụng nhanh và hỗ trợ chặn Cài đặt trong giờ kiểm soát (tùy chọn) |
| **Tự khởi động & Chạy nền** | *Cài đặt → Ứng dụng → Tự khởi động / Tiết kiệm pin* | Giảm nguy cơ bị firmware TV đóng tiến trình nền |
| **Chống gỡ cài đặt (Device Admin, tùy chọn)** | Trong trang quyền của ứng dụng | Yêu cầu tắt quyền quản trị trước khi gỡ cài đặt |

Nếu TV ẩn mục *Hiển thị trên ứng dụng khác* trong Cài đặt, có thể cấp bằng ADB:

```bash
adb shell appops set com.studyontv.tv SYSTEM_ALERT_WINDOW allow
```

(Nếu dùng bản debug, thay `com.studyontv.tv` bằng `com.studyontv.tv.debug`.)

---

## Cập nhật ứng dụng

- **Bản tiêu chuẩn**: Kiểm tra bản mới qua `update.json` / [GitHub Releases](https://github.com/drhuutrung91-art/StudyOnTV-vi/releases/latest) hoặc tải APK mới từ GitHub Actions và cài đè trực tiếp (hoặc đẩy bằng app `HocTruocXemSau-PhuHuynh-vi.apk`). **Không gỡ bản cũ trước khi cài đè** để giữ nguyên toàn bộ ngân hàng câu hỏi, quy tắc và nhật ký.
- **Bản Offline Local-Only (`-PlocalOnly=true`)**: Tắt hoàn toàn kiểm tra cập nhật trực tuyến; khi cần nâng cấp hãy tải file APK mới rồi cài đè thủ công qua USB hoặc ADB.

---

## Khắc phục sự cố thường gặp

| Hiện tượng | Nguyên nhân | Cách xử lý |
|---|---|---|
| *Không cài được ứng dụng* / lỗi phân tích gói | Android thấp hơn 5.0 hoặc khác chữ ký | Kiểm tra Android 5.0+; nếu chuyển từ bản khác chữ ký cần sao lưu JSON đề thi trước khi cài lại |
| `adb connect` bị từ chối / quá thời gian | Chưa bật gỡ lỗi mạng hoặc sai cổng | Kiểm tra lại Bước 1 hoặc thử ghép nối trên cổng hiển thị ở Android 11+ |
| TV tự tắt ứng dụng sau khi về màn hình chính | Firmware tiết kiệm pin / dọn tác vụ nền | Tắt tối ưu pin, bật tự khởi động, cấp quyền Overlay/Accessibility; xem thêm [Tương thích thiết bị](./device-compat.md) |
| Bản Offline báo không dùng được AI đám mây | Đang cài gói `-Offline-vi.apk` | Đúng thiết kế của bản Offline Local-Only (chỉ chạy nội bộ, không kết nối Internet) |

---

## Yêu cầu hệ thống

| Hệ điều hành | Trạng thái |
|---|---|
| Android 5.0 trở lên (TV, điện thoại, máy tính bảng) | ✅ Hỗ trợ đầy đủ |
| Android 4.0–4.4 | Bản `legacy` riêng — xem [Hỗ trợ nền tảng](./platform-support.md) |
| HarmonyOS NEXT / Tizen / webOS | ⏳ Chưa hỗ trợ ứng dụng Android gốc |
