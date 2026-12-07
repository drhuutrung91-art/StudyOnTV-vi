package com.studyontv.tv

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.RejectedExecutionException

/** Route quản lý ngân hàng câu hỏi, sổ câu sai và kho luyện thêm, kho đề trực tuyến/tự động đồng bộ và chấm bài tự luận. */
internal fun LanServer.registerQuestionRoutes() {
    router.post("/api/questions/generate") { ctx ->
        val input = try { JSONObject(ctx.body.ifEmpty { "{}" }) } catch (_: Exception) { return@post json(ctx, 200, err("bad_json")) }
        try {
            json(ctx, 202, generationJobs.start(store.activeChild(), input))
        } catch (_: RejectedExecutionException) {
            json(ctx, 429, err("generation_busy").put("message", "Đang có nhiều yêu cầu tạo đề, vui lòng thử lại sau"))
        }
    }
    router.prefixGet("/api/questions/generate/") { ctx ->
        val id = LanServer.decodePathSegment(ctx.path.removePrefix("/api/questions/generate/"))
        val job = generationJobs.status(id)
        if (job == null) json(ctx, 404, err("generation_not_found").put("message", "Yêu cầu tạo đề đã hết hạn, vui lòng tạo lại"))
        else json(ctx, 200, job)
    }
    router.get("/api/questions") { ctx ->
        val q = ctx.query
        val all = q["all"] == "1" || q["enabledOnly"] == "false"
        val answerStatus = when {
            q["answerStatus"] == "mastered" -> QuestionAnswerStatus.MASTERED
            q["wrong"] == "1" -> QuestionAnswerStatus.WRONG
            else -> QuestionAnswerStatus.ALL
        }
        val child = store.activeChild()
        json(ctx, 200, store.questionPage(
            subject = q["subject"], level = q["level"], bank = q["bank"], search = q["search"],
            type = q["type"], difficulty = q["difficulty"]?.toIntOrNull(),
            answerStatus = answerStatus, enabledOnly = !all,
            sortBy = q["sort"] ?: "random",
            limit = q["limit"]?.toIntOrNull() ?: 500,
            offset = q["offset"]?.toIntOrNull() ?: 0,
            inlineMedia = q["inlineMedia"] == "1", child = child
        ).put("activeChild", child))
    }
    router.get("/api/questions/meta") { ctx ->
        json(ctx, 200, store.questionMeta())
    }
    router.get("/api/coverage") { ctx ->
        val gradeSubjects = LocalStore.parseGradeSubjects(store.config().optJSONObject("gradeSubjects"))
        json(ctx, 200, store.coverage(ctx.query["sample"]?.toIntOrNull()?.coerceIn(1, 100) ?: 20, gradeSubjects = gradeSubjects))
    }
    router.get("/api/wrong-questions") { ctx ->
        val q = ctx.query
        json(ctx, 200, store.listWrongQuestions(
            subject = q["subject"],
            level = q["level"],
            bank = q["bank"],
            q = q["q"]
        ))
    }
    router.post("/api/wrong-questions/master") { ctx ->
        val input = JSONObject(ctx.body.ifEmpty { "{}" })
        val all = input.optBoolean("all", false)
        val idsArr = input.optJSONArray("ids")
        val ids = if (idsArr != null) (0 until idsArr.length()).map { idsArr.optString(it) }.filter { it.isNotBlank() } else emptyList()
        val updated = store.markWrongMastered(ids = ids, all = all)
        json(ctx, 200, JSONObject().put("ok", true).put("updated", updated).put("study", store.studySummary()))
    }
    router.post("/api/wrong-questions/extra-pool") { ctx ->
        val input = JSONObject(ctx.body.ifEmpty { "{}" })
        val idsArr = input.optJSONArray("ids") ?: JSONArray()
        val ids = (0 until idsArr.length()).map { idsArr.optString(it) }.filter { it.isNotBlank() }
        val result = DeviceRuntime.learning.addWrongToExtraPool(ids)
        GateService.refreshNow()
        json(ctx, 200, result)
    }
    router.post("/api/extra-pool/clear") { ctx ->
        val result = DeviceRuntime.learning.clearExtraPool()
        GateService.refreshNow()
        json(ctx, 200, result)
    }
    router.post("/api/questions/pause") { ctx ->
        val input = JSONObject(ctx.body)
        val ids = input.getJSONArray("ids")
        val enabled = input.optBoolean("enabled", false)
        require(ids.length() in 1..50000) { "Vui lòng chọn câu hỏi" }
        val updated = DeviceRuntime.learning.setQuestionsEnabled(
            (0 until ids.length()).map { ids.getString(it) }, enabled, ctx.query["expectedChild"]
        )
        GateService.refreshNow()
        json(ctx, 200, JSONObject().put("ok", true).put("updated", updated))
    }
    router.post("/api/questions") { ctx ->
        val payload = try { JSONObject(ctx.body) } catch (_: Exception) { return@post json(ctx, 200, err("bad_json")) }
        if (payload.has("items")) {
            val rawItems = payload.getJSONArray("items")
            val filtered = JSONArray()
            var filteredOut = 0
            for (i in 0 until rawItems.length()) {
                val item = rawItems.optJSONObject(i)
                val t = item?.optString("type", "single") ?: "single"
                if (t == "text" || t == "subjective") filteredOut++ else filtered.put(rawItems.get(i))
            }
            if (filtered.length() == 0) {
                return@post json(ctx, 200, JSONObject().put("ok", true).put("added", 0).put("skipped", filteredOut))
            }
            val result = store.importQuestions(filtered, payload.optBoolean("skipDuplicates"))
            return@post json(ctx, 200, JSONObject().put("ok", true)
                .put("added", result.getInt("added")).put("skipped", result.getInt("skipped") + filteredOut))
        }
        val singleType = payload.optString("type", "single")
        if (singleType == "text" || singleType == "subjective") {
            return@post json(ctx, 200, JSONObject().put("error", "bad_question")
                .put("message", "Chỉ hỗ trợ câu hỏi trắc nghiệm (chọn 1, nhiều đáp án, Đúng/Sai); đã tắt dạng điền từ và tự luận"))
        }
        try {
            val id = store.upsertQuestion(payload)
            store.logEvent("question_added", JSONObject().put("id", id))
            json(ctx, 200, JSONObject().put("ok", true).put("id", id))
        } catch (e: IllegalArgumentException) {
            json(ctx, 200, JSONObject().put("error", "bad_question").put("message", e.message ?: ""))
        }
    }
    router.get("/api/bank-automation") { ctx -> json(ctx, 200, BankAutomation.settings(store)) }
    router.put("/api/bank-automation") { ctx -> json(ctx, 200, BankAutomation.save(store, JSONObject(ctx.body))) }
    router.get("/api/banks/market") { ctx -> json(ctx, 200, BankMarket.market(store)) }
    router.post("/api/banks/sources") { ctx ->
        val payload = JSONObject(ctx.body.ifEmpty { "{}" })
        json(ctx, 200, BankMarket.addSource(store, payload.optString("name"), payload.optString("url")))
    }
    router.delete("/api/banks/sources") { ctx ->
        val payload = JSONObject(ctx.body.ifEmpty { "{}" })
        json(ctx, 200, BankMarket.removeSource(store, payload.optString("url")))
    }
    router.post("/api/banks/fetch") { ctx ->
        val payload = JSONObject(ctx.body.ifEmpty { "{}" })
        json(ctx, 200, JSONObject().put("ok", true).put("data", BankMarket.json(payload.optString("url"))))
    }
    router.post("/api/bank-automation/sync") { ctx ->
        BankAutomation.start(store)
        json(ctx, 200, BankAutomation.settings(store))
    }
    router.delete("/api/questions/bank") { ctx ->
        val input = JSONObject(ctx.body)
        require(input.optBoolean("confirm")) { "Vui lòng xác nhận xóa bộ đề" }
        val deleted = DeviceRuntime.learning.clearQuestions(input.getString("bank"))
        GateService.refreshNow()
        json(ctx, 200, JSONObject().put("deleted", deleted))
    }
    router.post("/api/questions/clear") { ctx ->
        require(JSONObject(ctx.body).optBoolean("confirm")) { "Vui lòng xác nhận xóa toàn bộ bộ đề" }
        val deleted = DeviceRuntime.learning.clearQuestions()
        GateService.refreshNow()
        json(ctx, 200, JSONObject().put("deleted", deleted))
    }
    router.post("/api/questions/delete") { ctx ->
        val ids = JSONObject(ctx.body).getJSONArray("ids")
        require(ids.length() in 1..50000) { "Vui lòng chọn câu hỏi cần xóa" }
        val deleted = DeviceRuntime.learning.deleteQuestions(
            (0 until ids.length()).map { ids.getString(it) }, ctx.query["expectedChild"]
        )
        GateService.refreshNow()
        json(ctx, 200, JSONObject().put("ok", true).put("deleted", deleted))
    }
    router.prefixDelete("/api/questions/") { ctx ->
        val id = LanServer.decodePathSegment(ctx.path.removePrefix("/api/questions/"))
        val deleted = DeviceRuntime.learning.deleteQuestions(listOf(id), ctx.query["expectedChild"])
        GateService.refreshNow()
        json(ctx, 200, JSONObject().put("ok", deleted > 0))
    }
    router.get("/api/reviews") { ctx ->
        val items = store.reviews(ctx.query["state"] ?: "pending", ctx.query["child"]?.takeIf { it.isNotEmpty() })
        // Ảnh viết tay đã được lưu ra đĩa với đường dẫn ngắn /api/media/<sha256>.png; chế độ xem summary chỉ cần đánh dấu hasDrawing và bỏ trường đường dẫn
        if (ctx.query["view"] == "summary") for (i in 0 until items.length()) {
            val input = items.getJSONObject(i).optJSONObject("input") ?: continue
            if (input.optString("drawing").isNotEmpty()) input.put("hasDrawing", true)
            input.remove("drawing")
        }
        json(ctx, 200, JSONObject().put("items", items))
    }
    router.prefixGet("/api/reviews/") { ctx ->
        val id = LanServer.decodePathSegment(ctx.path.removePrefix("/api/reviews/").substringBefore('/'))
        val review = store.review(id) ?: return@prefixGet json(ctx, 404, err("not_found"))
        json(ctx, 200, review)
    }
    router.prefixPost("/api/reviews/") { ctx ->
        val id = LanServer.decodePathSegment(ctx.path.removePrefix("/api/reviews/").substringBefore('/'))
        if (ctx.path.endsWith("/retry")) {
            require(store.review(id) != null) { "Câu hỏi không tồn tại" }
            GradingService.enqueue(store, DeviceRuntime.learning, id)
            return@prefixPost json(ctx, 200, JSONObject().put("ok", true))
        }
        val decision = JSONObject(ctx.body)
        json(ctx, 200, DeviceRuntime.learning.grade(id, decision.getDouble("score"), decision.optString("feedback"), "parent_or_agent"))
    }
}
