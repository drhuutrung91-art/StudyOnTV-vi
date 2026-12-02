<div align="center">

# Học Trước Xem Sau · StudyOnTV-vi

### Học trước · Xem sau · Giúp mọi nỗ lực học tập của trẻ được ghi nhận

**Learn first. Watch later.** · Hỗ trợ Android TV, điện thoại và máy tính bảng — chạy cục bộ hoàn toàn, không cần máy chủ riêng

[![Stars](https://img.shields.io/github/stars/drhuutrung91-art/StudyOnTV-vi?style=for-the-badge&logo=github&label=Stars)](https://github.com/drhuutrung91-art/StudyOnTV-vi/stargazers)
[![Release](https://img.shields.io/github/v/release/drhuutrung91-art/StudyOnTV-vi?style=for-the-badge&label=Release)](https://github.com/drhuutrung91-art/StudyOnTV-vi/releases/latest)
[![Build Vietnamese APK](https://github.com/drhuutrung91-art/StudyOnTV-vi/actions/workflows/build-apk.yml/badge.svg)](https://github.com/drhuutrung91-art/StudyOnTV-vi/actions/workflows/build-apk.yml)
[![Platform](https://img.shields.io/badge/Android-5.0%2B-3DDC84?style=for-the-badge&logo=android)](https://github.com/drhuutrung91-art/StudyOnTV-vi)
[![License](https://img.shields.io/badge/license-Personal%20Use%20Only-orange?style=for-the-badge)](./LICENSE)

</div>

---

[Tiếng Việt (Chi tiết)](./README.vi.md) · [English](./README.en.md) · [Hướng dẫn cài đặt](./docs/install.md)

---

## Tải & Cài đặt

Phiên bản Việt hóa **StudyOnTV-vi** cung cấp các gói APK build tự động từ GitHub Actions (và phát hành tại GitHub Releases):

- [**GitHub Releases (Bản phát hành)**](https://github.com/drhuutrung91-art/StudyOnTV-vi/releases/latest)
- [**GitHub Actions Artifacts (Bản build mới nhất từ `main`)**](https://github.com/drhuutrung91-art/StudyOnTV-vi/actions/workflows/build-apk.yml) — tải artifact **`StudyOnTV-Vietnamese-APKs`** chứa đầy đủ 5 file APK:

| File APK | Thiết bị | Mô tả |
|---|---|---|
| `HocTruocXemSau-AndroidTV-vi.apk` | Android TV / TV Box / Máy chiếu | Bản TV tiêu chuẩn: hỗ trợ điều khiển từ xa (D-pad), câu hỏi Lớp 2 tích hợp sẵn, bảng điều khiển LAN và tùy chọn kết nối AI. |
| `HocTruocXemSau-Mobile-vi.apk` | Điện thoại & Máy tính bảng Android | Bản Mobile/Tablet tiêu chuẩn: hỗ trợ chạm, viết tay, công thức LaTeX, nhập giọng nói hệ thống. |
| `HocTruocXemSau-PhuHuynh-vi.apk` | Điện thoại Android của phụ huynh | Ứng dụng Phụ huynh gọn nhẹ: tự động quét thiết bị trong mạng Wi-Fi LAN, mở nhanh bảng quản trị và hỗ trợ **cài APK cho TV qua ADB không dây** (chỉ xin 2 quyền mạng `INTERNET` + `ACCESS_NETWORK_STATE`). |
| `HocTruocXemSau-AndroidTV-Offline-vi.apk` | Android TV / TV Box (Riêng tư tuyệt đối) | **Bản Offline Local-Only (`-PlocalOnly=true`)**: tắt 100% kết nối Internet công cộng (không kiểm tra cập nhật online, không kho đề online, không AI/TTS đám mây), chỉ hoạt động trong mạng LAN gia đình. |
| `HocTruocXemSau-Mobile-Offline-vi.apk` | Điện thoại / Máy tính bảng (Riêng tư tuyệt đối) | **Bản Offline Local-Only (`-PlocalOnly=true`)**: chính sách không kết nối Internet tương tự bản TV Offline, phù hợp cho gia đình ưu tiên dữ liệu hoàn toàn nội bộ. |

Điện thoại và máy tính bảng cài trực tiếp file APK; TV cài qua USB, ADB hoặc bằng chính app **`HocTruocXemSau-PhuHuynh-vi.apk`**. Lần đầu mở ứng dụng, phụ huynh đặt mật khẩu quản lý; các quyền hệ thống có thể bật theo nhu cầu.

👉 **[Hướng dẫn cài đặt chi tiết → docs/install.md](./docs/install.md)**

---

## Ngân hàng câu hỏi Lớp 2 Việt Nam (GDPT 2018)

Ứng dụng đóng gói sẵn bộ câu hỏi tiếng Việt tại [`data/seed.json`](./data/seed.json) (nhúng trực tiếp vào APK `assets/questions.json`) và bộ đề mở rộng [`data/lop2-vietnam.json`](./data/lop2-vietnam.json) cùng các bộ đề Việt hóa trong [`data/banks/`](./data/banks/), phù hợp cho học sinh Lớp 2 tại Việt Nam:

- **Toán Lớp 2**: cộng/trừ có nhớ phạm vi 100–1000, bảng nhân/chia 2 & 5, hình học, xem đồng hồ & lịch ngày tháng, bài toán có lời văn, câu hỏi tư duy kiểu **Trạng Nguyên Toàn Tài / Violympic**.
- **Tiếng Việt Lớp 2**: chính tả (`s/x`, `ch/tr`, `r/d/gi`, `l/n`), từ chỉ sự vật/hoạt động/đặc điểm, thành ngữ/tục ngữ/ca dao Việt Nam, các kiểu câu (*Ai là gì?*, *Ai làm gì?*, *Ai thế nào?*), dạng bài **Trạng Nguyên Tiếng Việt**.
- **Tiếng Anh Lớp 2**: từ vựng cơ bản, mẫu câu giao tiếp, số đếm, màu sắc, gia đình, trường học, động vật theo phong cách **IOE Lớp 2**.
- **Tự nhiên & Xã hội + Đạo đức / Kỹ năng sống**: gia đình, trường học, cộng đồng, thực vật & động vật, cơ thể người, giữ vệ sinh, phòng tránh tai nạn.
- **Áp dụng thực tế**: tính tiền mua đồ và tiền thối lại (VNĐ), xem giờ đi học/sinh hoạt, đổi đơn vị đo độ dài/khối lượng, nhận biết biển báo giao thông, tiết kiệm điện/nước, phân loại rác và ứng xử hàng ngày.

Hỗ trợ 5 dạng câu hỏi (`single`, `multiple`, `boolean`, `text`, `subjective`), công thức LaTeX ngoại tuyến qua KaTeX đóng gói sẵn, và nhập nhanh từ **JSON, Word (`.docx`), PDF văn bản, TXT** ngay trong trình duyệt phụ huynh.

---

## Bản Offline Local-Only (Không kết nối Internet)

Các bản **`*-Offline-vi.apk`** được biên dịch với cờ `-PlocalOnly=true`:

- **Ngắt hoàn toàn kết nối Internet ra ngoài**: không tự kiểm tra cập nhật online, không tải kho đề từ xa, không gửi dữ liệu tới dịch vụ AI hoặc giọng nói (TTS/ASR) đám mây, WebView chặn mọi truy vấn Internet công cộng.
- **Dữ liệu 100% nội bộ**: ngân hàng câu hỏi, lịch sử học tập, tiến độ ôn tập và **lịch ngày lễ Việt Nam đóng gói sẵn trong APK** (`assets/holidays/`) đều chạy hoàn toàn ngoại tuyến.
- **Giữ nguyên quản trị qua mạng Wi-Fi LAN**: phụ huynh vẫn quét mã QR hoặc truy cập `http://<IP-thiết-bị>:8099/admin/` trong mạng gia đình bình thường.

---

## Tính năng nổi bật

Trẻ hoàn thành nhiệm vụ học tập để mở khóa thời gian sử dụng thiết bị; khi hết giờ, màn hình học tập sẽ xuất hiện lại. Điện thoại/máy tính bảng hỗ trợ cảm ứng, công thức, nhập giọng nói và viết tay; TV hỗ trợ đầy đủ điều khiển từ xa.

- **Đa dạng chế độ chơi**: Làm theo vòng (round), Chuỗi trả lời đúng liên tiếp (streak), Luyện tập tự do, hoặc Đủ số câu đúng. Có thể chọn khung giờ chỉ cho phép dùng thiết bị trong giờ quy định, hoặc chỉ yêu cầu làm bài trong khung giờ học (ngoài giờ xem tự do, không trừ thời gian thưởng).
- **Thưởng theo độ khó (1–5 sao)**: cấu hình số phút thưởng riêng cho từng mức sao, vẫn tuân thủ hạn mức tối đa mỗi ngày.
- **Kho luyện thêm bền vững & Ưu tiên câu sai**: trả lời sai đạt ngưỡng sẽ cộng thêm câu vào kho luyện thêm (lưu bền vững qua khởi động lại và qua ngày mới); có tùy chọn ưu tiên ra lại câu từng làm sai.
- **Ôn tập ngắt quãng (Spaced Repetition)**: ưu tiên ôn các câu đến hạn theo thuật toán SM-2 giản lược, tự động giãn cách khi trả lời đúng.
- **Chấm bài tự luận & viết tay**: phụ huynh tự chấm trên bảng quản trị, giao cho Agent qua LAN API, hoặc cấu hình AI tương thích OpenAI (DeepSeek, Qwen, Ollama cục bộ… — tắt ở bản Offline Local-Only).
- **Tối ưu cho TV & Âm thanh**: điều khiển hoàn toàn bằng phím mũi tên/OK trên remote; tự tạm dừng trình phát video và yêu cầu audio focus khi mở bài học (có cơ chế tắt tiếng dự phòng và khôi phục âm lượng sau khi mở khóa).
- **Quản lý nhiều hồ sơ trẻ em**: tối đa 8 hồ sơ trẻ với quy tắc, thời lượng, tiến độ và thống kê riêng biệt trên cùng một thiết bị.
- **Bảo vệ & Ẩn biểu tượng màn hình chính**: tùy chọn chặn mở Cài đặt hệ thống trong giờ kiểm soát, bảo vệ gỡ cài đặt (Device Admin tùy chọn), ẩn icon khỏi launcher để tránh bấm nhầm, tự khôi phục dịch vụ khi khởi động máy.
- **Bảo mật mật khẩu**: đặt mật khẩu quản lý 6–64 ký tự ngay lần đầu mở app; chạm tiêu đề 5 lần (hoặc bấm phím Lên 5 lần trên remote khi tiêu điểm ở trên cùng) để mở lại màn hình kết nối.

[Quy tắc chơi](./docs/gameplay.md) · [Tính năng nâng cao](./docs/feature-requests.md) · [Khôi phục nền](./docs/background-recovery.md) · [Hỗ trợ nền tảng](./docs/platform-support.md) · [API đề & chấm bài](./docs/ai-api.md) · [Tự động hóa gia đình](./docs/integration.md) · [Home Assistant](./docs/home-assistant.md) · [Quản lý TV từ xa](./docs/remote-access.md) · [Ngân hàng mẫu](./data/banks/open-play.json) · [Định dạng câu hỏi](./docs/question-format.md)

---

## Ảnh chụp màn hình

<div align="center">
<img src="./docs/screenshots/tablet-quiz.png" width="780" alt="Học trên máy tính bảng với công thức và tự luận"><br><sub>Học trên máy tính bảng · Công thức LaTeX, gõ phím và viết tay</sub><br><br>
<img src="./docs/screenshots/tablet-handwriting.png" width="780" alt="Viết tay trên máy tính bảng"><br><sub>Bài viết tay gửi về bảng phụ huynh hoặc mô hình thị giác để chấm</sub><br><br>
<table><tr>
<td align="center"><img src="./docs/screenshots/phone-quiz.png" width="280" alt="Học trên điện thoại"><br><sub>Học trên điện thoại</sub></td>
<td align="center"><img src="./docs/screenshots/parent-review.png" width="280" alt="Phụ huynh chấm bài và cấu hình"><br><sub>Phụ huynh chấm bài & cài đặt</sub></td>
</tr></table>

<br>

<img src="./docs/screenshots/tv-quiz.png" width="780" alt="Giao diện học trên TV">
<br><sub>Chọn đáp án bằng remote TV, hiển thị đúng/sai, đáp án đúng và giải thích ngay bên dưới</sub>

<br><br>

<img src="./docs/screenshots/tv-pair.png" width="780" alt="Quét mã QR kết nối bảng phụ huynh">
<br><sub>Phụ huynh quét mã QR trên cùng Wi-Fi để mở bảng quản trị</sub>

<br><br>

<img src="./docs/screenshots/tv-lock-schedule.png" width="780" alt="Màn hình chờ ngoài khung giờ cho phép">
<br><sub>Thông báo thời điểm khả dụng tiếp theo khi ngoài khung giờ cho phép</sub>

<br><br>

<table><tr>
<td align="center"><img src="./docs/screenshots/parent-rules.png" width="220" alt="Lịch thời gian theo tuần"><br><sub>Lịch theo tuần & ngày lễ</sub></td>
<td align="center"><img src="./docs/screenshots/parent-bank.png" width="220" alt="Quản lý ngân hàng câu hỏi"><br><sub>Quản lý ngân hàng câu hỏi</sub></td>
<td align="center"><img src="./docs/screenshots/parent-log.png" width="220" alt="Nhật ký sử dụng 7 ngày"><br><sub>Thống kê 7 ngày</sub></td>
</tr></table>

<img src="./docs/screenshots/parent-desktop.png" width="780" alt="Bảng quản trị phụ huynh trên máy tính"><br><sub>Quản trị trên máy tính · Quy tắc, ngân hàng đề, chấm bài và nhật ký</sub>

</div>

---

## Cơ chế hoạt động

```text
Ứng dụng trên thiết bị của trẻ (bản Mobile/Tablet hoặc bản TV)
├── Giao diện học cục bộ: Trang làm bài / Khóa màn hình / Mã QR (chạy offline)
├── Máy chủ HTTP nội bộ: Cổng 8099 trong mạng LAN
└── SQLite cục bộ: Quy tắc + Ngân hàng câu hỏi + Nhật ký sử dụng

Điện thoại / Máy tính của phụ huynh
└── Quét QR hoặc mở http://<IP-thiết-bị>:8099/admin/ → Nhập mật khẩu quản lý
```

Mật khẩu quản lý được thiết lập ngay lần dùng đầu tiên; mọi thao tác quản trị và API đều yêu cầu xác thực. Dự án không vận hành máy chủ đám mây hay hệ thống tài khoản tập trung.

---

## Ngăn xếp công nghệ

| Thành phần | Công nghệ |
|---|---|
| Android gốc | Kotlin (thuần, tối giản phụ thuộc ngoài) |
| Giao diện học trên thiết bị | ES5 + CSS thuần (tương thích WebView Android cũ từ 5.0) |
| Bảng quản trị phụ huynh | React + TypeScript + shadcn/ui + Tailwind CSS |
| Lưu trữ cục bộ | SQLite tích hợp sẵn trên Android |
| Giao tiếp LAN | Kotlin ServerSocket, HTTP/1.1 |

---

## Câu hỏi thường gặp (FAQ)

**Hỏi: Trẻ buộc dừng (Force Stop) ứng dụng thì sao?**
Đáp: Có thể bật quyền Hiển thị trên ứng dụng khác (Overlay) hoặc Trợ năng (Accessibility) và cho phép chạy nền theo từng hãng máy. Xem chi tiết khắc phục cho từng hãng TV/điện thoại trong [Hướng dẫn cài đặt](./docs/install.md) và [Tương thích thiết bị](./docs/device-compat.md).

**Hỏi: Ứng dụng có tự khởi động lại khi bật máy không?**
Đáp: App lắng nghe sự kiện khởi động Android (`BOOT_COMPLETED`), một số sự kiện khởi động nhanh của TV và sự kiện cập nhật gói. Hãy cấp quyền tự khởi động và tắt tối ưu pin trên thiết bị thực tế.

**Hỏi: Dữ liệu có bị gửi ra ngoài Internet không?**
Đáp: Ngân hàng câu hỏi và lịch sử học nằm hoàn toàn trên thiết bị. Nếu dùng bản **Offline Local-Only (`-PlocalOnly=true`)**, ứng dụng ngắt 100% kết nối Internet công cộng. Ở bản tiêu chuẩn, dữ liệu câu hỏi/bài làm chỉ được gửi ra ngoài khi phụ huynh chủ động bật tính năng AI hoặc đọc giọng nói đám mây với API Key tự cấu hình.

**Hỏi: Đổi TV hoặc điện thoại mới có mất ngân hàng câu hỏi không?**
Đáp: Phụ huynh có thể xuất toàn bộ ngân hàng câu hỏi ra file JSON trên bảng quản trị và nhập lại sang thiết bị mới.

---

## Ghi nhận cộng đồng & Giấy phép

Dự án được Việt hóa và phát triển tiếp tại [`drhuutrung91-art/StudyOnTV-vi`](https://github.com/drhuutrung91-art/StudyOnTV-vi) trên nền mã nguồn dự án gốc StudyOnTV, cùng các đóng góp ý tưởng từ cộng đồng (LINUX DO `xiuweng`, `free-swimming` và cộng đồng người dùng).

Mã nguồn được cung cấp cho **mục đích sử dụng cá nhân, phi thương mại trong gia đình** theo [LICENSE](./LICENSE) (không phải giấy phép MIT). Các thành phần bên thứ ba giữ nguyên giấy phép riêng trong [THIRD_PARTY_NOTICES.md](./THIRD_PARTY_NOTICES.md).
