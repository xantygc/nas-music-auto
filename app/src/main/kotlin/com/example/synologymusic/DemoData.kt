package com.example.synologymusic

/** Biblioteca de demostración incluida en la app (pistas sintéticas propias en assets/demo), para probar sin NAS. */
object DemoData {
    private const val ASSET = "file:///android_asset/demo/"
    private class A(val album: Album, val genre: String, val cover: String, val songs: List<Song>)

    private fun s(n: Int, title: String, artist: String, album: String, track: Int) =
        Song("demo_$n", title, artist, album, artist, track, 1, 0)

    private val aurora = "Aurora Sintética"; private val cuarteto = "Cuarteto Demo"
    private val data = listOf(
        A(Album("Primeras Luces", aurora, 2021), "Electrónica", "cover_1.png",
            listOf(s(1, "Amanecer", aurora, "Primeras Luces", 1), s(2, "Neblina", aurora, "Primeras Luces", 2), s(3, "Mediodía", aurora, "Primeras Luces", 3))),
        A(Album("Noche Digital", aurora, 2023), "Electrónica", "cover_2.png",
            listOf(s(4, "Circuitos", aurora, "Noche Digital", 1), s(5, "Escala de neón", aurora, "Noche Digital", 2))),
        A(Album("Estudios en Do", cuarteto, 2019), "Clásica", "cover_3.png",
            listOf(s(6, "Estudio I", cuarteto, "Estudios en Do", 1), s(7, "Estudio II", cuarteto, "Estudios en Do", 2), s(8, "Estudio III", cuarteto, "Estudios en Do", 3))),
    )

    fun genres() = data.map { it.genre }.distinct().sorted()
    fun artists(genre: String?) = data.filter { genre == null || it.genre == genre }.map { Artist(it.album.artist) }.distinct()
    fun albums(artist: String?, genre: String?) = data.filter { (artist == null || it.album.artist == artist) && (genre == null || it.genre == genre) }.map { it.album }
    fun allSongs(genre: String?) = data.filter { genre == null || it.genre == genre }.flatMap { d -> d.songs.map { it.copy(genre = d.genre) } }.sortedBy { it.title }
    fun songs(album: String, artist: String) = data.firstOrNull { it.album.name == album && it.album.artist == artist }?.let { d -> d.songs.map { it.copy(genre = d.genre) } }.orEmpty()
    fun search(q: String): SearchResult {
        val k = q.trim().lowercase()
        return SearchResult(artists(null).filter { k in it.name.lowercase() },
            albums(null, null).filter { k in it.name.lowercase() || k in it.artist.lowercase() },
            data.flatMap { it.songs }.filter { k in it.title.lowercase() || k in it.artist.lowercase() || k in it.album.lowercase() })
    }
    fun albumCover(name: String) = ASSET + (data.firstOrNull { it.album.name == name }?.cover ?: "cover_1.png")
    fun artistCover(name: String) = ASSET + if (name == aurora) "cover_artist1.png" else "cover_artist2.png"
    fun songCover(id: String) = ASSET + (data.firstOrNull { d -> d.songs.any { it.id == id } }?.cover ?: "cover_1.png")
    fun streamUrl(id: String) = "asset:///demo/$id.m4a"
}
