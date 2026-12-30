package com.ontk.musicstats

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Темп и тональность трека. [camelot]: обозначение по кругу Камелота, например 8A. */
data class TrackAnalysis(val bpm: Float, val camelot: String) {
    val label: String
        get() = listOfNotNull(
            if (bpm > 0f) "${bpm.roundToInt()} BPM" else null,
            camelot.ifEmpty { null }
        ).joinToString(" · ")

    /** Соседние клетки круга Камелота обычно сочетаются на слух. */
    fun keyFits(other: TrackAnalysis): Boolean {
        val a = camelot.dropLast(1).toIntOrNull() ?: return false
        val b = other.camelot.dropLast(1).toIntOrNull() ?: return false
        val step = abs(a - b)
        return if (camelot.last() == other.camelot.last()) step <= 1 || step == 11 else step == 0
    }
}

private fun SQLiteDatabase.ensureAnalysisTable() = execSQL(
    "CREATE TABLE IF NOT EXISTS track_analysis (track_key TEXT PRIMARY KEY, bpm REAL NOT NULL, camelot TEXT NOT NULL)"
)

fun StatsDb.analysisFor(trackKey: String): TrackAnalysis? {
    val db = writableDatabase
    db.ensureAnalysisTable()
    return db.rawQuery("SELECT bpm, camelot FROM track_analysis WHERE track_key = ?", arrayOf(trackKey))
        .use { if (it.moveToFirst()) TrackAnalysis(it.getFloat(0), it.getString(1)) else null }
}

private fun StatsDb.saveAnalysis(trackKey: String, a: TrackAnalysis) {
    val db = writableDatabase
    db.ensureAnalysisTable()
    db.execSQL(
        "INSERT OR REPLACE INTO track_analysis VALUES (?, ?, ?)",
        arrayOf<Any>(trackKey, a.bpm, a.camelot)
    )
}

object TrackAnalyzer {
    private const val SECONDS = 90
    private const val HOP = 128
    private const val FFT = 4096
    private val lock = Mutex() // по одному треку за раз

    /** Из базы или анализирует фрагмент из середины трека (несколько секунд). null: не получилось. */
    suspend fun analyze(context: Context, db: StatsDb, trackKey: String, uri: String): TrackAnalysis? {
        if (trackKey.isEmpty()) return null
        return lock.withLock {
            db.analysisFor(trackKey) ?: withContext(Dispatchers.Default) {
                try {
                    val (samples, rate) = decodeMiddle(context, uri)
                    if (samples.size < rate * 10) null
                    else TrackAnalysis(tempo(samples, rate), key(samples, rate)).also { db.saveAnalysis(trackKey, it) }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.d("Slukh", "Не удалось определить темп: $e")
                    null
                }
            }
        }
    }

    /** До [SECONDS] секунд из середины трека: моно, около 11 кГц. */
    private suspend fun decodeMiddle(context: Context, uri: String): Pair<FloatArray, Int> {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, Uri.parse(uri), null)
            val track = (0 until extractor.trackCount).first {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            }
            val format = extractor.getTrackFormat(track)
            extractor.selectTrack(track)
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
            extractor.seekTo(maxOf(0L, durationUs / 2 - SECONDS * 500_000L), MediaExtractor.SEEK_TO_CLOSEST_SYNC)

            val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()

            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var isFloat = false
            var out = FloatArray(0)
            var count = 0
            var factor = 1
            var sum = 0f
            var summed = 0
            var inputDone = false
            val info = MediaCodec.BufferInfo()
            while (true) {
                coroutineContext.ensureActive()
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
                    val f = decoder.outputFormat
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    sampleRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    isFloat = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == 4
                } else if (o >= 0) {
                    if (out.isEmpty()) {
                        factor = maxOf(1, (sampleRate / 11025f).roundToInt())
                        out = FloatArray(sampleRate / factor * SECONDS)
                    }
                    val buffer = decoder.getOutputBuffer(o)!!
                    buffer.position(info.offset)
                    buffer.limit(info.offset + info.size)
                    buffer.order(ByteOrder.nativeOrder())
                    val floats = if (isFloat) buffer.asFloatBuffer() else null
                    val shorts = if (isFloat) null else buffer.asShortBuffer()
                    val total = floats?.limit() ?: shorts!!.limit()
                    var s = 0
                    while (s + channels <= total && count < out.size) {
                        var mono = 0f
                        for (c in 0 until channels) {
                            mono += floats?.get(s + c) ?: (shorts!!.get(s + c) / 32768f)
                        }
                        sum += mono / channels
                        if (++summed == factor) {
                            out[count++] = sum / factor
                            sum = 0f
                            summed = 0
                        }
                        s += channels
                    }
                    decoder.releaseOutputBuffer(o, false)
                    if (count >= out.size || info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            return out.copyOf(count) to sampleRate / factor
        } finally {
            try {
                codec?.release()
            } catch (_: Exception) {
            }
            extractor.release()
        }
    }

    /** Темп по повторяемости всплесков громкости. */
    private fun tempo(x: FloatArray, rate: Int): Float {
        val frames = x.size / HOP
        val onset = FloatArray(frames)
        var previous = 0f
        for (f in 0 until frames) {
            var e = 0f
            for (i in f * HOP until (f + 1) * HOP) e += x[i] * x[i]
            val level = ln(1f + 1000f * sqrt(e / HOP))
            onset[f] = maxOf(0f, level - previous)
            previous = level
        }
        val mean = onset.average().toFloat()
        for (f in onset.indices) onset[f] -= mean

        val fps = rate.toFloat() / HOP
        val from = (fps * 60f / 200f).toInt()
        val to = (fps * 60f / 60f).toInt() + 1
        val score = FloatArray(to + 2)
        for (lag in from - 1..to + 1) {
            var s = 0f
            for (f in lag until frames) s += onset[f] * onset[f - lag]
            val octaves = ln(fps * 60f / lag / 120f) / ln(2f)
            score[lag] = s / (frames - lag) * exp(-0.5f * (octaves / 0.9f) * (octaves / 0.9f))
        }
        var best = from
        for (lag in from..to) if (score[lag] > score[best]) best = lag
        if (score[best] <= 0f) return 0f
        // уточняем положение пика по соседним значениям
        val bend = score[best - 1] - 2 * score[best] + score[best + 1]
        val shift = if (bend < 0f) 0.5f * (score[best - 1] - score[best + 1]) / bend else 0f
        return fps * 60f / (best + shift.coerceIn(-0.5f, 0.5f))
    }

    /** Тональность: энергия по двенадцати нотам сравнивается с профилями Крумхансл. */
    private fun key(x: FloatArray, rate: Int): String {
        val chroma = FloatArray(12)
        val re = FloatArray(FFT)
        val im = FloatArray(FFT)
        var start = 0
        while (start + FFT <= x.size) {
            for (i in 0 until FFT) {
                re[i] = x[start + i] * (0.5f - 0.5f * cos(2f * PI.toFloat() * i / FFT))
                im[i] = 0f
            }
            fft(re, im)
            for (k in 1 until FFT / 2) {
                val hz = k * rate.toFloat() / FFT
                if (hz < 100f || hz > 2000f) continue
                val note = (69f + 12f * ln(hz / 440f) / ln(2f)).roundToInt()
                chroma[((note % 12) + 12) % 12] += sqrt(sqrt(re[k] * re[k] + im[k] * im[k]))
            }
            start += FFT
        }
        val major = floatArrayOf(6.35f, 2.23f, 3.48f, 2.33f, 4.38f, 4.09f, 2.52f, 5.19f, 2.39f, 3.66f, 2.29f, 2.88f)
        val minor = floatArrayOf(6.33f, 2.68f, 3.52f, 5.38f, 2.60f, 3.53f, 2.54f, 4.75f, 3.98f, 2.69f, 3.34f, 3.17f)
        var best = -2f
        var answer = ""
        for (tonic in 0 until 12) {
            for ((profile, isMinor) in listOf(major to false, minor to true)) {
                val r = correlation(FloatArray(12) { chroma[(tonic + it) % 12] }, profile)
                if (r > best) {
                    best = r
                    val relativeMajor = if (isMinor) (tonic + 3) % 12 else tonic
                    answer = "${(relativeMajor * 7 + 7) % 12 + 1}${if (isMinor) "A" else "B"}"
                }
            }
        }
        return answer
    }

    private fun correlation(a: FloatArray, b: FloatArray): Float {
        val ma = a.average().toFloat()
        val mb = b.average().toFloat()
        var ab = 0f
        var aa = 0f
        var bb = 0f
        for (i in a.indices) {
            ab += (a[i] - ma) * (b[i] - mb)
            aa += (a[i] - ma) * (a[i] - ma)
            bb += (b[i] - mb) * (b[i] - mb)
        }
        return if (aa == 0f) -2f else ab / sqrt(aa * bb)
    }

    /** Быстрое преобразование Фурье на месте, размер: степень двойки. */
    private fun fft(re: FloatArray, im: FloatArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j or bit
            if (i < j) {
                re[i] = re[j].also { re[j] = re[i] }
                im[i] = im[j].also { im[j] = im[i] }
            }
        }
        var len = 2
        while (len <= n) {
            val angle = -2f * PI.toFloat() / len
            val stepRe = cos(angle)
            val stepIm = sin(angle)
            for (i in 0 until n step len) {
                var wr = 1f
                var wi = 0f
                for (k in 0 until len / 2) {
                    val a = i + k
                    val b = a + len / 2
                    val tr = re[b] * wr - im[b] * wi
                    val ti = re[b] * wi + im[b] * wr
                    re[b] = re[a] - tr
                    im[b] = im[a] - ti
                    re[a] += tr
                    im[a] += ti
                    val nextRe = wr * stepRe - wi * stepIm
                    wi = wr * stepIm + wi * stepRe
                    wr = nextRe
                }
            }
            len = len shl 1
        }
    }
}

/** Анализ трека для интерфейса: сразу из базы, иначе считается в фоне. */
@androidx.compose.runtime.Composable
fun rememberAnalysis(trackKey: String, uri: String): TrackAnalysis? {
    val context = androidx.compose.ui.platform.LocalContext.current
    val state = androidx.compose.runtime.produceState<TrackAnalysis?>(initialValue = null, key1 = trackKey) {
        value = null
        value = TrackAnalyzer.analyze(context, StatsDb.get(context), trackKey, uri)
    }
    return state.value
}