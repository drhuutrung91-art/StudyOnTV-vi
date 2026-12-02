package com.studyontv.legacy;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * Watchdog định kỳ: sau khi tiến trình dịch vụ bị hệ thống hoặc bên thứ ba dọn dẹp, báo thức hệ thống sẽ kéo dịch vụ chạy lại.
 * Báo thức được LegacyService đăng ký khi tạo; khi người dùng "Buộc dừng" ứng dụng thì hệ thống cũng xóa luôn báo thức, đây là hành vi dự kiến.
 */
public class LegacyWatchdogReceiver extends BroadcastReceiver {
    private static final String TAG = "LegacyWatchdog";
    static final String ACTION = "com.studyontv.legacy.action.WATCHDOG";

    @Override public void onReceive(Context context, Intent intent) {
        try {
            LegacyServiceStarter.start(context);
            Log.i(TAG, "watchdog restarted service");
        } catch (RuntimeException error) {
            Log.e(TAG, "watchdog cannot start service", error);
        }
    }
}
