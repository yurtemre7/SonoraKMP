<div align="center">

<img src="images/icon.png" width="112" alt="SonoraKMP app icon: white headphones with a short and a tall line between the ear cups, on orange">

# SonoraKMP

**Play the music you own.**

A private music player for Android that plays the files on your phone.
No account, no analytics, no uploads.

[**Download the latest version**](https://github.com/yurtemre7/SonoraKMP/releases/latest) · [Website](https://yurtemre7.github.io/SonoraKMP/) · [Changelog](CHANGELOG.md)

[![CI](https://github.com/yurtemre7/SonoraKMP/actions/workflows/ci.yml/badge.svg)](https://github.com/yurtemre7/SonoraKMP/actions/workflows/ci.yml)
[![Release](https://github.com/yurtemre7/SonoraKMP/actions/workflows/release.yml/badge.svg)](https://github.com/yurtemre7/SonoraKMP/actions/workflows/release.yml)

<img src="images/now-playing.png" width="200" alt="Now playing: album sleeve, vertical title and a wavy seek bar that marks the drops and names the next one">
<img src="images/home.png" width="200" alt="Home in the Shelf style: albums as colored record spines, one pulled out with its cover and play button">
<img src="images/library.png" width="200" alt="Library with an album grid and the mini player">
<img src="images/now-playing-waveform.png" width="200" alt="Now playing in the dark Ultraviolet palette with the Vinyl style and the song as a waveform in the seek bar">

</div>

## Highlights

- **Yours and offline.** Point it at your music folder and press play. Online lookups for lyrics, tags and covers
  are off until you turn them on. Only the update check is on, and it has its own switch.
- **See the song before you hear it.** The seek bar marks where the intro ends, where the drops and breaks are and where the
  outro begins, all found on your phone. Jump to any of them, or show the song as a waveform.
- **Sound the way you like it.** Gapless playback, ReplayGain, a parametric equalizer, headphone crossfeed, and speed, pitch
  and filters you can save for a single song.
- **Five Home screens.** Colorful cards, a shelf of records, a page of sentences, your day in music, or a jukebox.
- **Podcasts and audiobooks apart.** Long files get a section of their own and pick up where you left off.
- **Jam.** Play the same queue in sync on up to 8 phones over Wi-Fi, without internet or accounts.
- **Nine palettes**, Material You, album-art colors and true black, in English, Japanese and Turkish.

## Install

1. Open the [latest release](https://github.com/yurtemre7/SonoraKMP/releases/latest) and download the file ending in `.apk`.
2. Open it on your phone. Android may ask you once to allow installs from your browser or file manager.

Needs Android 7.0 or newer. After that, SonoraKMP updates itself from GitHub releases and verifies the checksum of each download.

**Coming from the [Flutter version of Sonora](https://github.com/yurtemre7/sonora)?** SonoraKMP is its native rewrite, and the
two install side by side. Export a backup in the Flutter app (*Settings → Backup and restore*) and restore it in this one.
Playlists, favorites, stats and settings carry over, and songs are matched against your library.

## All features

<details>
<summary><b>Library</b>: folders, playlists, tags, lyrics, podcasts and statistics</summary>

**Browse**
- Plays the music on your device, or a folder you pick. Exclude folders, short tracks and `.nomedia` folders
- Songs, albums, artists and playlists with search and sorting per tab. Pinch to zoom the grids, or filter albums by cover color
- Folder browser that renames, moves and deletes songs, one or many. Deleted songs wait 30 days in *Recently deleted*, and
  favorites, playlists, ratings, stats, cue points and liner notes follow a moved file. Whole folders cannot be renamed, moved or deleted
- Podcasts, audiobooks and other long files in a section of their own, away from your songs, shuffle and mixes. Move any file there or back by hand
- Album "record mode" with Side A and B. CUE sheets as virtual tracks (beta, off by default)

**Collect**
- Playlists with drag-to-reorder and M3U import and export. Save the queue as a playlist
- Favorites, 5-star ratings, rule-based smart playlists (also by BPM and energy) and smart lists such as never played
- A weekly mix from what you play, with a "why this?" note, and a shelf of what you once loved and forgot
- Statistics, and a listening diary with a heat grid, streaks and CSV or JSON export
- A collector's ledger that reports track gaps, missing artwork and more, and a duplicate finder that lets you compare copies by ear before you delete one

**Tags and lyrics**
- Edit tags for one song or many, with covers from an image on your phone. Optionally look up an album on MusicBrainz and its cover
  in the Cover Art Archive; nothing is written until you confirm
- Synced `.lrc`, plain `.txt` and embedded lyrics, with word-level highlighting where the file has it. Share a line as a card
- Optionally fetch lyrics from LRCLIB for one song or many, and save them next to your music
- Cue points and liner notes per song, and embedded chapters

</details>

<details>
<summary><b>Playback and sound</b>: moments, effects, equalizer, Jam, alarm and formats</summary>

**Play**
- Background playback with controls in the notification, on the lock screen and on your headset (double and triple press can be remapped)
- Gapless playback, smooth play and pause fades, skip silence and an optional fade between songs. An overlapping crossfade is experimental and off by default
- Smart shuffle (optional) plays what you skip less and your favorites more, keeps the same artist apart, and eases tempo and energy from song to song
- Sleep timer that can finish the song, stop after a number of songs or at the end of the album, and fades out. An A–B loop
- Wake-up alarm with a song, playlist or album, fade-in and snooze
- Driving mode with large controls, home-screen widgets, app shortcuts and a quick settings tile

**Moments and analysis**
- Drops, breaks, new parts, intro and outro on the seek bar, with a list to jump from. Mark or correct drops, intro and outro yourself
- Seek bar as a wave, a flat line or a waveform with its bass
- Tempo (BPM) and energy estimates, also for a queue of songs with similar energy
- The analysis runs on your phone while it charges and sits idle, or whenever you start it in *Settings → Song analysis*. Nothing is written to your files

**Sound**
- ReplayGain by track or album, with a preamp and a limiter. Loudness of songs without a tag is measured on your phone, only while it charges and sits idle
- Equalizer presets and a parametric equalizer with AutoEQ-format import and export (no profiles included), headphone crossfeed, and a profile per output
- Speed and pitch presets from slowed to nightcore, and filters such as bass boost and lo-fi. Save them for one song and it plays with them in every queue
- Hi-res output that keeps 24-bit songs at full quality (experimental, off by default)
- A visualizer on Now playing that reads the music itself and needs no microphone (off by default)

**Jam**
- The same queue on up to 8 phones on one Wi-Fi, each from its own library. The host can let guests fetch songs they lack
- Join with a 6-digit code or a QR code, pass the aux to a guest, and get a recap at the end. An optional "Songs we all have" list compares salted hashes only.
  [How Jam works](docs/JAM.md)

**Formats**
- Whatever your phone decodes (MP3, AAC, FLAC, Vorbis, Opus, WAV and more), plus AIFF
- ALAC, AC-3, E-AC-3, DTS and TrueHD through a bundled FFmpeg (LGPL 2.1 parts only) when the phone has no decoder of its own.
  AC-3, E-AC-3, DTS and TrueHD are patent-encumbered in some regions. SonoraKMP decodes locally for personal playback and makes no
  patent licence claim, so check your local rules if you redistribute it
- Not supported: APE and WavPack

</details>

<details>
<summary><b>Yours</b>: look, backup, device sync and updates</summary>

- Five Home styles, *Cards*, *Shelf*, *Page*, *Day* and *Jukebox*, to choose from and make your own
- Light, dark and true-black themes. Nine palettes (Sleeve, Greenery, Sakura, Lagoon, Ultraviolet, Cassette, Glacier, Merlot, Mono),
  Material You, album-art colors or your own
- Now playing in three styles (Modern, Vinyl, Minimalist), with backdrops and action buttons you choose
- Backup and restore as one JSON file, also from Flutter Sonora
- Device sync sends songs, lyrics, covers, playlists, favorites, settings and stats to another phone on the same Wi-Fi, encrypted and one way
- Mixtape gives one playlist and its songs to another phone with a title and a note. Nothing is written there until they accept
- English, Japanese and Turkish, set for the app alone if you like
- Updates from three channels: Stable, Pre-release and Main

</details>

Not planned: Last.fm, Android Auto, Chromecast, Wear OS, bundled AutoEQ profiles, and APE or WavPack playback.

## Privacy

There is no account and no analytics, and SonoraKMP never uploads your music. Jam, Device sync and mixtapes send songs only to the phones you
pair with, and only over your Wi-Fi. These are all the requests it makes to the internet:

- **Update check** (on by default, own switch in *Settings → Updates*): asks `api.github.com` for the latest
  release of this project and downloads an update when you ask for it. Sends nothing about you or your music.
- **Online features** (all **off by default**; one global switch plus one switch per feature in
  *Settings → Online features*). Each one sends only what is listed here, to the service named, and nothing else:
  - Lyrics: title, artist, album and duration of a song, to `lrclib.net`.
  - Metadata lookup (from the tag editor or the album page): the title, artist and album of one song, or the album
    name and album artist of one album, to `musicbrainz.org` (MetaBrainz Foundation); the ID of a release you pick,
    to load its track list.
  - Cover art: the ID of a release you pick to `coverartarchive.org`; previews and images are downloaded from
    `archive.org`. An image is only embedded in your files or saved as `folder.jpg` when you choose so.

  Every request carries the user agent `SonoraKMP/<version> ( https://github.com/yurtemre7/SonoraKMP )` and is
  rate limited per host. With the global switch off, no online feature can open a connection. These switches are
  not part of backups, so a restored backup never turns them on.

<details>
<summary><b>What each permission is for</b></summary>

| Permission | Why |
| --- | --- |
| Audio files | To read the music you want to play |
| All files access (storage access on Android 10 and older) | Optional. To rename, move or delete songs, edit tags, and save lyrics or covers. No file changes unless you ask |
| Notifications | Playback controls |
| Internet | The update check and the optional online features above |
| Local network (Android 17 and newer) | Jam, Device sync and mixtapes. Music plays without it |
| Camera | Only while the QR scanner is open. You can type the code instead |
| Bluetooth devices (Android 12 and newer) | Only when you tap *Show Bluetooth details*, to show what the connected output reports |
| Exact alarms, start after a reboot, full-screen notifications | The wake-up alarm |
| Battery optimization exemption | Optional. Keeps playback alive on phones that stop it |
| Install apps | To hand an update you asked for to Android's installer |

The full list is in the app under *Settings → Privacy and data*.

</details>

## Build

Requirements: JDK 17+, Android SDK with platform 37.1.

```bash
./gradlew assembleDebug                  # debug APK (app ID suffix .dev, installs next to release)
./gradlew :shared:testAndroidHostTest    # shared logic tests (incl. Room migrations)
./gradlew testDebugUnitTest              # app unit and Robolectric tests
./gradlew lintDebug                      # Android lint
./gradlew testDebugUnitTest assembleRelease
```

The first build downloads the FFmpeg decoder AAR (pinned release asset plus SHA-256 in
`gradle/ffmpeg-decoder.properties`, built by `.github/workflows/ffmpeg-natives.yml`), so it needs network access once.

Run it on a device or emulator:

```bash
./gradlew :androidApp:installDebug
adb shell am start -n de.yurtemre.sonorakmp.dev/de.yurtemre.sonora.MainActivity
```

Release builds are signed with `keystore.properties` in the project root if it
exists (git-ignored), otherwise with the debug key:

```properties
storeFile=/absolute/path/to/sonora-release.jks
storePassword=...
keyAlias=sonora
keyPassword=...
```

### Project layout

| Path | What |
| --- | --- |
| `shared/` | Kotlin Multiplatform module (Android target): models, library logic, queue, ReplayGain, lyrics, M3U, stats, backup, update checker, Room database, settings |
| `androidApp/` | Compose UI, Media3 playback service, widget, updater, resources (`values/` English, `values-ja/` Japanese, `values-tr/` Turkish) |
| `docs/` | [SPEC](docs/SPEC.md), [TASKS](docs/TASKS.md), [DESIGN](docs/DESIGN.md), and the audit of the Flutter app |
| `site/` | Static landing page, deployed to GitHub Pages |
| `scripts/strings/` | Generator of the first string resources, out of date: edit the XML instead ([docs/TRANSLATING.md](docs/TRANSLATING.md)) |
| `images/` | README icon and screenshots |

Stack: Kotlin 2.5, Jetpack Compose, Material 3 (1.5 expressive APIs),
Navigation 3, Media3, Room, DataStore, Koin, Ktor, Coil.

## Contributing

Issues and pull requests are welcome. [CONTRIBUTING.md](CONTRIBUTING.md) covers commits, checks, translations and releases.
More to read: the [Sleeve design system](docs/DESIGN.md), [how Jam works](docs/JAM.md) and the [translation guide](docs/TRANSLATING.md).

## License

[MIT](LICENSE). The font is Bricolage Grotesque under the SIL Open Font License, and the FFmpeg libraries are LGPL 2.1
([license texts](docs/licenses)).
