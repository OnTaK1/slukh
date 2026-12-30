package com.ontk.musicstats

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max

/** Звуковая волна трека: пиковая громкость для каждых 100 мс, от 0 до 1. */
object Waveforms {
    const val PER_SECOND = 10

    /** Декодирует файл (несколько секунд в первый раз) и кэширует результат. null: не получилось. */
    suspend fun load(context: Context, uri: String): FloatArray? = withContext(Dispatchers.IO) {
        val cache = File(context.cacheDir, "wave_${uri.hashCode()}.bin")
        if (cache.exists()) {
            return@withContext cache.readBytes().let { b -> FloatArray(b.size) { (b[it].toInt() and 0xFF) / 255f } }
        }
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, Uri.parse(uri), null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return@withContext null
            val format = extractor.getTrackFormat(track)
            extractor.selectTrack(track)
            val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()

            var peaks = FloatArray(4096)
            var used = 0
            var isFloat = false
            var inputDone = false
            val info = MediaCodec.BufferInfo()
            while (true) {
                ensureActive()
                if (!inputDone) {
                    val i = decoder.dequeueInputBuffer(5_000)
                    if (i >= 0) {
                        val size = extractor.readSampleData(decoder.getInputBuffer(i)!!, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(i, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val o = decoder.dequeueOutputBuffer(info, 5_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val out = decoder.outputFormat
                    // 4 = AudioFormat.ENCODING_PCM_FLOAT
                    isFloat = out.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            out.getInteger(MediaFormat.KEY_PCM_ENCODING) == 4
                } else if (o >= 0) {
                    val buffer = decoder.getOutputBuffer(o)!!
                    buffer.position(info.offset)
                    buffer.limit(info.offset + info.size)
                    buffer.order(ByteOrder.nativeOrder())
                    var peak = 0f
                    if (isFloat) {
                        val f = buffer.asFloatBuffer()
                        for (s in 0 until f.limit() step 8) peak = max(peak, abs(f.get(s)))
                    } else {
                        val sh = buffer.asShortBuffer()
                        for (s in 0 until sh.limit() step 8) peak = max(peak, abs(sh.get(s) / 32768f))
                    }
                    val bin = (info.presentationTimeUs / (1_000_000 / PER_SECOND)).toInt()
                    if (bin >= 0 && info.size > 0) {
                        if (bin >= peaks.size) peaks = peaks.copyOf(max(peaks.size * 2, bin + 1))
                        peaks[bin] = max(peaks[bin], peak)
                        used = max(used, bin + 1)
                    }
                    decoder.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            if (used == 0) return@withContext null
            var top = 0.01f
            for (k in 0 until used) top = max(top, peaks[k])
            val result = FloatArray(used) { (peaks[it] / top).coerceIn(0f, 1f) }
            cache.writeBytes(ByteArray(used) { (result[it] * 255).toInt().toByte() })
            result
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d("Slukh", "Не удалось построить волну: $e")
            null
        } finally {
            try {
                codec?.release()
            } catch (_: Exception) {
            }
            extractor.release()
        }
    }
}