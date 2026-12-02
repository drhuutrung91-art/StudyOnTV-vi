# Thống kê & Analytics (Google Analytics 4 + Microsoft Clarity)

Mã cấu hình chỉ nằm trong hai tệp (chỉnh sửa để kích hoạt nếu tự triển khai):

- Giao diện học trên thiết bị: `app/web/assets/js/analytics.js`
- Giao diện quản trị phụ huynh: `admin/assets/analytics.js`

```js
var CONFIG = {
  ga4Id: 'G-XXXXXXXXXX',   // Measurement ID của GA4
  clarityId: 'abcdefghij', // Project ID của Clarity
  enabled: true,
  debug: false             // true: chỉ ghi log console, không gửi ra ngoài
};
```

Khi vẫn giữ giá trị mặc định giữ chỗ (`XXXX` / `abcdef`), script sẽ **không tải bất kỳ mã bên thứ ba nào** và không phát sinh kết nối mạng. (Trong bản dựng Offline Local-Only, WebView cũng chặn toàn bộ yêu cầu Internet công cộng.)

## Danh sách sự kiện

| Sự kiện | Thời điểm kích hoạt | Tham số |
|---|---|---|
| `page_view` | Tải trang | `page`, `title`, `ua_mobile` |
| `connect_attempt` | Phụ huynh bấm Kết nối | `host` |
| `connect_success` | Kết nối thiết bị thành công | `host` |
| `connect_fail` | Kết nối thất bại | `reason` |
| `rule_save_success` | Lưu quy tắc thành công | Trường quy tắc |
| `rule_save_fail` | Lưu quy tắc thất bại | — |
| `quiz_start` | Bắt đầu một vòng câu hỏi | `level` |
| `quiz_pass` | Đạt yêu cầu và mở khóa thời gian | `correct`, `total`, `minutes` |
| `quiz_fail` | Chưa đạt yêu cầu | `correct`, `total` |
| `lock_view` | Hiện màn hình khóa | `reason` |
| `study_click` | Trẻ chọn "Vào học ngay" | — |
| `question_add` | Thêm câu hỏi mới | — |
| `question_import` | Nhập ngân hàng câu hỏi | `count` |
| `question_export` | Xuất ngân hàng câu hỏi | `count` |
| `question_delete` | Xóa câu hỏi | — |
| `js_error` | Lỗi JavaScript phía giao diện | `message` (cắt 120 ký tự) |

Cơ chế thống kê chỉ ghi nhận hành vi ẩn danh, **không bao giờ gửi nội dung câu hỏi hay thông tin cá nhân của trẻ**.
