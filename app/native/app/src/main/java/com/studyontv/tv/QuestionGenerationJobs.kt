package com.studyontv.tv

import org.json.JSONArray
import org.json.JSONObject
import java.io.Closeable
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** AI 请求与 HTTP 工作线程隔离；任务、输入及已完成结果均有界，切换孩子不改变任务归属。 */
internal class QuestionGenerationJobs(
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
    private val generate: (String, JSONObject) -> JSONObject
) : Closeable {
    private class Job(val id: String, val child: String, var state: String = "queued", var finishedAt: Long = 0, var result: JSONObject? = null, var message: String = "")
    private val jobs = LinkedHashMap<String, Job>()
    private var closed = false
    private val pool = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue(2), { r ->
        Thread(r, "sotv-question-generation").apply { isDaemon = true }
    }, ThreadPoolExecutor.AbortPolicy())

    @Synchronized
    fun start(child: String, input: JSONObject): JSONObject {
        prune(reserveSlot = true)
        if (closed) throw RejectedExecutionException()
        val clean = boundedInput(input)
        val job = Job(UUID.randomUUID().toString(), child)
        jobs[job.id] = job
        try {
            pool.execute {
                synchronized(this) { if (closed) return@execute; job.state = "running" }
                try {
                    val result = generate(job.child, clean)
                    synchronized(this) {
                        if (!closed) { job.result = result; job.state = "done"; job.finishedAt = nowMs() }
                    }
                } catch (e: Exception) {
                    synchronized(this) {
                        job.state = "failed"; job.message = (e.message ?: "Tạo câu hỏi thất bại").take(500); job.finishedAt = nowMs()
                    }
                }
            }
        } catch (e: RejectedExecutionException) {
            jobs.remove(job.id)
            throw e
        }
        return snapshot(job)
    }

    @Synchronized
    fun status(id: String): JSONObject? {
        prune()
        return jobs[id]?.let(::snapshot)
    }

    private fun snapshot(job: Job): JSONObject = JSONObject().put("ok", true).put("jobId", job.id).put("state", job.state).apply {
        job.result?.let { put("result", JSONObject(it.toString())) }
        if (job.message.isNotEmpty()) put("message", job.message)
    }

    private fun prune(reserveSlot: Boolean = false) {
        val now = nowMs()
        val expired = jobs.values.filter { it.state in listOf("done", "failed") && now - it.finishedAt >= 15 * 60_000L }.map { it.id }
        expired.forEach { jobs.remove(it) }
        while (reserveSlot && jobs.size >= 8) {
            val oldest = jobs.values.firstOrNull { it.state in listOf("done", "failed") } ?: break
            jobs.remove(oldest.id)
        }
    }

    override fun close() {
        synchronized(this) { closed = true; jobs.clear() }
        pool.shutdownNow()
    }

    private fun boundedInput(input: JSONObject): JSONObject = JSONObject().apply {
        for ((key, limit) in listOf("topic" to 200, "subject" to 32, "level" to 32, "bank" to 64, "difficulty" to 16, "extra" to 300)) {
            if (input.has(key)) put(key, input.optString(key).trim().take(limit))
        }
        put("count", input.optInt("count", 5).coerceIn(1, 20))
        put("fromWrongBook", input.optBoolean("fromWrongBook", false))
        put("withTip", input.optBoolean("withTip", true))
        put("skipDuplicates", input.optBoolean("skipDuplicates", true))
        input.optJSONArray("types")?.let { types ->
            val allowed = setOf("single", "multiple", "boolean", "text", "subjective")
            put("types", JSONArray((0 until minOf(types.length(), 20)).map { types.optString(it) }.filter { it in allowed }.distinct()))
        }
        input.optJSONArray("weakQuestions")?.let { questions ->
            put("weakQuestions", JSONArray().also { out ->
                for (i in 0 until minOf(questions.length(), 8)) questions.optJSONObject(i)?.let { q ->
                    out.put(JSONObject().put("q", q.optString("q").take(180)).put("tip", q.optString("tip").take(100)).put("subject", q.optString("subject").take(32)))
                }
            })
        }
    }
}
