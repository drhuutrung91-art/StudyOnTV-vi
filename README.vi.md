# Học Trước Xem Sau · StudyOnTV-vi

Ứng dụng Android hỗ trợ **học tập trước khi giải trí** và quản lý thời gian sử dụng màn hình dành cho máy tính bảng, điện thoại và Android TV. Điện thoại và máy tính bảng dùng bản Mobile; TV dùng bản Android TV tối ưu cho điều khiển từ xa. Toàn bộ ngân hàng câu hỏi, quy tắc, tiến độ và nhật ký sử dụng được lưu trực tiếp trên thiết bị.

[Trang chủ README](./README.md) · [English](./README.en.md) · [GitHub Releases](https://github.com/drhuutrung91-art/StudyOnTV-vi/releases/latest) · [GitHub Actions (APK mới nhất)](https://github.com/drhuutrung91-art/StudyOnTV-vi/actions/workflows/build-apk.yml) · [Cài đặt](./docs/install.md)

## Các gói APK & Bản Offline Local-Only

Workflow [**Build Vietnamese APK**](https://github.com/drhuutrung91-art/StudyOnTV-vi/actions/workflows/build-apk.yml) tự động biên dịch và đóng gói artifact **`StudyOnTV-Vietnamese-APKs`** gồm:

- **`HocTruocXemSau-AndroidTV-vi.apk`**: Dành cho Android TV / TV Box / máy chiếu (điều khiển bằng remote).
- **`HocTruocXemSau-Mobile-vi.apk`**: Dành cho điện thoại và máy tính bảng Android (cảm ứng, viết tay, giọng nói).
- **`HocTruocXemSau-PhuHuynh-vi.apk`**: Ứng dụng Phụ huynh độc lập (quét thiết bị trong mạng Wi-Fi LAN, cài APK cho TV qua ADB không dây; chỉ yêu cầu quyền `INTERNET` và `ACCESS_NETWORK_STATE`).
- **`HocTruocXemSau-AndroidTV-Offline-vi.apk`** & **`HocTruocXemSau-Mobile-Offline-vi.apk`**: **Bản Offline Local-Only (`-PlocalOnly=true`)**, ngắt hoàn toàn mọi kết nối Internet ra ngoài (tắt cập nhật online, kho đề online, AI/TTS đám mây), chỉ hoạt động cục bộ trên thiết bị và mạng LAN gia đình.

## Ngân hàng câu hỏi Lớp 2 Việt Nam (GDPT 2018)

APK tích hợp sẵn bộ câu hỏi tiếng Việt tại [`data/seed.json`](./data/seed.json) (đóng gói thành `assets/questions.json`) cùng bộ mở rộng [`data/lop2-vietnam.json`](./data/lop2-vietnam.json) và các bộ đề Việt hóa trong [`data/banks/`](./data/banks/):

- **Toán Lớp 2**: cộng/trừ có nhớ phạm vi 100–1000, nhân/chia 2 & 5, hình học, xem đồng hồ & ngày tháng, toán có lời văn, câu hỏi tư duy kiểu **Trạng Nguyên Toàn Tài / Violympic**.
- **Tiếng Việt Lớp 2**: chính tả, từ loại, thành ngữ/tục ngữ/ca dao, các kiểu câu và dạng bài **Trạng Nguyên Tiếng Việt**.
- **Tiếng Anh Lớp 2**: từ vựng, mẫu câu giao tiếp, số đếm, màu sắc, gia đình, trường học, động vật theo phong cách **IOE Lớp 2**.
- **Tự nhiên & Xã hội + Đạo đức / Kỹ năng sống**: gia đình, trường học, cộng đồng, thực vật & động vật, cơ thể người, giữ vệ sinh, an toàn.
- **Áp dụng thực tế**: tính tiền VNĐ & tiền thối lại, xem giờ sinh hoạt, đo độ dài/khối lượng, biển báo giao thông, tiết kiệm điện/nước, phân loại rác.

## Học tập

- 5 dạng câu hỏi: trắc nghiệm một lựa chọn (`single`), nhiều lựa chọn (`multiple`), đúng/sai (`boolean`), điền đáp án ngắn (`text`) và tự luận (`subjective`).
- Công thức LaTeX ngoại tuyến nhờ KaTeX và phông chữ đóng gói sẵn trong APK.
- Nhập liệu bằng bàn phím, chuyển giọng nói thành văn bản của hệ thống và vẽ/viết tay trên điện thoại hoặc máy tính bảng.
- Chế độ học theo vòng, chuỗi trả lời đúng liên tiếp, luyện tập tự do và đủ số câu đúng.
- Phần thưởng tùy chỉnh theo độ khó 1–5 sao.
- Phản hồi ngay dưới mỗi câu hỏi: đúng/sai, đáp án đúng và giải thích; trẻ tự bấm tiếp tục khi sẵn sàng. Phụ huynh tùy chỉnh được lời khích lệ.
- Giao diện TV thân thiện với điều khiển từ xa (D-pad), hỗ trợ chế độ tối/sáng và tự tạm dừng/tắt tiếng video đang phát nền khi tới giờ học.
- Tùy chọn ôn tập ngắt quãng (spaced repetition) ưu tiên câu đến hạn và lưu tiến độ qua các lần khởi động lại.
- Kho luyện thêm bền vững: trả lời sai đạt ngưỡng sẽ cộng câu luyện thêm; trả lời đúng trong phần luyện thêm sẽ trừ dần, không bị mất khi khởi động lại hay qua ngày mới.

## Quản lý dành cho phụ huynh

Thiết bị của trẻ tự chạy một bảng điều khiển HTTP cục bộ ở cổng `8099`. Phụ huynh kết nối qua cùng mạng Wi-Fi (hoặc mở từ ứng dụng `HocTruocXemSau-PhuHuynh-vi.apk`) và nhập mật khẩu quản lý đã đặt lúc thiết lập ban đầu. Chạm tiêu đề ứng dụng 5 lần, hoặc bấm phím điều hướng Lên 5 lần trên remote khi tiêu điểm ở trên cùng, để mở lại màn hình kết nối.

Bảng điều khiển tách riêng quy tắc, ngân hàng câu hỏi (hỗ trợ nhập JSON, DOCX, PDF văn bản, TXT), chấm điểm tự luận và nhật ký sử dụng. Mọi API quản trị đều yêu cầu xác thực bằng mật khẩu hoặc token.

Bài tự luận có thể được chấm thủ công bởi phụ huynh, bởi Agent đã xác thực qua LAN API, hoặc qua endpoint AI tương thích OpenAI do phụ huynh tự cấu hình (DeepSeek, Qwen, Ollama cục bộ… — tính năng đám mây bị vô hiệu hóa ở bản Offline Local-Only).

[API ngân hàng câu hỏi và chấm điểm](./docs/ai-api.md) · [Quy tắc chơi](./docs/gameplay.md) · [Ngân hàng câu hỏi mẫu](./data/banks/open-play.json) · [Tài liệu định dạng câu hỏi](./docs/question-format.md)

## Ảnh chụp màn hình

![Học trên máy tính bảng](./docs/screenshots/v0.3.0/tablet-quiz.png)
![Viết tay trên máy tính bảng](./docs/screenshots/v0.3.0/tablet-handwriting.png)
<table><tr>
<td align="center"><img src="./docs/screenshots/v0.3.0/phone-quiz.png" width="280" alt="Học trên điện thoại"><br><sub>Học trên điện thoại</sub></td>
<td align="center"><img src="./docs/screenshots/v0.3.0/parent-review.png" width="280" alt="Phụ huynh chấm bài"><br><sub>Phụ huynh chấm bài và cài đặt</sub></td>
</tr></table>
![Bảng điều khiển của phụ huynh](./docs/screenshots/v0.3.0/parent-desktop.png)
![Học trên TV](./docs/screenshots/v0.3.0/tv-quiz.png)

## Giới hạn thời gian màn hình

Mã Android gốc kiểm tra đáp án và cộng thời gian thưởng. Chỉ thời gian sử dụng các ứng dụng giải trí ở tiền cảnh mới bị trừ vào số dư; thời gian làm bài, ở màn hình chính, màn hình khóa và khi tắt màn hình không bị trừ.

Lịch trình tuần (từng ô 30 phút) hỗ trợ hai chế độ: chỉ cho phép dùng thiết bị trong khung giờ chọn, hoặc chỉ yêu cầu làm bài trong khung giờ đó (còn lại xem tự do). Hỗ trợ đồng bộ quy tắc cuối tuần cho **ngày lễ Việt Nam** được đóng gói sẵn trong `assets/holidays/`.

Mọi quyền hệ thống đều là tùy chọn: Trợ năng (Accessibility), Hiển thị trên ứng dụng khác (Overlay) kết hợp Truy cập sử dụng (Usage Access), chặn Cài đặt trong giờ kiểm soát và kích hoạt Quản trị thiết bị (Device Admin) chống gỡ cài đặt thông thường.

## Giấy phép

Mã nguồn được cung cấp cho mục đích sử dụng cá nhân, phi thương mại trong gia đình theo [LICENSE](./LICENSE). Dự án không sử dụng giấy phép MIT. Các thành phần bên thứ ba giữ nguyên giấy phép riêng trong [THIRD_PARTY_NOTICES.md](./THIRD_PARTY_NOTICES.md).
