package com.example.synologymusic

import android.content.ComponentName
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors

/** Puente entre la UI Compose y el MediaLibraryService (mismo player que usa Android Auto). */
object PlayerConnection : Player.Listener {
    private var controller: MediaController? = null
    var current by mutableStateOf<MediaItem?>(null); private set
    var isPlaying by mutableStateOf(false); private set
    var durationMs by mutableLongStateOf(0L); private set
    var error by mutableStateOf<String?>(null); private set
    var radio by mutableStateOf(false); private set
    /** Repetir la canción actual una vez / repetir la lista: independientes. */
    var repeatOnce by mutableStateOf(false); private set
    var repeatList by mutableStateOf(false); private set
    var radioError by mutableStateOf<String?>(null); private set
    /** Cola de reproducción actual y posición de la canción que suena. */
    val queue = mutableStateListOf<MediaItem>()
    var queueIndex by mutableIntStateOf(0); private set

    fun connect(activityCtx: Context) {
        if (controller != null) return
        // Contexto de aplicación: con el de la Activity, al cerrarse esta el sistema olvida el enlace al servicio y el release posterior falla.
        val ctx = activityCtx.applicationContext
        val token = SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))
        val f = MediaController.Builder(ctx, token).setListener(object : MediaController.Listener {
            override fun onDisconnected(controller: MediaController) { this@PlayerConnection.controller = null; current = null; isPlaying = false; queue.clear() }
            override fun onExtrasChanged(controller: MediaController, extras: android.os.Bundle) { radio = extras.getBoolean("radio"); radioError = extras.getString("radio_error"); repeatOnce = extras.getBoolean("repeat_once"); repeatList = extras.getBoolean("repeat_list") }
        }).buildAsync()
        f.addListener({
            try { val c = f.get(); controller = c; c.addListener(this); refresh(c) } catch (e: Exception) { error = "No se pudo iniciar el reproductor" }
        }, MoreExecutors.directExecutor())
    }

    private fun refresh(c: Player, timeline: Boolean = true) {
        current = c.currentMediaItem; isPlaying = c.isPlaying; durationMs = c.duration.coerceAtLeast(0)
        queueIndex = c.currentMediaItemIndex
        if (timeline) { queue.clear(); for (i in 0 until c.mediaItemCount) queue.add(c.getMediaItemAt(i)) }
    }
    override fun onEvents(player: Player, events: Player.Events) = refresh(player, events.contains(Player.EVENT_TIMELINE_CHANGED))
    private fun command(action: String) { controller?.sendCustomCommand(androidx.media3.session.SessionCommand(action, android.os.Bundle.EMPTY), android.os.Bundle.EMPTY) }
    /** Al entrar en modo sin conexión, quita de la cola (y del reproductor) lo que no está descargado. */
    fun pruneOffline() {
        val c = controller ?: return
        if (Services.settings.demo) return
        for (i in c.mediaItemCount - 1 downTo 0) if (!Downloads.isDownloaded(Ids.songId(c.getMediaItemAt(i).mediaId))) c.removeMediaItem(i)
    }
    fun toggleRepeatOnce() = command(Ids.CMD_ONCE)
    fun toggleRepeatList() = command(Ids.CMD_LIST)
    fun skipTo(i: Int) { controller?.let { it.seekToDefaultPosition(i); it.play() } }
    fun removeFromQueue(i: Int) { controller?.removeMediaItem(i) }
    override fun onPlayerError(e: androidx.media3.common.PlaybackException) { error = "No se pudo reproducir (${e.errorCodeName})" }
    fun clearError() { error = null }

    val positionMs get() = controller?.currentPosition ?: 0L

    /** Pide al servicio reproducir un elemento; el servicio lo expande (canción -> álbum, álbum, artista). */
    fun play(mediaId: String, title: String, subtitle: String?, artwork: String?) {
        val c = controller ?: return
        val md = MediaMetadata.Builder().setTitle(title).setArtist(subtitle).setArtworkUri(artwork?.let(android.net.Uri::parse)).build()
        c.setMediaItem(MediaItem.Builder().setMediaId(mediaId).setMediaMetadata(md).build())
        c.prepare(); c.play()
    }
    /** Añade una canción o un álbum a la cola; si no hay nada reproduciéndose, empieza a sonar. */
    fun enqueue(mediaId: String, title: String, subtitle: String?, artwork: String?, next: Boolean = false) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) { play(mediaId, title, subtitle, artwork); return }
        val md = MediaMetadata.Builder().setTitle(title).setArtist(subtitle).setArtworkUri(artwork?.let(android.net.Uri::parse)).build()
        val item = MediaItem.Builder().setMediaId(mediaId).setMediaMetadata(md).build()
        if (next) c.addMediaItems(c.currentMediaItemIndex + 1, listOf(item)) else c.addMediaItems(listOf(item))
    }
    fun toggleRadio() {
        controller?.sendCustomCommand(androidx.media3.session.SessionCommand(Ids.CMD_RADIO, android.os.Bundle.EMPTY), android.os.Bundle.EMPTY)
    }
    fun startRadio(songMediaId: String, title: String, subtitle: String?, artwork: String?) = play(Ids.RADIO + songMediaId, title, subtitle, artwork)
    fun toggle() { controller?.let { if (it.isPlaying) it.pause() else it.play() } }
    fun next() { controller?.seekToNextMediaItem() }
    fun previous() { controller?.seekToPreviousMediaItem() }
    fun seekTo(ms: Long) { controller?.seekTo(ms) }
}
