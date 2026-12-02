# Tự động hóa gia đình (Home Assistant, Node-RED, Script)

Cấp cho Home Assistant, Node-RED hoặc script nội bộ một **Integration Token** riêng để đọc trạng thái học tập hoặc tạm mở khóa / khóa thiết bị từ xa trong mạng LAN. Token này tách biệt hoàn toàn với mật khẩu quản trị phụ huynh và có thể thu hồi bất kỳ lúc nào.

## Cách bật

1. Mở bảng quản trị phụ huynh → **Cài đặt → Tự động hóa gia đình**.
2. Chọn quyền cho token: **Chỉ đọc** (trạng thái học, thông tin thiết bị) và/hoặc **Điều khiển** (mở khóa, khóa, cộng/trừ phút).
3. Bấm **Tạo token** và lưu token (chỉ hiển thị một lần) vào `secrets.yaml` hoặc trình quản lý bí mật.
4. Giữ công tắc **Bật API tích hợp** ở trạng thái bật.

## Quy cách gọi API

- Chỉ chấp nhận kết nối trong mạng LAN trên cùng cổng với bảng quản trị (mặc định `8099`).
- Header xác thực: `Authorization: Bearer <token>`.
- Giới hạn tần suất: tối đa 240 yêu cầu/phút (vượt quá trả về `429`).
- Trên thiết bị chỉ lưu hàm băm SHA-256 của token, không lưu bản rõ.

## Các endpoint chính

| Phương thức | Đường dẫn | Quyền | Mô tả |
|---|---|---|---|
| `GET` | `/api/state` | Chỉ đọc | Quy tắc, thống kê hôm nay, trạng thái học tập |
| `GET` | `/api/device` | Chỉ đọc | Tên thiết bị, phiên bản, trạng thái tự khởi động |
| `POST` | `/api/remote` | Điều khiển | `unlock` / `lock` / `cancel` / `indefinite` / `credit` |

Ví dụ thân yêu cầu `POST /api/remote`:

```json
{"action": "unlock", "minutes": 30}
```

- `unlock`: Mở khóa tạm thời `1–1440` phút không trừ số dư; hoặc `{"action": "unlock", "untilShutdown": true}` để mở khóa tới lần tắt máy/nghỉ chờ tiếp theo.
- `lock`: Khóa ngay lập tức (`minutes: 0` để khóa cho tới khi hủy thủ công, tối đa 7 ngày).
- `cancel`: Hủy trạng thái mở khóa tạm thời hoặc khóa hiện tại.
- `indefinite`: Tạm tắt giám sát vô thời hạn cho đến khi bật lại.
- `credit`: Cộng hoặc trừ nhanh `-480..480` phút vào số dư hôm nay (khác `0`, không làm thay đổi quy tắc mặc định các ngày sau).

## Mã trạng thái thường gặp

| Mã HTTP | Ý nghĩa |
|---|---|
| `401` | Thiếu token, sai token hoặc token đã bị thu hồi |
| `403` | Token hợp lệ nhưng không có quyền (ví dụ token Chỉ đọc gọi `POST /api/remote`) |
| `429` | Vượt quá giới hạn tần suất gọi API |
