package com.zionhuang.innertube.pages

import com.zionhuang.innertube.models.Artist
import com.zionhuang.innertube.models.BrowseEndpoint.BrowseEndpointContextSupportedConfigs.BrowseEndpointContextMusicConfig.Companion.MUSIC_PAGE_TYPE_ARTIST
import com.zionhuang.innertube.models.BrowseEndpoint.BrowseEndpointContextSupportedConfigs.BrowseEndpointContextMusicConfig.Companion.MUSIC_PAGE_TYPE_LIBRARY_ARTIST
import com.zionhuang.innertube.models.BrowseEndpoint.BrowseEndpointContextSupportedConfigs.BrowseEndpointContextMusicConfig.Companion.MUSIC_PAGE_TYPE_USER_CHANNEL
import com.zionhuang.innertube.models.MusicResponsiveListItemRenderer.FlexColumn
import com.zionhuang.innertube.models.Run
import com.zionhuang.innertube.models.oddElements
import com.zionhuang.innertube.models.splitBySeparator

object PageHelper {
    fun extractRuns(columns: List<FlexColumn>, typeLike: String): List<Run> {
        val filteredRuns = mutableListOf<Run>()
        for (column in columns) {
            val runs = column.musicResponsiveListItemFlexColumnRenderer.text?.runs
                ?: continue

            for (run in runs) {
                val typeStr = run.navigationEndpoint?.watchEndpoint?.watchEndpointMusicSupportedConfigs?.watchEndpointMusicConfig?.musicVideoType
                    ?: run.navigationEndpoint?.browseEndpoint?.browseEndpointContextSupportedConfigs?.browseEndpointContextMusicConfig?.pageType
                    ?: continue

                if (typeLike in typeStr) {
                    filteredRuns.add(run)
                }
            }
        }
        return filteredRuns
    }

    private val ARTIST_PAGE_TYPES = setOf(
        MUSIC_PAGE_TYPE_ARTIST,
        MUSIC_PAGE_TYPE_LIBRARY_ARTIST,
        MUSIC_PAGE_TYPE_USER_CHANNEL,
    )

    private val DURATION = Regex("""^\d{1,2}(:\d{2}){1,2}$""")
    private val YEAR = Regex("""^(19|20)\d{2}$""")
    private val CARRIES_A_YEAR = Regex("""(^|\D)(19|20)\d{2}(\D|$)""")

    private val Run.isArtistLink: Boolean
        get() {
            val browseEndpoint = navigationEndpoint?.browseEndpoint ?: return false
            val pageType = browseEndpoint
                .browseEndpointContextSupportedConfigs?.browseEndpointContextMusicConfig?.pageType
            if (pageType != null) return pageType in ARTIST_PAGE_TYPES
            return browseEndpoint.browseId.startsWith("UC")
        }

    private val Run.isNonArtistLink: Boolean
        get() {
            val nav = navigationEndpoint ?: return false
            val browseEndpoint = nav.browseEndpoint ?: return true
            val pageType = browseEndpoint
                .browseEndpointContextSupportedConfigs?.browseEndpointContextMusicConfig?.pageType
            if (pageType != null) return pageType !in ARTIST_PAGE_TYPES
            val browseId = browseEndpoint.browseId
            return browseId.startsWith("MPRE") ||
                browseId.startsWith("OLAK") ||
                browseId.startsWith("VL") ||
                browseId.startsWith("PL") ||
                browseId.startsWith("RD")
        }

    /**
     * Text that states a fact about the row rather than naming anybody.
     *
     * Structural on purpose. "431K plays" is "431 k lectures" in French and "431 Tsd.
     * Wiedergaben" in German, so a list of English words would go quietly wrong the moment the
     * phone is not set to English, whereas "starts with a digit" survives translation.
     */
    private fun statesAFact(run: Run): Boolean {
        val text = run.text.trim()
        if (text.isEmpty()) return true
        if (DURATION.matches(text) || YEAR.matches(text)) return true
        if (text.first().isDigit()) return true
        // "Aug 25, 2016". Upload dates turned out to be as common a wrong artist as play counts.
        return CARRIES_A_YEAR.containsMatchIn(text) && text.any { it.isLetter() }
    }

    private val TYPE_LABEL_TOKENS = setOf(
        "song", "video", "ep", "single", "album", "playlist", "artist", "podcast", "episode",
        "unknown", "unknown artist", "various", "various artists"
    )

    fun isTypeLabel(text: String): Boolean = text.trim().lowercase() in TYPE_LABEL_TOKENS

    private fun isFact(group: List<Run>): Boolean {
        if (group.isEmpty()) return true
        // A group that is entirely links to somewhere other than an artist is the album or the
        // playlist the row belongs to, never the credit.
        if (group.all { it.isNonArtistLink } && group.none { it.isArtistLink }) return true
        val lone = group.singleOrNull() ?: return false
        if (lone.navigationEndpoint == null && isTypeLabel(lone.text)) return true
        return lone.navigationEndpoint == null && statesAFact(lone)
    }

    /**
     * [oddElements] keeps every other run, the ones in between being the separators. A link that
     * does not land on an even index would be thrown away by that, so in that case keep the links
     * and nothing else.
     */
    private fun credited(group: List<Run>): List<Run> {
        val everyOther = group.oddElements()
        val links = group.filter { it.isArtistLink }
        return if (links.any { it !in everyOther }) links else everyOther
    }

    /**
     * The artists named in one byline, or none.
     *
     * Every parser in this module used to answer this question by index, taking whatever sat in
     * the artist's usual place. When YouTube put something else there, which it does for video
     * rows whose byline reads "Video • 16M views", for "Song • Dua Lipa" Listen-again cards,
     * and for rows carrying an upload date, that something else was stored as the artist.
     */
    fun artistRuns(byline: List<Run>?): List<Run> {
        if (byline.isNullOrEmpty()) return emptyList()
        val groups = byline.splitBySeparator().filter { it.isNotEmpty() }
        if (groups.isEmpty()) return emptyList()

        // 1. YouTube told us who the artist is. Take the whole group, so an unlinked co-artist
        //    beside a linked one survives.
        groups.firstOrNull { group -> group.any { it.isArtistLink } }?.let { return credited(it) }

        // 2. Skip leading unlinked type-label groups ("Song • Artist", "Video • Artist") and
        //    factual groups ("431K plays", "2024", "3:45").
        val creditGroups = groups.filterNot { isFact(it) }
        val credit = creditGroups.lastOrNull() ?: return emptyList()

        return credit.oddElements().filterNot { it.navigationEndpoint == null && isTypeLabel(it.text) }
    }

    fun artists(byline: List<Run>?): List<Artist> = artistRuns(byline).map {
        Artist(name = it.text, id = it.navigationEndpoint?.browseEndpoint?.browseId)
    }

    /**
     * The artists of a list row.
     *
     * Never reads past `flexColumns[1]`: the columns after it hold the album and the play count,
     * and reaching into them is how a count becomes an artist. The fallback is the old behaviour,
     * kept as a backstop for shelves that put the artist link in a later column.
     */
    fun songArtists(columns: List<FlexColumn>): List<Artist> {
        val fromByline = artists(
            columns.getOrNull(1)?.musicResponsiveListItemFlexColumnRenderer?.text?.runs
        )
        if (fromByline.isNotEmpty()) return fromByline
        return extractRuns(columns, MUSIC_PAGE_TYPE_ARTIST).map {
            Artist(name = it.text, id = it.navigationEndpoint?.browseEndpoint?.browseId)
        }
    }
}
