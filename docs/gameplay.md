# Quy tắc chơi & Quản lý thời gian

Tất cả thiết bị (Android TV, điện thoại, máy tính bảng) dùng chung định dạng ngân hàng câu hỏi và quy tắc. Phụ huynh cấu hình qua bảng quản trị LAN; trẻ làm bài bằng điều khiển từ xa trên TV hoặc chạm/viết tay trên điện thoại và máy tính bảng.

## Bốn chế độ làm bài

| Chế độ | Điều kiện hoàn thành | Thưởng thời gian |
|---|---|---|
| **Theo vòng (Round)** | Làm hết số câu quy định, đạt tỉ lệ đúng tối thiểu và hoàn thành câu luyện thêm | Thưởng theo vòng hoặc cộng dồn theo số sao |
| **Chuỗi đúng liên tiếp (Streak)** | Trả lời đúng liên tiếp đủ số câu quy định và hoàn thành câu luyện thêm (sai bị đếm lại chuỗi) | Thưởng theo vòng hoặc cộng dồn sao của chuỗi đúng |
| **Luyện tập tự do (Practice)** | Làm bài liên tục không giới hạn kết thúc | Không thưởng thời gian; dùng để trả nợ kho luyện thêm |
| **Đủ số câu đúng (Count)** | Tích lũy đủ số câu đúng mục tiêu; câu sai luyện lại ngay, không cần liên tiếp | Thưởng theo vòng hoặc theo sao; không cộng thêm vào kho luyện thêm cũ |

Ngoài ra còn có chế độ xem video giáo dục hoặc xen kẽ video và trả lời câu hỏi. Xem thêm các tùy chọn nâng cao (nhiều hồ sơ trẻ em, nghỉ bắt buộc, tự chuyển câu sau khi xem giải thích, chọn lớp) trong [Tính năng nâng cao](./feature-requests.md).

Quy tắc của vòng hiện tại được khóa khi bắt đầu làm câu đầu tiên; thay đổi quy tắc sẽ áp dụng từ vòng kế tiếp (nếu chưa trả lời câu nào thì áp dụng ngay).

## Kho luyện thêm (Extra-Practice Pool)

Phụ huynh có thể cấu hình: *«Cứ sai N câu thì thêm M câu luyện thêm»* (hoặc tắt tính năng này).

- Mỗi lần trả lời sai được lưu ngay; khi đạt ngưỡng `N`, hệ thống cộng thêm `M` câu vào kho luyện thêm.
- Sau khi đạt điều kiện vòng chính, trẻ phải làm hết số câu trong kho luyện thêm; mỗi câu luyện thêm trả lời đúng sẽ trừ đi 1.
- Trả lời sai trong lúc làm câu luyện thêm vẫn tiếp tục tích lũy lỗi.
- Câu luyện thêm không cộng thêm phút thưởng; chỉ trao thưởng sau khi hoàn thành vòng và dọn sạch kho luyện thêm.
- Kho luyện thêm được lưu bền vững trong SQLite, không bị mất khi tắt app, khởi động lại máy hay sang ngày mới.

## Ưu tiên câu sai (Wrong-Question Priority)

Trong bảng quản trị **Kế hoạch học → Phạm vi câu hỏi**, bật **Ưu tiên câu sai** (mặc định tắt):

- Hệ thống ghi nhớ kết quả lần trả lời gần nhất của từng câu.
- Khi bật, các câu từng làm sai sẽ được ưu tiên xuất hiện trước; câu luyện thêm cũng ưu tiên lấy từ nhóm câu sai.
- Khi trẻ trả lời đúng lại câu đó một lần, câu sẽ quay về thứ tự bình thường.

## Thưởng theo độ khó (1–5 sao)

Mỗi câu hỏi có độ khó từ 1 đến 5 sao. Khi bật **Thưởng theo cấp sao**, phụ huynh đặt số phút thưởng cho từng mức 1–5 sao (hỗ trợ số thập phân). Tổng thời gian thưởng vẫn tuân thủ hạn mức tối đa mỗi ngày.

## Thời gian sử dụng thực tế & Lịch trình

Số dư phút thưởng chỉ bị trừ khi trẻ mở các ứng dụng giải trí ở tiền cảnh lúc màn hình đang sáng. Thời gian đang làm bài, ở màn hình chính, màn hình khóa hoặc khi tắt màn hình **không bị trừ**.

Lịch tuần chia theo từng ô 30 phút cho cả 7 ngày trong tuần (kèm mẫu nhanh: Ngày đi học, Mọi ngày, Cuối tuần, Cả ngày):

- **Khung giờ cho phép (`allow`)**: Ngoài khung giờ sẽ khóa thiết bị và hiển thị thời điểm khả dụng kế tiếp; trong khung giờ phải làm bài để mở khóa.
- **Khung giờ kiểm soát (`control`)**: Trong khung giờ phải làm bài và tính hạn mức; ngoài khung giờ được xem tự do, không trừ số dư.

**Ngày lễ Việt Nam**: Nếu bật tùy chọn áp dụng lịch Chủ nhật cho ngày lễ, ứng dụng sử dụng dữ liệu **ngày lễ Việt Nam đóng gói sẵn trong APK** (`assets/holidays/`), hoạt động hoàn toàn ngoại tuyến mà không cần gọi dịch vụ nước ngoài.

## Ôn tập ngắt quãng (Spaced Repetition)

Bật trong **Kế hoạch học → Luyện thêm & Ôn tập** (mặc định tắt):

- Ưu tiên lấy các câu đến hạn ôn tập theo thuật toán SM-2 giản lược, sau đó mới bổ sung câu mới.
- Trả lời đúng lần đầu hẹn ôn lại sau khoảng 1 ngày, lần kế tiếp khoảng 6 ngày và tăng dần; trả lời sai hẹn ôn lại sau khoảng 10 phút.
- Tiến độ được lưu bền vững qua ngày mới và các lần khởi động lại.

## Công thức LaTeX, Giọng nói & Viết tay

- Công thức `$...$` và `$$...$$` được hiển thị ngoại tuyến bằng KaTeX và phông chữ đóng gói sẵn trong APK.
- Điện thoại/máy tính bảng hỗ trợ gõ phím, nhập giọng nói hệ thống và bảng viết tay. TV sử dụng bộ gõ hệ thống và phím điều hướng remote.
- Bài tự luận và bài viết tay vào hàng đợi chờ chấm (thủ công bởi phụ huynh, Agent qua LAN API hoặc AI tùy chọn ở bản tiêu chuẩn).

## Cổng quản trị & Âm thanh nền

- Mật khẩu quản lý gồm 6–64 ký tự đặt lúc khởi tạo; chạm tiêu đề 5 lần hoặc bấm phím **Lên** 5 lần trên remote khi tiêu điểm ở trên cùng để mở lại màn hình kết nối.
- Trong giờ kiểm soát, tùy chọn **Chặn Cài đặt hệ thống khi đang khóa** mặc định bật (tạm mở khi phụ huynh xác minh mật khẩu tại chỗ).
- Khi màn hình học xuất hiện, ứng dụng gửi lệnh tạm dừng phát media và yêu cầu audio focus; nếu trình phát vẫn phát tiếng, hệ thống tạm tắt tiếng và khôi phục lại trạng thái âm thanh ban đầu khi mở khóa.
