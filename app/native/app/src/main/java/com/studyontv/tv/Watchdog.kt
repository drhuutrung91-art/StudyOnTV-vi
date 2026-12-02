package com.studyontv.tv

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import org.json.JSONObject

/**
 * "Con đường thứ hai" cho tự khởi chạy khi bật máy và chạy thường trực:
 * - Nhiều TV / Android Box nội địa mặc định chặn broadcast khởi động của ứng dụng bên thứ ba (cần cho phép trong "Quản lý tự khởi chạy"),
 *   tác vụ định kỳ bền vững của hệ thống (JobScheduler, setPersisted) sẽ được hệ thống lập lịch lại sau khi bật máy để làm phương án dự phòng;
 * - Sau khi dịch vụ quản lý bị dọn dẹp, muộn nhất 15 phút sẽ được kéo dậy lại từ đây (khi bật dịch vụ trợ năng sẽ nhanh hơn).
 * Đồng thời ghi nhận sau mỗi lần bật máy dịch vụ đã khởi động bằng cách nào và mất bao lâu, để bảng phụ huynh dựa vào đó cảnh báo "Tự khởi chạy có thể đã bị chặn".
 */
class Watchdog : JobService() {
    override fun onStartJob(params: JobParameters?): Boolean {
        GateService.ensureRunning(this, "job")
        return false
    }
    override fun onStopJob(params: JobParameters?): Boolean = true

    companion object {
        private const val JOB_ID = 7301

        fun schedule(context: Context) {
            try {
                val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
                if (scheduler.allPendingJobs.any { it.id == JOB_ID }) return
                scheduler.schedule(JobInfo.Builder(JOB_ID, ComponentName(context, Watchdog::class.java))
                    .setPeriodic(15 * 60 * 1000L).setPersisted(true).build())
            } catch (e: Exception) { android.util.Log.w("StudyOnTV", "Cannot schedule watchdog", e) }
        }

        /**
         * Lớp dự phòng thứ hai: một số firmware nội địa hạn chế JobScheduler (ngắt thẳng tác vụ trong chính sách tiết kiệm pin),
         * nhưng cho phép đánh thức qua AlarmManager. Ở đây dùng báo thức không chính xác (không cần thêm bất kỳ quyền nào) gọi dậy mỗi 15 phút,
         * sau khi tiến trình bị giết muộn nhất khoảng 20 phút có thể kéo lại được, tỷ lệ thành công cao hơn máy chỉ dùng JobScheduler.
         */
        fun scheduleAlarm(context: Context) {
            try {
                val manager = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
                val intent = android.content.Intent(context, BootReceiver::class.java).setAction(REVIVE_ACTION)
                val pending = android.app.PendingIntent.getBroadcast(context, 7302, intent,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
                manager.setInexactRepeating(android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + 5 * 60 * 1000L, 15 * 60 * 1000L, pending)
            } catch (e: Exception) { android.util.Log.w("StudyOnTV", "Cannot schedule revive alarm", e) }
        }

        const val REVIVE_ACTION = "com.studyontv.tv.REVIVE"

        fun bootCount(context: Context): Int = try {
            android.provider.Settings.Global.getInt(context.contentResolver, "boot_count", -1)
        } catch (_: Throwable) { -1 }

        private fun prefs(context: Context) = context.getSharedPreferences("sotv_boot", Context.MODE_PRIVATE)

        fun bootBroadcast(context: Context) {
            prefs(context).edit().putInt("broadcast_boot", bootCount(context))
                .putLong("broadcast_after", SystemClock.elapsedRealtime()).apply()
        }

        /** Ghi một lần khi khởi động dịch vụ lần đầu tiên trong lần bật máy này */
        fun serviceStarted(context: Context, via: String) {
            val boot = bootCount(context)
            val p = prefs(context)
            // Mới cài lần đầu hoặc vừa cập nhật: lần bật máy này chưa trải qua sự kiện "bật máy", phải chờ lần khởi động lại tiếp theo mới đánh giá được
            if (!p.contains("service_boot") || via == "update") p.edit().putInt("install_boot", boot).apply()
            if (p.getInt("service_boot", -2) == boot && boot != -1) return
            p.edit().putInt("service_boot", boot).putString("service_via", via)
                .putLong("service_after", SystemClock.elapsedRealtime()).apply()
        }

        fun report(context: Context): JSONObject {
            val p = prefs(context)
            val boot = bootCount(context)
            val sameBoot = boot != -1 && p.getInt("service_boot", -2) == boot
            val broadcast = boot != -1 && p.getInt("broadcast_boot", -2) == boot
            val after = if (sameBoot) p.getLong("service_after", 0) / 1000 else -1
            // Broadcast khởi động đã tới, hoặc dịch vụ khởi động trong vòng 3 phút sau khi bật máy, đều tính là tự khởi chạy bình thường
            val ok = broadcast || (sameBoot && after in 0..180)
            val pending = !ok && boot != -1 && p.getInt("install_boot", -2) == boot
            return JSONObject().put("ok", ok).put("bootBroadcast", broadcast).put("startedAfterSeconds", after)
                .put("via", if (sameBoot) p.getString("service_via", "") else "")
                .put("uptimeMinutes", SystemClock.elapsedRealtime() / 60000)
                .put("accessibility", WatchAccessibilityService.connected)
                .put("known", boot != -1).put("pending", pending)
        }
    }
}
