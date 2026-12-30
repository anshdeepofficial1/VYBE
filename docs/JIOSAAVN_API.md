# JioSaavn API — VYBE integration reference

Everything VYBE uses for the JioSaavn provider is documented here. No key, no token, no server,
no account. All calls are plain HTTPS from the device.

Implementation: `app/src/main/java/chromahub/rhythm/app/features/streaming/data/provider/JioSaavnClient.kt`

---

## 1. Base endpoint

```
https://www.jiosaavn.com/api.php
```

Common query parameters (recommended, not all strictly required):

| Param | Value | Meaning |
|---|---|---|
| `_format` | `json` | JSON instead of XML |
| `_marker` | `0` | Disables the marker wrapper |
| `api_version` | `4` | Current web API version |
| `ctx` | `web6dot0` | Web client context |
| `cc` | `in` | Country (used by `song.getDetails`) |

Recommended headers:

```
User-Agent: Mozilla/5.0 (Windows NT 10.0; Win64; x64) ...
Accept: application/json, text/plain, */*
```

---

## 2. Search

### 2.1 Songs

```
GET /api.php?__call=search.getResults&q=<query>&_format=json&_marker=0&api_version=4&ctx=web6dot0&n=<limit>
```

Response:

```json
{
  "total": 1365,
  "start": 1,
  "results": [
    {
      "id": "rjkrTnma",
      "title": "Kesariya",
      "subtitle": "Pritam, Arijit Singh, Amitabh Bhattacharya - Brahmastra",
      "type": "song",
      "image": "https://c.saavncdn.com/.../...-150x150.jpg",
      "language": "hindi",
      "year": "2022",
      "more_info": {
        "album": "Brahmastra",
        "album_id": "38845390",
        "duration": "268",
        "320kbps": "true",
        "encrypted_media_url": "ID2ieOjCrwfgWvL5sXl4B1ImC5Qf..."
      }
    }
  ]
}
```

Key fields:

| Field | Type | Notes |
|---|---|---|
| `id` | string | Song id — use it everywhere else |
| `title` | string | HTML entities possible (`&amp;`, `&#39;`) |
| `subtitle` | string | Usually `"Artist1, Artist2 - Album"`, but **can be blank** |
| `more_info.artistMap.primary_artists[].name` | array | The only reliable artist source (see §7) |
| `image` | string | `150x150`; swap for `500x500` |
| `language` | string | `hindi`, `punjabi`, `tamil`, … |
| `year` | string | May be empty |
| `more_info.album` / `album_id` | string | Album name and id |
| `more_info.duration` | string | **Seconds** |
| `more_info.320kbps` | `"true"`/`"false"` | Whether a 320 kbps object exists |
| `more_info.encrypted_media_url` | string | Encrypted CDN URL (see §4) |

> There is **no** top-level `singers`, `primary_artists` or `more_info.singer` field in
> `search.getResults`. Older posts mention them, but the live web endpoint (checked 2026-11)
> only exposes `more_info.artistMap`.

### 2.2 Albums / Artists / Playlists

```
__call=search.getAlbumResults&q=<query>   → results[].id, title, subtitle, image, year
__call=search.getArtistResults&q=<query>  → results[].id, title, image
__call=search.getPlaylistResults&q=<query> → results[].id, title, subtitle, image, list_count
```

Same common parameters. `n` limits the result count.

---

## 3. Catalogue detail

### 3.1 Album tracks

```
GET /api.php?__call=content.getAlbumDetails&_format=json&_marker=0&albumid=<id>&ctx=web6dot0
```

Returns `{ "title": "...", "songs": [ ...song objects... ] }`.
Album `songs[]` do **not** carry a media URL; resolve each track id via §4.

### 3.2 Playlist tracks

```
GET /api.php?__call=playlist.getDetails&_format=json&_marker=0&listid=<id>&ctx=web6dot0
```

Returns `{ "title": "...", "songs": [ ... ] }` (typically up to 50 per page).

### 3.3 Artist top songs

```
GET /api.php?__call=artist.getArtistPageDetails&_format=json&_marker=0&artistId=<id>&ctx=web6dot0
```

Returns `{ "topSongs": [ ... ] }`.

### 3.4 Trending by language

```
GET /api.php?__call=content.getTrending&_format=json&_marker=0&entity_type=song&entity_language=punjabi&ctx=web6dot0
```

**Different shape** — a bare array, each item wrapping the song in `details`:

```json
[
  {
    "type": "song",
    "language": "punjabi",
    "details": {
      "id": "bovWQRQP",
      "song": "Mi Amor",
      "album": "Mi Amor",
      "albumid": "bovWQRQP",
      "primary_artists": "Sharn, 40K, The Paul",
      "image": "https://c.saavncdn.com/...-150x150.jpg",
      "duration": "203",
      "year": "2022",
      "320kbps": "true",
      "encrypted_media_url": "..."
    }
  }
]
```

Supported `entity_language` values used by VYBE: `punjabi`, `hindi`, `english`, `tamil`,
`telugu`, `kannada`, `malayalam`, `marathi`, `bengali`, `gujarati`.

### 3.5 Single song (needed for playback)

```
GET /api.php?__call=song.getDetails&cc=in&_marker=0&_format=json&pids=<songId>
```

Response is keyed by the song id:

```json
{
  "rjkrTnma": {
    "song": "Kesariya",
    "duration": "268",
    "320kbps": "true",
    "encrypted_media_url": "ID2ieOjCrwfgWvL5sXl4B1ImC5Qf..."
  }
}
```

Verified live response (2026-11, `pids=KGfDrbWe`): the payload keeps `song`, `duration`,
`320kbps` and `more_info.album` at the top level, while `encrypted_media_url` (and its
`encrypted_drm_media_url` twin) can appear **either** at the top level **or** under
`more_info`. `JioSaavnClient.resolveStreamUrl` therefore checks both locations.

---

## 4. Turning `encrypted_media_url` into a playable link

Instead of client-side DES decryption, VYBE exchanges `encrypted_media_url` via JioSaavn's own
`song.generateAuthToken` endpoint:

```
GET /api.php?__call=song.generateAuthToken&url=<encrypted_media_url>&bitrate=<96|128|320>&api_version=4&_format=json&ctx=web6dot0&_marker=0
```

Response:

```json
{
  "auth_url": "https://web.saavncdn.com/871/c2febd353f3a076a406fa37510f31f9f_320.mp4?Expires=...&Signature=...&Key-Pair-Id=...",
  "type": "mp4",
  "status": "success"
}
```

When `auth_url` points at `web.saavncdn.com`, VYBE normalizes it to the permanent unsigned CDN
object URL:

```
https://aac.saavncdn.com/871/c2febd353f3a076a406fa37510f31f9f_320.mp4
```

The trailing `_320` is the bitrate. Retarget it across the fallback ladder:

```
_320.mp4  →  _160.mp4  →  _96.mp4
```

If `aac.saavncdn.com` does not answer the `HEAD` probe, VYBE falls back to the server-signed
`auth_url` untouched so its signature remains valid.

Rules VYBE follows:

1. Only escalate when `320kbps == "true"` (passing `bitrate=128` for `NORMAL` because JioSaavn's token endpoint maps `160` to `_96.mp4`).
2. Do a cheap `HEAD` check on the permanent `aac.saavncdn.com` candidate before handing the URL to the player.
3. Fall back down the ladder (320 → 160 → 96), and finally to the signed `auth_url` if the permanent host is unavailable.
4. `aac.saavncdn.com` CDN objects are **permanent** and support HTTP Range, so seeking works and the URL can be cached indefinitely.

Example real response headers:

```
Content-Type: audio/mp4
Content-Length: 10753516        (≈ 320 kbps, 4:28 track)
Accept-Ranges: bytes
Access-Control-Allow-Origin: *
x-ms-blob-type: BlockBlob
```

---

## 5. Quality mapping used by VYBE

| VYBE setting | Requested |
|---|---|
| `LOW` | `_96` |
| `NORMAL` | `_160` (only if 320 flag) |
| `HIGH` | `_320` (only if 320 flag) |
| `LOSSLESS` | `_320` — JioSaavn has no FLAC; the badge must not claim lossless |

JioSaavn's ceiling is **320 kbps AAC (m4a)**. There is no lossless tier.

---

## 6. Matching a song from another provider

`findMatchingTrack(title, artist, durationMs)` is deliberately conservative:

| Signal | Weight |
|---|---|
| Title exact match | +4.0 |
| Title contains match | +2.0 |
| Title token overlap ≥ 0.75 | +1.2 |
| Artist exact | +2.0 |
| Artist contains | +1.2 |
| Shared artist token | +0.8 |
| Duration ≤ 2 s | +2.0 |
| Duration ≤ 5 s | +1.0 |
| Duration > 10 s | −3.0 |

Accept threshold: **score ≥ 4.0**. A wrong song is worse than a lower bitrate, so the match is
rejected when in doubt and the original provider is used.

---

## 7. Field quirks worth knowing

- `title`, `subtitle`, `album` can contain HTML entities. Decode `&amp; &quot; &#39; &lt; &gt;`
  and numeric `&#NNN;`.
- `duration` is **seconds as a string**, not milliseconds.
- `more_info.320kbps` is the string `"true"`, not a boolean.
- **Artists:** `search.getResults` has no `singers` field; `subtitle` is often blank for
  compilation/regional results. The names live only in
  `more_info.artistMap.primary_artists[].name`. Use them joined with `", "` and treat
  `subtitle` as a fallback. `more_info.artistMap.artists[]` mixes in composers, lyricists and
  actors, so it must not be used for the artist line.
- Album track lists omit media URLs — resolve per track id.
- `content.getTrending` nests everything under `details` and renames fields
  (`song` instead of `title`, `albumid` instead of `album_id`, `primary_artists` for artists).
- Search is unauthenticated but not documented as a public API. Treat any of these endpoints as
  able to change without notice.

---

## 8. Rate limiting observed

- 10 rapid search calls: **10/10 succeeded**, no throttling.
- No API key, cookie or visitor id is required.
- VYBE still caches resolved URLs and song metadata, so repeated plays make no API call at all.

---

## 9. What VYBE does with this

| App surface | Endpoint |
|---|---|
| Search songs | `search.getResults` |
| Search albums / artists / playlists | `search.getAlbumResults` / `getArtistResults` / `getPlaylistResults` |
| Home rails | `content.getTrending` (6 languages, concurrent) |
| Album screen | `content.getAlbumDetails` |
| Playlist screen | `playlist.getDetails` |
| Artist screen | `artist.getArtistPageDetails` |
| Playback | `song.getDetails` + `song.generateAuthToken` + CDN normalization / bitrate retarget |
| Related tracks / radio | artist search on the current song's artist |

---

## 10. Legal note

These endpoints are the ones JioSaavn's own web player calls, but JioSaavn's API policy does not
grant public access and may change or block them at any time. The 320 kbps object is only
requested when JioSaavn itself advertises the song as 320 kbps capable; nothing here bypasses DRM
or a subscription check. Keep the integration optional and expect that it can break.
