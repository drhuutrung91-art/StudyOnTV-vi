package com.studyontv.tv

import org.json.JSONArray
import org.json.JSONObject

/**
 * Danh sách trắng ứng dụng không tính giờ (nhu cầu phổ biến từ người dùng): trình bảo vệ màn hình hệ thống, ứng dụng học trực tuyến, v.v. khi ở tiền cảnh sẽ không tiêu hao hạn mức xem,
 * cũng không bật câu hỏi hay tắt tiếng. Danh sách do phụ huynh quản lý trong bảng điều khiển, trẻ không sửa được.
 */
object WatchWhitelist {
    const val MAX = 100

    /** Tên gói Android: ít nhất hai đoạn, bắt đầu bằng chữ cái, cho phép chữ số và dấu gạch dưới */
    private val PACKAGE = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")

    /** Kiểm tra hợp lệ và khử trùng lặp; tên gói không hợp lệ sẽ ném ngoại lệ ngay để saveConfig trả về hiển thị trên bảng điều khiển */
    fun normalize(raw: List<String>): List<String> {
        val out = LinkedHashSet<String>()
        for (item in raw) {
            val pkg = item.trim()
            if (pkg.isEmpty()) continue
            require(pkg.length <= 200 && PACKAGE.matches(pkg)) { "Định dạng tên gói ứng dụng không hợp lệ: ${pkg.take(60)}" }
            out.add(pkg)
        }
        require(out.size <= MAX) { "Danh sách trắng tối đa $MAX ứng dụng" }
        return out.toList()
    }

    fun of(config: JSONObject): Set<String> {
        val array = config.optJSONArray("watchWhitelist") ?: return emptySet()
        val out = HashSet<String>(array.length())
        for (i in 0 until array.length()) array.optString(i).takeIf { it.isNotEmpty() }?.let { out.add(it) }
        return out
    }

    fun toJson(packages: Collection<String>): JSONArray = JSONArray().apply { packages.forEach { put(it) } }
}
