package com.example.synologymusic

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import java.util.concurrent.TimeUnit

data class Artist(val name: String)
data class Album(val name: String, val artist: String, val year: Int = 0)
data class Song(
    val id: String, val title: String, val artist: String, val album: String,
    val albumArtist: String, val track: Int, val disc: Int, val durationMs: Long, val genre: String = "",
)
data class SearchResult(val artists: List<Artist>, val albums: List<Album>, val songs: List<Song>)

class Family(val name: String, val genres: List<String>)

class SynologyException(message: String, val code: Int = 0, val network: Boolean = false) : Exception(message)

/** Cliente mínimo de la API web de Audio Station (no documentada oficialmente). */
/** Caché de listados en disco (24 h): artistas, álbumes, géneros y canciones de álbum se bajan una vez y se reutilizan. */
object ListCache {
    private const val TTL = 24L * 3600 * 1000
    private var dir: java.io.File? = null
    var version by androidx.compose.runtime.mutableIntStateOf(0); private set
    fun init(ctx: android.content.Context) { dir = java.io.File(ctx.filesDir, "list_cache").apply { mkdirs() } }
    private fun file(key: String) = dir?.let { java.io.File(it, java.security.MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { b -> "%02x".format(b) }.take(40) + ".json") }

    suspend fun <T> get(key: String, enc: (T) -> JSONObject, dec: (JSONObject) -> T, load: suspend () -> List<T>): List<T> {
        val f = file(key)
        if (f != null && f.exists() && System.currentTimeMillis() - f.lastModified() < TTL) {
            runCatching { JSONArray(f.readText()).let { a -> (0 until a.length()).map { dec(a.getJSONObject(it)) } } }.onSuccess { return it }
        }
        val l = load()
        if (f != null && l.isNotEmpty()) runCatching { f.writeText(JSONArray(l.map(enc)).toString()) }
        return l
    }

    fun <T> peek(key: String, dec: (JSONObject) -> T): List<T>? {
        val f = file(key) ?: return null
        if (!f.exists() || System.currentTimeMillis() - f.lastModified() >= TTL) return null
        return runCatching { JSONArray(f.readText()).let { a -> (0 until a.length()).map { dec(a.getJSONObject(it)) } } }.getOrNull()
    }
    fun <T> put(key: String, enc: (T) -> JSONObject, l: List<T>) { val f = file(key) ?: return; if (l.isNotEmpty()) runCatching { f.writeText(JSONArray(l.map(enc)).toString()) } }

    /** Borra la caché (al cerrar sesión o al pulsar «Actualizar») y fuerza a las pantallas a recargar. */
    fun clear() { dir?.listFiles()?.forEach { it.delete() }; version++ }
}

class SynologyClient(private val settings: Settings) {
    private fun ck(kind: String, vararg p: String?) = listOf(kind, settings.baseUrl, settings.user, *p).joinToString("|")
    private val artistEnc = { a: Artist -> JSONObject().put("n", a.name) }
    private val artistDec = { o: JSONObject -> Artist(o.getString("n")) }
    private val albumEnc = { a: Album -> JSONObject().put("n", a.name).put("a", a.artist).put("y", a.year) }
    private val albumDec = { o: JSONObject -> Album(o.getString("n"), o.getString("a"), o.optInt("y")) }

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()

    @Volatile private var sid: String? = null
    private val base get() = settings.baseUrl.trimEnd('/')

    private fun url(path: String, params: Map<String, String>, withSid: Boolean = true): String {
        // Sin dirección válida (p. ej. QuickConnect aún sin resolver y sin red) no se construye URL: devolver "" evita cerrar la app.
        val b = "$base/webapi/$path".toHttpUrlOrNull()?.newBuilder() ?: return ""
        params.forEach { (k, v) -> b.addQueryParameter(k, v) }
        if (withSid) sid?.let { b.addQueryParameter("_sid", it) }
        return b.build().toString()
    }

    private suspend fun getJson(u: String): JSONObject = withContext(Dispatchers.IO) {
        if (u.isBlank()) throw SynologyException("No se pudo conectar con el NAS: dirección sin resolver (¿sin conexión?)", network = true)
        try {
            http.newCall(Request.Builder().url(u).build()).execute().use { r ->
                val body = r.body.string()
                if (!r.isSuccessful) throw SynologyException("El NAS respondió HTTP ${r.code}")
                if (!body.trimStart().startsWith("{")) throw SynologyException("La dirección no devolvió la API de Synology (recibí una página web). Revisa el ID de QuickConnect o la dirección.")
                JSONObject(body)
            }
        } catch (e: IOException) {
            throw SynologyException("No se pudo conectar con el NAS: ${e.message ?: e.javaClass.simpleName}", network = true)
        }
    }

    /** Resuelve un ID de QuickConnect a la URL del relé HTTPS: consulta global.quickconnect.to y sigue la redirección al servidor regional. */
    private suspend fun resolveQuickConnect(id: String): String = withContext(Dispatchers.IO) {
        var hosts = listOf("global.quickconnect.to")
        val body = JSONObject(mapOf("version" to 1, "command" to "get_server_info", "stop_when_error" to false, "stop_when_success" to false,
            "id" to "dsm_portal_https", "serverID" to id, "is_gofile" to false, "path" to "")).toString().toRequestBody("application/json".toMediaType())
        repeat(3) {
            val next = ArrayList<String>()
            for (h in hosts) {
                try {
                    http.newCall(Request.Builder().url("https://$h/Serv.php").post(body).build()).execute().use { r ->
                        val j = JSONObject(r.body.string())
                        if (j.optInt("errno", -1) == 0) {
                            val region = j.optJSONObject("env")?.optString("relay_region").orEmpty()
                            if (region.isNotEmpty()) return@withContext "https://$id.$region.quickconnect.to"
                        }
                        j.optJSONArray("sites")?.let { a -> for (i in 0 until a.length()) next += a.getString(i) }
                    }
                } catch (_: Exception) { }
            }
            if (next.isEmpty()) return@repeat
            hosts = next
        }
        throw SynologyException("No se encontró el ID de QuickConnect «$id». Comprueba que está bien escrito y que QuickConnect está activado en el NAS.")
    }

    private suspend fun ensureBase() {
        if (settings.isQuickConnectId && settings.resolved.isBlank()) settings.resolved = resolveQuickConnect(settings.server.trim())
    }

    suspend fun login(otp: String? = null): String {
        ensureBase()
        val r = try { getJson(url("entry.cgi", mapOf(
            "api" to "SYNO.API.Auth", "version" to "6", "method" to "login",
            "account" to settings.user, "passwd" to settings.password,
            "session" to "AudioStation", "format" to "sid") +
            (if (!otp.isNullOrBlank()) mapOf("otp_code" to otp.trim(), "enable_device_token" to "yes", "device_name" to "NAS Music Auto") else emptyMap()) +
            (if (settings.deviceId.isNotEmpty()) mapOf("device_id" to settings.deviceId) else emptyMap()), withSid = false)) }
        catch (e: SynologyException) { if (settings.isQuickConnectId) settings.resolved = ""; throw e }
        if (!r.optBoolean("success")) {
            val code = r.optJSONObject("error")?.optInt("code") ?: 0
            throw SynologyException(when (code) {
                400 -> "Usuario o contraseña incorrectos"
                401, 402 -> "Cuenta desactivada o sin permisos"
                403 -> "Introduce el código de verificación en dos pasos"
                404 -> "Código de verificación incorrecto"
                else -> "Error de inicio de sesión ($code)"
            }, code)
        }
        val data = r.getJSONObject("data")
        data.optString("did").takeIf { it.isNotEmpty() }?.let { settings.deviceId = it }
        return data.getString("sid").also { sid = it }
    }

    /** Llama a una API de Audio Station, reautenticando si la sesión caducó. */
    private suspend fun call(cgi: String, api: String, version: Int, method: String, extra: Map<String, String> = emptyMap()): JSONObject {
        repeat(2) { attempt ->
            if (sid == null) login()
            val r = getJson(url("AudioStation/$cgi", mapOf("api" to api, "version" to "$version", "method" to method) + extra))
            if (r.optBoolean("success")) return r.optJSONObject("data") ?: JSONObject()
            val code = r.optJSONObject("error")?.optInt("code") ?: 0
            if (attempt == 0 && code in listOf(105, 106, 107, 119)) { sid = null; return@repeat }
            throw SynologyException("Error de Audio Station ($code)", code)
        }
        throw SynologyException("No se pudo completar la petición")
    }

    private val page = 500

    private suspend fun <T> paged(cgi: String, api: String, v: Int, key: String, extra: Map<String, String>, map: (JSONObject) -> T): List<T> {
        val out = ArrayList<T>()
        var offset = 0
        while (true) {
            val d = call(cgi, api, v, "list", extra + mapOf("offset" to "$offset", "limit" to "$page"))
            val arr = d.optJSONArray(key) ?: break
            for (i in 0 until arr.length()) out += map(arr.getJSONObject(i))
            offset += arr.length()
            if (arr.length() < page || offset >= d.optInt("total", Int.MAX_VALUE)) break
        }
        return out
    }

    /**
     * Carga progresiva: emite enseguida la primera página y sigue pidiendo el resto en segundo plano.
     * Con caché vigente emite el listado completo de una vez. [emit] recibe siempre la lista acumulada.
     */
    private suspend fun <T> progressive(cgi: String, api: String, v: Int, key: String, extra: Map<String, String>, cacheKey: String,
                                        enc: (T) -> JSONObject, dec: (JSONObject) -> T, map: (JSONObject) -> T, emit: (List<T>) -> Unit) {
        ListCache.peek(cacheKey, dec)?.let { emit(it); return }
        val out = ArrayList<T>(); var offset = 0; var size = 60
        while (true) {
            val d = call(cgi, api, v, "list", extra + mapOf("offset" to "$offset", "limit" to "$size"))
            val arr = d.optJSONArray(key) ?: break
            for (i in 0 until arr.length()) out += map(arr.getJSONObject(i))
            offset += arr.length()
            emit(ArrayList(out))
            if (arr.length() < size || offset >= d.optInt("total", Int.MAX_VALUE)) break
            size = 300
        }
        ListCache.put(cacheKey, enc, out)
    }

    suspend fun artistsProgressive(genre: String?, emit: (List<Artist>) -> Unit) {
        if (settings.offline) { emit(Downloads.artists(genre)); return }
        if (settings.demo || genre != null) { emit(if (genre == null) artists() else artistsFamily(genre)); return }
        try {
        progressive("artist.cgi", "SYNO.AudioStation.Artist", 4, "artists", mapOf("library" to "all", "sort_by" to "name", "sort_direction" to "ASC"),
            ck("artists", null), artistEnc, artistDec, ::artistOf, emit)
        } catch (e: SynologyException) { if (e.network && Downloads.hasAny()) emit(Downloads.artists(null)) else throw e }
    }

    suspend fun albumsProgressive(genre: String?, emit: (List<Album>) -> Unit) {
        if (settings.offline) { emit(Downloads.albums(null, genre)); return }
        if (settings.demo) { emit(if (genre == null) albums() else albumsFamily(genre)); return }
        if (genre != null) {
            // Un estilo agrupa varios géneros: se muestran a medida que cada uno termina.
            val acc = LinkedHashMap<String, Album>()
            for (g in genresOf(genre)) {
                albums(genre = g).forEach { acc.putIfAbsent(it.artist + "|" + it.name, it) }
                emit(acc.values.sortedBy { it.name.lowercase() })
            }
            if (acc.isEmpty()) emit(emptyList())
            return
        }
        try {
        progressive("album.cgi", "SYNO.AudioStation.Album", 3, "albums", mapOf("library" to "all", "sort_by" to "name", "sort_direction" to "ASC"),
            ck("albums", null, null), albumEnc, albumDec, ::albumOf, emit)
        } catch (e: SynologyException) { if (e.network && Downloads.hasAny()) emit(Downloads.albums(null, null)) else throw e }
    }

    private fun artistOf(o: JSONObject) = Artist(o.optString("name"))
    private fun albumOf(o: JSONObject) = Album(
        o.optString("name"),
        o.optString("album_artist").ifEmpty { o.optString("artist") }.ifEmpty { o.optString("display_artist") },
        o.optInt("year"))

    private fun songOf(o: JSONObject): Song {
        val tag = o.optJSONObject("additional")?.optJSONObject("song_tag")
        val audio = o.optJSONObject("additional")?.optJSONObject("song_audio")
        return Song(
            id = o.optString("id"),
            title = o.optString("title").ifEmpty { tag?.optString("title").orEmpty() }.ifEmpty { o.optString("path").substringAfterLast('/') },
            artist = tag?.optString("artist").orEmpty(),
            album = tag?.optString("album").orEmpty(),
            albumArtist = tag?.optString("album_artist").orEmpty().ifEmpty { tag?.optString("artist").orEmpty() },
            track = tag?.optInt("track") ?: 0,
            disc = tag?.optInt("disc") ?: 0,
            durationMs = (audio?.optLong("duration") ?: 0L) * 1000,
            genre = tag?.optString("genre").orEmpty(),
        )
    }

    /** Modo sin conexión: manual (desde el login o el aviso) o automático si el NAS no responde y hay música descargada. */
    private suspend fun <T> withOffline(offline: () -> T, online: suspend () -> T): T {
        if (settings.offline) return offline()
        return try { online() } catch (e: SynologyException) { if (e.network && Downloads.hasAny()) offline() else throw e }
    }
    suspend fun genres(): List<String> = withOffline({ Downloads.genres() }) { genresOn() }
    suspend fun artists(genre: String? = null): List<Artist> = withOffline({ Downloads.artists(genre) }) { artistsOn(genre) }
    suspend fun albums(artist: String? = null, genre: String? = null): List<Album> = withOffline({ Downloads.albums(artist, genre) }) { albumsOn(artist, genre) }
    suspend fun songs(album: String, albumArtist: String): List<Song> = withOffline({ Downloads.albumSongs(album, albumArtist) }) { songsOn(album, albumArtist) }
    suspend fun songsPage(offset: Int, limit: Int, genre: String? = null): Pair<List<Song>, Int> = withOffline({ Downloads.songsPage(offset, limit, genre) }) { songsPageOn(offset, limit, genre) }
    suspend fun search(keyword: String): SearchResult = withOffline({ Downloads.search(keyword) }) { searchOn(keyword) }
    suspend fun ensureSession() { if (!settings.demo && sid == null) login() }

    private suspend fun genresOn(): List<String> = if (settings.demo) DemoData.genres() else ListCache.get(ck("genres"), { JSONObject().put("n", it) }, { it.getString("n") }) { genresRemote() }
    private suspend fun genresRemote(): List<String> = paged("genre.cgi", "SYNO.AudioStation.Genre", 3, "genres",
        mapOf("library" to "all", "sort_by" to "name", "sort_direction" to "ASC")) { it.optString("name") }.filter { it.isNotBlank() }

    private suspend fun artistsOn(genre: String?): List<Artist> = if (settings.demo) DemoData.artists(genre) else ListCache.get(ck("artists", genre), artistEnc, artistDec) { artistsRemote(genre) }
    private suspend fun artistsRemote(genre: String?): List<Artist> = paged("artist.cgi", "SYNO.AudioStation.Artist", 4, "artists",
        buildMap { put("library", "all"); put("sort_by", "name"); put("sort_direction", "ASC"); if (genre != null) put("genre", genre) }, ::artistOf)

    private suspend fun albumsOn(artist: String?, genre: String?): List<Album> = if (settings.demo) DemoData.albums(artist, genre) else ListCache.get(ck("albums", artist, genre), albumEnc, albumDec) { albumsRemote(artist, genre) }
    private suspend fun albumsRemote(artist: String?, genre: String?): List<Album> = paged("album.cgi", "SYNO.AudioStation.Album", 3, "albums",
        buildMap { put("library", "all"); put("sort_by", "name"); put("sort_direction", "ASC"); if (artist != null) put("artist", artist); if (genre != null) put("genre", genre) }, ::albumOf)

    private val songEnc = { s: Song -> JSONObject().put("i", s.id).put("t", s.title).put("a", s.artist).put("b", s.album).put("aa", s.albumArtist).put("n", s.track).put("d", s.disc).put("l", s.durationMs).put("g", s.genre) }
    private val songDec = { o: JSONObject -> Song(o.getString("i"), o.getString("t"), o.getString("a"), o.getString("b"), o.getString("aa"), o.getInt("n"), o.getInt("d"), o.getLong("l"), o.optString("g")) }
    private suspend fun songsOn(album: String, albumArtist: String): List<Song> = if (settings.demo) DemoData.songs(album, albumArtist) else ListCache.get(ck("songs", album, albumArtist), songEnc, songDec) { songsRemote(album, albumArtist) }
    private suspend fun songsRemote(album: String, albumArtist: String): List<Song> = paged("song.cgi", "SYNO.AudioStation.Song", 3, "songs",
        mapOf("library" to "all", "album" to album, "album_artist" to albumArtist, "additional" to "song_tag,song_audio"), ::songOf)
        .sortedWith(compareBy({ it.disc }, { it.track }))

    /** Una página del listado completo de canciones, ordenadas por título; devuelve también el total si el NAS lo informa. */
    private suspend fun songsPageOn(offset: Int, limit: Int, genre: String?): Pair<List<Song>, Int> {
        if (settings.demo) { val all = DemoData.allSongs(genre); return all.drop(offset).take(limit) to all.size }
        val d = call("song.cgi", "SYNO.AudioStation.Song", 3, "list", buildMap {
            put("library", "all"); put("sort_by", "title"); put("sort_direction", "ASC"); put("additional", "song_tag,song_audio")
            put("offset", "$offset"); put("limit", "$limit"); if (genre != null) put("genre", genre) })
        val arr = d.optJSONArray("songs")
        return (arr?.let { a -> (0 until a.length()).map { songOf(a.getJSONObject(it)) } } ?: emptyList()) to d.optInt("total", -1)
    }

    private suspend fun searchOn(keyword: String): SearchResult {
        if (settings.demo) return DemoData.search(keyword)
        val d = call("search.cgi", "SYNO.AudioStation.Search", 1, "list", mapOf(
            "keyword" to keyword, "library" to "all", "additional" to "song_tag,song_audio",
            "artist_offset" to "0", "artist_limit" to "20", "album_offset" to "0", "album_limit" to "30", "song_offset" to "0", "song_limit" to "50"))
        fun <T> list(key: String, f: (JSONObject) -> T) = d.optJSONArray(key)?.let { a -> (0 until a.length()).map { f(a.getJSONObject(it)) } } ?: emptyList()
        return SearchResult(list("artists", ::artistOf), list("albums", ::albumOf), list("songs", ::songOf))
    }

    class Playlist(val id: String, val name: String)

    /** Listas de reproducción de Audio Station (personales y compartidas). Método y campos NO verificados contra un NAS real. */
    suspend fun playlists(): List<Playlist> {
        if (settings.demo || settings.offline) return emptyList()
        val d = call("playlist.cgi", "SYNO.AudioStation.Playlist", 3, "list", mapOf("library" to "all", "offset" to "0", "limit" to "500", "sort_by" to "name", "sort_direction" to "ASC"))
        val a = d.optJSONArray("playlists") ?: return emptyList()
        return (0 until a.length()).map { a.getJSONObject(it) }.map { Playlist(it.optString("id"), it.optString("name")) }.filter { it.id.isNotEmpty() && it.name.isNotEmpty() }
    }

    suspend fun playlistSongs(id: String): List<Song> {
        if (settings.demo || settings.offline) return emptyList()
        val d = call("playlist.cgi", "SYNO.AudioStation.Playlist", 3, "getinfo", mapOf("id" to id, "library" to "all", "additional" to "songs,song_tag,song_audio", "songs_offset" to "0", "songs_limit" to "1000"))
        val p = d.optJSONArray("playlists")?.optJSONObject(0) ?: return emptyList()
        val songs = p.optJSONObject("additional")?.optJSONArray("songs") ?: return emptyList()
        return (0 until songs.length()).map { songOf(songs.getJSONObject(it)) }
    }

    // --- URLs (llevan el sid; Coil/ExoPlayer las piden directamente) ---
    fun songCoverUrl(id: String): String = if (settings.demo) DemoData.songCover(id) else Downloads.coverUri(id) ?: if (settings.offline) "" else rawCoverUrl(id)
    fun rawCoverUrl(id: String): String = url("AudioStation/cover.cgi", mapOf("api" to "SYNO.AudioStation.Cover", "version" to "3", "method" to "getsongcover", "id" to id))
    fun albumCoverUrl(name: String, artist: String): String = if (settings.demo) DemoData.albumCover(name) else Downloads.albumCover(name, artist).ifEmpty { if (settings.offline) "" else null } ?: url("AudioStation/cover.cgi", mapOf("api" to "SYNO.AudioStation.Cover", "version" to "3", "method" to "getcover", "album_name" to name, "album_artist_name" to artist))
    fun artistCoverUrl(name: String): String = if (settings.demo) DemoData.artistCover(name) else Downloads.artistCover(name).ifEmpty { if (settings.offline) "" else null } ?: url("AudioStation/cover.cgi", mapOf("api" to "SYNO.AudioStation.Cover", "version" to "3", "method" to "getcover", "artist_name" to name))
    fun streamUrl(id: String): String = if (settings.demo) DemoData.streamUrl(id) else Downloads.audioUri(id) ?: rawStreamUrl(id)
    fun rawStreamUrl(id: String): String = url("AudioStation/stream.cgi", mapOf("api" to "SYNO.AudioStation.Stream", "version" to "2", "method" to "stream", "id" to id))

    // ---- Estilos simplificados: familias que agrupan los géneros reales ----
    @Volatile private var familiesCache: List<Family>? = null

    suspend fun families(): List<Family> = familiesCache ?: run {
        val map = LinkedHashMap<String, MutableList<String>>()
        genres().forEach { g -> GenreFamilies.familiesOf(g).forEach { f -> map.getOrPut(f) { mutableListOf() }.add(g) } }
        map.map { Family(it.key, it.value) }.sortedWith(compareBy({ it.name == GenreFamilies.OTHER }, { it.name })).also { familiesCache = it }
    }

    private suspend fun genresOf(family: String) = families().firstOrNull { it.name == family }?.genres.orEmpty()

    suspend fun albumsFamily(family: String): List<Album> =
        genresOf(family).flatMap { albums(genre = it) }.distinctBy { it.artist + "|" + it.name }.sortedBy { it.name.lowercase() }

    suspend fun artistsFamily(family: String): List<Artist> =
        genresOf(family).flatMap { artists(it) }.distinctBy { it.name }.sortedBy { it.name.lowercase() }

    suspend fun songsFamily(family: String): List<Song> = genresOf(family).flatMap { g ->
        val out = ArrayList<Song>(); var offset = 0
        while (true) { val (l, _) = songsPage(offset, 500, g); out += l; if (l.size < 500) break; offset += l.size }
        out
    }.distinctBy { it.id }.sortedBy { it.title.lowercase() }

    /** Nueva sesión del NAS (p. ej. al reanudar tras mucho tiempo, cuando el sid puede haber caducado). */
    suspend fun relogin() { sid = null; if (!settings.demo && !settings.offline) login() }

    fun resetFamilies() { familiesCache = null }
    fun logout() { sid = null; familiesCache = null; ListCache.clear() }
}

object Services {
    lateinit var settings: Settings
    lateinit var client: SynologyClient
    fun init(ctx: android.content.Context) {
        LocalLibrary.init(ctx); ListCache.init(ctx); Downloads.init(ctx)
        if (!::settings.isInitialized) { settings = Settings(ctx.applicationContext); client = SynologyClient(settings) }
    }

    /** Activa o desactiva el modo sin conexión (solo música descargada) y refresca listados y estilos. */
    fun setOffline(on: Boolean) { settings.offline = on; client.resetFamilies(); ListCache.clear(); if (on) PlayerConnection.pruneOffline() }
}
