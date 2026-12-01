package app.musicflow.playback

/**
 * Splits a radio stream's ICY "StreamTitle" into artist and title. Stations send one string,
 * almost always "Artist - Title". Anything else (station slogans, a missing side) stays whole.
 */
object IcyTitle {
    private val separators = listOf(" - ", " – ", " — ")

    /** (artist, title), or (null, whole text) when it is not "Artist - Title". */
    fun split(streamTitle: String): Pair<String?, String> {
        val text = streamTitle.trim()
        for (sep in separators) {
            val i = text.indexOf(sep)
            if (i <= 0) continue
            val artist = text.substring(0, i).trim()
            val title = text.substring(i + sep.length).trim()
            if (artist.isNotEmpty() && title.isNotEmpty()) return artist to title
        }
        return null to text
    }
}
