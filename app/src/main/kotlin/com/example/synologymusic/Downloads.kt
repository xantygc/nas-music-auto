package com.example.synologymusic

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Música descargada en el móvil (almacenamiento privado de la app) para escuchar sin conexión.
 * Guarda el audio y la carátula de cada canción y un índice con sus datos; también sirve los listados del modo sin conexión.
 */
object Downloads {
    private lateinit var dir: File
    private val songs = LinkedHashMap<String, Song>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Cambia con cada descarga o borrado para que la interfaz se actualice. */
    var version by mutableIntStateOf(0); private set
    /** Texto de progreso o error de la descarga en curso; null si no hay ninguna. */
    var status by mutableStateOf<String?>(null); private set
    @Volatile private var running = false
    @Volatile private var cancelled = false
    private lateinit var appCtx: Context
    /** (descargadas, total) de la descarga en curso; null si no hay ninguna. */
    var progress by mutableStateOf<Pair<Int, Int>?>(null); private set
    var currentTitle by mutableStateOf(""); private set
    /** Resultado final (completada, cancelada o error); la pantalla lo muestra una vez y lo limpia. */
    var message by mutableStateOf<String?>(null)
    val active get() = running
    fun cancel() { cancelled = true }

    fun init(ctx: Context) {
        if (::dir.isInitialized) return
        appCtx = ctx.applicationContext
        dir = File(ctx.applicationContext.filesDir, "downloads").apply { mkdirs() }
        runCatching {
            val a = JSONArray(File(dir, "index.json").takeIf { it.exists() }?.readText() ?: "[]")
            for (i in 0 until a.length()) a.getJSONObject(i).let { o ->
                val s = Song(o.getString("i"), o.getString("t"), o.optString("a"), o.optString("b"), o.optString("aa"), o.optInt("n"), o.optInt("d"), o.optLong("l"), o.optString("g"))
                if (File(dir, s.id.safe() + ".audio").exists()) songs[s.id] = s
            }
        }
    }

    private fun String.safe() = replace(Regex("[^A-Za-z0-9_-]"), "_")
    @Synchronized private fun saveIndex() {
        val a = JSONArray(songs.values.map { s -> JSONObject().put("i", s.id).put("t", s.title).put("a", s.artist).put("b", s.album).put("aa", s.albumArtist).put("n", s.track).put("d", s.disc).put("l", s.durationMs).put("g", s.genre) })
        runCatching { File(dir, "index.json").writeText(a.toString()) }
    }

    @Synchronized fun all(): List<Song> = songs.values.toList()
    fun hasAny() = ::dir.isInitialized && songs.isNotEmpty()
    fun isDownloaded(id: String) = songs.containsKey(id)
    fun audioUri(id: String): String? = if (::dir.isInitialized && songs.containsKey(id)) Uri.fromFile(File(dir, id.safe() + ".audio")).toString() else null
    fun coverUri(id: String): String? = if (::dir.isInitialized) File(dir, id.safe() + ".jpg").takeIf { it.exists() }?.let { Uri.fromFile(it).toString() } else null
    fun sizeBytes(): Long = if (::dir.isInitialized) dir.listFiles()?.sumOf { it.length() } ?: 0L else 0L

    private fun albumArtistOf(s: Song) = s.albumArtist.ifEmpty { s.artist }

    // ---- Listados para el modo sin conexión (misma forma que los del NAS) ----
    fun genres() = all().map { it.genre }.filter { it.isNotBlank() }.distinct().sorted()
    fun artists(genre: String?) = all().filter { genre == null || it.genre == genre }.map { Artist(albumArtistOf(it)) }.distinct().sortedBy { it.name.lowercase() }
    fun albums(artist: String?, genre: String?) = all().filter { (artist == null || albumArtistOf(it) == artist) && (genre == null || it.genre == genre) }
        .map { Album(it.album, albumArtistOf(it)) }.distinct().sortedBy { it.name.lowercase() }
    fun albumSongs(album: String, albumArtist: String) = all().filter { it.album == album && albumArtistOf(it) == albumArtist }.sortedWith(compareBy({ it.disc }, { it.track }))
    fun songsPage(offset: Int, limit: Int, genre: String?): Pair<List<Song>, Int> {
        val l = all().filter { genre == null || it.genre == genre }.sortedBy { it.title.lowercase() }
        return l.drop(offset).take(limit) to l.size
    }
    fun search(q: String): SearchResult {
        val k = q.trim().lowercase()
        return SearchResult(artists(null).filter { k in it.name.lowercase() }, albums(null, null).filter { k in it.name.lowercase() || k in it.artist.lowercase() },
            all().filter { k in it.title.lowercase() || k in it.artist.lowercase() || k in it.album.lowercase() })
    }
    fun albumCover(name: String, artist: String) = albumSongs(name, artist).firstNotNullOfOrNull { coverUri(it.id) } ?: ""
    fun artistCover(name: String) = all().filter { albumArtistOf(it) == name }.firstNotNullOfOrNull { coverUri(it.id) } ?: ""

    // ---- Descargar / borrar ----
    fun download(client: SynologyClient, list: List<Song>) {
        if (running) { status = "Ya hay una descarga en curso"; return }
        val pending = list.filter { !isDownloaded(it.id) }
        if (pending.isEmpty()) return
        running = true; cancelled = false; progress = 0 to pending.size; message = null
        // Servicio en primer plano: mantiene viva la descarga y enseña el progreso en una notificación.
        runCatching { androidx.core.content.ContextCompat.startForegroundService(appCtx, android.content.Intent(appCtx, DownloadService::class.java)) }
        scope.launch {
            try {
                client.ensureSession()
                for ((i, s) in pending.withIndex()) {
                    if (cancelled) break
                    currentTitle = s.title; progress = i to pending.size
                    status = "Descargando ${i + 1} de ${pending.size}: ${s.title}"
                    val part = File(dir, s.id.safe() + ".part")
                    client.http.newCall(Request.Builder().url(client.rawStreamUrl(s.id)).build()).execute().use { r ->
                        if (!r.isSuccessful) throw java.io.IOException("El NAS respondió HTTP ${r.code}")
                        r.body.byteStream().use { input -> part.outputStream().use { input.copyTo(it) } }
                    }
                    part.renameTo(File(dir, s.id.safe() + ".audio"))
                    runCatching {
                        client.http.newCall(Request.Builder().url(client.rawCoverUrl(s.id)).build()).execute().use { r ->
                            if (r.isSuccessful) File(dir, s.id.safe() + ".jpg").outputStream().use { o -> r.body.byteStream().copyTo(o) }
                        }
                    }
                    synchronized(this@Downloads) { songs[s.id] = s }
                    saveIndex(); version++
                }
                status = if (cancelled) "Descarga cancelada" else "Descarga completada (${pending.size} canciones)"
                message = status
            } catch (e: Exception) {
                status = "No se pudo descargar: ${e.message ?: e.javaClass.simpleName}"; message = status
            } finally { running = false; progress = null; version++ }
        }
    }

    fun delete(ids: Collection<String>) {
        ids.forEach { id -> synchronized(this) { songs.remove(id) }; File(dir, id.safe() + ".audio").delete(); File(dir, id.safe() + ".jpg").delete() }
        saveIndex(); version++
    }
}
