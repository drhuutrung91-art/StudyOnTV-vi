## Tóm tắt ngắn gọn (ELI5)

<!-- Mô tả ngắn gọn 1–2 câu sự thay đổi dưới góc nhìn của phụ huynh / người dùng -->

## Nội dung thay đổi & Cơ chế

<!-- Nêu rõ đã sửa gì và lý do chọn phương án này -->

## Issue liên quan

<!-- Điền closes #<số-issue> nếu có -->
closes #

## Minh họa giao diện (bắt buộc nếu có thay đổi UI / tương tác)

<!-- Đính kèm ảnh Before / After hoặc ghi `N/A (lý do)` nếu không sửa giao diện -->

## Kiểm thử & Xác minh

- [ ] TV (điều khiển từ xa / Android TV)
- [ ] Điện thoại / Máy tính bảng (cảm ứng)
- [ ] Bảng quản trị phụ huynh (`parent-ui` hoặc ứng dụng Phụ huynh)
- [ ] `cd parent-ui && npm test` đã pass (gồm TypeScript check và `repo-guard`)
- [ ] Android unit tests / instrumented tests đã pass (nếu chạm `app/native/`)

**Thiết bị kiểm thử / Phiên bản Android / Ghi chú**:

## Tác động hiệu năng

<!-- Có tăng tần suất polling, đọc/ghi ổ đĩa, thời gian xử lý main thread hay dung lượng APK không? -->
Không đáng kể, vì

## Rủi ro & Khả năng hoàn tác

<!-- Ảnh hưởng tới dữ liệu cũ, TV Android cũ, bản Offline Local-Only, LAN HTTP không? Có thể revert trực tiếp không? -->
**Mức độ rủi ro**: Thấp / Trung bình / Cao

## Danh sách tự kiểm tra trước khi gửi

- [ ] Thay đổi tập trung một chủ đề, không kèm tệp build tạo sinh (`admin/`, `assets/`, `*.apk`)
- [ ] Nếu sửa `app/web/`: giữ chuẩn ES5, không thêm phụ thuộc ngoài
- [ ] Nếu sửa Kotlin: giữ tối giản phụ thuộc ngoài; route mới đã đăng ký trong `LanServer.registerRoutes()`
- [ ] Nếu sửa mạng / quyền riêng tư / lưu trữ: tương thích bản Offline Local-Only (`-PlocalOnly=true`) và ẩn dữ liệu nhạy cảm
