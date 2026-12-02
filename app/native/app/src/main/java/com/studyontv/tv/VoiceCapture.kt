package com.studyontv.tv

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import java.io.ByteArrayOutputStream

/**
 * Ghi âm -> WAV 16-bit mono 16 kHz -> nhận diện giọng nói DeepSeek.
 *
 * Tính năng "nhập giọng nói" trên TV trước đây chỉ đi qua bộ nhận diện của hệ thống (RecognizerIntent); trên các máy không cài trợ lý giọng nói như Huawei Smart Screen hay TCL
 * hoàn toàn không có bộ nhận diện khả dụng, bấm vào không phản hồi. Nay đổi sang tự ghi âm rồi tải lên DeepSeek (chỉ bật khi bảng phụ huynh đã nhập Key,
 * chưa nhập vẫn dùng bộ nhận diện hệ thống). Giới hạn API: <= 8 MiB, <= 120 giây, xem https://api-docs.deepseek.com/zh-cn/guides/asr
 */
object VoiceCapture {
    private const val RATE = 16000
    /** Ghi đến 60 giây tự động dừng, chừa đủ khoảng an toàn cho giới hạn 8 MiB / 120 giây */
    private const val MAX_SECONDS = 60
    private const val MAX_BYTES = RATE * 2 * MAX_SECONDS

    /** Có micro khả dụng hay không (thiếu quyền / thiếu phần cứng trả về false để bên gọi lùi về bộ nhận diện hệ thống) */
    fun recorder(): AudioRecord? {
        for (source in listOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC, MediaRecorder.AudioSource.DEFAULT)) {
            val min = try { AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT) } catch (_: Exception) { -1 }
            if (min <= 0) return null
            val record = try { AudioRecord(source, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min * 2, 6400)) } catch (_: Exception) { null }
            if (record != null && record.state == AudioRecord.STATE_INITIALIZED) return record
            try { record?.release() } catch (_: Exception) { }
        }
        return null
    }

    /** PCM 16-bit mono bọc header WAV (DeepSeek nhận diện định dạng theo nội dung tệp, phần mở rộng không quan trọng) */
    fun wav(pcm: ByteArray, rate: Int = RATE): ByteArray {
        val out = ByteArrayOutputStream(pcm.size + 44)
        fun le32(value: Int) { out.write(value and 0xff); out.write((value ushr 8) and 0xff); out.write((value ushr 16) and 0xff); out.write((value ushr 24) and 0xff) }
        fun le16(value: Int) { out.write(value and 0xff); out.write((value ushr 8) and 0xff) }
        out.write("RIFF".toByteArray()); le32(36 + pcm.size); out.write("WAVE".toByteArray())
        out.write("fmt ".toByteArray()); le32(16); le16(1); le16(1); le32(rate); le32(rate * 2); le16(2); le16(16)
        out.write("data".toByteArray()); le32(pcm.size); out.write(pcm)
        return out.toByteArray()
    }

    /**
     * Một lượt ghi âm + nhận diện. Mọi callback đều chạy trên main thread:
     * - `onState("recording")` bắt đầu ghi, `onState("checking")` đã dừng và đang chờ kết quả nhận diện;
     * - `onResult(text)` nhận diện thành công; `onError(reason)` thất bại (kèm lý do dễ đọc).
     */
    class Session(
        private val key: String,
        private val onState: (String) -> Unit,
        private val onResult: (String) -> Unit,
        private val onError: (String) -> Unit
    ) {
        private val main by lazy { Handler(Looper.getMainLooper()) }
        private val recordLock = Any()
        @Volatile private var running = false
        @Volatile private var cancelled = false
        private var record: AudioRecord? = null
        private var thread: Thread? = null
        @Volatile var active = false
            private set

        /** Bắt đầu ghi âm; trả về false nếu không có micro (bên gọi lùi về bộ nhận diện hệ thống) */
        fun start(): Boolean {
            if (active) return true
            val rec = VoiceCapture.recorder() ?: return false
            synchronized(recordLock) { record = rec }
            running = true; cancelled = false; active = true
            thread = Thread {
                val pcm = ByteArrayOutputStream()
                try {
                    rec.startRecording()
                    if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                        fail("Không thể mở micro"); return@Thread
                    }
                    deliver { onState("recording") }
                    val chunk = ByteArray(6400)
                    while (running && !cancelled && pcm.size() < MAX_BYTES) {
                        val size = rec.read(chunk, 0, chunk.size)
                        if (size > 0) pcm.write(chunk, 0, size) else if (size < 0) break
                    }
                } catch (e: Exception) {
                    fail("Ghi âm thất bại: ${e.javaClass.simpleName}"); return@Thread
                } finally {
                    synchronized(recordLock) {
                        if (record === rec) {
                            record = null
                            try { rec.stop() } catch (_: Exception) { }
                            try { rec.release() } catch (_: Exception) { }
                        }
                    }
                }
                transcribeAndDeliver(pcm.toByteArray())
            }.apply { isDaemon = true; start() }
            return true
        }

        internal fun transcribeAndDeliver(
            bytes: ByteArray,
            transcriber: (String, ByteArray) -> String = SpeechReader::transcribe,
            postMain: (() -> Unit) -> Unit = { main.post(it) }
        ) {
            if (cancelled) { active = false; return }
            if (bytes.size < RATE / 2) {
                fail("Không nghe thấy âm thanh, vui lòng nhấn lại rồi nói", postMain)
                return
            }
            deliver(postMain) { onState("checking") }
            try {
                val text = transcriber(key, VoiceCapture.wav(bytes))
                active = false
                if (cancelled) return
                deliver(postMain) { onResult(text) }
            } catch (e: Exception) {
                fail((e.message ?: e.javaClass.simpleName).take(120), postMain)
            }
        }

        /** Dừng ghi âm và bắt đầu nhận diện */
        fun stop() { running = false }

        /** Hủy bỏ lượt ghi âm này (thoát trang / hủy), không nhận diện và không gọi callback */
        fun cancel() {
            cancelled = true
            running = false
            active = false
            synchronized(recordLock) {
                try { record?.stop() } catch (_: Exception) { }
            }
        }

        private fun deliver(postMain: (() -> Unit) -> Unit = { main.post(it) }, action: () -> Unit) {
            if (cancelled) return
            postMain {
                if (!cancelled) action()
            }
        }

        private fun fail(message: String, postMain: (() -> Unit) -> Unit = { main.post(it) }) {
            active = false
            if (cancelled) return
            postMain {
                if (!cancelled) onError(message)
            }
        }
    }
}
