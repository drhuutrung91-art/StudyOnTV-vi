package com.studyontv.legacy;

import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * Khởi động thống nhất dịch vụ kiểm soát. API 26+ bắt buộc đi qua startForegroundService; hệ thống cũ dùng startService.
 * Đặt lời gọi API 26 vào lớp lồng nhau riêng để tránh Dalvik trên Android 4.x phân giải phương thức thiếu khi nạp lớp đầu vào.
 */
final class LegacyServiceStarter {
    private LegacyServiceStarter() {}

    static void start(Context context) {
        Intent intent = new Intent(context, LegacyService.class);
        if (Build.VERSION.SDK_INT >= 26) {
            Start26.start(context, intent);
        } else {
            context.startService(intent);
        }
    }

    @android.annotation.TargetApi(26)
    private static final class Start26 {
        static void start(Context context, Intent intent) {
            context.startForegroundService(intent);
        }
    }
}
