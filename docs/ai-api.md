# API Đề bài & Chấm điểm (LAN)

Phụ huynh có thể dùng Codex, Claude Code hoặc các AI Agent chạy trên máy tính cùng mạng Wi-Fi để tạo câu hỏi trực tiếp vào thiết bị hoặc hỗ trợ chấm bài tự luận. (Các trình duyệt chat công cộng trên Internet không tự truy cập được địa chỉ LAN nội bộ.)

## Mẫu Prompt cho Agent

```text
Hãy giúp tôi thêm câu hỏi vào ứng dụng StudyOnTV-vi (Học Trước Xem Sau).
Địa chỉ thiết bị: <IP:Cổng hiển thị trên màn hình kết nối, ví dụ 192.168.1.30:8099>
Mật khẩu quản lý: <Mật khẩu đặt khi cài đặt>
Yêu cầu bộ đề: <Ví dụ: 20 câu Toán & Tiếng Việt Lớp 2 gồm single, multiple, boolean, text, độ khó 1–3 sao>
Tham khảo định dạng: https://github.com/drhuutrung91-art/StudyOnTV-vi/blob/main/docs/question-format.md

1. Gọi POST http://<Địa-chỉ>/api/auth với Content-Type: application/json
   Body: {"passphrase": "<Mật khẩu quản lý>"}
   Nhận {"token": "...", "expiresIn": 43200}.
   Mọi yêu cầu sau đó gửi kèm header: Authorization: Bearer <token>. Không lưu mật khẩu vào file đề.
2. Gọi GET /api/questions?limit=5000 để tránh trùng câu hỏi; sau đó gọi POST /api/questions với body {"items": [...]}.
   Mỗi đợt tối đa 50 câu, kiểm tra đáp án trước khi gửi và xác nhận số lượng added trả về.
3. Nếu gặp 401 hãy xác thực lại; nếu gặp lỗi khác hãy đọc trường message để sửa dữ liệu trước khi gửi lại.
```

## Xác thực API

Mọi thao tác quản trị (đọc/ghi đề, sửa quy tắc, chấm bài) đều yêu cầu xác thực:

- `POST /api/auth` đổi mật khẩu quản lý lấy token tạm thời có hiệu lực 12 giờ (hết hiệu lực khi app khởi động lại hoặc đổi mật khẩu). Nhập sai 5 lần liên tiếp sẽ khóa tạm 1 phút.
- Cũng có thể truyền header `X-Admin-Key: <Mật khẩu quản lý>` (khuyên dùng token cho Agent).

| Phương thức | Đường dẫn | Mô tả |
|---|---|---|
| `GET` | `/api/hello` | Thông tin cơ bản của thiết bị (endpoint duy nhất không cần xác thực) |
| `POST` | `/api/auth` | Đổi mật khẩu lấy Bearer token |
| `GET` | `/api/state` | Quy tắc, thống kê trong ngày, thời lượng mở khóa và kho luyện thêm |
| `PUT` | `/api/config` | Lưu quy tắc |
| `GET` | `/api/questions?limit=5000` | Đọc câu hỏi (hỗ trợ `offset`, `search`, `bank`, `type`, `difficulty`, `subject`, `level`, `wrong=1`) |
| `GET` | `/api/questions/meta` | Danh sách bộ đề / môn / lớp và số lượng câu |
| `POST` | `/api/questions` | Thêm hoặc cập nhật một câu / hàng loạt `items` |
| `POST` | `/api/questions/generate` | 提交后台 AI 出题任务，返回 HTTP 202、`jobId` 和 `state` |
| `GET` | `/api/questions/generate/{jobId}` | 查询 `queued` / `running` / `done` / `failed`；完成后从 `result.items` 读取题目 |
| `DELETE` | `/api/questions/{id}` | Xóa một câu hỏi |
| `POST` | `/api/questions/clear` | Xóa toàn bộ ngân hàng câu hỏi (`{"confirm": true}`) |
| `DELETE` | `/api/questions/bank` | Xóa theo tên bộ đề (`{"bank": "Tên bộ đề", "confirm": true}`) |
| `GET` / `PUT` | `/api/bank-automation` | Đọc/lưu cấu hình đồng bộ đề từ xa và tự động tạo đề bằng AI |
| `POST` | `/api/bank-automation/sync` | Chạy đồng bộ / tạo đề nền |
| `GET` / `PUT` | `/api/speech` | Cấu hình đọc câu hỏi và nhận diện giọng nói |
| `GET` | `/api/history?days=7` | Thống kê sử dụng và làm bài |
| `GET` | `/api/events?limit=50` | Nhật ký sự kiện gần đây |

`/api/quiz/start` và `/api/quiz/answer` chỉ dùng nội bộ trên thiết bị học sinh; token quản trị không thể tự trả lời hộ hoặc cộng thời gian.

AI 出题任务固定归属提交时的孩子，最多一个执行、两个排队；满队列返回 HTTP 429。使用家长令牌每秒查询一次即可；完成结果最多保留 15 分钟、8 个任务，服务重启后清空，失效任务返回 HTTP 404。题目需先预览，再调用 `POST /api/questions` 保存。家长面板可停止等待或关闭弹窗；这只中止查询，设备上的任务仍可能完成。旧版设备直接返回 `items`，家长面板仍兼容此响应。

## Chấm bài tự luận bằng Agent

Khi bật chế độ **Phụ huynh hoặc Agent chấm bài** trong bảng quản trị:

1. `GET /api/reviews?state=pending` lấy danh sách bài chờ chấm (`id`, `question`, `input.text`, tùy chọn `input.drawing`).
2. Đối chiếu `modelAnswer` và `rubric` để chấm điểm (bài viết tay cần mô hình có khả năng đọc ảnh hoặc để phụ huynh tự chấm).
3. `POST /api/reviews/<id>` với JSON `{"score": 85, "feedback": "Cách làm đúng, chú ý ghi rõ đơn vị."}`.
4. Gửi lại điểm cho cùng một `id` sẽ không thưởng trùng thời gian.

## Cấu hình AI tự động chấm bài

Trong mục **Chấm bài** của bảng quản trị (chỉ khả dụng ở bản tiêu chuẩn; bản Offline Local-Only vô hiệu hóa kết nối đám mây), phụ huynh có thể điền endpoint chuẩn OpenAI `chat/completions` (ví dụ DeepSeek hoặc Ollama cục bộ), tên mô hình và API Key. Khóa API chỉ lưu cục bộ trên thiết bị, không trả ngược ra giao diện khi đọc cấu hình.

- `GET /api/grading` / `PUT /api/grading`: Đọc và cập nhật cấu hình chấm bài (`mode`, `endpoint`, `model`, `apiKey`, `vision`, `passScore`).
- `GET /api/reviews?state=all&view=summary`: Xem danh sách tóm tắt các bài đã chấm.
- `POST /api/reviews/<id>/retry`: Gửi lại yêu cầu AI chấm bài cho bài nộp bị lỗi trước đó.

Xem thêm [Quy tắc chơi](./gameplay.md) và [Định dạng câu hỏi](./question-format.md). Máy chủ HTTP chỉ phục vụ trong mạng LAN, vui lòng chỉ kết nối trên mạng Wi-Fi tin cậy.
