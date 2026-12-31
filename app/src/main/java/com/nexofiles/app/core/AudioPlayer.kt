package com.nexofiles.app.core

import android.app.Application
import android.content.ComponentName
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.nexofiles.app.service.PlaybackService

data class Track(val path: String, val title: String, val artist: String, val album: String, val duration: Long)
data class NowPlaying(val path: String, val title: String, val artist: String, val index: Int, val count: Int, val playing: Boolean, val shuffle: Boolean, val repeat: Int)

/** Screen side of the audio player. The player itself lives in [PlaybackService]. */
class AudioPlayer(private val app: Application, private val tell: (String) -> Unit) {
    private var future: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    var now by mutableStateOf<NowPlaying?>(null); private set

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = publish(player)
        override fun onPlayerError(error: PlaybackException) = tell("No se pudo reproducir: formato o códec no compatible")
    }

    init { if (PlaybackService.running) connect {} }

    private fun connect(ready: (MediaController) -> Unit) {
        controller?.takeIf { it.isConnected }?.let { ready(it); return }
        release()
        val pending = MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java))).buildAsync()
        future = pending
        pending.addListener({
            if (future !== pending) return@addListener
            val connected = runCatching { pending.get() }.getOrNull()
            if (connected == null) { tell("No se pudo iniciar el reproductor"); return@addListener }
            controller = connected
            connected.addListener(listener)
            publish(connected)
            ready(connected)
        }, ContextCompat.getMainExecutor(app))
    }
    private fun publish(player: Player) {
        val item = player.currentMediaItem
        now = if (item == null) null else NowPlaying(
            item.mediaId, item.mediaMetadata.title?.toString() ?: item.mediaId.substringAfterLast('/'),
            item.mediaMetadata.artist?.toString().orEmpty(), player.currentMediaItemIndex, player.mediaItemCount,
            player.isPlaying, player.shuffleModeEnabled, player.repeatMode
        )
    }
    fun play(tracks: List<Track>, start: Int) {
        // Every item crosses to the service, so keep the queue within what Android can carry.
        val from = (start - MAX_QUEUE / 2).coerceAtLeast(0)
        val queue = tracks.drop(from).take(MAX_QUEUE).map {
            MediaItem.Builder().setMediaId(it.path)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(it.title).setArtist(it.artist).setAlbumTitle(it.album).build()).build()
        }
        connect { it.setMediaItems(queue, start - from, 0L); it.prepare(); it.play() }
    }
    fun toggle() { controller?.let { if (it.isPlaying) it.pause() else { it.prepare(); it.play() } } }
    fun pause() { controller?.pause() }
    fun next() { controller?.seekToNextMediaItem() }
    fun previous() { controller?.seekToPrevious() }
    fun select(index: Int) { controller?.let { it.seekToDefaultPosition(index); it.play() } }
    fun seek(position: Long) { controller?.seekTo(position) }
    fun position(): Long = controller?.currentPosition ?: 0
    fun duration(): Long = controller?.duration?.takeIf { it > 0 } ?: 0
    fun toggleShuffle() { controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } }
    fun cycleRepeat() {
        controller?.let {
            it.repeatMode = when (it.repeatMode) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL; Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF }
        }
    }
    fun stop() { controller?.let { it.stop(); it.clearMediaItems() } }
    fun queue(): List<Pair<String, String>> = controller?.let { c ->
        List(c.mediaItemCount) { i -> c.getMediaItemAt(i).let { it.mediaId to (it.mediaMetadata.title?.toString() ?: it.mediaId.substringAfterLast('/')) } }
    } ?: emptyList()
    fun release() {
        controller?.removeListener(listener)
        future?.let { MediaController.releaseFuture(it) }
        future = null; controller = null
    }
    private companion object { const val MAX_QUEUE = 500 }
}
