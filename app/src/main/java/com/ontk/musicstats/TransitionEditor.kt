package com.ontk.musicstats

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import kotlinx.coroutines.delay
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.roundToInt
import kotlin.math.abs

private const val ZONE_START = 0.2f // зона перехода занимает середину графика
private const val ZONE_END = 0.8f
private const val LEAD_MS = 4_500L // сколько играет до начала перехода при прослушивании

/** Что было до прослушивания, чтобы вернуть всё на место. */
private data class Preview(
    val from: QueueItem,
    val to: QueueItem,
    val positionMs: Long,
    val wasPlaying: Boolean,
    val lengthMs: Long
)

/** Редактор перехода: волны обоих треков, точки выхода и входа двигаются пальцем. */
@Composable
fun TransitionEditor(current: QueueItem?, next: QueueItem?) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val db = remember { StatsDb.get(context) }
    var pickerOpen by remember { mutableStateOf(false) }
    var version by remember { mutableIntStateOf(0) }
    var preview by remember { mutableStateOf<Preview?>(null) }

    fun stopPreview() {
        val p = preview ?: return
        preview = null
        Transitions.preview = null
        Transitions.revision++
        PlayerController.restore(p.from.index, p.positionMs, p.wasPlaying)
    }
    DisposableEffect(Unit) { onDispose { stopPreview() } }
    LaunchedEffect(preview) {
        val p = preview ?: return@LaunchedEffect
        delay(p.lengthMs)
        stopPreview()
    }

    if (pickerOpen) PairPicker { pickerOpen = false }

    // во время прослушивания редактор держит свою пару, даже когда плеер уже перешёл дальше
    val from = preview?.from ?: current
    val to = preview?.to ?: next

    if (from == null || from.key.isEmpty()) {
        Text("Для этого трека переходы недоступны.", color = cs.onSurfaceVariant)
        return
    }

    val fromInfo = rememberAnalysis(from.key, from.uri)
    val toInfo = rememberAnalysis(to?.key.orEmpty(), to?.uri.orEmpty())

    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TrackCard(from, "сейчас играет")
        Spacer(modifier = Modifier.height(10.dp))
        if (to == null || to.key.isEmpty()) {
            Text(
                "Дальше ничего не стоит. Выбери трек, к которому нужно настроить переход.",
                color = cs.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            Button(onClick = { pickerOpen = true }, shape = PillShape) { Text("Выбрать следующий трек") }
            return@Column
        }

        val key = "${from.key}>${to.key}|$version"
        val existing = remember(key) { db.transitionFor(from.key, to.key) }
        val base = existing ?: Transitions.defaultSpec()
        ?: TransitionSpec(-1L, 0L, 6_000L, TransitionCurve.FADE, false)
        var auto by remember(key) { mutableStateOf(existing == null) }
        var curve by remember(key) { mutableStateOf(base.curve) }
        var durationSec by remember(key) { mutableFloatStateOf((base.durationMs / 1000f).coerceIn(1f, 20f)) }
        var autoExit by remember(key) { mutableStateOf(base.exitMs < 0) }
        var ownExit by remember(key) { mutableFloatStateOf(maxOf(0f, base.exitMs / 1000f)) }
        var entrySec by remember(key) { mutableFloatStateOf(base.entryMs / 1000f) }
        var bass by remember(key) { mutableStateOf(base.bassSwap) }
        var mix by remember(key) { mutableStateOf(base.mix) }
        val shown = mix ?: MixCurves.preset(curve, bass)
        fun volume(lane: Int): (Float) -> Float = { t ->
            mix?.value(lane, t) ?: curve.gains(t).let { if (lane == 0) it.first else it.second }
        }

        val fromSec = maxOf(2f, from.durationMs / 1000f)
        val toSec = maxOf(2f, to.durationMs / 1000f)
        val fade = if (curve == TransitionCurve.CUT) 0.2f else durationSec
        val lastExit = maxOf(0f, fromSec - fade)
        val exitSec = if (autoExit) lastExit else ownExit.coerceIn(0f, lastExit)
        val span = if (curve == TransitionCurve.CUT) 6f else durationSec

        fun spec() = TransitionSpec(
            exitMs = if (autoExit) -1L else (exitSec * 1000).toLong(),
            entryMs = (entrySec * 1000).toLong(),
            durationMs = (durationSec * 1000).toLong(),
            curve = curve,
            bassSwap = bass,
            mix = mix
        )

        WaveLane(from.uri, exitSec, fromSec, span, curve, outgoing = true, volume = volume(0)) { delta ->
            stopPreview()
            auto = false
            ownExit = (exitSec + delta).coerceIn(0f, lastExit)
            autoExit = false
        }
        Spacer(modifier = Modifier.height(4.dp))
        WaveLane(to.uri, entrySec, toSec, span, curve, outgoing = false, volume = volume(1)) { delta ->
            stopPreview()
            auto = false
            entrySec = (entrySec + delta).coerceIn(0f, toSec - 1f)
        }
        Spacer(modifier = Modifier.height(6.dp))
        MonoLabel(
            "выход ${clockText((exitSec * 1000).toLong())} · вход ${clockText((entrySec * 1000).toLong())}" +
                    " · тяни волну пальцем"
        )
        Spacer(modifier = Modifier.height(8.dp))
        TrackCard(to, "дальше", "Сменить") {
            stopPreview()
            pickerOpen = true
        }
        if (fromInfo != null && toInfo != null && fromInfo.bpm > 0f && toInfo.bpm > 0f) {
            val percent = ((toInfo.bpm - fromInfo.bpm) / fromInfo.bpm * 100).roundToInt()
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                (if (fromInfo.keyFits(toInfo)) "Тональности сочетаются" else "Тональности могут спорить") +
                        " · разница темпа ${abs(percent)}%",
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PresetTile("Авто", auto) {
                stopPreview()
                auto = true
                val d = Transitions.defaultSpec()
                curve = d?.curve ?: TransitionCurve.FADE
                durationSec = (d?.durationMs ?: 6_000L) / 1000f
                autoExit = true
                entrySec = 0f
                bass = false
                mix = null
            }
            TransitionCurve.entries.forEach { c ->
                PresetTile(c.label, !auto && mix == null && curve == c) {
                    stopPreview()
                    auto = false
                    curve = c
                    mix = null
                }
            }
            if (mix != null) PresetTile("Свой", !auto) {
                stopPreview()
                auto = false
            }
        }

        if (curve != TransitionCurve.CUT) {
            Spacer(modifier = Modifier.height(10.dp))
            val barSec = fromInfo?.bpm?.takeIf { it > 0f }?.let { 240f / it } // такт из четырёх долей
            MonoLabel(
                "длительность: ${durationSec.roundToInt()} с" +
                        (barSec?.let { " · тактов: ${"%.1f".format(durationSec / it)}" } ?: "")
            )
            if (barSec != null) {
                val bars = listOf(1, 2, 4, 8).filter { it * barSec in 1f..20f }
                Spacer(modifier = Modifier.height(6.dp))
                Pills(bars.map { "$it т." }, bars.indexOfFirst { abs(it * barSec - durationSec) < 0.05f }) {
                    stopPreview()
                    auto = false
                    durationSec = bars[it] * barSec
                }
            }
            SquareSlider(
                value = durationSec,
                onValueChange = {
                    stopPreview()
                    auto = false
                    durationSec = it
                },
                valueRange = 1f..20f
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = bass, onCheckedChange = {
                stopPreview()
                auto = false
                bass = it
                mix?.let { m ->
                    val p = MixCurves.preset(curve, it)
                    mix = MixCurves(m.lanes.mapIndexed { l, points -> if (l == 2 || l == 3) p.lanes[l] else points })
                }
            })
            Spacer(modifier = Modifier.width(10.dp))
            Text("Свап баса", modifier = Modifier.weight(1f))
        }

        if (curve != TransitionCurve.CUT) {
            Spacer(modifier = Modifier.height(10.dp))
            CurveEditor(shown) {
                stopPreview()
                auto = false
                mix = it
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                if (preview != null) {
                    stopPreview()
                } else if (PlayerController.repeatMode == Player.REPEAT_MODE_ONE) {
                    Toast.makeText(context, "Выключи повтор одного трека", Toast.LENGTH_SHORT).show()
                } else {
                    val start = maxOf(0L, (exitSec * 1000).toLong() - LEAD_MS)
                    Transitions.preview = TransitionPreview(
                        from.key, to.key,
                        // при «Авто» без общего перехода всё равно показываем то, что на экране
                        spec()
                    )
                    Transitions.revision++
                    preview = Preview(
                        from, to, PlayerController.positionMs(), PlayerController.isPlaying,
                        (exitSec * 1000).toLong() - start + (fade * 1000).toLong() + 4_000L
                    )
                    PlayerController.restore(from.index, start, true)
                }
            }, shape = PillShape) { Text(if (preview != null) "Стоп" else "Прослушать") }
            Button(onClick = {
                if (auto) db.deleteTransition(from.key, to.key)
                else db.saveTransition(from.key, to.key, spec())
                Toast.makeText(context, "Переход сохранён", Toast.LENGTH_SHORT).show()
                version++
            }, shape = PillShape) { Text("Сохранить") }
            if (existing != null) {
                OutlinedButton(onClick = {
                    stopPreview()
                    db.deleteTransition(from.key, to.key)
                    version++
                }, shape = PillShape) { Text("Сбросить") }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}

/**
 * Дорожка одного трека. [startSec]: позиция трека у левого края зоны перехода,
 * [spanSec]: сколько секунд умещается в зоне. Перетаскивание сообщает сдвиг в секундах.
 */
@Composable
private fun WaveLane(
    uri: String,
    startSec: Float,
    totalSec: Float,
    spanSec: Float,
    curve: TransitionCurve,
    outgoing: Boolean,
    volume: (Float) -> Float,
    onShift: (Float) -> Unit
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var width by remember { mutableIntStateOf(1) }
    // пустой массив: волну построить не удалось, null: ещё строится
    val peaks by produceState<FloatArray?>(initialValue = null, key1 = uri) {
        value = null
        value = Waveforms.load(context, uri) ?: FloatArray(0)
    }
    val line = if (outgoing) Color(0xFF45B6E6) else cs.primary

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(96.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(cs.surfaceVariant)
            .onSizeChanged { width = it.width }
            .draggable(
                state = rememberDraggableState { dx ->
                    onShift(-dx / (width * (ZONE_END - ZONE_START)) * spanSec)
                },
                orientation = Orientation.Horizontal
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val x0 = w * ZONE_START
            val x1 = w * ZONE_END
            val secPerPx = spanSec / (x1 - x0)
            fun gain(x: Float): Float {
                // при резком переходе смена происходит у левого края зоны
                if (curve == TransitionCurve.CUT) return if ((x < x0) == outgoing) 1f else 0f
                return volume(((x - x0) / (x1 - x0)).coerceIn(0f, 1f))
            }

            drawRect(cs.onSurface.copy(alpha = 0.07f), Offset(x0, 0f), size.copy(width = x1 - x0))

            val data = peaks
            val step = 4.dp.toPx()
            var x = step / 2f
            while (x < w) {
                val t = startSec + (x - x0) * secPerPx
                if (t >= 0f && t <= totalSec) {
                    val amp = data?.getOrNull((t * Waveforms.PER_SECOND).toInt()) ?: 0.08f
                    val half = maxOf(1.dp.toPx(), amp * h * 0.42f)
                    drawLine(
                        cs.onSurface.copy(alpha = 0.2f + 0.6f * gain(x)),
                        Offset(x, h / 2f - half),
                        Offset(x, h / 2f + half),
                        strokeWidth = 2.5.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
                x += step
            }

            val pad = 6.dp.toPx()
            val path = Path()
            for (i in 0..60) {
                val px = w * i / 60f
                val y = pad + (1f - gain(px)) * (h - 2 * pad)
                if (i == 0) path.moveTo(px, y) else path.lineTo(px, y)
            }
            drawPath(path, line, style = Stroke(width = 2.5.dp.toPx(), join = StrokeJoin.Round))
        }
        if (peaks == null) Text("Строю волну…", style = MaterialTheme.typography.labelSmall)
    }
}

/** Кривые громкости, баса и фильтров: точки двигаются пальцем вверх и вниз. */
@Composable
private fun CurveEditor(mix: MixCurves, onChange: (MixCurves) -> Unit) {
    val cs = MaterialTheme.colorScheme
    var tab by remember { mutableIntStateOf(0) }
    var side by remember { mutableIntStateOf(0) }
    val latest by rememberUpdatedState(mix)
    val change by rememberUpdatedState(onChange)
    val colors = listOf(Color(0xFF45B6E6), cs.primary)

    Pills(listOf("Громкость", "Бас", "Фильтр"), tab) { tab = it }
    Spacer(modifier = Modifier.height(6.dp))
    Pills(listOf("Уходящий", "Следующий"), side) { side = it }
    Spacer(modifier = Modifier.height(6.dp))
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(170.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(cs.surfaceVariant)
            .pointerInput(tab, side) {
                val pad = 16.dp.toPx()
                var point = 0
                detectDragGestures(
                    onDragStart = { at ->
                        val step = (size.width - 2 * pad) / (MIX_POINTS - 1)
                        point = ((at.x - pad) / step).roundToInt().coerceIn(0, MIX_POINTS - 1)
                    },
                    onDrag = { event, _ ->
                        event.consume()
                        val v = 1f - (event.position.y - pad) / (size.height - 2 * pad)
                        val lane = tab * 2 + side
                        if (!latest.locked(lane, point)) change(latest.with(lane, point, v))
                    }
                )
            }
    ) {
        val pad = 16.dp.toPx()
        val step = (size.width - 2 * pad) / (MIX_POINTS - 1)
        for (i in 0 until MIX_POINTS) {
            drawLine(cs.outline, Offset(pad + i * step, pad), Offset(pad + i * step, size.height - pad))
        }
        for (s in listOf(1 - side, side)) { // выбранная кривая рисуется поверх
            val lane = tab * 2 + s
            val color = colors[s].copy(alpha = if (s == side) 1f else 0.35f)
            val points = List(MIX_POINTS) {
                Offset(pad + it * step, pad + (1f - mix.lanes[lane][it]) * (size.height - 2 * pad))
            }
            for (i in 1 until MIX_POINTS) {
                drawLine(color, points[i - 1], points[i], strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
            }
            if (s == side) points.forEachIndexed { i, p ->
                if (!mix.locked(lane, i)) drawCircle(color, 7.dp.toPx(), p)
            }
        }
    }
    Text(
        when (tab) {
            0 -> "Выше значит громче."
            1 -> "Выше значит больше баса."
            else -> "Ниже значит сильнее фильтр: уходящий глохнет, у следующего пропадают низы."
        },
        style = MaterialTheme.typography.bodySmall,
        color = cs.onSurfaceVariant
    )
}

@Composable
private fun PresetTile(label: String, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) cs.onSurface else cs.surface,
        contentColor = if (selected) cs.surface else cs.onSurface,
        border = BorderStroke(1.dp, cs.outline)
    ) {
        Text(label, modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp), fontWeight = FontWeight.Bold)
    }
}