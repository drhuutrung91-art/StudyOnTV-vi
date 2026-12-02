package com.studyontv.tv

import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent

/** Pause cooperative players first; keep a reversible music-stream mute for players that ignore pause. */
object MediaPause {
    private val listener = AudioManager.OnAudioFocusChangeListener { }
    // Ngoài main thread (dịch vụ trợ năng, trang phụ huynh) cũng có thể gọi release, dùng tập hợp an toàn luồng để tránh bỏ sót hoặc thêm trùng bên giữ khóa.
    private val owners = java.util.concurrent.CopyOnWriteArraySet<Context>()
    private var holding = false
    private var muted = false
    private var attempts = 0
    private var lastKey = 0L
    private var originalVolume = 0
    private var originalMuted = false
    private var lastRestoreWarnAt = 0L
    // Chỉ khi luồng media đọc được "có âm lượng và chưa bị tắt tiếng" mới cho phép đổi tắt tiếng toàn cục.
    // Thiết bị HDMI âm lượng cố định / một số TV box Amlogic có thể đọc được volume=0 (thậm chí isStreamMute=true) nhưng thực tế vẫn có tiếng,
    // trên các thiết bị này thao tác mute có thể khóa chết âm thanh toàn máy, mở khóa xong cũng không khôi phục lại được (issue #116 Tmall Magic Box M16S).
    private var canMute = false
    // Một số ít firmware tùy biến của hãng sẽ ném SecurityException(UPDATE_DEVICE_STATS) khi gọi adjustStreamVolume,
    // khi gặp lỗi này lập tức ngắt cầu chì hạ cấp phần tắt tiếng, tránh mở khóa/polling thử lại liên tục gây spam log.
    @Volatile private var muteDeniedBySystem = false
    val active: Boolean get() = owners.isNotEmpty()
    /** Số lượng bên đang giữ tắt tiếng; dùng để chẩn đoán (>1 nghĩa là có nhiều Context cùng giữ) */
    val ownerCount: Int get() = owners.size
    /** Luồng nhạc đã bị ứng dụng tắt tiếng hay chưa (trạng thái sau khi enforce lưu lại) */
    val levelMuted: Boolean get() = muted

    /**
     * Tỷ lệ âm lượng media ghi lại trước khi tắt tiếng (0..1); dùng để căn chỉnh độ lớn khi bộ đọc chuyển sang luồng âm thanh dự phòng sau khi STREAM_MUSIC bị tắt tiếng,
     * tránh việc luồng dự phòng (như luồng báo thức/trợ năng) mặc định âm lượng tối đa làm đổi câu bị to đột ngột.
     */
    @Synchronized
    fun targetMusicVolumeRatio(context: Context): Float? {
        if (!muted) return null
        val audio = audio(context) ?: return null
        val max = try { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) } catch (_: Exception) { 0 }
        if (max <= 0) return null
        val p = prefs(context)
        val desired = if (p.getBoolean("media_user_touched", false)) {
            p.getInt("media_user_volume", originalVolume)
        } else {
            originalVolume.takeIf { it > 0 } ?: p.getInt("media_original_volume", 0)
        }
        if (desired <= 0) return null
        return (desired.toFloat() / max.toFloat()).coerceIn(0f, 1f)
    }
    /** Tổng số lần ghi âm lượng tích lũy; dùng để chẩn đoán (#162 phụ huynh có thể gửi con số này để đối chiếu) */
    val writeCount: Int get() = muteWrites
    /** Thời điểm bắt đầu tắt tiếng gần nhất (elapsedRealtime), dùng để chẩn đoán "đã tắt tiếng bao lâu" */
    @Volatile var lastPauseAt: Long = 0L
        private set
    /** Lần tạm dừng gần nhất có thực sự có âm thanh đang phát hay không: #122 dùng để phán đoán "trên màn hình đang chiếu video", từ đó ưu tiên mở trang học toàn màn hình */
    @Volatile var lastPauseHadAudio: Boolean = false
        private set
    @Volatile var lastReleaseAt: Long = 0L
        private set

    private fun audio(context: Context) = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private fun prefs(context: Context) = context.getSharedPreferences("sotv", Context.MODE_PRIVATE)
    private fun sendPause(audio: AudioManager) {
        val now = SystemClock.uptimeMillis()
        audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE, 0))
        audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE, 0))
        lastKey = SystemClock.elapsedRealtime()
    }

    // Chỉ ghi âm lượng khi trạng thái thực sự cần đổi: thanh âm lượng của hãng dựa vào broadcast đổi âm lượng để hiện/ẩn (#162),
    // mỗi giây tick lại ghi đè cùng một giá trị vừa vô ích vừa làm thanh âm lượng nhấp nháy. Số lần ghi được ghi kèm vào nhật ký chẩn đoán.
    private var muteWrites = 0

    @Suppress("DEPRECATION")
    private fun setMuted(audio: AudioManager, value: Boolean) {
        val already = try {
            if (Build.VERSION.SDK_INT >= 23) audio.isStreamMute(AudioManager.STREAM_MUSIC)
            else audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
        } catch (_: Exception) { false }
        // Nếu luồng đã ở trạng thái đích thì không ghi; điều này không xung đột với việc "người dùng vừa chỉnh âm lượng bằng điều khiển",
        // trong trường hợp đó enforce sẽ đọc trạng thái ra trước rồi mới quyết định có ghi hay không.
        if (already == value) return
        muteWrites++
        Diag.info("Audio", "mute write $value (#$muteWrites)")
        if (Build.VERSION.SDK_INT >= 23) audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
            if (value) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE, 0)
        else audio.setStreamMute(AudioManager.STREAM_MUSIC, value)
    }

    private fun clearMuteRecord(context: Context) {
        prefs(context).edit().remove("media_muted").remove("media_original_volume").remove("media_original_muted")
            .remove("media_user_touched").remove("media_user_volume").remove("media_restore_attempts").commit()
    }

    private fun markMuteDenied(context: Context, where: String, error: SecurityException) {
        val first = !muteDeniedBySystem
        muteDeniedBySystem = true
        canMute = false
        muted = false
        clearMuteRecord(context)
        if (first) {
            Diag.warn("Audio", "volume control denied by firmware in $where (${error.message.orEmpty().take(120)}), disabling mute fallback")
        }
    }

    internal fun computePreRestoreVolume(originallyMuted: Boolean, touched: Boolean, savedVolume: Int, current: Int): Int? =
        if (!originallyMuted && !touched && savedVolume > 0 && current <= 0) savedVolume else null

    internal fun computePostUnmuteVolume(
        originallyMuted: Boolean,
        preWrote: Boolean,
        touched: Boolean,
        savedVolume: Int,
        userVolume: Int,
        nowVolume: Int
    ): Int? {
        if (originallyMuted) return null
        if (touched && userVolume > 0 && nowVolume != userVolume && (nowVolume <= 0 || nowVolume == savedVolume)) {
            return userVolume
        }
        // Khi chưa từng ghi trả âm lượng, ghi lại một lần theo mức hiện tại một cách lũy đẳng để làm mới trạng thái tắt tiếng kênh audio_hal tầng dưới trên các firmware như Sony BRAVIA (#197)
        if (!preWrote && nowVolume > 0) return nowVolume
        return null
    }

    @Synchronized
    @Suppress("DEPRECATION")
    fun pause(context: Context) {
        if (owners.contains(context)) return
        val audio = audio(context) ?: return
        if (owners.isNotEmpty()) { owners.add(context); Diag.info("Audio", "add owner (${owners.size}), already active"); return }
        recover(context)
        try {
            originalVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            originalMuted = if (Build.VERSION.SDK_INT >= 23) audio.isStreamMute(AudioManager.STREAM_MUSIC) else originalVolume == 0
            canMute = !muteDeniedBySystem && originalVolume > 0 && !originalMuted
            attempts = 0
            lastKey = SystemClock.elapsedRealtime()
            lastPauseAt = lastKey
            owners.add(context)
            val ownSpeech = SpeechReader.speakingRecently()
            lastPauseHadAudio = audio.isMusicActive && !ownSpeech
            Diag.info("Audio", "pause start volume=$originalVolume muted=$originalMuted canMute=$canMute api=${Build.VERSION.SDK_INT} music=${audio.isMusicActive} ownSpeech=$ownSpeech owners=${owners.size}")
            if (audio.isMusicActive && !ownSpeech) { sendPause(audio); attempts = 1 }
            holding = audio.requestAudioFocus(listener, AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } catch (e: Exception) { android.util.Log.w("StudyOnTV", "Pause media failed", e) }
    }

    @Synchronized
    fun enforce(context: Context) {
        if (!active) return
        // Đọc câu hỏi / âm thanh câu hỏi chạy qua STREAM_MUSIC; trong lúc đọc và khoảng đệm ngắn sau khi kết thúc không được phán đoán nhầm thành "trình phát nền phớt lờ lệnh tạm dừng" để rồi tắt tiếng (#168)
        if (SpeechReader.speakingRecently()) return
        val audio = audio(context) ?: return
        try {
            if (!audio.isMusicActive) return
            if (muted) {
                // A volume key can undo stream mute while the quiz is still covering the player.
                val audible = if (Build.VERSION.SDK_INT >= 23) !audio.isStreamMute(AudioManager.STREAM_MUSIC)
                    else audio.getStreamVolume(AudioManager.STREAM_MUSIC) > 0
                if (audible) {
                    // Phím âm lượng trên điều khiển sẽ bỏ tắt tiếng trước rồi mới chỉnh mức: ghi lại âm lượng của người dùng lúc này,
                    // khi mở khóa lấy theo mức đó, không được ghi đè lại bằng giá trị cũ trước khi tắt tiếng (lỗi kẹt âm lượng ở mức 17 do người dùng phản ánh).
                    val p = prefs(context)
                    val nowVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                    if (!p.getBoolean("media_user_touched", false) || p.getInt("media_user_volume", -1) != nowVolume) {
                        p.edit().putBoolean("media_user_touched", true).putInt("media_user_volume", nowVolume).apply()
                    }
                    setMuted(audio, true)
                }
                return
            }
            if (SystemClock.elapsedRealtime() - lastKey < 3000) return
            if (!canMute) {
                // Đọc âm lượng bằng 0: có thể vốn dĩ không có tiếng, cũng có thể là thiết bị âm lượng cố định. Tiếp tục thử tạm dừng,
                // nhưng tuyệt đối không ghi tắt tiếng toàn cục để tránh khóa chết âm thanh toàn máy.
                if (attempts < 2) { sendPause(audio); attempts++ }
                return
            }
            if (attempts < 2) { sendPause(audio); attempts++; return }
            // Commit the recovery record before changing global audio state.
            if (!prefs(context).edit().putBoolean("media_muted", true)
                    .putInt("media_original_volume", originalVolume)
                    .putBoolean("media_original_muted", originalMuted)
                    .putBoolean("media_user_touched", false)
                    .putInt("media_user_volume", 0)
                    .putInt("media_restore_attempts", 0).commit()) return
            muted = true
            setMuted(audio, true)
            Diag.warn("Audio", "enforce: player ignored pause, muted music stream (original volume=$originalVolume, originally muted=$originalMuted)")
        } catch (e: SecurityException) {
            markMuteDenied(context, "enforce", e)
        } catch (e: Exception) { android.util.Log.w("StudyOnTV", "Enforce pause failed", e) }
    }

    @Suppress("DEPRECATION")
    private fun restore(context: Context): Boolean {
        val state = prefs(context)
        if (!state.getBoolean("media_muted", false)) {
            muted = false
            return true
        }
        val audio = audio(context) ?: return false
        return try {
            val wasMuted = state.getBoolean("media_original_muted", false)
            // Thiết bị TV / HDMI có thể dùng âm lượng cố định, hệ thống đọc được âm lượng media bằng 0 nhưng thực tế vẫn có tiếng.
            // Trong trường hợp này không được ghi trả âm lượng về 0, chỉ cần gỡ tắt tiếng do ứng dụng đặt là được, nếu không sau khi mở khóa sẽ bị mất tiếng mãi.
            val savedVolume = state.getInt("media_original_volume", 0)
            // Chỉ khi âm lượng gốc bằng 0 + trạng thái gốc tắt tiếng mới xem là "người dùng vốn đã tắt tiếng"; đọc ra âm lượng dương nhưng vẫn báo cờ tắt tiếng
            // thường là thiết bị báo sai, bắt buộc phải khôi phục, nếu không chỉ sau một lần hiện câu hỏi là cả máy mất tiếng luôn.
            val originallyMuted = wasMuted && savedVolume <= 0
            val touched = state.getBoolean("media_user_touched", false)
            val userVolume = state.getInt("media_user_volume", 0)
            val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            // Tắt tiếng chỉ ngắt luồng âm, mức âm lượng thường không đổi; chỉ khi đọc lại thấy 0 (một số ít TV tự ghi mức về 0 khi tắt tiếng)
            // mới cần ghi trả giá trị cũ. Nếu người dùng đã tự chỉnh âm lượng thì tuyệt đối không ghi, nếu không sẽ đẩy ngược mức âm lượng bé/phụ huynh vừa giảm
            // trở lại giá trị cũ trước khi tắt tiếng (phản ánh của người dùng: âm lượng kẹt ở 17, giảm xuống lại tự hồi về).
            val preWriteVolume = computePreRestoreVolume(originallyMuted, touched, savedVolume, current)
            val writeVolume = preWriteVolume != null
            if (preWriteVolume != null) {
                audio.setStreamVolume(AudioManager.STREAM_MUSIC,
                    preWriteVolume.coerceIn(0, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)), 0)
            }
            if (!originallyMuted) {
                // Chỉ gỡ tắt tiếng của chính ứng dụng; luồng vốn đã tắt tiếng thì giữ nguyên, tránh ghi đè thiết lập của người dùng.
                setMuted(audio, false)
                // Một số TV (Xiaomi / Amlogic, v.v.) phản hồi với ADJUST_UNMUTE không ổn định,
                // gọi bổ sung thêm một lần setStreamMute(false) để dự phòng.
                if (Build.VERSION.SDK_INT >= 23) try { audio.setStreamMute(AudioManager.STREAM_MUSIC, false) } catch (_: Exception) { }
                // Có một số TV khi bỏ tắt tiếng sẽ bật mức âm lượng về giá trị trước khi tắt (thậm chí về 0), còn các dòng như Sony BRAVIA thì cần
                // một lần gọi setStreamVolume lũy đẳng theo mức hiện tại để kích hoạt audio_hal làm mới trạng thái tắt tiếng kênh (#197).
                val nowVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                val postWriteVolume = computePostUnmuteVolume(originallyMuted, writeVolume, touched, savedVolume, userVolume, nowVolume)
                if (postWriteVolume != null) {
                    try {
                        audio.setStreamVolume(AudioManager.STREAM_MUSIC,
                            postWriteVolume.coerceIn(0, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)), 0)
                    } catch (e: SecurityException) {
                        throw e
                    } catch (_: Exception) { }
                }
                // Android bản mới hạn chế ứng dụng không ở foreground chỉnh âm lượng; nếu lần này chưa có tác dụng thì giữ lại bản ghi,
                // đợi Activity quay lại foreground hoặc lần tick tiếp theo thử lại, không được xóa mất cơ hội khôi phục.
                // Nhưng số lần thử lại phải có giới hạn: ghi đè lại mỗi giây sẽ liên tục đẩy mức âm lượng người dùng vừa giảm về lại giá trị cũ.
                val restoredVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                // Có TV phải gọi bỏ tắt tiếng liên tiếp vài lần mới có tác dụng: hễ luồng vẫn ở trạng thái tắt tiếng thì tiếp tục thử lại,
                // không thể chỉ nhìn chỉ số âm lượng (khi chỉ số bình thường nhưng luồng vẫn tắt tiếng, sau khi mở khóa cả máy sẽ không có tiếng).
                val stillMuted = if (Build.VERSION.SDK_INT >= 23) try { audio.isStreamMute(AudioManager.STREAM_MUSIC) } catch (_: Exception) { false } else false
                if ((writeVolume && restoredVolume <= 0) || stillMuted) {
                    val tries = state.getInt("media_restore_attempts", 0) + 1
                    if (tries < 10) {
                        state.edit().putInt("media_restore_attempts", tries).apply()
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastRestoreWarnAt > 30000) {
                            lastRestoreWarnAt = now
                            Diag.warn("Audio", "restore deferred: volume=$restoredVolume stillMuted=$stillMuted (saved=$savedVolume try=$tries)")
                        }
                        return false
                    }
                    Diag.warn("Audio", "restore gave up after $tries tries (saved=$savedVolume volume=$restoredVolume stillMuted=$stillMuted)")
                }
            }
            clearMuteRecord(context)
            muted = false
            Diag.info("Audio", "restored volume=$savedVolume wasMuted=$wasMuted originallyMuted=$originallyMuted touched=$touched userVolume=$userVolume holding=$holding")
            true
        } catch (e: SecurityException) {
            markMuteDenied(context, "restore", e)
            true
        } catch (e: Exception) {
            android.util.Log.w("StudyOnTV", "Restore media volume failed", e)
            Diag.error("Audio", "restore failed", e)
            false
        }
    }

    /** Also used on startup after process death; never undo another currently visible gate's mute. */
    @Synchronized
    fun recover(context: Context) { if (!active) restore(context) }

    @Synchronized
    fun releaseAll(context: Context) {
        owners.clear()
        release(context)
    }

    @Synchronized
    @Suppress("DEPRECATION")
    fun release(context: Context) {
        val removed = owners.remove(context)
        if (active) return
        lastReleaseAt = SystemClock.elapsedRealtime()
        if (removed) Diag.info("Audio", "release owner, active=false muted=$muted")
        if (restore(context)) muted = false
        try { if (holding) audio(context)?.abandonAudioFocus(listener) }
        catch (e: Exception) { android.util.Log.w("StudyOnTV", "Release audio focus failed", e) }
        holding = false
        attempts = 0
    }
}
