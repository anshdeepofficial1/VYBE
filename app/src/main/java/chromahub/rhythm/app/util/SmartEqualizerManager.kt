/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import android.util.Log
import chromahub.rhythm.app.shared.data.model.Song
import java.util.Locale

/**
 * Intelligent genre-adaptive auto-equalizer engine.
 * Automatically analyzes currently playing track metadata (genre, audio edition tags, album,
 * title, artist) and calculates optimal 10-band equalization targets in real-time.
 */
object SmartEqualizerManager {
    private const val TAG = "SmartEqualizerManager"

    data class AdaptiveEqProfile(
        val presetName: String,
        val detectedGenre: String,
        val bands: List<Float>
    )

    // Standard 10-band target definitions (-10dB to +10dB)
    val PRESET_ROCK = listOf(4.5f, 3.8f, 2.5f, 0.5f, -1.5f, -0.8f, 2.2f, 3.5f, 5.5f, 4.0f)
    val PRESET_POP = listOf(-1.5f, 0.5f, 2.8f, 4.2f, 3.5f, 2.0f, 0.5f, 1.5f, 2.5f, 1.0f)
    val PRESET_JAZZ = listOf(3.5f, 2.8f, 1.5f, 0.5f, -1.5f, -0.5f, 1.8f, 2.5f, 4.0f, 3.0f)
    val PRESET_CLASSICAL = listOf(3.0f, 1.5f, -0.5f, -1.5f, -2.0f, -1.5f, 0.5f, 2.5f, 3.5f, 2.5f)
    val PRESET_ELECTRONIC = listOf(5.5f, 4.8f, 3.5f, 1.5f, 0.5f, 0f, 2.5f, 4.5f, 5.0f, 4.5f)
    val PRESET_HIP_HOP = listOf(6.5f, 5.5f, 3.5f, 1.5f, -0.5f, -0.8f, 1.8f, 3.5f, 4.5f, 3.5f)
    val PRESET_VOCAL = listOf(-1.0f, 0.5f, 1.5f, 2.8f, 4.5f, 5.0f, 4.0f, 2.5f, 1.5f, 0.5f)
    val PRESET_BASS_BOOST = listOf(6.0f, 5.0f, 3.5f, 1.5f, 0f, 0f, 0f, 0f, 0f, 0f)
    val PRESET_DESI_PUNJABI = listOf(6.2f, 5.2f, 3.5f, 1.2f, 0.2f, 1.5f, 2.8f, 3.8f, 4.5f, 3.5f)
    val PRESET_HARMAN = listOf(3.5f, 2.0f, 0.5f, -1.0f, 0f, 0.5f, 1.5f, 2.0f, 2.5f, 1.0f)
    val PRESET_FLAT = listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)

    private val EDITION_BASS_PHONK = listOf(
        "phonk", "montagem", "brazilian funk", "slowed", "super slowed",
        "ultra slowed", "bass boost", "bass boosted", "808", "subwoofer", "8d audio", "8d"
    )
    private val EDITION_ELECTRONIC = listOf(
        "edm", "club mix", "extended mix", "dj remix", "dubstep",
        "techno", "trance", "hardstyle", "nightcore", "future bass", "synthwave"
    )
    private val EDITION_VOCAL_ACOUSTIC = listOf(
        "acoustic", "unplugged", "lofi", "lo-fi", "acapella", "a cappella",
        "sufi", "ghazal", "qawwali", "bhajan", "devotional", "chant", "mantra"
    )
    private val EDITION_CLASSICAL_SCORE = listOf(
        "orchestra", "orchestral", "symphony", "concerto", "piano",
        "violin", "cello", "instrumental", "soundtrack", "original score",
        "background score", "bgm", "ost", "cinematic"
    )

    private val PUNJABI_BOLLYWOOD_GENRES = listOf(
        "punjabi", "bhangra", "desi", "haryanvi", "bollywood", "filmi",
        "indian pop", "hindi", "kollywood", "tollywood", "sandalwood", "mollywood"
    )
    private val PUNJABI_BOLLYWOOD_ARTISTS = listOf(
        "sidhu moose wala", "sidhu", "karan aujla", "diljit dosanjh", "diljit",
        "ap dhillon", "shubh", "jordan sandhu", "arjan dhillon", "babbu maan",
        "guru randhawa", "badshah", "yo yo honey singh", "honey singh", "harrdy sandhu",
        "sukha", "parmish verma", "amrinder gill", "garry sandhu", "jazzy b",
        "masoom sharma", "dhanda nyoliwala", "gurinder gill", "cheema y",
        "anirudh ravichander", "anirudh", "sai abhyankkar", "pritam",
        "vishal-shekhar", "vishal dadlani", "shankar mahadevan", "shankar-ehsaan-loy",
        "devi sri prasad", "thaman", "yuvan shankar raja", "a.r. rahman", "ar rahman",
        "santhosh narayanan", "mika singh", "neha kakkar", "sunidhi chauhan",
        "tanishk bagchi", "sachin-jigar", "amit trivedi"
    )

    private val HIP_HOP_KEYWORDS = listOf(
        "hip hop", "hip-hop", "hiphop", "rap", "trap", "drill", "r&b", "rnb",
        "afrobeats", "dancehall", "reggaeton", "desi hip hop", "ihh"
    )
    private val HIP_HOP_ARTISTS = listOf(
        "raftaar", "kr\$na", "krsna", "divine", "emiway", "seedhe maut",
        "mc stan", "talwiinder", "talha anjum", "hanumankind", "ikka", "king",
        "drake", "kendrick lamar", "travis scott", "kanye west", "eminem",
        "future", "metro boomin", "21 savage", "playboi carti", "j. cole",
        "post malone", "lil uzi vert", "central cee", "sza", "frank ocean",
        "gunna", "don toliver", "yeat", "nicki minaj", "cardi b"
    )

    private val ELECTRONIC_KEYWORDS = listOf(
        "electronic", "electronica", "dance", "house", "electro", "synth", "dnb",
        "drum and bass", "progressive", "deep house", "tech house", "big room"
    )
    private val ELECTRONIC_ARTISTS = listOf(
        "alan walker", "martin garrix", "calvin harris", "david guetta", "marshmello",
        "avicii", "daft punk", "skrillex", "tiesto", "tiësto", "zedd", "kygo",
        "illenium", "fred again", "dj snake", "diplo", "the chainsmokers",
        "swedish house mafia", "kshmr", "nucleya", "ritviz", "armin van buuren"
    )

    private val ROCK_KEYWORDS = listOf(
        "rock", "metal", "punk", "grunge", "hard rock", "indie rock",
        "alt rock", "alternative", "heavy metal", "metalcore", "post-punk"
    )
    private val ROCK_ARTISTS = listOf(
        "queen", "ac/dc", "acdc", "metallica", "linkin park", "nirvana",
        "coldplay", "imagine dragons", "green day", "guns n' roses", "led zeppelin",
        "pink floyd", "arctic monkeys", "radiohead", "evanescence", "muse",
        "foo fighters", "the local train", "aghori", "bloodywood", "tame impala"
    )

    private val POP_KEYWORDS = listOf(
        "pop", "k-pop", "kpop", "j-pop", "jpop", "synthpop", "dance-pop",
        "electropop", "disco", "top 40", "charts"
    )
    private val POP_ARTISTS = listOf(
        "dua lipa", "the weeknd", "taylor swift", "billie eilish", "ariana grande",
        "bruno mars", "harry styles", "justin bieber", "katy perry", "olivia rodrigo",
        "sabrina carpenter", "camila cabello", "shawn mendes", "charlie puth",
        "doja cat", "rihanna", "bts", "blackpink", "newjeans", "stray kids",
        "twice", "ed sheeran", "lady gaga", "sia", "miley cyrus", "selena gomez"
    )

    private val JAZZ_KEYWORDS = listOf(
        "jazz", "blues", "soul", "funk", "swing", "bossa", "neo-soul", "bebop"
    )

    private val CLASSICAL_ARTISTS = listOf(
        "hans zimmer", "ludwig goransson", "ludwig göransson", "ramin djawadi",
        "john williams", "ennio morricone", "max richter", "ludovico einaudi",
        "yiruma", "beethoven", "mozart", "bach", "chopin", "vivaldi", "tchaikovsky"
    )

    private val VOCAL_ARTISTS = listOf(
        "arijit singh", "shreya ghoshal", "sonu nigam", "kk", "atif aslam",
        "mohit chauhan", "rahat fateh ali khan", "nusrat fateh ali khan",
        "armaan malik", "jubin nautiyal", "darshan raval", "prateek kuhad",
        "anuv jain", "kailash kher", "papon", "lucky ali", "kishore kumar",
        "lata mangeshkar", "rafi", "adele", "sam smith", "lana del rey",
        "cigarettes after sex", "hozier", "lewis capaldi", "john mayer"
    )

    private fun containsToken(text: String, keywords: List<String>): Boolean {
        if (text.isBlank()) return false
        return keywords.any { kw ->
            if (kw.length <= 4 && !kw.contains(" ") && !kw.contains("-") && !kw.contains("&") && !kw.contains("/")) {
                Regex("\\b${Regex.escape(kw)}\\b").containsMatchIn(text)
            } else {
                text.contains(kw)
            }
        }
    }

    fun resolveProfile(song: Song?): AdaptiveEqProfile {
        if (song == null) {
            return AdaptiveEqProfile("Harman", "Standard", PRESET_HARMAN)
        }
        return resolveProfile(
            title = song.title,
            artist = song.artist,
            album = song.album,
            genre = song.genre
        )
    }

    fun resolveProfile(
        title: String,
        artist: String,
        album: String = "",
        genre: String? = null
    ): AdaptiveEqProfile {
        val genreLower = genre?.trim().orEmpty().lowercase(Locale.ROOT)
        val titleLower = title.lowercase(Locale.ROOT)
        val artistLower = artist.lowercase(Locale.ROOT)
        val albumLower = album.lowercase(Locale.ROOT)
        val editionSource = "$titleLower $albumLower"
        val combined = "$genreLower $titleLower $artistLower $albumLower"

        return when {
            // 1. Audio-edition / tempo-style cues (take precedence over base artist genre)
            containsToken(editionSource, EDITION_BASS_PHONK) || containsToken(genreLower, listOf("phonk", "brazilian", "montagem")) -> {
                AdaptiveEqProfile("Bass Boost", "Phonk / Bass", PRESET_BASS_BOOST)
            }

            containsToken(editionSource, EDITION_VOCAL_ACOUSTIC) || containsToken(genreLower, listOf("acoustic", "folk", "country", "vocal", "sufi", "lofi", "lo-fi", "ballad")) -> {
                AdaptiveEqProfile("Vocal", "Acoustic / Vocal", PRESET_VOCAL)
            }

            containsToken(editionSource, EDITION_ELECTRONIC) -> {
                AdaptiveEqProfile("Electronic", "Electronic / EDM", PRESET_ELECTRONIC)
            }

            containsToken(editionSource, EDITION_CLASSICAL_SCORE) || containsToken(genreLower, listOf("classical", "opera", "soundtrack", "score", "instrumental")) -> {
                AdaptiveEqProfile("Classical", "Classical & Score", PRESET_CLASSICAL)
            }

            // 2. Explicit genre tags & recognized regional/global styles
            containsToken(genreLower, PUNJABI_BOLLYWOOD_GENRES) ||
                containsToken(combined, listOf("punjabi", "bhangra", "desi", "haryanvi", "bollywood")) -> {
                AdaptiveEqProfile("Punjabi & Bollywood", "Punjabi / Desi", PRESET_DESI_PUNJABI)
            }

            containsToken(genreLower, HIP_HOP_KEYWORDS) || containsToken(titleLower, listOf("rap", "trap", "drill", "freestyle", "cypher")) -> {
                AdaptiveEqProfile("Hip Hop", "Hip-Hop / Rap", PRESET_HIP_HOP)
            }

            containsToken(genreLower, ELECTRONIC_KEYWORDS) -> {
                AdaptiveEqProfile("Electronic", "Electronic / EDM", PRESET_ELECTRONIC)
            }

            containsToken(genreLower, ROCK_KEYWORDS) || containsToken(titleLower, listOf("metal", "punk rock", "rock anthem")) -> {
                AdaptiveEqProfile("Rock", "Rock / Metal", PRESET_ROCK)
            }

            containsToken(genreLower, JAZZ_KEYWORDS) || containsToken(titleLower, listOf("jazz", "blues", "bossa")) -> {
                AdaptiveEqProfile("Jazz", "Jazz & Blues", PRESET_JAZZ)
            }

            containsToken(genreLower, POP_KEYWORDS) -> {
                AdaptiveEqProfile("Pop", "Pop", PRESET_POP)
            }

            // 3. Curated artist sound signatures when track metadata lacks genre tags (common in streaming)
            containsToken(artistLower, HIP_HOP_ARTISTS) -> {
                AdaptiveEqProfile("Hip Hop", "Hip-Hop / Rap", PRESET_HIP_HOP)
            }

            containsToken(artistLower, PUNJABI_BOLLYWOOD_ARTISTS) -> {
                AdaptiveEqProfile("Punjabi & Bollywood", "Punjabi / Desi", PRESET_DESI_PUNJABI)
            }

            containsToken(artistLower, ELECTRONIC_ARTISTS) -> {
                AdaptiveEqProfile("Electronic", "Electronic / EDM", PRESET_ELECTRONIC)
            }

            containsToken(artistLower, POP_ARTISTS) -> {
                AdaptiveEqProfile("Pop", "Pop", PRESET_POP)
            }

            containsToken(artistLower, ROCK_ARTISTS) -> {
                AdaptiveEqProfile("Rock", "Rock / Alt", PRESET_ROCK)
            }

            containsToken(artistLower, CLASSICAL_ARTISTS) -> {
                AdaptiveEqProfile("Classical", "Classical & Score", PRESET_CLASSICAL)
            }

            containsToken(artistLower, VOCAL_ARTISTS) -> {
                AdaptiveEqProfile("Vocal", "Vocal / Melodic", PRESET_VOCAL)
            }

            containsToken(combined, listOf("bass", "subwoofer")) -> {
                AdaptiveEqProfile("Bass Boost", "Bass Heavy", PRESET_BASS_BOOST)
            }

            else -> {
                AdaptiveEqProfile("Harman", "Balanced (Auto)", PRESET_HARMAN)
            }
        }.also {
            runCatching {
                Log.d(TAG, "Smart EQ adapted to preset '${it.presetName}' for track: '$title' by '$artist' (${it.detectedGenre})")
            }
        }
    }
}
