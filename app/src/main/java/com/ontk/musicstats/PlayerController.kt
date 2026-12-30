package com.ontk.musicstats

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Элемент очереди для интерфейса. */
data class QueueItem(
    val index: Int,
    val uri: String,
    val title: String,
    val artist: String,
    val key: String,
    val durationMs: Long
)

/**
 * Пульт управления встроенным плеером. Подключается к MusicPlaybackService
 * и отдаёт интерфейсу состояние в виде Compose-состояний.
 */
object PlayerController {
    private const val TAG = "Slukh"

    private var controller: MediaController? = null
    private var connecting = false
    private val waiting = mutableListOf<() -> Unit>()

    var isPlaying by mutableStateOf(false)
        private set
    var hasMedia by mutableStateOf(false)
        private set
    var title by mutableStateOf("")
        private set
    var artist by mutableStateOf("")
        private set
    var durationMs by mutableStateOf(0L)
        private set
    var currentUri by mutableStateOf("")
        private set
    var currentIndex by mutableStateOf(-1)
        private set
    var repeatMode by mutableStateOf(Player.REPEAT_MODE_OFF)
        private set
    var queue by mutableStateOf(listOf<QueueItem>())
        private set

    /** Очередь была перемешана (до следующего запуска нового списка). */
    var shuffled by mutableStateOf(false)
        private set

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) = refresh()
        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) = refresh()
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = refresh()
        override fun onPlaybackStateChanged(playbackState: Int) = refresh()
        override fun onRepeatModeChanged(repeatMode: Int) = refresh()
        override fun onTimelineChanged(timeline: Timeline, reason: Int) = refreshQueue()
    }

    private fun refresh() {
        val c = controller ?: return
        title = c.mediaMetadata.title?.toString().orEmpty()
        artist = c.mediaMetadata.artist?.toString().orEmpty()
        durationMs = c.duration.takeIf { it > 0 } ?: 0L
        hasMedia = c.mediaItemCount > 0
        isPlaying = c.isPlaying
        currentIndex = if (c.mediaItemCount > 0) c.currentMediaItemIndex else -1
        currentUri = c.currentMediaItem?.mediaId.orEmpty()
        repeatMode = c.repeatMode
    }

    private fun refreshQueue() {
        val c = controller ?: return
        queue = List(c.mediaItemCount) { i ->
            val item = c.getMediaItemAt(i)
            val md = item.mediaMetadata
            QueueItem(
                i, item.mediaId, md.title?.toString().orEmpty(), md.artist?.toString().orEmpty(),
                md.extras?.getString("k").orEmpty(), md.extras?.getLong("d") ?: 0L
            )
        }
        refresh()
    }

    /** Подключается к службе (если ещё не подключён) и затем вызывает [onReady]. */
    fun connect(context: Context, onReady: (() -> Unit)? = null) {
        if (controller != null) {
            onReady?.invoke()
            return
        }
        if (onReady != null) waiting.add(onReady)
        if (connecting) return
        connecting = true
        val app = context.applicationContext
        val token = SessionToken(app, ComponentName(app, MusicPlaybackService::class.java))
        val future = MediaController.Builder(app, token).buildAsync()
        future.addListener({
            connecting = false
            try {
                controller = future.get().also { it.addListener(listener) }
                refreshQueue()
                val callbacks = waiting.toList()
                waiting.clear()
                callbacks.forEach { it() }
            } catch (e: Exception) {
                Log.d(TAG, "Не удалось подключиться к плееру: $e")
                waiting.clear()
            }
        }, ContextCompat.getMainExecutor(app))
    }

    private fun toItem(t: LibraryTrack): MediaItem =
        MediaItem.Builder()
            .setMediaId(t.uri)
            .setUri(t.uri)
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(Uri.parse(t.uri)).build())
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(t.title)
                    .setArtist(t.artists)
                    .setAlbumTitle(t.album.ifEmpty { null })
                    .setExtras(Bundle().apply {
                        putString("k", t.trackKey)
                        putLong("d", t.durationMs)
                    })
                    .build()
            )
            .build()

    /** Играет список начиная с [startIndex]. */
    fun playQueue(context: Context, tracks: List<LibraryTrack>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
        connect(context) {
            val c = controller ?: return@connect
            shuffled = false
            c.setMediaItems(tracks.map { toItem(it) }, startIndex.coerceIn(0, tracks.lastIndex), 0L)
            c.prepare()
            c.play()
        }
    }

    /** «Играть следом»: сразу после текущего трека. */
    fun playNext(context: Context, track: LibraryTrack) {
        connect(context) {
            val c = controller ?: return@connect
            if (c.mediaItemCount == 0) {
                playQueue(context, listOf(track))
            } else {
                c.addMediaItem(c.currentMediaItemIndex + 1, toItem(track))
            }
        }
    }

    /** В конец очереди. */
    fun enqueue(context: Context, track: LibraryTrack) {
        connect(context) {
            val c = controller ?: return@connect
            if (c.mediaItemCount == 0) playQueue(context, listOf(track)) else c.addMediaItem(toItem(track))
        }
    }

    /** Перемешивает всё, что будет играть после текущего трека. Текущий не прерывается. */
    fun shuffleRest() {
        val c = controller ?: return
        val from = c.currentMediaItemIndex + 1
        val count = c.mediaItemCount
        if (count - from < 2) return
        val rest = (from until count).map { c.getMediaItemAt(it) }.shuffled()
        c.replaceMediaItems(from, count, rest)
        shuffled = true
    }

    /** Ставит трек из очереди сразу после текущего. */
    fun moveToNext(index: Int) {
        val c = controller ?: return
        if (index !in 0 until c.mediaItemCount) return
        val cur = c.currentMediaItemIndex
        if (index == cur || index == cur + 1) return
        c.moveMediaItem(index, if (index > cur) cur + 1 else cur)
    }

    fun jumpTo(index: Int) {
        val c = controller ?: return
        c.seekTo(index, 0L)
        c.play()
    }

    /** Переход к треку очереди без смены состояния: на паузе остаётся на паузе. */
    fun seekToIndex(index: Int) {
        val c = controller ?: return
        if (index !in 0 until c.mediaItemCount || index == c.currentMediaItemIndex) return
        c.seekTo(index, 0L)
    }

    /** Встаёт на позицию трека очереди и играет или ставит на паузу (для прослушивания перехода). */
    fun restore(index: Int, positionMs: Long, play: Boolean) {
        val c = controller ?: return
        if (index !in 0 until c.mediaItemCount) return
        c.seekTo(index, positionMs)
        if (play) c.play() else c.pause()
    }

    fun removeAt(index: Int) {
        controller?.removeMediaItem(index)
    }

    fun cycleRepeat() {
        val c = controller ?: return
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun toggle() {
        val c = controller ?: return
        if (c.isPlaying) c.pause() else c.play()
    }

    fun next() {
        controller?.seekToNextMediaItem()
    }

    fun previous() {
        controller?.seekToPreviousMediaItem()
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs)
    }

    fun positionMs(): Long = controller?.currentPosition ?: 0L

    // ---- обложки из тегов файла ----

    private val covers = LruCache<String, Bitmap>(48)

    /** Обложка, если она уже в памяти: чтобы при анимации не мигала заглушка. */
    fun cachedCover(uri: String): Bitmap? = covers.get("$uri#1000") ?: covers.get("$uri#200")

    /**
     * Встроенная обложка файла или null. Читается в фоне и кэшируется.
     * [maxSize]: примерный размер стороны в пикселях (для списков хватает 200).
     */
    suspend fun cover(context: Context, uri: String, maxSize: Int = 800): Bitmap? = withContext(Dispatchers.IO) {
        val cacheKey = "$uri#$maxSize"
        covers.get(cacheKey)?.let { return@withContext it }
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, Uri.parse(uri))
            val data = retriever.embeddedPicture ?: return@withContext null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= maxSize) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = BitmapFactory.decodeByteArray(data, 0, data.size, opts)
            if (bmp != null) covers.put(cacheKey, bmp)
            bmp
        } catch (e: Exception) {
            null
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }
}