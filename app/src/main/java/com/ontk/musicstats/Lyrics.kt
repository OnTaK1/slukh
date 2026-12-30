package com.ontk.musicstats

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class LyricLine(val timeMs: Long, val text: String)

data class LyricsData(val synced: String?, val plain: String?)

fun createLyricsTable(db: SQLiteDatabase) {
    db.execSQL(
        "CREATE TABLE IF NOT EXISTS lyrics (" +
                "track_key TEXT PRIMARY KEY, synced TEXT, plain TEXT, source TEXT NOT NULL, " +
                "updated_at INTEGER NOT NULL)"
    )
}

fun StatsDb.lyricsFor(trackKey: String): LyricsData? =
    readableDatabase.rawQuery("SELECT synced, plain FROM lyrics WHERE track_key = ?", arrayOf(trackKey))
        .use { if (it.moveToFirst()) LyricsData(it.getString(0), it.getString(1)) else null }

fun StatsDb.saveLyrics(trackKey: String, data: LyricsData, source: String) {
    val values = ContentValues().apply {
        put("track_key", trackKey)
        put("synced", data.synced)
        put("plain", data.plain)
        put("source", source)
        put("updated_at", System.currentTimeMillis())
    }
    writableDatabase.insertWithOnConflict("lyrics", null, values, SQLiteDatabase.CONFLICT_REPLACE)
}

fun StatsDb.deleteLyrics(trackKey: String) {
    writableDatabase.delete("lyrics", "track_key = ?", arrayOf(trackKey))
}

object Lyrics {
    private val STAMP = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")

    /** Разбирает текст в формате LRC (строки вида [01:23.45] слова). */
    fun parseLrc(text: String): List<LyricLine> {
        val out = mutableListOf<LyricLine>()
        for (raw in text.lines()) {
            val stamps = STAMP.findAll(raw).toList()
            if (stamps.isEmpty()) continue
            val line = raw.substring(stamps.last().range.last + 1).trim()
            for (m in stamps) {
                val minutes = m.groupValues[1].toLong()
                val seconds = m.groupValues[2].toLong()
                val frac = m.groupValues[3]
                val ms = if (frac.isEmpty()) 0L else frac.padEnd(3, '0').take(3).toLong()
                out.add(LyricLine((minutes * 60 + seconds) * 1000 + ms, line))
            }
        }
        return out.sortedBy { it.timeMs }
    }

    /** Текст, вставленный пользователем: с метками времени считается синхронизированным. */
    fun fromPasted(text: String): LyricsData {
        val trimmed = text.trim()
        return if (STAMP.containsMatchIn(trimmed)) {
            LyricsData(trimmed, parseLrc(trimmed).joinToString("\n") { it.text })
        } else {
            LyricsData(null, trimmed)
        }
    }

    /**
     * Ищет текст в открытой базе LRCLIB (lrclib.net) по исполнителю, названию и длительности.
     * Вызывать только по явной просьбе пользователя: имя исполнителя и название уходят в интернет.
     * Блокирующий вызов, запускать в фоне. null: не найдено или нет связи.
     */
    fun fetchOnline(artist: String, title: String, album: String, durationSec: Long): LyricsData? {
        val url = "https://lrclib.net/api/get?artist_name=${Uri.encode(artist)}" +
                "&track_name=${Uri.encode(title)}" +
                (if (album.isNotBlank()) "&album_name=${Uri.encode(album)}" else "") +
                (if (durationSec > 0) "&duration=$durationSec" else "")
        val conn = URL(url).openConnection() as HttpURLConnection
        return try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 10_000
            conn.setRequestProperty("User-Agent", "Slukh (https://github.com/OnTaK1/slukh)")
            if (conn.responseCode !in 200..299) return null
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val synced = if (json.isNull("syncedLyrics")) null else json.getString("syncedLyrics")
            val plain = if (json.isNull("plainLyrics")) null else json.getString("plainLyrics")
            if (synced.isNullOrBlank() && plain.isNullOrBlank()) null else LyricsData(synced, plain)
        } catch (e: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }
}