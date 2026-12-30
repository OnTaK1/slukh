package com.ontk.musicstats

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.util.UnstableApi

/**
 * Переходы между треками на двух ExoPlayer.
 *
 * Принцип: пока играет активный плеер, второй («запасной») заранее готовит следующий трек
 * с нужной позиции. В точке выхода второй плеер стартует, громкости меняются по выбранной кривой,
 * а когда переход закончился, медиасессия переключается на второй плеер. Для остального приложения
 * (уведомление, Bluetooth, экран плеера) ничего не меняется: они видят одну сессию.
 *
 * Очередь в обоих плеерах одинаковая, перемешивание делается порядком элементов (режим shuffle
 * у ExoPlayer не используется), поэтому «следующий» трек у обоих один и тот же.
 */
class CrossfadeCoordinator(
    private val session: MediaSession,
    first: ExoPlayer,
    second: ExoPlayer,
    private val firstFx: MixProcessor,
    private val secondFx: MixProcessor,
    private val db: StatsDb
) {
    private companion object {
        const val TAG = "Slukh"
        const val PRELOAD_MS = 4_000L
    }

    private val handler = Handler(Looper.getMainLooper())
    private var active: ExoPlayer = first
    private var standby: ExoPlayer = second
    private var prepared = false
    private var fading = false
    private var released = false
    private var spec: TransitionSpec? = null
    private var effectiveMs = 0L
    private var fadeStart = 0L
    private var lastTick = 0L
    private var fromIndex = C.INDEX_UNSET
    private val firstPlayer = first
    private var cacheKey = ""
    private var cacheSpec: TransitionSpec? = null

    private fun listenerFor(p: ExoPlayer) = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (p !== active) return
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) userChanged()
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            if (p !== active) return
            if (reason == Player.DISCONTINUITY_REASON_SEEK ||
                reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT
            ) userChanged()
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            if (p !== active) return
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) userChanged()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (p === active && fading) standby.playWhenReady = playWhenReady
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (released) return
            try {
                updateEq(active)
                updateEq(standby)
                step()
            } catch (e: Exception) {
                Log.d(TAG, "Переход прерван: $e")
                cancelFade()
            }
            handler.postDelayed(this, if (fading) 40L else 120L)
        }
    }

    /**
     * Плеер, который видит медиасессия. Нужен ради одного случая: «следующий» во время перехода.
     * Следующий трек уже звучит, поэтому сначала завершаем переход, а потом переключаем дальше.
     */
    @UnstableApi
    private inner class SkipAwarePlayer @OptIn(UnstableApi::class) constructor
        (private val own: ExoPlayer) : ForwardingPlayer(own) {
        override fun seekToNext() {
            if (!skipDuringFade(own)) super.seekToNext()
        }

        override fun seekToNextMediaItem() {
            if (!skipDuringFade(own)) super.seekToNextMediaItem()
        }
    }

    private fun skipDuringFade(p: ExoPlayer): Boolean {
        if (!fading || p !== active || active.currentMediaItemIndex != fromIndex) return false
        swap()
        active.seekToNextMediaItem()
        return true
    }

    @OptIn(UnstableApi::class)
    fun start() {
        session.setPlayer(SkipAwarePlayer(active))
        active.addListener(listenerFor(active))
        standby.addListener(listenerFor(standby))
        handler.post(tick)
    }

    fun release() {
        released = true
        handler.removeCallbacksAndMessages(null)
        resetFx()
    }

    private fun keyOf(item: MediaItem): String? = item.mediaMetadata.extras?.getString("k")

    private fun specFor(from: String?, to: String?): TransitionSpec? {
        val key = "$from>$to|${Transitions.revision}|${AppSettings.crossfadeEnabled}|" +
                "${AppSettings.crossfadeSec}|${AppSettings.crossfadeCurve}"
        if (key == cacheKey) return cacheSpec
        cacheKey = key
        val trial = Transitions.preview?.takeIf { it.fromKey == from && it.toKey == to }?.spec
        cacheSpec = trial
            ?: (if (from != null && to != null) db.transitionFor(from, to) else null)
                    ?: Transitions.defaultSpec()
        return cacheSpec
    }

    private fun userChanged() {
        if (fading) cancelFade() else if (prepared) resetStandby()
    }

    private fun step() {
        if (fading) {
            advance()
            return
        }
        val p = active
        if (!p.isPlaying || p.repeatMode == Player.REPEAT_MODE_ONE) return
        val next = p.nextMediaItemIndex
        if (next == C.INDEX_UNSET) return
        val dur = p.duration
        if (dur == C.TIME_UNSET || dur <= 0L) return
        val current = p.currentMediaItem ?: return
        val s = specFor(keyOf(current), keyOf(p.getMediaItemAt(next)))
        if (s == null) {
            if (prepared) resetStandby()
            return
        }
        val fadeMs = if (s.curve == TransitionCurve.CUT) 0L else s.durationMs
        val exit = (if (s.exitMs >= 0) s.exitMs else dur - fadeMs).coerceIn(0L, maxOf(0L, dur - 200L))
        val pos = p.currentPosition
        if (!prepared) {
            if (pos >= exit - PRELOAD_MS) preload(next, s)
            return
        }
        if (pos >= exit) beginFade(s, dur)
    }

    private fun preload(next: Int, s: TransitionSpec) {
        val items = ArrayList<MediaItem>(active.mediaItemCount)
        for (i in 0 until active.mediaItemCount) items.add(active.getMediaItemAt(i))
        standby.repeatMode = active.repeatMode
        standby.volume = 0f
        applyFilters(s, 0f)
        fxOf(standby).eq = Eq.gainsFor(db, keyOf(items[next]).orEmpty())
        eqSeen[if (standby === firstPlayer) 0 else 1] = ""
        standby.setMediaItems(items, next, s.entryMs.coerceAtLeast(0L))
        standby.playWhenReady = false
        standby.prepare()
        prepared = true
    }

    private fun beginFade(s: TransitionSpec, dur: Long) {
        if (standby.playbackState != Player.STATE_READY) {
            // следующий трек ещё не готов: ждём, а если время вышло, обычный переход сделает ExoPlayer
            if (active.currentPosition > dur - 400L) resetStandby()
            return
        }
        val pos = active.currentPosition
        val fadeMs = if (s.curve == TransitionCurve.CUT) 0L else minOf(s.durationMs, maxOf(0L, dur - pos - 150L))
        spec = s
        effectiveMs = fadeMs
        fromIndex = active.currentMediaItemIndex
        fadeStart = SystemClock.elapsedRealtime()
        lastTick = fadeStart
        standby.volume = if (fadeMs <= 0L) 1f else gainsAt(s, 0f).second
        if (fadeMs > 0L) applyFilters(s, 0f)
        standby.play()
        if (fadeMs <= 0L) {
            swap()
            return
        }
        fading = true
    }

    private fun advance() {
        val s = spec
        if (s == null) {
            cancelFade()
            return
        }
        // активный дошёл до конца и сам перешёл дальше: завершаем переход
        if (active.currentMediaItemIndex != fromIndex) {
            swap()
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (!active.playWhenReady) { // на паузе время перехода не идёт
            fadeStart += now - lastTick
            lastTick = now
            return
        }
        lastTick = now
        val t = ((now - fadeStart).toFloat() / effectiveMs).coerceIn(0f, 1f)
        val (out, inn) = gainsAt(s, t)
        active.volume = out
        standby.volume = inn
        applyFilters(s, t)
        if (t >= 1f) swap()
    }

    @OptIn(UnstableApi::class)
    private fun swap() {
        val old = active
        val new = standby
        new.volume = 1f
        // аудиофокус должен быть у того плеера, который теперь главный
        old.setAudioAttributes(old.audioAttributes, false)
        new.setAudioAttributes(new.audioAttributes, true)
        session.setPlayer(SkipAwarePlayer(new))
        active = new
        standby = old
        old.playWhenReady = false
        old.stop()
        old.clearMediaItems()
        old.volume = 1f
        fading = false
        prepared = false
        spec = null
        resetFx()
    }

    private fun cancelFade() {
        active.volume = 1f
        resetStandby()
        fading = false
        spec = null
        resetFx()
    }

    private fun resetStandby() {
        standby.playWhenReady = false
        standby.stop()
        standby.clearMediaItems()
        prepared = false
        resetFx()
    }

    // ---- громкость, бас и фильтры по кривым ----

    private fun fxOf(p: ExoPlayer) = if (p === firstPlayer) firstFx else secondFx

    private fun gainsAt(s: TransitionSpec, t: Float): Pair<Float, Float> =
        s.mix?.let { it.value(0, t) to it.value(1, t) } ?: s.curve.gains(t)

    private fun applyFilters(s: TransitionSpec, t: Float) {
        if (s.curve == TransitionCurve.CUT) return
        val m = s.mix ?: MixCurves.preset(s.curve, s.bassSwap)
        // уходящему режем верха, следующему низы
        fxOf(active).set(m.value(2, t), lowPass = m.value(4, t))
        fxOf(standby).set(m.value(3, t), highPass = m.value(5, t))
    }

    private val eqSeen = arrayOf("", "")

    /** Ставит плееру эквалайзер того трека, который в нём сейчас. */
    private fun updateEq(p: ExoPlayer) {
        val item = p.currentMediaItem ?: return
        val key = keyOf(item).orEmpty()
        val slot = if (p === firstPlayer) 0 else 1
        val stamp = "$key|${Eq.revision}"
        val fx = fxOf(p)
        if (eqSeen[slot] == stamp) return
        eqSeen[slot] = stamp
        fx.eq = Eq.gainsFor(db, key)
    }

    private fun resetFx() {
        firstFx.neutral()
        secondFx.neutral()
    }
}