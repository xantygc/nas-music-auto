package com.example.synologymusic

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import androidx.media3.session.SessionError
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.media3.common.Player
import androidx.media3.session.CommandButton
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult

/** Identificadores del árbol de contenido: root, artists, albums, artist:<n>, album:<artista>|<álbum>, song:<id>@<álbum>. */
object Ids {
    const val ENQUEUE = "enqueue:"; const val SHUFFLE = "shuffle:"; const val RADIO = "radio:"; const val CMD_RADIO = "com.nasmusicauto.app.TOGGLE_RADIO"; const val CMD_ONCE = "com.nasmusicauto.app.TOGGLE_REPEAT_ONCE"; const val CMD_LIST = "com.nasmusicauto.app.TOGGLE_REPEAT_LIST"
    const val CMD_FAV = "com.nasmusicauto.app.TOGGLE_FAVORITE"; const val HOME = "home"; const val PLAYLISTS = "playlists"; const val PLAYLIST = "playlist:"; const val RECENT = "recent"; const val TOP = "top"; const val FAVS = "favorites"
    const val ROOT = "root"; const val ARTISTS = "artists"; const val ALBUMS = "albums"; const val SONGS = "songs"; const val GENRES = "genres"
    fun genre(name: String) = "genre:" + Uri.encode(name)
    fun artist(name: String) = "artist:" + Uri.encode(name)
    fun album(a: Album) = "album:" + Uri.encode(a.artist) + "|" + Uri.encode(a.name)
    fun song(s: Song, ctx: String? = null) = "song:" + s.id + "@" + Uri.encode(ctx ?: album(Album(s.album, s.albumArtist)))
    fun parseAlbum(id: String): Album { val (a, n) = id.removePrefix("album:").split("|", limit = 2); return Album(Uri.decode(n), Uri.decode(a)) }
    fun songId(id: String) = id.removePrefix("song:").substringBefore('@')
    fun songAlbumId(id: String) = id.substringAfter('@', "").let { Uri.decode(it) }
}

class PlaybackService : MediaLibraryService() {
    private var session: MediaLibrarySession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val client get() = Services.client

    // ---- Modo radio: la siguiente canción se elige por estilo similar ----
    private var radio = false
    private var topping = false
    private val recent = ArrayDeque<String>()

    private var radioError: String? = null
    /** Repetir la canción actual una sola vez (se reproduce dos veces) y repetir la lista entera: independientes. */
    private var songOnce = false
    private var listRepeat = false

    private fun button(icon: Int, name: String, cmd: String) =
        CommandButton.Builder(icon).setDisplayName(name).setSessionCommand(SessionCommand(cmd, Bundle.EMPTY)).build()
    private fun radioButton() = button(CommandButton.ICON_SHUFFLE_ON, if (radio) "Radio: activada" else "Radio: desactivada", Ids.CMD_RADIO)
    private fun currentSong(): Song? = session?.player?.currentMediaItem?.let(::songFromItem)
    private fun favButton(): CommandButton {
        val fav = currentSong()?.let { LocalLibrary.isFavorite(it.id) } ?: false
        return button(if (fav) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED, if (fav) "Quitar de favoritas" else "Añadir a favoritas", Ids.CMD_FAV)
    }
    private fun buttons() = ImmutableList.of(favButton(), radioButton(),
        button(CommandButton.ICON_REPEAT_ONE, if (songOnce) "Repetir canción: sí" else "Repetir canción: no", Ids.CMD_ONCE),
        button(CommandButton.ICON_REPEAT_ALL, if (listRepeat) "Repetir lista: sí" else "Repetir lista: no", Ids.CMD_LIST))

    private fun applyRepeat() {
        session?.player?.repeatMode = if (songOnce) Player.REPEAT_MODE_ONE else if (listRepeat) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
    }

    /** Publica el estado (radio y repetición) para la app y para los botones de Android Auto. */
    private fun publishState() {
        session?.setSessionExtras(Bundle().apply {
            putBoolean("radio", radio); radioError?.let { putString("radio_error", it) }
            putBoolean("repeat_once", songOnce); putBoolean("repeat_list", listRepeat)
        })
        session?.setMediaButtonPreferences(buttons())
    }

    private var lastItem: MediaItem? = null

    private fun setRadio(on: Boolean, error: String? = null) {
        radio = on; radioError = error
        publishState()
        if (on && error == null) topUp()
    }

    /**
     * Si quedan menos de 2 canciones en la cola, añade 3 más del mismo estilo que la actual.
     * Con la cola vacía parte de la última canción que sonó y arranca la reproducción.
     */
    private fun topUp() {
        scope.launch(Dispatchers.Main) {
            if (topping || !radio) return@launch
            val p = session?.player ?: return@launch
            val seed = p.currentMediaItem ?: lastItem
            if (seed == null) { setRadio(true, "Reproduce primero una canción para que la radio sepa qué estilo seguir"); return@launch }
            if (p.currentMediaItem != null && p.mediaItemCount - p.currentMediaItemIndex - 1 >= 2) return@launch
            topping = true
            try {
                val next = withContext(Dispatchers.IO) { nextRadioSongs(seed, 3) }
                if (next.isEmpty()) { setRadio(true, "No encontré canciones parecidas en tu biblioteca"); return@launch }
                val wasEmpty = p.currentMediaItem == null
                if (radio) p.addMediaItems(next)
                if (wasEmpty) { p.prepare(); p.play() }
                radioError = null; publishState()
            } catch (e: Exception) {
                setRadio(true, "La radio no pudo cargar canciones: ${e.message ?: "error de conexión"}")
            } finally { topping = false }
        }
    }

    /**
     * Criterio de «similar»: mismo estilo (género) que la canción actual, tomando álbumes de ese estilo al azar;
     * se evitan las últimas 100 canciones y se prefieren artistas distintos a los recientes.
     * Si la canción no tiene género, se usan otras canciones del mismo artista.
     */
    private suspend fun nextRadioSongs(cur: MediaItem, n: Int): List<MediaItem> {
        val genre = cur.mediaMetadata.extras?.getString("genre").orEmpty()
        val artist = cur.mediaMetadata.artist?.toString().orEmpty()
        // Se busca por familia de estilo (más variedad); si el género no encaja en ninguna, por el género exacto.
        val family = if (genre.isNotEmpty()) GenreFamilies.primaryFamily(genre) else ""
        var albums = if (genre.isEmpty()) emptyList() else runCatching {
            if (family != GenreFamilies.OTHER) client.albumsFamily(family) else client.albums(genre = genre)
        }.getOrDefault(emptyList())
        if (albums.isEmpty() && artist.isNotEmpty()) albums = runCatching { client.albums(artist = artist) }.getOrDefault(emptyList())
        if (albums.isEmpty()) albums = client.albums()
        val songs = albums.shuffled().take(6).flatMap { client.songs(it.name, it.artist) }
        val curId = Ids.songId(cur.mediaId)
        val pool = songs.filter { it.id != curId && it.id !in recent }.shuffled()
        val lastArtists = recent.takeLast(3).toSet()
        val ordered = pool.filter { it.artist !in lastArtists && it.artist != artist } + pool.filter { it.artist in lastArtists || it.artist == artist }
        return ordered.take(n).map(::songItem)
    }

    // ---- Reanudar: cola, canción y minuto exactos ----
    /** Las canciones de la cola que ya están descargadas pasan a sonar desde el móvil, aunque se añadieran antes de descargarlas. */
    private fun localizeQueue() {
        val p = session?.player ?: return
        for (i in 0 until p.mediaItemCount) {
            if (i == p.currentMediaItemIndex) continue
            val item = p.getMediaItemAt(i)
            if (!item.mediaId.startsWith("song:")) continue
            val local = Downloads.audioUri(Ids.songId(item.mediaId)) ?: continue
            if (item.localConfiguration?.uri?.toString() != local) p.replaceMediaItem(i, item.buildUpon().setUri(local).build())
        }
    }

    private var saveJob: kotlinx.coroutines.Job? = null
    private var tickJob: kotlinx.coroutines.Job? = null

    /** Cambios de cola: guarda la cola completa una vez, 2 s después del último cambio (evita reescribirla por cada canción añadida). */
    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = scope.launch(Dispatchers.Main) { kotlinx.coroutines.delay(2_000); saveState() }
    }

    /** Solo posición: barato, para transiciones, pausas y el latido de reproducción. */
    private fun savePosition() {
        val p = session?.player ?: return
        if (p.mediaItemCount == 0) return
        LocalLibrary.savePosition(p.currentMediaItemIndex, p.currentPosition)
    }

    private fun saveState() {
        val p = session?.player ?: return
        if (p.mediaItemCount == 0) return
        val items = (0 until p.mediaItemCount).mapNotNull { songFromItem(p.getMediaItemAt(it)) }
        if (items.size != p.mediaItemCount) return
        LocalLibrary.saveSnapshot(items.take(300), p.currentMediaItemIndex.coerceAtMost(299), p.currentPosition)
    }

    /** Deja la última cola cargada (en pausa y sin red) para que el móvil y el coche muestren lo último que sonaba. */
    private fun restoreSnapshot(player: Player) {
        val snap = LocalLibrary.loadSnapshot() ?: return
        val keep = snap.songs.playable()
        if (keep.isEmpty()) return
        val curId = snap.songs.getOrNull(snap.index)?.id
        val idx = keep.indexOfFirst { it.id == curId }
        player.setMediaItems(keep.mapNotNull { runCatching { songItem(it) }.getOrNull() }, idx.coerceAtLeast(0), if (idx >= 0) snap.positionMs else 0L)
    }

    private fun refreshUris(i: MediaItem) = if (i.mediaId.startsWith("song:")) i.buildUpon().setUri(client.streamUrl(Ids.songId(i.mediaId))).build() else i
    private var recovering = false
    private var lastRecovery = 0L

    /** Si falla la reproducción (p. ej. sesión del NAS caducada), renueva la sesión y reintenta una vez cada 20 s. */
    private fun recoverPlayback() {
        val now = System.currentTimeMillis()
        if (recovering || now - lastRecovery < 20_000) return
        recovering = true; lastRecovery = now
        scope.launch(Dispatchers.Main) {
            try {
                val p = session?.player ?: return@launch
                val items = (0 until p.mediaItemCount).map { p.getMediaItemAt(it) }
                val idx = p.currentMediaItemIndex; val pos = p.currentPosition; val play = p.playWhenReady
                withContext(Dispatchers.IO) { client.relogin() }
                p.setMediaItems(items.map(::refreshUris), idx, pos); p.prepare(); p.playWhenReady = play
            } catch (_: Exception) { } finally { recovering = false }
        }
    }

    override fun onCreate() {
        super.onCreate()
        Services.init(this)
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(this).setDataSourceFactory(androidx.media3.datasource.DefaultDataSource.Factory(this, OkHttpDataSource.Factory(client.http))))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            // Buffer más largo (60-120 s): menos despertares de la radio WiFi/móvil; en audio ocupa pocos MB.
            .setLoadControl(androidx.media3.exoplayer.DefaultLoadControl.Builder().setBufferDurationsMs(60_000, 120_000, 2_500, 5_000).build())
            .build()
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaLibrarySession.Builder(this, player, Callback()).setSessionActivity(open)
            .setMediaButtonPreferences(buttons()).build()
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                mediaItem?.let { lastItem = it; recent.addLast(Ids.songId(it.mediaId)); while (recent.size > 100) recent.removeFirst(); songFromItem(it)?.let(LocalLibrary::recordPlay) }
                publishState(); savePosition(); localizeQueue()
                if (songOnce) { songOnce = false; applyRepeat(); publishState() }
                if (radio) topUp()
            }
            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) { if (radio) topUp(); scheduleSave() }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                savePosition()
                // El latido de 15 s solo existe mientras suena: en pausa no se despierta la CPU.
                tickJob?.cancel()
                if (isPlaying) tickJob = scope.launch(Dispatchers.Main) { while (true) { kotlinx.coroutines.delay(15_000); savePosition() } }
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) { recoverPlayback() }
        })
        // Restaurar la cola nunca debe poder tumbar el servicio: si falla, se descarta lo guardado.
        try { restoreSnapshot(player) } catch (e: Throwable) { runCatching { LocalLibrary.saveSnapshot(emptyList(), 0, 0) } }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    /** Al deslizar la app fuera de recientes se detiene la reproducción y se cierra el servicio. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        saveState()
        pauseAllPlayersAndStopSelf()
    }

    override fun onDestroy() {
        saveState()
        scope.cancel()
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }

    // ---- Construcción de MediaItems ----
    private fun folder(id: String, title: String, subtitle: String? = null, art: String? = null, type: Int = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED) = MediaItem.Builder().setMediaId(id)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setSubtitle(subtitle).art(art).also { b ->
            // Carpetas sin carátula (letras, Inicio, Reciente…): icono propio en vez del genérico de Android Auto.
            if (art == null) glyphFor(id, title)?.let { b.setArtworkData(glyphPng(it), MediaMetadata.PICTURE_TYPE_FRONT_COVER) }
        }.setIsBrowsable(true).setIsPlayable(false).setMediaType(type).build()).build()

    /** Letras en grande para las carpetas por letra y símbolos dibujados (sin emojis) para el resto. */
    private fun glyphFor(id: String, title: String): String? = when {
        id.startsWith("letter:") -> title
        id == Ids.HOME -> "#home"; id == Ids.ARTISTS -> "#mic"; id == Ids.ALBUMS -> "#disc"; id == Ids.GENRES -> "#bars"
        id == Ids.RECENT -> "#clock"; id == Ids.TOP -> "#star"; id == Ids.FAVS -> "#heart"; id == Ids.PLAYLISTS -> "#list"; id == Ids.SONGS -> "#note"
        id.startsWith("genre:") -> title.take(1).uppercase()
        id.startsWith(Ids.PLAYLIST) -> "#list"
        else -> null
    }

    /** Icono cuadrado generado y guardado en memoria: letra grande o símbolo dibujado, en blanco sobre un fondo de color. */
    private fun glyphPng(g: String): ByteArray = glyphCache.getOrPut(g) {
        val size = 256
        val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        val hue = ((g.hashCode() and 0x7fffffff) % 12) * 30f
        c.drawColor(android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.45f)))
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }
        if (g.startsWith("#")) drawSymbol(c, g.drop(1), size.toFloat(), paint)
        else {
            paint.textAlign = android.graphics.Paint.Align.CENTER; paint.typeface = android.graphics.Typeface.DEFAULT_BOLD; paint.textSize = size * 0.62f
            c.drawText(g, size / 2f, size / 2f - (paint.descent() + paint.ascent()) / 2f, paint)
        }
        java.io.ByteArrayOutputStream().also { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, it) }.toByteArray()
    }

    private fun drawSymbol(c: android.graphics.Canvas, kind: String, s: Float, p: android.graphics.Paint) {
        val m = s * 0.22f; val w = s - 2 * m; val cx = s / 2; val cy = s / 2
        val stroke = android.graphics.Paint(p).apply { style = android.graphics.Paint.Style.STROKE; strokeWidth = s * 0.06f; strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND }
        val path = android.graphics.Path()
        when (kind) {
            "home" -> { path.moveTo(cx, m); path.lineTo(s - m, cy); path.lineTo(s - m - w * 0.12f, cy); path.lineTo(s - m - w * 0.12f, s - m); path.lineTo(m + w * 0.12f, s - m); path.lineTo(m + w * 0.12f, cy); path.lineTo(m, cy); path.close(); c.drawPath(path, p) }
            "mic" -> { c.drawRoundRect(cx - w * 0.17f, m, cx + w * 0.17f, cy + w * 0.1f, w * 0.17f, w * 0.17f, p)
                c.drawArc(cx - w * 0.32f, cy - w * 0.25f, cx + w * 0.32f, cy + w * 0.3f, 0f, 180f, false, stroke)
                c.drawLine(cx, cy + w * 0.3f, cx, s - m, stroke); c.drawLine(cx - w * 0.2f, s - m, cx + w * 0.2f, s - m, stroke) }
            "disc" -> { c.drawCircle(cx, cy, w / 2, p); val hole = android.graphics.Paint(p).apply { color = android.graphics.Color.argb(160, 0, 0, 0) }; c.drawCircle(cx, cy, w * 0.14f, hole); c.drawCircle(cx, cy, w * 0.36f, stroke.apply { alpha = 90 }) }
            "bars" -> { val bw = w * 0.2f; listOf(0.55f, 1f, 0.75f).forEachIndexed { i, h -> val x = m + i * (bw + w * 0.2f); c.drawRoundRect(x, s - m - w * h, x + bw, s - m, bw / 3, bw / 3, p) } }
            "clock" -> { c.drawCircle(cx, cy, w / 2, stroke); c.drawLine(cx, cy, cx, cy - w * 0.3f, stroke); c.drawLine(cx, cy, cx + w * 0.22f, cy + w * 0.1f, stroke) }
            "star" -> { for (i in 0 until 10) { val r = if (i % 2 == 0) w / 2 else w * 0.2f; val a = Math.toRadians(-90.0 + i * 36.0); val x = (cx + r * Math.cos(a)).toFloat(); val y = (cy + r * Math.sin(a)).toFloat(); if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }; path.close(); c.drawPath(path, p) }
            "heart" -> { path.moveTo(cx, s - m); path.cubicTo(m - w * 0.2f, cy + w * 0.1f, m + w * 0.05f, m - w * 0.1f, cx, m + w * 0.25f); path.cubicTo(s - m - w * 0.05f, m - w * 0.1f, s - m + w * 0.2f, cy + w * 0.1f, cx, s - m); path.close(); c.drawPath(path, p) }
            "list" -> { for (i in 0 until 3) { val y = m + w * (0.15f + i * 0.35f); c.drawCircle(m + w * 0.06f, y, w * 0.06f, p); c.drawLine(m + w * 0.22f, y, s - m, y, stroke) } }
            "plus" -> { c.drawLine(cx, m + w * 0.1f, cx, s - m - w * 0.1f, stroke.apply { strokeWidth = s * 0.09f }); c.drawLine(m + w * 0.1f, cy, s - m - w * 0.1f, cy, stroke) }
            "shuffle" -> { // dos flechas cruzadas
                path.moveTo(m, s - m - w * 0.15f); path.cubicTo(cx, s - m - w * 0.15f, cx, m + w * 0.15f, s - m - w * 0.15f, m + w * 0.15f); c.drawPath(path, stroke)
                val p2 = android.graphics.Path(); p2.moveTo(m, m + w * 0.15f); p2.cubicTo(cx, m + w * 0.15f, cx, s - m - w * 0.15f, s - m - w * 0.15f, s - m - w * 0.15f); c.drawPath(p2, stroke)
                for (y in listOf(m + w * 0.15f, s - m - w * 0.15f)) { val h = android.graphics.Path(); h.moveTo(s - m, y); h.lineTo(s - m - w * 0.2f, y - w * 0.14f); h.lineTo(s - m - w * 0.2f, y + w * 0.14f); h.close(); c.drawPath(h, p) } }
            "radio" -> { c.drawRoundRect(m, cy - w * 0.2f, s - m, s - m, w * 0.1f, w * 0.1f, stroke); c.drawLine(m + w * 0.2f, cy - w * 0.2f, s - m - w * 0.1f, m, stroke)
                c.drawCircle(m + w * 0.3f, cy + w * 0.22f, w * 0.14f, p); c.drawLine(cx + w * 0.05f, cy + w * 0.1f, s - m - w * 0.15f, cy + w * 0.1f, stroke); c.drawLine(cx + w * 0.05f, cy + w * 0.3f, s - m - w * 0.15f, cy + w * 0.3f, stroke) }
            else -> { // nota musical
                c.drawOval(m + w * 0.02f, s - m - w * 0.3f, m + w * 0.42f, s - m, p)
                c.drawRect(m + w * 0.36f, m, m + w * 0.46f, s - m - w * 0.15f, p)
                path.moveTo(m + w * 0.46f, m); path.cubicTo(s - m, m + w * 0.1f, s - m, m + w * 0.4f, s - m - w * 0.05f, m + w * 0.5f); path.lineTo(s - m - w * 0.05f, m + w * 0.32f); path.cubicTo(s - m - w * 0.1f, m + w * 0.25f, m + w * 0.6f, m + w * 0.25f, m + w * 0.46f, m + w * 0.25f); path.close(); c.drawPath(path, p) }
        }
    }
    private val glyphCache = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()

    private fun songItem(s: Song, ctx: String? = null) = MediaItem.Builder().setMediaId(Ids.song(s, ctx))
        .setUri(client.streamUrl(s.id))
        .setMediaMetadata(MediaMetadata.Builder().setTitle(s.title).setArtist(s.artist).setAlbumTitle(s.album).setAlbumArtist(s.albumArtist)
            .setTrackNumber(s.track.takeIf { it > 0 }).art(client.songCoverUrl(s.id))
            .setExtras(Bundle().apply { putString("genre", s.genre) })
            .setIsBrowsable(false).setIsPlayable(true).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC).build()).build()

    private fun enqueueItem(albumId: String) = MediaItem.Builder().setMediaId(Ids.ENQUEUE + albumId)
        .setMediaMetadata(MediaMetadata.Builder().setTitle("Añadir álbum a la cola").setArtworkData(glyphPng("#plus"), MediaMetadata.PICTURE_TYPE_FRONT_COVER).setIsBrowsable(false).setIsPlayable(true).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC).build()).build()

    private fun shuffleItem(targetId: String) = MediaItem.Builder().setMediaId(Ids.SHUFFLE + targetId)
        .setMediaMetadata(MediaMetadata.Builder().setTitle("Reproducir en aleatorio").setArtworkData(glyphPng("#shuffle"), MediaMetadata.PICTURE_TYPE_FRONT_COVER).setIsBrowsable(false).setIsPlayable(true).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC).build()).build()

    /** Canciones de un álbum, artista o estilo (máx. 500 para estilos grandes). */
    private suspend fun songsFor(id: String): List<MediaItem> = when {
        id.startsWith("album:") -> children(id).filter { it.mediaId.startsWith("song:") }
        id.startsWith("artist:") || id.startsWith("genre:") ->
            children(id).filter { it.mediaId.startsWith("album:") }.flatMap { a -> songsFor(a.mediaId) }.take(500)
        id.startsWith(Ids.PLAYLIST) -> client.playlistSongs(Uri.decode(id.removePrefix(Ids.PLAYLIST))).map { songItem(it, id) }
        else -> emptyList()
    }

    /** Aviso informativo dentro de una lista: ni se reproduce ni se abre. */
    private fun infoItem(text: String) = MediaItem.Builder().setMediaId("info:" + text.hashCode())
        .setMediaMetadata(MediaMetadata.Builder().setTitle(text).setIsBrowsable(false).setIsPlayable(false).setMediaType(MediaMetadata.MEDIA_TYPE_MIXED).build()).build()

    /** Botón de radio: arranca desde la última canción escuchada. */
    private fun radioItem(): MediaItem? {
        val last = LocalLibrary.recents().firstOrNull() ?: return null
        return MediaItem.Builder().setMediaId(Ids.RADIO + Ids.song(last, "list:" + Ids.RECENT))
            .setMediaMetadata(MediaMetadata.Builder().setTitle("Radio").setSubtitle("Desde: " + last.title).setArtworkData(glyphPng("#radio"), MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                .setIsBrowsable(false).setIsPlayable(true).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC).build()).build()
    }

    // Android Auto limita los elementos por lista: con muchos, se agrupan en carpetas por letra.
    private val LETTER_LIMIT = 100
    private fun letterOf(name: String): String {
        val c = java.text.Normalizer.normalize(name.trim().removePrefix("The ").removePrefix("the "), java.text.Normalizer.Form.NFD).firstOrNull { it.isLetterOrDigit() } ?: return "#"
        return if (c.isLetter()) c.uppercaseChar().toString() else "#"
    }
    private fun letterFolders(kind: String, names: List<String>): List<MediaItem> {
        val counts = names.groupingBy(::letterOf).eachCount().toSortedMap(compareBy<String> { it == "#" }.thenBy { it })
        return counts.map { (l, n) -> folder("letter:$kind:$l", l, "$n ${if (kind == "artists") "artistas" else "álbumes"}") }
    }

    private fun albumItem(a: Album) = folder(Ids.album(a), a.name, a.artist, client.albumCoverUrl(a.name, a.artist), MediaMetadata.MEDIA_TYPE_ALBUM)
    private fun artistItem(a: Artist) = folder(Ids.artist(a.name), a.name, null, client.artistCoverUrl(a.name), MediaMetadata.MEDIA_TYPE_ARTIST)

    /** Carátula: URL normal o, para los assets del modo demo, los bytes de la imagen (Android Auto no puede leer assets). */
    private fun MediaMetadata.Builder.art(url: String?): MediaMetadata.Builder {
        if (url == null) return this
        if (url.startsWith("file:///android_asset/")) {
            runCatching { assets.open(url.removePrefix("file:///android_asset/")).use { it.readBytes() } }
                .onSuccess { setArtworkData(it, MediaMetadata.PICTURE_TYPE_FRONT_COVER) }
            return this
        }
        return setArtworkUri(Uri.parse(url))
    }

    private fun <T> List<T>.pageOf(page: Int, size: Int) = drop(page * size).take(size)

    private suspend fun children(parentId: String): List<MediaItem> = when {
        parentId == Ids.ROOT -> listOf(folder(Ids.HOME, "Inicio"), folder(Ids.ARTISTS, "Artistas"), folder(Ids.ALBUMS, "Álbumes"), folder(Ids.GENRES, "Géneros"))
        parentId == Ids.HOME -> listOfNotNull(radioItem(), folder(Ids.PLAYLISTS, "Listas de Audio Station"), folder(Ids.RECENT, "Reciente"), folder(Ids.TOP, "Más escuchado"), folder(Ids.FAVS, "Favoritas"), folder(Ids.SONGS, "Todas las canciones"))
        parentId == Ids.PLAYLISTS -> client.playlists().map { folder(Ids.PLAYLIST + Uri.encode(it.id), it.name, null, null, MediaMetadata.MEDIA_TYPE_PLAYLIST) }
        parentId.startsWith(Ids.PLAYLIST) -> listOf(shuffleItem(parentId)) + client.playlistSongs(Uri.decode(parentId.removePrefix(Ids.PLAYLIST))).map { songItem(it, parentId) }
        parentId == Ids.RECENT || parentId == Ids.TOP || parentId == Ids.FAVS -> listItems("list:$parentId")
        parentId == Ids.ARTISTS -> client.artists().let { l -> if (l.size <= LETTER_LIMIT) l.map(::artistItem) else letterFolders("artists", l.map { it.name }) }
        parentId == Ids.ALBUMS -> client.albums().let { l -> if (l.size <= LETTER_LIMIT) l.map(::albumItem) else letterFolders("albums", l.map { it.name }) }
        parentId.startsWith("letter:artists:") -> client.artists().filter { letterOf(it.name) == parentId.removePrefix("letter:artists:") }.map(::artistItem)
        parentId.startsWith("letter:albums:") -> client.albums().filter { letterOf(it.name) == parentId.removePrefix("letter:albums:") }.map(::albumItem)
        parentId == Ids.GENRES -> client.families().map { folder(Ids.genre(it.name), it.name) }
        parentId.startsWith("genre:") -> listOf(shuffleItem(parentId)) + client.albumsFamily(Uri.decode(parentId.removePrefix("genre:"))).map(::albumItem)
        parentId.startsWith("artist:") -> client.albums(Uri.decode(parentId.removePrefix("artist:"))).map(::albumItem)
        parentId.startsWith("album:") -> listOf(enqueueItem(parentId)) + Ids.parseAlbum(parentId).let { client.songs(it.name, it.artist) }.map(::songItem)
        else -> emptyList()
    }

    /** Canciones de las listas locales (recientes, más escuchadas, favoritas), con el contexto de lista para reproducir desde la elegida. */
    /** En modo sin conexión solo cuentan las canciones descargadas. */
    private fun List<Song>.playable() = if (Services.settings.offline) filter { Downloads.isDownloaded(it.id) } else this

    private fun listItems(ctx: String): List<MediaItem> = when (ctx) {
        "list:" + Ids.RECENT -> LocalLibrary.recents()
        "list:" + Ids.TOP -> LocalLibrary.top()
        "list:" + Ids.FAVS -> LocalLibrary.favorites()
        else -> emptyList()
    }.playable().map { songItem(it, ctx) }

    /** Busca una canción por su identificador de elemento: en su álbum o en las listas locales. */
    private suspend fun findSong(songMediaId: String): Song? {
        val ctx = Ids.songAlbumId(songMediaId)
        if (ctx.startsWith("album:")) { val a = Ids.parseAlbum(ctx); return client.songs(a.name, a.artist).firstOrNull { it.id == Ids.songId(songMediaId) } }
        return LocalLibrary.find(Ids.songId(songMediaId))
    }

    /**
     * Voz: "pon rock de Metallica" (estilo + artista), "pon el álbum X", "pon X". Heurística propia, NO verificada con el asistente real.
     */
    private suspend fun voiceItems(raw: String): List<MediaItem> {
        val q = raw.trim().lowercase().replace(Regex("^(pon|ponme|reproduce|reproduceme|escucha|play)\\s+"), "").trim()
        Regex("^(?:el |un )?(?:álbum|album|disco)\\s+(?:de\\s+)?(.+)$").find(q)?.let { m ->
            val r = client.search(m.groupValues[1])
            r.albums.firstOrNull()?.let { a -> return client.songs(a.name, a.artist).map(::songItem) }
        }
        Regex("^(?:música |musica |canciones )?(?:de )?(.+?) de (.+)$").find(q)?.let { m ->
            val fam = GenreFamilies.families().firstOrNull { it.equals(m.groupValues[1], true) || it.lowercase().split(" / ").any { p -> p == m.groupValues[1] } }
            if (fam != null) {
                val ar = client.search(m.groupValues[2]).artists.firstOrNull()
                if (ar != null) {
                    val songs = children(Ids.artist(ar.name)).filter { it.mediaId.startsWith("album:") }.flatMap { a -> songsFor(a.mediaId) }
                    val byGenre = songs.filter { fam in GenreFamilies.familiesOf(it.mediaMetadata.extras?.getString("genre").orEmpty()) }
                    return byGenre.ifEmpty { songs }.take(500)
                }
            }
        }
        Regex("^(?:música |musica |algo )?(?:de )(.+)$").find(q)?.let { m ->
            client.search(m.groupValues[1]).artists.firstOrNull()?.let { ar -> return songsFor(Ids.artist(ar.name)) }
        }
        GenreFamilies.families().firstOrNull { f -> f.lowercase().split(" / ").any { it == q.removePrefix("música ").removePrefix("musica ") } }?.let { f ->
            return songsFor(Ids.genre(f)).shuffled()
        }
        val r = client.search(q)
        return r.songs.map(::songItem).ifEmpty { r.albums.firstOrNull()?.let { a -> client.songs(a.name, a.artist).map(::songItem) } ?: emptyList() }
    }

    private suspend fun searchItems(q: String): List<MediaItem> = client.search(q).let { r ->
        r.songs.map(::songItem) + r.albums.map(::albumItem) + r.artists.map(::artistItem)
    }

    private inner class Callback : MediaLibrarySession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            val cmds = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
                .add(SessionCommand(Ids.CMD_RADIO, Bundle.EMPTY)).add(SessionCommand(Ids.CMD_ONCE, Bundle.EMPTY)).add(SessionCommand(Ids.CMD_LIST, Bundle.EMPTY)).add(SessionCommand(Ids.CMD_FAV, Bundle.EMPTY)).build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session).setAvailableSessionCommands(cmds)
                .setMediaButtonPreferences(buttons()).build()
        }

        override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                Ids.CMD_RADIO -> setRadio(!radio)
                Ids.CMD_ONCE -> { songOnce = !songOnce; applyRepeat(); publishState() }
                Ids.CMD_LIST -> { listRepeat = !listRepeat; applyRepeat(); publishState() }
                Ids.CMD_FAV -> { currentSong()?.let { LocalLibrary.toggleFavorite(it) }; publishState() }
            }
            return com.google.common.util.concurrent.Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        /** Al conectar el coche (o pulsar play desde fuera) se reanuda donde se dejó: misma canción y mismo minuto. */
        override fun onPlaybackResumption(mediaSession: MediaSession, controller: MediaSession.ControllerInfo, isForPlayback: Boolean): ListenableFuture<MediaItemsWithStartPosition> = scope.future {
            val snap = LocalLibrary.loadSnapshot() ?: throw UnsupportedOperationException("Nada que reanudar")
            runCatching { client.relogin() }
            val keep = snap.songs.playable()
            val curId = snap.songs.getOrNull(snap.index)?.id
            val idx = keep.indexOfFirst { it.id == curId }
            val items = keep.mapNotNull { runCatching { songItem(it) }.getOrNull() }
            if (items.isEmpty()) throw UnsupportedOperationException("Nada que reanudar")
            MediaItemsWithStartPosition(items, idx.coerceAtLeast(0), if (idx >= 0) snap.positionMs else 0L)
        }

        override fun onGetLibraryRoot(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, params: LibraryParams?) =
            com.google.common.util.concurrent.Futures.immediateFuture(LibraryResult.ofItem(folder(Ids.ROOT, "NAS"),
                LibraryParams.Builder().setExtras(Bundle().apply {
                    putBoolean("android.media.browse.CONTENT_STYLE_SUPPORTED", true)
                    putInt("android.media.browse.CONTENT_STYLE_BROWSABLE_HINT", 2) // cuadrícula
                    putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", 1)  // lista
                }).build()))

        override fun onGetChildren(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, parentId: String, page: Int, pageSize: Int, params: LibraryParams?): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            // Sin sesión: con descargas se sirven esas; sin ellas, un aviso como elemento de la lista (el error de «sesión caducada» hace que
            // Android Auto muestre «no disponible mientras conduces», porque exige actuar en el móvil).
            if (!Services.settings.isConfigured && !Downloads.hasAny())
                return@future LibraryResult.ofItemList(ImmutableList.of(infoItem("Abre la app en el móvil e inicia sesión")), params)
            try {
                if (parentId == Ids.SONGS) return@future LibraryResult.ofItemList(ImmutableList.copyOf(client.songsPage(page * pageSize, pageSize).first.map(::songItem)), params)
                LibraryResult.ofItemList(ImmutableList.copyOf(children(parentId).pageOf(page, pageSize)), params)
            }
            catch (e: Exception) { LibraryResult.ofItemList(ImmutableList.of(infoItem(e.message ?: "Error de conexión con el NAS")), params) }
        }

        override fun onGetItem(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, mediaId: String): ListenableFuture<LibraryResult<MediaItem>> = scope.future {
            when {
                mediaId == Ids.ROOT -> LibraryResult.ofItem(folder(Ids.ROOT, "NAS"), null)
                mediaId.startsWith("album:") -> LibraryResult.ofItem(albumItem(Ids.parseAlbum(mediaId)), null)
                else -> LibraryResult.ofError(SessionError.ERROR_NOT_SUPPORTED)
            }
        }

        override fun onSearch(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String, params: LibraryParams?): ListenableFuture<LibraryResult<Void>> = scope.future {
            try { val n = searchItems(query).size; session.notifySearchResultChanged(browser, query, n, params); LibraryResult.ofVoid() }
            catch (e: Exception) { LibraryResult.ofError(SessionError.ERROR_UNKNOWN) }
        }

        override fun onGetSearchResult(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String, page: Int, pageSize: Int, params: LibraryParams?): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            try { LibraryResult.ofItemList(ImmutableList.copyOf(searchItems(query).pageOf(page, pageSize)), params) }
            catch (e: Exception) { LibraryResult.ofError(SessionError.ERROR_UNKNOWN) }
        }

        /** Resuelve lo que pide el controlador: canción suelta -> álbum completo, álbum/artista -> sus canciones, voz -> resultados de búsqueda. */
        override fun onSetMediaItems(mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<MediaItemsWithStartPosition> = scope.future {
            sanitize(resolveSet(mediaSession, mediaItems, startIndex, startPositionMs))
        }

        /** Nunca se entrega al reproductor un elemento sin URI (carpetas, álbumes sin resolver…): ExoPlayer se cerraría con un NullPointerException. */
        private fun sanitize(r: MediaItemsWithStartPosition): MediaItemsWithStartPosition {
            val ok = r.mediaItems.map(::refreshed).filter { it.localConfiguration != null }
            return MediaItemsWithStartPosition(ok, if (ok.isEmpty()) 0 else r.startIndex.coerceIn(0, ok.lastIndex), r.startPositionMs)
        }

        private suspend fun resolveSet(mediaSession: MediaSession, mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long): MediaItemsWithStartPosition {
            val first = mediaItems.getOrNull(startIndex.coerceAtLeast(0))
            val query = first?.requestMetadata?.searchQuery
            val id = first?.mediaId.orEmpty()
            val start = if (startPositionMs == C.TIME_UNSET) 0L else startPositionMs
            if (!id.startsWith(Ids.RADIO) && !id.startsWith(Ids.ENQUEUE) && radio) setRadio(false)
            return try {
                when {
                    id.startsWith(Ids.ENQUEUE) -> {
                        val add = songsFor(id.removePrefix(Ids.ENQUEUE))
                        val p = mediaSession.player
                        val existing = (0 until p.mediaItemCount).map { p.getMediaItemAt(it) }
                        if (existing.isEmpty()) MediaItemsWithStartPosition(add, 0, 0)
                        else MediaItemsWithStartPosition(existing + add, p.currentMediaItemIndex, p.currentPosition)
                    }
                    mediaItems.size == 1 && id.startsWith("song:") && Ids.songAlbumId(id).startsWith("album:") -> {
                        val a = Ids.parseAlbum(Ids.songAlbumId(id))
                        val items = client.songs(a.name, a.artist).map(::songItem)
                        val idx = items.indexOfFirst { Ids.songId(it.mediaId) == Ids.songId(id) }.coerceAtLeast(0)
                        MediaItemsWithStartPosition(items, idx, start)
                    }
                    id.startsWith(Ids.RADIO) -> {
                        val songId = id.removePrefix(Ids.RADIO)
                        val seed = findSong(songId)?.let { songItem(it) }
                        setRadio(true)
                        MediaItemsWithStartPosition(listOfNotNull(seed), 0, 0)
                    }
                    mediaItems.size == 1 && id.startsWith("song:") && Ids.songAlbumId(id).startsWith(Ids.PLAYLIST) -> {
                        val items = songsFor(Ids.songAlbumId(id))
                        MediaItemsWithStartPosition(items, items.indexOfFirst { Ids.songId(it.mediaId) == Ids.songId(id) }.coerceAtLeast(0), start)
                    }
                    mediaItems.size == 1 && id.startsWith(Ids.PLAYLIST) -> MediaItemsWithStartPosition(songsFor(id), 0, 0)
                    mediaItems.size == 1 && id.startsWith("song:") && Ids.songAlbumId(id).startsWith("list:") -> {
                        val items = listItems(Ids.songAlbumId(id))
                        MediaItemsWithStartPosition(items, items.indexOfFirst { Ids.songId(it.mediaId) == Ids.songId(id) }.coerceAtLeast(0), start)
                    }
                    id.startsWith(Ids.SHUFFLE) -> MediaItemsWithStartPosition(songsFor(id.removePrefix(Ids.SHUFFLE)).shuffled(), 0, 0)
                    mediaItems.size == 1 && id.startsWith("genre:") -> MediaItemsWithStartPosition(songsFor(id), 0, 0)
                    mediaItems.size == 1 && id.startsWith("album:") -> MediaItemsWithStartPosition(children(id).filter { it.mediaId.startsWith("song:") }, 0, 0)
                    mediaItems.size == 1 && id.startsWith("artist:") ->
                        MediaItemsWithStartPosition(children(id).filter { it.mediaId.startsWith("album:") }.flatMap { a -> children(a.mediaId).filter { it.mediaId.startsWith("song:") } }, 0, 0)
                    !query.isNullOrBlank() && id.isEmpty() -> {
                        MediaItemsWithStartPosition(voiceItems(query), 0, 0)
                    }
                    else -> MediaItemsWithStartPosition(mediaItems.map(::refreshed), startIndex, startPositionMs)
                }
            } catch (e: Exception) { MediaItemsWithStartPosition(mediaItems.map(::refreshed), startIndex, startPositionMs) }
        }

        /** Añadir a la cola desde la app: canción, álbum o artista. */
        override fun onAddMediaItems(mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>): ListenableFuture<MutableList<MediaItem>> = scope.future {
            mediaItems.flatMap { i ->
                try {
                    when {
                        i.mediaId.startsWith("genre:") -> songsFor(i.mediaId)
                        i.mediaId.startsWith("album:") -> children(i.mediaId).filter { it.mediaId.startsWith("song:") }
                        i.mediaId.startsWith("artist:") -> children(i.mediaId).flatMap { a -> children(a.mediaId).filter { it.mediaId.startsWith("song:") } }
                        else -> listOf(refreshed(i))
                    }
                } catch (e: Exception) { listOf(refreshed(i)) }
            }.map(::refreshed).filter { it.localConfiguration != null }.toMutableList()
        }

        private fun refreshed(i: MediaItem) = if (i.mediaId.startsWith("song:")) i.buildUpon().setUri(client.streamUrl(Ids.songId(i.mediaId))).build() else i
    }
}
