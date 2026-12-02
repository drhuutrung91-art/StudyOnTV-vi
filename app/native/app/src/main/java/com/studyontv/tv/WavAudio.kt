package com.studyontv.tv

/**
 * Phân tích PCM WAV, dùng cho đọc văn bản đám mây (DeepSeek trả về đúng định dạng WAV).
 *
 * Trên thiết bị Huawei / EMUI, v.v., MediaPlayer đối với loại tệp này có thể báo thẳng
 * `IOException: Prepare failed.: status=0x1` (phụ huynh phản ánh: bị trừ tiền nhưng không đọc ra tiếng),
 * vì vậy tự phân tích PCM đưa cho AudioTrack phát, không phụ thuộc bộ giải mã hệ thống; khi không phân tích được bên gọi vẫn lùi về MediaPlayer.
 */
object WavAudio {
    class Pcm(val sampleRate: Int, val channels: Int, val bitsPerSample: Int, val data: ByteArray) {
        val frameBytes: Int get() = channels * bitsPerSample / 8
        val frames: Long get() = if (frameBytes > 0) data.size.toLong() / frameBytes else 0
    }

    /** SubFormat GUID chuẩn cho PCM tuyến tính tương ứng với WAVE_FORMAT_EXTENSIBLE (0xFFFE) */
    private val KSDATAFORMAT_SUBTYPE_PCM = byteArrayOf(
        0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x10, 0x00,
        0x80.toByte(), 0x00, 0x00, 0xAA.toByte(), 0x00, 0x38, 0x9B.toByte(), 0x71
    )

    fun isWave(bytes: ByteArray): Boolean =
        bytes.size >= 12 && tag(bytes, 0) == "RIFF" && tag(bytes, 8) == "WAVE"

    /** Chỉ chấp nhận PCM tuyến tính tối đa 16-bit, 1/2 kênh; các trường hợp khác trả về null để giao cho MediaPlayer */
    fun parse(bytes: ByteArray): Pcm? {
        if (!isWave(bytes)) return null
        var position = 12
        var rate = 0
        var channels = 0
        var bits = 0
        var isPcmFormat = false
        while (position + 8 <= bytes.size) {
            val id = tag(bytes, position)
            val sizeUnsigned = le32(bytes, position + 4).toLong() and 0xFFFFFFFFL
            val body = position + 8
            if (id == "data") {
                if (!isPcmFormat) return null
                if (channels !in 1..2 || bits != 16 || rate <= 0) return null
                val available = (bytes.size - body).coerceAtLeast(0)
                if (available <= 0) return null
                // #174: WAV truyền luồng của DeepSeek có RIFF/data chunk size là 0xFFFFFFFF (giá trị canh) hoặc lớn hơn độ dài thực tế,
                // khi đó chỉ cần đọc tới cuối luồng byte và căn chỉnh theo sample frame, không break sớm để trả về null nữa.
                val rawLen = if (sizeUnsigned == 0L || sizeUnsigned == 0xFFFFFFFFL || body.toLong() + sizeUnsigned > bytes.size.toLong()) {
                    available
                } else {
                    sizeUnsigned.toInt()
                }
                val frameBytes = channels * bits / 8
                val alignedLen = if (frameBytes > 0) (rawLen / frameBytes) * frameBytes else rawLen
                if (alignedLen <= 0) return null
                return Pcm(rate, channels, bits, bytes.copyOfRange(body, body + alignedLen))
            }
            if (sizeUnsigned <= 0L || body.toLong() + sizeUnsigned > bytes.size.toLong()) break
            val size = sizeUnsigned.toInt()
            if (id == "fmt " && size >= 16) {
                val format = le16(bytes, body)
                channels = le16(bytes, body + 2)
                rate = le32(bytes, body + 4)
                bits = le16(bytes, body + 14)
                isPcmFormat = when (format) {
                    1 -> true
                    0xFFFE -> size >= 40 && matchesGuid(bytes, body + 24, KSDATAFORMAT_SUBTYPE_PCM)
                    else -> false
                }
            }
            position = body + size + (size and 1)
        }
        return null
    }

    /**
     * Chuẩn hóa nhẹ độ lớn âm thanh cho PCM tuyến tính 16-bit (căn chỉnh RMS giọng nói hữu hiệu + chống cắt đỉnh),
     * làm đều độ lớn lúc to lúc nhỏ giữa các đề bài dài ngắn khác nhau hoặc đoạn xen kẽ ngôn ngữ khi tổng hợp TTS trên đám mây.
     */
    fun normalizePcm(
        pcm: Pcm,
        targetRms: Double = 0.16,
        maxGain: Double = 3.5,
        peakCeiling: Double = 0.92
    ): Pcm {
        if (pcm.bitsPerSample != 16 || pcm.data.size < 2) return pcm
        val data = pcm.data
        val totalSamples = data.size / 2
        var sumSqActive = 0.0
        var activeCount = 0
        var sumSqAll = 0.0
        var peak = 0
        var i = 0
        while (i + 1 < data.size) {
            val sample = (data[i + 1].toInt() shl 8) or (data[i].toInt() and 0xFF)
            val absVal = kotlin.math.abs(sample)
            if (absVal > peak) peak = absVal
            val d = sample.toDouble()
            val sq = d * d
            sumSqAll += sq
            if (absVal >= 256) {
                sumSqActive += sq
                activeCount++
            }
            i += 2
        }
        if (peak == 0) return pcm
        val rms = if (activeCount >= maxOf(1, totalSamples / 100)) {
            kotlin.math.sqrt(sumSqActive / activeCount)
        } else {
            kotlin.math.sqrt(sumSqAll / totalSamples)
        }
        if (rms < 64.0) return pcm
        val rawGain = (targetRms * 32767.0) / rms
        val maxSafeGain = (peakCeiling * 32767.0) / peak.toDouble()
        val gain = rawGain.coerceIn(0.25, maxGain).coerceAtMost(maxSafeGain)
        if (kotlin.math.abs(gain - 1.0) < 0.05) return pcm

        val out = ByteArray(data.size)
        i = 0
        while (i + 1 < data.size) {
            val sample = (data[i + 1].toInt() shl 8) or (data[i].toInt() and 0xFF)
            val scaled = kotlin.math.round(sample * gain).toInt().coerceIn(-32768, 32767)
            out[i] = (scaled and 0xFF).toByte()
            out[i + 1] = ((scaled shr 8) and 0xFF).toByte()
            i += 2
        }
        return Pcm(pcm.sampleRate, pcm.channels, pcm.bitsPerSample, out)
    }

    private fun matchesGuid(bytes: ByteArray, offset: Int, expected: ByteArray): Boolean {
        if (offset < 0 || offset + expected.size > bytes.size) return false
        for (i in expected.indices) {
            if (bytes[offset + i] != expected[i]) return false
        }
        return true
    }

    private fun tag(bytes: ByteArray, offset: Int): String =
        if (offset + 4 > bytes.size) "" else String(bytes, offset, 4, Charsets.US_ASCII)

    private fun le16(bytes: ByteArray, offset: Int): Int =
        if (offset + 2 > bytes.size) 0 else (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    private fun le32(bytes: ByteArray, offset: Int): Int {
        if (offset + 4 > bytes.size) return 0
        return (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or ((bytes[offset + 3].toInt() and 0xFF) shl 24)
    }
}
