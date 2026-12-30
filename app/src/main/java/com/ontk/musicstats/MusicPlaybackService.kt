package com.ontk.musicstats

import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import android.app.PendingIntent
import androidx.media3.session.DefaultMediaNotificationProvider

val MUSIC_ATTRS: AudioAttributes = AudioAttributes.Builder()
    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
    .setUsage(C.USAGE_MEDIA)
    .build()

/**
 * Фоновый плеер Slukh. Внутри два ExoPlayer: один играет, второй готовит следующий трек
 * для плавных и настраиваемых переходов (см. CrossfadeCoordinator). Снаружи это одна медиасессия:
 * Media3 сам показывает уведомление, а слушатель статистики видит воспроизведение как в обычном плеере.
 */
class MusicPlaybackService : MediaSessionService() {

    private var session: MediaSession? = null
    private var coordinator: CrossfadeCoordinator? = null
    private var first: ExoPlayer? = null
    private var second: ExoPlayer? = null

    private class Callback : MediaSession.Callback {
        // Контроллер присылает элементы очереди без адреса файла: возвращаем адрес из метаданных запроса.
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> {
            val resolved = mediaItems.map { item ->
                val uri = item.localConfiguration?.uri ?: item.requestMetadata.mediaUri
                if (uri != null) item.buildUpon().setUri(uri).build() else item
            }.toMutableList()
            return Futures.immediateFuture(resolved)
        }
    }

    private fun newPlayer(handleAudioFocus: Boolean, fx: MixProcessor): ExoPlayer =
        ExoPlayer.Builder(this, mixRenderersFactory(this, fx))
            .setAudioAttributes(MUSIC_ATTRS, handleAudioFocus)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

    override fun onCreate() {
        super.onCreate()
        // свой значок: по нему в шторке и на экране блокировки видно, что играет Slukh
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build()
                .apply { setSmallIcon(R.drawable.ic_stat_slukh) }
        )
        Eq.load(this)
        val fxA = MixProcessor()
        val fxB = MixProcessor()
        val a = newPlayer(true, fxA)
        val b = newPlayer(false, fxB) // аудиофокус держит только главный плеер
        first = a
        second = b
        // нажатие на плеер в шторке и на экране блокировки открывает приложение сразу с плеером
        val open = Intent(this, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN_PLAYER, true)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val openPlayer = PendingIntent.getActivity(
            this, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val s = MediaSession.Builder(this, a)
            .setCallback(Callback())
            .setSessionActivity(openPlayer)
            .build()
        session = s
        coordinator = CrossfadeCoordinator(s, a, b, fxA, fxB, StatsDb.get(this)).also { it.start() }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    // Закрыли приложение смахиванием: если музыка не играет, служба больше не нужна.
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        coordinator?.release()
        coordinator = null
        session?.release()
        session = null
        first?.release()
        second?.release()
        super.onDestroy()
    }
}