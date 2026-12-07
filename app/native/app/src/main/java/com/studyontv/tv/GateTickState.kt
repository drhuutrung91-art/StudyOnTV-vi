package com.studyontv.tv

/**
 * Ảnh chụp thực tế của một tick (dữ liệu thuần, không tác dụng phụ).
 *
 * Tách ra để "đếm giờ, tắt tiếng, bật Gate, huy hiệu đếm ngược" đọc cùng một bản phán đoán, không tự tính riêng lẻ nữa
 * (#110 đồng nguồn tắt tiếng và bật Gate, #17 thiếu năng lực, #93 nhận diện foreground thất bại đều tổng hợp tại đây).
 */
data class GateTickState(
    val at: Long,
    val free: Boolean,
    val awake: Boolean,
    val screenOn: Boolean,
    val monitoring: Boolean,
    val canOverlay: Boolean,
    val ownForeground: Boolean,
    val foregroundPackage: String?,
    /** Trong tick này có nên có một Gate không (dùng chung cho tắt tiếng và bật màn hình chặn) */
    val gateExpected: Boolean,
    val gateReason: String,
    val settingsBlocked: Boolean,
    /** Có tính vào thời lượng sử dụng hay không */
    val active: Boolean,
    /** Có tình huống cần chặn hay không (ứng dụng foreground không được miễn trừ) */
    val protecting: Boolean,
    /** Phát hiện cửa sổ nổi / PiP của ứng dụng bên thứ ba đang nổi đè lên trang học hoặc màn hình chính trên điện thoại/máy tính bảng */
    val floatingCoexist: Boolean = false
)
