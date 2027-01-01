# SonoraKMP

[![CI](https://github.com/yurtemre7/SonoraKMP/actions/workflows/ci.yml/badge.svg)](https://github.com/yurtemre7/SonoraKMP/actions/workflows/ci.yml)
[![Release](https://github.com/yurtemre7/SonoraKMP/actions/workflows/release.yml/badge.svg)](https://github.com/yurtemre7/SonoraKMP/actions/workflows/release.yml)

A private music player for the music files you own. No account, no analytics.
Your music never leaves your phone. Optional online extras (lyrics, tag and cover lookup) are off
unless you turn them on; the update check is the one request that is on by default and has its own switch. SonoraKMP reads your folders, plays them well, and keeps your
playlists, favourites and listening stats on your phone.

This is the native Kotlin rewrite of the [Flutter version of Sonora](https://github.com/yurtemre7/sonora),
built with Jetpack Compose and Material 3 Expressive, Android only.
Website: <https://yurtemre7.github.io/SonoraKMP/>

<p>
  <img src="images/home.png" width="200" alt="Home screen in the Shelf style: albums as colored record spines, one pulled out with its cover and play button">
  <img src="images/now-playing.png" width="200" alt="Now playing screen with the album sleeve, vertical title and wavy seek bar">
  <img src="images/library.png" width="200" alt="Library screen with an album grid and the mini player">
  <img src="images/settings.png" width="200" alt="Settings screen with a search field and its topics in cards">
</p>

It has its own look, "Sleeve": flat colours, Bricolage Grotesque, sentence
case, record-sleeve artwork and gesture-rich Material 3 Expressive
components. See [docs/DESIGN.md](docs/DESIGN.md).

## Features

**Library**
- Plays the music on your device (MediaStore), or a folder you pick; exclude folders, short tracks and `.nomedia` folders
- Songs, albums, artists and playlists, with search and per-tab sorting; pinch to zoom the album grid and artist grid, sort albums by
  cover colour (Colour crate) and a folder browser
- Folder browser with rename, move and delete for songs (multi-select too): deletes go to an app trash with Undo and
  a 30-day *Recently deleted* list, and favorites, playlists, ratings, stats, cue points and liner notes follow the
  file. Needs All files access (see Permissions); whole folders cannot be renamed, moved or deleted
- Playlists with drag-to-reorder and M3U import/export (optionally relative paths); save the current queue as a playlist
- Favourites, 5-star ratings, rule-based smart playlists, smart lists (recently added, never played, most played) you can
  save as playlists, and a "Forgotten" shelf on Home with what you once loved
- Statistics dashboard, a listening diary (heat grid, streaks, CSV/JSON export) and a collector's ledger that
  reports duplicates, track gaps, missing artwork and more — with an interactive duplicate song finder (multi-signal
  matching with verified exact-file fingerprinting and audio-analysis checks, built-in A/B audio preview with scrubber,
  explicit copy selection, and 30-day *Recently deleted* trash)
- A weekly mix that refreshes every week from what you play, with a countdown, a "why this?" reason and one-tap save as a playlist
- A Home screen in five styles to choose from and make your own: *Cards* (what you left off, your week, your mixes and more,
  mixed, classic or compact), *Shelf* (your albums as record spines), *Page* (sentences
  about your music with words you can change), *Day* (what you played today and what fits now) and *Jukebox* (press B, then 2)
- Edit tags for one song or a batch, with optional cover embedding from a local image; look up an album online
  (MusicBrainz) and optionally embed its Cover Art Archive cover or save it as `folder.jpg` (opt-in, nothing is written
  until you confirm)
- Synced `.lrc` and plain `.txt` lyrics (word-level highlight for enhanced LRC), or lyrics embedded in the file's tags
  (including synced ID3 `SYLT`); share a single lyric line as a card image; opt-in single-song and batch lyrics
  fetching from LRCLIB (*Settings → Lyrics*); save fetched lyrics as a file next to the song; remove or hide bad lyrics per song (placeholders such as "instrumental" are ignored automatically)
- Cue points and liner notes per song, and embedded chapters in Song info
- Album "record mode" with Side A and B; CUE sheets as virtual tracks (Beta, off by default)

**Playback**
- Background playback with notification, lock-screen and headset controls (double and triple press can be remapped)
- Gapless playback, ReplayGain (track or album) with a preamp and soft-knee limiter, a computed loudness fallback for untagged
  songs (scanned while charging and idle), smooth play/pause fades, skip silence, and an optional fade between songs
  (an overlapping crossfade is available as an experimental setting, off by default)
- Equalizer with presets, a parametric EQ with AutoEQ-format import and export (no bundled profiles), loudness-preserving
  headphone crossfeed, tail limiter and per-output audio profiles; speed and pitch presets from slowed to nightcore
- Sleep timer with "finish this song", stop after a number of songs or at the end of the album, and a fade-out
- Podcasts in their own section, picking up where you left off; quick settings tile; Now Playing with configurable action buttons and backdrops
- Tempo (BPM) and energy estimated on the device while charging and idle, for BPM and energy smart-playlist rules and
  a "similar-energy queue" from any song (estimates, never written to your files)
- Smart shuffle (optional): plays songs you skip less and favourites more, avoids the same artist twice in a row, and eases tempo and energy from song to song
- Jam: play the same queue on up to 8 phones on the same Wi-Fi at once, each from its own library (the host can let guests fetch missing songs); guests join with
  a 6-digit code or a QR code, no internet or account needed ([how it works](docs/JAM.md)); a session recap,
  "pass the aux" and an opt-in "Songs we all have" list (salted hashes only, off in every new Jam) are included
- Wake-up alarm: wake to a song, playlist or album from your library, with fade-in and snooze
- Now playing moves with the music: the cover pulses with the bass, builds up before a drop and bursts when it lands
- A real spectrum visualizer on Now Playing (off by default); it analyses the audio the app plays and needs no
  microphone permission
- Home-screen widgets (now playing, quick start, jump back in) and app shortcuts
- Formats: whatever your phone decodes (MP3, AAC, FLAC, Vorbis, Opus, WAV and more), plus AIFF through a built-in extractor. ALAC, AC-3, E-AC-3, DTS and
  TrueHD are supported through a bundled FFmpeg fallback that is only used when the phone has no decoder of its own.
  APE and WavPack are **not** supported. AC-3, E-AC-3, DTS and TrueHD are patent-encumbered in some regions; this app
  decodes locally for personal playback and makes no patent licence claim, check your local rules if you redistribute it.
  The FFmpeg libraries are LGPL 2.1 only (no GPL or nonfree parts), see *Settings → Info and support*. Song info shows which
  decoder plays a song.

**Yours**
- Backup and restore to a JSON file, including ratings, smart playlists, cue points, liner notes and the listening
  diary (compatible with Flutter Sonora backups)
- Device sync: send songs, lyrics, covers, playlists, favorites, settings and
  stats to another phone on the same Wi-Fi with a 6-digit code or a QR code (one way, encrypted)
- Mixtape: gift one playlist to another phone with *Send as mixtape* in the playlist menu. It uses the same
  encrypted, one-way pairing as Device sync, but only that playlist's song files are served, with a sleeve card
  (title, note, from). The receiver sees a confirm screen first and nothing is written until they tap Receive; the
  songs land in `Mixtapes/<playlist>/` and one new playlist is added
- Light, dark and true-black AMOLED themes (to help save battery on OLED displays); nine hand-tuned
  palettes (Sleeve, Greenery, Sakura, Lagoon, Ultraviolet, Cassette, Glacier, Merlot, Mono), Material You, album-art or
  custom colours
- English, Japanese and Turkish, with a per-app language setting
- Updates itself from GitHub releases, with checksum verification and a
  choice of channel: Stable, Pre-release or Main

## Permissions

SonoraKMP asks only for what it uses: audio files (the folder you pick), optional file access to rename, move or delete
songs in Folders, edit tags and save lyrics or covers (`MANAGE_EXTERNAL_STORAGE`, shown as **All files access**, on Android 11 and newer, and
`WRITE_EXTERNAL_STORAGE` on Android 10 and older; asked when one of these needs it, and as an optional step in the setup, with an explanation first; deleted songs wait 30 days in Settings → Cleanup and files → Recently deleted;
SonoraKMP never changes a file unless you ask), notifications for playback controls,
the internet for update checks and the optional online features (see Privacy), the camera only while the QR scanner
for Jam and Device sync is open (never to take or save photos; you can type the code instead), Bluetooth devices (Android 12 and newer, only when you tap **Show Bluetooth details**, with an explanation first; it shows what a connected Bluetooth output reports and nothing else), an optional battery
optimisation exemption (Settings → Playback → Keep playback alive), exact alarms, boot-complete
and optional full-screen notification access for the wake-up alarm (so it rings on time, survives a reboot and can show
over the lock screen), and (only when you update) permission to hand the download to Android's installer. **Jam**, **Device sync** and mixtapes talk to other phones on your Wi-Fi (an optional "Find nearby devices in the background" switch, on by default, only searches while the app is open), so on Android 17 and
later they ask for **local network access** before they start (Wi-Fi multicast is used for discovery on every
version). Without it neither feature runs; music playback is unaffected. Nothing leaves your Wi-Fi. The full list is
in *Settings → Privacy and data*.

## Install

Download `sonora-<version>.apk` from the [latest release](https://github.com/yurtemre7/SonoraKMP/releases/latest)
and open it. Android asks once to allow installs from your browser or file
manager. Requires Android 7.0 or newer.

**Coming from Flutter Sonora?** The two apps install side by side (different
app ID and signing key). Export a backup in the Flutter app
(*Settings → Backup and restore*), then restore it in this one. Playlists, favourites,
stats and settings carry over; songs are matched against your library.

## Build

Requirements: JDK 17+, Android SDK with platform 37.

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
| `images/` | README screenshots |

Stack: Kotlin 2.4, Jetpack Compose, Material 3 (1.5 expressive APIs),
Navigation 3, Media3, Room, DataStore, Koin, Ktor, Coil.

## Release

Versions are never bumped by hand. A release is a commit on `main` whose
subject is `release: <version>`:

```bash
git commit --allow-empty -m "release: X.Y.Z"
git push origin main
```

The [release workflow](.github/workflows/release.yml) then tags `vX.Y.Z` and
builds, signs and publishes `sonora-<version>.apk`, its `.sha256` checksum and
an `.aab`, with release notes generated from the commit history by
[git-cliff](cliff.toml) (grouped by type, with contributor credits and a link
to the full diff). Versions with a hyphen (`release: 1.1.0-beta.1`) become
pre-releases. The version code is derived from the version name.

**Main builds.** Every time something is pushed or merged into `main`, the
[main release workflow](.github/workflows/main-release.yml) replaces the rolling
[main-build pre-release](https://github.com/yurtemre7/SonoraKMP/releases/tag/main-build)
with a fresh signed APK. Main builds are untested and **highly unstable for daily
use**; they install over a regular release and are offered in-app only on the Main
channel.

To check a release without publishing it, run the workflow manually
(*Actions → Release → Run workflow*) with **dry run** checked. Artifacts and
notes are attached to the run instead.

## One-time setup (maintainers)

**Signing secrets.** Add these under *Settings → Secrets and variables → Actions*:

| Secret | Value |
| --- | --- |
| `SONORA_KEYSTORE_BASE64` | the release keystore, base64-encoded (`base64 -i sonora-release.jks`) |
| `SONORA_KEYSTORE_PASSWORD` | keystore password |
| `SONORA_KEY_ALIAS` | key alias |
| `SONORA_KEY_PASSWORD` | key password |

Create a keystore with
`keytool -genkeypair -keystore sonora-release.jks -alias sonora -keyalg RSA -keysize 4096 -validity 10000`
and back it up: losing it means existing installs can't be updated.

**GitHub Pages.** *Settings → Pages → Source: GitHub Actions*. The
[Pages workflow](.github/workflows/pages.yml) deploys `site/` on every change.

## Contributing

Commits follow [Conventional Commits](https://www.conventionalcommits.org/)
(`feat:`, `fix:`, `docs:` …); the release notes are built from them. All
user-visible text lives in string resources, in English, Japanese and Turkish
(see [`docs/TRANSLATING.md`](docs/TRANSLATING.md)), in sentence case, and the product name is always "SonoraKMP"
(`scripts/check_product_name.sh`). The unit test suite and Room schema
migrations must pass before a release. See
[CONTRIBUTING.md](CONTRIBUTING.md) for the details.

## Privacy

SonoraKMP never uploads your music files. There is no account and no analytics. Network requests are limited to:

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
- **Not included:** Last.fm, bundled AutoEQ profiles, APE and WavPack playback, Android Auto, Chromecast and Wear OS.

## License

[MIT](LICENSE). Fonts: Bricolage Grotesque, SIL Open Font License
([docs/licenses](docs/licenses)).
