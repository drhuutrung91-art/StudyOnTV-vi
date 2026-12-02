# Định dạng ngân hàng câu hỏi

Tài liệu tham khảo cấu trúc JSON khi soạn câu hỏi cho **StudyOnTV-vi**. Bạn có thể xem file mẫu [`data/banks/open-play.json`](../data/banks/open-play.json) hoặc bộ đề Lớp 2 [`data/lop2-vietnam.json`](../data/lop2-vietnam.json).

## Ví dụ tối thiểu

```json
{
  "version": 2,
  "items": [
    {"type": "single", "q": "1 + 1 = ?", "a": ["1", "2", "3"], "k": 1, "difficulty": 1}
  ]
}
```

Có thể viết trực tiếp dạng mảng `[{...}, {...}]`. Câu hỏi cũ không ghi `type` được hiểu mặc định là `single`.

## Năm dạng câu hỏi

| `type` | Mô tả | Trường đáp án |
|---|---|---|
| `single` | Trắc nghiệm một lựa chọn đúng | `a`, `k` |
| `multiple` | Trắc nghiệm nhiều lựa chọn (phải chọn đủ mới đúng) | `a`, `correctIndices` |
| `boolean` | Đúng / Sai (`Đúng` / `Sai`) | `k` (`0` = Đúng, `1` = Sai) |
| `text` | Điền đáp án ngắn (so khớp theo danh sách đáp án chấp nhận) | `answers` |
| `subjective` | Tự luận / Viết tay (phụ huynh, Agent hoặc AI chấm điểm) | `modelAnswer`, `rubric` |

## Các trường dữ liệu

| Trường | Bắt buộc | Quy tắc |
|---|---|---|
| `type` | Không | Mặc định `single`; chỉ nhận một trong 5 loại trên |
| `q` | Có | Nội dung câu hỏi, 1–5000 ký tự, không chèn mã HTML |
| `a` | Bắt buộc với `single`, `multiple` | Mảng 2–8 phương án, không được có chuỗi rỗng |
| `k` | Bắt buộc với `single`, `boolean` | Chỉ số đáp án đúng (bắt đầu từ `0`) |
| `correctIndices` | Bắt buộc với `multiple` | Mảng các chỉ số đáp án đúng, ví dụ `[0, 2]` |
| `answers` | Bắt buộc với `text` | Mảng các đáp án chấp nhận được (ít nhất 1); bỏ qua hoa/thường và khoảng trắng đầu/cuối |
| `modelAnswer` | Khuyên dùng với `subjective` | Đáp án mẫu làm căn cứ chấm điểm |
| `rubric` | Khuyên dùng với `subjective` | Thang điểm / tiêu chí chấm điểm |
| `difficulty` | Không | Độ khó 1–5 sao, mặc định 2 sao |
| `tip` | Không | Giải thích hiển thị sau khi trả lời |
| `subject` | Không | Môn học, ví dụ `Toán`, `Tiếng Việt`, `Tiếng Anh`, `Tự nhiên & Xã hội`, `Đạo đức`, `Thực tế` |
| `level` | Không | Khối lớp, ví dụ `Lớp 2`, `Lớp 3`; để trống nếu áp dụng chung |
| `bank` | Không | Tên bộ đề, 1–64 ký tự, mặc định `Bộ đề mặc định` |
| `image` | Không | Link ảnh `https://` / `http://` hoặc `data:image/png;base64,...` (≤ 500 KB) |
| `audio` | Không | Link âm thanh `https://` / `http://` |
| `language` | Không | Ngôn ngữ đọc/nhận diện (để trống theo hệ thống, hoặc `"vi-VN"`, `"en-US"`, `"en-GB"`, v.v.) |
| `id` | Không | Mã định danh câu hỏi; gửi lại cùng `id` sẽ cập nhật câu cũ |

## Ví dụ từng dạng câu hỏi

### Trắc nghiệm một lựa chọn (`single`)

```json
{
  "type": "single",
  "q": "Tính nhẩm: $45 + 27 = ?$",
  "a": ["62", "72", "73", "82"],
  "k": 1,
  "difficulty": 2,
  "tip": "5 + 7 = 12 viết 2 nhớ 1; 4 + 2 + 1 = 7, kết quả là 72.",
  "subject": "Toán",
  "level": "Lớp 2",
  "bank": "Toán Lớp 2"
}
```

### Trắc nghiệm nhiều lựa chọn (`multiple`)

```json
{
  "type": "multiple",
  "q": "Những số nào sau đây là số chẵn?",
  "a": ["12", "15", "24", "31"],
  "correctIndices": [0, 2],
  "difficulty": 2,
  "tip": "Số chẵn có chữ số tận cùng là 0, 2, 4, 6 hoặc 8.",
  "subject": "Toán",
  "level": "Lớp 2"
}
```

### Đúng / Sai (`boolean`)

Không cần khai báo `a`. `k = 0` là Đúng, `k = 1` là Sai.

```json
{
  "type": "boolean",
  "q": "Một giờ có 60 phút.",
  "k": 0,
  "difficulty": 1,
  "tip": "1 giờ bằng đúng 60 phút.",
  "subject": "Toán",
  "level": "Lớp 2"
}
```

### Điền đáp án ngắn (`text`)

```json
{
  "type": "text",
  "q": "Con mèo trong tiếng Anh viết là gì?",
  "answers": ["cat", "Cat"],
  "difficulty": 1,
  "tip": "Cat có nghĩa là con mèo.",
  "subject": "Tiếng Anh",
  "level": "Lớp 2",
  "language": "en-US"
}
```

### Tự luận (`subjective`)

```json
{
  "type": "subjective",
  "q": "Mẹ mua 2 gói bánh hết 30.000 đồng. Mẹ đưa cô bán hàng 50.000 đồng. Hỏi cô bán hàng phải trả lại mẹ bao nhiêu tiền?",
  "modelAnswer": "Cô bán hàng phải trả lại mẹ: 50.000 - 30.000 = 20.000 (đồng).",
  "rubric": "Đúng phép tính 50 điểm, đúng kết quả và đơn vị đồng 50 điểm.",
  "difficulty": 3,
  "subject": "Thực tế",
  "level": "Lớp 2"
}
```

## Công thức LaTeX

Có thể dùng `$...$` (nội dòng) hoặc `$$...$$` (khối riêng) trong câu hỏi, phương án và đáp án. Nhớ thoát ký tự `\` trong JSON, ví dụ `"$\\frac{1}{2}$"`. KaTeX chạy hoàn toàn ngoại tuyến.

## Quy tắc kiểm tra khi nhập (Import)

Nhập dữ liệu theo giao dịch nguyên lô: chỉ cần một câu sai định dạng, toàn bộ lô sẽ được hoàn tác để tránh dữ liệu lỗi.

- Mỗi lần nhập: 1–50.000 câu, kích thước tệp tối đa 20 MB.
- `q` không được rỗng, tối đa 5000 ký tự.
- `single`, `multiple`, `boolean` phải có 2–8 phương án khác rỗng và chỉ số đáp án hợp lệ.
- `text` phải có ít nhất 1 đáp án không rỗng trong `answers`.
- `difficulty` nằm trong khoảng `1..5`; `bank` dài `1..64` ký tự.
- `image` và `audio` phải là URL `http(s)://` (≤ 2048 ký tự); `image` chấp nhận thêm chuỗi base64 `data:image/...`.

## Các cách nhập câu hỏi

- Trong bảng quản trị **Ngân hàng câu hỏi → Nhập**: hỗ trợ **JSON, Word (`.docx`), PDF văn bản, TXT** (phân tích trực tiếp trên trình duyệt phụ huynh và xem trước trước khi lưu).
- Qua LAN API bằng Agent: `POST /api/questions` với thân `{"items": [...]}` (xem [API đề bài & chấm điểm](./ai-api.md)).
