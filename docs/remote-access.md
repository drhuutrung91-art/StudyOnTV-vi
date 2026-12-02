# Quản lý TV từ xa (Khi không ở nhà)

Mặc định, bảng quản trị phụ huynh chỉ mở trong mạng Wi-Fi gia đình tại `http://<IP-TV>:8099/` (xem [Hướng dẫn cài đặt](./install.md#địa-chỉ-bảng-quản-trị-phụ-huynh)). Khi đi làm hoặc công tác, bạn không thể truy cập trực tiếp địa chỉ LAN này từ bên ngoài.

Tài liệu này giới thiệu ba giải pháp kết nối an toàn từ xa: **Tailscale**, **Lucky** và **frp**. Cả ba đều chỉ tạo đường truyền mạng; mật khẩu quản lý của bảng điều khiển vẫn được kiểm tra bình thường.

## Lưu ý bảo mật trước khi cài đặt

1. **Cố định IP của TV trong router**: Tạo DHCP Reservation để TV luôn nhận cùng một IP nội bộ sau khi khởi động lại.
2. **Đặt mật khẩu quản lý đủ mạnh**: Bảng quản trị không giới hạn IP truy cập trên cổng `8099` nên mật khẩu là lớp bảo vệ duy nhất (tối thiểu 12 ký tự; nhập sai 5 lần liên tiếp sẽ khóa tạm 1 phút).
3. **Không mở cổng `8099` trực tiếp (Port Forwarding) trên router ra Internet**: Rất dễ bị quét và dò mật khẩu tự động, đồng thời dữ liệu HTTP không mã hóa sẽ bị lộ trên mạng công cộng.

## Phương án 1: Tailscale (Khuyên dùng)

Tailscale dùng WireGuard tạo mạng LAN ảo được mã hóa đầu-cuối giữa điện thoại và TV mà **không cần IP tĩnh công cộng** và **không cần mở cổng trên router**. Gói miễn phí cho cá nhân đủ dùng cho cả gia đình.

1. Đăng ký tài khoản tại <https://login.tailscale.com/>.
2. Cài Tailscale trên điện thoại phụ huynh và đăng nhập cùng tài khoản.
3. Cài Tailscale lên Android TV (tải từ kho ứng dụng TV hoặc cài APK `com.tailscale.ipn` qua USB/ADB), mở **Connect** và đăng nhập qua mã xác nhận trên điện thoại.
4. Trong trang quản trị Tailscale, ghi lại địa chỉ `100.x.y.z` của TV và nên chọn **Disable key expiry** cho TV để tránh bị đăng xuất định kỳ.
5. Khi ra ngoài, bật Tailscale trên điện thoại và mở `http://100.x.y.z:8099/` trên trình duyệt.

> Lưu ý: Nhớ đưa Tailscale vào danh sách cho phép chạy nền/tự khởi động trên TV để không bị firmware đóng tiến trình.

## Phương án 2: Reverse Proxy (Lucky / Caddy / Nginx với IPv6 hoặc IP công cộng)

Nếu mạng gia đình có IPv4 công cộng hoặc IPv6 và bạn có tên miền riêng, có thể dùng reverse proxy (như Lucky hoặc Caddy) để bọc HTTPS (`https://tv.tenmien.com`) trỏ về `http://<IP-TV>:8099`. Luôn bật chứng chỉ TLS (Let's Encrypt) để bảo vệ mật khẩu và token.

## Phương án 3: frp (Có máy chủ VPS riêng)

Nếu có VPS công cộng, chạy `frps` trên VPS (bật `transport.tls.force = true` và `auth.token` mạnh) và chạy `frpc` trên một thiết bị luôn bật trong nhà (NAS, Raspberry Pi, router OpenWrt) để chuyển tiếp tới `<IP-TV>:8099`, đồng thời bọc thêm Caddy/Nginx HTTPS trên VPS thay vì mở trực tiếp cổng HTTP ra ngoài.

## Khắc phục khi không kết nối được

Trước hết kiểm tra `http://<IP-TV>:8099/` ngay trong mạng Wi-Fi tại nhà:

- **Mở được ở nhà**: Bảng quản trị bình thường, kiểm tra cấu hình Tailscale/Proxy/frp.
- **Không mở được ở nhà**: Kiểm tra TV có đang bật nguồn hay không, IP của TV có bị đổi không, hoặc xem trạng thái dịch vụ trong app trên TV.

Xem thêm [Hướng dẫn cài đặt](./install.md) và [Kết nối Home Assistant](./home-assistant.md).
