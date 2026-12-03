package com.studyontv.tv

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL

/**
 * Kho bộ đề trực tuyến: đọc chỉ mục từ nguồn bộ đề chia sẻ ([index.json]) để phụ huynh chọn và nhập về máy.
 *
 * Lưu ý: mặc định trỏ tới kho chỉ mục cộng đồng (có thể không khả dụng khi ngoại tuyến hoặc bị chặn trong chế độ EU Local-Only);
 * mọi lỗi mạng hoặc dữ liệu không hợp lệ đều được bắt an toàn và trả về thông báo tiếng Việt.
 */
object BankMarket {
    const val DEFAULT_INDEX = "https://cdn.jsdelivr.net/gh/drhuutrung91-art/StudyOnTV-vi@main/data/banks/index.json"
    private const val MAX_BYTES = 20_000_000
    private const val STORE_KEY = "bank_market_sources"

    private fun saved(store: LocalStore): JSONArray = try {
        JSONObject(store.get(STORE_KEY, "{}")).optJSONArray("items") ?: JSONArray()
    } catch (_: Exception) {
        JSONArray()
    }

    fun settings(store: LocalStore): JSONArray = JSONArray().apply {
        put(JSONObject().put("name", "Bộ đề chính thức").put("url", DEFAULT_INDEX).put("official", true))
        val custom = saved(store)
        for (i in 0 until custom.length()) put(custom.getJSONObject(i))
    }

    private fun persist(store: LocalStore, items: JSONArray) {
        store.set(STORE_KEY, JSONObject().put("items", items).toString())
    }

    fun addSource(store: LocalStore, name: String, url: String): JSONObject {
        val cleanUrl = validate(url).toString()
        // Bảng điều khiển chỉ yêu cầu nhập địa chỉ, tên lấy theo hostname để dễ nhận biết trong danh sách
        val cleanName = name.trim().ifEmpty { URL(cleanUrl).host ?: "Nguồn bộ đề tùy chỉnh" }.take(40)
        val items = saved(store)
        if (settings(store).let { all -> (0 until all.length()).any { all.getJSONObject(it).optString("url") == cleanUrl } })
            throw IllegalArgumentException("Địa chỉ này đã được thêm rồi")
        require(items.length() < 20) { "Tối đa thêm 20 nguồn bộ đề" }
        items.put(JSONObject().put("name", cleanName).put("url", cleanUrl))
        persist(store, items)
        return JSONObject().put("sources", settings(store))
    }

    fun removeSource(store: LocalStore, url: String): JSONObject {
        val target = url.trim()
        val items = JSONArray()
        val old = saved(store)
        for (i in 0 until old.length()) {
            val item = old.getJSONObject(i)
            if (item.optString("url") != target) items.put(item)
        }
        persist(store, items)
        return JSONObject().put("sources", settings(store))
    }

    /** Gộp tất cả bộ đề từ các nguồn thành một danh sách; một nguồn lỗi không ảnh hưởng đến nguồn khác */
    fun market(store: LocalStore): JSONObject {
        val banks = JSONArray()
        val failed = JSONArray()
        val seen = HashSet<String>()
        val sources = settings(store)
        for (i in 0 until sources.length()) {
            val source = sources.getJSONObject(i)
            val name = source.optString("name")
            try {
                val root = JSONObject(fetchText(source.getString("url")))
                val list = root.optJSONArray("banks") ?: root.optJSONArray("items") ?: JSONArray()
                for (j in 0 until list.length()) {
                    val bank = list.optJSONObject(j) ?: continue
                    val url = bank.optString("url").trim()
                    if (url.isEmpty() || !seen.add(url)) continue
                    banks.put(JSONObject(bank.toString()).put("source", name))
                }
            } catch (e: Exception) {
                failed.put(JSONObject().put("source", name).put("message", e.message ?: "Tải thất bại"))
            }
        }
        return JSONObject().put("sources", sources).put("banks", banks).put("failed", failed)
    }

    /** Tải một tệp bộ đề và phân tích thành JSON (mảng hoặc {items:[...]} đều được) */
    fun json(url: String): Any {
        val text = fetchText(url)
        return try {
            if (text.trimStart().startsWith("[")) JSONArray(text) else JSONObject(text)
        } catch (e: Exception) {
            throw IllegalArgumentException("Địa chỉ này không trả về JSON bộ đề hợp lệ")
        }
    }

    private fun validate(raw: String): URL {
        LocalOnlyGuard.requireLocalUrl(raw, "nguồn bộ đề")
        val url = URL(raw.trim())
        require(url.userInfo == null) { "Địa chỉ không được chứa tên người dùng và mật khẩu" }
        require(url.toString().length <= 2048) { "Địa chỉ quá dài" }
        val ok = url.protocol == "https" || (url.protocol == "http" && isLocal(url.host))
        require(ok) { "Địa chỉ mạng công cộng phải dùng https; địa chỉ mạng LAN có thể dùng http" }
        return url
    }

    /** Chỉ cho phép http khi tất cả địa chỉ phân giải được đều thuộc mạng nội bộ / máy cục bộ, tránh bản ghi DNS hỗn hợp tải nội dung mạng công cộng không mã hóa */
    internal fun areAllPrivate(addresses: Array<InetAddress>): Boolean =
        addresses.isNotEmpty() && addresses.all { it.isLoopbackAddress || it.isSiteLocalAddress || it.isLinkLocalAddress }

    private fun isLocal(host: String): Boolean {
        if (host.equals("localhost", true) || host.endsWith(".local") || host.endsWith(".lan")) return true
        return try {
            areAllPrivate(InetAddress.getAllByName(host))
        } catch (_: Exception) { false }
    }

    /**
     * Cùng một tệp cũng có bản sao trên mirror Gitee: kết nối trực tiếp tới jsDelivr / raw.githubusercontent.com tại một số khu vực hay bị quá thời gian.
     * Chỉ ánh xạ địa chỉ của kho bộ đề chính thức; nguồn bộ đề do phụ huynh tự nhập giữ nguyên.
     */
    internal fun giteeMirror(url: String): String? {
        val match = Regex("^https://(?:cdn\\.jsdelivr\\.net/gh|raw\\.githubusercontent\\.com)/(chadyi/StudyOnTV-banks)(?:@main|/main)/(.+)$").find(url) ?: return null
        return "https://gitee.com/${match.groupValues[1]}/raw/main/${match.groupValues[2]}"
    }

    /** Lần trước đi qua mirror thành công thì thử mirror trước để đỡ tốn 8 giây chờ hết giờ mỗi lần */
    @Volatile
    private var mirrorFirst = false

    private fun fetchText(raw: String): String {
        val primary = raw.trim()
        val mirror = giteeMirror(primary)
        val order = if (mirror == null) listOf(primary) else if (mirrorFirst) listOf(mirror, primary) else listOf(primary, mirror)
        var last: Exception? = null
        for (candidate in order) {
            try {
                val text = download(candidate)
                mirrorFirst = candidate == mirror
                return text
            } catch (e: Exception) {
                last = e
            }
        }
        throw IllegalArgumentException(last?.message ?: "Tải xuống thất bại")
    }

    private fun download(raw: String): String {
        var current = validate(raw)
        var connection = current.openConnection() as HttpURLConnection
        return try {
            var code: Int
            var redirects = 0
            while (true) {
                connection.connectTimeout = 8_000
                connection.readTimeout = 15_000
                connection.instanceFollowRedirects = false
                connection.setRequestProperty("User-Agent", "StudyOnTV/${BuildConfig.VERSION_NAME}")
                code = connection.responseCode
                if (code !in listOf(301, 302, 303, 307, 308)) break
                require(redirects++ < 5) { "Chuyển hướng quá nhiều lần" }
                val loc = connection.getHeaderField("Location") ?: break
                val next = validate(URL(current, loc).toString())
                connection.disconnect()
                current = next
                connection = current.openConnection() as HttpURLConnection
            }
            require(code in 200..299) { "Máy chủ trả về HTTP $code" }
            connection.inputStream.use { input ->
                val buffer = ByteArrayOutputStream()
                val chunk = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(chunk)
                    if (read < 0) break
                    buffer.write(chunk, 0, read)
                    require(buffer.size() <= MAX_BYTES) { "Tệp bộ đề vượt quá 20 MB" }
                }
                buffer.toString("UTF-8").removePrefix("﻿").trim()
            }
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: Exception) {
            throw IllegalArgumentException("Tải xuống thất bại: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            connection.disconnect()
        }
    }
}
