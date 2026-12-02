package com.studyontv.tv

import android.content.Context
import org.json.JSONObject
import java.io.FileNotFoundException
import java.util.Calendar
import java.util.Locale

/**
 * Ngày nghỉ lễ Việt Nam: luôn đọc từ dữ liệu tích hợp sẵn trong `assets/holidays/$year.json`
 * và lưu bộ nhớ đệm cục bộ; không gửi yêu cầu mạng ra ngoài và không tải lịch Trung Quốc.
 */
object HolidayService {
    private val LEGACY_REMOTE_SOURCES = setOf("jiejiari", "jsDelivr", "ghproxy")

    private fun prefs(context: Context) = context.getSharedPreferences("holidays", Context.MODE_PRIVATE)
    @Volatile private var memo: JSONObject? = null

    fun cached(context: Context): JSONObject {
        memo?.let { return it }
        val data = try { JSONObject(prefs(context).getString("data", "{}") ?: "{}") } catch (_: Exception) { JSONObject() }
        val source = data.optString("source", "")
        val dates = data.optJSONObject("dates")
        val needsBundledLoad = dates == null || dates.length() == 0 || source in LEGACY_REMOTE_SOURCES
        if (needsBundledLoad) {
            val year = Calendar.getInstance().get(Calendar.YEAR)
            val loaded = loadBundled(context, year)
            if (loaded != null) return loaded
        }
        memo = data
        return data
    }

    fun isHoliday(context: Context, cal: Calendar): Boolean = try {
        val dates = cached(context).optJSONObject("dates") ?: return false
        dates.has(dayKey(cal))
    } catch (_: Exception) { false }

    private fun dayKey(cal: Calendar): String = String.format(Locale.US, "%04d-%02d-%02d",
        cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))

    fun info(context: Context): JSONObject {
        val data = cached(context)
        val dates = data.optJSONObject("dates") ?: JSONObject()
        return JSONObject().put("year", data.optInt("year", 0)).put("count", dates.length())
            .put("fetchedAt", data.optLong("fetchedAt", 0)).put("source", data.optString("source", "")).put("dates", dates)
    }

    /** Nạp dữ liệu ngày nghỉ lễ Việt Nam từ `assets/holidays/$year.json`; nếu chưa có năm này thì trả về danh sách trống an toàn. */
    fun fetch(context: Context, year: Int): JSONObject {
        require(year in 2000..2100) { "Năm không hợp lệ" }
        return loadBundled(context, year)
            ?: save(context, year, JSONObject(), "Chưa có dữ liệu ngày lễ tích hợp cho năm $year")
    }

    private fun loadBundled(context: Context, year: Int): JSONObject? {
        return try {
            val text = context.assets.open("holidays/$year.json").use { it.readBytes().toString(Charsets.UTF_8) }
            val dates = parse(JSONObject(text))
            save(context, year, dates, "Dữ liệu tích hợp (Việt Nam)")
        } catch (_: FileNotFoundException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun save(context: Context, year: Int, dates: JSONObject, source: String): JSONObject {
        val data = JSONObject().put("year", year).put("dates", dates)
            .put("source", source).put("fetchedAt", System.currentTimeMillis())
        prefs(context).edit().putString("data", data.toString()).commit()
        memo = data
        return info(context)
    }

    /** Hỗ trợ cả mảng `days` và dạng ánh xạ theo từng ngày. */
    private fun parse(root: JSONObject): JSONObject {
        val dates = JSONObject()
        val days = root.optJSONArray("days")
        if (days != null) {
            for (i in 0 until days.length()) {
                val item = days.optJSONObject(i) ?: continue
                if (!item.optBoolean("isOffDay", false)) continue
                val date = item.optString("date")
                if (date.isNotEmpty()) dates.put(date, item.optString("name").ifEmpty { "Ngày lễ" })
            }
            return dates
        }
        val keys = root.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val item = root.optJSONObject(key) ?: continue
            if (!item.optBoolean("isOffDay", false)) continue
            val date = item.optString("date").ifEmpty { key }
            if (date.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}"))) dates.put(date, item.optString("name").ifEmpty { "Ngày lễ" })
        }
        return dates
    }
}
