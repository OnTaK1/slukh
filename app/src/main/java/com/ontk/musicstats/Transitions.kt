package com.ontk.musicstats

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Как меняется громкость при переходе между треками. */
enum class TransitionCurve(val label: String) {
    FADE("Плавно"),
    LINEAR("Линейно"),
    RISE("Нарастание"),
    CUT("Резко");

    /** (громкость уходящего трека, громкость входящего) для прогресса t от 0 до 1. */
    fun gains(t: Float): Pair<Float, Float> {
        val x = t.coerceIn(0f, 1f)
        return when (this) {
            FADE -> cos(x * PI.toFloat() / 2f) to sin(x * PI.toFloat() / 2f)
            LINEAR -> (1f - x) to x
            // уходящий держится на полной громкости и гаснет во второй половине, входящий нарастает медленно
            RISE -> (if (x < 0.5f) 1f else 1f - (x - 0.5f) * 2f) to (x * x)
            CUT -> (if (x < 1f) 1f else 0f) to (if (x < 1f) 0f else 1f)
        }
    }
}

/**
 * Описание перехода от одного трека к другому.
 * exitMs: позиция в уходящем треке, где начинается переход (-1: так, чтобы он закончился в конце трека).
 * entryMs: с какой позиции стартует следующий трек.
 */
data class TransitionSpec(
    val exitMs: Long,
    val entryMs: Long,
    val durationMs: Long,
    val curve: TransitionCurve,
    val bassSwap: Boolean,
    /** Свои кривые; null: кривые берутся из пресета. */
    val mix: MixCurves? = null
)

/** Ещё не сохранённый переход, который сейчас прослушивают в редакторе. */
data class TransitionPreview(val fromKey: String, val toKey: String, val spec: TransitionSpec)

object Transitions {
    @Volatile
    var preview: TransitionPreview? = null

    /** Увеличивается при сохранении перехода, чтобы плеер перечитал настройки. */
    @Volatile
    var revision = 0

    /** Общий переход из настроек или null, если плавные переходы выключены. */
    fun defaultSpec(): TransitionSpec? {
        if (!AppSettings.crossfadeEnabled) return null
        val curves = TransitionCurve.entries
        return TransitionSpec(
            exitMs = -1L,
            entryMs = 0L,
            durationMs = AppSettings.crossfadeSec * 1000L,
            curve = curves[AppSettings.crossfadeCurve.coerceIn(0, curves.lastIndex)],
            bassSwap = false
        )
    }
}

fun createTransitionTable(db: SQLiteDatabase) {
    db.execSQL(
        "CREATE TABLE IF NOT EXISTS transitions (" +
                "from_key TEXT NOT NULL, to_key TEXT NOT NULL, exit_ms INTEGER NOT NULL, " +
                "entry_ms INTEGER NOT NULL, duration_ms INTEGER NOT NULL, curve TEXT NOT NULL, " +
                "bass INTEGER NOT NULL, PRIMARY KEY (from_key, to_key))"
    )
}

fun StatsDb.transitionFor(fromKey: String, toKey: String): TransitionSpec? =
    readableDatabase.rawQuery(
        "SELECT exit_ms, entry_ms, duration_ms, curve, bass FROM transitions " +
                "WHERE from_key = ? AND to_key = ?", arrayOf(fromKey, toKey)
    ).use { c ->
        if (!c.moveToFirst()) null else TransitionSpec(
            exitMs = c.getLong(0),
            entryMs = c.getLong(1),
            durationMs = c.getLong(2),
            curve = TransitionCurve.entries.firstOrNull { it.name == c.getString(3) } ?: TransitionCurve.FADE,
            bassSwap = c.getInt(4) == 1,
            mix = mixFor(fromKey, toKey)
        )
    }

fun StatsDb.saveTransition(fromKey: String, toKey: String, s: TransitionSpec) {
    val values = ContentValues().apply {
        put("from_key", fromKey)
        put("to_key", toKey)
        put("exit_ms", s.exitMs)
        put("entry_ms", s.entryMs)
        put("duration_ms", s.durationMs)
        put("curve", s.curve.name)
        put("bass", if (s.bassSwap) 1 else 0)
    }
    writableDatabase.insertWithOnConflict("transitions", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    saveMix(fromKey, toKey, s.mix)
    Transitions.revision++
}

fun StatsDb.deleteTransition(fromKey: String, toKey: String) {
    writableDatabase.delete("transitions", "from_key = ? AND to_key = ?", arrayOf(fromKey, toKey))
    saveMix(fromKey, toKey, null)
    Transitions.revision++
}

/** Все свои переходы: для резервной копии. */
fun StatsDb.allTransitions(): List<Triple<String, String, TransitionSpec>> =
    readableDatabase.rawQuery(
        "SELECT from_key, to_key, exit_ms, entry_ms, duration_ms, curve, bass FROM transitions", null
    ).use { c ->
        val list = mutableListOf<Triple<String, String, TransitionSpec>>()
        while (c.moveToNext()) {
            list.add(
                Triple(
                    c.getString(0), c.getString(1),
                    TransitionSpec(
                        c.getLong(2), c.getLong(3), c.getLong(4),
                        TransitionCurve.entries.firstOrNull { it.name == c.getString(5) } ?: TransitionCurve.FADE,
                        c.getInt(6) == 1,
                        mixFor(c.getString(0), c.getString(1))
                    )
                )
            )
        }
        list
    }