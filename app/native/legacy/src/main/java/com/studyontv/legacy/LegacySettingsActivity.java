package com.studyontv.legacy;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Cài đặt phụ huynh PoC: PIN 4 chữ số cố định, mặc định 1234; nhấn phím menu hoặc nút trên lớp phủ chặn để vào. */
public class LegacySettingsActivity extends Activity {
    private EditText minutes;
    private EditText start;
    private EditText end;
    private CheckBox allDay;
    private TextView status;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        askPin();
    }

    private void askPin() {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint("Mặc định 1234");
        new AlertDialog.Builder(this)
                .setTitle("Xác minh phụ huynh")
                .setView(input)
                .setCancelable(false)
                .setPositiveButton("Vào", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        if (input.getText().toString().equals(LegacyPrefs.pin(LegacySettingsActivity.this))) {
                            showForm();
                        } else {
                            Toast.makeText(LegacySettingsActivity.this, "Sai mật khẩu", Toast.LENGTH_SHORT).show();
                            finish();
                        }
                    }
                })
                .setNegativeButton("Hủy", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        finish();
                    }
                })
                .show();
    }

    private void showForm() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(40), dp(28), dp(40), dp(28));
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("Quản lý bản cũ · Cài đặt phụ huynh");
        title.setTextSize(24);
        title.setGravity(Gravity.START);
        root.addView(title);

        status = new TextView(this);
        status.setTextSize(16);
        status.setPadding(0, dp(12), 0, dp(12));
        root.addView(status);

        minutes = numberField(root, "Số phút mỗi ngày (0 = khóa ngay)", String.valueOf(LegacyPrefs.dailyMinutes(this)));
        start = textField(root, "Giờ bắt đầu cho phép (HH:mm)", LegacyPrefs.windowStart(this));
        end = textField(root, "Giờ kết thúc cho phép (HH:mm)", LegacyPrefs.windowEnd(this));

        allDay = new CheckBox(this);
        allDay.setText("Cho phép cả ngày");
        allDay.setChecked(LegacyPrefs.allDay(this));
        root.addView(allDay);

        Button save = new Button(this);
        save.setText("Lưu cài đặt");
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { save(); }
        });
        root.addView(save, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button reset = new Button(this);
        reset.setText("Đặt lại thời gian hôm nay");
        reset.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                LegacyPrefs.resetToday(LegacySettingsActivity.this);
                refreshStatus();
                Toast.makeText(LegacySettingsActivity.this, "Đã đặt lại thời gian hôm nay", Toast.LENGTH_SHORT).show();
            }
        });
        root.addView(reset, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button unlock = new Button(this);
        unlock.setText("Mở khóa tạm 30 phút");
        unlock.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                LegacyPrefs.setUnlockUntil(LegacySettingsActivity.this,
                        System.currentTimeMillis() + 30 * 60 * 1000L);
                Toast.makeText(LegacySettingsActivity.this, "Đã mở khóa 30 phút", Toast.LENGTH_SHORT).show();
                finish();
            }
        });
        root.addView(unlock, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView note = new TextView(this);
        note.setText("Ghi chú: Thời gian sử dụng tính khi màn hình bật và không ở trong ứng dụng này; trên Android cũ không thể chặn gỡ cài đặt hoàn toàn.");
        note.setTextSize(13);
        note.setPadding(0, dp(20), 0, 0);
        root.addView(note);

        setContentView(scroll);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        refreshStatus();
    }

    private EditText numberField(LinearLayout root, String label, String value) {
        TextView title = new TextView(this);
        title.setText(label);
        title.setPadding(0, dp(14), 0, dp(4));
        root.addView(title);
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setText(value);
        root.addView(input);
        return input;
    }

    private EditText textField(LinearLayout root, String label, String value) {
        TextView title = new TextView(this);
        title.setText(label);
        title.setPadding(0, dp(14), 0, dp(4));
        root.addView(title);
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(value);
        root.addView(input);
        return input;
    }

    private void save() {
        int limit;
        try {
            limit = Integer.parseInt(minutes.getText().toString().trim());
        } catch (NumberFormatException error) {
            Toast.makeText(this, "Vui lòng nhập số phút hợp lệ", Toast.LENGTH_SHORT).show();
            return;
        }
        if (limit < 0 || limit > 480) {
            Toast.makeText(this, "Số phút phải nằm trong khoảng 0–480", Toast.LENGTH_SHORT).show();
            return;
        }
        String startText = start.getText().toString().trim();
        String endText = end.getText().toString().trim();
        if (!startText.matches("([01][0-9]|2[0-3]):[0-5][0-9]")
                || !endText.matches("([01][0-9]|2[0-3]):[0-5][0-9]")) {
            Toast.makeText(this, "Định dạng giờ phải là HH:mm", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!allDay.isChecked() && startText.equals(endText)) {
            Toast.makeText(this, "Giờ bắt đầu và kết thúc không được trùng nhau", Toast.LENGTH_SHORT).show();
            return;
        }
        LegacyPrefs.setDailyMinutes(this, limit);
        LegacyPrefs.setWindow(this, startText, endText);
        LegacyPrefs.setAllDay(this, allDay.isChecked());
        refreshStatus();
        Toast.makeText(this, "Đã lưu", Toast.LENGTH_SHORT).show();
    }

    private void refreshStatus() {
        if (status == null) return;
        int used = (int) Math.ceil(LegacyPrefs.usedSeconds(this) / 60.0);
        long unlock = LegacyPrefs.unlockUntil(this);
        String extra = unlock > System.currentTimeMillis()
                ? "; mở khóa tạm còn " + Math.max(1, (unlock - System.currentTimeMillis()) / 60000L) + " phút"
                : "";
        status.setText("Hôm nay đã dùng " + used + " phút / giới hạn " + LegacyPrefs.dailyMinutes(this) + " phút" + extra);
    }

    @Override protected void onResume() {
        super.onResume();
        LegacyApp.enter();
        LegacyServiceStarter.start(this);
        refreshStatus();
    }

    @Override protected void onPause() {
        LegacyApp.leave();
        super.onPause();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
