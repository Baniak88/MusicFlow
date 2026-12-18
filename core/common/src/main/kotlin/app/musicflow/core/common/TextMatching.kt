package app.musicflow.core.common

import app.musicflow.core.model.Track
import java.text.Normalizer
import kotlin.math.max
import kotlin.math.min

/**
 * Normalisation used for duplicate detection and cross-provider matching.
 * Removes diacritics, case, punctuation and decorations such as "(Official Video)".
 */
object TextMatching {
    private val decorations = Regex(
        """[(\[](?:official|lyrics?|lyric video|audio|video|teledysk|tekst|visualizer|hd|hq|4k|remaster(?:ed)?(?: \d{4})?|explicit|clean)[^)\]]*[)\]]""",
        RegexOption.IGNORE_CASE,
    )
    private val featuring = Regex("""\s+(?:feat\.?|ft\.?|featuring)\s+.*$""", RegexOption.IGNORE_CASE)
    private val nonAlnum = Regex("""[^\p{L}\p{N}]+""")
    private val diacritics = Regex("""\p{Mn}+""")

    /** Local library search retains title decorations, unlike cross-provider matching. */
    private fun foldSearch(input: String): String {
        val plain = diacritics.replace(Normalizer.normalize(input, Normalizer.Form.NFD), "")
        return nonAlnum.replace(plain.lowercase().replace('ł', 'l'), " ").trim()
    }

    fun trackFilter(query: String): (Track) -> Boolean {
        val matches = libraryFilter(query)
        return { matches("${it.title} ${it.artistLine} ${it.album?.title.orEmpty()}") }
    }

    fun libraryFilter(query: String): (String) -> Boolean {
        val words = foldSearch(query).split(' ')
        if (words.first().isEmpty()) return { it.contains(query.trim(), ignoreCase = true) }
        return { candidate ->
            val text = foldSearch(candidate)
            words.all { text.contains(it) }
        }
    }

    fun normalize(input: String): String {
        val noDecor = decorations.replace(input, " ")
        val noFeat = featuring.replace(noDecor, "")
        val ascii = diacritics.replace(Normalizer.normalize(noFeat, Normalizer.Form.NFD), "")
        return nonAlnum.replace(ascii.lowercase(), " ").trim()
    }

    /** Key that identifies "the same song by the same artist". */
    fun trackKey(title: String, artist: String?): String =
        normalize(title) + "|" + normalize(artist.orEmpty().split(',', '&').first())

    fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = min(min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            val t = prev; prev = cur; cur = t
        }
        return prev[b.length]
    }

    /** Similarity in [0, 1] after normalisation. */
    fun similarity(a: String, b: String): Double {
        val x = normalize(a); val y = normalize(b)
        if (x.isEmpty() && y.isEmpty()) return 1.0
        val longest = max(x.length, y.length)
        return 1.0 - levenshtein(x, y).toDouble() / longest
    }

    // "clean" / "censored" mark edited lyrics: an explicit song is never replaced by its edit.
    private val version = Regex("""\b(live|remix|acoustic|instrumental|karaoke|cover|slowed|sped up|radio edit|extended mix|clean|censored)\b""")
    private fun versions(title: String) = version.findAll(nonAlnum.replace(title.lowercase(), " "))
        .map { it.value }.toSet()

    private val dash = Regex("""\s+[-–—]\s+""")
    private val videoMark = Regex("""official\s+(?:music\s+)?video|music\s+video|video\s*clip|teledysk|\bm/?v\b""", RegexOption.IGNORE_CASE)
    private val versionTail = Regex("""^(?:\d{4}\s+)?(?:remaster(?:ed)?|live|remix|mix|edit|version|acoustic|demo|mono|stereo|bonus|single|radio)\b""", RegexOption.IGNORE_CASE)

    /** [title] without decorations such as "(Official Video)" or "feat. …", case and accents kept: for search queries. */
    fun searchTitle(title: String): String =
        featuring.replace(decorations.replace(title, " "), "").replace(Regex("""\s+"""), " ").trim()

    /** A song's artist and title as read from an upload's title, e.g. "Eminem - Lose Yourself (Official Video)". */
    data class SongTitle(val artist: String?, val title: String, val isVideo: Boolean)

    /**
     * Splits upload titles written "Artist - Song" (music videos, fan uploads) into artist and song.
     * "Song - Remastered 2011" style titles from the catalogue stay whole. [isVideo] marks titles
     * of music videos, whose length often differs from the audio release (intro, outro).
     */
    fun songTitle(title: String, uploader: String?): SongTitle {
        val video = videoMark.containsMatchIn(title)
        val parts = title.split(dash, limit = 2).map { it.trim() }
        if (parts.size == 2 && parts.all { normalize(it).isNotEmpty() } && !versionTail.containsMatchIn(parts[1])) {
            return SongTitle(parts[0], parts[1], isVideo = true)
        }
        return SongTitle(uploader, title, video)
    }

    /**
     * Whether two tracks can be considered the same recording. Used before falling back to an
     * alternative provider: we only substitute when title, artist and duration all agree.
     */
    fun isReliableMatch(
        titleA: String, artistA: String?, durationA: Long?,
        titleB: String, artistB: String?, durationB: Long?,
        durationToleranceMs: Long = 5_000,
    ): Boolean {
        if (versions(titleA) != versions(titleB)) return false
        if (normalize(titleA).isBlank() || normalize(titleB).isBlank()) return false
        if (similarity(titleA, titleB) < 0.85) return false
        if (artistA != null && artistB != null && similarity(artistA, artistB) < 0.7) {
            val a = normalize(artistA); val b = normalize(artistB)
            if (a.isBlank() || b.isBlank()) return false
            if (!" $a ".contains(" $b ") && !" $b ".contains(" $a ")) return false
        }
        if (durationA != null && durationB != null && kotlin.math.abs(durationA - durationB) > durationToleranceMs) return false
        return true
    }
}
