package com.example.synologymusic

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import org.json.JSONArray
import org.json.JSONObject

/**
 * Datos locales del móvil (no se guardan en el NAS): recientes, más escuchadas, favoritas y el estado de reproducción
 * para reanudar al conectar el coche. Persisten en SharedPreferences.
 */
object LocalLibrary {
    private lateinit var p: android.content.SharedPreferences
    private val recent = ArrayList<Song>()                       // la más reciente primero, máx. 50
    private val counts = LinkedHashMap<String, Pair<Song, Int>>() // id -> (canción, veces)
    private val favorites = LinkedHashMap<String, Song>()        // por orden de marcado
    /** Cambia con cada modificación de favoritas para que la interfaz se actualice. */
    var version by mutableIntStateOf(0); private set

    fun init(ctx: Context) {
        if (::p.isInitialized) return
        p = ctx.applicationContext.getSharedPreferences("local_library", Context.MODE_PRIVATE)
        runCatching { readSongs("recent").let { recent.addAll(it) } }
        runCatching { arr("counts").let { a -> for (i in 0 until a.length()) a.getJSONObject(i).let { o -> counts[o.getString("id")] = songOf(o) to o.getInt("n") } } }
        runCatching { readSongs("favorites").forEach { favorites[it.id] = it } }
    }

    private fun arr(key: String) = JSONArray(p.getString(key, "[]"))
    private fun readSongs(key: String) = arr(key).let { a -> (0 until a.length()).map { songOf(a.getJSONObject(it)) } }
    private fun jsonOf(s: Song) = JSONObject().put("id", s.id).put("title", s.title).put("artist", s.artist).put("album", s.album)
        .put("albumArtist", s.albumArtist).put("track", s.track).put("disc", s.disc).put("duration", s.durationMs).put("genre", s.genre)
    private fun songOf(o: JSONObject) = Song(o.getString("id"), o.optString("title"), o.optString("artist"), o.optString("album"),
        o.optString("albumArtist"), o.optInt("track"), o.optInt("disc"), o.optLong("duration"), o.optString("genre"))
    private fun save(key: String, songs: List<Song>) = p.edit().putString(key, JSONArray(songs.map(::jsonOf)).toString()).apply()

    @Synchronized fun recordPlay(s: Song) {
        recent.removeAll { it.id == s.id }; recent.add(0, s); while (recent.size > 50) recent.removeAt(recent.lastIndex)
        counts[s.id] = s to ((counts[s.id]?.second ?: 0) + 1)
        if (counts.size > 500) counts.entries.sortedBy { it.value.second }.take(100).forEach { counts.remove(it.key) }
        save("recent", recent)
        p.edit().putString("counts", JSONArray(counts.values.map { jsonOf(it.first).put("n", it.second) }).toString()).apply()
    }

    @Synchronized fun recents(): List<Song> = recent.toList()
    @Synchronized fun top(): List<Song> = counts.values.sortedByDescending { it.second }.take(50).map { it.first }
    @Synchronized fun favorites(): List<Song> = favorites.values.toList().asReversed()
    @Synchronized fun isFavorite(id: String): Boolean { version; return favorites.containsKey(id) }
    @Synchronized fun toggleFavorite(s: Song): Boolean {
        val on = if (favorites.containsKey(s.id)) { favorites.remove(s.id); false } else { favorites[s.id] = s; true }
        save("favorites", favorites.values.toList()); version++
        return on
    }
    @Synchronized fun find(id: String): Song? = recent.firstOrNull { it.id == id } ?: counts[id]?.first ?: favorites[id]

    /** Cola, posición y minuto exactos para reanudar. */
    class Snapshot(val songs: List<Song>, val index: Int, val positionMs: Long)
    fun saveSnapshot(songs: List<Song>, index: Int, positionMs: Long) {
        if (songs.isEmpty()) { p.edit().remove("snapshot").apply(); return }
        p.edit().putString("snapshot", JSONObject().put("songs", JSONArray(songs.map(::jsonOf))).put("index", index).put("pos", positionMs).toString()).putInt("snap_index", index).putLong("snap_pos", positionMs).apply()
    }
    /** Guardado barato (solo índice y minuto) para el latido periódico: evita reserializar toda la cola. */
    fun savePosition(index: Int, positionMs: Long) { p.edit().putInt("snap_index", index).putLong("snap_pos", positionMs).apply() }
    fun loadSnapshot(): Snapshot? = runCatching {
        val o = JSONObject(p.getString("snapshot", null) ?: return null)
        val a = o.getJSONArray("songs")
        Snapshot((0 until a.length()).map { songOf(a.getJSONObject(it)) }, p.getInt("snap_index", o.getInt("index")), p.getLong("snap_pos", o.getLong("pos"))).takeIf { it.songs.isNotEmpty() }
    }.getOrNull()
}

/** Canción a partir de un elemento de la cola (solo los de tipo «song:»). */
fun songFromItem(i: MediaItem): Song? {
    if (!i.mediaId.startsWith("song:")) return null
    val m = i.mediaMetadata
    return Song(Ids.songId(i.mediaId), m.title?.toString().orEmpty(), m.artist?.toString().orEmpty(), m.albumTitle?.toString().orEmpty(),
        m.albumArtist?.toString().orEmpty(), m.trackNumber ?: 0, 0, 0, m.extras?.getString("genre").orEmpty())
}
