package com.studyontv.legacy;

import android.app.ActivityManager;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;

import java.util.List;
import java.util.Locale;

/**
 * PoC kiểm soát toàn máy cho Android 4.x: foreground service + nhận diện tiền cảnh qua getRunningTasks + lớp phủ chặn toàn màn hình.
 * Hệ thống cũ không có UsageStatsManager; getRunningTasks(1) dưới API 21 lấy được Activity trên cùng thực tế.
 */
public class LegacyService extends Service {
    private static final String TAG = "LegacyService";
    private static final String CHANNEL = "legacy_control";
    private static final long POLL_MS = 3000L;
    /** Chu kỳ watchdog: sau khi tiến trình bị kill, tối đa khoảng 1 phút sẽ được báo thức hệ thống kéo lại. */
    private static final long WATCHDOG_MS = 60_000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private LegacyGate gate;
    private long ticks;
    private boolean polling;

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            try {
                evaluate();
            } catch (RuntimeException error) {
                Log.e(TAG, "poll failed", error);
            } finally {
                handler.postDelayed(this, POLL_MS);
            }
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        gate = new LegacyGate(this);
        startInForeground();
        startPolling();
        scheduleWatchdog();
        Log.i(TAG, "service created");
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        startInForeground();
        startPolling();
        return START_STICKY;
    }

    private void startPolling() {
        if (polling) return;
        polling = true;
        handler.post(poll);
    }

    @Override public void onDestroy() {
        handler.removeCallbacks(poll);
        if (gate != null) gate.hide();
        Log.i(TAG, "service destroyed");
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }

    private void evaluate() {
        long now = System.currentTimeMillis();
        boolean screenOn = isScreenOn();
        String top = topPackage();
        boolean ownTop = top != null && getPackageName().equals(top);
        boolean selfVisible = LegacyApp.visible() && (top == null || ownTop);
        boolean gated = shouldGate(now);
        boolean counting = screenOn && !selfVisible && !gated;

        if (counting) {
            LegacyPrefs.addUsedSeconds(this, POLL_MS / 1000L);
            gated = shouldGate(now);
        }

        if (!screenOn) {
            gate.hide();
        } else if (gated && !selfVisible) {
            gate.show(gateMessage(now));
        } else {
            gate.hide();
        }

        if (ticks++ % 5 == 0) {
            Log.i(TAG, String.format(Locale.US,
                    "screen=%s top=%s self=%s used=%ds limit=%dm gated=%s",
                    screenOn, top, selfVisible, LegacyPrefs.usedSeconds(this),
                    LegacyPrefs.dailyMinutes(this), gated));
        }
    }

    private boolean shouldGate(long now) {
        if (LegacyPrefs.unlockUntil(this) > now) return false;
        if (!LegacyPrefs.inWindow(this, now)) return true;
        return LegacyPrefs.usedSeconds(this) >= LegacyPrefs.dailyMinutes(this) * 60L;
    }

    private String gateMessage(long now) {
        if (!LegacyPrefs.inWindow(this, now)) {
            if (!LegacyPrefs.allDay(this)) {
                return "Hiện chưa đến khung giờ được phép xem (" + LegacyPrefs.windowStart(this) + "–"
                        + LegacyPrefs.windowEnd(this) + ")";
            }
        }
        int used = (int) Math.ceil(LegacyPrefs.usedSeconds(this) / 60.0);
        int limit = LegacyPrefs.dailyMinutes(this);
        return "Hôm nay đã dùng " + used + " phút, giới hạn " + limit + " phút";
    }

    private boolean isScreenOn() {
        PowerManager power = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (power == null) return true;
        if (Build.VERSION.SDK_INT >= 20) return Power20.isInteractive(power);
        return power.isScreenOn();
    }

    /** Tách thành lớp riêng để tránh Dalvik trên Android 4.x phân giải phương thức API 20 khi nạp lớp dịch vụ. */
    @android.annotation.TargetApi(20)
    private static final class Power20 {
        static boolean isInteractive(PowerManager power) {
            return power.isInteractive();
        }
    }

    /** Sau khi tiến trình bị kill sẽ được báo thức hệ thống kéo lại; đặt trùng cùng một PendingIntent sẽ ghi đè báo thức cũ. */
    private void scheduleWatchdog() {
        AlarmManager alarms = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
        if (alarms == null) return;
        Intent intent = new Intent(this, LegacyWatchdogReceiver.class);
        intent.setAction(LegacyWatchdogReceiver.ACTION);
        PendingIntent pending = PendingIntent.getBroadcast(this, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
        try {
            alarms.setRepeating(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + WATCHDOG_MS,
                    WATCHDOG_MS, pending);
            Log.i(TAG, "watchdog scheduled");
        } catch (RuntimeException error) {
            Log.w(TAG, "cannot schedule watchdog", error);
        }
    }

    /** Dưới API 21 trả về Activity trên cùng thực tế; từ 21+ chỉ trả về chính ứng dụng này, khi đó dùng LegacyApp.visible để bọc lót. */
    @SuppressWarnings("deprecation")
    private String topPackage() {
        try {
            ActivityManager manager = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            if (manager == null) return null;
            List<ActivityManager.RunningTaskInfo> tasks = manager.getRunningTasks(1);
            if (tasks != null && !tasks.isEmpty() && tasks.get(0).topActivity != null) {
                return tasks.get(0).topActivity.getPackageName();
            }
        } catch (SecurityException error) {
            Log.w(TAG, "GET_TASKS denied", error);
        } catch (RuntimeException error) {
            Log.w(TAG, "getRunningTasks failed", error);
        }
        return null;
    }

    private void startInForeground() {
        Notification notification = buildNotification();
        try {
            startForeground(1, notification);
        } catch (RuntimeException error) {
            Log.e(TAG, "startForeground failed", error);
        }
    }

    private Notification buildNotification() {
        PendingIntent pending = PendingIntent.getActivity(this, 0,
                new Intent(this, LegacyActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
        if (Build.VERSION.SDK_INT >= 26) {
            return Notification26.build(this, pending);
        }
        return new Notification.Builder(this)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle("Học Trước Xem Sau · Bản cũ đang chạy")
                .setContentText("Đang kiểm tra ứng dụng mở và thời gian sử dụng hôm nay")
                .setContentIntent(pending)
                .setOngoing(true)
                .getNotification();
    }

    /** Tách thành lớp riêng để tránh Dalvik trên Android 4.x phân giải hàm tạo API 26 khi nạp lớp dịch vụ. */
    @android.annotation.TargetApi(26)
    private static final class Notification26 {
        static Notification build(Context context, PendingIntent pending) {
            NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager != null && manager.getNotificationChannel(CHANNEL) == null) {
                manager.createNotificationChannel(new NotificationChannel(
                        CHANNEL, "Quản lý bản cũ", NotificationManager.IMPORTANCE_LOW));
            }
            return new Notification.Builder(context, CHANNEL)
                    .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                    .setContentTitle("Học Trước Xem Sau · Bản cũ đang chạy")
                    .setContentText("Đang kiểm tra ứng dụng mở và thời gian sử dụng hôm nay")
                    .setContentIntent(pending)
                    .setOngoing(true)
                    .build();
        }
    }
}
