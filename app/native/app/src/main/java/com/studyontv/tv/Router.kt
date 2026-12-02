package com.studyontv.tv

import java.io.OutputStream

/**
 * Ngữ cảnh của một yêu cầu HTTP. Bộ xử lý route chỉ lấy đầu vào từ đây và ghi phản hồi qua [out],
 * không còn phụ thuộc vào hàng loạt biến cục bộ trong LanServer.
 */
class RouteContext(
    val method: String,
    val path: String,
    val query: Map<String, String>,
    val headers: Map<String, String>,
    val body: String,
    val out: OutputStream,
    /** Yêu cầu đến từ máy cục bộ (WebView của chính TV) */
    val local: Boolean,
    /** Yêu cầu nội bộ có kèm token thiết bị */
    val deviceAccess: Boolean,
    /** Đã xác thực qua token phụ huynh / khóa quản trị */
    val parent: Boolean,
    val token: String?,
    /** Quyền của token tích hợp; null nghĩa là không phải token tích hợp */
    val integration: IntegrationAuth.Scope?
)

/**
 * Bảng định tuyến tối giản: tìm đường dẫn chính xác trước, sau đó khớp tiền tố theo thứ tự đăng ký (như `/api/reviews/{id}`).
 * Chỉ làm nhiệm vụ phân phối, việc xác thực vẫn do LanServer thực hiện thống nhất trước khi vào route.
 */
class Router {
    private class Route(val method: String, val path: String, val prefix: Boolean, val handler: (RouteContext) -> Unit)

    private val routes = mutableListOf<Route>()

    fun get(path: String, handler: (RouteContext) -> Unit) = add("GET", path, false, handler)
    fun post(path: String, handler: (RouteContext) -> Unit) = add("POST", path, false, handler)
    fun put(path: String, handler: (RouteContext) -> Unit) = add("PUT", path, false, handler)
    fun delete(path: String, handler: (RouteContext) -> Unit) = add("DELETE", path, false, handler)
    fun prefixGet(path: String, handler: (RouteContext) -> Unit) = add("GET", path, true, handler)
    fun prefixPost(path: String, handler: (RouteContext) -> Unit) = add("POST", path, true, handler)
    fun prefixDelete(path: String, handler: (RouteContext) -> Unit) = add("DELETE", path, true, handler)

    private fun add(method: String, path: String, prefix: Boolean, handler: (RouteContext) -> Unit) {
        routes.add(Route(method, path, prefix, handler))
    }

    /** Trả về true nếu đã xử lý yêu cầu này; false để chuyển cho dịch vụ tệp tĩnh */
    fun dispatch(ctx: RouteContext): Boolean {
        routes.firstOrNull { !it.prefix && it.method == ctx.method && it.path == ctx.path }?.let {
            it.handler(ctx)
            return true
        }
        routes.firstOrNull { it.prefix && it.method == ctx.method && ctx.path.startsWith(it.path) }?.let {
            it.handler(ctx)
            return true
        }
        return false
    }
}
