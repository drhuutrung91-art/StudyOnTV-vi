package com.studyontv.tv

/**
 * Thời lượng xem bị sót trong khoảng thời gian tiến trình bị hệ thống dọn dẹp (#148).
 *
 * Việc tính giờ phụ thuộc vào tick mỗi giây của GateService; các firmware rút gọn như XGIMI GMUI, Xiaomi thường xuyên buộc dừng tiến trình nền,
 * trong lúc tiến trình chết không có tick nào nên số dư không giảm. Người dùng trong issue đo thực tế 512 giây chỉ bị trừ 59 giây.
 *
 * Khôi phục chỉ có thể ước lượng dựa vào "heartbeat trước + hiện tại", nên chủ đích tính bảo thủ:
 *  - Dùng `min(chênh lệch elapsedRealtime, chênh lệch uptimeMillis)`: giá trị sau không tính giấc ngủ sâu nên thời gian TV chờ / tắt máy sẽ không bị trừ bù;
 *  - Thiết bị khởi động lại (cả hai đồng hồ từ lúc bật máy đều nhỏ đi) thì bỏ qua ngay;
 *  - Quá 1 giây là bắt đầu tính bù, tối đa trần 60 phút (không còn về 0 đột ngột khi vượt ngưỡng, khớp với chu kỳ hồi sinh 15 phút của Watchdog).
 *
 * Hàm thuần túy, thuận tiện cho kiểm thử hồi quy khẳng định trực tiếp các biên.
 */
object WatchGap {
    /** Nhỏ hơn hoặc bằng giá trị này đa phần là khởi động lại bình thường / heartbeat vừa ghi xong, không cần tính bù */
    const val MIN_RECOVER_MS = 1_000L
    /** Mỗi khoảng trống tiến trình chỉ tính bù tối đa 60 phút, vượt quá thì chặn trần theo mức tối đa chứ không đưa về 0 */
    const val MAX_RECOVER_MS = 60 * 60 * 1000L

    /**
     * @param lastElapsed SystemClock.elapsedRealtime() ở lần heartbeat trước
     * @param lastUptime  SystemClock.uptimeMillis() ở lần heartbeat trước
     * @return Số mili-giây cần trừ bù; 0 nghĩa là không bù
     */
    fun recoverMs(
        lastElapsed: Long,
        lastUptime: Long,
        nowElapsed: Long,
        nowUptime: Long,
        maxMs: Long = MAX_RECOVER_MS,
    ): Long {
        if (lastElapsed <= 0L || lastUptime <= 0L) return 0L
        // Thiết bị khởi động lại: bộ đếm từ lúc bật máy về 0 (hoặc bị hệ thống chỉnh nhỏ đi), cả hai bên đều không thể dùng làm thời gian liên tục
        if (nowElapsed < lastElapsed || nowUptime < lastUptime) return 0L
        val awake = minOf(nowElapsed - lastElapsed, nowUptime - lastUptime)
        if (awake <= MIN_RECOVER_MS) return 0L
        return awake.coerceAtMost(maxMs.coerceAtLeast(0L))
    }

    /** Giảm tần suất heartbeat: khi đang tính giờ ghi 5 giây một lần; khi dừng tính giờ ghi ngay một lần inactive */
    fun beatDue(lastBeatAt: Long, now: Long, counting: Boolean, alreadyInactive: Boolean): Boolean =
        counting && (lastBeatAt <= 0L || now - lastBeatAt >= 5_000L) || !counting && !alreadyInactive
}
