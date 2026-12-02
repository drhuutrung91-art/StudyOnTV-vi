# Tính năng nâng cao

## Quản lý nhiều hồ sơ trẻ em

Trong bảng quản trị **Cài đặt → Hồ sơ trẻ**, phụ huynh có thể thêm, đổi tên, chuyển đổi hoặc xóa tối đa **8 hồ sơ trẻ em**. Mỗi hồ sơ có riêng:

- Quy tắc học tập (thời lượng, khung giờ, số vòng, phần thưởng, nội dung học & video giáo dục).
- Tiến độ vòng đang làm, đếm ngược xem giải thích khi sai, tiến độ ôn tập ngắt quãng (SM-2).
- Thời lượng còn lại, thời gian miễn phí, hạn mức ngày, số vòng hoàn thành và thống kê học tập.

Ngân hàng câu hỏi, cấu hình đọc/AI/chấm bài và nguồn đề từ xa được dùng chung cho cả gia đình. Trên màn hình bắt đầu của TV, trẻ chọn đúng tên mình để làm bài (nếu chỉ có 1 hồ sơ thì vào thẳng như mặc định).

## Kho câu sai & Ưu tiên câu sai

Hệ thống lưu kết quả lần trả lời gần nhất của từng câu. Khi bật **Ưu tiên câu sai** trong **Kế hoạch học → Phạm vi câu hỏi**:

- Các câu từng trả lời sai được ưu tiên ra lại trước, và câu luyện thêm cũng lấy từ nhóm câu sai.
- Khi trả lời đúng lại một lần, câu đó trở về thứ tự bình thường.
- Trang Ngân hàng câu hỏi hỗ trợ lọc riêng các câu đang sai để phụ huynh xem lại.

## Ẩn biểu tượng trên màn hình chính

Trong **Cài đặt → Thiết bị**, bật **Ẩn biểu tượng màn hình chính** sẽ ẩn lối vào khỏi launcher trên điện thoại/TV để trẻ không bấm nhầm hoặc gỡ nhầm, trong khi dịch vụ nền và quyền Trợ năng vẫn chạy bình thường.

Cách mở lại ứng dụng khi đã ẩn biểu tượng:
- Bấm vào thông báo thường trực *"Quản lý thời gian sử dụng"* trên thanh thông báo; hoặc
- Tắt tùy chọn **Ẩn biểu tượng màn hình chính** từ bảng quản trị phụ huynh trên trình duyệt.

## Thời lượng, Chế độ học & Chống gian lận

- **Điều chỉnh nhanh số phút còn lại**: Cộng thêm hoặc thu hồi 1–480 phút ngay trên trang chủ quản trị (chỉ tác động hôm nay, không sửa quy tắc gốc).
- **Thời gian miễn phí mỗi lần bật/mở khóa màn hình**: Có thể cài kèm khoảng giãn cách tối thiểu (0–1440 phút) để tránh bật tắt máy liên tục lấy giờ miễn phí.
- **Đủ số câu đúng (`count`)**: Tích lũy đủ số câu đúng mục tiêu để mở khóa; trả lời sai phải làm lại câu đó ngay.
- **Thời gian xem giải thích khi sai (`wrongReviewSeconds`)**: Đặt `0–300` giây bắt buộc đọc giải thích sau khi làm sai (được lưu bền vững ngay cả khi làm mới trang).
- **Tự đổi câu mới sau khi làm sai (`wrongAnswerNext`)**: Khi bật, hết đếm ngược giải thích sẽ tự động chuyển sang một câu chưa xuất hiện trong vòng hiện tại thay vì bắt làm lại y nguyên câu vừa sai.
- **Cỡ chữ trang học**: Tùy chỉnh `75–200%` độc lập với cỡ chữ hệ thống của TV.
- **Nghỉ giải lao bắt buộc (`restEnabled`)**: Cứ xem thực tế `N` phút thì bắt buộc nghỉ `M` phút (trạng thái lưu bền vững qua khởi động lại).

## Chế độ Video giáo dục

Hỗ trợ chế độ **Chỉ làm bài (`quiz`)**, **Xem video giáo dục (`video`)** hoặc **Xen kẽ (`alternate`)**. Phụ huynh điền liên kết trực tiếp tới file video HTTP/HTTPS (ví dụ MP4 H.264) và đặt thời lượng xem thực tế mỗi lượt (1–30 phút). Chỉ tính giờ khi video đang phát thực sự; tua nhanh không được cộng tiến độ.

## Nhiều bộ đề, Đồng bộ từ xa & Tự động tạo đề

- Mỗi câu hỏi có thể gắn tên bộ đề (`bank`), lọc theo bộ đề/môn/lớp và chọn phạm vi ra đề theo từng lớp.
- Hỗ trợ nhập trực tiếp **JSON, Word (`.docx`), PDF văn bản, TXT** ngay trong trình duyệt phụ huynh với bước xem trước toàn bộ câu đã nhận diện trước khi lưu.
- Hỗ trợ đồng bộ tối đa 20 nguồn đề JSON từ xa (mỗi 15 phút hoặc bấm đồng bộ ngay) và tùy chọn tự động bổ sung câu hỏi bằng AI khi số câu khả dụng xuống dưới ngưỡng (tắt hoàn toàn ở bản Offline Local-Only).

## Hình ảnh, Âm thanh & Đọc câu hỏi (TTS / ASR)

- Hỗ trợ ảnh minh họa (`http(s)://` hoặc `data:image/...` ≤ 500 KB) và tệp âm thanh đính kèm.
- Bản tiêu chuẩn hỗ trợ đọc bằng hệ thống Android TTS hoặc các dịch vụ đám mây tự cấu hình (DeepSeek / Azure / Aliyun); bản **Offline Local-Only** chỉ dùng bộ đọc giọng nói cục bộ của hệ thống.
- Trên TV, câu hỏi điền từ/tự luận hỗ trợ nút nhập bằng giọng nói qua micro (hệ thống nhận diện giọng nói của TV hoặc ASR nếu cấu hình ở bản tiêu chuẩn).

## Chạy nền & Bảo vệ Device Owner

- Tùy chọn **Trợ giúp nhận diện phát qua lưu lượng mạng** hỗ trợ phát hiện khi launcher/app xem phim không rõ ràng ở tiền cảnh.
- Khi thiết bị đã kích hoạt quyền **Device Owner**, ứng dụng sử dụng `setUninstallBlocked` để ngăn gỡ cài đặt ở cấp hệ thống ngay từ lúc khởi động máy. Xem thêm [Khôi phục nền](./background-recovery.md) và [Hỗ trợ nền tảng](./platform-support.md).
