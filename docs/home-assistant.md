# Kết nối với Home Assistant

**StudyOnTV-vi** quản lý ở **tầng nội dung**: muốn xem giải trí trên Android TV thì phải làm bài tập trước. **Home Assistant (HA)** quản lý ở **tầng thiết bị**: chuyển cổng HDMI, giới hạn âm lượng, tắt TV theo giờ ngủ.

Hai hệ thống phối hợp bổ trợ nhau, nhưng **không nên cùng trừ thời lượng xem cùng một lúc**.

```text
┌─────────────────────────┐       HTTP 8099 (LAN)      ┌─────────────────────────┐
│ Android TV / Tablet     │ ◄────────────────────────► │ Home Assistant          │
│ App StudyOnTV-vi        │   /api/state, /api/remote  │ Dashboard / Tự động hóa │
└─────────────────────────┘                            └────────────┬────────────┘
                                                                    │ ADB / Tích hợp TV
                                                                    ▼
                                                       Khóa HDMI / Âm lượng / Tắt nguồn
```

## Tích hợp tùy chỉnh có sẵn (Custom Component)

Kho mã nguồn cung cấp sẵn tích hợp Home Assistant tại `integrations/home-assistant/custom_components/studyontv/` (xem hướng dẫn chi tiết trong [integrations/home-assistant/README.md](../integrations/home-assistant/README.md)):

1. Trong bảng quản trị phụ huynh → **Cài đặt → Tự động hóa gia đình**, tạo một Integration Token (`sotv_...`) với quyền **Chỉ đọc** (và **Điều khiển** nếu muốn bấm nút mở/khóa từ HA).
2. Cài custom component vào Home Assistant và cấu hình qua giao diện UI bằng IP thiết bị + token vừa tạo.
3. Nếu bật quyền Điều khiển, HA có sẵn 5 nút điều khiển nhanh gọi `POST /api/remote`:
   - Mở khóa tạm 30 phút (`unlock`, `minutes=30`)
   - Khóa ngay (`lock`, `minutes=0`)
   - Khôi phục theo quy tắc (`cancel`)
   - Thưởng 10 phút (`credit`, `minutes=10`)
   - Trừ 10 phút (`credit`, `minutes=-10`)

## Hoặc cấu hình REST Sensor thủ công

```yaml
# secrets.yaml
studyontv_token: "Bearer sotv_xxxxxxxxxxxxxxxx"
```

```yaml
# configuration.yaml
sensor:
  - platform: rest
    name: StudyOnTV Remaining
    unique_id: studyontv_remaining
    resource: http://<IP-TV>:8099/api/state
    headers:
      Authorization: !secret studyontv_token
    value_template: "{{ (value_json.learning.remainingSeconds / 60) | round(0) }}"
    unit_of_measurement: min
    scan_interval: 120
    json_attributes:
      - learning
      - today
```

## Lưu ý khi vận hành

- Không đặt `scan_interval` quá ngắn (nên để `60–300` giây) để tránh tải thừa cho TV cấu hình thấp.
- Chỉ dùng trong mạng LAN tin cậy (hoặc qua Tailscale), không mở cổng `8099` trực tiếp ra Internet.
- Nếu cùng lúc kết nối cả tích hợp Android TV ADB của HA và `adb shell` từ máy tính, TV chỉ giữ một phiên ADB tại một thời điểm và có thể đá phiên còn lại.
