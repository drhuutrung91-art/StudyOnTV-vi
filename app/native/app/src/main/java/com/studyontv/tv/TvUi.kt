package com.studyontv.tv

import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Kiểu giao diện dùng chung cho các trang native (hướng dẫn cấp quyền, xác thực phụ huynh, cập nhật, nhập liệu), đồng nhất với trang học:
 * Giao diện "kids" (Tiểu học) mặc định dùng nền xanh da trời dịu mắt, chữ đậm dễ đọc và viền chọn nổi bật cho học sinh Lớp 2;
 * các chế độ Tối / Sáng / Theo hệ thống vẫn giữ nguyên và chọn được trong bảng phụ huynh.
 */
object TvUi {
    data class Palette(
        val bg: Int, val surface: Int, val surface2: Int,
        val text: Int, val text2: Int, val text3: Int,
        val focusBg: Int, val focusText: Int, val focusMuted: Int,
        val ok: Int, val warn: Int
    )

    // Giao diện Tiểu học (mặc định): nền xanh nhạt dịu mắt (#EEF6FF), thẻ trắng sạch, chữ navy đậm độ tương phản cao
    internal val KIDS = Palette(0xFFEEF6FF.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFF8E7.toInt(),
        0xFF1E293B.toInt(), 0xFF475569.toInt(), 0xFF64748B.toInt(),
        0xFFFFFFFF.toInt(), 0xFF0F172A.toInt(), 0xFF334155.toInt(),
        0xFF16A34A.toInt(), 0xFFEA580C.toInt())
    // Phương án B (tham khảo Netflix): xám trung tính; nền mục đang chọn gần như không đổi, thêm viền xám nhạt dịu mắt và phóng nhẹ, màu chữ giữ nguyên
    internal val DARK = Palette(0xFF141414.toInt(), 0xFF222222.toInt(), 0xFF2A2A2A.toInt(),
        0xFFE8E8E8.toInt(), 0xFFA3A3A3.toInt(), 0xFF6E6E6E.toInt(),
        0xFF2A2A2A.toInt(), 0xFFF0F0F0.toInt(), 0xFFB5B5B5.toInt(),
        0xFF7BC294.toInt(), 0xFFD9A066.toInt())
    internal val LIGHT = Palette(0xFFF4F4F4.toInt(), 0xFFFFFFFF.toInt(), 0xFFE9E9E9.toInt(),
        0xFF1E1E1E.toInt(), 0xFF666666.toInt(), 0xFF999999.toInt(),
        0xFFFFFFFF.toInt(), 0xFF1E1E1E.toInt(), 0xFF666666.toInt(),
        0xFF2F8A4E.toInt(), 0xFFB0703A.toInt())

    private const val KIDS_PRIMARY_BG = 0xFF2563EB.toInt()
    private const val KIDS_PRIMARY_FOCUS_BG = 0xFF1D4ED8.toInt()
    private const val KIDS_FOCUS_RING = 0xFF2563EB.toInt()
    private const val KIDS_PRIMARY_FOCUS_RING = 0xFFF59E0B.toInt()
    private const val KIDS_CARD_BORDER = 0xFFCBD5E1.toInt()

    fun systemNight(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    /** Giao diện do phụ huynh chọn trong mục "Giao diện & Phản hồi" của bảng quản trị */
    private fun mode(context: Context): String = try {
        normalizeTheme(DeviceRuntime.store.config().optString("theme"))
    } catch (_: Throwable) {
        DEFAULT_THEME
    }

    internal fun paletteFor(theme: String?, systemNight: Boolean): Palette = when (normalizeTheme(theme)) {
        "kids" -> KIDS
        "light" -> LIGHT
        "dark" -> DARK
        else -> if (systemNight) DARK else LIGHT
    }

    /** Giá trị mặc định xem LocalStore.config(): mặc định là giao diện Tiểu học ("kids") cho cả TV và điện thoại */
    fun dark(context: Context): Boolean = when (mode(context)) {
        "kids", "light" -> false
        "dark" -> true
        else -> systemNight(context)
    }

    fun isKids(context: Context): Boolean = mode(context) == "kids"

    fun palette(context: Context) = paletteFor(mode(context), systemNight(context))
    fun background(context: Context) = palette(context).bg
    fun foreground(context: Context) = palette(context).text
    fun muted(context: Context) = palette(context).text2

    fun dp(context: Context, value: Int) = (value * context.resources.displayMetrics.density).toInt()
    private fun shape(context: Context, color: Int, radius: Int, stroke: Int = 0, strokeColor: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(context, radius).toFloat()
        if (stroke > 0) setStroke(dp(context, stroke), strokeColor)
    }

    /** Phóng nhẹ + nổi lên khi được chọn (TV); trên điện thoại chỉ đổi màu nền */
    private fun lift(view: View, scale: Float) {
        if (scale == 1f) return
        val tv = DeviceBridge.isTv(view.context)
        view.onFocusChangeListener = View.OnFocusChangeListener { v, focused ->
            if (tv) v.animate().scaleX(if (focused) scale else 1f).scaleY(if (focused) scale else 1f)
                .translationZ(if (focused) dp(v.context, 10).toFloat() else 0f).setDuration(160).start()
        }
    }

    private fun focusable(context: Context, normal: Int, radius: Int): StateListDrawable {
        val p = palette(context)
        val kids = p === KIDS
        val focusStroke = if (kids) 3 else 2
        val focusColor = when {
            kids -> KIDS_FOCUS_RING
            p === DARK -> 0xB8E5E5E5.toInt()
            else -> 0x801E1E1E.toInt()
        }
        return StateListDrawable().apply {
            // Đang chọn: màu nền giữ dịu mắt + viền nổi bật, kết hợp độ phóng của lift()
            addState(intArrayOf(android.R.attr.state_focused), shape(context, p.focusBg, radius, focusStroke, focusColor))
            addState(intArrayOf(android.R.attr.state_pressed), shape(context, p.surface2, radius, 2, if (kids) KIDS_FOCUS_RING else p.text2))
            addState(intArrayOf(), if (kids) shape(context, normal, radius, 1, KIDS_CARD_BORDER) else shape(context, normal, radius))
        }
    }

    private fun kidsPrimaryBackground(context: Context, radius: Int): StateListDrawable = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), shape(context, KIDS_PRIMARY_FOCUS_BG, radius, 3, KIDS_PRIMARY_FOCUS_RING))
        addState(intArrayOf(android.R.attr.state_pressed), shape(context, KIDS_PRIMARY_FOCUS_BG, radius, 2, KIDS_PRIMARY_FOCUS_RING))
        addState(intArrayOf(), shape(context, KIDS_PRIMARY_BG, radius))
    }

    private fun textStates(focused: Int, normal: Int) = android.content.res.ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()), intArrayOf(focused, normal))

    fun text(context: Context, value: String, size: Float, color: Int = foreground(context), bold: Boolean = false) = TextView(context).apply {
        text = value; textSize = size; setTextColor(color)
        typeface = Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
        if (bold) paint.isFakeBoldText = size >= 24
    }

    fun button(context: Context, label: String, primary: Boolean = false, action: () -> Unit): Button = Button(context).apply {
        val p = palette(context)
        val kids = p === KIDS
        val tv = DeviceBridge.isTv(context)
        val radius = if (kids) 18 else 14
        text = label
        textSize = if (tv) (if (kids) 19f else 18f) else (if (kids) 17f else 16f)
        isAllCaps = false; elevation = 0f; stateListAnimator = null
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        minWidth = 0; minimumWidth = 0; minHeight = dp(context, 48); minimumHeight = dp(context, 48)
        setPadding(dp(context, 26), dp(context, 10), dp(context, 26), dp(context, 10))
        isFocusable = true
        backgroundTintList = null
        if (kids && primary) {
            background = kidsPrimaryBackground(context, radius)
            setTextColor(0xFFFFFFFF.toInt())
        } else if (tv) {
            background = focusable(context, if (primary) p.surface2 else p.surface, radius)
            setTextColor(textStates(p.focusText, p.text))
        } else {
            val normalColor = if (primary) p.text else if (kids) p.surface else p.surface2
            background = if (kids) shape(context, normalColor, radius, 1, KIDS_CARD_BORDER) else shape(context, normalColor, radius)
            setTextColor(if (primary) p.bg else p.text)
        }
        lift(this, 1.06f)
        setOnClickListener { action() }
    }

    fun field(edit: EditText) {
        val context = edit.context
        val p = palette(context)
        val kids = p === KIDS
        val radius = if (kids) 16 else 14
        edit.background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), shape(context, p.surface, radius, 2, if (kids) KIDS_FOCUS_RING else p.text))
            addState(intArrayOf(), if (kids) shape(context, p.surface, radius, 1, KIDS_CARD_BORDER) else shape(context, p.surface, radius))
        }
        edit.setTextColor(p.text); edit.setHintTextColor(p.text3)
        edit.textSize = if (DeviceBridge.isTv(context)) (if (kids) 21f else 20f) else (if (kids) 18f else 17f)
        edit.setPadding(dp(context, 18), dp(context, 16), dp(context, 18), dp(context, 16))
    }

    /**
     * Một dòng trong danh sách cài đặt (tương tự "Cài đặt" trên Apple TV): chọn được cả dòng, bên trái là biểu tượng + tiêu đề + mô tả, bên phải là trạng thái.
     * Khi được chọn, cả dòng sáng nổi lên, chữ trạng thái và mô tả đổi màu theo.
     */
    class Row(val view: LinearLayout, val status: TextView, private val icon: ImageView, private val context: Context) {
        fun setStatus(value: String, good: Boolean) {
            val p = palette(context)
            status.text = value
            status.setTextColor(textStates(p.focusText, if (good) p.ok else p.text2))
        }
    }

    fun row(context: Context, iconRes: Int, title: String, subtitle: String, action: () -> Unit): Row {
        val p = palette(context)
        val tv = DeviceBridge.isTv(context)
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            isFocusable = true; isClickable = true
            setPadding(dp(context, 22), dp(context, if (tv) 12 else 16), dp(context, 22), dp(context, if (tv) 12 else 16))
            background = focusable(context, p.surface, 16)
            setOnClickListener { action() }
        }
        val icon = ImageView(context).apply {
            setImageResource(iconRes); imageTintList = textStates(p.focusText, p.text2)
            isDuplicateParentStateEnabled = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        row.addView(icon, LinearLayout.LayoutParams(dp(context, 26), dp(context, 26)).apply { rightMargin = dp(context, 18) })
        val copy = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; isDuplicateParentStateEnabled = true }
        copy.addView(text(context, title, if (tv) 19f else 16f, bold = true).apply { setTextColor(textStates(p.focusText, p.text)); isDuplicateParentStateEnabled = true })
        copy.addView(text(context, subtitle, if (tv) 14f else 13f).apply { setTextColor(textStates(p.focusMuted, p.text2)); isDuplicateParentStateEnabled = true },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 3) })
        row.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
        val status = text(context, "", if (tv) 15f else 13f, p.text2, true).apply { isDuplicateParentStateEnabled = true; gravity = Gravity.END }
        row.addView(status, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(context, 16) })
        row.addView(text(context, "›", if (tv) 26f else 22f).apply { setTextColor(textStates(p.focusText, p.text3)); isDuplicateParentStateEnabled = true },
            LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(context, 12) })
        // Dòng danh sách không phóng to (phóng to sẽ vượt vùng cuộn và bị cắt), chỉ dùng viền để đánh dấu tiêu điểm, giống "Cài đặt" trên Apple TV
        return Row(row, status, icon, context)
    }
}
