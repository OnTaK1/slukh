package com.ontk.musicstats

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Эквалайзер плеера Slukh: пять полос от -12 до +12 дБ, общий и для отдельных треков. */
object Eq {
    val BANDS = floatArrayOf(60f, 230f, 910f, 3600f, 14000f)
    val LABELS = listOf("60", "230", "910", "3,6к", "14к")
    const val MAX_DB = 12f
    val FLAT = List(5) { 0f }

    val PRESETS = listOf(
        "Ровно" to FLAT,
        "Бас" to listOf(6f, 4f, 0f, 0f, 0f),
        "Вокал" to listOf(-2f, 0f, 3f, 4f, 1f),
        "Высокие" to listOf(0f, 0f, 0f, 3f, 6f),
        "Рок" to listOf(4f, 2f, -2f, 2f, 4f),
        "Электроника" to listOf(5f, 2f, -1f, 2f, 4f)
    )

    var enabled by mutableStateOf(false)
        private set
    var global by mutableStateOf(FLAT)
        private set

    /** Растёт при каждом изменении, чтобы плеер перечитал настройки. */
    @Volatile
    var revision = 0

    /** Профиль трека, который прямо сейчас двигают пальцем (ещё не записан в базу). */
    @Volatile
    var draft: Pair<String, List<Float>>? = null

    private fun prefs(context: Context) = context.getSharedPreferences("equalizer", Context.MODE_PRIVATE)

    fun load(context: Context) {
        enabled = prefs(context).getBoolean("enabled", false)
        global = decode(prefs(context).getString("global", null)) ?: FLAT
        revision++
    }

    fun switch(context: Context, on: Boolean) {
        enabled = on
        prefs(context).edit().putBoolean("enabled", on).apply()
        revision++
    }

    fun setGlobal(context: Context, gains: List<Float>, save: Boolean = true) {
        global = gains
        if (save) prefs(context).edit().putString("global", encode(gains)).apply()
        revision++
    }

    fun gainsFor(db: StatsDb, trackKey: String): List<Float> {
        if (!enabled) return FLAT
        draft?.let { if (it.first == trackKey) return it.second }
        return (if (trackKey.isEmpty()) null else db.trackEq(trackKey)) ?: global
    }

    fun encode(gains: List<Float>): String = gains.joinToString(",")

    fun decode(text: String?): List<Float>? =
        text?.split(',')?.mapNotNull { it.toFloatOrNull()?.coerceIn(-MAX_DB, MAX_DB) }?.takeIf { it.size == 5 }
}

private fun SQLiteDatabase.ensureEqTable() =
    execSQL("CREATE TABLE IF NOT EXISTS track_eq (track_key TEXT PRIMARY KEY, gains TEXT NOT NULL)")

fun StatsDb.trackEq(trackKey: String): List<Float>? {
    val db = writableDatabase
    db.ensureEqTable()
    return db.rawQuery("SELECT gains FROM track_eq WHERE track_key = ?", arrayOf(trackKey))
        .use { if (it.moveToFirst()) Eq.decode(it.getString(0)) else null }
}

/** null удаляет профиль трека. */
fun StatsDb.saveTrackEq(trackKey: String, gains: List<Float>?) {
    val db = writableDatabase
    db.ensureEqTable()
    if (gains == null) db.delete("track_eq", "track_key = ?", arrayOf(trackKey))
    else db.execSQL("INSERT OR REPLACE INTO track_eq VALUES (?, ?)", arrayOf<Any>(trackKey, Eq.encode(gains)))
    Eq.revision++
}

fun StatsDb.allTrackEq(): List<Pair<String, String>> {
    val db = writableDatabase
    db.ensureEqTable()
    return db.rawQuery("SELECT track_key, gains FROM track_eq", null).use { c ->
        buildList { while (c.moveToNext()) add(c.getString(0) to c.getString(1)) }
    }
}

/** Окно эквалайзера. Профиль трека доступен, когда в плеере что-то играет. */
@Composable
fun EqualizerDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val db = remember { StatsDb.get(context).also { Eq.load(context) } }
    val track = PlayerController.queue.getOrNull(PlayerController.currentIndex)?.takeIf { it.key.isNotEmpty() }
    var tab by remember { mutableIntStateOf(0) }
    val forTrack = tab == 1 && track != null
    var profile by remember(track?.key) { mutableStateOf(track?.let { db.trackEq(it.key) }) }
    val gains = if (forTrack) profile ?: Eq.global else Eq.global

    fun apply(new: List<Float>, save: Boolean) {
        if (forTrack) {
            val key = track!!.key
            profile = new
            if (save) {
                db.saveTrackEq(key, new)
                Eq.draft = null
            } else {
                Eq.draft = key to new
                Eq.revision++
            }
        } else {
            Eq.setGlobal(context, new, save)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Эквалайзер") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = Eq.enabled, onCheckedChange = { Eq.switch(context, it) })
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(if (Eq.enabled) "Включён" else "Выключен", fontWeight = FontWeight.Bold)
                }
                if (track != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Pills(listOf("Все треки", "Этот трек"), tab) { tab = it }
                }
                if (forTrack) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        "${track!!.title}: " +
                                if (profile == null) "пока как у всех треков" else "свой профиль",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Pills(Eq.PRESETS.map { it.first }, Eq.PRESETS.indexOfFirst { it.second == gains }) {
                    apply(Eq.PRESETS[it].second, true)
                }
                Spacer(modifier = Modifier.height(10.dp))
                EqBands(gains, onChange = { apply(it, false) }, onDone = { apply(it, true) })
                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Eq.LABELS.forEach { Text(it, style = MaterialTheme.typography.labelSmall) }
                }
                if (forTrack && profile != null) {
                    TextButton(onClick = {
                        db.saveTrackEq(track!!.key, null)
                        profile = null
                    }) { Text("Убрать профиль трека") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Готово") } }
    )
}

/** Пять вертикальных ползунков: ведёшь пальцем по полосе вверх или вниз. */
@Composable
private fun EqBands(gains: List<Float>, onChange: (List<Float>) -> Unit, onDone: (List<Float>) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val latest by rememberUpdatedState(gains)
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(180.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(cs.surfaceVariant)
            .pointerInput(Unit) {
                val pad = 14.dp.toPx()
                var band = 0
                var current = latest
                detectDragGestures(
                    onDragStart = {
                        band = (it.x / (size.width / 5f)).toInt().coerceIn(0, 4)
                        current = latest
                    },
                    onDragEnd = { done(current) },
                    onDragCancel = { done(current) },
                    onDrag = { event, _ ->
                        event.consume()
                        val part = 1f - (event.position.y - pad) / (size.height - 2 * pad)
                        val db = (part * 2f - 1f).coerceIn(-1f, 1f) * Eq.MAX_DB
                        current = current.mapIndexed { i, old -> if (i == band) db else old }
                        change(current)
                    }
                )
            }
    ) {
        val pad = 14.dp.toPx()
        val column = size.width / 5f
        val middle = size.height / 2f
        drawLine(cs.outline, Offset(0f, middle), Offset(size.width, middle), strokeWidth = 1.dp.toPx())
        gains.forEachIndexed { i, db ->
            val x = column * (i + 0.5f)
            val y = middle - db / Eq.MAX_DB * (middle - pad)
            drawLine(cs.outline, Offset(x, pad), Offset(x, size.height - pad), 4.dp.toPx(), StrokeCap.Round)
            drawLine(cs.primary, Offset(x, middle), Offset(x, y), 4.dp.toPx(), StrokeCap.Round)
            val half = 8.dp.toPx()
            drawRect(cs.primary, Offset(x - half, y - half), size.copy(width = half * 2, height = half * 2))
        }
    }
}