package com.ontk.musicstats

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.abs

const val MIX_POINTS = 5

/**
 * Свои кривые перехода. Дорожки: 0/1 громкость, 2/3 бас, 4/5 фильтр; чётные для уходящего трека,
 * нечётные для следующего. Значение 1 означает «звук не изменён», 0: тишина, нет баса, фильтр закрыт.
 */
data class MixCurves(val lanes: List<List<Float>>) {
    fun value(lane: Int, t: Float): Float {
        val x = t.coerceIn(0f, 1f) * (MIX_POINTS - 1)
        val i = x.toInt().coerceAtMost(MIX_POINTS - 2)
        return lanes[lane][i] + (lanes[lane][i + 1] - lanes[lane][i]) * (x - i)
    }

    /** Начало уходящего и конец следующего закреплены, иначе на стыке будет скачок звука. */
    fun locked(lane: Int, point: Int): Boolean =
        if (lane % 2 == 0) point == 0 else point == MIX_POINTS - 1

    fun with(lane: Int, point: Int, v: Float): MixCurves =
        if (locked(lane, point)) this else MixCurves(lanes.mapIndexed { l, points ->
            if (l != lane) points else points.mapIndexed { p, old -> if (p == point) v.coerceIn(0f, 1f) else old }
        })

    fun encode(): String = lanes.joinToString(";") { it.joinToString(",") }

    companion object {
        fun decode(text: String?): MixCurves? {
            val lanes = text?.split(';')?.map { lane -> lane.split(',').mapNotNull { it.toFloatOrNull() } }
                ?: return null
            return if (lanes.size == 6 && lanes.all { it.size == MIX_POINTS }) MixCurves(lanes) else null
        }

        /** Кривые, соответствующие готовому пресету. */
        fun preset(curve: TransitionCurve, bassSwap: Boolean): MixCurves {
            val t = List(MIX_POINTS) { it / (MIX_POINTS - 1f) }
            val flat = List(MIX_POINTS) { 1f }
            return MixCurves(
                listOf(
                    t.map { curve.gains(it).first.coerceIn(0f, 1f) },
                    t.map { curve.gains(it).second.coerceIn(0f, 1f) },
                    if (bassSwap) listOf(1f, 0.5f, 0f, 0f, 0f) else flat,
                    if (bassSwap) listOf(0f, 0f, 0f, 0.5f, 1f) else flat,
                    flat,
                    flat
                )
            )
        }
    }
}

// Свои кривые лежат в отдельной таблице, чтобы не менять версию базы с историей прослушиваний.
private fun SQLiteDatabase.ensureMixTable() = execSQL(
    "CREATE TABLE IF NOT EXISTS transition_curves (from_key TEXT NOT NULL, to_key TEXT NOT NULL, " +
            "data TEXT NOT NULL, PRIMARY KEY (from_key, to_key))"
)

fun StatsDb.mixFor(fromKey: String, toKey: String): MixCurves? {
    val db = writableDatabase
    db.ensureMixTable()
    return db.rawQuery(
        "SELECT data FROM transition_curves WHERE from_key = ? AND to_key = ?", arrayOf(fromKey, toKey)
    ).use { if (it.moveToFirst()) MixCurves.decode(it.getString(0)) else null }
}

fun StatsDb.saveMix(fromKey: String, toKey: String, mix: MixCurves?) {
    val db = writableDatabase
    db.ensureMixTable()
    db.delete("transition_curves", "from_key = ? AND to_key = ?", arrayOf(fromKey, toKey))
    if (mix != null) {
        db.execSQL("INSERT INTO transition_curves VALUES (?, ?, ?)", arrayOf<Any>(fromKey, toKey, mix.encode()))
    }
}

/** Обработка звука одного плеера: бас (полка 200 Гц), срез верхов и срез низов. */
class MixProcessor : BaseAudioProcessor() {
    @Volatile private var bass = 1f
    @Volatile private var lowPass = 1f
    @Volatile private var highPass = 1f

    /** Значения от 0 до 1, где 1 означает «не изменять». */
    fun set(bass: Float, lowPass: Float = 1f, highPass: Float = 1f) {
        this.bass = bass
        this.lowPass = lowPass
        this.highPass = highPass
    }

    fun neutral() = set(1f)

    /** Полосы эквалайзера в дБ. */
    @Volatile
    var eq: List<Float> = Eq.FLAT

    private class Biquad {
        private var b0 = 1f
        private var b1 = 0f
        private var b2 = 0f
        private var a1 = 0f
        private var a2 = 0f
        private val z1 = FloatArray(8)
        private val z2 = FloatArray(8)

        fun coefficients(nb0: Double, nb1: Double, nb2: Double, a0: Double, na1: Double, na2: Double) {
            b0 = (nb0 / a0).toFloat()
            b1 = (nb1 / a0).toFloat()
            b2 = (nb2 / a0).toFloat()
            a1 = (na1 / a0).toFloat()
            a2 = (na2 / a0).toFloat()
        }

        fun run(x: Float, ch: Int): Float {
            val y = b0 * x + z1[ch]
            z1[ch] = b1 * x - a1 * y + z2[ch]
            z2[ch] = b2 * x - a2 * y
            return y
        }
    }

    private val shelf = Biquad()
    private val low = Biquad()
    private val high = Biquad()
    private val bands = Array(5) { Biquad() }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT && inputAudioFormat.channelCount <= 8) inputAudioFormat
        else AudioProcessor.AudioFormat.NOT_SET

    private fun pass(filter: Biquad, hz: Double, isHighPass: Boolean) {
        val w = 2 * PI * minOf(hz, inputAudioFormat.sampleRate * 0.45) / inputAudioFormat.sampleRate
        val alpha = sin(w) / (2 * 0.707)
        val c = cos(w)
        val edge = if (isHighPass) (1 + c) / 2 else (1 - c) / 2
        val middle = if (isHighPass) -(1 + c) else 1 - c
        filter.coefficients(edge, middle, edge, 1 + alpha, -2 * c, 1 - alpha)
    }

    private fun peaking(filter: Biquad, hz: Double, db: Double) {
        val a = 10.0.pow(db / 40)
        val w = 2 * PI * minOf(hz, inputAudioFormat.sampleRate * 0.45) / inputAudioFormat.sampleRate
        val alpha = sin(w) / 2
        val c = cos(w)
        filter.coefficients(1 + alpha * a, -2 * c, 1 - alpha * a, 1 + alpha / a, -2 * c, 1 - alpha / a)
    }

    private fun lowShelf(db: Double) {
        val a = 10.0.pow(db / 40)
        val w = 2 * PI * 200.0 / inputAudioFormat.sampleRate
        val c = cos(w)
        val k = 2 * sqrt(a) * sin(w) / 2 * sqrt(2.0)
        shelf.coefficients(
            a * ((a + 1) - (a - 1) * c + k),
            2 * a * ((a - 1) - (a + 1) * c),
            a * ((a + 1) - (a - 1) * c - k),
            (a + 1) + (a - 1) * c + k,
            -2 * ((a - 1) + (a + 1) * c),
            (a + 1) + (a - 1) * c - k
        )
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size)
        val b = bass
        val lp = lowPass
        val hp = highPass
        val gains = eq
        val flat = gains.all { abs(it) < 0.1f }
        if (flat && b > 0.99f && lp > 0.99f && hp > 0.99f) {
            out.put(inputBuffer)
        } else {
            val useShelf = b <= 0.99f
            val useLow = lp <= 0.99f
            val useHigh = hp <= 0.99f
            if (useShelf) lowShelf(-24.0 * (1 - b))
            if (useLow) pass(low, 200.0 * 100.0.pow(lp.toDouble()), false)
            if (useHigh) pass(high, 20.0 * 150.0.pow(1.0 - hp), true)
            val active = gains.indices.filter { abs(gains[it]) >= 0.1f }.toIntArray()
            for (i in active) peaking(bands[i], Eq.BANDS[i].toDouble(), gains[i].toDouble())
            // подъём полос компенсируется общей громкостью, чтобы звук не хрипел
            val preamp = 10f.pow(-maxOf(0f, gains.max()) / 20f)
            val channels = inputAudioFormat.channelCount
            var ch = 0
            while (inputBuffer.remaining() >= 2) {
                var v = inputBuffer.short.toFloat() * preamp
                for (i in active) v = bands[i].run(v, ch)
                if (useShelf) v = shelf.run(v, ch)
                if (useLow) v = low.run(v, ch)
                if (useHigh) v = high.run(v, ch)
                out.putShort(v.coerceIn(-32768f, 32767f).toInt().toShort())
                ch = (ch + 1) % channels
            }
        }
        out.flip()
    }
}

/** Фабрика рендереров ExoPlayer, которая пропускает звук через [fx]. */
fun mixRenderersFactory(context: Context, fx: MixProcessor): DefaultRenderersFactory =
    object : DefaultRenderersFactory(context) {
        override fun buildAudioSink(
            context: Context,
            enableFloatOutput: Boolean,
            enableAudioTrackPlaybackParams: Boolean
        ): AudioSink = DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf<AudioProcessor>(fx)).build()
    }