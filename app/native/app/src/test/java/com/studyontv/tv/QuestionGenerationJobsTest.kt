package com.studyontv.tv

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class QuestionGenerationJobsTest {
    @Test
    fun slowGenerationDoesNotBlockStatusAndQueueResultsAndLifetimeAreBounded() {
        val caller = Thread.currentThread()
        val clock = AtomicLong(1_000_000L)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val finished = CountDownLatch(3)
        val jobs = QuestionGenerationJobs(nowMs = {
            if (Thread.currentThread() != caller) finished.countDown()
            clock.get()
        }) { child, input ->
            started.countDown()
            release.await()
            JSONObject().put("items", JSONArray().put(JSONObject().put("child", child).put("q", input.getString("topic"))))
        }
        try {
            val input = JSONObject().put("topic", "Toán")
            val first = jobs.start("child-a", input).getString("jobId")
            assertTrue(started.await(5, TimeUnit.SECONDS))
            input.put("topic", "Đã thay đổi")
            val second = jobs.start("child-b", JSONObject().put("topic", "Văn")).getString("jobId")
            jobs.start("child-c", JSONObject().put("topic", "Anh"))
            try { jobs.start("child-d", JSONObject()); fail("队列满时必须拒绝") }
            catch (_: RejectedExecutionException) { }
            assertEquals("running", jobs.status(first)!!.getString("state"))
            assertEquals("queued", jobs.status(second)!!.getString("state"))
            release.countDown()
            assertTrue(finished.await(5, TimeUnit.SECONDS))
            val result = jobs.status(first)!!
            assertEquals("done", result.getString("state"))
            val question = result.getJSONObject("result").getJSONArray("items").getJSONObject(0)
            assertEquals("child-a", question.getString("child"))
            assertEquals("Toán", question.getString("q"))
            question.put("q", "Không được sửa cache")
            assertEquals("Toán", jobs.status(first)!!.getJSONObject("result").getJSONArray("items").getJSONObject(0).getString("q"))
            assertEquals("child-b", jobs.status(second)!!.getJSONObject("result").getJSONArray("items").getJSONObject(0).getString("child"))
            clock.addAndGet(900_000L)
            assertNull(jobs.status(first))
        } finally { release.countDown(); jobs.close() }
        try { jobs.start("child-a", JSONObject()); fail("停止后不能提交任务") }
        catch (_: RejectedExecutionException) { }
    }
}
