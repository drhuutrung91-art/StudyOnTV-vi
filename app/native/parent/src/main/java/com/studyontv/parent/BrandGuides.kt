package com.studyontv.parent

/**
 * Hướng dẫn tra cứu nhanh 3 bước bật ADB không dây (TCP 5555) cho các dòng TV / TV Box / máy chiếu phổ biến.
 */
object BrandGuides {
    data class Guide(
        val id: String,
        val brand: String,
        val steps: List<String>,
        val tip: String
    )

    val ALL: List<Guide> = listOf(
        Guide(
            id = "xiaomi",
            brand = "Xiaomi / Redmi",
            steps = listOf(
                "Cài đặt → Giới thiệu → Nhấn liên tiếp 7 lần vào Số phiên bản",
                "Tài khoản & Bảo mật → Bật «Nguồn không xác định» và «Gỡ lỗi ADB»"
            ),
            tip = ""
        ),
        Guide(
            id = "tcl",
            brand = "TCL / Thunderbird",
            steps = listOf(
                "Cài đặt → Giới thiệu → Nhấn liên tiếp vào Số phiên bản để mở Tùy chọn nhà phát triển",
                "Tùy chọn nhà phát triển → Bật «Gỡ lỗi ADB qua mạng»"
            ),
            tip = ""
        ),
        Guide(
            id = "hisense",
            brand = "Hisense / Vidda",
            steps = listOf(
                "Cài đặt → Giới thiệu thiết bị → Nhấn liên tiếp phím OK/Xác nhận",
                "Tùy chọn nhà phát triển → Bật «Gỡ lỗi ADB»"
            ),
            tip = ""
        ),
        Guide(
            id = "skyworth",
            brand = "Skyworth / Coocaa",
            steps = listOf(
                "Cài đặt → Thông tin hệ thống → Nhấn liên tiếp 7 lần phím OK/Xác nhận",
                "Bật «Gỡ lỗi ADB»"
            ),
            tip = ""
        ),
        Guide(
            id = "sony",
            brand = "Sony",
            steps = listOf(
                "Cài đặt → Giới thiệu → Nhấn liên tiếp 7 lần vào Phiên bản hệ thống",
                "Tùy chọn nhà phát triển → Bật «Gỡ lỗi USB»"
            ),
            tip = ""
        ),
        Guide(
            id = "box",
            brand = "TV Box / Máy chiếu",
            steps = listOf(
                "Cài đặt → Giới thiệu → Nhấn liên tiếp vào Số phiên bản",
                "Tùy chọn nhà phát triển → Bật «Gỡ lỗi ADB / Gỡ lỗi mạng»"
            ),
            tip = ""
        ),
        Guide(
            id = "phone",
            brand = "Điện thoại / Máy tính bảng",
            steps = listOf(
                "Tùy chọn nhà phát triển → Bật «Gỡ lỗi không dây» để xem IP:Cổng",
                "Điền IP:Cổng ở bên dưới (nếu cổng 5555 chỉ cần điền IP)"
            ),
            tip = ""
        )
    )
}
