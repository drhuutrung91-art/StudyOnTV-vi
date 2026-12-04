package com.studyontv.tv

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import org.json.JSONArray
import org.json.JSONObject

/** Không phụ thuộc thư viện kiểm thử bên thứ ba; chỉ dùng cơ sở dữ liệu độc lập, không sửa bộ đề của gia đình. */
class RegressionInstrumentation : Instrumentation() {
    private var clockQuota = false
    private var probe = false
    private var video = false
    private var children = false
    private var levels = false
    private var launcher = false
    private var home = false
    private var homeUi = false
    private var freeQuotaGate = false
    private var st60x = false
    private var remoteOverride = false
    private var wrongAnswerNext = false
    private var officialBank = false
    private var videoUrl = ""
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        clockQuota = arguments?.getString("clockQuota") == "1"
        probe = arguments?.getString("probe") == "1"
        video = arguments?.getString("video") == "1"
        children = arguments?.getString("children") == "1"
        levels = arguments?.getString("levels") == "1"
        launcher = arguments?.getString("launcher") == "1"
        home = arguments?.getString("home") == "1"
        homeUi = arguments?.getString("homeUi") == "1"
        freeQuotaGate = arguments?.getString("freeQuotaGate") == "1"
        st60x = arguments?.getString("st60x") == "1"
        remoteOverride = arguments?.getString("remoteOverride") == "1"
        wrongAnswerNext = arguments?.getString("wrongAnswerNext") == "1"
        officialBank = arguments?.getString("officialBank") == "1"
        videoUrl = arguments?.getString("url") ?: ""
        start()
    }

    override fun onStart() {
        val results = Bundle()
        if (officialBank) {
            try {
                OfficialBankRegression.run(targetContext)
                results.putString("stream", "PASS: 官方题库稳定 ID、旧副本合并、多孩子进度、引用迁移、暂停状态与失败回滚\n")
                finish(Activity.RESULT_OK, results)
            } catch (e: Throwable) {
                results.putString("stream", android.util.Log.getStackTraceString(e))
                finish(Activity.RESULT_CANCELED, results)
            }
            return
        }
        if (clockQuota) {
            try {
                FeatureRegression.clockQuota(targetContext)
                results.putString("stream", "PASS: Khoảng cách thời lượng miễn phí, đồng bộ giờ mạng, lùi ngày, quyết toán qua nửa đêm và gộp sao lưu\n")
                finish(Activity.RESULT_OK, results)
            } catch (e: Throwable) {
                results.putString("stream", android.util.Log.getStackTraceString(e))
                finish(Activity.RESULT_CANCELED, results)
            }
            return
        }
        if (st60x) {
            try {
                results.putString("stream", St60xApiRegression.run(targetContext) + "\n")
                finish(Activity.RESULT_OK, results)
            } catch (e: Throwable) {
                results.putString("stream", android.util.Log.getStackTraceString(e))
                finish(Activity.RESULT_CANCELED, results)
            }
            return
        }
        if (home || homeUi || freeQuotaGate || remoteOverride || wrongAnswerNext) {
            try {
                val output = when {
                    wrongAnswerNext -> {
                        WrongAnswerNextRegression.run(targetContext)
                        "PASS: Đổi câu khi trả lời sai, phạm vi và lọc trùng, khôi phục giải thích, thưởng tính điểm, luyện thêm và cách ly theo bé\n"
                    }
                    remoteOverride -> {
                        RemoteOverrideRegression.run(targetContext)
                        "PASS: Mở khóa đến lần tắt máy này, chế độ chờ và khởi tạo lại ứng dụng, không trừ số dư, khôi phục khi mất điện/khởi động lại, cách ly theo bé, khôi phục quy tắc khi không nhận diện được lần khởi động, hủy thủ công và thao tác hẹn giờ cũ\n"
                    }
                    freeQuotaGate -> HomeNavigationUiRegression.freeQuotaGate(this)
                    homeUi -> HomeNavigationUiRegression.run(this)
                    else -> {
                        HomeNavigationRegression.run(targetContext)
                        "PASS: Home/App Switch sequences, changed-downTime chords with Back/DPAD/volume and recovery, navigation snapshots, config/credit/child/answer publication and expiry\n"
                    }
                }
                results.putString("stream", output)
                finish(Activity.RESULT_OK, results)
            } catch (e: Throwable) {
                results.putString("stream", android.util.Log.getStackTraceString(e))
                finish(Activity.RESULT_CANCELED, results)
            }
            return
        }
        if (levels) {
            FeatureRegression.levelSelection(targetContext)
            results.putString("stream", "PASS: Chọn khối lớp (tự động bắt đầu khi chỉ có 1 khối, chọn khi nhiều khối, lọc phạm vi, câu hỏi tạm dừng, bộ đề trống, giữ nguyên khối lớp khi nhiệm vụ đang diễn ra)\n")
            finish(Activity.RESULT_OK, results)
            return
        }
        if (probe) {
            results.putString("stream", BugProbe.run(targetContext))
            finish(Activity.RESULT_OK, results)
            return
        }
        if (children) {
            results.putString("stream", ChildrenProbe.run(targetContext))
            finish(Activity.RESULT_OK, results)
            return
        }
        // Riêng mục ẩn biểu tượng màn hình chính: -e launcher 1
        if (launcher) {
            results.putString("stream", try {
                FeatureRegression.launcher(targetContext)
                "PASS: Ẩn biểu tượng màn hình chính (bật/tắt alias, lối vào màn hình chính, MainActivity không bị ảnh hưởng)\n"
            } catch (e: Throwable) {
                android.util.Log.getStackTraceString(e)
            })
            finish(Activity.RESULT_OK, results)
            return
        }
        // Kiểm tra nhanh phát video giáo dục công ích: -e video 1 -e url <liên kết mp4 trực tiếp truy cập được>
        if (video) {
            results.putString("stream", VideoProbe.run(targetContext, videoUrl))
            finish(Activity.RESULT_OK, results)
            return
        }
        val database = "issue-regression.db"
        targetContext.deleteDatabase(database)
        val store = LocalStore(targetContext, database)
        try {
            val engine = LearningEngine(store)
            engine.saveConfig(JSONObject().put("dailyMinutes", 40).put("dailyFreeMinutes", 3))
            repeat(12) { engine.consume(5000) }
            check(engine.status().getLong("freeQuotaSeconds") == 120L)
            engine.saveConfig(JSONObject().put("dailyFreeMinutes", 15))
            check(engine.status().getLong("freeQuotaSeconds") == 840L) { "#83: Sau khi tăng thời lượng miễn phí phải giữ lại 1 phút đã dùng" }
            engine.saveConfig(JSONObject().put("dailyFreeMinutes", 15))
            check(engine.status().getLong("freeQuotaSeconds") == 840L) { "Lưu lặp lại không được cấp bù thời lượng miễn phí" }
            engine.saveConfig(JSONObject().put("dailyFreeMinutes", 2))
            check(engine.status().getLong("freeQuotaSeconds") == 60L)
            engine.saveConfig(JSONObject().put("dailyFreeMinutes", 0))
            check(engine.status().getLong("freeQuotaSeconds") == 0L)
            // Chỉnh về 0 rồi chỉnh lại không được phát lại 1 phút đã dùng hết
            engine.saveConfig(JSONObject().put("dailyFreeMinutes", 15))
            check(engine.status().getLong("freeQuotaSeconds") == 840L) { "Chỉnh từ 0 về 15 không được cấp bù 1 phút đã dùng" }
            engine.saveConfig(JSONObject().put("dailyFreeMinutes", 0))
            try {
                engine.saveConfig(JSONObject().put("dailyFreeMinutes", 121))
                error("Thời lượng miễn phí vượt giới hạn không được phép lưu")
            } catch (_: IllegalArgumentException) { }
            check(store.config().getInt("dailyFreeMinutes") == 0)

            engine.saveConfig(JSONObject().put("dailyMinutes", 1).put("dailyFreeMinutes", 5))
            check(engine.status().getString("reason") == "quota") { "Thời lượng miễn phí không thể vượt quá giới hạn hằng ngày" }
            val before = engine.status().getDouble("usedMinutes")
            engine.consume(5000)
            check(engine.status().getDouble("usedMinutes") == before)
            engine.saveConfig(JSONObject().put("dailyMinutes", 40).put("allDay", false)
                .put("weekSlots", JSONArray(List(7) { "0".repeat(48) })))
            check(engine.status().getString("reason") == "schedule") { "Thời lượng miễn phí không thể vượt qua khung giờ khả dụng" }
            engine.consume(5000)
            check(engine.status().getDouble("usedMinutes") == before)
            store.set("usage_day", "0")
            engine.status()
            check(engine.status().getLong("freeQuotaSeconds") == 300L) { "Sang ngày mới phải khôi phục hạn mức miễn phí đã cấu hình" }

            val single = JSONObject("""{"id":"s","q":"test","type":"single","a":["A","B","C","D"],"k":2}""")
            val multiple = JSONObject("""{"id":"m","q":"test","type":"multiple","a":["A","B","C","D"],"correctIndices":[0,3]}""")
            repeat(100) {
                val s = QuestionOptions.shuffled(single)
                check(s.getJSONArray("a").getString(s.getInt("k")) == "C")
                val m = QuestionOptions.shuffled(multiple)
                val indices = m.getJSONArray("correctIndices")
                check((0 until indices.length()).map { m.getJSONArray("a").getString(indices.getInt(it)) }.toSet() == setOf("A", "D"))
                check(s.getJSONArray("a").length() == 4 && m.getJSONArray("a").length() == 4)
            }
            check(single.getInt("k") == 2 && single.getJSONArray("a").getString(0) == "A")
            val bool = JSONObject("""{"type":"boolean","a":["Đúng","Sai"],"k":0}""")
            check(QuestionOptions.shuffled(bool).toString() == bool.toString())
            store.upsertQuestion(single)
            store.upsertQuestion(multiple.put("enabled", false))
            store.recordProgress("s", 4)
            check(store.clearQuestions() == 2) { "#60: Xóa toàn bộ phải bao gồm cả câu hỏi đang tạm dừng" }
            check(store.questions(enabledOnly = false).length() == 0)
            check(store.repetitionStats().getInt("studied") == 0)
            check(store.clearQuestions() == 0)

            Foreground.clearExternal()
            Foreground.update("com.jamdeo.tv.vod", "com.ju.main.launcher.LauncherActivity")
            check(Foreground.currentClass("com.jamdeo.tv.vod") == "com.ju.main.launcher.LauncherActivity")
            Foreground.update("com.jamdeo.tv.vod", "com.jamdeo.tv.vod.loader.a.ActivityN1NRNTSLS4")
            check(Foreground.currentClass("com.jamdeo.tv.vod") == "com.jamdeo.tv.vod.loader.a.ActivityN1NRNTSLS4")
            Foreground.update("com.ktcp.video", "com.ktcp.video.HomeActivity")
            check(Foreground.currentClass("com.jamdeo.tv.vod") == null) { "Không được gán tên lớp của ứng dụng khác cho gói màn hình chính" }
            Foreground.clearExternal()
            check(Foreground.currentClass("com.ktcp.video") == null)

            AiTtsRegression.run(targetContext)
            BugFixRegression.run(targetContext)
            FeatureRegression.run(targetContext)
            GatePresentationRegression.run(targetContext)
            VendorFixRegression.run(targetContext)
            TimePointsRegression.run(targetContext)
            RemoteOverrideRegression.run(targetContext)
            results.putString("stream", "PASS: Hồi quy tính năng mới (cộng/trừ giờ, hạn mức bật máy, nghỉ ngơi bền vững, khối lớp, chế độ đơn giản, dừng xem giải thích, thống kê, nhiều bộ đề, cài đặt khóa API) và hồi quy hiện có; điều chỉnh tức thời hạn mức miễn phí, lưu lặp lại, giới hạn trên/dưới, khung giờ, sang ngày mới; ánh xạ đáp án trắc nghiệm 1/nhiều lựa chọn 100 lần, câu đúng/sai; xóa gồm câu tạm dừng và tiến độ ôn tập; ghép cặp và dọn dẹp tên gói tiền cảnh/Activity; #110 tắt tiếng đồng bộ nguồn với hộp thoại; #17 vùng chết nghỉ ngơi và đồng nhất cách trừ giờ với bảng điều khiển; #93 tiền cảnh không trả về tên gói của chính mình và cache cũ; #92 thăm dò addView thật cho cửa sổ nổi; #106/#87/#81 không trả lại khóa AI, hạ cấp ngôn ngữ đọc và báo cáo lỗi, phạm vi nội dung đọc và từ chối giá trị không hợp lệ; #112 ranh giới phút khung giờ học trực tuyến/qua nửa đêm/nhiều ngày, free không trừ giờ, counted đổi giới hạn, miễn trừ ưu tiên, cấu hình cũ không hồi quy và kiểm tra lưu; #136 ghi nhận câu sai, ưu tiên câu sai và luyện thêm lấy từ kho câu sai, trả lời đúng thì ra khỏi kho; ưu tiên bao phủ (sắp xếp, thống kê tỷ lệ bao phủ, ưu tiên câu sai đè ưu tiên bao phủ); phân trang và lọc phía máy chủ ở trang bộ đề (cột bộ đề/dạng câu, thoát ký tự đại diện tìm kiếm, đếm trang bộ đề, điền bù bank/type khi nâng cấp); nhận diện cài đặt hệ thống và cho phép tạm thời, đặt lại bộ đếm tắt tiếng khi khởi tạo lại dịch vụ; ẩn biểu tượng màn hình chính (bật/tắt alias, giao diện chính không bị ảnh hưởng); múi giờ (khung giờ khả dụng và \"hôm nay\" tính theo múi giờ cấu hình, từ chối múi giờ không xác định, văn bản lần khả dụng tiếp theo), văn bản khung giờ khả dụng ở trang học tập sinh theo lịch tuần và dự phòng Gitee cho bộ đề chính thức; phân tích WAV khi đọc (DeepSeek trả về PCM, thiết bị Huawei không còn phụ thuộc MediaPlayer)\n")
            finish(Activity.RESULT_OK, results)
        } catch (e: Throwable) {
            results.putString("stream", android.util.Log.getStackTraceString(e))
            finish(Activity.RESULT_CANCELED, results)
        } finally {
            store.close()
            targetContext.deleteDatabase(database)
        }
    }
}
