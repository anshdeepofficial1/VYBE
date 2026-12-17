# VYBE — Attribution and Upstream Sources

VYBE is a GPL-3.0-or-later application. This file records the projects that VYBE is
built from, the commits that were used, and what was taken from each. It is intended
to keep the provenance of the code and branding auditable. It does not replace the
license text in `LICENSE`, and it does not alter any copyright notice in a source file.

## Application foundation

| Project | Source | Commit used | License | Used for |
| --- | --- | --- | --- | --- |
| Rhythm | https://github.com/cromaguy/Rhythm | `85fea209` (baseline) | GPL-3.0-or-later | Application architecture, playback service, Room library, scanner, equalizer, lyrics, playlists, statistics, widgets, Rhythm Go / Subsonic / Jellyfin support, and the Compose UI that VYBE is built on. |

Rhythm's copyright notices and SPDX identifiers are retained in the source tree.
VYBE's product name, launcher icon, wordmark, and user-facing branding were replaced
with the VYBE identity described below. The application package (`chromahub.rhythm.app`),
namespace, signing identity, and internal class names are intentionally unchanged so
that existing installs can be updated without a package migration.

## YouTube Music / InnerTube client

| Project | Source | Commit used | License | Used for |
| --- | --- | --- | --- | --- |
| InnerTune | https://github.com/z-huang/innertune | `bfba5ecb16795cfc93ecce73d94ca583bcec917c` | GPL-3.0 | The `innertube` Kotlin/JVM module vendored at `innertube/`, including YouTube Music browse, search, home, album, artist, playlist, and player response models. |
| InterTune | https://github.com/ItzSkyeYT/InterTune | `e37df21e1e8543b55640d714fde6eee7f20a8872` | GPL-3.0 | Reference for resilient YouTube playback resolution (client selection, visitor data, and handling of player response changes). The vendored module and VYBE adapter were checked against this implementation. |
| Levyra | https://github.com/LUC4N3X/Levyra-deepsound | Reviewed `main` | GPL-3.0 | Reference for FLAC `STREAMINFO` header validation, per-host provider circuit-breaker design, and multi-source lossless fallback hierarchy (Arcod / public Hi-Fi API / JioSaavn / YouTube Music). |
| Monochrome | https://github.com/monochrome-music/monochrome | Reviewed `main` | Open Source | Reference for open `hifi-api` manifest schema compatibility (`application/vnd.tidal.bts`) across community/custom lossless instances. |

The YouTube Music integration uses only public, anonymous endpoints. It does not
implement DRM circumvention, paywall bypass, cookie harvesting, credential
interception, or account login. It requests a visitor id from YouTube's public
bootstrap endpoint, caches that local identifier, and resolves short-lived audio URLs
at playback time. YouTube may change, rate-limit, or block these endpoints at any time;
VYBE surfaces that as a playback error rather than silently substituting another source.

## Reference projects reviewed for feature design

The following GPL-3.0 projects were cloned and reviewed for interaction patterns,
metadata handling, and feature design. No source file was copied from them unless
explicitly noted above.

| Project | Source | Commit reviewed | License |
| --- | --- | --- | --- |
| AsterTune | https://github.com/yuuichi-s/AsterTune | `8b7338a64c3c9238550d2f2f7bda7695da8c9558` | GPL-3.0 |
| EchoMusic | https://github.com/EchoMusicApp/Echo-Music | `c0de840532aadc36a84475b63291fbc6452a1668` | GPL-3.0 |
| Meld | https://github.com/nahalewski/Meld | `637dd5adbddc3ddb0b86373e1977d3d2b4a7e67d` | GPL-3.0 |
| Metrolist | https://github.com/MetrolistGroup/Metrolist | `876e355181fd3b04e7063b10442fef1b721d53b3` | GPL-3.0 |
| OuterTune | https://github.com/OuterTune/OuterTune | `1b91406d758a95271e53c44ddfd9ce88b50a904e` | GPL-3.0 |
| SimpMusic | https://github.com/maxrave-dev/SimpMusic | `5397d0af1b2a849d6994822f269b1995d7d5ca23` | GPL-3.0 |

## VYBE branding

The VYBE name, wordmark, launcher foreground, notification mark, and monochrome icon
were taken from the user's own VYBE project:

- https://github.com/anshdeepofficial1/VYBE
- commit `a63ce76504a26748f7c0e136bd5c856de1bd0136`
- GPL-3.0

The VYBE visual identity is a black-and-white wordmark on a Material 3 baseline purple
(`#6750A4`) background. Only branding assets and user-facing names were brought across.
No playback, library, or streaming implementation was replaced by that project.

## Third-party dependencies

VYBE uses the dependencies declared in `gradle/libs.versions.toml` and each module's
`build.gradle.kts`, including AndroidX / Jetpack Compose, Media3, Room, Coil, OkHttp,
Retrofit, and Kotlin coroutines. Their licenses remain with their respective authors.
The exact resolved versions are available with:

```text
./gradlew :app:dependencies
```

## Reporting attribution problems

If you believe a notice is missing or a file was used in a way this document does not
describe, please open an issue with the file path and the upstream project so it can be
corrected. Do not remove GPL notices or SPDX headers from source files.
