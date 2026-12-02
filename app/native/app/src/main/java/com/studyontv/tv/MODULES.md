# Trách nhiệm các mô-đun

Toàn bộ mã nguồn Kotlin đều nằm chung trong package `com.studyontv.tv` và được phân tách trách nhiệm theo tên tệp. Khi thêm tệp mới, vui lòng phân loại vào một trong các nhóm bên dưới và bổ sung một dòng tương ứng vào tài liệu này.

## Luồng điều khiển cốt lõi

| Tệp | Trách nhiệm |
|---|---|
| `GateService.kt` / `GateMonitorLoop.kt` / `GateNotifications.kt` / `GateScreenState.kt` | Foreground service, vòng lặp kiểm soát theo từng giây (tick), thông báo foreground cùng cơ chế dự phòng quyền, broadcast bật/tắt màn hình và snapshot chẩn đoán |
| `GatePresentation.kt` / `OverlayAccess.kt` / `GateTickState.kt` | Máy trạng thái cho chiến lược popup/tắt tiếng/lùi thời gian (backoff), dò quyền lớp phủ 3 tầng, snapshot trạng thái thực tế của một tick |
| `GateOverlay.kt` / `GateOverlayInput.kt` / `CountdownOverlay.kt` / `GateActivity.kt` | Lớp phủ kiểm soát cùng ô nhập nội tuyến, huy hiệu thời gian còn lại ở góc trên bên phải, trang học tập toàn màn hình |
| `LearningEngine.kt` / `LearningSchedule.kt` / `LearningDayPolicy.kt` / `LearningRemoteOverride.kt` / `LearningExtraFlow.kt` / `LearningAnswerMatch.kt` / `LearningRoundPicker.kt` / `LearningQuizStart.kt` / `LearningQuizAnswer.kt` | Đầu mối điều phối trả lời câu hỏi, lịch học theo tuần/khung giờ học trực tuyến, hạn mức qua ngày mới và đồng bộ giờ, ghi đè từ xa và mở khóa tắt máy, kho luyện thêm câu sai, chuẩn hóa chấm điểm, rút câu hỏi và tổng kết làm bài/chấm bài |
| `LearningNavigation.kt` | Snapshot chính sách thoát trang học, lọc phím điều hướng trên remote và thông báo khi không khả dụng |
| `TimePolicy.kt` / `DeviceClock.kt` | Kiểm tra khung giờ được phép dùng, ranh giới "hôm nay" (hỗ trợ múi giờ do phụ huynh chỉ định) |
| `WatchGap.kt` | Tính bù thời gian xem bị sót khi tiến trình bị firmware dọn dẹp (heartbeat + đồng hồ uptime, không tính deep sleep) |
| `WatchWhitelist.kt` | Kiểm tra và phân tích danh sách ứng dụng miễn tính giờ (trình bảo vệ màn hình / học trực tuyến) |
| `LocalStore.kt` / `StoreSchema.kt` / `StoreMedia.kt` / `StoreChildren.kt` / `StoreConfig.kt` / `StoreQuestionScope.kt` / `StoreQuestionQuery.kt` / `StoreQuestionWrite.kt` / `StoreWrongAndExtra.kt` / `StoreSpacedRepetition.kt` / `StoreAnalytics.kt` / `StoreStats.kt` / `StoreBackupSanitizer.kt` / `StoreBackupExport.kt` / `StoreBackupRestore.kt` | Lõi SQLite và tầng truy cập dữ liệu theo từng miền (tạo bảng & migration, di chuyển media, đa tài khoản trẻ, cấu hình, truy vấn/ghi ngân hàng câu hỏi/câu sai và luyện thêm, ôn tập ngắt quãng SM-2, thống kê và tình hình học tập, sao lưu toàn máy và đồng bộ nhiều thiết bị) |
| `MediaStore.kt` | Lưu trữ cục bộ ảnh minh họa câu hỏi và bài viết tay, chống trùng lặp SHA-256 và dọn tệp mồ côi |
| `QuestionOptions.kt` | Xáo trộn đồng bộ các lựa chọn và ảnh đi kèm lựa chọn cũng như ánh xạ đáp án |

## Mạng và xác thực

| Tệp | Trách nhiệm |
|---|---|
| `LanServer.kt` / `LanAccessPolicy.kt` / `LanStaticAssets.kt` / `LanDeviceRoutes.kt` / `LanQuizRoutes.kt` / `LanQuestionRoutes.kt` / `LanSettingsRoutes.kt` / `LanBackupRoutes.kt` | Máy chủ HTTP mạng LAN (không phụ thuộc thư viện ngoài), CORS và xác thực 3 loại token, bộ nhớ đệm tài nguyên tĩnh và các route nghiệp vụ theo miền |
| `Router.kt` | Bảng định tuyến: phương thức + đường dẫn -> trình xử lý, ưu tiên đường dẫn chính xác, hỗ trợ định tuyến theo tiền tố |
| `AdminAuth.kt` | Mật khẩu quản trị của phụ huynh, phiên đăng nhập và xác thực tạm thời |
| `IntegrationAuth.kt` | Token và phân quyền riêng cho tích hợp bên ngoài như Home Assistant |
| `DeviceBridge.kt` | Cầu nối giữa thiết bị và bảng điều khiển phụ huynh (mở cài đặt hệ thống, v.v.) |
| `BankMarket.kt` / `BankAutomation.kt` | Chợ ngân hàng câu hỏi trực tuyến, tự động đồng bộ ngân hàng câu hỏi |

## Âm thanh và chặn ứng dụng

| Tệp | Trách nhiệm |
|---|---|
| `MediaPause.kt` | Tạm dừng / tắt tiếng phát lại của các ứng dụng khác |
| `AudioController.kt` | Tắt tiếng đồng bộ với popup: nếu popup chưa thực sự hiển thị thì bỏ tắt tiếng (#110) |
| `SystemSettingsGuard.kt` | Nhận diện ứng dụng cài đặt hệ thống, cửa sổ cho phép tạm thời sau khi phụ huynh xác thực |
| `WatchAccessibilityService.kt` | Lớp phủ Trợ năng (Accessibility) và nhận biết ứng dụng đang chạy ở tiền cảnh |
| `Foreground.kt` | Xác định tên gói / Activity hiện đang ở tiền cảnh (tránh chính ứng dụng này) |

## Giao diện và điểm vào

| Tệp | Trách nhiệm |
|---|---|
| `MainActivity.kt` / `WebShell.kt` | Giao diện chính và khung chứa WebView |
| `ParentActivity.kt` / `OnboardingActivity.kt` | Cài đặt phụ huynh, hướng dẫn lần đầu |
| `EducationalVideoActivity.kt` / `VideoLessons.kt` | Học qua video giáo dục công ích |
| `TvUi.kt` / `FreshUi.kt` | Logic focus của remote điều khiển, làm mới giao diện |
| `DesktopMode.kt` / `LauncherIcon.kt` | Đặt làm màn hình chính TV, ẩn biểu tượng ứng dụng |
| `UpdateActivity.kt` / `UpdateInstallReceiver.kt` / `Updater.kt` / `UpdateDownload.kt` / `ApkInstaller.kt` / `ApkProvider.kt` | Tự cập nhật ứng dụng, kiểm tra tải về và cài đặt |
| `Pgyer.kt` | Stub đã tắt (ngừng sử dụng nguồn phát hành Pgyer trong bản nội địa hóa) |

## Mô-đun chức năng

| Tệp | Trách nhiệm |
|---|---|
| `SpeechReader.kt` / `SpeechSettings.kt` / `CloudSpeechProviders.kt` / `SpeechAudioPlayer.kt` / `EdgeTts.kt` / `EdgeTtsProtocol.kt` / `VoiceCapture.kt` | Điều phối đọc TTS, khóa cấu hình, tổng hợp giọng nói đám mây và phát âm thanh, giao thức đọc trực tuyến Microsoft Edge và trả lời bằng giọng nói |
| `TtsProbe.kt` | Dò engine giọng nói cục bộ: kiểm tra có engine hay không, có thiếu gói ngôn ngữ không để bảng điều khiển tự kiểm tra (#128) |
| `GradingService.kt` / `GradingClient.kt` | Chấm bài và tạo câu hỏi bằng AI, HTTP client tương thích OpenAI và bộ phân tích phản hồi |
| `HolidayService.kt` | Đồng bộ lịch ngày lễ |
| `KeepAlive.kt` / `Watchdog.kt` / `RevivalListener.kt` / `ProcessHealth.kt` / `BootReceiver.kt` / `GuardSync.kt` | Giữ tiến trình sống, tự khởi động cùng hệ thống, hồi sinh sau khi bị hệ thống dọn dẹp |
| `UninstallGuard.kt` | Chống gỡ cài đặt (Quản trị viên thiết bị) |
| `Playback.kt` / `PlaybackTraffic.kt` | Trạng thái phát lại và hỗ trợ phán đoán qua lưu lượng mạng |
| `Prefs.kt` / `DeviceRuntime.kt` / `SeedAssets.kt` | Thiết lập tùy chọn, singleton runtime, ngân hàng câu hỏi tích hợp sẵn |
| `Diag.kt` / `CrashDetector.kt` / `BuglyInit.kt` | Nhật ký chẩn đoán, phát hiện lỗi sập ứng dụng (`BuglyInit.kt` là stub đã tắt trong bản nội địa hóa) |
| `RemoteKeys.kt` / `AnswerInput.kt` | Phím bấm remote và nhập liệu trả lời câu hỏi |

> Nếu sau này cần di chuyển thực sự sang các package con (`data/`, `service/`, `ui/`), sẽ phải sửa đồng bộ `android:name` trong `AndroidManifest.xml`; khuyến nghị thực hiện trong một phiên bản riêng.
