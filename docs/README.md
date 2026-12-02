# docs/

Tài liệu hướng dẫn và tài nguyên minh họa cho **StudyOnTV-vi** (`Học Trước Xem Sau`).

| Tệp | Mô tả |
|---|---|
| `how-it-works.png` | Sơ đồ cơ chế hoạt động (độ phân giải 2x) |
| `how-it-works.svg` | Tệp vector nguồn của sơ đồ |

## Tạo lại sơ đồ

```bash
node scripts/gen-how-it-works.mjs
```

Script dùng Node thuần: tạo SVG từ mảng `steps` đầu tệp, chụp bằng Chrome headless và nén PNG 2x qua Python + Pillow.

## Danh sách tài liệu

- [Hướng dẫn cài đặt](./install.md)
- [Quy tắc chơi](./gameplay.md)
- [Định dạng câu hỏi](./question-format.md)
- [API đề bài và chấm điểm (LAN)](./ai-api.md)
- [Tài liệu OpenAPI / Swagger (LAN API)](./api.html)
- [Tính năng nâng cao](./feature-requests.md)
- [Quản lý TV từ xa (Tailscale / Lucky / frp)](./remote-access.md)
- [Tương thích thiết bị](./device-compat.md)
- [Hỗ trợ nền tảng](./platform-support.md)
- [Tự động hóa gia đình](./integration.md)
- [Kết nối Home Assistant](./home-assistant.md)
- [Khôi phục dịch vụ nền](./background-recovery.md)
- [Thống kê & Analytics](./analytics.md)
- [Hướng dẫn đóng góp](../CONTRIBUTING.md)
