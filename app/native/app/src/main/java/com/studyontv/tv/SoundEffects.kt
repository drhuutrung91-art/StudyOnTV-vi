package com.studyontv.tv

import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.ToneGenerator
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Bộ tổng hợp âm thanh phản hồi tức thì (đúng / sai / chuỗi đúng liên tiếp) dùng AudioTrack MODE_STREAM
 * tương thích Android TV (giống [SpeechAudioPlayer]), có dự phòng [ToneGenerator] nếu thiết bị từ chối AudioTrack.
 */
object SoundEffects {
    internal const val SAMPLE_RATE = 24_000
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "sotv-sfx").apply { isDaemon = true }
    }
    private val trackLock = Any()
    @Volatile private var activeTrack: AudioTrack? = null

    private data class Note(val freqHz: Double, val startMs: Int, val durationMs: Int, val gain: Double)

    private val cachedSamples: Map<String, ShortArray> by lazy {
        listOf("right", "streak", "wrong").associateWith { buildSamples(it) }
    }

    /** Tạo dữ liệu PCM 16-bit mono cho từng loại hiệu ứng âm thanh; trả về null nếu loại không hợp lệ. */
    internal fun synthesize(kind: String): ShortArray? = when (kind.trim().lowercase()) {
        "right", "correct" -> cachedSamples["right"]
        "streak", "finish", "win" -> cachedSamples["streak"]
        "wrong", "incorrect" -> cachedSamples["wrong"]
        else -> null
    }

    private fun buildSamples(kind: String): ShortArray {
        val notes = when (kind) {
            "right" -> listOf(
                Note(523.25, 0, 125, 0.55),   // C5
                Note(659.25, 90, 200, 0.62)   // E5
            )
            "streak" -> listOf(
                Note(523.25, 0, 100, 0.48),    // C5
                Note(659.25, 80, 100, 0.52),   // E5
                Note(783.99, 160, 115, 0.55),  // G5
                Note(1046.50, 240, 230, 0.62)  // C6
            )
            else -> listOf(
                Note(349.23, 0, 140, 0.48),    // F4 dịu nhẹ
                Note(277.18, 115, 210, 0.45)   // C#4 xuống thấp nhẹ nhàng
            )
        }
        val totalMs = notes.maxOf { it.startMs + it.durationMs }
        val totalSamples = (SAMPLE_RATE * totalMs) / 1000
        val mix = DoubleArray(totalSamples)
        for (note in notes) {
            val startIdx = (SAMPLE_RATE * note.startMs) / 1000
            val lenSamples = (SAMPLE_RATE * note.durationMs) / 1000
            val attackSamples = maxOf(1, (SAMPLE_RATE * 8) / 1000)
            for (i in 0 until lenSamples) {
                val idx = startIdx + i
                if (idx >= totalSamples) break
                val tSec = i.toDouble() / SAMPLE_RATE
                val attack = if (i < attackSamples) i.toDouble() / attackSamples else 1.0
                val progress = i.toDouble() / lenSamples
                val decay = exp(-3.2 * progress)
                val tailFade = if (i > lenSamples - 120) (lenSamples - i).toDouble() / 120.0 else 1.0
                val wave = 0.84 * sin(2.0 * PI * note.freqHz * tSec) +
                    0.16 * sin(2.0 * PI * (note.freqHz * 2.0) * tSec)
                mix[idx] += wave * note.gain * attack * decay * tailFade
            }
        }
        return ShortArray(totalSamples) { i ->
            val clamped = mix[i].coerceIn(-0.95, 0.95)
            (clamped * Short.MAX_VALUE).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }

    /** Phát hiệu ứng âm thanh bất đồng bộ nếu phụ huynh chưa tắt âm thanh hiệu ứng. */
    fun play(context: Context?, kind: String) {
        val ctx = context?.applicationContext ?: return
        val enabled = try {
            DeviceRuntime.store.config().optBoolean("soundEffects", true)
        } catch (_: Throwable) {
            true
        }
        if (!enabled) return
        val base = synthesize(kind) ?: return
        worker.execute {
            if (!playPcmStream(ctx, base)) {
                playFallbackTone(kind)
            }
        }
    }

    private fun stopActive() {
        synchronized(trackLock) {
            activeTrack?.let { t ->
                activeTrack = null
                try { t.pause() } catch (_: Throwable) { }
                try { t.flush() } catch (_: Throwable) { }
                try { t.release() } catch (_: Throwable) { }
            }
        }
    }

    private fun playPcmStream(context: Context, base: ShortArray): Boolean {
        stopActive()
        val route = SpeechAudioPlayer.routeFor(context)
        val silenceTail = (SAMPLE_RATE * 150) / 1000
        val scaled = ShortArray(base.size + silenceTail) { i ->
            if (i < base.size) {
                if (route.gain < 0.999f) (base[i] * route.gain).roundToInt().toShort() else base[i]
            } else 0
        }
        var created: AudioTrack? = null
        return try {
            val minBytes = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val bufferBytes = maxOf(minBytes.coerceAtLeast(4096), 16 * 1024)
            val track = AudioTrack(
                route.attributes,
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
                bufferBytes,
                AudioTrack.MODE_STREAM,
                AudioManager.AUDIO_SESSION_ID_GENERATE
            )
            created = track
            if (track.state != AudioTrack.STATE_INITIALIZED) {
                Diag.warn("SFX", "AudioTrack init failed state=${track.state}")
                track.release()
                return false
            }
            synchronized(trackLock) {
                activeTrack = track
            }
            track.play()
            var offset = 0
            while (offset < scaled.size) {
                val written = track.write(scaled, offset, minOf(4096, scaled.size - offset))
                if (written <= 0) break
                offset += written
            }
            val durationMs = (scaled.size * 1000L) / SAMPLE_RATE + 40L
            Thread.sleep(durationMs)
            true
        } catch (e: Throwable) {
            Diag.warn("SFX", "AudioTrack play failed: ${e.javaClass.simpleName}: ${e.message}")
            false
        } finally {
            synchronized(trackLock) {
                if (activeTrack === created) activeTrack = null
            }
            try { created?.stop() } catch (_: Throwable) { }
            try { created?.release() } catch (_: Throwable) { }
        }
    }

    private fun playFallbackTone(kind: String) {
        var tg: ToneGenerator? = null
        try {
            tg = ToneGenerator(AudioManager.STREAM_MUSIC, 85)
            val tone = when (kind.trim().lowercase()) {
                "wrong", "incorrect" -> ToneGenerator.TONE_PROP_NACK
                else -> ToneGenerator.TONE_PROP_ACK
            }
            tg.startTone(tone, 220)
            Thread.sleep(240)
        } catch (_: Throwable) {
        } finally {
            try { tg?.release() } catch (_: Throwable) { }
        }
    }
}
