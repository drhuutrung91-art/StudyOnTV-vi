package com.studyontv.tv

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Pipeline phát âm thanh câu hỏi và đọc văn bản từ đám mây:
 * Quản lý thống nhất phát luồng AudioTrack PCM (tránh lỗi MediaPlayer phát WAV trên thiết bị Huawei, v.v.), MediaPlayer và luồng tải trước đoạn tiếp theo.
 */
internal object SpeechAudioPlayer {
    private val worker = Executors.newSingleThreadExecutor()
    /** Đưa việc tổng hợp trước phân đoạn tiếp theo sang luồng riêng, tuyệt đối không làm nghẽn việc phát PCM của phân đoạn hiện tại trên worker. */
    private val prefetchWorker = Executors.newSingleThreadExecutor()
    private var player: MediaPlayer? = null
    /** stopNow tạm dừng ngắt ngang, khối finally của playPcm là nơi duy nhất chịu trách nhiệm giải phóng AudioTrack */
    private val trackLock = Any()
    @Volatile private var track: AudioTrack? = null
    private var audioFile: File? = null
    /** Thời điểm gần nhất phải dùng luồng âm thanh dự phòng do STREAM_MUSIC bị tắt tiếng (elapsedRealtime) */
    @Volatile private var lastFallbackRouteAt = 0L

    /**
     * Quyết định AudioAttributes.USAGE dùng cho phát đọc câu hỏi / nghe hiểu:
     * - Bình thường dùng USAGE_MEDIA để đảm bảo Smart TV Huawei, TCL, v.v. phát ra loa / HDMI bình thường;
     * - Khi MediaPause tắt tiếng STREAM_MUSIC do trình phát nền phớt lờ phím tạm dừng (#196),
     *   tự động chuyển sang một luồng âm thanh độc lập hiện có tiếng và chưa bị tắt trên thiết bị, tránh tắt tiếng lây sang phần đọc và nghe hiểu;
     * - Trên Hisense VIDAA, bật STREAM_ACCESSIBILITY dễ khiến bảng âm lượng hệ thống tụt về thẻ trắng AOSP (#209),
     *   ưu tiên chuyển sang luồng báo thức / thông báo (và giảm độ lớn theo tỷ lệ âm lượng media gốc), chỉ quay về luồng trợ năng khi cả hai đều không nghe được.
     */
    internal fun resolveAudioUsage(
        musicMuted: Boolean,
        sdkInt: Int,
        accessibilityAudible: Boolean,
        alarmAudible: Boolean,
        notificationAudible: Boolean,
        avoidAccessibilityStream: Boolean = false
    ): Int {
        if (!musicMuted) return AudioAttributes.USAGE_MEDIA
        if (!avoidAccessibilityStream && sdkInt >= 26 && accessibilityAudible) {
            return AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY
        }
        if (alarmAudible) return AudioAttributes.USAGE_ALARM
        if (notificationAudible) return AudioAttributes.USAGE_NOTIFICATION
        if (sdkInt >= 26 && accessibilityAudible) return AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY
        return AudioAttributes.USAGE_MEDIA
    }

    /** Phần đọc đang dùng luồng dự phòng phi media (hoặc trong khoảng ngắn sau khi kết thúc), để lớp phủ hướng phím âm lượng về STREAM_MUSIC (#209) */
    internal fun fallbackStreamRecentlyActive(graceMs: Long = 5_000L): Boolean {
        if (!MediaPause.levelMuted) return false
        val at = lastFallbackRouteAt
        if (at <= 0L) return false
        if (SpeechReader.speaking()) return true
        val now = try { android.os.SystemClock.elapsedRealtime() } catch (_: Throwable) { return false }
        return now - at < graceMs
    }

    @Suppress("DEPRECATION")
    private fun isStreamAudible(audio: AudioManager, stream: Int, sdkInt: Int): Boolean = try {
        val vol = audio.getStreamVolume(stream)
        val muted = if (sdkInt >= 23) audio.isStreamMute(stream) else vol <= 0
        vol > 0 && !muted
    } catch (_: Exception) {
        false
    }

    internal data class PlaybackRoute(val attributes: AudioAttributes, val usage: Int, val gain: Float)

    /**
     * Khi chuyển sang luồng âm thanh dự phòng, giảm âm lượng bằng phần mềm theo tỷ lệ giữa luồng media gốc và luồng dự phòng,
     * tránh mức âm của các luồng hệ thống như STREAM_ALARM quá cao gây chói tai đột ngột khi đổi câu.
     */
    internal fun computeFallbackGain(usage: Int, musicRatio: Float?, fallbackRatio: Float?): Float {
        if (usage == AudioAttributes.USAGE_MEDIA) return 1f
        if (musicRatio == null || fallbackRatio == null || musicRatio <= 0f || fallbackRatio <= 0f) return 1f
        return (musicRatio / fallbackRatio).coerceIn(0.08f, 1f)
    }

    @SuppressLint("InlinedApi")
    private fun streamForUsage(usage: Int): Int? = when (usage) {
        AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY ->
            if (Build.VERSION.SDK_INT >= 26) AudioManager.STREAM_ACCESSIBILITY else null
        AudioAttributes.USAGE_ALARM -> AudioManager.STREAM_ALARM
        AudioAttributes.USAGE_NOTIFICATION -> AudioManager.STREAM_NOTIFICATION
        else -> null
    }

    private fun streamVolumeRatio(audio: AudioManager, stream: Int): Float? = try {
        val max = audio.getStreamMaxVolume(stream)
        val cur = audio.getStreamVolume(stream)
        if (max > 0 && cur > 0) (cur.toFloat() / max.toFloat()).coerceIn(0f, 1f) else null
    } catch (_: Exception) {
        null
    }

    @SuppressLint("InlinedApi")
    fun routeFor(context: Context?): PlaybackRoute {
        var usage = AudioAttributes.USAGE_MEDIA
        var gain = 1f
        if (MediaPause.levelMuted && context != null) {
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            val sdk = Build.VERSION.SDK_INT
            if (audio != null) {
                usage = resolveAudioUsage(
                    musicMuted = true,
                    sdkInt = sdk,
                    accessibilityAudible = sdk >= 26 && isStreamAudible(audio, AudioManager.STREAM_ACCESSIBILITY, sdk),
                    alarmAudible = isStreamAudible(audio, AudioManager.STREAM_ALARM, sdk),
                    notificationAudible = isStreamAudible(audio, AudioManager.STREAM_NOTIFICATION, sdk),
                    avoidAccessibilityStream = WatchAccessibilityService.isHisenseVendor()
                )
                if (usage != AudioAttributes.USAGE_MEDIA) {
                    lastFallbackRouteAt = try { android.os.SystemClock.elapsedRealtime() } catch (_: Throwable) { 0L }
                    val fallbackRatio = streamForUsage(usage)?.let { streamVolumeRatio(audio, it) }
                    val musicRatio = MediaPause.targetMusicVolumeRatio(context)
                    gain = computeFallbackGain(usage, musicRatio, fallbackRatio)
                    Diag.info(
                        "Speech",
                        "music stream muted by MediaPause, routing speech to usage=$usage gain=${String.format(Locale.US, "%.2f", gain)}"
                    )
                }
            }
        }
        val attrs = AudioAttributes.Builder().setUsage(usage)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        return PlaybackRoute(attrs, usage, gain)
    }

    fun attributesFor(context: Context?): AudioAttributes = routeFor(context).attributes

    fun stopNow() {
        synchronized(trackLock) {
            track?.let {
                try { it.pause(); it.flush() } catch (_: Exception) { }
            }
        }
        player?.release(); player = null; audioFile?.delete(); audioFile = null
    }

    fun playUrl(
        context: Context,
        url: String,
        request: Int,
        onDone: () -> Unit,
        onFailed: (reason: String, message: String) -> Unit
    ) {
        try {
            val route = routeFor(context)
            player = MediaPlayer().apply {
                setAudioAttributes(route.attributes); setDataSource(url)
                if (route.gain < 0.999f) setVolume(route.gain, route.gain)
                setOnPreparedListener {
                    if (request == SpeechReader.currentGeneration()) {
                        SpeechReader.markSpeaking(true); start()
                    } else release()
                }
                setOnCompletionListener {
                    release()
                    if (request == SpeechReader.currentGeneration()) {
                        SpeechReader.markSpeaking(false); player = null; onDone()
                    }
                }
                setOnErrorListener { _, what, extra ->
                    release()
                    if (request == SpeechReader.currentGeneration()) {
                        SpeechReader.markSpeaking(false); player = null
                    }
                    onFailed("player-error", "Không thể phát âm thanh (what=$what extra=$extra), vui lòng kiểm tra mạng hoặc chuyển sang đọc thành tiếng")
                    true
                }
                prepareAsync()
            }
        } catch (e: Exception) {
            player?.release(); player = null
            onFailed(
                e.javaClass.simpleName,
                "Không thể phát âm thanh (${e.javaClass.simpleName} ${e.message?.take(80).orEmpty()}), vui lòng kiểm tra mạng hoặc chuyển sang đọc thành tiếng"
            )
        }
    }

    fun cloudPart(
        context: Context,
        main: Handler,
        parts: List<String>,
        index: Int,
        language: String,
        config: JSONObject,
        mode: String,
        request: Int
    ) {
        if (index >= parts.size || SpeechReader.currentGeneration() != request) return
        worker.execute {
            if (SpeechReader.currentGeneration() != request) return@execute
            try {
                val bytes = CloudSpeechProviders.synthWithCache(context, mode, config, language, parts[index])
                if (index + 1 < parts.size && mode in listOf("edge", "deepseek")) {
                    prefetchWorker.execute {
                        if (SpeechReader.currentGeneration() == request) {
                            try { CloudSpeechProviders.synthWithCache(context, mode, config, language, parts[index + 1]) } catch (_: Exception) { }
                        }
                    }
                }
                // DeepSeek trả về WAV: tự phân tích PCM và chuẩn hóa độ lớn, sau đó phát trực tiếp trong bộ nhớ bằng AudioTrack để tránh lỗi tương thích MediaPlayer trên thiết bị Huawei, v.v.
                val pcm = if (mode == "deepseek") WavAudio.parse(bytes)?.let { WavAudio.normalizePcm(it) } else null
                if (mode == "deepseek" && pcm == null && !WavAudio.isWave(bytes)) {
                    throw IllegalStateException("Dịch vụ đọc đám mây không trả về âm thanh: ${CloudSpeechProviders.bodySnippet(bytes)}")
                }
                if (pcm != null) {
                    main.post {
                        if (SpeechReader.currentGeneration() != request) return@post
                        playPcm(context, pcm, request, main,
                            onStarted = if (index == 0) {
                                { SpeechReader.notify(true, mode, "ok", language, language, false, "", request) }
                            } else null,
                            onDone = { cloudPart(context, main, parts, index + 1, language, config, mode, request) },
                            onError = {
                                SpeechReader.fallbackToSystem(context, parts.drop(index).joinToString(""), language, request, mode)
                            })
                    }
                    return@execute
                }
                val file = File.createTempFile("reading-", if (mode == "deepseek") ".wav" else ".mp3", context.cacheDir)
                file.writeBytes(bytes)
                main.post {
                    if (SpeechReader.currentGeneration() != request) { file.delete(); return@post }
                    try {
                        audioFile = file
                        val route = routeFor(context)
                        player = MediaPlayer().apply {
                            setAudioAttributes(route.attributes); setDataSource(file.absolutePath)
                            if (route.gain < 0.999f) setVolume(route.gain, route.gain)
                            setOnCompletionListener { mp ->
                                mp.release()
                                file.delete()
                                if (SpeechReader.currentGeneration() == request) {
                                    SpeechReader.markSpeaking(false)
                                    if (player === mp) player = null
                                    if (audioFile == file) audioFile = null
                                    cloudPart(context, main, parts, index + 1, language, config, mode, request)
                                }
                            }
                            setOnErrorListener { mp, what, extra ->
                                mp.release()
                                file.delete()
                                if (SpeechReader.currentGeneration() == request) {
                                    SpeechReader.markSpeaking(false)
                                    if (player === mp) player = null
                                    if (audioFile == file) audioFile = null
                                    Diag.warn("Speech", "cloud audio error mode=$mode what=$what extra=$extra, fallback to system")
                                    SpeechReader.fallbackToSystem(context, parts.drop(index).joinToString(""), language, request, mode)
                                }
                                true
                            }
                            prepare(); SpeechReader.markSpeaking(true); start()
                            if (index == 0) SpeechReader.notify(true, mode, "ok", language, language, false, "", request)
                        }
                    } catch (e: Exception) {
                        Diag.warn("Speech", "cloud playback failed mode=$mode ${e.javaClass.simpleName}: ${e.message.orEmpty().take(120)}, fallback to system")
                        player?.release(); player = null; file.delete(); audioFile = null
                        if (SpeechReader.currentGeneration() == request) {
                            SpeechReader.fallbackToSystem(context, parts.drop(index).joinToString(""), language, request, mode)
                        }
                    }
                }
            } catch (e: Exception) {
                if (SpeechReader.currentGeneration() != request) return@execute
                val errMsg = (e.message ?: e.javaClass.simpleName).take(120)
                Diag.warn("Speech", "cloud synth failed mode=$mode ${e.javaClass.simpleName}: $errMsg, fallback to system")
                val cloudNotice = if (errMsg.startsWith("DeepSeek") || errMsg.startsWith("Dịch vụ đọc") || errMsg.startsWith("Đọc đám mây")) errMsg else "Đọc đám mây thất bại: $errMsg"
                SpeechReader.notify(false, mode, "cloud-unavailable", language, "", true, cloudNotice, request)
                main.post {
                    if (SpeechReader.currentGeneration() != request) return@post
                    SpeechReader.fallbackToSystem(context, parts.drop(index).joinToString(""), language, request, mode, cloudNotice)
                }
            }
        }
    }

    fun validatePcmBufferSize(minBytes: Int): Int {
        require(minBytes > 0) { "AudioTrack minBufferSize invalid ($minBytes)" }
        return maxOf(minBytes, 16 * 1024)
    }

    fun validateAudioTrackState(state: Int) {
        if (state != AudioTrack.STATE_INITIALIZED) {
            throw IllegalStateException("AudioTrack not initialized (state=$state)")
        }
    }

    fun validatePcmWrite(written: Int, isCurrent: Boolean): Int {
        if (written > 0) return written
        if (!isCurrent) return 0
        throw IllegalStateException("AudioTrack.write failed (code=$written)")
    }

    /** Phát trực tiếp PCM WAV 16-bit (đọc bằng DeepSeek), thực thi tuần tự trên luồng worker. */
    private fun playPcm(
        context: Context,
        pcm: WavAudio.Pcm,
        request: Int,
        main: Handler,
        onStarted: (() -> Unit)? = null,
        onDone: () -> Unit,
        onError: (String) -> Unit
    ) {
        worker.execute {
            var audioTrack: AudioTrack? = null
            try {
                if (request != SpeechReader.currentGeneration()) return@execute
                val mask = if (pcm.channels >= 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
                val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(pcm.sampleRate).setChannelMask(mask).build()
                val minBytes = AudioTrack.getMinBufferSize(pcm.sampleRate, mask, AudioFormat.ENCODING_PCM_16BIT)
                val bufferBytes = validatePcmBufferSize(minBytes)
                val route = routeFor(context)
                val created = AudioTrack(route.attributes, format, bufferBytes, AudioTrack.MODE_STREAM,
                    AudioManager.AUDIO_SESSION_ID_GENERATE)
                try {
                    validateAudioTrackState(created.state)
                } catch (e: Exception) {
                    try { created.release() } catch (_: Exception) { }
                    throw e
                }
                if (route.gain < 0.999f) {
                    try { created.setVolume(route.gain) } catch (_: Exception) { }
                }
                synchronized(trackLock) {
                    if (request != SpeechReader.currentGeneration()) {
                        try { created.release() } catch (_: Exception) { }
                        return@execute
                    }
                    audioTrack = created
                    track = created
                }
                SpeechReader.markSpeaking(true)
                created.play()
                if (request == SpeechReader.currentGeneration()) onStarted?.invoke()
                var offset = 0
                while (offset < pcm.data.size && request == SpeechReader.currentGeneration()) {
                    val written = created.write(pcm.data, offset, minOf(16 * 1024, pcm.data.size - offset))
                    val advance = validatePcmWrite(written, request == SpeechReader.currentGeneration())
                    if (advance == 0) break
                    offset += advance
                }
                // Chờ đoạn cuối trong bộ đệm phát xong rồi mới sang câu tiếp theo; playbackHeadPosition là bộ đếm frame 32-bit không dấu
                val durationMs = pcm.frames * 1000L / pcm.sampleRate.coerceAtLeast(1)
                val deadline = System.currentTimeMillis() + durationMs + 3000L
                while (request == SpeechReader.currentGeneration() &&
                    (created.playbackHeadPosition.toLong() and 0xFFFFFFFFL) < pcm.frames &&
                    System.currentTimeMillis() < deadline
                ) {
                    Thread.sleep(20)
                }
                if (request == SpeechReader.currentGeneration()) {
                    main.post { if (request == SpeechReader.currentGeneration()) onDone() }
                }
            } catch (e: Exception) {
                val message = "${e.javaClass.simpleName}: ${e.message.orEmpty().take(80)}"
                Diag.warn("Speech", "pcm playback failed $message")
                main.post { if (request == SpeechReader.currentGeneration()) onError(message) }
            } finally {
                if (request == SpeechReader.currentGeneration()) SpeechReader.markSpeaking(false)
                synchronized(trackLock) {
                    if (track === audioTrack) track = null
                    try { audioTrack?.pause(); audioTrack?.flush() } catch (_: Exception) { }
                    try { audioTrack?.release() } catch (_: Exception) { }
                }
            }
        }
    }
}
