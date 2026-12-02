package com.studyontv.legacy;

/** Ghi nhận ứng dụng có trang đang hiển thị hay không, dùng để phân biệt "trẻ đang làm bài" với "nhận diện tiền cảnh không khả dụng". */
public final class LegacyApp {
    private static volatile int visible;

    private LegacyApp() {}

    public static void enter() {
        visible++;
    }

    public static void leave() {
        visible = Math.max(0, visible - 1);
    }

    public static boolean visible() {
        return visible > 0;
    }
}
