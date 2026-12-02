package com.studyontv.legacy;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/** Hệ thống cũ không có giới hạn khởi chạy nền của Android 8+, broadcast khởi động có thể kéo thẳng dịch vụ kiểm soát lên. */
public class BootReceiver extends BroadcastReceiver {
    private static final String TAG = "LegacyBoot";

    @Override public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        try {
            LegacyServiceStarter.start(context);
            Log.i(TAG, "service requested after boot");
        } catch (RuntimeException error) {
            Log.e(TAG, "cannot start service after boot", error);
        }
    }
}
