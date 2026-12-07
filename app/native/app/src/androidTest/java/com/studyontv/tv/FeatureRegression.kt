package com.studyontv.tv

import android.content.Context
import android.os.Build
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.TimeUnit

object FeatureRegression {
    /** Chạy riêng phần ẩn biểu tượng màn hình chính (-e launcher 1), sửa phần này không cần chờ cả bộ hồi quy */
    fun launcher(context: Context) = launcherIcon(context)

    fun clockQuota(context: Context) {
        bootFreeInterval(context)
        businessClock(context)
        networkCorrectsFutureUsageDay(context)
        dailyQuotaSurvivesClockRollback(context)
        videoSettlementAcrossMidnight(context)
    }

    fun run(context: Context) {
        migration(context)
        childMigration(context)
        levelSelection(context)
        clockQuota(context)
        val name = "feature-regression.db"
        context.deleteDatabase(name)
        val store = LocalStore(context, name)
        try {
            var engine = LearningEngine(store)
            engine.saveConfig(JSONObject().put("dailyMinutes", 40).put("dailyFreeMinutes", 0))
            store.set("used_ms", (40 * 60000L).toString())
            check(engine.status().getString("reason") == "quota")
            val added = engine.remote("credit", 15, "test")
            check(added.getDouble("todayLimitMinutes") == 55.0 && added.getLong("remainingSeconds") == 900L)
            check(added.getString("reason").isEmpty())
            check(store.config().getInt("dailyMinutes") == 40)
            val removed = engine.remote("credit", -30, "test")
            check(removed.getLong("remainingSeconds") == 0L)
            for (minutes in listOf(0, 481, -481)) {
                try { engine.remote("credit", minutes, "test"); error("invalid credit accepted") } catch (_: IllegalArgumentException) { }
            }
            store.set("usage_day", "0"); engine.status()
            check(engine.status().getDouble("todayLimitMinutes") == 40.0)

            engine.saveConfig(JSONObject().put("bootFreeMinutes", 3))
            engine.awake(true)
            check(engine.status().getLong("bootFreeSeconds") == 180L)
            engine.consume(5000)
            engine = LearningEngine(store)
            engine.awake(true)
            check(engine.status().getLong("bootFreeSeconds") == 175L) { "Mở lại dịch vụ không được cấp lặp lại hạn mức bật máy" }
            engine.awake(false); engine.awake(true)
            check(engine.status().getLong("bootFreeSeconds") == 180L)

            engine.saveConfig(JSONObject().put("restEnabled", true).put("restWatchMinutes", 1).put("restMinutes", 1))
            repeat(12) { engine.consume(5000) }
            val resting = engine.status()
            check(resting.getString("reason") == "rest" && resting.getLong("restSeconds") > 0)
            val used = resting.getDouble("usedMinutes")
            engine.consume(5000)
            check(engine.status().getDouble("usedMinutes") == used)
            engine = LearningEngine(store)
            check(engine.start().getString("blocked") == "rest")
            expire(store, "rest_deadline")
            check(engine.status().getString("reason").isEmpty())
            check(store.get("rest_watched_ms") == "0")
            engine.saveConfig(JSONObject().put("restEnabled", false).put("bootFreeMinutes", 0).put("dailyFreeMinutes", 0)
                .put("dailyLimitEnabled", false).put("roundsLimitEnabled", false).put("playMode", "count")
                .put("questionsPerRound", 2).put("childSelectLevel", true).put("wrongReviewSeconds", 60))
            store.set("boot_quota_ms", "0");store.set("credit_ms", "0")
            store.upsertQuestion(JSONObject("""{"id":"a","q":"one","a":["yes","no"],"k":0,"level":"Lớp 1","bank":"Toán"}"""))
            store.upsertQuestion(JSONObject("""{"id":"b","q":"two","a":["yes","no"],"k":0,"level":"Lớp 2","bank":"Toán"}"""))
            check(engine.start().getJSONArray("chooseLevel").length() == 2)
            try { engine.start("Lớp 3"); error("disallowed grade accepted") } catch (_: IllegalArgumentException) { }
            var round = engine.start("Lớp 1")
            check(round.getJSONObject("question").getString("id") == "a")
            val wrong = engine.answer(answer(round, 1))
            check(!wrong.getBoolean("finished") && !wrong.getBoolean("correct"))
            check(engine.status().getString("reason") == "feedback")
            check(engine.start().getBoolean("heldFeedback"))
            try { engine.continueFeedback(); error("feedback skipped early") } catch (_: IllegalArgumentException) { }
            round = wrong.getJSONObject("next")
            check(engine.answer(answer(round, 0)).getString("blocked") == "feedback")
            check(round.getJSONObject("question").getString("id") == "a")
            expire(store, "feedback_deadline");engine.continueFeedback()
            val right = engine.answer(answer(round, 0))
            check(!right.getBoolean("finished"))
            round = right.getJSONObject("next")
            val finished = engine.answer(answer(round, 0))
            check(finished.getBoolean("finished") && finished.getBoolean("passed"))
            check(finished.getDouble("rewardMinutes") > 0)
            val questions = store.questions(enabledOnly = false)
            val stats = (0 until questions.length()).map { questions.getJSONObject(it) }.first { it.getString("id") == "a" }.getJSONObject("stats")
            check(stats.getInt("answered") == 3 && stats.getInt("correct") == 2 && stats.getInt("presented") >= 3)
            check(store.deleteBank("Toán") == 2)
            check(store.questions(enabledOnly = false).length() == 0)
            store.set("credit_ms", "0")
            engine.saveConfig(JSONObject().put("learningContent", "video").put("videoMinutes", 1)
                .put("educationalVideos", JSONArray().put("https://example.test/lesson.mp4")))
            val lesson = engine.start().getJSONObject("videoLesson")
            val lessonId = lesson.getString("id")
            try { engine.completeVideo(lessonId);error("video reward granted early") } catch (_: IllegalArgumentException) { }
            val storedVideo = JSONObject(store.get("video_lesson")).put("watchedMs", 59900)
                .put("playing", true).put("tick", SystemClock.elapsedRealtime() - 200)
            store.set("video_lesson", storedVideo.toString())
            check(engine.videoProgress(lessonId, true).getLong("remainingSeconds") == 0L)
            check(engine.completeVideo(lessonId).getDouble("rewardMinutes") > 0)
            try { engine.completeVideo(lessonId);error("video reward duplicated") } catch (_: IllegalArgumentException) { }
            // Phụ huynh sửa "số phút học video mỗi lần" phải có hiệu lực ngay: trước đây dùng lại thẳng nhiệm vụ cũ, sửa thời lượng coi như không sửa
            engine.saveConfig(JSONObject().put("learningContent", "video").put("videoMinutes", 1)
                .put("educationalVideos", JSONArray().put("https://example.test/lesson.mp4")))
            val retry = engine.start().getJSONObject("videoLesson")
            val retryId = retry.getString("id")
            store.set("video_lesson", JSONObject(store.get("video_lesson")).put("watchedMs", 30000).toString())
            engine.saveConfig(JSONObject().put("learningContent", "video").put("videoMinutes", 5)
                .put("educationalVideos", JSONArray().put("https://example.test/lesson.mp4")))
            val longer = engine.start().getJSONObject("videoLesson")
            check(longer.getString("id") == retryId) { "Cùng ngày cùng địa chỉ phải dùng lại cùng một nhiệm vụ: $longer" }
            check(longer.getLong("requiredSeconds") == 300L) { "Sửa thời lượng phải có hiệu lực ngay: $longer" }
            check(longer.getLong("remainingSeconds") == 270L) { "30 giây đã xem không thể bị mất chỉ vì sửa thời lượng: $longer" }
            // Nhiệm vụ sang ngày mới hoặc bị tạo lại: trang phát phải tự thoát được, thay vì mỗi giây ném một ngoại lệ làm kẹt ở màn hình đen
            store.set("video_lesson", JSONObject(store.get("video_lesson")).put("day", 1).toString())
            val expired = engine.videoProgress(retryId, true)
            check(expired.optBoolean("expired")) { "Nhiệm vụ hết hạn phải trả về expired: $expired" }
            check(!expired.has("remainingSeconds")) { "Nhiệm vụ hết hạn không được mang remainingSeconds, nếu không sẽ bị coi là đã hoàn thành: $expired" }
            try { engine.completeVideo(retryId);error("expired lesson must not grant reward") } catch (_: IllegalArgumentException) { }
            store.set("video_lesson", "")
            remoteSync(store)
            store.set("active_round", JSONObject().put("id", "deleted-round").put("question", JSONObject().put("bank", "Kiểm thử")).toString())
            TimePolicy(store) { -1 }.deadline("feedback_deadline", 60000)
            val generation = engine.status().getLong("quizGeneration")
            check(engine.clearQuestions() == 1)
            check(store.get("active_round").isEmpty() && store.get("feedback_deadline").isEmpty())
            check(engine.status().getLong("quizGeneration") == generation + 1)

            val speech = SpeechReader.save(store, JSONObject().put("mode", "system").put("azureKey", "test-secret").put("aliyunSecret", "other-secret"))
            check(!speech.has("azureKey") && !speech.has("aliyunSecret") && speech.getBoolean("azureKeySet"))
            SpeechReader.save(store, JSONObject().put("mode", "auto").put("azureKey", ""))
            check(JSONObject(store.get("speech_settings")).getString("azureKey") == "test-secret")
            check(!SpeechReader.save(store, JSONObject().put("mode", "system").put("clearKeys", true)).getBoolean("azureKeySet"))
            val config = BankAutomation.save(store, JSONObject().put("sources", JSONArray().put(JSONObject().put("name", "Kiểm thử").put("url", "https://example.test/bank.json"))))
            check(config.getJSONArray("sources").length() == 1)
            // #125: Lọc dạng câu hỏi khi tự động bổ sung đề
            val typed = BankAutomation.save(store, JSONObject().put("sources", JSONArray()).put("types", JSONArray().put("single").put("boolean")))
            check(typed.getJSONArray("types").length() == 2 && typed.getJSONArray("types").getString(1) == "boolean")
            try { BankAutomation.save(store, JSONObject().put("sources", JSONArray()).put("types", JSONArray()));error("empty types accepted") } catch (_: IllegalArgumentException) { }
            check(BankAutomation.settings(store).getJSONArray("types").length() == 2) { "Lưu thất bại không được làm thay đổi dạng câu đã lưu" }
            // #126: Ngôn ngữ đọc hỗ trợ tiếng Quảng Đông, và để trống nghĩa là theo hệ thống
            check(SpeechReader.save(store, JSONObject().put("mode", "system").put("readLanguage", "zh-HK")).getString("readLanguage") == "zh-HK")
            try { SpeechReader.save(store, JSONObject().put("mode", "system").put("readLanguage", "ja-JP"));error("invalid read language accepted") } catch (_: IllegalArgumentException) { }
            check(SpeechReader.settings(store).getString("readLanguage") == "zh-HK")
            SpeechReader.save(store, JSONObject().put("mode", "system").put("readLanguage", ""))
            check(SpeechReader.settings(store).getString("readLanguage").isEmpty()) { "Để trống = theo ngôn ngữ của từng câu hỏi" }
            // Giọng nói DeepSeek: khi TV cũ không có trình đọc hệ thống thì dùng nó (đọc đêm / nhận dạng đều dùng chung một Key)
            val deepseek = SpeechReader.save(store, JSONObject().put("mode", "deepseek").put("deepseekKey", "sk-test").put("deepseekVoice", "tide").put("recognizeMode", "auto"))
            check(deepseek.getString("mode") == "deepseek" && deepseek.getBoolean("deepseekKeySet") && !deepseek.has("deepseekKey")) { "DeepSeek Key không được trả lại cho bảng điều khiển: $deepseek" }
            check(deepseek.getString("deepseekVoice") == "tide" && deepseek.getString("recognizeMode") == "auto")
            try { SpeechReader.save(store, JSONObject().put("mode", "deepseek").put("deepseekVoice", "nova")); error("bad voice accepted") } catch (_: IllegalArgumentException) { }
            try { SpeechReader.save(store, JSONObject().put("mode", "novoice")); error("bad mode accepted") } catch (_: IllegalArgumentException) { }
            check(SpeechReader.recognizeKey(store) == "sk-test") { "Khi kênh nhận dạng là tự động và có điền Key thì dùng DeepSeek" }
            SpeechReader.save(store, JSONObject().put("mode", "deepseek").put("recognizeMode", "system"))
            check(SpeechReader.recognizeKey(store).isEmpty()) { "Khi kênh nhận dạng chọn hệ thống thì không ghi âm tải lên" }
            SpeechReader.save(store, JSONObject().put("mode", "deepseek").put("recognizeMode", "auto"))
            // Chia đoạn: gom theo câu tới 400 ký tự, ghép lại phải khớp nguyên văn (câu dài không được đọc sót chữ)
            val long = "Câu-thứ-nhất.Câu-thứ-hai,dài-hơn-một-chút.".repeat(40)
            val chunks = SpeechReader.cloudChunks(long, "deepseek")
            check(chunks.all { it.length <= 400 } && chunks.joinToString("") == long.replace(" ", "").replace("\n", "")) { "DeepSeek chia đoạn bị mất chữ: ${chunks.size}" }
            check(SpeechReader.cloudChunks("Câu ngắn", "deepseek") == listOf("Câu ngắn"))
            // Ghi âm chuyển sang WAV: 16 kHz / đơn kênh / 16-bit
            val wav = VoiceCapture.wav(ByteArray(3200))
            check(String(wav, 0, 4) == "RIFF" && String(wav, 8, 4) == "WAVE" && wav.size == 3244)
            check((wav[24].toInt() and 0xff) == 0x80 && (wav[25].toInt() and 0xff) == 0x3e) { "Tần số lấy mẫu cần là 16000" }
            check((wav[22].toInt() and 0xff) == 1 && (wav[34].toInt() and 0xff) == 16) { "Đơn kênh 16-bit" }
            try { SpeechReader.transcribe("", wav); error("empty key accepted") } catch (_: IllegalArgumentException) { }
            store.upsertQuestion(JSONObject("""{"id":"canto","q":"Câu hỏi tiếng Quảng Đông","a":["A","B"],"k":0,"language":"zh-HK"}"""))
            store.deleteQuestions(listOf("canto"))
            children(store, engine)
            wrongBank(context)
            coverage(context)
            questionPaging(context)
            launcherIcon(context)
            try { BankAutomation.save(store, JSONObject().put("sources", JSONArray().put(JSONObject().put("name", "invalid").put("url", "file:///tmp/bank.json"))));error("invalid source accepted") } catch (_: IllegalArgumentException) { }
            timezone(store)
        } finally { store.close();context.deleteDatabase(name) }
    }
    /** #132: Hồ sơ nhiều bé -- trạng thái học, quy tắc, sự kiện, tiến độ ôn tập đều tách biệt theo từng bé */
    private fun children(store: LocalStore, engine: LearningEngine) {
        check(store.activeChild() == LocalStore.DEFAULT_CHILD) { "Bé mặc định dùng tiếp khóa lưu trữ cũ" }
        val first = JSONObject(store.children().getJSONObject(0).toString())
        check(store.children().length() == 1 && first.getString("name").isNotEmpty() && first.getBoolean("active"))

        engine.saveConfig(JSONObject().put("dailyMinutes", 25))
        store.set("used_ms", "60000")
        val firstRounds = store.roundsDoneToday()
        val second = store.createChild("Bé Lan").getString("id")
        check(store.children().length() == 2)
        try { store.createChild("Bé Lan"); error("duplicate child name accepted") } catch (_: IllegalArgumentException) { }

        store.switchChild(second)
        check(store.get("used_ms").ifEmpty { "0" } == "0") { "Thời lượng sử dụng phải tách riêng theo từng bé" }
        check(store.config().getInt("dailyMinutes") == 25) { "Bé mới kế thừa quy tắc của phụ huynh, không cần cấu hình lại" }
        engine.saveConfig(JSONObject().put("dailyMinutes", 10))
        check(store.config().getInt("dailyMinutes") == 10)

        // Thống kê sự kiện chỉ xem bé hiện tại
        store.logEvent("quiz_pass", JSONObject())
        check(store.roundsDoneToday() == 1)
        store.switchChild(LocalStore.DEFAULT_CHILD)
        check(store.config().getInt("dailyMinutes") == 25) { "Sửa quy tắc của một bé không được ảnh hưởng bé khác" }
        check(store.roundsDoneToday() == firstRounds) { "Số lượt hoàn thành không được lẫn sang bé khác" }

        // Tiến độ ôn tập tách riêng theo từng bé
        val studied = store.repetitionStats().getInt("studied")
        store.upsertQuestion(JSONObject("""{"id":"sr","q":"Lặp lại ngắt quãng","a":["A","B"],"k":0}"""))
        store.recordProgress("sr", 5)
        check(store.repetitionStats().getInt("studied") == studied + 1)
        val total = store.questions().length()
        check(store.questions(spaced = true).length() == total) { "Sau khi nối bảng không được kéo ra dòng tiến độ của bé khác" }
        store.switchChild(second)
        check(store.repetitionStats().getInt("studied") == 0) { "Tiến độ ôn tập phải tách biệt theo từng bé" }

        // Xóa bé: xóa kèm bản ghi, giữ lại câu hỏi, bé đầu tiên không thể xóa
        store.switchChild(LocalStore.DEFAULT_CHILD)
        store.deleteChild(second)
        check(store.children().length() == 1 && store.questions().length() == total)
        try { store.deleteChild(LocalStore.DEFAULT_CHILD); error("default child deleted") } catch (_: IllegalArgumentException) { }
        try { store.switchChild("missing"); error("missing child accepted") } catch (_: IllegalArgumentException) { }
        store.set("used_ms", "0")
    }

    /** #136 Kho câu sai: ghi nhận kết quả trả lời gần nhất của từng câu, ưu tiên câu sai, câu luyện thêm lấy từ kho câu sai */
    private fun wrongBank(context: Context) {
        val name = "feature-wrong.db"
        context.deleteDatabase(name)
        val store = LocalStore(context, name)
        try {
            val engine = LearningEngine(store)
            engine.saveConfig(JSONObject().put("allDay", true).put("dailyLimitEnabled", false).put("roundsLimitEnabled", false)
                .put("playMode", "practice").put("extraEnabled", true)
                .put("wrongThreshold", 1).put("extraQuestions", 1).put("wrongReviewSeconds", 0).put("wrongFirst", true))
            check(store.config().getBoolean("wrongFirst")) { "Công tắc ưu tiên câu sai phải lưu được" }
            listOf("q0", "q1", "q2", "q3").forEach {
                store.upsertQuestion(JSONObject("""{"id":"$it","q":"$it","a":["Đúng","Sai"],"k":0}"""))
            }
            fun statsOf(id: String): JSONObject {
                val all = store.questions()
                for (i in 0 until all.length()) if (all.getJSONObject(i).getString("id") == id) return all.getJSONObject(i).getJSONObject("stats")
                error("Không tìm thấy $id trong bộ đề")
            }
            check(statsOf("q0").isNull("lastCorrect")) { "Câu chưa từng trả lời không được tính là câu sai" }

            store.answered("q0", false)
            store.answered("q2", false)
            check(statsOf("q0").get("lastCorrect") == false) { "Sau khi trả lời sai phải ghi thành câu sai" }
            val ordered = store.questions(wrongFirst = true)
            check(ordered.getJSONObject(0).getString("id") in listOf("q0", "q2") && ordered.getJSONObject(1).getString("id") in listOf("q0", "q2")) { "Câu sai phải xếp lên đầu tiên" }

            var round = engine.start()
            val firstId = round.getJSONObject("question").getString("id")
            check(firstId in listOf("q0", "q2")) { "Ưu tiên câu sai: câu đầu tiên phải ra câu sai, thực tế $round" }
            var result = engine.answer(answer(round, 1)) // Trả lời sai, tích lũy 1 câu luyện thêm
            check(!result.getBoolean("correct")) { "Câu này phải chấm là sai: $result" }

            // Giai đoạn luyện thêm: trong câu sai vẫn còn một câu khác, phải lấy từ kho câu sai
            val extra = result.getJSONObject("next")
            val extraId = extra.getJSONObject("question").getString("id")
            check(extra.getBoolean("extra")) { "Câu tiếp theo phải là câu luyện thêm: $extra" }
            check(extraId != firstId && statsOf(extraId).get("lastCorrect") == false) { "Câu luyện thêm phải lấy từ câu sai, thực tế $extra" }

            result = engine.answer(answer(extra, 0)) // Trả lời đúng câu luyện thêm, kho câu sai sạch
            check(result.getBoolean("correct"))
            check(statsOf(firstId).get("lastCorrect") == false && statsOf(extraId).get("lastCorrect") == true) { "Sau khi trả lời đúng 1 lần phải rời khỏi kho câu sai" }
            val back = result.getJSONObject("next")
            check(back.getJSONObject("question").getString("id") == firstId) { "Câu trả lời sai phải được xếp lại lên trước, thực tế $back" }

            // Sau khi kho câu sai trống, việc bốc câu hỏi vẫn diễn ra bình thường, không làm kẹt lượt làm bài
            result = engine.answer(answer(back, 0))
            check(result.getBoolean("correct"))
            val clean = store.questions(wrongFirst = true)
            check((0 until clean.length()).none { clean.getJSONObject(it).getJSONObject("stats").get("lastCorrect") == false }) { "Đã trả lời đúng hết thì không được còn câu sai nữa" }
        } finally {
            store.close()
            context.deleteDatabase(name)
        }
    }

    /** Ưu tiên bao phủ: câu chưa từng trả lời đúng xếp lên trước, coverage() của bảng phụ huynh và thứ tự ra đề dùng cùng một tiêu chí */
    private fun coverage(context: Context) {
        val name = "feature-coverage.db"
        context.deleteDatabase(name)
        val store = LocalStore(context, name)
        try {
            val engine = LearningEngine(store)
            engine.saveConfig(JSONObject().put("allDay", true).put("dailyLimitEnabled", false).put("roundsLimitEnabled", false)
                .put("playMode", "practice").put("coverageFirst", true))
            check(store.config().getBoolean("coverageFirst")) { "Công tắc ưu tiên bao phủ phải lưu được" }
            listOf("c0", "c1", "c2").forEach {
                store.upsertQuestion(JSONObject("""{"id":"$it","q":"$it","a":["Đúng","Sai"],"k":0}"""))
            }
            // c0 đã trả lời đúng, c1 / c2 chưa trả lời đúng: khi ưu tiên bao phủ thì câu đã đúng phải xếp xuống cuối
            store.answered("c0", true)
            val ordered = store.questions(coverageFirst = true)
            val ids = (0 until ordered.length()).map { ordered.getJSONObject(it).getString("id") }
            check(ids.size == 3 && ids.last() == "c0") { "Câu đã trả lời đúng phải xếp ở cuối, thực tế $ids" }
            // Thống kê bao phủ phải xem trước khi ra đề: start() sẽ ghi câu đã ra thành presented, untouched sẽ giảm đi 1
            val cov = store.coverage()
            check(cov.getInt("total") == 3) { "Số lượng câu thống kê tỷ lệ bao phủ không đúng: $cov" }
            check(cov.getInt("covered") == 1) { "Câu đã trả lời đúng chỉ nên có 1 câu: $cov" }
            check(cov.getInt("pending") == 2) { "Câu chưa trả lời đúng phải có 2 câu: $cov" }
            check(cov.getInt("untouched") == 2) { "Câu chưa từng ra chỉ nên có 2 câu: $cov" }
            check(cov.getInt("percent") == 33) { "Tỷ lệ bao phủ phải là 33%: $cov" }
            check(cov.getJSONArray("items").length() == 2) { "Số lượng mẫu chưa trả lời đúng không đúng: $cov" }

            val round = engine.start()
            check(round.getJSONObject("question").getString("id") != "c0") { "Câu đầu tiên không được ra câu đã trả lời đúng: $round" }

            // Sau khi tắt công tắc thì quay lại thứ tự ngẫu nhiên ban đầu
            engine.saveConfig(JSONObject().put("coverageFirst", false))
            check(!store.config().getBoolean("coverageFirst")) { "Tắt ưu tiên bao phủ phải lưu được" }
        } finally {
            store.close()
            context.deleteDatabase(name)
        }
    }

    /**
     * Phân trang trang bộ đề: lọc / tìm kiếm / phân trang đều làm trong SQL, chỉ trả về 1 trang;
     * sau khi tách bank / type thành cột riêng, lọc theo bộ đề và xóa bộ đề không còn phân tích details cả bảng nữa.
     */
    private fun questionPaging(context: Context) {
        val name = "feature-page.db"
        context.deleteDatabase(name)
        LocalStore(context, name).use { store ->
            repeat(60) { i ->
                val bank = if (i % 3 == 0) "Tiếng Việt" else "Toán"
                store.upsertQuestion(JSONObject()
                    .put("id", "p$i")
                    .put("q", if (i % 10 == 0) "Phân số 100% luyện tập $i" else "Câu hỏi $i")
                    .put("a", JSONArray(listOf("A", "B"))).put("k", 0)
                    .put("bank", bank).put("level", if (i % 3 == 0) "Lớp 2" else "Lớp 1")
                    .put("subject", "Thường thức").put("type", "single"))
            }
            store.upsertQuestion(JSONObject("""{"id":"paused","q":"Câu tạm dừng","a":["A","B"],"correctIndices":[0],"bank":"Toán","type":"multiple"}"""))
            store.setEnabled(listOf("paused"), false)

            val first = store.questionPage(limit = 25, offset = 0)
            check(first.getInt("total") == 60) { "Số câu đang bật phải là 60 câu: $first" }
            check(first.getJSONArray("items").length() == 25) { "Một trang chỉ nên trả về 25 câu: $first" }
            check(first.getInt("limit") == 25 && first.getInt("offset") == 0)
            check(store.questionPage(limit = 25, offset = 50).getJSONArray("items").length() == 10) { "Trang cuối chỉ nên có 10 câu" }
            check(store.questionPage(enabledOnly = false, limit = 1).getInt("total") == 61) { "Gồm câu tạm dừng phải là 61 câu" }

            // Lọc theo bộ đề / dạng câu đi theo cột riêng
            check(store.questionPage(bank = "Toán", limit = 100).getInt("total") == 40) { "Bộ đề Toán phải có 40 câu" }
            check(store.idsInBank("Toán").size == 41) { "Xóa bộ đề phải tìm câu theo cột bank, gồm cả câu đã tạm dừng" }
            check(store.questionPage(type = "multiple", limit = 100).getInt("total") == 0) { "Câu nhiều lựa chọn duy nhất đã tạm dừng, mặc định không được xuất hiện" }
            check(store.questionPage(type = "multiple", enabledOnly = false, limit = 100).getInt("total") == 1) { "Lọc nhiều lựa chọn phải đi theo cột type" }

            // Tìm kiếm: khớp đề bài; % là ký tự thường, không được coi là ký tự đại diện quét cả kho
            check(store.questionPage(search = "Phân số", limit = 100).getInt("total") == 6)
            check(store.questionPage(search = "100%", limit = 100).getInt("total") == 6) { "Dấu phần trăm phải được tìm kiếm như ký tự thường" }
            check(store.questionPage(search = "Câu hỏi 7", limit = 100).getInt("total") == 1) { "Tìm kiếm phải định vị được một câu đơn lẻ" }

            // Lọc câu sai và bộ đếm trang bộ đề
            store.answered("p0", false)
            check(store.questionPage(answerStatus = QuestionAnswerStatus.WRONG).getInt("total") == 1) { "Lọc câu sai chỉ nên có 1 câu" }
            val meta = store.questionMeta()
            check(meta.getInt("total") == 61 && meta.getInt("paused") == 1 && meta.getInt("wrong") == 1) { "Bộ đếm trang bộ đề không đúng: $meta" }
            val banks = meta.getJSONArray("banks")
            check(banks.length() == 2 && banks.getString(0) == "Tiếng Việt" && banks.getString(1) == "Toán") { "Danh sách tên bộ đề không đúng: $meta" }
            check(meta.getJSONArray("levels").length() == 2) { "Danh sách khối lớp không đúng: $meta" }
        }
        context.deleteDatabase(name)
    }

    /** Ẩn biểu tượng màn hình chính: chỉ tắt alias lối vào khởi động, MainActivity và tiến trình không bị ảnh hưởng, có thể khôi phục bất cứ lúc nào */
    private fun launcherIcon(context: Context) {
        val pm = context.packageManager
        // Tên alias đi theo tên gói Manifest, không phải applicationId (gói debug có hậu tố .debug cũng không đổi)
        val alias = pm.getPackageInfo(context.packageName, android.content.pm.PackageManager.GET_ACTIVITIES)
            .activities!!.first { it.targetActivity == MainActivity::class.java.name }
        val launcher = android.content.Intent(android.content.Intent.ACTION_MAIN)
            .addCategory(android.content.Intent.CATEGORY_LAUNCHER).setPackage(context.packageName)
        val before = LauncherIcon.hidden(context)
        try {
            check(LauncherIcon.setHidden(context, true)) { "Sau khi ẩn thì thành phần phải ở trạng thái bị vô hiệu hóa" }
            check(LauncherIcon.hidden(context)) { "Trạng thái ẩn phải đọc lại được" }
            check(pm.queryIntentActivities(launcher, 0).none { it.activityInfo.name == alias.name }) {
                "Sau khi ẩn thì màn hình chính không được liệt kê lối vào này nữa"
            }
            // Bản thân ứng dụng vẫn còn: lối vào chỉ là alias, mở giao diện chính và chuyển từ thanh thông báo đều không bị ảnh hưởng
            check(pm.getActivityInfo(android.content.ComponentName(context, MainActivity::class.java.name), 0) != null) {
                "Ẩn biểu tượng không được đụng tới MainActivity"
            }
            check(!LauncherIcon.setHidden(context, false)) { "Sau khi khôi phục thì thành phần phải được bật lại" }
            check(pm.queryIntentActivities(launcher, 0).any { it.activityInfo.name == alias.name }) {
                "Sau khi khôi phục thì lối vào màn hình chính phải xuất hiện lại"
            }
        } finally {
            LauncherIcon.setHidden(context, before)
        }
    }

    /** Nâng cấp CSDL cũ (v6): bảng sự kiện và tiến độ ôn tập bổ sung cột child, dữ liệu cũ thuộc về bé đầu tiên */
    private fun childMigration(context: Context) {
        val name = "children-migration-regression.db"
        context.deleteDatabase(name)
        try {
            val file = context.getDatabasePath(name)
            file.parentFile?.mkdirs()
            val db = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(file, null)
            db.execSQL("CREATE TABLE questions(id TEXT PRIMARY KEY, subject TEXT, level TEXT, difficulty INTEGER, stem TEXT NOT NULL, options TEXT NOT NULL, answer INTEGER NOT NULL, tip TEXT, enabled INTEGER DEFAULT 1, created_at INTEGER, details TEXT)")
            db.execSQL("CREATE TABLE kv(k TEXT PRIMARY KEY, v TEXT)")
            db.execSQL("CREATE TABLE events(id INTEGER PRIMARY KEY AUTOINCREMENT, type TEXT, payload TEXT, ts INTEGER)")
            db.execSQL("CREATE TABLE reviews(id TEXT PRIMARY KEY, nonce TEXT UNIQUE, state TEXT NOT NULL, payload TEXT NOT NULL, ts INTEGER)")
            db.execSQL("CREATE TABLE question_progress(qid TEXT PRIMARY KEY, repetitions INTEGER NOT NULL, interval_days INTEGER NOT NULL, ease REAL NOT NULL, due_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE question_stats(qid TEXT PRIMARY KEY, presented INTEGER NOT NULL DEFAULT 0, answered INTEGER NOT NULL DEFAULT 0, correct INTEGER NOT NULL DEFAULT 0, last_at INTEGER NOT NULL DEFAULT 0)")
            db.execSQL("INSERT INTO questions(id,stem,options,answer) VALUES('old','Câu cũ','[\"A\",\"B\"]',0)")
            db.execSQL("INSERT INTO kv(k,v) VALUES('config','{\"dailyMinutes\":33}')")
            db.execSQL("INSERT INTO events(type,payload,ts) VALUES('quiz_pass','{}',${System.currentTimeMillis()})")
            db.execSQL("INSERT INTO question_progress(qid,repetitions,interval_days,ease,due_at,updated_at) VALUES('old',1,1,2.5,0,0)")
            db.version = 6
            db.close()
            LocalStore(context, name).use { store ->
                check(store.config().getInt("dailyMinutes") == 33) { "Nâng cấp không được làm mất cấu hình" }
                check(store.activeChild() == LocalStore.DEFAULT_CHILD)
                check(store.children().length() == 1) { "Sau nâng cấp phải có bé đầu tiên" }
                check(store.roundsDoneToday() == 1) { "Lịch sử sử dụng cũ thuộc về bé đầu tiên" }
                check(store.repetitionStats().getInt("studied") == 1) { "Tiến độ ôn tập cũ thuộc về bé đầu tiên" }
                store.recordProgress("old", 5)
                check(store.repetitionStats().getInt("studied") == 1) { "Dưới khóa chính phức hợp, trả lời lặp lại không được chèn thêm dòng thứ hai" }
            }
        } finally { context.deleteDatabase(name) }
    }

    fun levelSelection(context: Context) {
        val name = "level-selection-regression.db"
        context.deleteDatabase(name)
        val store = LocalStore(context, name)
        try {
            val engine = LearningEngine(store)
            engine.saveConfig(JSONObject().put("playMode", "practice").put("childSelectLevel", true)
                .put("quizBanks", JSONArray().put("Toán")).put("quizSubjects", JSONArray().put("Toán")))
            fun expectNoLevels() {
                try { engine.start(); error("Không có khối lớp để chọn thì không thể bắt đầu làm bài") }
                catch (e: IllegalArgumentException) { check(e.message == "Vui lòng gắn thẻ khối lớp cho các câu hỏi đang bật trước, hoặc tắt tùy chọn trẻ tự chọn khối lớp") }
                check(store.get("active_round").isEmpty())
            }
            fun add(id: String, level: String, bank: String = "Toán", subject: String = "Toán") {
                store.upsertQuestion(JSONObject().put("id", id).put("q", id).put("type", "single")
                    .put("a", JSONArray().put("yes").put("no")).put("k", 0)
                    .put("level", level).put("bank", bank).put("subject", subject))
            }
            expectNoLevels()
            add("four-a", "Lớp 4"); add("four-b", "Lớp 4")
            add("other-bank", "Lớp 1", bank = "Khác")
            add("other-subject", "Lớp 2", subject = "Tiếng Anh")
            add("paused", "Lớp 3"); store.setEnabled(listOf("paused"), false)
            add("unassigned", "")
            val automatic = engine.start()
            check(!automatic.has("chooseLevel") && automatic.getString("level") == "Lớp 4") { "Khối lớp chọn được duy nhất phải bắt đầu ngay: $automatic" }
            check(automatic.getJSONObject("question").getString("level") == "Lớp 4") { "Sau khi tự động chọn không được bốc trúng câu chưa gắn thẻ khối lớp" }
            check(JSONObject(store.get("active_round")).getString("level") == "Lớp 4")
            check(store.config().getBoolean("childSelectLevel")) { "Tự động chọn không được tắt tính năng chọn khối lớp khi có nhiều lựa chọn" }
            add("five", "Lớp 5")
            val resumed = engine.start("Lớp 5")
            check(resumed.getString("id") == automatic.getString("id") && resumed.getString("level") == "Lớp 4") { "Lượt đang diễn ra không được chuyển khối lớp" }
            store.set("active_round", "")
            val choices = engine.start().getJSONArray("chooseLevel")
            check((0 until choices.length()).map { choices.getString(it) }.toSet() == setOf("Lớp 4", "Lớp 5"))
            check(store.get("active_round").isEmpty()) { "Khi đang chờ chọn không được tạo sẵn nhiệm vụ" }
            try { engine.start("Lớp 1"); error("Không được chọn khối lớp ngoài phạm vi") } catch (_: IllegalArgumentException) { }
            check(engine.start("Lớp 5").getJSONObject("question").getString("id") == "five")
            store.set("active_round", "")
            engine.saveConfig(JSONObject().put("quizLevels", JSONArray().put("Lớp 4")))
            check(engine.start().getString("level") == "Lớp 4") { "Sau khi phụ huynh lọc chỉ còn một khối lớp cũng phải bắt đầu ngay" }
            store.set("active_round", "")
            try { engine.start("Lớp 5"); error("Khi chỉ có một khối lớp chọn được cũng không thể nhận khối lớp ngoài phạm vi") } catch (_: IllegalArgumentException) { }
            store.setEnabled(listOf("four-a", "four-b"), false)
            expectNoLevels()
            engine.saveConfig(JSONObject().put("childSelectLevel", false).put("quizLevels", JSONArray()))
            val withoutSelection = engine.start()
            check(!withoutSelection.has("chooseLevel") && withoutSelection.getString("level").isEmpty())
        } finally { store.close(); context.deleteDatabase(name) }
    }

    private fun migration(context: Context) {
        val name = "migration-regression.db"
        context.deleteDatabase(name)
        try {
            LocalStore(context, name).use { old ->
                old.upsertQuestion(JSONObject("""{"id":"preserved","q":"kept","a":["A","B"],"k":0}"""))
                old.saveConfig(JSONObject().put("dailyMinutes", 55))
                old.writableDatabase.execSQL("DROP TABLE question_stats")
                old.writableDatabase.version = 5
            }
            LocalStore(context, name).use { migrated ->
                check(migrated.config().getInt("dailyMinutes") == 55)
                val question = migrated.questions().getJSONObject(0)
                check(question.getString("id") == "preserved" && question.getJSONObject("stats").getInt("presented") == 0)
            }
        } finally { context.deleteDatabase(name) }
        // CSDL cũ v7 có question_stats không có last_correct, khi nâng cấp phải bổ sung cột và không mất dữ liệu cũ
        val v7 = "migration-v7-regression.db"
        context.deleteDatabase(v7)
        try {
            LocalStore(context, v7).use { old ->
                old.upsertQuestion(JSONObject("""{"id":"kept","q":"kept","a":["A","B"],"k":0}"""))
                old.answered("kept", true)
                old.writableDatabase.execSQL("DROP TABLE question_stats")
                old.writableDatabase.execSQL("CREATE TABLE question_stats(qid TEXT PRIMARY KEY, presented INTEGER NOT NULL DEFAULT 0, answered INTEGER NOT NULL DEFAULT 0, correct INTEGER NOT NULL DEFAULT 0, last_at INTEGER NOT NULL DEFAULT 0)")
                old.writableDatabase.execSQL("INSERT INTO question_stats(qid,answered,correct) VALUES('kept',1,1)")
                old.writableDatabase.version = 7
            }
            LocalStore(context, v7).use { migrated ->
                check(migrated.readableDatabase.version == 10)
                val stats = migrated.questions().getJSONObject(0).getJSONObject("stats")
                check(stats.getInt("answered") == 1 && stats.getInt("correct") == 1) { "Nâng cấp không được làm mất thống kê cũ: $stats" }
                check(stats.isNull("lastCorrect")) { "CSDL cũ không có lần đúng/sai gần nhất, phải coi là chưa trả lời: $stats" }
                migrated.answered("kept", false)
                check(migrated.questions().getJSONObject(0).getJSONObject("stats").get("lastCorrect") == false) { "Sau nâng cấp phải ghi nhận được câu sai" }
            }
        } finally { context.deleteDatabase(v7) }
        // Phiên bản 9: bank / type được điền bù từ details thành cột riêng, sau khi nâng cấp dữ liệu cũ thì lọc bộ đề, xóa bộ đề phải dùng bình thường
        val v8 = "migration-v8-regression.db"
        context.deleteDatabase(v8)
        try {
            LocalStore(context, v8).use { old ->
                // Ghi trực tiếp một dòng theo cột của phiên bản 8, bank / type chỉ nằm trong details
                old.writableDatabase.execSQL(
                    "INSERT INTO questions(id,subject,level,difficulty,stem,options,answer,tip,enabled,created_at,details) VALUES('legacy','Thường thức','Lớp 1',2,'Câu cũ','[\"A\",\"B\"]',0,'',1,0,?)",
                    arrayOf(JSONObject().put("bank", "Bộ đề cũ").put("type", "multiple").toString()))
                old.writableDatabase.version = 8
            }
            LocalStore(context, v8).use { migrated ->
                check(migrated.readableDatabase.version == 10)
                check(migrated.idsInBank("Bộ đề cũ") == listOf("legacy")) { "Khi nâng cấp phải điền bù cột bộ đề từ details" }
                check(migrated.questionPage(bank = "Bộ đề cũ", type = "multiple").getInt("total") == 1) { "Sau nâng cấp bộ lọc bộ đề phải hoạt động" }
            }
        } finally { context.deleteDatabase(v8) }
        // Phiên bản 10: question_stats đổi sang khóa chính phức hợp theo bé, và data:image nội tuyến tự động lưu thành tệp phương tiện cục bộ
        val v9 = "migration-v9-regression.db"
        context.deleteDatabase(v9)
        try {
            val tinyPng = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="
            LocalStore(context, v9).use { old ->
                old.writableDatabase.execSQL("DROP TABLE question_stats")
                old.writableDatabase.execSQL("CREATE TABLE question_stats(qid TEXT PRIMARY KEY, presented INTEGER NOT NULL DEFAULT 0, answered INTEGER NOT NULL DEFAULT 0, correct INTEGER NOT NULL DEFAULT 0, last_at INTEGER NOT NULL DEFAULT 0, last_correct INTEGER NOT NULL DEFAULT -1)")
                old.writableDatabase.execSQL(
                    "INSERT INTO questions(id,subject,level,difficulty,stem,options,answer,tip,enabled,created_at,details,bank,type) VALUES('img-q','Toán','Lớp 1',2,'Xem hình','[\"A\",\"B\"]',0,'',1,0,?,'Bộ đề mặc định','single')",
                    arrayOf(JSONObject().put("type", "single").put("image", tinyPng).toString())
                )
                old.writableDatabase.execSQL("INSERT INTO question_stats(qid,presented,answered,correct,last_correct) VALUES('img-q',3,2,1,0)")
                old.writableDatabase.version = 9
            }
            LocalStore(context, v9).use { migrated ->
                check(migrated.readableDatabase.version == 10)
                val q = migrated.questions().getJSONObject(0)
                check(MediaStore.isMediaPath(q.optString("image"))) { "Sau nâng cấp ảnh minh họa nội tuyến phải chuyển ra thư mục phương tiện cục bộ: ${q.optString("image")}" }
                check(q.getJSONObject("stats").getInt("answered") == 2) { "Thống kê cũ của bé mặc định phải được giữ lại" }
                val sibling = migrated.createChild("Em trai").getString("id")
                migrated.switchChild(sibling)
                check(migrated.questions().getJSONObject(0).getJSONObject("stats").getInt("answered") == 0) { "Thống kê của bé mới phải bắt đầu độc lập từ 0" }
            }
        } finally { context.deleteDatabase(v9) }
    }
    private fun remoteSync(store: LocalStore) {
        val server = java.net.ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1"))
        val body = java.util.concurrent.atomic.AtomicReference("""{"items":[{"id":"one","q":"original","a":["A","B"],"k":0}]}""")
        val thread = Thread {
            try { repeat(2) {
                server.accept().use { socket ->
                    socket.soTimeout = 5000
                    val input = socket.getInputStream().bufferedReader()
                    while (true) { val line = input.readLine() ?: break; if (line.isEmpty()) break }
                    val bytes = body.get().toByteArray(Charsets.UTF_8)
                    socket.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray());write(bytes);flush()
                    }
                }
            } } catch (_: Exception) { }
        }.apply { isDaemon = true;start() }
        try {
            val source = JSONObject().put("name", "remote-test").put("url", "http://127.0.0.1:${server.localPort}/bank.json")
            check(BankAutomation.syncSource(store, source) == 1)
            val original = store.questions(enabledOnly = false).getJSONObject(0)
            body.set("""{"items":[{"id":"one","q":"changed","a":["A","B"],"k":0},{"id":"two","q":"invalid","a":[],"k":0}]}""")
            try { BankAutomation.syncSource(store, source);error("invalid remote bank accepted") } catch (_: IllegalArgumentException) { }
            val after = store.questions(enabledOnly = false)
            check(after.length() == 1 && after.getJSONObject(0).getString("q") == "original") { "Đồng bộ thất bại phải hoàn tác các câu hỏi đã cập nhật" }
            check(after.getJSONObject(0).getString("id") == original.getString("id"))
        } finally { server.close();thread.join(2000) }
    }
    /**
     * Múi giờ: khung giờ khả dụng và ranh giới "hôm nay" tính theo múi giờ đã cấu hình.
     * Kịch bản là TV cố định múi giờ hệ thống trong nước nhưng người dùng đã chuyển ra nước ngoài, hoặc ngược lại.
     */
    private fun timezone(store: LocalStore) {
        val engine = LearningEngine(store)
        val before = store.config().optString("timezone")
        try {
            // Kho bộ đề chính thức tại Trung Quốc dùng gương Gitee, chỉ ánh xạ địa chỉ của kho này
            check(BankMarket.giteeMirror("https://cdn.jsdelivr.net/gh/chadyi/StudyOnTV-banks@main/banks/open-play.json")
                == "https://gitee.com/chadyi/StudyOnTV-banks/raw/main/banks/open-play.json")
            check(BankMarket.giteeMirror("https://raw.githubusercontent.com/chadyi/StudyOnTV-banks/main/index.json")
                == "https://gitee.com/chadyi/StudyOnTV-banks/raw/main/index.json")
            check(BankMarket.giteeMirror("https://example.com/bank.json") == null) { "Nguồn do phụ huynh tự điền không được viết lại" }

            store.saveConfig(JSONObject().put("timezone", "America/New_York"))
            try { store.saveConfig(JSONObject().put("timezone", "Mars/Olympus"));error("unknown zone accepted") } catch (_: IllegalArgumentException) { }
            check(DeviceClock.setting(store) == "America/New_York") { "Múi giờ không xác định không được ghi vào cấu hình" }
            // Engine và mốc bắt đầu "hôm nay" đều theo múi giờ đã cấu hình
            val newYork = TimeZone.getTimeZone("America/New_York")
            val offset = (engine.now().get(Calendar.ZONE_OFFSET) + engine.now().get(Calendar.DST_OFFSET)) / 3600000
            check(offset == newYork.getOffset(store.clockReading().millis) / 3600000) { "Engine phải dùng múi giờ đã cấu hình" }
            val day = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm").apply { timeZone = newYork }
            val start = day.format(java.util.Date(store.startOfToday()))
            check(start.endsWith("00:00") && start == day.format(java.util.Date(store.clockReading().millis)).take(10) + " 00:00") { "Mốc bắt đầu \"hôm nay\" tính theo múi giờ cấu hình: $start" }

            // Cùng một thời điểm: Thượng Hải 09:10, New York hôm trước 20:10, cửa sổ chỉ mở 09:00–10:00
            val instant = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai")).apply {
                set(2030, Calendar.JANUARY, 7, 9, 10, 0);set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val slots = JSONArray().apply { repeat(7) { put("0".repeat(18) + "11" + "0".repeat(28)) } }
            store.saveConfig(JSONObject().put("timezone", "Asia/Shanghai").put("allDay", false).put("scheduleMode", "allow")
                .put("weekSlots", slots).put("dailyLimitEnabled", false).put("roundsLimitEnabled", false)
                .put("dailyFreeMinutes", 0).put("bootFreeMinutes", 0).put("restEnabled", false)
                .put("timePoints", JSONArray()).put("exemptWindows", JSONArray()))
            store.set("remote_override", "");store.set("feedback_deadline", "")
            engine.remote("credit", 30, "tz-test")
            fun at(zone: String) = Calendar.getInstance(TimeZone.getTimeZone(zone)).apply { timeInMillis = instant }
            engine.now = { at("Asia/Shanghai") }
            check(engine.status().getString("reason").isEmpty()) { "Giờ Thượng Hải trong khung giờ phải khả dụng: ${engine.status()}" }
            // Nhắc nhở "khung giờ khả dụng" trên trang học tập phải theo lịch tuần, không kẹt ở windowStart/windowEnd cũ (mặc định 18:30–20:00)
            check(engine.status().getString("scheduleText") == "Thứ 2–CN 09:00–10:00") { "Văn bản khung giờ khả dụng phải sinh theo lịch tuần: ${engine.status()}" }
            store.saveConfig(JSONObject().put("allDay", true))
            check(engine.status().getString("scheduleText") == "Khả dụng cả ngày") { "Ở chế độ cả ngày phải hiển thị Khả dụng cả ngày" }
            store.saveConfig(JSONObject().put("allDay", false))
            check(engine.status().getString("scheduleText") == "Thứ 2–CN 09:00–10:00") { "Sau khi tắt chế độ cả ngày văn bản phải quay lại" }
            engine.now = { at("America/New_York") }
            check(engine.status().getString("reason") == "schedule") { "Giờ New York ngoài khung giờ phải khóa: ${engine.status()}" }
            engine.now = { at("UTC") }
            val utc = engine.status()
            check(utc.getString("reason") == "schedule")
            // "Lần khả dụng tiếp theo" hiển thị theo múi giờ cấu hình, không phải múi giờ thiết bị
            check(utc.optString("nextAtText").let { it.contains("/") && it.endsWith(":00") }) { "Văn bản lần khả dụng tiếp theo: $utc" }
            val fourAm = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                set(2026, Calendar.JANUARY, 5, 4, 0, 0);set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            check(DeviceClock.format(fourAm, store) == "05/01 12:00") { "UTC 04:00 ở Thượng Hải phải là 12:00" }
            // Hôm nay và ngày mai ghi "Hôm nay / Ngày mai" (Issue #147), xa hơn vẫn hiển thị ngày
            val realNow = System.currentTimeMillis()
            check(DeviceClock.format(realNow, store).startsWith("Hôm nay ")) { "Trong ngày phải hiển thị Hôm nay: ${DeviceClock.format(realNow, store)}" }
            check(DeviceClock.format(realNow + 86400000L, store).startsWith("Ngày mai ")) { "Ngày hôm sau phải hiển thị Ngày mai: ${DeviceClock.format(realNow + 86400000L, store)}" }
            check(DeviceClock.format(realNow + 3 * 86400000L, store).contains("/")) { "Xa hơn vẫn hiển thị ngày: ${DeviceClock.format(realNow + 3 * 86400000L, store)}" }
        } finally {
            engine.now = { DeviceClock.calendar(store) }
            store.saveConfig(JSONObject().put("timezone", before))
        }
    }
    private fun answer(round: JSONObject, selection: Int) = JSONObject().put("roundId", round.getString("id"))
        .put("nonce", round.getString("nonce")).put("selections", JSONArray().put(selection))
    private fun bootFreeInterval(context: Context) {
        val name = "boot-free-interval-regression.db"
        context.deleteDatabase(name)
        var store = LocalStore(context, name)
        try {
            val minute = 60_000L
            var bootId = 1
            var elapsed = 20 * minute
            val firstGrantAt = System.currentTimeMillis()
            var wall = firstGrantAt
            fun policy() = TimePolicy(store, { elapsed }, { wall }) { bootId }

            var engine = LearningEngine(store)
            check(store.config().getInt("bootFreeIntervalMinutes") == 0)
            engine.saveConfig(JSONObject().put("bootFreeMinutes", 30).put("bootFreeIntervalMinutes", 120)
                .put("dailyMinutes", 90))
            check(runCatching {
                engine.saveConfig(JSONObject().put("bootFreeIntervalMinutes", 1441))
            }.exceptionOrNull() is IllegalArgumentException)
            var time = policy()
            time.awake(store.config(), true)
            check(engine.status().getLong("bootFreeSeconds") == 1800L)
            engine.consume(5000)

            elapsed += minute
            wall += 180 * minute
            time.awake(store.config(), false)
            time.awake(store.config(), true)
            check(engine.status().getLong("bootFreeSeconds") == 1795L) { "Sửa giờ hệ thống trong cùng lần bật máy không được cấp sớm" }

            store.close()
            store = LocalStore(context, name)
            engine = LearningEngine(store)
            time = policy()
            bootId++
            elapsed = 5000
            wall = firstGrantAt + 30 * minute
            time.awake(store.config(), true)
            check(engine.status().getLong("bootFreeSeconds") == 1795L) { "Sau khi khởi động nguội phải giữ lại số dư gốc" }
            repeat(359) { engine.consume(5000) }
            check(engine.status().getString("reason") == "timeup")
            check(engine.status().getDouble("usedMinutes") == 30.0)

            bootId++
            wall = firstGrantAt - minute
            time.awake(store.config(), true)
            check(engine.status().getString("reason") == "timeup") { "Sau khi khởi động lại, lùi ngày không được cấp lại" }
            wall = firstGrantAt + 120 * minute - 1
            time.awake(store.config(), false)
            time.awake(store.config(), true)
            check(engine.status().getString("reason") == "timeup") { "Trước khi hết khoảng giãn cách không được cấp" }

            wall++
            policy().awake(store.config(), true)
            check(engine.status().getString("reason") == "timeup") { "Sau khi hết khoảng giãn cách, mở lại dịch vụ không được tự động cấp" }
            time.awake(store.config(), false)
            time.awake(store.config(), true)
            check(engine.status().getLong("bootFreeSeconds") == 1800L) { "Sau khi hết khoảng giãn cách, lần đánh thức tiếp theo mới cấp" }
            check(engine.status().getDouble("usedMinutes") == 30.0)

            engine.saveConfig(JSONObject().put("bootFreeIntervalMinutes", 0))
            engine.consume(5000)
            time.awake(store.config(), false)
            time.awake(store.config(), true)
            check(engine.status().getLong("bootFreeSeconds") == 1800L) { "Khi khoảng giãn cách bằng 0 vẫn giữ cấp mỗi lần đánh thức" }
        } finally {
            store.close()
            context.deleteDatabase(name)
        }
    }

    private fun businessClock(context: Context) {
        fun at(day: Int, hour: Int, minute: Int = 0): Long =
            Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai")).apply {
                clear()
                set(2030, Calendar.JANUARY, day, hour, minute)
            }.timeInMillis

        val wall = at(6, 20)
        val networkTime = at(7, 9, 10)
        val legacy = DeviceClock.read(Build.VERSION_CODES.S_V2, { error("Hệ thống cũ không được gọi đồng hồ mạng") }, { wall })
        check(legacy == DeviceClock.Reading(wall, DeviceClock.Source.SYSTEM))
        val preferred = DeviceClock.read(Build.VERSION_CODES.TIRAMISU, { networkTime }, { error("Khi có giờ mạng không được lùi về giờ hệ thống") })
        check(preferred == DeviceClock.Reading(networkTime, DeviceClock.Source.NETWORK))

        var network: Long? = null
        val name = "business-clock-regression.db"
        context.deleteDatabase(name)
        val store = LocalStore(context, name) {
            DeviceClock.read(Build.VERSION_CODES.TIRAMISU, { network }, { wall })
        }
        try {
            val engine = LearningEngine(store)
            val slots = JSONArray(List(7) { "0".repeat(18) + "11" + "0".repeat(28) })
            engine.saveConfig(JSONObject().put("timezone", "Asia/Shanghai").put("holidayMode", "normal")
                .put("dailyFreeMinutes", 30).put("allDay", false).put("weekSlots", slots))
            check(store.clockReading() == legacy && store.startOfToday() == at(6, 0))
            check(engine.status().getString("reason") == "schedule")
            store.set("used_ms", "1800000")
            store.set("free_quota_ms", "0")
            store.set("free_used_ms", "1800000")

            network = at(7, 11)
            val rollover = engine.status()
            check(store.startOfToday() == at(7, 0) && store.get("usage_day") == at(7, 0).toString())
            check(rollover.getLong("freeQuotaSeconds") == 1800L && rollover.getDouble("usedMinutes") == 0.0)
            check(rollover.getString("reason") == "schedule" && rollover.getLong("nextAvailableAt") == at(8, 9))

            network = networkTime
            check(engine.status().getBoolean("canExit"))
            store.logEvent("quiz_pass", JSONObject())
            check(store.recentEvents(1).getJSONObject(0).getLong("ts") == networkTime)
            check(store.roundsDoneToday() == 1 && store.todayStats().getInt("rounds") == 1)
            val history = store.historyDays(2)
            check(history.getJSONObject(0).getInt("rounds") == 1)
            check(history.getJSONObject(1).getInt("rounds") == 0)
            engine.consume(5000)

            network = null
            engine.status()
            check(store.get("usage_day") == at(7, 0).toString()) { "Khi lùi về ngày hệ thống cũ phải giữ lại ngày đã ghi sổ" }
            network = networkTime
            check(engine.status().getLong("freeQuotaSeconds") == 1795L)
        } finally {
            store.close()
            context.deleteDatabase(name)
        }
    }

    private fun networkCorrectsFutureUsageDay(context: Context) {
        fun at(day: Int, hour: Int = 0): Long =
            Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai")).apply {
                clear()
                set(2030, Calendar.JANUARY, day, hour, 0)
            }.timeInMillis

        val name = "future-usage-day.db"
        context.deleteDatabase(name)
        var network: Long? = null
        val store = LocalStore(context, name) {
            DeviceClock.read(Build.VERSION_CODES.TIRAMISU, { network }, { at(20, 9) })
        }
        try {
            store.saveConfig(JSONObject().put("timezone", "Asia/Shanghai").put("dailyMinutes", 120)
                .put("dailyFreeMinutes", 30).put("bootFreeMinutes", 0))
            var engine = LearningEngine(store)
            engine.consume(5000)
            engine.remote("credit", 5, "test")
            store.logEvent("quiz_pass", JSONObject())
            check(store.get("usage_day") == at(20).toString())
            check(store.get("usage_day_source") == DeviceClock.Source.SYSTEM.id)
            check(engine.status().getInt("roundsDoneToday") == 1)
            engine.flushUsage()

            // CSDL phiên bản cũ có hạn mức và bản ghi sự kiện, nhưng không có nguồn đồng hồ và số lượt.
            store.writableDatabase.delete("kv", "k IN (?, ?)", arrayOf("usage_day_source", "usage_day_rounds"))
            val foreignUsageDay = JSONObject().put("format", "studyontv-backup")
                .put("kv", JSONObject().put("usage_day_rounds", "90").put("usage_day_source", "network")
                    .put("usage_day_rejected_system", at(5).toString()))
            store.restoreBackup(foreignUsageDay, "merge")
            check(store.get("usage_day_source").isEmpty() && store.get("usage_day_rounds").isEmpty() &&
                store.get("usage_day_rejected_system").isEmpty()) { "Khi gộp không được ghi siêu dữ liệu của sổ cái khác vào máy này" }
            network = at(7, 9)
            val corrected = engine.status()
            check(store.get("usage_day") == at(7).toString())
            check(store.get("usage_day_source") == DeviceClock.Source.NETWORK.id)
            check(corrected.getLong("freeQuotaSeconds") == 1795L && corrected.getDouble("usedMinutes") == 5000 / 60000.0)
            check(store.get("credit_ms") == "300000" && store.get("cap_adjust_ms") == "300000")
            check(store.get("free_used_ms") == "5000")
            check(corrected.getInt("roundsDoneToday") == 1 && store.todayStats().getInt("rounds") == 1)
            check(store.todayStats().getDouble("usedMinutes") == 0.0) { "Thống kê hôm nay không được chứa dấu thời gian tương lai" }

            network = null
            engine = LearningEngine(store)
            check(engine.status().getLong("freeQuotaSeconds") == 1795L) { "Dùng lại ngày hệ thống tương lai đã được hiệu chỉnh không được cấp bù hạn mức" }
            store.logEvent("quiz_pass", JSONObject())
            check(engine.status().getInt("roundsDoneToday") == 2) { "Lượt mới hoàn thành vẫn phải tính vào ngày ghi sổ hiện tại" }
            check(store.get("usage_day") == at(7).toString())

            val backup = JSONObject().put("format", "studyontv-backup")
                .put("kv", JSONObject().put("usage_day_rounds", "90"))
                .put("events", JSONArray()
                    .put(JSONObject().put("type", "quiz_pass").put("ts", at(7, 11)))
                    .put(JSONObject().put("type", "quiz_pass").put("ts", at(6, 11))))
            store.restoreBackup(backup, "merge")
            store.restoreBackup(backup, "merge")
            check(engine.status().getInt("roundsDoneToday") == 3) { "Khi gộp chỉ cộng dồn sự kiện ngày ghi sổ thực sự thêm mới" }

            network = at(8, 9)
            val nextDay = engine.status()
            check(store.get("usage_day") == at(8).toString())
            check(nextDay.getLong("freeQuotaSeconds") == 1800L && nextDay.getDouble("usedMinutes") == 0.0)
            check(nextDay.getInt("roundsDoneToday") == 0 && store.todayStats().getInt("rounds") == 0)
        } finally {
            store.close()
            context.deleteDatabase(name)
        }
    }

    private fun dailyQuotaSurvivesClockRollback(context: Context) {
        val name = "daily-quota-clock-regression.db"
        context.deleteDatabase(name)
        var store = LocalStore(context, name)
        try {
            val today = store.startOfToday()
            val rollbackDay = today - TimeUnit.DAYS.toMillis(3650)
            val tomorrow = today + TimeUnit.DAYS.toMillis(1)
            var day = today
            fun usageEvents(): List<Long> {
                return store.readableDatabase.rawQuery("SELECT payload FROM events WHERE type='usage' ORDER BY id", null).use { cursor ->
                    buildList {
                        while (cursor.moveToNext()) add(JSONObject(cursor.getString(0)).getLong("milliseconds"))
                    }
                }
            }
            var engine = LearningEngine(store) { day }
            engine.saveConfig(JSONObject().put("dailyFreeMinutes", 30).put("bootFreeMinutes", 0)
                .put("dailyMinutes", 120))
            val used = (30 * 60_000L - 5000).toString()
            store.set("free_quota_ms", "5000")
            store.set("free_used_ms", used)
            store.set("used_ms", used)
            engine.consume(5000)
            check(engine.status().getString("reason") == "timeup")

            store.close()
            store = LocalStore(context, name)
            day = rollbackDay
            engine = LearningEngine(store) { day }
            engine.awake(true)
            val beforeSync = engine.status()
            check(beforeSync.getString("reason") == "timeup")
            check(beforeSync.getLong("freeQuotaSeconds") == 0L)
            check(beforeSync.getDouble("usedMinutes") == 30.0)
            check(store.get("usage_day") == today.toString())

            day = today
            val afterSync = engine.status()
            check(afterSync.getString("reason") == "timeup")
            check(afterSync.getLong("freeQuotaSeconds") == 0L)
            check(afterSync.getDouble("usedMinutes") == 30.0)
            check(!afterSync.getBoolean("canExit"))

            engine.remote("credit", 5, "test")
            day = rollbackDay
            val adjusted = engine.status()
            check(adjusted.getLong("remainingSeconds") == 300L)
            check(adjusted.getDouble("todayLimitMinutes") == 125.0)
            check(store.get("credit_ms") == "300000" && store.get("cap_adjust_ms") == "300000")
            day = today
            engine.consume(5000)
            val recorded = usageEvents()
            check(recorded == listOf(5000L)) { "Phần lẻ dưới 30 giây vẫn phải nằm trong bộ nhớ" }

            day = tomorrow
            val db = store.writableDatabase
            db.beginTransaction()
            try {
                val activeDay = engine.status()
                check(activeDay.getLong("remainingSeconds") == 295L)
                check(store.get("usage_day") == today.toString())
                check(usageEvents() == recorded) { "Truy vấn trạng thái trong giao dịch không được ghi phần lẻ thời lượng ra ngoài" }
            } finally {
                db.endTransaction()
            }

            val nextDay = engine.status()
            check(nextDay.getLong("freeQuotaSeconds") == 1800L)
            check(nextDay.getDouble("usedMinutes") == 0.0)
            check(nextDay.getBoolean("canExit") && engine.exitSnapshot.canExit)
            check(engine.start(fromGate = true).getBoolean("watching")) { "Sau khi hạn mức miễn phí vào tài khoản, trang chặn vẫn đang mở không được ra đề lại" }
            check(store.get("credit_ms") == "0" && store.get("cap_adjust_ms") == "0")
            engine.consume(5000)
            check(engine.status().getLong("freeQuotaSeconds") == 1795L)
            check(usageEvents() == recorded + 5000L) { "Khi sang ngày mới, phần lẻ thời lượng phải được ghi đúng một lần" }
        } finally {
            store.close()
            context.deleteDatabase(name)
        }
    }

    private fun videoSettlementAcrossMidnight(context: Context) {
        val name = "midnight-video-settlement.db"
        context.deleteDatabase(name)
        val store = LocalStore(context, name)
        try {
            val today = store.startOfToday()
            val tomorrow = today + TimeUnit.DAYS.toMillis(1)
            var day = today
            var advanceAfterSample = false
            val engine = LearningEngine(store) {
                val sampled = day
                if (advanceAfterSample) {
                    day = tomorrow
                    advanceAfterSample = false
                }
                sampled
            }
            engine.saveConfig(JSONObject().put("learningContent", "video").put("videoMinutes", 1)
                .put("sessionMinutes", 10).put("educationalVideos", JSONArray().put("https://example.test/video.mp4")))
            val lessonId = engine.start().getJSONObject("videoLesson").getString("id")
            val lesson = JSONObject(store.get("video_lesson"))
            store.set("video_lesson", lesson.put("watchedMs", lesson.getLong("requiredMs")).toString())

            advanceAfterSample = true
            val settled = engine.completeVideo(lessonId)
            check(settled.getDouble("rewardMinutes") == 10.0)
            check(settled.getJSONObject("status").getLong("remainingSeconds") == 600L) { "Phản hồi quyết toán giữ nguyên ngày ghi sổ lúc bắt đầu giao dịch" }
            check(store.roundsInDay(today) == 1)
            check(engine.status().getLong("remainingSeconds") == 0L)
            check(store.get("usage_day") == tomorrow.toString())
            check(runCatching { engine.completeVideo(lessonId) }.exceptionOrNull() is IllegalArgumentException)
            check(store.roundsInDay(today) == 1) { "Quyết toán qua nửa đêm chỉ được phát thưởng một lần" }
        } finally {
            store.close()
            context.deleteDatabase(name)
        }
    }

    private fun expire(store: LocalStore, key: String) {
        store.set(key, JSONObject().put("boot", -1).put("atElapsed", 0).put("untilElapsed", SystemClock.elapsedRealtime() - 1).put("until", 0).toString())
    }
}
