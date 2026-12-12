package com.example.synologymusic

import java.text.Normalizer

/**
 * Agrupa los géneros reales de las etiquetas («Alternative Rock», «Indie Pop», «Hard Rock»…) en familias simples.
 * Coincidencia por palabras clave (inicio de palabra), sin mayúsculas ni acentos. Se usa la primera regla que encaje,
 * así que el orden importa: «Indie Rock» va a Indie, «Pop Rock» a Rock. Un género con varios («Rock/Pop») cuenta en cada familia.
 */
object GenreFamilies {
    const val OTHER = "Otros"
    fun families(): List<String> = rules.map { it.family }

    private class Rule(val family: String, vararg val keys: String)

    private val rules = listOf(
        Rule("Metal", "metal", "hardcore", "grindcore"),
        Rule("Punk", "punk", "emo", "oi"),
        Rule("Hip-hop / Rap", "hip hop", "hiphop", "rap", "trap", "drill"),
        Rule("Electrónica", "electro", "techno", "house", "trance", "dubstep", "drum and bass", "dnb", "edm", "ambient", "synth", "chillout", "downtempo", "idm", "dance", "club", "eurodance", "trip hop"),
        Rule("Indie / Alternativo", "indie", "alternativ", "shoegaze", "dream pop", "lo fi", "lofi", "new wave", "post punk", "britpop"),
        Rule("Jazz", "jazz", "swing", "bebop", "bossa"),
        Rule("Blues", "blues"),
        Rule("Clásica", "classical", "clasica", "opera", "baroque", "barroco", "symphon", "sinfon", "chamber", "camara"),
        Rule("Folk / Country", "folk", "country", "bluegrass", "acoustic", "acustic", "singer songwriter", "cantautor"),
        Rule("Latina", "latin", "salsa", "reggaeton", "bachata", "cumbia", "flamenco", "rumba", "tango", "merengue", "regional mexicano", "bolero"),
        Rule("Reggae / Ska", "reggae", "ska", "dub", "dancehall"),
        Rule("Soul / R&B / Funk", "soul", "rnb", "r and b", "funk", "motown", "gospel", "disco"),
        Rule("Rock", "rock", "grunge", "hard", "psychedel", "progressive", "prog", "garage", "stoner"),
        Rule("Pop", "pop", "k pop", "j pop", "vocal", "easy listening", "adult contemporary"),
        Rule("Bandas sonoras", "soundtrack", "banda sonora", "score", "ost", "musical", "film", "cine", "anime", "videogame", "game"),
    )

    private fun normalize(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()
            .replace("&", " and ").replace(Regex("[^a-z0-9]+"), " ").trim()

    private fun partFamily(part: String): String {
        val n = " " + normalize(part)
        return rules.firstOrNull { r -> r.keys.any { n.contains(" $it") } }?.family ?: OTHER
    }

    /** Familias a las que pertenece un género (puede ser más de una si lleva varios separados por ; / , |). */
    fun familiesOf(genre: String): Set<String> {
        val parts = genre.split(';', '/', ',', '|').map { it.trim() }.filter { it.isNotEmpty() }
        return if (parts.isEmpty()) setOf(OTHER) else parts.map(::partFamily).toCollection(LinkedHashSet())
    }

    fun primaryFamily(genre: String) = familiesOf(genre).first()
}
