# Sonora KMP — Port Specification

Source of truth for porting Sonora (Flutter, `/Users/yurtemre/Code/antigravity/kind-salk`, read-only, v1.28.1) to
native Kotlin. Audits live in `docs/audit/` (`data.md`, `playback.md`, `ui.md`, `settings.md`, `strings.tsv`);
visual identity in `docs/DESIGN.md`. This spec states **what** to build and **how to verify it**; audit sections
(e.g. "audit/playback.md §8") hold the long-form details and must be read by the implementer of each feature.
Execution plan: `docs/TASKS.md`.

Conventions: `S/` = `shared/src/commonMain/kotlin/de/yurtemre/sonora/shared/`, `SA/` = `shared/src/androidMain/...shared/`,
`A/` = `androidApp/src/main/kotlin/de/yurtemre/sonora/`, `AR/` = `androidApp/src/main/res/`.
"Parity" = behave exactly like Flutter. "FIX" = intentional deviation listed in §9.
Lowercasing is always `lowercase(Locale.ROOT)`-equivalent (`lowercase()` in common code); string compare is plain
`String.compareTo` (UTF-16 code units), never `Collator` (audit/data.md conventions).

---

## 1. Overview & scope

| Item | Value |
|---|---|
| Platform | Android only (phone, tablet, foldable). No iOS/Windows/desktop targets. |
| SDK | minSdk 24, targetSdk 37, compileSdk 37, JDK toolchain 17 |
| applicationId | `de.yurtemre.sonorakmp` (release), `de.yurtemre.sonorakmp.dev` (debug, versionName suffix `-dev`, label "Sonora Dev") |
| namespace | app `de.yurtemre.sonora`, shared `de.yurtemre.sonora.shared` |
| Coexistence | Different applicationId → installs side by side with the Flutter app (`de.yurtemre.sonora`). |
| Version | `sonora.versionName` / `sonora.versionCode` in `gradle.properties` (CI overrides versionCode = `git rev-list --count HEAD`). |
| Data migration | **None in place.** Flutter prefs/files are not read. The migration path is: export a backup in the Flutter app (Settings › Backup) → import it in Sonora KMP. Backup format v1 (§5.5) must stay read- and write-compatible with Flutter 1.28.x. |
| Identity | New visual design "Sleeve" (DESIGN.md). Behaviour parity with Flutter unless listed in §9. |
| Out of scope | Streaming, cloud sync, iOS file import, Windows. Tag editing has shipped. Optional online extras (lyrics, artwork) are opt-in and described in §4.4 SET-11 and ROADMAP §3. |

---

## 2. Architecture

### 2.1 Modules & packages

**`:shared`** (KMP, Android target only, package `de.yurtemre.sonora.shared`)

| Source set / package | Contents | Notes |
|---|---|---|
| commonMain `model/` | `Song`, `Playlist`, `AlbumGroup`, `ArtistGroup`, `ReplayGainMode`, `ReplayGainInfo`, `MfxPreset`, `EqPreset`, `EqMode`, `SongActivityView`, `RepeatMode`, `NowPlayingStyle`, `ThemeColorSource`, `ThemeMode`, `AppLocale`, sort enums, `AppSettings` data class | pure data, `@Serializable` where persisted |
| commonMain `library/` | `ArtistParser`, `AlbumGrouper`, `ArtistGrouper`, `LibrarySorter`, `LibrarySearchIndex`, `TitleFormatter`, `DurationFormat`, `ScrollSection`, `SeedColorBuckets` | pure, unit-tested |
| commonMain `queue/` | `QueueState` (immutable) + `QueueEntry(uid, songId)` + operations | pure; no ExoPlayer types |
| commonMain `audio/` | `ReplayGainReader` (ID3v2/FLAC/Ogg/Opus/MP4 over `ByteArray`/`ByteSource`), `ReplayGainMath`, `SpeedPresets`, `EqGains` (mode/BT patch/preset math), `FadeCurve`, `SleepTimerState` (pure reducer) | pure |
| commonMain `lyrics/` | `LyricsParser` (LRC + plain) → `Lyrics(lines, isSynchronized)` (`LyricLine.words` for enhanced LRC) | pure |
| commonMain `playlist/` | `M3uCodec` (encode/decode, matcher) | pure |
| commonMain `stats/` | `ListenSessionTracker` (milestones), `StatsAggregates`, `ActivityView` | pure |
| commonMain `backup/` | `BackupV1` schema (kotlinx.serialization), `BackupCodec` (parse/validate/encode), `SongMatcher` (3-pass), `RestorePlanner` → `RestorePlan`, `BackupError` enum | pure |
| commonMain `update/` | `SemVer`, `GitHubReleasesClient` (Ktor), `Release`/`ReleaseAsset`, `ChecksumParser`, `UpdateChecker`, `UpdateCheckResult` sealed | Ktor engine injected (MockEngine in tests) |
| commonMain `settings/` | `SettingsKeys`, `SettingsRepository` (DataStore `Preferences`), `PlaybackStateStore` | all keys §5.3 |
| commonMain `db/` | Room KMP entities, DAOs, `SonoraDatabase` (`@ConstructedBy`) | bundled SQLite driver |
| commonMain `repo/` | `LibraryRepository`, `PlaylistRepository`, `FavoritesRepository`, `StatsRepository`, `BackupRepository` (+ interfaces for platform pieces: `LibraryScanner`, `FileStore`) | Flows out, suspend in |
| androidMain `scan/` | `MediaStoreScanner`, `DirectoryScanner`, `TagReader` (jaudiotagger + `MediaMetadataRetriever` fallback), `ArtworkCache`, `ArtistImageScanner`, `LyricsLocator`, `SeedColorExtractor` (Palette) | port of `MainActivity.queryMediaStore` |
| androidMain `platform/` | Room builder, DataStore factory, `AndroidFileStore`, folder-path ↔ tree-URI conversion | |
| androidMain `di/` | Koin `sharedModule` | |

**`:androidApp`** (package `de.yurtemre.sonora`)

| Package | Contents |
|---|---|
| `di/` | `AppModule` aggregating feature modules |
| `playback/` | `SonoraPlaybackService : MediaLibraryService`; `PlayerFactory` (ExoPlayer, audio attributes, wake mode); `SonoraForwardingPlayer` (fades, volume = user × fade × ReplayGain, repeat-one next/prev semantics, completed-state play); `QueueController` (shared `QueueState` ⇄ ExoPlayer window); `AudioEffects` (Equalizer on audio session id, speed/pitch); `AudioFocusController` (pause-on-duck); `NoisyAndReconnectHandler`; `SleepTimer` + `SleepTimerNotifier`; `PlaybackConnection` (UI-side `MediaController` + StateFlows); `PositionTicker`; `ListenStatsRecorder` |
| `widget/` | `NowPlayingWidgetProvider` (RemoteViews, small + large), `WidgetStateStore`, `WidgetRenderer` |
| `update/` | `ApkDownloader` (progress, cancel), `Sha256Verifier`, `PackageInstallerHelper` (session install + result receiver), `InstallPermissionHelper`, `UpdateViewModel` |
| `ui/theme/` | `SonoraTheme` (Sleeve, MaterialKolor, AMOLED, color sources), `Type.kt`, `Shapes.kt`, `Motion.kt` |
| `ui/components/` | AlbumArt, ArtistAvatar, SongRow, PulseButton, WavySeekBar, MiniPlayer, FastScroller, MarqueeText, EmptyState, ConfirmDialog, TintedBackdrop, Visualizer, Vinyl, MultiSelectBar, SectionHeader |
| `ui/navigation/` | `Destinations.kt` (`@Serializable` NavKeys), `SonoraNavHost` (Navigation 3 `NavDisplay`), `AdaptiveScaffold` (ShortNavigationBar / NavigationRail / WideNavigationRail), `NowPlayingOverlay` (expand/collapse + predictive back) |
| `ui/screens/<feature>/` | `<Feature>Screen.kt` + `<Feature>ViewModel.kt` + `<Feature>Module.kt` (Koin) per feature: `gate`, `onboarding`, `home`, `nowplaying`, `album`, `artist`, `playlist`, `favorites`, `recent`, `stats`, `settings`, `changelog`, `licenses`, `debug` |
| root | `MainActivity` (AppCompatActivity, single activity), `SonoraApplication` (Koin start, Coil ImageLoader) |

Rules:
- `:shared` never returns user-visible strings: it returns enums/sealed results/numbers; the app maps them to
  `R.string`/`R.plurals`.
- UI never talks to ExoPlayer directly: `PlaybackConnection` (MediaController + custom `SessionCommand`s) exposes
  `StateFlow<PlayerUiState>`; queue mutations are custom commands handled by `QueueController` in the service.
- One `SonoraDatabase`, one DataStore (`sonora_settings`), both singletons in Koin; the service and UI share them.

### 2.2 Libraries (from `gradle/libs.versions.toml`)

Media3 1.11.1 (exoplayer, session, common) · Room 2.8.5 KMP + `sqlite-bundled` 2.7.1 · DataStore 1.3.0 · Koin 4.2.2
(BOM) · Ktor 3.6.1 (OkHttp engine on Android, MockEngine in tests) · Coil 3.6.3 · kotlinx.serialization 1.12.0 ·
coroutines 1.11.0 · jaudiotagger 3.0.1 · MaterialKolor 5.0.1 (`com.materialkolor:material-kolor`, already in the
catalog and `androidApp` deps) · Navigation 3 1.2.1 + `lifecycle-viewmodel-navigation3` · Material3 **1.5.0-rc01**
(expressive APIs; 1.4.0 stable keeps them internal) · material3-adaptive 1.3.0 · Palette 1.1.0 · DocumentFile 1.1.0 ·
reorderable 3.1.0 · AppCompat 1.8.0 (per-app locales) · core-splashscreen.
To add (pin an exact version ≥ 2 weeks old): a Compose Markdown renderer
(`com.mikepenz:multiplatform-markdown-renderer-m3`) and AboutLibraries (`com.mikepenz.aboutlibraries` plugin + compose
UI) for the licenses screen. Tests: JUnit4, kotlin-test, Turbine, Robolectric 4.17, Compose ui-test, ktor-client-mock.

---

## 3. Flutter → Kotlin mapping

### 3.1 pubspec dependencies

| Flutter | Role | Replacement |
|---|---|---|
| just_audio 0.10.6 (+ platform_interface, windows) | player | Media3 ExoPlayer + `SonoraForwardingPlayer` |
| audio_service 0.18.19 (+ audio_service_win) | MediaSession, FGS, notification, browse | Media3 `MediaLibraryService` + `DefaultMediaNotificationProvider` + `MediaLibrarySession.Callback` |
| audio_session 0.2.x | focus, attributes, noisy | `AudioAttributes(USAGE_MEDIA, MUSIC)`, `handleAudioFocus`, `AudioFocusController`, `setHandleAudioBecomingNoisy` |
| audio_tags_lofty (Rust FFI) | tag read | jaudiotagger (+ `MediaMetadataRetriever` fallback) in `TagReader` |
| flutter_local_notifications 23 | sleep-timer notification | `NotificationCompat` + `NotificationChannel` in `SleepTimerNotifier` |
| file_picker 13 | folder pick, m3u/json/image pick, save backup | `ActivityResultContracts.OpenDocumentTree` / `OpenDocument` / `CreateDocument("application/json")` / `PickVisualMedia` |
| permission_handler 13 | runtime permissions | `ActivityResultContracts.RequestMultiplePermissions` + `ContextCompat.checkSelfPermission` |
| shared_preferences 2.5 | settings | DataStore Preferences (`SettingsRepository`) + Room for collections |
| path_provider | dirs | `Context.filesDir` / `cacheDir` |
| go_router 18 | routing | Navigation 3 back stack (§6) |
| animations 3 | shared axis | Compose `AnimatedContent` + `MotionScheme.expressive()`, `SharedTransitionLayout` |
| material_ui, cupertino_icons | widgets/icons | Compose Material3 1.5 expressive + material-icons-extended |
| flutter_localizations, intl | l10n, plurals, dates | `strings.xml`/`plurals`, `values-ja`, `java.text.DateFormat`/`android.text.format.DateFormat` |
| flutter_markdown_plus | changelog | Compose Markdown renderer (to add) |
| http 1.6 | GitHub API, APK download | Ktor (OkHttp engine) |
| flutter_launcher_icons | icons | existing `mipmap`/`drawable-*` launcher assets |
| fake_async, flutter_test, flutter_lints | tests/lint | kotlinx-coroutines-test (virtual time), JUnit/Robolectric/Compose test, Android lint |

### 3.2 MethodChannels & Dart services

| Channel / method | Replacement |
|---|---|
| `de.yurtemre.sonora/volume` `ensureMediaVolume` | `AudioManager` call in `SonoraApplication`/service start (PLAY-28) |
| … `getMediaVolume` | dropped (unused) |
| … `getAndroidSdk` | `Build.VERSION.SDK_INT` |
| … `getDeviceAbi` | dropped (universal APK, §7) |
| … `installApk` | `PackageInstallerHelper` session install (§7) |
| … `openUrl` | `Intent.ACTION_VIEW` helper (`UrlOpener`) |
| … `getPackageInfo` | `BuildConfig.VERSION_NAME/VERSION_CODE`, `isDevBuild = BuildConfig.DEBUG || APPLICATION_ID.endsWith(".dev")` |
| … `shareFiles` | `ShareHelper` (FileProvider `${applicationId}.fileprovider`, SEND / SEND_MULTIPLE, chooser) |
| … `stopForegroundService` | dropped (Media3 manages FGS) |
| `de.yurtemre.sonora/mediastore` `scanMediaStore` | `MediaStoreScanner` (androidMain) |
| … `scanFile` | dropped (no caller) |
| … `openFileFolder` | `FolderOpener` (reduced strategy list, §9 D-31) |
| … `getDynamicWallpaperColor` | `dynamicLight/DarkColorScheme` (System source) |
| … `cropAndResizeImage` | `PlaylistCoverProcessor` (512 px, JPEG q85, center crop) |
| `de.yurtemre.sonora/home_widget` `update` | direct call from service `Player.Listener` → `NowPlayingWidgetProvider.update(state)` |
| Dart `MusicScanner`, `scanner_*` | `LibraryRepository` + androidMain `scan/` |
| `LibrarySearchIndex` | `library/LibrarySearchIndex` |
| `BackupService` | `backup/` + `BackupRepository` |
| `StatsService` | `stats/` + `StatsRepository` |
| `ThumbnailStore`, `ImagePreflightService`, image cache caps | Coil 3 memory+disk cache (`size` hints 128/512/800 px), no custom thumbnail files |
| `ColorExtractor` | `SeedColorExtractor` (Palette, DESIGN §1) |
| `LyricsService` | `LyricsLocator` + `LyricsParser` |
| `ReplayGainReader` | `audio/ReplayGainReader` (1:1 port) |
| `PermissionService` | `PermissionsController` (gate + onboarding) |
| `UpdateService` | `update/` (§7) |
| `PositionTicker` | `PositionTicker` Flow |
| `SleepTimerNotificationService` | `SleepTimerNotifier` |
| `VolumeService`, `NativeBridge` | small Android helpers (above) |
| `SettingsProvider`, `ThemeProvider`, `PlayerProvider` | `SettingsRepository` + ViewModels + `PlaybackConnection` |

### 3.3 Native Android components

| Flutter Android component | Replacement |
|---|---|
| `MainActivity : AudioServiceActivity` (singleTop, edge-to-edge) | `MainActivity : AppCompatActivity`, `singleTop`, `enableEdgeToEdge()`, splash screen API |
| `com.ryanheise.audioservice.AudioService` (+ `MediaBrowserService` filter) | `SonoraPlaybackService` exported, filters `androidx.media3.session.MediaLibraryService` + `android.media.browse.MediaBrowserService`, `foregroundServiceType="mediaPlayback"` |
| `com.ryanheise.audioservice.MediaButtonReceiver` | `androidx.media3.session.MediaButtonReceiver` |
| `NowPlayingWidgetProvider` + `NowPlayingWidget.kt` + layouts/colors/dimens | `widget/` port (WID-*) |
| flutter_local_notifications boot/scheduled receivers | dropped (no scheduled notifications) |
| FileProvider `${applicationId}.fileprovider` (external/cache/files/root) | FileProvider with `cache-path` (updates, share) + `files-path`; no root-path |
| `automotive_app_desc.xml` + meta-data `com.google.android.gms.car.application` | dropped (D-52) |
| `<queries>` for 17 file managers | reduced (§9 D-31) |
| `LaunchTheme`/`NormalTheme` | `Theme.Sonora` + `Theme.SplashScreen` |
| Permissions: READ_MEDIA_AUDIO, READ_EXTERNAL_STORAGE, MANAGE_EXTERNAL_STORAGE (Android 11+) + WRITE_EXTERNAL_STORAGE (API 24-29) for the folder file actions only (D-103), POST_NOTIFICATIONS, FOREGROUND_SERVICE(_MEDIA_PLAYBACK), WAKE_LOCK, INTERNET, REQUEST_INSTALL_PACKAGES, RECEIVE_BOOT_COMPLETED + USE_FULL_SCREEN_INTENT (wake-up alarm, D-101; no exact-alarm permission), BLUETOOTH_CONNECT (API 31+, runtime, only on "Show Bluetooth details", D-106) | same minus READ_MEDIA_IMAGES (artist images via the SAF folder, D-55); `READ_EXTERNAL_STORAGE maxSdkVersion=32`; `WRITE_EXTERNAL_STORAGE maxSdkVersion=29`; `MANAGE_EXTERNAL_STORAGE` with a targeted `tools:ignore="ScopedStorage,AllFilesAccess"` (owner approved, D-103); no cleartext traffic |

---

## 4. Features & acceptance criteria

Format: **ID — feature**: behaviour (constants) → ✅ acceptance. "audit/x §n" = mandatory detail reference.

### 4.1 Library (LIB)

| ID | Feature & behaviour | Acceptance |
|---|---|---|
| LIB-01 | **Folder selection.** `OpenDocumentTree`; persist URI permission; convert tree URI to filesystem path (`primary:Music` → `/storage/emulated/0/Music`, `<uuid>:x` → `/storage/<uuid>/x`); store `scan_folder_path` + `scan_folder_uri`. `null` = not configured. | Picking Music folder stores `/storage/emulated/0/Music`; permission survives reboot. |
| LIB-02 | **Permissions.** API ≥ 33: `READ_MEDIA_AUDIO` (required; no `READ_MEDIA_IMAGES`, D-55); < 33: `READ_EXTERNAL_STORAGE`; then `POST_NOTIFICATIONS` (33+, best-effort). Result = audio granted. audit/data §2.1. | Denying audio routes to permission gate. |
| LIB-03 | **MediaStore scan.** Query/selection/variants/escaping/fallback titles exactly as audit/data §2.3 (`IS_MUSIC != 0`, `/sdcard`⇄`/storage/emulated/0`, case-insensitive prefix recheck, `<unknown>`; missing artist/album are stored empty, FIX D8: the UI shows localized "Unknown artist/album" and `Placeholders` treats empty, null and the legacy English literals as unknown). `Song.id = _ID`. MediaStore leaves `discNumber/genre/bitrate/sampleRate` null, `trackNumber` raw (disc×1000+track). | Instrumented/robolectric fake cursor → expected `Song` list; LIKE escaping of `%`/`_` in folder names. |
| LIB-04 | **Incremental sync.** Unchanged rule (path match ∧ mtime ∧ size ∧ (art null ∨ same art)) keeps cached row; else re-create carrying favorites/seed color by path; dropped files removed. Missing folder → return cache untouched. Empty MediaStore → directory scan. Any exception → cache returned (FIX D-19). Writes `last_sync_timestamp`, `last_sync_duration_ms`; clears `postpone_sync_until` on every successful sync. Cache = Room `songs` (transaction). | Unit test with fake scanner: unchanged song keeps object fields; unmounted folder keeps rows; exception keeps rows. |
| LIB-05 | **Album art cache.** `cacheDir/album_art/art_album_<albumId>.jpg`, `.none` marker, `.tmp` + rename; API ≥ 29 `loadThumbnail(720×720)` JPEG q90, else albumart URI copy; FNF/empty → marker; other error → retry; cold cache: pool `clamp(cores,1,4)`, ≤ 5 min; warm: background extraction, **rows patched in DB when done** (FIX D-20); prune `^art_album_(\d+)\.(jpg|none|jpg\.tmp)$` not in result. audit/data §2.3. | First scan yields art paths; second scan of album without art does not retry (marker); art appears without second sync. |
| LIB-06 | **Directory scan fallback.** Walk via `DocumentFile` tree (or `File` when readable); audio extensions `mp3 m4a mp4 aac flac ogg opus wav wma amr 3gp ts mkv mid midi aif aiff aifc`; `cover.{jpg,png,webp}` per dir; tags via `TagReader` (title, artist→albumArtist fallback, album, track, disc, genre, year, duration, bitrate, sample rate, format, embedded picture); fallbacks & track-from-filename regex `^(\d+)\s*[-_.]?\s*` per audit/data §2.4. Ids: existing by path else `max+1`. Embedded art → `filesDir/embedded_art/<songId>.jpg` (overwritten; orphans deleted) (FIX D-21). | Fixture tree: `<root>/Some Artist/Album/Nested Song.mp3` → artist "Some Artist"; `<root>/Flat Song.mp3` → Unknown Artist. |
| LIB-07 | **Artist images.** Single algorithm: walk from song dir up to scan root; per individual artist (LIB-09) match `artist.{jpg,png,webp,jpeg}` then `<artistLower>.{…}`, else dir name equals artist (case-insensitive) → first image; no "any image" fallback. Stored in Room `artist_images` only (FIX D-22). Used iff `prefer_local_artist_images`. | Folder `Queen/artist.jpg` → Queen avatar; album `cover.jpg` never becomes artist image. |
| LIB-08 | **ReplayGain fill.** Songs with `rgScanned=false` read on `Dispatchers.IO` fan-out 4; IO failure → stay unscanned (retry next sync); success/no tags → scanned. Reader: audit/data §9.1 (1:1 port, never throws, 16 KiB block cache, R128 Opus rule, gain range ±60 dB, peak (0,10]). | Reader unit tests for ID3v2.3/2.4 TXXX, FLAC, Ogg Vorbis, Opus R128 (`raw/256+5`), MP4 `----`. |
| LIB-09 | **Artist parsing.** Regex `[,;/&\\]|\s+(?:feat\.?|ft\.?|featuring|vs\.?|with|[xX\+])\s+` (case-insensitive), bracket strip, case-insensitive dedupe keeping first, empty → `["Unknown Artist"]`. FIX D-56: `/ & x + with vs feat ft featuring` split only with whitespace around them, so `AC/DC` and `Simon&Garfunkel` stay whole; `,` `;` `\` split anywhere. These are the default delimiters of `ArtistSplitRules`; Settings > Library lets people edit the delimiter list and add never-split names, and `GenreGrouper` can split genre tags (`;` `/` `,`, off by default), all at grouping time. audit/data §5.1. | `"Drake feat. Future & Young Thug"` → 3 names; `""` → Unknown Artist. |
| LIB-10 | **Album grouping.** Bucket by trimmed lowercase album name; unknown bucket rule; common-artist intersection → majority (> n/2) → split by primary; in-group order disc(null→1), track(null→0), both-zero → path, else titleLower; groups by nameLower stable. audit/data §5.2. | "808" Ufo361 test and "Greatest Hits" Queen/GnR test pass. |
| LIB-11 | **Artist grouping.** One group per individual artist (lower key, first spelling), songs & albums membership, `localImagePath`. audit/data §5.3. | Song "A & B" appears under A and B. |
| LIB-12 | **Sorting.** Songs `title/artist/duration/recent/plays` (+id tie-break, descending negates whole compare incl. tie-breaks; `plays` = activity view); albums `name/artist/tracks/recent`; artists `name/albums/songs` (**`songs` implemented**, FIX D-23); playlists `name/songs` (existing ids, tie → name); favorites `name/duration/date`. Selecting `plays` forces descending; leaving it → ascending. audit/data §5.4. | Table-driven sorter tests per option & direction. |
| LIB-13 | **Search.** Songs: all whitespace terms of `query.trim().lowercase()` substring-match title/artist/album (AND), then sorted; albums: whole query in name/artist; artists/playlists: in name. No folding. Shared query across Home tabs. audit/data §6. | `"eagles calif"` → Hotel California; `"opera"` matches album; non-match → empty. |
| LIB-14 | **Display title.** `filter_title_features` removes bracketed feat; `filter_title_artist` removes `— – -` suffix then prefix artist (case-sensitive, escaped); empty → fallback. Used in UI, notification, Auto; raw title for search/sort/M3U. audit/data §10.1. | `"Cosmos - Starlight (feat. Stellar)"`/`Cosmos`, both on → `Starlight`. |
| LIB-15 | **Durations.** Song `m:ss` (minutes unbounded); total `"Xd Yh Zm Ws"` rule, minutes always shown when hours are present (FIX D-60) returned as `DurationParts` and rendered with localized unit strings; seek bar `h:mm:ss` when ≥ 1 h (FIX D-05). | `3605 s` → `1h 0m 5s`; 90 s → `1m 30s`. |
| LIB-16 | **Playlists.** Create (id = epoch-ms string, bumped +1 while colliding — FIX D-24), delete, rename, description (null clears), cover set/remove (old file deleted), add songs (dedupe, append), remove songs (all occurrences), reorder (optimistic), save queue as playlist (no dedupe). Ids not in library are kept in storage, hidden in UI. Legacy built-in id `favorites` never created. audit/data §4.1. | DAO tests: add dedupes, remove removes duplicates, reorder persists order. |
| LIB-17 | **Playlist cover.** `PickVisualMedia` → center-crop square, downscale to ≤ 512 px, JPEG q85 → `filesDir/playlist_covers/<id>.jpg`; Coil cache key invalidated. | Non-square 2000×1000 image → 512×512 file. |
| LIB-18 | **M3U export.** `#EXTM3U` + `#EXTINF:<floor sec>,<artist> - <raw title>` + absolute path, `\n`, UTF-8; missing songs skipped; file `cacheDir/share/<sanitized name>.m3u` (`[\\/:*?"<>|]`→`_`) → share sheet with text `exported_playlist`. Failure → `failed_to_export`. | Encoded output equals fixture; name `a/b` → `a_b.m3u`. |
| LIB-19 | **M3U import.** `.m3u`/`.m3u8` only; skip blank/`#`; match: exact path → else case-insensitive equal file name (URL-decoded) → first in library order (FIX D-25: no suffix match); duplicates kept; name = file name minus `\.m3u8?$`; description = string resource `imported_from_m3u` stored as text at creation; zero matches → nothing + snackbar `import_m3u_no_matches` (FIX). | `a.mp3` no longer matches `ba.mp3`. |
| LIB-20 | **Favorites.** Songs: Room `favorite_songs(songId, filePath, favoritedAtMs)`; toggle sets now / removes; bulk set uses one `now`. On resync, favorites whose id vanished are re-linked by `filePath` (FIX D-26). Albums: key `"<nameLower>|||<artistLower>"`; artists: `nameLower`; both with ms date. | Rescan that changes MediaStore id keeps favorite via path. |
| LIB-21 | **Sync reminder.** Show banner iff library non-empty ∧ `last_sync_timestamp` set ∧ `< now − 30 d` ∧ `now ≥ postpone_sync_until`; computed at startup; postpone = now + 30 d. | Clock-injected test of all 4 conditions. |
| LIB-22 | **Seed colors.** Per-song seed from artwork via Palette (vibrant → dominant), cached in `songs.seed_color`; failures → `colorless_artwork_paths`; background pass 3 s after library load, 100 ms between images, batch DB write. Custom accent swatches: Cobalt first, then album-art seeds bucketed (sat < .15 ∨ L < .15 ∨ L > .85 → neutral, else 30° hue sector; first per bucket). audit/settings §9.3–9.4. | Red PNG → red-ish seed; transparent PNG → colorless set; bucket function unit-tested. |
| LIB-23 | **Library refresh while playing.** Queue entries keep order; song objects swapped by `filePath`; current item metadata & ReplayGain refreshed. Nothing playing + first load → PLAY-24 restore. | Rescan during playback does not interrupt audio; changed gain applied. |
| LIB-24 | **Lyrics.** Sidecar `<path-no-ext>.lrc` else `.txt` (exact case). LRC regex `\[(\d+):(\d+)(?:\.(\d+))?\]`; fraction = decimal fraction (`.5`=500 ms, `.05`=50 ms, `.123`=123 ms — FIX D-27); `[offset:±ms]` applied (FIX); multi-stamp lines duplicated; empty timed text dropped; sorted stable. Enhanced LRC `<mm:ss.xx>` word stamps on single-stamp lines are kept as `LyricLine.words` (texts concatenate to the line; start times non-decreasing); the synced view colours sung words and fades the current one (snaps under reduce-motion); no stamps → line-level. Plain: non-empty lines minus `^\[(ti|ar|al|by|offset|re|ve|length):`. audit/data §8. | Parser tests: synced, multi-stamp, plain with `[Verse 1]`, offset. |
| LIB-25 | **Embedded synced lyrics (ID3 `SYLT`).** `SyltReader` (commonMain, pure, never throws) reads `SYLT` frames from an MP3's ID3v2.3/2.4 header with its own frame reader (jaudiotagger does not expose them), same approach as `ChapterReader`: all four text encodings (Latin-1, UTF-16 with/without BOM, UTF-16BE, UTF-8), tag/frame unsynchronisation, grouping and data-length flags; compressed or encrypted frames skipped. Only the millisecond timestamp format is supported; MPEG-frame timestamps are ignored (null). Each entry is one `LyricLine`; entries are trimmed, empty ones dropped, sorted by time. A frame with content type 1 (lyrics) wins over other types. Lookup order (D-105): sidecar `.lrc`/`.txt`, then embedded `SYLT`, then the embedded text tag (USLT/Vorbis/MP4), then a fetched LRCLIB copy. | `SyltReaderTest`: fixture bytes per encoding, v2.3/v2.4, MPEG-frame format ignored, unsynchronised frame, compressed frame, malformed. |
| LIB-26 | **Tempo and energy analysis (D-108, roadmap rank 54).** The loudness scan's single decode pass (`LoudnessScanRunner`, `PcmDecoder`) also feeds `TrackAnalyzer` (`shared/audio/analysis`, pure): mono, decimated to about 22 kHz, Hann 1024-sample frames every 512 through the visualizer's `Fft`, onset strength = log-compressed spectral flux; `TempoEstimator` takes the strongest autocorrelation of that envelope between 60 and 180 BPM (peaks inside 80..160 preferred, a peak below 80 is doubled when the double tempo is at least 0.7 as strong) with a confidence 0..1 (below 0.2 the song is stored without a tempo; under 10 s of audio gives none). Energy 0..1 = 0.40 RMS level (-32..-8 dBFS) + 0.35 mean spectral flux + 0.25 mean spectral centroid (500..4000 Hz). Per song only the missing parts run (loudness: untagged and never measured; analysis: never analysed), so a song is decoded once; tagged songs are decoded for the analysis alone. Stored in `songs.bpm`, `bpm_confidence`, `energy`, `analysis_state` (0 never, 1 done, 2 failed). Same constraints and 8-minute runs as the loudness scan. Never written to the file. |

### 4.2 Playback (PLAY)

| ID | Feature & behaviour | Acceptance |
|---|---|---|
| PLAY-01 | **Service & items.** `SonoraPlaybackService : MediaLibraryService`; MediaItem: `mediaId = "q:<uid>"` for queue items (`song:<id>` for browse), URI `file://` path (content URI `MediaStore.Audio.Media` by id preferred when id from MediaStore), metadata displayTitle/artist/album/duration, artwork as embedded bitmap/`artworkData`, extras `songId`, ReplayGain (`rg_*`). | Notification and lock screen show title/art. |
| PLAY-02 | **Load & play.** `playSong(song, list, playlistId?)`: request token, queue = copy, start at first index with that id (else 0), position 0, faded play; stale requests abort silently; `playlistId` stored for stats. | Rapid taps on 3 songs → only last plays. |
| PLAY-03 | **Shuffle.** On: history + current unchanged, upcoming shuffled (Fisher–Yates, injectable `Random`), no interruption, stat `shuffleSessionStarts++`. Off: restore original order at current song (by entry uid), **live position**, no audible reload when possible (FIX D-11). `quickShuffle(list)`: shuffled copy, original = list, shuffled=true, stat++. Original-queue bookkeeping: add → append both; play-next → after current in original; remove → that entry (FIX D-03); reorder → original unchanged (parity). audit/playback §2.4. | QueueState tests: history preserved, unshuffle returns to original order with current kept. |
| PLAY-04 | **Repeat.** Cycle off → all → one → off; persisted in settings `repeat_mode` (FIX D-62). ONE: next/previous restart current (seek 0) via ForwardingPlayer. ALL: wraps to logical index 0 (FIX D-12). OFF at end: completed; play/pause on completed restarts at index 0. | Unit test on ForwardingPlayer/QueueState rules. |
| PLAY-05 | **Play next / add to queue.** Insert after the current song and after earlier play-next items still ahead (FIFO, FIX D-61); add → append; duplicates allowed; batch variants with snackbar counts. | Two play-next calls → they play in the order added. |
| PLAY-06 | **Remove / reorder.** Remove by entry uid; removing current advances to following item; index bookkeeping per audit/playback §2.7; reorder uses `moveMediaItem` (no restart, FIX D-13); window reload only if outside window and never restarts current. | Remove current while playing → next starts; reorder doesn't reset position. |
| PLAY-07 | **Skip/seek.** Next: skip stat if not last; last item + repeat off → seek 0 (parity). Previous: position **> 3 s** → seek 0 (+ restart stat) else previous item. Seek < 3 s from > 3 s → restart stat. `skipToQueueItem(i)` keeps play state. Controller-originated (notification/BT/Auto/widget) skips record **no** stats (parity). | Stats recorder tests. |
| PLAY-08 | **Window & gapless.** `QueueController` keeps ExoPlayer timeline = window `[start-10, start+30)`; slide forward +20 when < 10 after, backward +15 when < 5 before; never trims; edits mirrored; repeat-all appends from logical start when window reaches logical end (gapless wrap). ReplayGain applied on `onMediaItemTransition` before metadata broadcast; decode/IO error → skip to the next playable item, stop only if the whole window fails; UI notified (FIX D-63). audit/playback §2.2, §2.9. | 10 000-item queue loads < 1 s; transition across slide boundary is gapless and updates current item + gain. |
| PLAY-09 | **Transport fades.** 400 ms, 20 linear steps (20 ms) from current volume; play: volume 0 → restore; pause: ramp to 0 → pause → restore; token-cancelled reversal; restores exactly the pre-fade user volume (FIX D-58). Immediate (no fade): noisy, sleep-timer song boundary, focus loss, stop/skip/seek. All entry points (UI, notification, BT, widget, Auto) go through `SonoraForwardingPlayer.play/pause`. audit/playback §4. | Virtual-time test of ramp values and reversal. |
| PLAY-10 | **ReplayGain volume.** Mode off/track/album (`replay_gain_mode`); gain fallback album⇄track; peak = trackPeak ?: albumPeak; `m = 10^(g/20)`, clip guard `m*peak>1 → 1/peak`; player volume = `clamp(user × fade, 0, 1)`; `m` and the user preamp are applied by the audio chain's gain stage (D-81). audit/data §9.2. | −6 dB → ×0.501; vol 0.5 → 0.2506; off → unchanged. |
| PLAY-11 | **User volume.** In-app gain 0..1 rounded to 2 decimals, persisted `volume` (1.0); NP volume chip shows %. | Persisted across restart. |
| PLAY-12 | **Custom speed.** Clamp [0.5, 2.0], slider stops `0.5,1.0,1.25,1.5,2.0`, pitch 1.0, persisted `speed`; disabled while preset active. | |
| PLAY-13 | **MFX presets.** 14 presets (audit/playback §5.2 table) speed = pitch via `PlaybackParameters`; `normal` = none; re-applied per track; effective duration `round(ms/speed)`. Persist `mfx_preset_name`. | Nightcore → speed & pitch 1.30. |
| PLAY-14 | **EQ modes.** `Equalizer(0, audioSessionId)` recreated on session-id change; precedence lofi > warmth > bass_boost > custom > off; lofi/warmth/bass mutually exclusive; gains per mode & BT patch exactly audit/playback §5.3 table (relative to device min/max mB); errors swallowed (EQ unsupported → controls disabled). | `EqGains` tests: ±15 dB → bass 12/6, warmth ±7.5 vs +4.5/−3.75, lofi −15 vs −8.25. |
| PLAY-15 | **Custom EQ.** Switch on → apply current gains; **off → only disables custom EQ** (FIX D-02); presets Flat/Pop/Rock/Jazz/Classical 5 fractions mapped `floor(i/N*5).clamp(0,4)`, gain = `f≥0 ? f*max : −f*min`; vertical sliders commit on drag end; labels `"{f/1000}k"`/`"{f}"`. Persist `mfx_isCustomEqEnabled`, `mfx_customEqGains`. | Preset mapping test for N=5 and N=10. |
| PLAY-15b | **Parametric EQ processor.** `ParametricEqProcessor` (Media3 `BaseAudioProcessor`, registered in `AudioChain.shared` in `SonoraApplication.onCreate`, before any player exists): linear preamp, then up to 10 RBJ biquads (peaking/low shelf/high shelf) per channel, PCM_16BIT and PCM_FLOAT in and out, coefficients designed on the processing thread for the stream sample rate, profile swapped via a volatile snapshot (state kept while the filter count is unchanged). Flat profile (no preamp, all gains 0) ⇒ `isActive=false`, so ExoPlayer skips it; activity is read when the sink is configured, so flat ⇄ non-flat applies from the next track. `EqMode.Parametric` outranks every audiofx mode (`EqGains.mode(..., parametric)`): when on, `AudioEffects` sets the platform Equalizer `enabled=false` so the two never stack. Persist `parametric_eq_enabled`, `parametric_eq_profile` (AutoEQ text). | `ParametricEqProcessorTest`: 1 kHz sine through PK +6 dB ⇒ +6 dB ±0.1 (16-bit and float), flat inactive, per-channel state, live profile swap. |
| PLAY-15c | **Headphone crossfeed.** `CrossfeedProcessor` (Media3 `BaseAudioProcessor`, registered in `AudioChain.shared` after the parametric EQ, so the order is gain, EQ, crossfeed): Bauer-style, `outL = (L + c*lowpass(R)) / (1 + c)` and mirrored, one-pole low-pass at 700 Hz, crossfeed level 9.5 / 6 / 4.5 dB for Low / Medium / High (`CrossfeedMath`, `CrossfeedFilter` in shared). Stereo only; PCM_16BIT and PCM_FLOAT in and out; inactive (skipped, never an error) when off, not stereo or another encoding. Activity is read when the sink is configured, so Off ⇄ on applies from the next track; a change between strengths applies from the next buffer. `CrossfeedController` (playback service) applies the setting and, with "headphones only" (default on), switches it off unless `AudioManager.getDevices(GET_DEVICES_OUTPUTS)` lists a wired/USB/Bluetooth A2DP/BLE/hearing-aid output, refreshed by `AudioDeviceCallback`. Persist `crossfeed_strength`, `crossfeed_headphones_only`. | `CrossfeedMathTest` (mono bass level kept, panned bass leaks, treble barely, strengths ordered), `CrossfeedProcessorTest` (inactive cases, 16-bit and float leak). |
| PLAY-16 | **Reset all effects.** Preset none, toggles off, custom EQ off (gains kept), speed 1.0. | |
| PLAY-17 | **Audio focus.** `pause_on_duck=false` → Media3 focus handling (system ducks). `true` → `AudioFocusController` with `willPauseWhenDucked`: pause immediately on transient loss/duck, resume on gain if it paused; permanent loss → pause. Toggle applies immediately. | Robolectric `ShadowAudioManager` focus change test. |
| PLAY-18 | **Becoming noisy.** Honour `pause_on_disconnect` (default true): pause immediately and set `wasPlayingBeforeDisconnect`; if false keep playing (FIX D-06). | |
| PLAY-19 | **Resume on connect.** `resume_on_connect` (false): `AudioDeviceCallback.onAudioDevicesAdded` with any output not builtin speaker/earpiece ∧ flag set ∧ not playing → faded play, clear flag. | |
| PLAY-20 | **Task removed.** `keep_playing_on_close=false` → stop player & service, **keep** last-played state; true → keep playing. | Swipe app from recents with setting off → playback stops; next launch restores. |
| PLAY-21 | **Close player.** Notification close button, notification dismiss, mini-player swipe-down: stop, clear queue + original + playlist context, clear `last_played_*`, widget → nothing playing. Mini-player swipe-down offers Undo snackbar (4 s) restoring queue/index/position paused (FIX D-07). | |
| PLAY-22 | **Media notification.** Channel `playback` ("Playback"), small icon monochrome; buttons prev/play-pause/next; custom buttons (media button preferences): timer inactive → `close_player`; timer active → `+1 min`, `End timer` (FIX D-08 ordering); seek bar; tap opens app (NP expanded). Media3 default foreground behaviour (leaves FGS on pause; dismissible when paused → PLAY-21) (D-09). | |
| PLAY-23 | **Media buttons.** PLAY_PAUSE/HEADSETHOOK toggle (faded), NEXT/PREVIOUS (3 s rule), PLAY, PAUSE, STOP, FF/REW ±10 s. Media3 default multi-tap on HEADSETHOOK accepted (D-10). | |
| PLAY-24 | **Persist & restore.** Save `last_played_song_id`, queue ids, original ids, position, shuffled on item change, play/pause change, `ON_STOP` of process lifecycle, and every 15 s while playing (FIX). Restore once on first library load if `restore_last_played_song` ∧ queue empty ∧ id exists: rebuild queues (fallback `[song]`), index of id (else 0), seek saved position, **paused**. audit/data §3.4. | Kill process mid-song → relaunch shows same song at ±15 s, paused. |
| PLAY-25 | **Position ticker.** 200 ms while playing ∧ UI started ∧ subscribed; immediate emit on subscribe/resume; drop backward moves < 1500 ms unless after discontinuity; dedupe equal values. audit/playback §7.1. | Turbine tests for the 6 pinned behaviours. |
| PLAY-26 | **Sleep timer logic.** `SleepTimerState` reducer; 1 s ticks; fade over last `fade` seconds (`orig × rem/fade`), finish-song mode (250 ms poll, pause at song end/id change/user pause; fade by song remaining), finalize = faded pause + restore user volume, queue kept; stop restores pre-fade user volume; extend = `remaining + d` (start new if none); ticks don't recompose whole player state. audit/playback §8.3. | Port pinned tests: extend 5+2=7, restore 0.8 not mid-fade, new timer during stop survives, finish-song no countdown fade. |
| PLAY-27 | **FFmpeg decoder fallback.** `SonoraRenderersFactory` runs extension renderers in mode ON, so Media3's `FfmpegAudioRenderer` is used only when no platform decoder accepts the format (ALAC, AC-3, E-AC-3, DTS, TrueHD; also MP3/AAC/FLAC/Vorbis/Opus as fallback). Natives are LGPL-only FFmpeg 6.0 built by CI (`ffmpeg-natives.yml`), shipped as `libffmpegJNI.so` for arm64-v8a and armeabi-v7a (x86_64 in debug). APE and WavPack are **not** supported (no extractor). Licence text and source link are on the Licenses screen. | CI asserts `lib/arm64-v8a/libffmpegJNI.so` and `lib/armeabi-v7a/libffmpegJNI.so` in the debug APK; ALAC .m4a plays on a device without a platform ALAC decoder (manual). |
| PLAY-27 | **Sleep timer notification.** Channel `sleep_timer` (LOW), id 8888, ongoing, onlyAlertOnce, monochrome icon; title `sleep_timer`, chronometer countdown (`setUsesChronometer`+`setChronometerCountDown` on API 24+) or `sleep_timer_finishing_song`; actions `+1 min`, `End timer` (service PendingIntents, do not open app — D-14). | |
| PLAY-28 | **Ensure media volume.** On service create: STREAM_MUSIC 0 → `max(max/3, 1)`, no UI. | |
| PLAY-29 | **Visualizer source (D-100).** Real spectrum, no RECORD_AUDIO and no microphone: `SpectrumTapProcessor` (Media3 `BaseAudioProcessor`, last in `AudioChain.shared`, after gain, EQ and crossfeed) passes PCM through bit-exact and, only while a visualizer is registered on `SpectrumBus`, feeds a mono downmix to `SpectrumAnalyzer` (commonMain: Hann window, 2048-point FFT, hop 1024 at 44.1/48 kHz (30-60 fps), 32 log-spaced bands 40 Hz-16 kHz, dBFS with +3 dB/octave tilt mapped over -66..0 dB to 0..1, 25 ms attack / 220 ms release). Frames are stamped with the time the audio is due out of the speaker, so the UI shows what is heard now. PCM_16BIT and PCM_FLOAT; other encodings, and offload/passthrough output (no PCM in the app), leave the tap out and the bars rest. Inactive while `show_visualizer` is off (read at sink configure: applies from the next track). | `SpectrumAnalyzerTest`, `SpectrumTapProcessorTest`. |
| PLAY-30 | **Remember position.** Songs at least `remember_position_minutes` long (10 / 20 default / 45, or 0 = never; Settings > Playback > Queue and resume) resume where they were left. The position is kept per song, keyed by file path, in its own file `playback/positions.json` (not the settings DataStore, not the queue file, not in backups), bounded to 200 entries, least recently written dropped first. Saved on pause/stop, when the song is skipped away from or replaced, every 15 s while playing and on service stop (in memory; the file is written after 3 s of quiet or at once on exit). A position within 30 s of the end clears the entry (so does finishing the song); a position under 10 s is not kept and is not resumed from. When the song starts again with the player at its start (not a restored position, not repeat-one, not while mirroring a Jam), the player seeks to the saved position. Pure rules in `ResumeRule` / `RememberedPositions` (commonMain). | Unit tests: threshold, 10 s / 30 s edges, LRU bound and order, JSON round trip; setting snaps to its options. |

### 4.3 UI (UI)

| ID | Feature & behaviour | Acceptance |
|---|---|---|
| UI-01 | **Startup gate.** States Loading → (Onboarding | Permission | Error | Ready). Loading: `LoadingIndicator`; after 15 s show `gate_loading_slow`; 30 s → Error. Error: `gate_error_*` texts, actions Close app (`finishAndRemoveTask`) / Clear data & retry (DataStore + DB wipe, rerun). Permission: `gate_permission_*`, Grant → re-request; permanently denied → open app settings (FIX). Onboarding if `!onboarding_completed` or no folder. audit/ui §0. | Robolectric: fake repo hanging > 30 s → Error screen. |
| UI-02 | **Onboarding.** 3 non-swipeable pages, wordmark, 3 dots, FAB. (1) name field prefilled "User" + description; (2) permissions card with 2 status rows, `configure_permissions` → request → auto-advance when granted; FAB disabled until audio ∧ notifications granted (notifications auto-true < 33); (3) folder picker, `get_started` enabled when folder set. Finish: save name (blank → "User"), `use_greeting_title=true`, `onboarding_completed=true`, save folder, sync, snackbar `folder_configured_imported(n)` / `folder_configured`. audit/ui §10. | UI test: FAB disabled before permissions. |
| UI-03 | **Shell.** `AdaptiveScaffold`: compact `ShortNavigationBar` with 4 library tabs (Songs, Albums, Artists, Playlists); medium `NavigationRail`; expanded `WideNavigationRail` + list-detail. Initial tab = `default_start_page`. Mini player floats 8 dp above bar on every non-gate destination iff current song. | |
| UI-04 | **Home header.** Large top app bar; title greeting (`<12` morning, `<17` afternoon, else evening) with name if `use_greeting_title`, else app name; DEV badge if dev build; actions Recently played, Favorites, Settings (tooltips); 2 dp indeterminate progress while syncing; reselecting active tab scrolls to top. | |
| UI-05 | **Search/filter header.** Pill search field with clear; buttons hidden while focused; per tab: Songs shuffle (filtered); Albums/Artists shuffle all songs of filtered groups; Playlists Import M3U + Create; sort button (highlighted when songs sort = plays); count label (`song_count` + " • " + total duration; album/artist/playlist counts). | |
| UI-06 | **Sort sheet.** Per tab options & direction segments per audit/ui §2.3 (plays → most/least played segments); applies immediately, persists, haptic. | |
| UI-07 | **Fast scroller.** Draggable thumb, fades after 1.5 s idle, section bubble per `ScrollSection` (letter A–Z else `#`; artist letter when sorted by artist; `"{m}m"` duration; play count for plays); haptic on section change. | |
| UI-08 | **Songs tab.** Empty library states (no folder: `set_music_directory` + `choose_folder_subtitle`; folder: `no_music_files_found` + `no_music_files_in_folder_subtitle(folder)`; button configure/change); sync banner (UI-12); no-results state; tap plays filtered list; long-press multi-select; current song highlighted; `listens_count` metadata when sort = plays. | |
| UI-09 | **Albums tab.** Grid 2 cols compact / 3–4 medium+; card art (first song), name, artist, `track_count`; tap → Album; empty/no-match states. | |
| UI-10 | **Artists tab.** Row avatar (local image → first art → placeholder), name, "`album_count` • `song_count`", tap → Artist; empty/no-match. | |
| UI-11 | **Playlists tab.** Empty state with create; rows cover (custom → first song art → generated placeholder), name, `song_count` (existing only); menu: Export M3U, Edit description, Change cover (hint snackbar `choose_square_image`), Remove cover (if any), Rename, Delete (confirm → snackbar `playlist_deleted`). | |
| UI-12 | **Sync banner.** Songs tab only; `sync_library_database` + subtitle; buttons `remind_next_month` (postpone, snackbar `sync_postponed`) and `sync_now` (hide, progress bar, snackbar `synced_x_songs` + `sync_duration_ms`); disabled while syncing. | Port of `sync_prompt_banner_test` (3 cases). |
| UI-13 | **Multi-select.** Long-press enters (haptic); tap toggles; overlay check on art; exit via close/back/action/tab change; bar: close, `selected_count`, select/deselect all; actions Play next, Add to queue, Add to playlist, Favorite/Unfavorite (all-fav → unfavorite), Share (`share_songs_text(n)`), Remove from playlist (playlist detail only); snackbars `batch_*` 2 s. Available on Songs tab, Album, Artist, Playlist, Favorites, Recently played. | Port of `batch_actions_test`. |
| UI-14 | **Song row & menu.** Art 48 dp, displayTitle, artist (• metadata), duration, track chip / playing bars (DESIGN §5.5); menu: Play next, Add to queue, Add to playlist, Remove from playlist (if in playlist), Song info, Favorite toggle (live state). Hidden menu in Related, Up Next, Stats. | |
| UI-15 | **Mini player.** Pill card, progress hairline, art, title, artist, Pulse play/pause (replay icon when completed), next; tap/swipe-up → expand NP; swipe-down → close + Undo (PLAY-21); finger left → next, right → previous (velocity > 100 dp/s) (FIX D-04 naming); shared element to NP. | |
| UI-16 | **Now Playing chrome.** One overlay (§6); top bar: collapse (player view) / back (sub-views); title per view; Up Next: save-as-playlist action; menu: Song info. Background: tinted backdrop (flat `surfaceContainerLow` tinted 12% toward the cover's dominant colour) or real blur (API 31+) when `blurred_backgrounds`; scrim per DESIGN §1. | |
| UI-17 | **Player view.** Artwork area: tap toggles persisted `immersive_mode`; horizontal swipe next/prev; styles `modern` (≈80 % width ≤ 300 dp, immersive full), `vinyl` (rotates 1 turn/12 s while playing; square when lyrics overlay), `minimalist` (55 % ≤ 200 dp, ignores immersive); in-art lyrics overlay. Marquee title (3 s delay, 30 dp/s, 3 s pause), artist (multi → artist picker sheet) • album links (§6 collapse+push), favorite heart w/ pop. Chips: Lyrics (if has lyrics), Playlists, Timer (`stop_in_x(m:ss)` / finishing), MFX (active indicator), Volume %. Seek bar, optional volume slider (100 steps), controls ButtonGroup: shuffle, prev, Pulse, next, repeat (tooltips). Tabs Up Next / Lyrics / Related (disabled + tooltip when n/a; tapping active returns to player). | |
| UI-18 | **Up Next.** Header `queue_n_of_m` + scroll-to-current; list starts at current−1; drag handle reorder; absolute 1-based number (tabular); played rows 35 % alpha; tap non-current → skipToQueueItem; swipe end→start removes **that entry** + snackbar `removed_from_queue` with Undo (FIX D-03); empty `queue_empty`. | |
| UI-19 | **Lyrics.** (LRCLIB: with no lyrics the empty state has *Get lyrics* — one `LrclibClient` request for this song, only on tap, via `OnlineClient` + `OnlineFeature.Lyrics`; off → explains and opens Settings › Online features; hits are saved in app-private `files/lyrics/` (never next to the music), shown with "Lyrics from LRCLIB", never shared or exported; 404 → `/api/search` with duration ±2 s; hits cached 1 year, misses 30 days.) Loading; none → `no_lyrics_found` + `place_lrc_file`; plain: centered scroll; synced: active = last line ≤ position, 64 dp rows, active emphasized (Seaglass), others 40 %, max 2 lines, auto-scroll 300 ms unless user scrolled < 4 s ago, tap line → seek + resume auto-scroll. Shared by tab & overlay. | |
| UI-20 | **Seek bar.** Wavy seek bar (`LinearWavyProgressIndicator`, amplitude 0 paused); tap seeks; drag previews then seeks on release; elapsed / `-remaining`, tabular, `h:mm:ss` ≥ 1 h. | |
| UI-21 | **Related.** `from_this_album` (same album ∧ artist), `more_by_artist(artist)` (same artist, other album); enabled iff either list non-empty (FIX D-15); tap → player view + play with queue = related list (FIX D-16). | |
| UI-22 | **Visualizer.** If `show_visualizer` (default off): 32 rounded bars (primary to tertiary) from the live spectrum, drawn only while the lifecycle is STARTED, music plays, and neither reduce motion nor Battery saver is on (then, and when no frames arrive, a static low profile); hidden from TalkBack. The Appearance preview keeps a demo animation. Not used (later): subtle pulse on the wavy seek bar or mini player. | |
| UI-23 | **Album detail.** Header art, name, artist, `track_count` • total duration; Play, Shuffle, favorite-album heart; tracks (full menu, multi-select). Missing → `album_not_found` state. | |
| UI-24 | **Artist detail.** Avatar (Cookie9Sided), name, albums • songs • duration; Play, Shuffle, favorite-artist; Albums carousel (→ Album route), Songs list. | |
| UI-25 | **Playlist detail.** Header cover, name, description (tap → edit; empty → `your_own_playlist`), count • duration; menu same as UI-11 (Delete: confirm → pop → delete → snackbar); Play/Shuffle with playlist context; reorderable list (`sh.calvin.reorderable`) with handles; swipe remove + `removed_from_playlist` snackbar + Undo; empty state. | Port: handle count == song count. |
| UI-26 | **Favorites.** Sections Artists (carousel), Albums (carousel auto-scrolls 1 dp/50 ms, loops, stops forever on user scroll; disabled with reduce-motion), Songs (count • duration); sort sheet: name/duration/date radio (closes sheet) + ascending switch (default date desc); empty `no_favorites_yet`. | |
| UI-27 | **Recently played.** Shuffle action; `song_count`; groups `today`/`yesterday`/`this_week`/localized "MMMM yyyy"; rows with `listens_count`; tap plays recent list; empty state + `all_songs` → back. | |
| UI-28 | **Song info sheet.** Groups metadata (tap copies, snackbar `copied_to_clipboard`), file (selectable path, Open folder, Copy path, Share file, size B/KB/MB/GB, modified, created (if differs), format), audio properties shown iff any row present (FIX D-17): bitrate, sample rate, RG track/album gain `+x.xx dB`. | Port of song-info test. |
| UI-28a | **Tag editor online lookup.** Below the fields, *Look up on MusicBrainz* (one `MusicBrainzClient.searchRecordings` for this song using the editor's title/artist/album, `GET musicbrainz.org/ws/2/recording?query=…&fmt=json&limit=5`, only on tap; song duration only orders equal scores). Up to 5 candidates (title, artist, album · year); tapping one only PREFILLS title/artist/album/year (and track/disc when known); nothing is written until Save. With a chosen release, *Find cover* reads `coverartarchive.org/release/<mbid>`, shows up to 4 approved front images (250 px thumbnails, one request each, shared 1 req/s budget); tapping one downloads the 500 px image, which is embedded as the front cover together with the tags on Save (no folder.jpg yet). Switch off (`OnlineFeature.MetadataLookup` / `CoverArt`): the section explains and opens Settings › Online features; nothing is sent. Search answers cached 7 days (hits and misses), cover index 90 days / 404 30 days. Credit line `mb_credit`. All via `OnlineClient`. | `MusicBrainzClientTest`: UA, gate off sends nothing, parsing, 404/503, 1 req/s across both hosts. |
| UI-28b | **Removed (D-107).** ListenBrainz scrobbling (shipped in #99) is gone: `OnlineFeature.ListenBrainz`, the *ListenBrainz account* block, the scrobbler, the WorkManager flush worker, the token store and the offline queue; nothing is sent to `api.listenbrainz.org` any more. History of what it was: ~~`OnlineFeature.ListenBrainz` (own switch + global *Online features*, both off by default); with either off nothing is sent or queued. Settings › Online features › *ListenBrainz account*: paste the user token, *Validate and link* (`GET api.listenbrainz.org/1/validate-token`, shows the linked user name), queued count, *Send queued now*, *Disconnect* (deletes token and queue), and the exact list of what is sent. Token: AES-256-GCM with an Android Keystore key in an app-private file (`scrobble/listenbrainz.token`), never in backup/device sync/logs. Sends `playing_now` (after 3 s of playback) and one listen per finished song when duration > 30 s and played ≥ min(50 %, 4 min) (`ListenRule`, from `play_events` end info): `listened_at` (start, s), `artist_name`, `track_name`, `release_name` (omitted if unknown), `additional_info {media_player, submission_client = SonoraKMP, duration_ms}`; no MusicBrainz ids, no listens with unknown artist. Offline queue = one JSON file (`scrobble/listenbrainz_queue.json`, max 5000), flushed by WorkManager (`NetworkType.CONNECTED`, exponential backoff, 15 s batching window) in `import` batches of ≤ 50 (`single` for one). 429/`Retry-After`/`X-RateLimit-Reset-In` honoured, `X-RateLimit-Remaining: 0` pauses before the next batch; 401 marks *needs re-login* (no retries); 400 drops the batch. All via `OnlineClient` (1 req/s limiter). No Last.fm.~~ | `LegacyListenBrainzCleanupTest` (cleanup). ~~`ListenBrainzScrobblerTest`: gate off sends nothing, payload shape, threshold rule, 50-batching, 401/429/5xx/400 handling.~~ removed with the feature. |
| UI-28c | **Batch tag edit.** Multi-select bar action "Edit tags" (Songs tab, album and artist detail) and an Edit button in the album detail top bar open a sheet: artist, album artist, album, genre, year, disc (blank = keep each song's value) and an optional cover image from the system picker. *Review changes* reads each file's own tags and shows what would change (per field and value, per song before and after, songs already matching, songs that can't be edited); only *Write to N files* writes, after the system write prompt. A report lists every file as updated, failed or skipped. See D-93. | `BatchTagEditTest` (merge, validation, plan/diff, summary, report, cover checks). |
| UI-29 | **Playlist selector.** Sheet; header + create (creates and adds); single mode: rows containing song tinted with check, tap toggles + snackbar `added_to_playlist_x` / `removed_from_playlist_x`; multi mode: tap adds, closes, `batch_added_to_playlist`; empty `no_playlists_created_yet`. | |
| UI-30 | **Dialogs.** Rename (prefill; blank → no-op), Edit description (blank → null), Create playlist, Save queue (snackbar `saved_playlist`), Confirm destructive (returns Boolean). | Port of dialogs tests. |
| UI-31 | **Sleep timer sheet.** Inactive: big `sleep_timer_minutes(n)`, slider 1–60 (initial default clamped), chips 5/10/15/20/30/45/60 (default emphasized), finish-song switch, Start; active: countdown h:mm:ss / m:ss or finishing, Cancel, +1 min. | |
| UI-32 | **MFX sheet.** "Experimental" badge; duration chip `m:ss (orig.) → m:ss (1.3x)` via resources; preset carousel (auto-center selected, 300 ms); switches Warmth, Lo-Fi, Bass boost, BT patch; custom speed; custom EQ section (hidden if EQ unsupported); Reset all. | |
| UI-33 | **Theme.** `SonoraTheme`: Sleeve schemes (hand-tuned roles; MaterialKolor TonalSpot for seeds), sources Sleeve (default) / System (API 31+) / Album art (current seed, animated 450 ms) / Custom; theme mode system/light/dark; AMOLED pitch black; font Bricolage Grotesque; shapes & motion per DESIGN. | `ContrastTest` (A11Y-06). |
| UI-34 | **Adaptive layouts.** Compact/medium/expanded per DESIGN §6; expanded: library list left, detail or Now Playing right; settings max width 840 dp; NP two-pane (art left, controls/tabs right) on landscape/expanded. | Screenshot/robolectric at 3 widths render without crash. |
| UI-35 | **Messages.** Single `SnackbarHostState` in shell; floating, above mini player; 2 s default, 6 s for backup results. | |
| UI-36 | **Changelog.** Renders bundled `assets/CHANGELOG.md` (markdown, h1/h2/h3 styles) — works offline (FIX D-28); no network. | |
| UI-37 | **Licenses.** AboutLibraries list + fonts (OFL) from `docs/licenses`. | |
| UI-38 | **Keyboard.** Tap outside text field clears focus; IME actions done/search. | |
| UI-39 | **Folder browser.** Library header action *Folders* opens `Folders` (nav3 key). The tree is derived from the stored song paths (`FolderBrowser`, commonMain, pure): it starts at the deepest folder that contains all songs, lists subfolders A to Z with recursive song counts, then the songs directly in the folder (disc, track, file name). Breadcrumbs jump back up, system back goes up one level before leaving. Top bar and each folder's menu: play, shuffle, play next, add to queue, all recursive; song rows behave as elsewhere (tap plays this folder's songs, long-press sheet, swipe to queue). Browsing is read-only and needs no permission (D-91); Rename and Delete in a song's sheet are UI-43. | `FolderBrowserTest`: common root, listing, recursion, sibling-prefix names, breadcrumbs. |
| UI-41 | **Colour crate.** Albums tab sort option *Cover colour* (`AlbumSort.Colour`, stored like the other sorts). Albums are ordered by the stored song seed colours (`ColourCrate`, commonMain): red to pink by 30° hue sector, then greys and black, then albums with no seed yet (always last, in either direction; descending reverses the coloured part). A chip rail at the top of the grid (*All colours* plus one chip per colour that has albums) filters the grid; chips carry the colour name and album count for TalkBack, and each album cell announces its colour name. The fast scroller is off in this order. No bitmap work: it only reads `Song.seedColor`. |
| UI-42 | **Common ground** (roadmap rank 51, D-97). Jam host screen and guest screen get a *Common ground* section with a *Songs we all have* switch, off in every new Jam and never remembered. The host's switch makes the session salt and offers it; a guest can opt in only while the host offers it. With two or more phones opted in the section shows the count, a *Queue them all* action (host: its queue; guest: an ordinary add, host permissions apply) and the list; before that it says it is waiting for guests. Guests see a note when the host did not turn it on. | |
| UI-40 | **Liner notes** (roadmap rank 43). Song info sheet, group *Liner notes* (not for virtual CUE tracks): *Add note here* (enabled while that song plays; anchors to the file position = clip start + player position) and *Add at a time* (typed `m:ss`, `h:mm:ss`, optional `.t`), one row per note (time + text, tap edits; the dialog has Delete), at most 500 characters and 100 notes per song. Now Playing: tiny ticks in a strip above the seek bar at the note positions (clip-relative; notes outside a cue clip get no tick); a tap or long press on the strip opens the nearest note with *Jump there*. Private, offline, never shared, not in backups (D-94). | `LinerNotesTest` (validation, time parsing, ticks, clip-relative positions, tap resolution), `LinerNoteRepositoryTest`, `MigrationTest` 9 to 10. |
| UI-43 | **Folder file actions (D-103).** A song's long-press sheet in Folders gets *Rename* and *Delete* (files only; folder rename, folder move and recursive folder delete are not supported). Part 2 (D-104) adds *Move to...* and multi-select: long-press a song to select, the bar offers Rename (one song only), Move and Delete, each with a confirmation dialog that shows the count (Move also the destination). Both need write access to the music folders: Android 11+ `MANAGE_EXTERNAL_STORAGE` ("All files access", a system settings page), API 24-29 `WRITE_EXTERNAL_STORAGE`. Tapping an action without access shows an in-app rationale ("To show your folders and let you rename, move or delete files and save cover art next to them. SonoraKMP only changes files when you ask."), then opens the system page; coming back without granting leaves the rows dimmed with the reason and shows a snackbar. A row is also dimmed (with the reason) for the playing song and for a virtual CUE track (delete); every action refuses while Device sync or a mixtape receive runs. **Rename** (dialog, name without extension, characters FAT refuses are rejected, an existing name is refused, never overwritten) is one atomic `renameTo`; a `.cue` and a cover with the same base name are renamed with it and every `FILE` line naming the old file is rewritten (UTF-8 sheets only); any failure puts every file and sheet text back. **Delete** never calls `File.delete()` on the song: a confirmation dialog shows the count and the destination, then the file and its `.cue` go to the app trash `files/trash/<id>/` (copy, size and SHA-256 check, original removed last when the music is on another volume), with an Undo snackbar and *Settings > Library > Recently deleted* (restore, delete now, delete all; an item older than 30 days is removed when the list or Folders opens; a restore onto a taken path gets ` (2)`). After a rename the stored paths of favorites, playlist entries, stats, ratings, `song_cues`, `liner_notes`, `cue_tracks` (and the virtual track ids, which derive from the path) and the `songs` row follow in one Room transaction (`RelinkDao.remapPath`, same collision rules as the D-49 relink), then `MediaScannerConnection` and a library sync run. **Move to...** opens a picker over the library folder tree (folders that hold songs, from the common root down) with an *Other folder...* button for the system folder picker (`OpenDocumentTree`, external-storage trees only); a confirmation shows the count and the destination. `MovePlanner` moves the audio file with its referring `.cue` sheets and same-name covers; `folder.jpg`, `cover.jpg` and friends go only when no other audio file stays behind; a taken name gets ` (2)` (sidecars that carried the audio's name follow it and `FILE` lines are rewritten), nothing is overwritten, songs already in the destination are skipped. `FileMover` renames on one volume, else copies, verifies size and SHA-256 and only then deletes the original; any failure moves everything back, as does a failed Room remap. Pure logic in commonMain (`FileOps` interface, `FileNaming`, `Sidecars`, `RenamePlanner`/`RenameExecutor`, `FileMover`, `FileOpGuard`, `TrashPolicy`, `TrashStore`, `FileActions`), JVM-tested with an in-memory `FakeFileOps`. | `FileNamingTest`, `SidecarsTest`, `RenameTest` (cue rewrite, collisions, rollback), `FileMoverTest` (copy-verify-delete, damaged copy), `MoveTest` (sidecars, collision suffix, same folder, cross-volume, damaged copy and cue-write rollback, guard, remap failure), `TrashPolicyTest` (30-day boundary), `TrashStoreTest`, `FileActionsTest` (guard refusals, undo, suffix on restore), `PathRemapTest` (Room: every table, new MediaStore id, stale row at the new path, virtual ids). |
| UI-44 | **Lyric line card.** In the synced lyrics view, tap a line still seeks to it (replay from that moment); long-press opens a small sheet showing that line with *Replay from here* (seek to the line's timestamp) and *Share line as card*. The card is a 1080 x 1080 PNG drawn locally (`LyricCardShare`, Canvas + `StaticLayout`, Bricolage Grotesque, primary-container colours, no cover art): brand, title, artist and exactly ONE line (`LyricCard.singleLine`: first non-blank row, whitespace collapsed, at most 140 characters). A lyric that came from LRCLIB adds the footer "Lyrics: LRCLIB". Shared through the system share sheet with a FileProvider URI; the file lives in `cacheDir/share/lyric-cards/` (inside the existing `share/` entry, no new `file_paths.xml` entry) and earlier `lyric-card-*.png` files there are deleted before the next card is written. No network, nothing else stored. Plain (unsynced) lyrics have no line sheet. | `LyricCardTest` (line selection, single-line enforcement, filename, cleanup), `FileProviderPathsTest` (card dir inside exposed scope). |
| UI-45 | **Tempo and energy in the UI (D-108).** Song info, group *Audio*: *Tempo* (`N BPM`, or *No clear pulse*), *Energy* (`N / 100`) and a source row (*Estimated on this device, never written to the file*), only for analysed songs. Smart playlist rules get two fields: *BPM* (range, either end open, like year) and *Energy* (at least / at most, whole percent 0..100); songs without an analysis never match them. A song's long-press sheet gets *Start a similar-energy queue* (`MoodQueue`, pure): the seed first, then songs with energy within +-0.15 and, when the seed has a tempo, BPM within +-12 of the seed's, of half of it or of double it, shuffled, 50 songs at most in all; unavailable (with a hint) until the seed is analysed, and a snackbar when nothing similar is analysed yet. Virtual CUE tracks have no analysis. |

### 4.4 Settings (SET)

| ID | Feature & behaviour | Acceptance |
|---|---|---|
| SET-01 | **Settings root.** Sections: Library sync card (folder or `set_music_directory`, `active_sync_location`, Change/Set button → LIB-01 → sync, `sync_explanation`, last sync (localized date-time from `last_sync_timestamp` or `never_synced`) + duration, Sync now (spinner)); Stats → Statistics; App language (subtitle current; dialog System / English / 日本語); tiles Appearance, Library formatting, Playback, Privacy, Backup, Info; debug builds: Developer tools → Debug caches. audit/settings §2. | |
| SET-02 | **Appearance.** Theme mode segmented; Color source segmented (Sleeve / System (API ≥ 31 only) / Album art / Custom) with description cards, fallback/custom accent swatch row (pie of primary/secondary/tertiary, 56 dp); AMOLED switch; Blurred backgrounds; Now Playing style dropdown; Show visualizer; Greeting switch + name dialog (blank → "User"). audit/settings §3. | Persist each; source switch recolors app. |
| SET-03 | **Library formatting.** Prefer local artist images switch (LIB-07; moved here from Appearance, key unchanged); preview card (original struck-through `"Awesome Artist - The Greatest Hit (feat. Someone)"` / displayed result live); switches features/artist. | |
| SET-04 | **Playback.** keep playing on close, remember last song, Volume levelling (off/track/album), pause on notifications (duck), pause on disconnect, resume on connect, BT patch; default sleep timer (5,10,15,20,30,60 = the sheet's quick presets; custom slider 1–60 min), fade-out (Off,10,30,60 s; same choices in the sheet), finish song, default start page (Songs/Albums/Artists/Playlists). Changes apply to running service immediately. audit/settings §5. | |
| SET-04b | **Parametric EQ editor** (Settings › Playback › Sound). Switch `parametric_eq_enabled` (on ⇒ PLAY-15b; the Effects-sheet equalizer is bypassed). When on: response curve (`EqResponse.responseDb`, preamp included, log 20 Hz–20 kHz, ±6/12/…/36 dB range), preamp field + **Auto preamp** (`EqResponse.autoPreampDb`), up to 10 filters (type peak/low shelf/high shelf, Hz 20–20 000, gain ±24 dB, Q 0.1–10, preamp ±30 dB; values rounded to whole Hz / 0.1 dB / 0.01 so stored text equals what is shown; invalid input shows an error and is not stored), Add filter, **Import** of an AutoEQ `ParametricEQ.txt` (SAF `OpenDocument`, ≤ 256 KB, switches the EQ on, reports ignored OFF/unsupported/extra lines), **Export** (SAF `CreateDocument`, `ParametricEQ.txt`), Reset. Edits are stored immediately as AutoEQ text. No bundled profiles and no download (AutoEQ licence unverified). Logic in shared `EqEditor`. | `EqEditorTest`: field validation, add/remove limits, clamp/round, auto preamp, import/export round trip. |
| SET-04c | **Crossfeed control** (Settings › Playback › Sound, below the parametric EQ): strength choice Off / Low / Medium / High (`crossfeed_strength`) and, when not Off, a "Headphones only" switch (`crossfeed_headphones_only`, default on). | `SettingsTest` round trip. |
| SET-04d | **Output profiles** (Settings › Playback › Sound › Output profiles): every output seen so far (device type + product name) with a switch, and per output the parametric EQ switch, crossfeed strength, preamp (Global or -6..+6 dB, D-92) and volume cap. A "use current settings for this output" button copies the global EQ and crossfeed. The matching profile applies while its device is the active output; otherwise the global settings apply. | `OutputProfilesTest`, `OutputProfileControllerTest`. |
| SET-04e | **ReplayGain preamp** (Settings › Playback › Sound, below the ReplayGain mode): slider -12..+12 dB in 0.5 dB steps, stored as `replay_gain_preamp_db` when the thumb lifts and fed to `QueueController.preampDb` (gain stage, D-81). An output profile with its own preamp overrides it; a profile set to "Global" inherits it (D-92). | `SettingsTest` round trip and clamp/snap, `OutputProfilesTest`. |
| SET-05 | **Privacy & permissions.** Static cards (data, storage, change your music files (All files access / write access, D-103), notifications, wake lock, internet + install-updates sentence, Device sync and Jam / local network, wake-up alarm, delete data → danger zone) matching the manifest. | |
| SET-04f | **Headset buttons** (Settings › Playback › Interruptions › Headset buttons, D-106): "Double press" and "Triple press" choices Default / Next song / Previous song / Forward 30 s / Back 10 s / Do nothing (`headset_double_press`, `headset_triple_press`, default `default` = next / previous). One press stays play/pause; long presses are ignored. With both on Default the session callback does not intercept and Media3 handles the button as before. Otherwise `onMediaButtonEvent` counts HEADSETHOOK / PLAY_PAUSE presses with the pure `ClickCounter` (window 350 ms, ceiling at triple) and runs `HeadsetButtons.outcome`; a single press therefore waits up to the window. Not applied while a Jam mirror is loaded. | `HeadsetButtonsTest` (fake clock), `SettingsTest` round trip. |
| SET-04g | **Bluetooth output details** (D-106). A "Show Bluetooth details" row on each Bluetooth known output (Output profiles) and a "Bluetooth output" group in Song info while a Bluetooth output is connected. On API 31+ a tap shows an in-app rationale, then asks `BLUETOOTH_CONNECT`; denied = nothing shown, nothing else changes. Shows link type (A2DP / LE Audio / hearing aid) and the sample rates, encodings and channel counts from `AudioDeviceInfo`, labelled "Reported by Android". The active codec is never shown: `BluetoothA2dp.getCodecStatus` is hidden and not used. | Manual (device); `OutputProfileControllerTest` for kinds. |
| SET-04h | **Analysis switch** (Settings › Playback › Sound; D-108). The loudness switch is now *Analyse loudness and tempo while charging and idle*; same DataStore key `scan_loudness`, same default (on), still per device and not in backups. *Analyse now* (formerly *Scan loudness now*) counts every song with something left to compute. |
| SET-05 | **Privacy & permissions.** Static cards (data, storage, change your music files (All files access / write access, D-103), notifications, wake lock, internet + install-updates sentence, Device sync and Jam / local network, wake-up alarm, Bluetooth devices (BLUETOOTH_CONNECT, API 31+, only when Show Bluetooth details is tapped, D-106), delete data → danger zone) matching the manifest. | |
| SET-06 | **Backup screen.** Export (CreateDocument `sonora-backup-YYYY-MM-DD.json`), Import (OpenDocument json) → confirm (`backup_restore_confirm_content(date)`) → restore → summary snackbar joined " · "; progress bar while busy; error mapping §BAK-06. | |
| SET-07 | **Info & support.** About (version `VERSION_NAME (VERSION_CODE)`, DEV badge, About dialog with app icon, description, made-with-love, "Kotlin • Material 3 Expressive"); Check for updates (UPD-07); Auto-check switch; Include pre-releases switch (UPD-03); Changelog; Licenses; thank-you card with heartbeat (1400 ms, 1.0→1.15→1.02→1.10→1.0, 40 % rest; static when reduce-motion), name variant iff name ≠ "user" (ci); links: source `https://github.com/yurtemre7/SonoraKMP`, developer `https://github.com/yurtemre7`, Telegram `https://t.me/emredev`. | |
| SET-08 | **Danger zone.** Hold 3 s (progress fill, cancel on move > touch slop/lift, light haptic start, heavy at end) → confirm → **full wipe**: stop playback & clear session, DataStore clear, Room `clearAllTables`, delete `filesDir/{playlist_covers,embedded_art}`, `cacheDir/*`, widget state, Coil caches, revoke persisted URI permissions, reset per-app locale → onboarding; snackbar `reset_done` (FIX D-01). | After reset, re-onboarding shows no previous playlists/favorites/stats/covers. |
| SET-09 | **Debug caches** (debug builds only): env, sync state, counts, artist-image map, songs list, root file listing; refresh; read-only. | Not present in release (R8 + `BuildConfig.DEBUG` gate). |
| SET-11 | **Online features** (`SettingsOnlineFeatures`, hub row under Connect). Privacy wording: SonoraKMP works fully offline; online features are off until turned on; each one sends only what is listed, to the service named; music files are never uploaded. A disclosure card states this. Global switch `online_features_enabled` (default off) plus one switch per feature (`online_feature_<name>`, default off), disabled while the global switch is off; each with its "what is sent where" line. The update check keeps its own switch (`auto_check_updates`, default on) on *Updates*. None of these keys are in backups. All requests go through `OnlineClient` (shared UA, per-host rate limit, backoff, cache); with a switch off it throws before any socket opens. | Unit tests: UA, spacing, backoff, gate, cache. |
| SET-12 | **Wake-up alarm** (Settings > Playback > Wake-up alarm, nav key `SettingsAlarm`; roadmap 50). List of alarms with an on/off switch, an editor sheet (time, repeat days Mon-Sun or once, label, source = system sound / song / playlist / album, fade-in Off 15 s to 5 min, snooze 1 to 30 min) and rows for the two optional permissions, each asked with an in-app rationale first (notifications on 33+, full-screen intent on 34+ through the system settings page). Pure logic in commonMain (`AlarmSchedule`: next fire time with repeat days, DST and snooze; `AlarmFade`; `AlarmSourceResolver`; `AlarmsCodec`), JVM-tested. Exactly one system alarm is armed (`AlarmManager.setAlarmClock`, earliest of all alarms and snoozes) and re-armed after every change, fire, boot, app update, time change and time zone change (`AlarmReceiver`) and at every app start. On fire `AlarmService` (foreground, media playback) plays the source through the playback service with a volume ramp and shows a high-importance notification (channel `wakeup_alarm`, id 8895) with Snooze and Dismiss, plus a full-screen intent to `AlarmRingActivity` when allowed; a missing source, an empty library or no sound within 12 s falls back to the system alarm sound. See D-101. | `AlarmScheduleTest`, `AlarmDataTest`: repeat days, one-off, DST gap and overlap, snooze, fade ramp, source resolution, codec. |
| SET-10 | **Settings repository.** All keys §5.3 with defaults; Flows; invalid values → default; settings reload after restore without restart (except locale). | Defaults test (port of `settings_persistence_test`). |

### 4.5 Statistics (STAT)

| ID | Feature & behaviour | Acceptance |
|---|---|---|
| STAT-01 | **Listen sessions.** `ListenSessionTracker`: recent milestone `clamp(round(d×0.25),10 s,30 s).coerceAtMost(d)` → `lastPlayedAt=now`; complete milestone 80 % of duration (position-based) → play++, completeListens++, weekday (Sun=0) ++, first-played song/date (`yyyy-MM-dd` local), playlist++ if context. Reset on item change, auto-advance/repeat loop, seek < 3 s. Timer delay `(milestone−pos)/speed`, +500 ms tolerance; only while playing; duration ≤ 0 never counts. audit/data §11.1. | Tracker tests with virtual clock. |
| STAT-02 | **Skips/restarts/shuffle.** Skip on UI next when not last; restart on previous > 3 s or seek < 3 s from > 3 s; shuffle session on enabling shuffle / quickShuffle. Recording pausable (nesting counter) during restore. | |
| STAT-03 | **Aggregates.** completeListens, shuffle sessions, total skips/restarts, unique songs played, playlists with plays, albums/artists listened (library-based), first played song/date, most active day (localized weekday name; `—` if none; tie → lowest key), top songs/albums/artists/playlists (limit 5, desc, stable), recent songs (newest first, tie titleLower/artistLower/id). audit/data §11.2. | Aggregate tests. |
| STAT-07 | **Collector's ledger.** Read-only library health report (`Ledger`, Settings → Library): duplicates (title+artist, duration ±2 s), split albums, track-number gaps, missing artwork, bitrate < 128 kbps, no ReplayGain tag (scanned songs only), lyrics coverage. Pure rules in `CollectorsLedger`, computed from `library.songs` on `Dispatchers.Default` only while the screen is open. Show opens the album; Ignore stores the finding key in `ledger_ignored` (device-local). | Rule tests on fixture libraries. |
| STAT-04 | **Activity views.** all / recentlyPlayed / mostPlayed / leastPlayed (never-played = 0 first). | |
| STAT-05 | **Stats screen.** Top bar title + reset (confirm); HorizontalPager 5 pages + bottom prev/dots/next: Overview (hero complete listens, 2×3 metrics grid albums/artists/playlists/shuffle sessions/skips/restarts, Recently played card, fun facts), Top songs (rank #1–#5 gold/silver/bronze tokens, expandable per-song plays/skips/restarts; tap plays top list — FIX D-16), Top albums (→ Album), Top artists (→ Artist), Top playlists (count = existing songs, FIX D-18 → Playlist). Empty states per page. audit/ui §7. | |
| STAT-06 | **Reset.** Clears all stats tables in one transaction. | |
| STAT-07 | **Persistence.** Room tables (§5.2), each recorded event one transaction (no 30 s debounce needed; atomic — FIX D-29). | |
| STAT-08 | **Listening diary.** Screen `Diary` opened from the Stats overview. Reads `play_events` (Room v5) only: year heat grid (plays per local day, level by quartile among active days), current and longest streak (current counts while the last play day is today or yesterday), the plays of one picked day (cap 1000), "On this day" (same month/day in earlier years, top 3 songs, Feb 29 only in leap years), forget-this-day (confirm; deletes that day's `play_events` rows in bounded batches, Statistics counters untouched), history retention 3 / 12 / 36 months or forever (`play_event_retention_months`; a choice that deletes stored plays asks first, then prunes at once) and CSV/JSON export through `CreateDocument` (never leaves the device). A play belongs to the local day it started on; day bounds come from the injected `TimeZone`, so a DST day is 23 or 25 hours. Pure logic in `ListeningDiary` / `DiaryExport` (commonMain). | Tests across DST, half-hour zones, leap day, year boundaries. |

### 4.6 Backup (BAK)

| ID | Feature & behaviour | Acceptance |
|---|---|---|
| BAK-01 | **Export v1.** Schema §5.5; `format="sonora-backup"`, `version=1`, `createdAt` UTC ISO-8601 ms, `appVersion="<VERSION_NAME>+<VERSION_CODE>"`; songs = referenced only (playlists → favorites → stats order); playlists ids filtered to library; favorites albums/artists maps; stats snapshot filtered (first played → −1 if absent); settings whitelist §5.5 with Flutter types (StringList as JSON array of strings); pretty 2-space. Empty library → `LibraryEmpty`. | Golden JSON test. |
| BAK-02 | **Parse/validate.** Strict UTF-8, strip BOM; errors `InvalidJson`, `NotABackup`, `UnsupportedVersion` (≠ 1), `Malformed` (typed rules audit/data §12.3; unknown keys ignored; bool fields reject ints); nothing written on failure. | Error-case table test. |
| BAK-03 | **Song matcher.** Refs & library sorted by id; pass 1 exact path; pass 2 tag key (`trim.lower` title\0artist\0album) unclaimed within 2000 ms closest, tie lowest id; pass 3 last-2-segment tail ∧ (title ∨ artist equal) within 2000 ms. One-to-one. audit/data §12.4. | Pinned matcher tests. |
| BAK-04 | **Restore plan & apply.** Planner pure → `RestorePlan`; semantics audit/data §12.5 (settings overwrite + remove `mfx_preset_name`/`mfx_customEqGains` when absent from a settings section; favorites albums/artists merge keeping existing dates; playlists merge by id, backup wins, unmatched dropped, dedup, covers kept; favorite songs union; stats replaced with remap, collisions summed, lastPlayed max). Apply in one Room transaction + DataStore edit with snapshot rollback; failure → `WriteFailed`. Idempotent. Stats recording paused. Result counts. | Restoring same file twice → identical DB dump. |
| BAK-05 | **Flutter compatibility.** Accept every Flutter 1.28 key; map legacy: `use_material_you`/`use_dynamic_theme` → `theme_color_source` (only if no `theme_color_source` in file); legacy `mfx_preset` speed / `mfx_is*` bools → preset (priority superSlowed > slowed > superSpedUp > spedUp > nightcore); `eq_*`, `sort_by*`, `dynamic_theme_color` ignored. Export writes both legacy bools and new keys so Flutter can import KMP backups. | Fixture: a real Flutter 1.28.1 backup imports with 0 errors; KMP export validates against Flutter's rules (fixture checked by test). |
| BAK-06 | **UI messages.** success parts `backup_restore_success`, `playlist_count(n)`, `backup_restored_favorites(n)`, `backup_unmatched_songs(n)`, `backup_restart_needed` (only if locale changed); errors → `backup_error_unsupported_version` / `backup_error_invalid_file` / `backup_error_library_empty` / `backup_error_no_matching_songs` / `backup_error_restore_failed` / `backup_error_rolled_back` / `backup_error_file_picker`. | |

### 4.7 Updates (UPD) — full spec §7

| ID | Feature | Acceptance |
|---|---|---|
| UPD-01 | Release fetch (latest / list) via Ktor | MockEngine tests 200/403/429/500/offline |
| UPD-02 | SemVer parse & compare incl. pre-release, `-dev` strip, `v` prefix, `+build` ignore | table tests |
| UPD-03 | Update channel `update_channel` (stable / prerelease / nightly) | list endpoint for prerelease, drafts ignored; nightly vs stable picks highest SemVer (D-65) |
| UPD-04 | Asset + checksum resolution (`sonora-<v>.apk`, `.sha256`) | missing asset → `NoAsset` state, browser fallback |
| UPD-05 | Auto check on launch ≤ once / 6 h, release builds, `auto_check_updates` | clock test |
| UPD-06 | Update sheet: changelog markdown, Later / Download / Open in browser | UI test |
| UPD-07 | Manual check from Info with result messages | |
| UPD-08 | Download with progress + cancel, SHA-256 verify, PackageInstaller session, install permission flow, all states | instrumented manual test + unit tests for verifier/state machine |

### 4.8 Localization (L10N) — §8

| ID | Feature | Acceptance |
|---|---|---|
| L10N-01 | All 429 Flutter keys in `values/strings.xml` + `values-ja/strings.xml` (snake_case) | `strings_parity` unit test: en and ja key sets equal; lint `MissingTranslation` clean |
| L10N-02 | 9 plurals as `<plurals>` (en one/other; ja other); `listens_count` zero via separate `listens_never` | |
| L10N-03 | Per-app language: picker System/English/日本語 → `AppCompatDelegate.setApplicationLocales`; `generateLocaleConfig` (en, ja); `app_locale` mirrors choice for backup | switching to ja updates UI without restart; system settings shows app languages |
| L10N-04 | Formerly hardcoded English moved to resources (list §8.3) | grep of `Text("` literals in `A/` returns none (lint check task) |
| L10N-05 | Dates/numbers via locale (`DateFormat.getBestDateTimePattern`, relative day labels, month-year, weekday names) | |
| L10N-06 | Non-UI text (notification, Auto, widget) resolved via service `Context` (follows app locale) | |

### 4.9 Android Auto (AUTO)

Dropped (D-52).

### 4.10 Home-screen widget (WID)

| ID | Feature & behaviour | Acceptance |
|---|---|---|
| WID-01 | **Provider & info.** `NowPlayingWidgetProvider` (exported=false receiver for APPWIDGET_UPDATE), minWidth 250dp, minHeight 40dp, minResize 180×40, resize h|v, target 4×1, updatePeriod 0, preview = small, description string. | |
| WID-02 | **Layouts.** Small (`OPTION_APPWIDGET_MIN_HEIGHT < 100dp`): art 48 dp, title 14sp/artist 12sp single-line, prev / play-pause (circular primary bg) / next 40 dp; Large: art 96 dp, text block over centered buttons; padding 8/12 dp; radius 20 / art 12 dp (API 31 system radii). audit/playback §12.3. | |
| WID-03 | **State store.** SharedPreferences `sonora_home_widget`: `has_track`, `title`, `artist`, `art_path`, `playing`; renderer on single-thread executor, `goAsync`. | |
| WID-04 | **Content.** Track: title/artist/art (inSampleSize decode, center-crop, rounded, ≤ 384 px) or placeholder; none: `widget_nothing_playing` / `widget_tap_to_open`, launcher icon. Pause icon only if service alive ∧ playing. | |
| WID-05 | **Actions.** Art/text → MainActivity; buttons → `PendingIntent`s to `SonoraPlaybackService` (Media3 `MediaButtonReceiver` key events); service not running ∧ has track → start service with `onPlaybackResumption` restoring last queue (upgrade) else open app. | Tap play on cold widget resumes last song. |
| WID-06 | **Sync.** Service `Player.Listener` pushes (title, artist, artPath, isPlaying) deduped; close → nothing playing. Colors: Sleeve tokens light/dark (no dynamic) (D-33). | |

### 4.11 Accessibility (A11Y)

| ID | Feature | Acceptance |
|---|---|---|
| A11Y-01 | Every icon/button has `contentDescription`/tooltip from resources | lint + UI test sampling |
| A11Y-02 | Min touch target 48 dp | Compose `assertTouchHeightIsEqualTo` sampled |
| A11Y-03 | Song row merged semantics "Title, Artist, 3:42, now playing" (`now_playing_a11y`) | semantics test |
| A11Y-04 | Custom accessibility actions on rows: play next, add to queue, favorite; on queue rows: remove, move up/down | |
| A11Y-05 | 200 % font scale: no clipped titles; marquee disabled when fontScale > 1.3 | |
| A11Y-06 | `ContrastTest`: onPrimary/primary ≥ 4.5:1 for all sources; album-art fallback to `Contrast.Medium` | unit test |
| A11Y-07 | Reduce motion (`ANIMATOR_DURATION_SCALE == 0`): no cookie rotation, visualizer, vinyl spin, carousel auto-scroll, heartbeat | |
| A11Y-08 | Seek bar & sliders expose `progressBarRangeInfo` + set-progress action; lyrics lines are buttons "seek to" | |

### 4.12 Device sync (DSYNC) — built (DSYNC-01..13); DSYNC-14 deferred

One-way copy from a **sender** phone to a **receiver** phone on the same local network: settings, playlists,
favorites, stats (as a difference) and selected music files with their lyrics and cover images. Started by typing a
one-time code. No Google Play Services, no internet, no account. ("Library sync" elsewhere in this spec means the
folder/MediaStore scan; this feature is always called *device sync*.) Decisions D-69..D-74. Implementation notes and deviations: D-75.

| ID | Feature & behaviour | Acceptance |
|---|---|---|
| DSYNC-01 | **Roles & entry.** Settings › Device sync: *Send from this phone* / *Receive on this phone*. One-way only (D-69). The sender shows a 6-digit code (expires after 5 min or 3 failed attempts, then a new code is shown); the receiver types it, or scans the QR code shown next to it (address + the same code, D-76). | |
| DSYNC-02 | **Transport.** Same Wi-Fi/LAN only (phase 1–3): sender listens on a free TCP port and advertises `_sonora-sync._tcp` via `NsdManager` (TXT: protocol version, display name); receiver discovers (multicast lock held while discovering) and tries each sender — only the one with the matching code completes DSYNC-03. Manual "enter IP:port" fallback for networks that block mDNS. Android 17+ (target API 37): both phones need the runtime `ACCESS_LOCAL_NETWORK` grant, asked together with notifications before sending or receiving; without it device sync does not start. No Bluetooth (too slow for files: ~0.1–0.2 MB/s), no Nearby Connections (D-70). | Two phones on one router find each other in < 5 s. |
| DSYNC-03 | **Pairing & encryption.** Password-authenticated key exchange with the code as password (J-PAKE, BouncyCastle), never the code as a key directly; then AES-256-GCM frames (64 KiB, counter nonce, per-direction keys via HKDF). Wrong code → both sides show "code didn't match" and the attempt counts toward the limit. | Unit: wrong code fails, right code derives equal keys; captured traffic can't be brute-forced offline. |
| DSYNC-04 | **Protocol (receiver pulls).** `HELLO{proto, deviceId, name}` → `MANIFEST` (sender's data bundle + file list) → receiver plans and the user picks → `FETCH{fileIds}` → per file `FILE{id,size}` + chunks + `END{sha256}` → `DONE`. The sender serves only ids from its own manifest (paths under its music root); unknown id → error frame, never a file outside the root. Version mismatch → "update both phones". | Fuzz/negative tests on the frame parser. |
| DSYNC-05 | **Data bundle.** Reuses backup v1 (§5.5, BAK-03 matcher, BAK-04 merge rules) for playlists, favorites and whitelisted settings, **excluding device-specific keys**: scan folder path/URI, volume, onboarding, update check/rate-limit, last library sync times, `colorless_artwork_paths`, `last_played_*`. | Same bundle twice → identical receiver DB (idempotent). |
| DSYNC-06 | **Stats as a difference (D-71).** Receiver stores, per sender `deviceId`, the sender totals it imported last time (`files/device_sync/peers/<deviceId>.json`). Import adds `sender_now − sender_last` per counter (plays, skips, restarts, listen time, shuffle sessions, per song/album/artist/playlist; songs remapped via BAK-03); first played = min, last played = max, recently played merged by time. Negative differences (sender reset its stats) → baseline reset, nothing subtracted. | Syncing twice without new listens adds 0; 3 new plays on the sender add exactly 3. |
| DSYNC-07 | **File manifest.** Per file: relative path (from the sender's music root), size, modified time, type (audio/lyrics/cover), and for audio title, artist, album, duration. Lyrics = `.lrc`/`.txt` sidecars (LIB-24); covers = folder images (`COVER_NAMES`); embedded art travels inside the audio file. | |
| DSYNC-08 | **Missing-only plan, no up-front hashing.** For each sender file the receiver decides: **Present** — same relative path and size, or (audio) same song by BAK-03 tag matching *and* same format; **Replace** — same song by tags but a different format (D-72); **New** — otherwise. Ambiguous cases (same size, other name) get a quick fingerprint: size + SHA-256 of first and last 64 KiB from both sides. Full SHA-256 is computed while streaming (DSYNC-11). Fingerprints cached by (path, size, mtime). | Plan table tests incl. MP3→FLAC replace, renamed file, retagged same file. |
| DSYNC-09 | **Selection screen (receiver).** Grouped by type then folder: Audio (format chips MP3/FLAC/M4A/OGG/OPUS/WAV…), Lyrics, Covers; per row status New / Replace (shows "MP3 → FLAC") / Present (greyed, not selectable); per-file checkboxes, per-group and **Select all**; defaults: all New and Replace selected. Live total "needs 3.2 GB · 18.4 GB free" (StatFs of the destination, 200 MB margin); Start disabled when it doesn't fit. Replace rows also show what space they free afterwards. | |
| DSYNC-10 | **Destination folder.** Defaults to the receiver's music folder (`scan_folder_uri`); the app asks once for **write** access to that tree (OpenDocumentTree with `EXTRA_INITIAL_URI`, persisted read+write). MediaStore-only users pick a folder (initially `Music/`). The sender's folder structure is kept below it. | |
| DSYNC-11 | **Safe writing.** Allowed extensions only (audio types the scanner accepts, `.lrc`/`.txt`, `.jpg`/`.jpeg`/`.png`/`.webp`); relative paths sanitized (no `..`, no absolute, no control/reserved characters, segment ≤ 255 bytes, depth ≤ 16); write to `<name>.sonora-part`, verify size + full SHA-256 against `END`, then rename; never overwrite an existing file — a name clash gets ` (2)` etc.; per-file failure is listed and skipped, not fatal. | Path-traversal and checksum-mismatch tests. |
| DSYNC-12 | **Replace (D-72).** Old file is deleted only after the new one is verified and scanned; its favorites, playlist entries and stats move to the new song id in one transaction. Folder mode: delete via SAF; MediaStore mode on API 30+: `MediaStore.createDeleteRequest` (system confirmation, batched). If deletion is declined the old file stays and both are kept. **Mirror (optional, off by default, per sync):** songs inside the destination that the sender does not have (no path or tag match; never when the sender sends no audio, never a path the sender writes) are listed on the plan screen; with the switch on they are deleted after the transfer by the same rules (re-read and re-matched first, SAF / `createDeleteRequest`, declined = kept). | |
| DSYNC-13 | **Running transfer.** Foreground service type `dataSync` with progress notification (files, bytes, speed, ETA) and Cancel; high-performance Wi-Fi lock + partial wake lock. Interrupted transfers resume by re-planning (verified files are Present). Data bundle is applied after the files, so playlists/favorites can match newly arrived songs; then the library rescans only the new folders. | Kill Wi-Fi mid-transfer → reconnect → only the rest is fetched. |
| DSYNC-14 | **Phone hotspot fallback (phase 4, deferred — D-74; QR code now exists, D-76).** Sender opens a `LocalOnlyHotspot`; its random SSID/passphrase + code are shown as a QR code (ZXing, no Google services); receiver scans and joins via `WifiNetworkSpecifier` (API 29+; system dialog), then DSYNC-02..13 as usual. | |
| DSYNC-15 | **Mixtape handoff (ROADMAP rank 52, D-96).** One playlist is gifted one-way over the DSYNC-02..04 transport: a scoped `MixtapeManifest` (playlist name, ordered tracks with relative path/size/title/artist, typographic sleeve: title, note, from-name) plus only those songs' files. Receiver first shows a confirm screen (*Receive mixtape "name" from device? N songs, X MB*); nothing is written before Accept. Files go to `Mixtapes/<playlist>/<file name>` below the destination (DSYNC-10/11 safe writing, never overwriting); a new playlist is added, existing playlists/files are never changed or deleted. | `MixtapeTest`: traversal/absolute/non-audio paths rejected, limits, collision and playlist-name renaming. Status: manifest, validation, size summary and receive-side planning are built (commonMain); transport, confirm screen, playlist creation and sleeve UI are built (D-102). |
| DSYNC-16 | **Background search for senders (D-99).** The optional *Find nearby devices in the background* switch (Settings › Connect › Nearby devices, stored as `jam_warm_discovery`, default on, per device, not in backups) also keeps the device sync sender search running while the app is in the foreground (`DeviceSyncDiscoveryHub`, one shared `_sonora-sync._tcp` search with a 5 s grace period, held by `runDiscoveryWarmup` from `MainActivity` 1.5 s after the Jam's). The receiver screen (`HubSenderDiscovery`) reads the hub, so senders are listed when it opens; this phone's own advertisement is left out. Remembered senders (`remembered_sync.txt`, max 3) are TCP-probed (connect and close, nothing sent) every 5 s and listed while they answer. No pairing handshake is pre-warmed: J-PAKE needs the code the user types. Never registers or listens (the sender's NSD registration is unchanged), never accepts, never sends data. Needs the local network grant and never asks for it; off or app in the background = released at once. | Switch on: open Device sync › Receive, the sender is listed with no wait. Switch off: the search starts only when the receive screen opens. |

Status: DSYNC-01..13, DSYNC-15 and DSYNC-16 are built; DSYNC-14 is deferred (D-74). Phases: (1) DSYNC-01..06 settings/playlists/favorites/stats over LAN; (2) DSYNC-07..10 manifest, plan, selection,
space, folder; (3) DSYNC-11..13 transfer, replace, service, resume; (4) DSYNC-14 hotspot + QR — deferred (D-74).
New permissions: `ACCESS_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE`, `FOREGROUND_SERVICE_DATA_SYNC` (phase 1–3);
`NEARBY_WIFI_DEVICES` (API 33+, `neverForLocation`), `ACCESS_FINE_LOCATION` (maxSdk 32) (phase 4, deferred). `CAMERA` (optional, QR joining for Jam and device sync, D-76).
New dependencies: BouncyCastle (J-PAKE, HKDF); ZXing core (phase 4, deferred).

---

## 5. Data models & persistence

### 5.1 Kotlin models (`S/model/`)

```kotlin
data class Song(
  val id: Long, val title: String, val artist: String, val album: String, val durationMs: Long,
  val filePath: String, val artworkPath: String?, val format: String?, val bitrate: Int?, val sampleRate: Int?,
  val lastModifiedMs: Long?, val fileSize: Long?, val hasLyrics: Boolean, val seedColor: Int?,
  val trackNumber: Int?, val discNumber: Int?, val genre: String?, val year: Int?, val albumId: Long?,
  val replayGain: ReplayGainInfo?, val replayGainScanned: Boolean,
  val isFavorite: Boolean = false, val favoriteDateMs: Long? = null,      // joined from favorite_songs
) { val titleLower; val artistLower; val albumLower /* lazy */ }
data class Playlist(val id: String, val name: String, val songIds: List<Long>, val coverPath: String?, val description: String?)
class AlbumGroup(val name: String, val artist: String, val songs: List<Song>)   // identity semantics; key() = "nameLower|||artistLower"
class ArtistGroup(val name: String, val songs: List<Song>, val albums: List<AlbumGroup>, val localImagePath: String?)
enum class ReplayGainMode { Off, Track, Album }                              // stored "off"/"track"/"album"
data class ReplayGainInfo(val trackGain: Double?, val albumGain: Double?, val trackPeak: Double?, val albumPeak: Double?)
enum class MfxPreset(val speed: Float) { SuperSlowed(.70f), Slowed075(.75f), Slowed080(.80f), Slowed(.85f), Slowed090(.90f),
  Slowed095(.95f), Normal(1f), SpedUp105(1.05f), SpedUp110(1.10f), SpedUp115(1.15f), SpedUp120(1.20f), SpedUp(1.25f),
  Nightcore(1.30f), SuperSpedUp(1.50f) }                                     // storage name = Flutter enum name (superSlowed…)
enum class EqPreset(val fractions: List<Double>) { Flat, Pop, Rock, Jazz, Classical }
enum class EqMode { Off, Custom, BassBoost, Warmth, LoFi }
enum class SongActivityView { All, RecentlyPlayed, MostPlayed, LeastPlayed }
enum class RepeatMode { Off, All, One }
enum class NowPlayingStyle { Modern, Vinyl, Minimalist }
enum class ThemeColorSource { Afterglow, System, AlbumArt, Custom } // Afterglow = storage name of the Sleeve source
enum class ThemeModeSetting { System, Light, Dark }
enum class AppLocale { System, English, Japanese }                          // "system"/"en"/"ja"
enum class SongSort { Title, Artist, Duration, Recent, Plays }; enum class AlbumSort { Name, Artist, Tracks, Recent }
enum class ArtistSort { Name, Albums, Songs }; enum class PlaylistSort { Name, Songs }; enum class FavoritesSort { Name, Duration, Date }
data class QueueEntry(val uid: Long, val songId: Long)
data class QueueState(val entries: List<QueueEntry>, val original: List<QueueEntry>, val currentIndex: Int,
  val isShuffled: Boolean, val repeat: RepeatMode, val playlistContext: String?, val nextUid: Long)
data class Lyrics(val lines: List<LyricLine>, val isSynchronized: Boolean); data class LyricLine(val timeMs: Long, val text: String)
data class AppSettings(/* one field per key in §5.3 with defaults */)
```

### 5.2 Room (`SonoraDatabase`, file `databases/sonora.db`, version 9, schemas exported to `shared/schemas`)

| Table | Columns (PK **bold**) | Indices / notes |
|---|---|---|
| `songs` | **id** L, title, artist, album, duration_ms, file_path, artwork_path?, format?, bitrate?, sample_rate?, last_modified_ms?, file_size?, has_lyrics, seed_color?, track_number?, disc_number?, genre?, year?, album_id?, rg_track_gain?, rg_album_gain?, rg_track_peak?, rg_album_peak?, rg_scanned, r128_track_lufs?, r128_peak?, r128_blocks, r128_state (0 never, 1 done, 2 failed), r128_file_sig? ("size:mtime"), bpm?, bpm_confidence (REAL, default 0), energy?, analysis_state (0 never, 1 done, 2 failed) | unique(file_path); r128_* hold the computed loudness (D-79), carried over a rescan while the file signature is unchanged; bpm / bpm_confidence / energy / analysis_state hold the tempo and energy analysis (D-108, Room v11) and follow the same rule (kept for an unchanged file, dropped when size or mtime change) |
| `favorite_songs` | **song_id**, file_path, favorited_at_ms | relink by path on sync |
| `favorite_albums` | **key** ("albumLower|||artistLower"), favorited_at_ms | |
| `favorite_artists` | **key** (artistLower), favorited_at_ms | |
| `playlists` | **id** S, name, description?, cover_path?, created_at_ms, position | |
| `playlist_entries` | **playlist_id**, **position**, song_id | FK → playlists ON DELETE CASCADE; index(song_id) |
| `artist_images` | **artist_key**, path | |
| `song_stats` | **song_id**, plays, skips, restarts, last_played_at_ms? | |
| `playlist_stats` | **playlist_id** S, plays | kept for deleted playlists (parity) |
| `weekday_stats` | **day** (0=Sun..6), plays | |
| `song_ratings` | **song_id**, file_path, rating (1..5; unrated = no row) | index(file_path); relinked by path like favorites/stats (D-49); not in backup v1 (D-77) |
| `smart_playlists` | **id** S, name, match_all, rules_json, created_at_ms, position | rules as `SmartRulesJson`; songs are evaluated live, never stored; not in backup v1 (D-77) |
| `song_cues` | **song_id**, file_path, start_ms, end_ms?, source (`user`\|`suggested`) | index(file_path); relinked by path like ratings (D-49); only `user` cues clip playback (D-82); not in backup v1 |
| `cue_tracks` | **virtual_id** (negative), file_path, cue_path, track_no, title?, artist?, album?, album_artist?, genre?, year?, start_ms, end_ms? (null = end of file), source (`cue`) | index(file_path); rebuilt from the `.cue` files on every sync while the CUE setting is on; never relinked by path (D-87); not in backup v1 |
| `liner_notes` | **id** (autoincrement), song_id, file_path, position_ms (file time), text (<= 500 chars), created_at (epoch ms) | index(song_id), index(file_path); relinked by path like ratings (D-49); wiped with the other user data; not in backup v1 (D-94) |
| `stats_summary` | **id**=0, complete_song_listens, first_played_song_id (−1), first_played_date?, shuffle_session_starts | single row |

DAOs: `SongDao`, `PlaylistDao`, `FavoritesDao`, `ArtistImageDao`, `StatsDao` (Flow queries + `@Transaction` writers).

### 5.3 DataStore keys (`files/datastore/sonora_settings.preferences_pb`)

Types: B Boolean, I Int, L Long, D Double, S String, SS StringSet. ★ = new key (not in Flutter). ⓑ = in backup whitelist.

| Key | Type | Default | Notes |
|---|---|---|---|
| theme_mode ⓑ | S | `system` | system/light/dark |
| theme_color_source ★ⓑ | S | `afterglow` | afterglow/system/album_art/custom |
| use_material_you ⓑ, use_dynamic_theme ⓑ | B | false / true | legacy mirrors written on change for Flutter backup compat |
| default_theme_color ⓑ | L | `0xFFE5573B` | accent for Custom & album-art fallback |
| amoled_dark ⓑ, blurred_backgrounds ⓑ | B | false | |
| now_playing_style ⓑ | S | `modern` | modern/vinyl/minimalist |
| prefer_local_artist_images ⓑ | B | true | |
| show_visualizer ⓑ, immersive_mode ⓑ, use_greeting_title ⓑ | B | false | |
| user_name ⓑ | S | `User` | |
| app_locale ⓑ | S | `system` | mirror of AppCompat locales |
| default_start_page ⓑ | I | 0 | 0..3 |
| keep_playing_on_close ⓑ | B | false | |
| restore_last_played_song ⓑ | B | true | |
| replay_gain_mode ⓑ | S | `off` | |
| replay_gain_preamp_db (KMP-only, not in backups) | S | `0.0` | -12..+12 dB, 0.5 dB steps (D-92) |
| pause_on_duck ⓑ | B | false | |
| pause_on_disconnect ⓑ | B | true | |
| resume_on_connect ⓑ | B | false | |
| mfx_bluetoothMfxPatch ⓑ | B | false | |
| smart_shuffle ★ⓑ | B | false | weights skips, favourites and recency; avoids back-to-back artists |
| jam_speaker_delay_ms ★ | I | 0 | −500..500 (clamped on read and write); per device, deliberately not in backup |
| sleep_timer_default_minutes ⓑ | I | 5 | {5,10,15,20,30,60}; other stored values snap to the nearest |
| sleep_timer_fade_out_seconds ⓑ | I | 10 | {0,10,30,60}; other stored values snap to the nearest |
| sleep_timer_finish_song ⓑ | B | false | |
| filter_title_features ⓑ, filter_title_artist ⓑ | B | false | |
| auto_check_updates ⓑ | B | true | |
| update_channel ★ | S | `stable` | {stable, prerelease, nightly}; absent + legacy `include_prereleases`=true → `prerelease` (also on import) |
| song_sort_by ⓑ / song_sort_ascending ⓑ | S/B | `title`/true | |
| album_sort_by ⓑ / album_sort_ascending ⓑ | S/B | `name`/true | |
| artist_sort_by ⓑ / artist_sort_ascending ⓑ | S/B | `name`/true | |
| playlist_sort_by ⓑ / playlist_sort_ascending ⓑ | S/B | `name`/true | |
| favorites_sort_by ⓑ / favorites_sort_ascending ⓑ | S/B | `date`/false | |
| song_activity_view ⓑ | S | `all` | derived from songs sort |
| volume ⓑ, speed ⓑ | D | 1.0 | |
| mfx_preset_name ⓑ | S | unset | Flutter enum name |
| mfx_isReverbEnabled ⓑ, mfx_isLofiEnabled ⓑ, mfx_isBassBoostEnabled ⓑ, mfx_isCustomEqEnabled ⓑ | B | false | |
| mfx_customEqGains ⓑ | S | unset | JSON array of doubles; backup ↔ list of strings |
| parametric_eq_enabled | B | false | KMP-only, per device, not in backups |
| parametric_eq_profile | S | unset | KMP-only, not in backups; AutoEQ `ParametricEQ.txt` text (`Preamp:` + up to 10 `Filter N:` lines) |
| crossfeed_strength | S | `off` | KMP-only, per device, not in backups; {off, low, medium, high} |
| crossfeed_headphones_only | B | true | KMP-only, per device, not in backups |
| output_profiles | S | empty | KMP-only, per device, not in backups; JSON `{profiles[], known[]}` |
| last_played_song_id | L | unset | |
| last_played_queue_ids, last_played_original_queue_ids | S | unset | comma-separated ids |
| last_played_position_ms | L | 0 | |
| last_played_is_shuffled | B | false | |
| scan_folder_path | S | unset | filesystem path |
| scan_folder_uri ★ | S | unset | persisted tree URI |
| last_sync_timestamp | L | unset | |
| last_sync_duration_ms ★ | L | unset | replaces `last_sync_duration_last` |
| postpone_sync_until | L | 0 | |
| onboarding_completed | B | false | |
| colorless_artwork_paths | SS | ∅ | |
| last_update_check_ms ★ | L | 0 | 6 h throttle |
| update_rate_limit_reset_ms ★ | L | 0 | skip auto checks until then |

Dropped Flutter keys: `last_sync_time`, `last_perf_log`, `sync_method`, `metadata_version`, `sort_by*`,
`imported_songs_json`, `artist_images_json`, `playlists_json`, `favorite_*` (→ Room), `cached_changelog_content`,
`last_changelog_check_time`, `dynamic_theme_color`, `mfx_preset` & `mfx_is{Slowed,SuperSlowed,SpedUp,SuperSpedUp,Nightcore}`
(read only from backups), `eq_*`.

### 5.4 Files on disk

| Path | Content |
|---|---|
| `databases/sonora.db` | Room DB |
| `files/datastore/sonora_settings.preferences_pb` | settings |
| `cache/album_art/art_album_<albumId>.{jpg,none}` | MediaStore art cache (LIB-05) |
| `files/embedded_art/<songId>.jpg` | directory-scan embedded art |
| `files/playlist_covers/<playlistId>.jpg` | covers (512 px q85) |
| `cache/share/<name>.m3u` | export staging (cleared on start) |
| `cache/updates/sonora-<v>.apk` (+ `.part`) | updater downloads (deleted after install/cancel/on start if stale) |
| `cache/image_cache/` | Coil disk cache |
| `shared_prefs/sonora_home_widget.xml` | widget state |
| `assets/CHANGELOG.md` (APK) | bundled changelog |
| `files/device_sync/device_id` | random UUID identifying this phone to sync peers (never backed up) |
| `files/device_sync/peers/<deviceId>.json` | stats totals last imported from that sender (DSYNC-06) |
| `files/device_sync/fingerprints.json` | (path, size, mtime) → partial/full SHA-256 cache (DSYNC-08) |

### 5.5 Backup v1 JSON (must match Flutter byte-semantics, audit/data §12)

```json
{ "format": "sonora-backup", "version": 1, "createdAt": "2026-11-10T12:34:56.789Z", "appVersion": "1.29.0+512",
  "songs": [ {"id": 1, "path": "/storage/…/one.mp3", "title": "", "artist": "", "album": "", "durationMs": 0} ],
  "settings": { "<whitelisted key>": <bool|int|number|string|[string]> },
  "playlists": [ {"id": "p1", "name": "Mix", "description": null, "songIds": [1, 2]} ],
  "favorites": { "songs": [ {"id": 1, "favoriteDateMs": 1000} ],
                 "albums": {"<albumLower>|||<artistLower>": 1700000000000}, "artists": {"<artistLower>": 1700000000000} },
  "stats": { "complete_song_listens": 0, "first_played_song_id": -1, "first_played_date": null,
             "song_play_counts": {"<id>": n}, "playlist_play_counts": {"<pid>": n}, "weekly_play_counts": {"0": n},
             "shuffle_session_starts": 0, "song_skip_counts": {}, "song_restart_counts": {}, "song_last_played_at_ms": {} } }
```

Settings whitelist (type) = every ⓑ key in §5.3 **plus** Flutter keys accepted on import only: `dynamic_theme_color` I,
`sort_by` S, `sort_ascending` B, `sort_by_songs` S, `sort_ascending_songs` B, `mfx_preset` D, `mfx_isSlowed`,
`mfx_isSuperSlowed`, `mfx_isSpedUp`, `mfx_isSuperSpedUp`, `mfx_isNightcore` B, `eq_current_preset` S, `eq_custom_gains`
StringList, `eq_enabled` B. Flutter types: `default_theme_color`/`dynamic_theme_color` int (ARGB as positive int),
`volume`/`speed` decimal, `mfx_customEqGains` StringList. Unknown keys (e.g. `theme_color_source`) are ignored by
Flutter's validator → safe to export.

---

## 6. Navigation map

Navigation 3: one `SnapshotStateList<NavKey>` back stack (saved), `NavDisplay` with `rememberSaveableStateHolderNavEntryDecorator`
+ `rememberViewModelStoreNavEntryDecorator`. Gate is **not** in the back stack: `MainActivity` shows `GateHost` until
state = Ready, then the shell. Now Playing is an overlay owned by the shell, not a NavKey.

| NavKey (`@Serializable`) | Args | Screen | Entered from |
|---|---|---|---|
| `Library(tab)` | `tab: LibraryTab` (Songs/Albums/Artists/Playlists) | Home with tab | root; nav bar/rail switches tab by replacing root key |
| `Album(name, artist)` | String, String | Album detail | Albums tab, Artist carousel, Favorites, Stats, NP album link |
| `Artist(name)` | String | Artist detail | Artists tab, Favorites, Stats, NP artist link/picker |
| `Playlist(id)` | String | Playlist detail | Playlists tab, Stats |
| `Favorites` | – | Favorites | Home action |
| `RecentlyPlayed` | – | Recently played | Home action, Stats overview |
| `Stats` | – | Statistics | Settings |
| `Diary` | – | Listening diary | Stats overview |
| `Ledger` | – | Collector's ledger | Settings → Library |
| `Settings` | – | Settings root | Home action |
| `SettingsAppearance`, `SettingsFormatting`, `SettingsPlayback`, `SettingsPrivacy`, `SettingsBackup`, `SettingsInfo` | – | sub-screens | Settings |
| `SettingsOnlineFeatures` | – | Online features | Settings (Music group, after Connect) |
| `Changelog`, `Licenses` | – | | Info |
| `DebugCaches` | – | debug only | Settings (debug) |
| `Onboarding` (gate) | – | | GateHost |

Overlays / sheets (ModalBottomSheet, not NavKeys): Now Playing (`NowPlayingOverlay`, states Collapsed/Expanded, view
Player/UpNext/Lyrics/Related), Sort sheet, Favorites sort, Song info, Playlist selector, Sleep timer, MFX, Artist picker,
Update sheet, dialogs.

Back behaviour (predictive back everywhere, `PredictiveBackHandler`):
1. Open sheet/dialog → dismiss it.
2. Multi-select active → clear selection.
3. Search field focused/non-empty on Home → clear focus, then query.
4. Now Playing expanded: in UpNext/Lyrics/Related → **return to Player view first**; in Player view → collapse
   (predictive progress drives collapse animation; DESIGN §4). (FIX D-34)
5. Back stack size > 1 → pop.
6. Root `Library(tab)` with tab ≠ default start page → switch to default tab; else finish activity.

Rules:
- Opening album/artist from Now Playing (album link, artist link, artist picker row) **collapses Now Playing and pushes
  the route** — detail screens have one hosting mode only (FIX D-35). Artist → album carousel pushes `Album` normally.
- Tapping the notification/widget opens the app with Now Playing expanded (intent extra `open_now_playing`).
- Missing entities (deleted album/playlist) render an inline "not found" state with back action.
- Transitions: shared-axis X push/pop, fade-through for tab switch, shared element mini player ↔ NP artwork/title.
- No deep links (parity).

---

## 7. Auto-update (new design; replaces Flutter's ABI-split updater)

**Source.** Repo `BuildConfig.GITHUB_REPO` = `yurtemre7/SonoraKMP`. Base `https://api.github.com`, header
`Accept: application/vnd.github+json`, `X-GitHub-Api-Version: 2022-11-28`, `User-Agent: SonoraKMP/<version> ( https://github.com/yurtemre7/SonoraKMP )` (the shared online user agent, `OnlineClient.userAgent`; no personal data), unauthenticated.

| Mode | Endpoint | Selection |
|---|---|---|
| `stable` (default) | `GET /repos/{repo}/releases/latest` | that release (ignored if it is a pre-release) |
| `prerelease` | `GET /repos/{repo}/releases?per_page=20` | non-draft releases with a SemVer tag, highest SemVer (the `nightly` tag is not a version, so never offered) |
| `nightly` (D-65) | `GET /repos/{repo}/releases/tags/nightly` + `releases/latest` | nightly version = APK asset name `sonora-<version>.apk` (needs its `.sha256`); offer the highest of nightly and stable that is > local. 404 for the tag = no nightly (not an error) |

Channel setting `update_channel` (`UpdateChannel` enum); migration from the legacy `include_prereleases`=true → `prerelease`.
Nightly is for experimental users: untested builds of `main`; the channel picker shows a short warning.

**Versions (`SemVer`).** Parse `[vV]?MAJOR.MINOR.PATCH(-PRERELEASE)?(+BUILD)?`. Local = `BuildConfig.VERSION_NAME`
with a trailing `-dev` removed. Ordering per semver.org §11: numeric core; a version with pre-release < same core
without; pre-release identifiers compared dot-wise (numeric < alphanumeric, numeric numerically, ASCII otherwise,
shorter prefix lower); build metadata ignored. Unparseable remote tag → `Failed(Malformed)`. Update available iff
remote > local. A stable user is never offered a pre-release; a pre-release user with the toggle off is offered the next
stable that is greater.

**Release conventions (CI, P8).** Tag `v<version>` (e.g. `v1.29.0`, `v1.30.0-beta.1`); GitHub "prerelease" flag set
iff version has `-`; assets `sonora-<version>.apk` (universal, signed) and `sonora-<version>.apk.sha256`; body =
CHANGELOG section of that version (markdown). Checksum file format: `<64 hex>` optionally followed by whitespace +
filename (sha256sum format); `ChecksumParser` accepts both, case-insensitive hex. Nightly (CI `nightly.yml`):
rolling tag `nightly`, version `<next patch>-nightly.<YYYYMMDDHHMM>+<sha>`, asset `sonora-<next patch>-nightly.<YYYYMMDDHHMM>.apk`,
so every build has a new, ordered version below the next stable.

**State machine (`UpdateState`).**

| State | Entered when | UI |
|---|---|---|
| `Idle` | initial | – |
| `Checking` | manual/auto check | spinner on Info tile |
| `UpToDate` | remote ≤ local | snackbar `already_on_latest` (manual only) |
| `Available(release)` | newer & asset found | Update sheet: title `update_available`, `update_available_message(version)`, changelog markdown (scroll, max 60 % height), buttons Later / Open in browser / Download |
| `Downloading(bytes, total?)` | Download tapped | determinate (or indeterminate) progress, Cancel (aborts coroutine + deletes `.part`) |
| `Verifying` | download complete | indeterminate |
| `ReadyToInstall(file)` | hash OK | Install button; if `!packageManager.canRequestPackageInstalls()` → explainer + "Allow" → `ACTION_MANAGE_UNKNOWN_APP_SOURCES` (`package:` uri), re-check on resume |
| `Installing` | session committed | system confirmation dialog (`STATUS_PENDING_USER_ACTION` → start the provided intent) |
| `Failed(reason)` | – | message + Retry / Open in browser |

`Failed` reasons: `NoNetwork` (no validated network via `ConnectivityManager` or IOException), `RateLimited(resetAt)`
(403/429 with `X-RateLimit-Remaining: 0` → `X-RateLimit-Reset` epoch s, or `Retry-After`; message shows localized reset
time; button opens `https://github.com/{repo}/releases`), `NoAsset` (release without matching apk/sha256 → browser),
`ChecksumMismatch` (file deleted), `DownloadFailed(http)`, `InstallFailed(status, message)`, `InstallCancelled`
(`STATUS_FAILURE_ABORTED`), `Malformed`.

**Download/install.** Ktor streaming GET (follows redirects to `objects.githubusercontent.com`), write
`cache/updates/sonora-<v>.apk.part` → rename on success; SHA-256 streamed while writing; compare with `.sha256` asset;
`PackageInstaller.createSession(MODE_FULL_INSTALL)` (API ≥ 31: `setRequireUserAction(USER_ACTION_NOT_REQUIRED)` best
effort; API ≥ 34 `setRequestUpdateOwnership(true)`), write APK, commit with a mutable `PendingIntent` to
`InstallResultReceiver`; result → state. Manifest: `REQUEST_INSTALL_PACKAGES`. Signature mismatch (e.g. debug build)
→ `InstallFailed` with `update_error_signature` hint.

**When.** Auto: on cold start after gate Ready, release builds only, `auto_check_updates`, `now − last_update_check_ms
≥ 6 h`, `now ≥ update_rate_limit_reset_ms`; silent unless `Available` (sheet shown once per version per process).
Manual: Settings › Info › Check for updates (always runs, ignores throttle, shows all outcomes). Both write
`last_update_check_ms` on HTTP 200.

**Changelog screen** shows the bundled CHANGELOG (UI-36); the update sheet shows the release body.

---

## 8. Localization

### 8.1 Mechanics
- Default `values/` = English, `values-ja/` = Japanese. `androidResources { generateLocaleConfig = true; localeFilters += [en, ja] }`
  (already configured) + `res/resources.properties` `unqualifiedResLocale=en`.
- In-app picker (SET-01): System → `setApplicationLocales(LocaleListCompat.getEmptyLocaleList())`, English → `en`,
  日本語 → `ja`; labels always in their own language (`language_english`="English", `language_japanese`="日本語", both
  `translatable="false"`). `MainActivity` extends `AppCompatActivity`; manifest declares
  `AppLocalesMetadataHolderService` with `autoStoreLocales=true` for API < 33. `app_locale` mirrors the choice.
- Shared code returns enums/data; formatting happens in the app (`ui/format/` helpers for durations, sizes, dates).

### 8.2 Key convention
- snake_case of the Flutter ARB key: `albumCount` → `album_count`, `noMatchingSongsFound` → `no_matching_songs_found`,
  `mfxLoFi` → `mfx_lo_fi`, `eqPop` → `eq_pop`. Acronyms split per word (`importM3u` → `import_m3u`).
- Placeholders → positional (`{name}` → `%1$s`, ints → `%1$d`); `%` literals → `%%` in formatted strings; escape `'`,
  `"`, leading `@`/`?`; preserve leading spaces with ` ` (`sync_duration`).
- ICU plurals → `<plurals>`: `album_count`, `artist_count`, `playlist_count`, `song_count`, `track_count`, `plays_count`,
  `listens_count`, `backup_restored_favorites`, `backup_unmatched_songs`; en `one`/`other`, ja `other`. `=0` cases
  (`listens_count`) → separate `listens_never` chosen in code.
- Widget keys keep their existing names (`widget_*`).
- New keys (formerly hardcoded) use feature prefixes: `gate_*`, `onboarding_*`, `snackbar_*`/`sync_*`, `update_*`,
  `debug_*` (debug-only strings may live in `src/debug/res`), `notification_*`, `auto_*`, `a11y_*`.
- Process: P1 generates all 429 keys (en+ja) from `docs/audit/strings.tsv` by script; P5 tasks add **new** strings to
  `AR/values/strings_<feature>.xml` + `AR/values-ja/strings_<feature>.xml` (disjoint files); P6 merges them into
  `strings.xml` and translates missing ja.

### 8.3 Formerly hardcoded strings that become resources (audit/ui §13.1, audit/settings §10)
Gate screens (loading slow, failed to load + explanation + hint, Force close, Clear data & retry, Access to music files
+ body, Grant permission); onboarding wordmark "SONORA" (`translatable=false`); folder configured / imported N
snackbars; "Sync reminder postponed for 1 month."; "Remind Next Month"; " in Xms"; "Library and settings cleared
successfully!"; "No playlists created yet"; `Added "x" to y.` / `Removed "x" from y.`; `Removed "x" from playlist.`;
"Sharing N songs"; "(orig.)"; route not-found texts; "DEV" (`translatable=false`); "No changelog available.";
updater strings (§7); "Close player"; Auto root labels & "N songs"; "Copy Performance Benchmark Logs" etc. (debug only);
weekday names for most-active-day; About footer.

---

## 9. Decisions & deviations

### 9.1 Bugs fixed (not copied)

| # | Flutter behaviour | Kotlin |
|---|---|---|
| D-01 | Danger zone clears prefs only; files, covers, cache, in-memory settings survive; message overstates | Full wipe (SET-08) |
| D-02 | Custom EQ switch off → `resetAllMfx()` (resets speed/preset/toggles) | Only disables custom EQ |
| D-03 | Up Next swipe removes first entry with same song id; original queue drops all same-id entries; no undo | Entry-uid based removal + Undo |
| D-04 | Mini player swipe callbacks named inversely | Finger direction: left = next, right = previous |
| D-05 | Seek bar wraps minutes at 60, no hours | `h:mm:ss` ≥ 1 h |
| D-06 | `pause_on_disconnect=false` ignored (just_audio always pauses); resume-on-connect racy | Setting honoured; flag set before pause |
| D-07 | Swipe-down stops & clears queue with no undo | Undo snackbar 4 s |
| D-11 | Unshuffle uses stale broadcast position (audible jump) | Live position, no reload when possible |
| D-12 | Repeat-all wraps to window start | Wraps to logical start |
| D-13 | Reorder outside window restarts current track | `moveMediaItem`, never restarts |
| D-15 | Related tab enabled by artist OR album match, content needs artist | Enabled iff content non-empty |
| D-16 | Related / Stats top-song tap queues whole library | Queue = the visible list |
| D-17 | Song info audio group visibility uses `replayGain` vs rows | Shown iff a row has data |
| D-18 | Top playlists count raw ids incl. missing | Existing songs only |
| D-19 | Directory sync exception returns `[]` (empty library UI) | Returns cache |
| D-20 | Background-extracted art appears only on next sync | Rows patched when extraction finishes |
| D-21 | Embedded art files leak on every re-parse; favorite date/seed lost on re-parse | Stable file per song id; carry-over by path |
| D-22 | Artist images: pref shadows file, native writes unread dir, "any image" fallback | Single Room table, no "any image" fallback |
| D-23 | Artist sort `songs` falls back to name | Implemented |
| D-24 | Playlist id ms collisions | Bump until unique |
| D-25 | M3U import suffix match (`a.mp3` ~ `ba.mp3`), unsanitized export name | Exact path / exact file name; sanitized |
| D-26 | Favorites lost when MediaStore id changes | Relink by file path |
| D-27 | LRC `.5` = 5 ms; `[offset:]` ignored | Decimal fraction; offset applied |
| D-28 | Changelog fetched from GitHub raw `main`, no offline | Bundled asset |
| D-29 | Stats JSON non-atomic, one bad key resets all | Room transactions |
| D-30 | Android Auto | Dropped (D-52) |
| D-32 | Empty/unmatched voice search plays first artist | Shuffle whole library |
| D-34 | System back in NP sub-views closes the whole sheet | Back → player view first |
| D-35 | Album/Artist opened from NP as nested sheets; artist→album imperative push | Collapse NP + push route |
| D-36 | `last_sync_time` stored as English 12 h string | Timestamp stored, formatted at display in locale |
| D-37 | Update "Cancel" doesn't cancel download; no integrity check; checks every launch, unthrottled | §7 |
| D-38 | `syncLibraryLegacy` wiping, sort pre-sort with unused keys, `metadata_version` | dropped |
| D-39 | Playlist-selector single mode / sync snackbars hardcoded English | resources |

### 9.2 Intentional behaviour/identity changes

| # | Change |
|---|---|
| D-08 | Media notification custom buttons: Close when no timer; +1 min & End timer when timer active (Android 13+ shows only 2). |
| D-09 | Media3 default foreground policy (notification dismissible while paused → acts as Close) instead of permanent foreground. |
| D-10 | Media3 default media-button handling (double-tap headset hook = next) accepted. |
| D-14 | Sleep timer notification actions run in the service without opening the app; chronometer countdown instead of 1 s reposts. |
| D-31 | "Open folder" strategies reduced to: Samsung My Files, ACTION_VIEW directory mime, DocumentsUI tree with initial URI, storage settings; `<queries>` limited accordingly. |
| D-33 | Widget uses Sleeve color tokens (no Material You dynamic colors); layouts/behaviour unchanged. |
| D-40 | Visual identity: Sleeve (DESIGN.md) — Bricolage Grotesque only, Fog/Ink/Cobalt/Label/Moss palette, morphing Pulse button, wavy seek bar, flat tinted backdrop replacing blurred cover by default. |
| D-41 | Color source gets a 4th option **Sleeve** (new default; Flutter default was Album art). Album-art seed uses Palette vibrant→dominant (Flutter: mean color) → themes look different by design. Default accent `#2A44D4` (Flutter `#7C4DFF`). |
| D-42 | Navigation: adaptive nav bar/rail with library tabs instead of an in-page TabBar; Now Playing is one overlay (§6). |
| D-43 | Updater: universal APK + checksum + PackageInstaller session; ABI chooser removed; pre-release channel added. |
| D-44 | Persist playback position every 15 s while playing (Flutter: only on events). |
| D-45 | Permission gate offers "Open settings" when permanently denied. |
| D-46 | No in-place data migration from the Flutter app (different applicationId); backup import is the path. |
| D-47 | Images: Coil caches replace ThumbnailStore/ImagePreflight (no 128 px PNG files). |
| D-48 | Superseded by D-49: stats, playlists and favorites relink by path. |

### 9.3 Flutter quirks fixed in the port (2026-11-11, maintainer: "no Flutter bugs")
| ID | Flutter behaviour | Port |
|---|---|---|
| D-56 | `AC/DC` split into two artists | separators need surrounding whitespace (LIB-09) |
| D-57 | no album-artist tag; albums grouped by name + artist guesses; unknown-artist songs lose their album | `Song.albumArtist` from MediaStore/tags; group by (album, album artist ?: primary artist); unknown artist keeps its album |
| D-58 | volume ≤ 0.05 restored to 1.0 after a fade | exact pre-fade user volume restored |
| D-59 | ReplayGain clip guard used the track peak in album mode; seeking to 80 % counted as a complete listen | album peak in album mode; recent/complete milestones count listened time |
| D-60 | total duration dropped minutes when hours present; MediaStore track stored raw (disc×1000+track); no accent/width/kana folding in search; `recent` sort by file mtime | `1h 0m 5s`; `TrackNumbers.split` → disc + track; NFKC + diacritics + katakana→hiragana folding; MediaStore `DATE_ADDED` (folder scan: first-seen time) |
| D-61 | repeated "play next" stacked LIFO | FIFO play-next block |
| D-62 | repeat mode reset on restart | persisted (`repeat_mode`) |
| D-63 | a broken file stopped playback | skipped, playback continues, UI notified |
| D-64 | onboarding forced the greeting on with the name "User" | greeting only when the user enters a name (P5-02) |
| D-65 | no in-app nightly updates | Nightly update channel for experimental users (§7) |

Deliberately kept (design, not bugs): ReplayGain never amplifies above 1.0 (avoids clipping); the sleep timer is not persisted across restarts; stats rows remain for deleted playlists; "next" on the last song with repeat off restarts it.

### 9.4 Dropped
iOS (Documents/Music import, `addMusic*` flows — strings kept only if reused), Windows (audio_service_win,
just_audio_windows, Windows volume default 0.1), `QueueScreen` (unrouted), `SongActivityView.recentlyPlayed` song-tab
branch, `openStats`, Hero tags without sources, `saveQueueIds`/`saved_queue_ids.json`, `legacySyncLibrary`, sync
benchmark/perf logs (debug screen shows sync duration only), `scanFile`, `getMediaVolume`, `getDeviceAbi`,
`stopForegroundService`, flutter_local_notifications boot receivers, `deleteSong` (no UI caller), "Clear app data & retry"
kept only on the error gate. **DevBadge kept** (debug builds). **Debug caches screen kept, debug builds only.**

---

## 10. Known gaps & risks

| # | Risk | Mitigation |
|---|---|---|
| R-01 | ReplayGain via player volume lands ~one buffer late at gapless boundaries | Accept; option: custom `AudioProcessor` gain stage later |
| R-02 | Pause-on-duck needs custom focus handling; interaction with Media3 internal focus | Switch `handleAudioFocus` per setting; Robolectric test |
| R-03 | Equalizer availability/OEM quirks; session id changes | Recreate on `onAudioSessionIdChanged`; hide EQ if creation fails |
| R-04 | Large queues (10k+) over MediaSession binder | Sliding window kept (PLAY-08); test with 10k items |
| R-05 | SAF tree URI → filesystem path conversion for SD cards/OEM volumes | Fallback DocumentFile scan; store both path & URI |
| R-06 | jaudiotagger speed/compat on large libraries; `File` access to non-media files on API 30+ | MediaStore primary; fallback only when MediaStore empty |
| R-07 | Song id = MediaStore `_ID` may change on re-index → playlists/stats lose refs | Backup matcher; favorites relink by path (D-26); playlists, stats and favorites relink by file path (D-49) |
| R-08 | Material3 1.5.0-rc01 API churn (expressive) | Pin; isolate expressive usages in `ui/components/` |
| R-09 | Navigation 3 + predictive back + shared elements maturity | Keep NP overlay outside NavDisplay |
| R-10 | PackageInstaller flows differ by OEM; first install of KMP build over Flutter impossible (different id) | Browser fallback; README explains side-by-side |
| R-11 | GitHub unauthenticated rate limit 60/h/IP | 6 h throttle + reset-time persistence |
| R-12 | Backup compat drift if Flutter changes schema after 1.28.1 | Fixture from 1.28.1 in tests |
| R-13 | Palette seeds differ from Flutter mean colors | Accepted (D-41); ContrastTest fallback |
| R-15 | Per-app locale on API < 33 requires AppCompat + autoStoreLocales | MainActivity is AppCompatActivity |
| R-16 | Visualizer needs no RECORD_AUDIO: it analyses the audio the app already plays (D-100) | Resolved |
| R-17 | Routers with client isolation / mDNS filtering (guest networks) block DSYNC-02 | Manual IP:port entry; phase-4 hotspot fallback once built (deferred, D-74) |
| R-18 | Android 15 caps `dataSync` foreground services at ~6 h per 24 h | Resume by re-planning (DSYNC-13); show the limit if hit |
| R-19 | SAF `createDocument` is slow for thousands of files (one binder call each) | Create folders once, stream into each document; acceptable for typical libraries, measure in phase 3 |
| R-20 | Replace deletes the receiver's file | Only after verify + scan; system confirmation in MediaStore mode; stats/favorites/playlists moved first |

### Open questions
- **Q-1 → D-49 (resolved 2026-11-10):** when MediaStore ids change on re-index, playlist entries, stats and favorites relink by file path.
- **Q-2 (open):** new signing key + applicationId; Flutter users install side by side and migrate via backup v1 import.
- **Q-3 → D-50 (resolved):** all Japanese strings may be retranslated for natural, native phrasing (not literal).
- **Q-4 → D-51 (resolved):** no "Skip this version" in the update sheet.

### Decision log (post-plan)

- **D-52 (2026-11-10):** Android Auto dropped at the maintainer's request: no browse tree, artwork provider, car descriptor or voice-search filter (AUTO-01..07 removed). The playback service stays a `MediaLibraryService` for system/controller access.
- **D-53 (2026-11-10):** a lyrics sidecar containing only metadata tags counts as "no lyrics" (Flutter showed an empty lyrics view).
- **D-54 (2026-11-10):** releases are triggered by a `release: X.Y.Z` commit on main (tag `vX.Y.Z` is created by the workflow); a nightly workflow publishes a rolling `nightly` pre-release (version `<next patch>-nightly.<date>+<sha>`) that the updater ignores because its tag is not a version. All GitHub Actions on their latest majors (Node 24).
- **D-55 (2026-11-10):** on API 30+ lyric sidecars and artist images (non-media files) are read through the user's picked folder (SAF tree URI index), since direct file access can't see them. Shared host tests load the bundled SQLite native for the build machine from `sqlite-bundled-jvm`.
- **D-74 (2026-11-15):** no QR code for now, so the phone-hotspot fallback (DSYNC-14, phase 4) is deferred; same Wi-Fi + manual IP:port entry only. Superseded in part by D-76: QR joining exists; DSYNC-14 itself stays deferred but is no longer blocked on a QR code.
- **D-76 (2026-12-05):** QR joining for Jam and device sync (ROADMAP rank 20). The host shows a QR next to the 6-digit code; the QR is `sonora://jam?h=<host>&p=<port>&c=<code>` or `sonora://sync?h=<host>&p=<port>&c=<code>` (strict parser: exact keys h/p/c, 6-digit code, valid address, at most 120 characters, anything else is rejected). It carries only what the screen already shows (address + the one-time code, which stays just the J-PAKE password, D-73; no key, no device id). Guests scan with CameraX + ZXing core (no ML Kit / Play services); a QR is encoded with ZXing core. `CAMERA` is requested with an in-app explanation ("used only to scan a join code, never to take or save photos"), only when the scanner opens, the camera runs only while the scanner is shown, no frame is stored; `uses-feature camera required=false`. Denied or no camera: the screen explains and falls back to typing the 6-digit code, which keeps working everywhere. Anyone who sees the QR can join like with the code, so it follows the code's lifetime (new code = new QR; hidden when the code is used up).
- **D-78 (2026-12-05):** Jam recap and "pass the aux" (ROADMAP rank 23). Recap: each device keeps, in memory only, who was in the Jam (the display names the protocol already shares: the host's name and the guests' hello names; a guest knows only the host and itself), how long it ran and the songs that played in order (a song counts when the Jam state plays it and it differs from the last counted one). When the Jam ends (host ends, host gone, or this phone leaves) a dismissable sheet shows it, with "Save as playlist" which creates a local playlist of the played songs this phone has (matched like Jam playback). Nothing is uploaded or persisted; closing the sheet forgets it. Aux: the host may hand queue control to one connected guest and take it back (host Jam screen, headphones button per guest). The holder may add songs and play/pause/skip whatever the two guest permissions say; at most one holder; kicking the holder takes it back; a dropped holder keeps it for its 30 s reconnect. Wire: additive optional `auxGuestId` in `JamState` (protocol stays 1, no new frame types): builds that do not know it ignore the field, so their guest gets no extra rights; a frame without it means nobody holds it. The permission check stays on the host.
- **D-79 (2026-12-05):** computed loudness storage (roadmap rank 40, PR 4b), Room v7: `songs.r128_track_lufs`, `r128_peak`, `r128_blocks`, `r128_state` (0 never, 1 done, 2 failed), `r128_file_sig` (`size:mtime`), `MIGRATION_6_7`, `MigrationTest` 6 to 7 (earlier chain tests now run to v7). A result belongs to the file signature it was computed from: a rescan keeps the values while path, size and mtime are unchanged and drops them (state 0) when the file changes; writes are guarded by id, path, size and mtime so a stale decode cannot overwrite a newer row. Pending = untagged (tag scan found no ReplayGain gain) and never scanned; failed files are not retried until they change. Values are never written to the audio file. The scan worker, the ReplayGain fallback and the UI follow in later PRs (docs/AUDIO_DESIGN.md §4).
- **D-90 (2026-12-05):** computed loudness as ReplayGain fallback (roadmap rank 40, PR 4d). `ReplayGainInfo.source` (`Tag` | `Computed`). `ReplayGainMath.withComputed` is applied to the library songs flow: a song with a gain tag keeps it (tag first); an untagged song with a stored R128 result gets `trackGain = -18 - LUFS` and the scan's sample peak. The album gain is the block-weighted energy mean of the album's tracks (`R128Meter.albumLufs`) and is offered only when every track of that album has a computed result; albums are bucketed by album name + album artist (else artist), and songs without a real album name get a track gain only. Playback, the media item extras and `ReplayGainMath.multiplier` need no change. Computed info is never persisted as tag values (`Song.toEntity` writes only `Tag` info to `rg_*`) and nothing is written to files. SongInfo shows a "Gain source" row (File tag / Computed). The ledger's "no ReplayGain" rule counts a computed gain as covered and shows a "Computed loudness" row with the number of songs that use it.
- **D-80 (2026-12-05):** background loudness scan (roadmap rank 40, PR 4c). `R128ScanWorker` (WorkManager, unique work `r128_scan`, KEEP) measures EBU R128 loudness of untagged songs with `LoudnessScanRunner` over a platform-codec `PcmDecoder` (MediaExtractor + MediaCodec; 16-bit, 24-bit packed, 32-bit and float PCM; no bundled decoder). Constraints: charging, device idle, battery not low, storage not low. Each song is stored when finished (checkpoint) and the run stops on `isStopped`/cancellation, losing at most the song in flight; a run ends after 8 minutes and retries so JobScheduler's job limit is never hit. Undecodable files are stored as failed and left alone until they change. It is queued whenever untagged, never-scanned songs exist (observed from the pending count, so after every sync) and cancelled when none remain or the setting is off. Settings: `scan_loudness` (default on, per device, not in backups) on Settings > Sound, plus "Scan loudness now", which replaces the waiting job with one that drops the idle requirement but keeps charging, battery and storage. Nothing is written to audio files. The computed values do not yet affect playback (PR 4d).
- **D-89 (2026-12-05):** embedded chapters (roadmap rank 46, PR 5e), read-only and on demand. `ChapterReader` (commonMain, pure, never throws) reads ID3v2.3/2.4 `CHAP` frames (title from the `TIT2` sub-frame; ISO-8859-1/UTF-16/UTF-8; tag-level unsynchronisation) and the MP4 Nero `chpl` atom under `moov/udta`; chapters are sorted by start, duplicate starts dropped, blank titles numbered, each end is the next start. The Song info sheet shows a "Chapters" group (virtual CUE tracks excluded); tapping a row seeks (file offset minus the clip start) only while that song plays. Chapters are NOT stored in `cue_tracks` and NOT turned into virtual songs: no schema change, no scan-time cost, no new id space. Left for later: QuickTime chapter text tracks, scan-time persistence / chapter-as-track playback, chapter markers on the seek bar.
- **D-91 (2026-12-06):** folder browser (roadmap rank 41) ships read-only first. The tree is built from `Song.filePath`, so it works with the existing library and needs no storage permission; paths are normalized (`/` separators) and browsing starts at the common ancestor of all songs. Rename, move and delete are deliberately not in this step: the owner approved `MANAGE_EXTERNAL_STORAGE` for them, but they need the in-app rationale screen before the system settings jump, a confirmation dialog per operation, MediaStore/rescan handling so favorites, playlists and stats follow a moved file, and a device to test on. They follow in a separate change; until then the manifest does not request the permission.
- **D-87 (2026-12-05):** CUE sheets (roadmap rank 46, PR 5d), Room v9: `cue_tracks` (`virtual_id` PK, `file_path` of the parent audio file, `cue_path`, `track_no`, `title`, `artist`, `album`, `album_artist`, `genre`, `year`, `start_ms`, `end_ms?`, `source`), `MIGRATION_8_9`, `MigrationTest` 8 to 9 (earlier chain tests now run to v9).
  - **Discovery:** only in a SAF tree picked with `FolderPicker` (`scanFolderUri`); `TreeCueSheetSource` walks it for `.cue` files (at most 1 MB each), decodes them with `CueText` (UTF-8 +- BOM, Shift-JIS, windows-1252) and `CueVirtualSongs.index` parses them with `CueParser`. It runs at the end of `LibraryRepository.sync` when `cue_scan` is on and replaces the table only when the rows changed; a failure never fails the sync. MediaStore-mode libraries (no picked tree) get no CUE support.
  - **Matching (`CueMatcher`, pure):** single-FILE sheets only (multi-FILE sheets are ignored). The FILE entry is resolved against the sheet's folder (relative subfolders and `..` work), ignoring case and slash style; else the same name without extension in that folder (sheets say `.wav` for a `.flac`); else the sheet's own name. An ambiguous name matches nothing; a file keeps the first sheet in path order. A file of unknown length gets no rows.
  - **Virtual songs:** while `cue_scan` is on and `cue_single_file` is off, `LibraryRepositoryImpl.songs` replaces each parent file by its tracks (at the parent's position, track order). The song id is negative (FNV-1a of the lower-cased parent path and the track number, 62 bits, so it never meets a positive scanner id and is stable across rescans); `filePath` stays the parent's so playback opens the file; title, artist (track PERFORMER else sheet PERFORMER), album, album artist, genre, year and track number come from the sheet; `durationMs` is the track length; `clipStartMs`/`clipEndMs` hold the slice (the end is always set, the last track ends at the file's length, clamped when the file is shorter than when the rows were stored), so `QueueController.toMediaItem` plays it with a `ClippingConfiguration` and positions, stats and scrobbles are track-relative. The `songs` table and its `file_path` unique index are never touched; `getSong(id)` resolves virtual ids whatever the settings say (a saved queue may hold one).
  - **Identity:** favorites, ratings and stats of a virtual track key on its negative id with the parent path; the by-path relink queries skip `song_id <= 0`, otherwise every track would fold onto the parent file's id. The playback service does not apply `song_cues` user cues to a virtual track and the Song info sheet hides the cue editor for it.
  - **Settings:** Settings > Library, `cue_scan` (default off; turning it on rescans) and `cue_single_file` (default off, needs scan; the parent file is shown as one song again without a rescan). Per device, not in backups. A per-album override is not built yet; the switch is global.
  - **Not sample-gapless:** each track is its own clipped media item, so a CUE album does not play gaplessly across track boundaries (each item re-seeks the file); only the crossfade settings can mask the seam. Measure on a device before claiming otherwise. Fallback if it proves unacceptable: play the whole file as one item and present the virtual metadata from the position.
- **D-86 (2026-12-05):** EXPERIMENTAL overlapping crossfade (roadmap rank 45, PR 2b), off by default; with it off nothing changes. Setting `overlap_crossfade` (default false, per device, deliberately not in backups like its sibling `fade_between_songs_seconds`), Settings > Playback, row "Overlap (experimental)" under "Fade between songs", whose length it reuses (fade 0 = no overlap). `CrossfadeController` (androidApp) plans each natural transition with `CrossfadePolicy.decide` (re-checked when the fade starts) and `CrossfadeStateMachine` (commonMain, JVM-tested: Idle, TailPending, TailReady, Fading; stale steps are ignored). Messages from `player.createMessage` (no polling): at T-(fade+5 s) a second ExoPlayer is built by `PlayerFactory` (`handleAudioFocus = false`, the primary's audio session id, the primary's speed, its own `AudioChain` because a processor instance cannot serve two sinks) holding the outgoing item clipped to its last fade+5 s (on top of any cue clip), prepared paused, with the outgoing item's ReplayGain/preamp applied through its own gain processor; at T-fade the tail seeks to the matching position and plays, the primary does `seekToNextMediaItem`, and equal-power gains (in = sin, out = cos) run off the incoming item's position (primary through `VolumeComposer.transition`, tail through its player volume = user x fade x cos), after which the tail is released. `TransitionFader` is suspended while the controller owns the ramp. Session, notification, scrobble and queue see an ordinary early item change; `ListenStatsRecorder.expectEarlyCompletion` makes that transition count as Completed. Pause pauses both; seek, skip, queue replacement, a player error or switching off aborts the plan (a running fade ends at once, no overlap). If the tail is not ready at T-fade the transition is the ordinary one (with the existing fade). Not covered: Jam guest and repeat-one (policy), sleep-timer countdown shorter than the fade. Unverified on a device: hand-off glitch size, a shared audio session id with two AudioTracks on OEM ROMs, Bluetooth latency, Doze behaviour.
- **D-85 (2026-12-05):** headphone crossfeed (roadmap rank 33, PR 3d). Bauer/bs2b-style two-term mix with a 700 Hz one-pole low-pass instead of a full bs2b biquad pair, because it keeps mono bass at unity and is trivially allocation free. Headphone detection is automatic (`AudioManager` output devices + `AudioDeviceCallback`, no permission) but Bluetooth A2DP cannot be told from a speaker, so the "Headphones only" switch can be turned off. Crossfeed sits after the parametric EQ in the chain (the gain stage stays first). Not in backups, like the other KMP-only audio settings.
- **D-88 (2026-12-05):** per-output audio profiles (roadmap rank 48, PR 3e). Key is `AudioDeviceInfo` type plus `productName` (no permission, `AudioDeviceCallback`). Stored as one JSON value in the settings DataStore (not Room: tiny, no queries) and left out of backups like the other KMP-only audio settings. When several outputs are active the external one wins (Bluetooth, then USB, wired, HDMI, built-in speaker); only that output's profile is considered. A profile overlays the global settings in a flow handed to the EQ and crossfeed controllers, so clearing it restores the user's own settings with no saved copy. A profile's crossfeed ignores "headphones only". The volume cap is a ceiling on the in-app player volume, not the system volume, and the preamp feeds the gain stage.
- **D-84 (2026-12-05):** skip-based cue suggestions (roadmap rank 42, PR 5c), no schema change. `CueSuggestions.suggestStart` (pure, commonMain): from the song's `play_events` rows with reason Skipped (newest 200; `end_position_ms` is where it was left), a start cue is suggested when >= 3 skips lie within +-2 s of one skip and inside the first 20% of the song; the median of the largest such group, never under 1 s. It runs only when the Song info sheet opens (`CueRepository.suggestedStart`, one bounded query; nothing on the playback path) and only for songs with no `song_cues` row, i.e. a user cue or a dismissal is never overridden. A hit is stored as `source = suggested` (never plays, `userCues` ignores it). Accept rewrites the row as the user's start cue; Dismiss rewrites it as `source = dismissed` (marker; the offset is kept, it is not suggested again and never plays). A user cue written later replaces the marker. The sheet shows "Suggested start: m:ss" with Accept and Dismiss above the cue rows. Skips of songs that have a user clip are clip-relative, which is why none is suggested for them.
- **D-82 (2026-12-05):** user cue points (roadmap rank 42, PR 5b), Room v8: `song_cues` (`song_id` PK, `file_path`, `start_ms`, `end_ms?`, `source` user|suggested), `MIGRATION_7_8`, `MigrationTest` 7 to 8 (earlier chain tests now run to v8); the row is relinked by path after a rescan like ratings and wiped with the other user data. Only `source = user` rows play: `CuePoints.clipOf` turns a cue into a clip for the song's file (a start within 1 s of zero is no start, an end within 0.5 s of the file end is no end, a clip under 1 s or a start past the end degrades to the whole file instead of breaking playback). `QueueController.toMediaItem` adds a `ClippingConfiguration` from the nullable `Song.clipStartMs/clipEndMs`, so the player's positions, duration, seek bar, listen stats and scrobbles are relative to the clip and the song's length for them is `Song.playbackDurationMs`; the clip fields are set only on the songs the playback service builds items from, never stored on the song. **Jam:** cue points are ignored while this phone hosts or has joined a Jam (the app shell mirrors the Jam state into `JamClipPolicy`, the service reads it when it builds items), so the host sends and plays the unclipped song and guests keep one timeline; items already in the queue when a Jam starts keep their clip until the queue is reloaded. A cue edit refreshes the queue's song cache; it plays from the next time the song is loaded into the queue (the sheet says so). **UI:** Song info sheet, group "Cue points": start and end rows with the value, "Use current position" (enabled only while that song is the playing one; the file position is the clip start plus the player position) and "Clear"; a start or end that leaves less than 1 s is refused with a message. The remembered resume position stays per file and is clip-relative. Skip-based suggestions (5c), CUE sheets (5d) and chapters (5e) follow (docs/AUDIO_DESIGN.md §5).
- **D-81 (2026-12-05):** gain stage (roadmap rank 40, PR 4e). `SonoraGainProcessor` (first in `AudioChain`, PCM_16BIT and PCM_FLOAT) applies one linear factor = ReplayGain multiplier (PLAY-10 math incl. its peak guard) x user preamp (`GainMath.compose`, preamp clamped to +-12 dB, total capped at +18 dB), with a memoryless soft-knee limiter (`GainMath.softLimit`: pass-through up to 0.9 full scale, tanh curve above, output never exceeds full scale) whenever the factor is above 0 dB; a cut is never limited. `VolumeComposer` no longer holds ReplayGain (player volume = user x fade x transition), which removes R-01: the factor used to be set on the player when the item transition was reported, up to the audio sink buffer after the new track's first sample. Switching: `QueueController` rebuilds a `ConcurrentHashMap<periodUid, Gain>` (`GainSchedule`) at every `onTimelineChanged` from the ReplayGain tags in the item extras; `GainAwareAudioRenderer` (a `MediaCodecAudioRenderer` subclass swapped in by `SonoraRenderersFactory`) queues the period uid in `onStreamChanged` and applies its gain in `onProcessedStreamChange` on the playback thread, i.e. when the renderer starts feeding the new stream to the processor (the first stream after enable is applied at once). The FFmpeg extension renderers are not hooked (their class comes from the Jellyfin AAR by reflection); for them, and as a correction after seeks and position resets, `QueueController` ramps (5 ms) to the current entry's gain at the item transition, so the switch there can still be late by up to the sink buffer. Player-level changes (mode, preamp) ramp; a flush adopts the target at once. The processor stays active once configured (a gain that changes later cannot reconfigure the sink). Preamp: `QueueController.preampDb` exists but no setting or UI yet (stays 0 dB). Unverified on a device: gapless-boundary gain timing, whether the limiter is audible on real material.
- **D-83 (2026-12-05):** overlapping crossfade policy (roadmap rank 45, PR 2a; pure logic, no playback wiring yet). `CrossfadePolicy` decides per transition: no overlap for the same album (gapless stays), repeat-one, Jam guest, a manual skip (the incoming track only fades in), a track (either side) shorter than 3x the fade, or a sleep timer ending inside the fade. Equal-power gains: out = cos, in = sin of progress*pi/2. Schedule: tail player built at T-(fade+5 s), fade starts at T-fade, both clamped to 0. Fade length is an input (default off, experimental); PR 2b adds the controller.
- **D-77 (2026-12-05):** star ratings and rule-based smart playlists (roadmap rank 38), Room v6 (`song_ratings`, `smart_playlists`, `MIGRATION_5_6`, `MigrationTest` 5 to 6).
  - **Rules** (`shared/library/SmartRules.kt`, pure): fields artist, genre, format, year (range, either end open), rating, play count, sample rate (at least / at most), last played and date added (older than / within N days), favorite (yes/no). A list matches **all** or **any** of its rules; the result is sorted by title. Artist matches the full artist, any credited artist (`ArtistParser`) and the album artist, case-insensitive. A song never played counts as "last played older than N days" and never as "within". A song with no known added date is in neither added bucket. Songs missing the value of a rule's field (no genre, year or sample rate) do not match it, except "is not". Invalid rules are skipped and a list without a valid rule matches nothing (never the whole library).
  - **Live:** the playlists tab and the list screen re-evaluate over the shared songs flow, the stats snapshot, ratings and the list definitions; counts are therefore always current. The three built-in smart lists (recently added, never played, most played) are unchanged.
  - **Ratings** are keyed by song id plus file path like favorites. They are shown and set as a star row in the song actions sheet (tap the current rating again to clear).
  - **Backup:** neither ratings nor smart playlists are in backup v1 or device sync. A new optional backup field would be additive, but restore remapping, the golden export test and the sync merge rules need their own change; v1 files stay byte-compatible with Flutter 1.28.x meanwhile. Wipe (SET-08) clears both tables.
- **D-75 (2026-11-15):** device sync as built, where it differs from or refines §4.12:
  - **Timeouts (DSYNC-02/04):** the sender's socket waits 10 s for pairing to start, 15 min idle between requests (the receiver is choosing files) and 30 s inside a request; the client uses 30 s.
  - **Choosing the sender (DSYNC-02):** the receiver lists discovered senders by name, the user picks one (automatic if only one), then types the code. The code is never tried on every sender, so wrong attempts cannot burn other phones' codes.
  - **Handshake (DSYNC-03):** the receiver's J-PAKE confirmation MAC is sent first.
  - **Ambiguous plan cases (DSYNC-08):** any receiver file of the same size whose quick fingerprint equals the sender's makes the item Present. Sender fingerprints are requested in batches of up to 200 ids.
  - **Replace order (DSYNC-12):** after the rescan, favorites/playlists/stats are relinked to the new song first, then the old file is deleted. Before deleting, the old song is re-read and must still match by path and tags; if not, both files are kept. On API 30+ MediaStore deletes go through `createDeleteRequest`; if the user declines, both files stay (links stay on the new file).
  - **Empty selection (DSYNC-09):** runs a data-only sync: settings, playlists, favorites and stats are applied and the 200 MB margin is not required.
  - **Rescan (DSYNC-13):** after the transfer the whole library is rescanned, not only the new folders.
  - **Destination (DSYNC-10):** a folder picked by a MediaStore-mode user is used for that transfer only and not persisted.
  - **Covers (DSYNC-07):** the sender collects cover images only from the audio file's own directory (not parent folders).
  - **Manifest on the wire (DSYNC-04):** the manifest (file list + data bundle) is sent after pairing as zlib-deflated JSON in `MANIFEST_PART{index, total, bytes}` frames (frame type 2, at most 1 MiB of data each, at most 64 parts), so large libraries fit while every control frame stays within 4 MiB. The receiver accepts parts only in order, caps the compressed manifest at 64 MiB and inflates at most 64 MiB; anything else is a protocol error. A sender whose manifest exceeds the caps answers `library_too_large` (receiver: "library too large", no retry). Protocol version stays 1 (unreleased).
  - **Wrong-code cool-down (DSYNC-01, D-73):** after the 3rd wrong code the code rotates and pairing is refused for a fixed 10 s (kept short on purpose: personal use). A receiver connecting meanwhile gets a "locked" handshake reply and shows "too many wrong codes"; the sender shows the remaining wait. Refused connections do not count as attempts.
  - **Leaving without DONE (DSYNC-04):** the receiver sends `DONE` only after files and data were applied. Cancel and failures close the connection without it, so the sender keeps waiting with the same code instead of reporting "sent", and a retry can reuse the code.
  - **Screen lifecycle:** preparing (sender walk), discovery, connecting and planning stop when the device sync screen goes to the background or is left; sending, transferring and applying continue under the foreground service. Discovery stops after 2 min (the found senders stay listed; "Search again" and manual entry remain).
  - **Rescan before applying (DSYNC-13):** the library is also rescanned when a Present file in the destination is not in the library, or the library lists a destination song whose file is gone (an earlier run stopped before applying), so the data bundle never matches against a stale library.
  - **Stats baseline (DSYNC-06):** the baseline advances only for songs that matched a receiver song; unmatched songs keep their previous baseline entry, so their plays are added once when they arrive later.
  - **Planning (DSYNC-08):** destination paths are compared ignoring case (the destination is case-insensitive); a New file of any type is fingerprinted when a same-size file exists; a lyrics or cover file whose audio files are all Present by tags in another folder (or outside the destination) is Present too, so no orphan sidecars are copied.
  - **MediaStore-mode senders (DSYNC-07):** on API 30+ scoped storage hides `.lrc`/`.txt` and images from `File.listFiles`, so a MediaStore-mode sender may offer no lyrics or covers (platform limit, as D-55).
- **D-69 (2026-11-15):** device sync is one-way (sender → receiver); no two-way merge.
- **D-70 (2026-11-15):** no Google Play Services: own LAN transport (NSD + TCP) with a hotspot + QR fallback instead of Nearby Connections; Bluetooth not used (too slow for music files).
- **D-71 (2026-11-15):** synced stats are added as the difference since the last sync from that sender (per-peer baseline), never as full totals, so repeated syncs don't double-count.
- **D-72 (2026-11-15):** if the receiver has the same song (tag match) in a different format, the sender's file replaces it (row status "Replace", selected by default); same song in the same format counts as present.
- **D-73 (2026-11-15):** the one-time code is a 6-digit PAKE password (J-PAKE), expiring after 5 min / 3 failed attempts; it is never used directly as an encryption key.
- **D-68 (2026-11-12):** Room schema was frozen at v3 for 1.0 and is now at v4 (`shared/schemas/4.json` is committed); every schema change requires a migration + MigrationTest.
- **D-67 (2026-11-11):** seek bar total = max(player length, scanned length, position); both sources under-report VBR MP3s without a Xing header (scanner measured 29.9 s for a 180 s file). Duration and position share media time at any speed; ExoPlayer uses MP3 index seeking.
- **D-66 (2026-11-11):** string resources stay split per feature (`strings_<feature>.xml`, en + ja); `strings.xml` stays generated from the Flutter audit. A parity test enforces identical key sets and format arguments.
- **D-92 (2026-12-06):** global ReplayGain preamp (follow-up to D-81 and D-88). `replay_gain_preamp_db` (DataStore double, default 0, per device, not in backups) is clamped to +-12 dB and snapped to 0.5 dB on write and read (`GainMath.normalizePreampDb`). `OutputProfiles.resolve` now yields the global preamp with no profile; `OutputProfile.preampDb` became nullable: null inherits the global value, a number overrides it. Profiles saved before this stored 0.0, which now reads as an explicit 0 dB override, so existing users hear no change until they pick "Global". The value reaches `QueueController.preampDb` through the existing `OutputProfileController.onResolved`, so no new wiring in the service. Not verified on a device: audible effect and limiter behaviour at +12 dB.
- **D-106 (2026-12-07):** headset button mapping and Bluetooth output details (ROADMAP rank 34). The owner approved `BLUETOOTH_CONNECT` with an in-app rationale (declared normally; it is API 31+ so older versions ignore it, and nothing runs without a tap). Headset buttons: remapping is done in `MediaLibrarySession.Callback.onMediaButtonEvent`, and only when double or triple press is not Default, so default behaviour is exactly Media3's. The multi-tap counter is a pure `ClickCounter` in commonMain (window 350 ms, ceiling at three, caller schedules the flush), which costs a remapped single press one window of latency; long presses are swallowed. Seek actions use +30 s / -10 s clamped to the track. Bluetooth details: only public `AudioDeviceInfo` data (type, sample rates, encodings, channel counts); the negotiated codec is OEM- and hidden-API territory, so it is deliberately not shown and no reflection is used. Empty lists are shown as "Not reported". Unverified on a device: real headset multi-tap timing across vendors, what AudioDeviceInfo reports for A2DP/LE devices, permission flow on Android 12+.
- **D-104 (2026-12-06):** folder file actions part 2: Move to... and multi-select (builds on D-103; permission, guard, trash and remap unchanged). Move reuses `FileMover` (rename, else copy + size + SHA-256 + delete original last), `Sidecars.find(includeFolderCovers)` and `FileNaming.uniquePath`; `MovePlanner` is pure and `MoveExecutor` undoes every step on any failure (also when the Room remap throws). A shared folder cover travels only if no other audio file would be left behind, and with several songs selected it counts the other selected songs as moving. Songs already in the destination are skipped, an all-skipped move is refused. The destination is an existing folder: either from the library tree (folders that hold songs) or a SAF-picked tree mapped to a path (`TreeUriPaths`, external storage only), which is simple because All files access already allows writing there; no new folder is created in v1. The multi-select reuses `SelectionState` and the look of `MultiSelectActionBar`, but with its own `FileSelectionBar`: the shared bar's queue, playlist, favorite and share actions would not fit next to the file actions. Long-press now selects (the sheet stays on the more button and has a Select row); the selection can hold songs from several folders. Still out: folder rename/move, recursive folder delete, creating a destination folder. Not verified on a device: the SAF picker on OEM builds, cross-volume move on an SD card, a large multi-select move (runs on one background coroutine, no progress UI), TalkBack on the new selection bar and picker.
- **D-107 (2026-12-07):** ListenBrainz integration removed (owner decision: "Remove ListenBrainz integration."; replaces the scrobbling part of UI-28b, ROADMAP rank 62 and the earlier decision that ListenBrainz is the one scrobbling target). Removed: `OnlineFeature.ListenBrainz` and its `online_feature_listenbrainz` switch, the scrobbler and its tests, `ListenBrainzFlushWorker`, the Keystore token store, the *ListenBrainz account* UI and strings (en/ja/tr), the `api.listenbrainz.org` host policy, and the `playing_now`/listen hooks in `ListenStatsRecorder`. Local stats (`play_events`, listening stats) are untouched, as are the other online features and the generic `OnlineClient`. Cleanup: `LegacyListenBrainzCleanup` runs at every start on `Dispatchers.IO` (idempotent, best effort): deletes `filesDir/scrobble/` (the AES-GCM token file `listenbrainz.token` and the queue `listenbrainz_queue.json`, plus `.tmp` leftovers), the Android Keystore key `sonora_listenbrainz_token` and the DataStore key `online_feature_listenbrainz`, so a linked account's token does not stay on the device. Backups never contained these settings (`online_feature_*` is not whitelisted); an old backup with such keys still restores, unknown keys are ignored (`BackupCodecTest`). Rank 63 (no Last.fm) stands; there is no scrobbling target now.
- **D-103 (2026-12-06):** folder file actions: rename and delete with an app trash, behind `MANAGE_EXTERNAL_STORAGE`. The owner approved the permission (ROADMAP permissions table: "To show your folders and let you rename, move or delete files and save cover art next to them. SonoraKMP only changes files when you ask."), so the manifest adds `MANAGE_EXTERNAL_STORAGE` with a targeted `tools:ignore="ScopedStorage,AllFilesAccess"` and `WRITE_EXTERNAL_STORAGE maxSdkVersion=29`; the app is sideloaded, so there is no Play policy review. Reading the library still needs neither. The permission is asked only when the user taps Rename or Delete, after an in-app rationale, and every action degrades to a dimmed row with the reason when it is missing; coming back from the system page without granting changes nothing. Delete uses the app trash instead of `MediaStore.createTrashRequest`: one code path for API 24 to 37, works for SD cards and any folder, no per-file system dialog, and the 30-day retention and Undo are ours (`TrashPolicy`, pure, `TrashStore` behind a small `FileOps` interface so all of it runs against an in-memory fake). The trash lives in `filesDir/trash`, so a file moved there from an SD card is copied, verified by size and SHA-256 and only then removed from its place; a failed step puts everything back. Rename is atomic on one volume and never overwrites (an existing name is refused; restore adds ` (2)`). The stored paths follow in ONE Room transaction (`RelinkDao.remapPath`) instead of a new mechanism: it re-points `file_path` of favorites, playlist entries, stats, ratings, cues, liner notes and the song row, and re-keys the user data of virtual CUE tracks (ids hash the path) with the existing `relinkFavorite/Stats/Rating/Cue/LinerNotes` collision rules; a stale song row sitting on the new path makes way, and the next sync's `relinkAll` merges whatever is left by path, so nothing is lost even when MediaStore hands out a new id. Deleted songs keep their data rows (paths) so a restore plus sync relinks them. Guard (`FileOpGuard`): no action on the playing item, none while Device sync or a mixtape receive runs (`DeviceSyncController.state` is not Idle), none without access, no delete of a virtual CUE track (it is a slice of an image file). A song's CUE sheet goes to the trash with it and is renamed with it (the `FILE` line is rewritten, UTF-8 sheets only so another encoding is never damaged); covers are renamed only when they carry the song's name, shared `folder.jpg` is never touched by rename or delete. Not in this version: Move to..., multi-select, folder move/rename, recursive folder delete (the pure `FileMover`, `Sidecars.find(includeFolderCovers)` and `FileNaming.uniquePath` are already in place for Move). Not verified on a device: the All files access page on OEM builds and Android 11 to 14, rename and trash on an SD card (cross-volume copy), the MediaScanner reaction (new MediaStore id after rename), TalkBack on the dimmed sheet rows, and the rationale on API 24 to 29.
- **D-102 (2026-12-06):** Mixtape handoff transport (roadmap rank 52, part 2; builds on D-96). Wire: `Hello.mixtape` (default false, so older apps omit it) and `Manifest.mixtape` (optional, null for a normal sync); no new frame type, no protocol bump. A sender with a mixtape offers it only to a receiver whose HELLO said `mixtape = true`; an older receiver gets the error `mixtape_unsupported` and nothing else. The offer's file list must equal the mixtape's tracks (id = track index) and its manifest must validate (D-96), on both sides, else `mixtape_invalid`. In mixtape mode the server serves no fingerprints and ends the session on any FETCH id outside the offer, before sending a byte; the client never asks for such an id. Pairing, J-PAKE, AES-GCM, the single-receiver rule and the one-way direction are unchanged. Receiver: a confirm screen (sleeve card, song count, MB, destination, space with the 200 MB margin) comes first; Receive writes through the existing safe-write sink to `Mixtapes/<playlist>/<file>` (planner paths, never overwriting), rescans, creates ONE new playlist in the sender's order (name clash gets " (2)"), with the sleeve note as its description; no data bundle is applied and nothing is deleted. Decline leaves without DONE. Sender: playlist menu > Send as mixtape > sleeve dialog (title, note, from) > the usual code screen; the route never falls back to a full library sync. The sleeve is plain text (never markup).
- **D-96 (2026-12-06):** Mixtape handoff (roadmap rank 52). Reuses the device sync pairing and AES-GCM channel (D-73), stays one-way like D-69, and is scoped: the sender serves only the chosen playlist's files (ids from its own mixtape manifest), the receiver adds one playlist and one folder (`Mixtapes/<name>/`), uses file names only (the sender's folders are dropped), renames on collision and never deletes or edits. Manifest limits: 2000 tracks, 4 GiB per file, 64 GiB total, 1 MiB JSON, audio extensions only, sleeve note 280 characters (plain text). The confirm screen is mandatory. Delivered so far: pure model/validation/planner in `shared/commonMain/devicesync/Mixtape.kt` and the `MixtapeConfirm` seam; the transport and UI followed in D-102.
- **D-101 (2026-12-06):** wake-up alarm (roadmap rank 50). One alarm is armed with `AlarmManager.setAlarmClock` (earliest of all alarms and snoozes), not `setExact*`: it needs neither `SCHEDULE_EXACT_ALARM` nor `USE_EXACT_ALARM`, wakes from Doze, shows in the system clock UI, and nothing polls. The manifest therefore adds only `RECEIVE_BOOT_COMPLETED` (re-arm after boot, also on app update and on time or zone change) and `USE_FULL_SCREEN_INTENT` (lock-screen display; on API 34+ the user must allow it in system settings, so it is asked with an in-app rationale and the alarm falls back to a heads-up notification). Alarms are a small JSON file in app-private storage (`alarms.json`, `AlarmStore`), not Room or DataStore: no schema migration, no coupling to settings, and the receiver reads it synchronously. It is NOT in backup v1 (the format is byte-compatible with Flutter's and an alarm is device-specific) and is deleted by the full wipe. Fire-time maths is wall-clock per day (`AlarmSchedule.nextFire`): a time inside the spring-forward gap rings at the shifted time (02:30 becomes 03:30), a time repeated in autumn rings once at the first occurrence; a one-off alarm switches itself off when it fires, a missed one (phone off) is skipped, a snooze that came due while off still rings within 10 minutes. Ringing goes through the existing playback service via the raw `PlaybackConnection` (a Jam guest's gate never swallows an alarm): the queue is replaced by the source (single song, playlist order or album track order) with repeat All, the in-app volume is set to 0 and ramped up in at most 30 steps (squared curve) to the user's volume (at least 0.4 so a muted app volume cannot silence the alarm), and put back exactly after Snooze or Dismiss. Each ramp step is a normal volume command and therefore persisted; a process kill in the middle of a fade can leave the saved volume low. If the player has not advanced after 12 s the system alarm sound (`USAGE_ALARM`, looping, same fade) rings instead. The alarm stops by itself after 15 minutes. Not verified on a device: Doze and OEM battery killers delaying or killing the alarm, full-screen intent behaviour on API 34+, foreground-service start from the alarm broadcast on API 31+, the boot receiver, audible ramp, and TalkBack on the editor.
- **D-100 (2026-12-06):** real audio visualizer (FFT) without microphone permission. The app owns its audio chain, so a read-only tap `AudioProcessor` after the gain stage, EQ and crossfeed sees exactly the PCM that is played; `android.media.audiofx.Visualizer` was rejected because it needs RECORD_AUDIO and only sees the mixed output. No manifest permission is added and none is requested; privacy: nothing is recorded, the analysis runs on audio the app is already decoding, only 32 band levels (a ring of about 3 s, in memory) leave the tap and they are never stored or sent. DSP is pure commonMain (`Fft`, `SpectrumAnalyzer`, JVM-tested); the tap publishes through `SpectrumBus` (Koin singleton). Timing: each hop is stamped with the time its audio is due out of the speaker, modelled as a FIFO of what was handed to the sink (a gap above 300 ms, i.e. a pause, keeps the lead the queue had); the UI reads the newest frame already due. Not modelled: playback speed (Sonic runs after the tap), Bluetooth output latency, underruns. Cost: ExoPlayer reads `isActive` only when the sink is configured, so the tap is in the chain exactly while the existing `show_visualizer` setting is on (default stays off), and then costs one buffer copy per buffer; the FFT runs only while a visualizer is registered (Now Playing visible, app STARTED, music playing, no reduce motion, no Battery saver). Turning the setting on or off applies from the next track. Limits: with audio offload or passthrough the PCM never reaches the app, so the tap does not run and the bars rest; the crossfade tail player has its own chain without the tap, so the bars rest during a crossfade tail. Left for later: pulse on the wavy seek bar or mini player. Unverified on a device: CPU and battery while visible, sync with audio latency on Bluetooth, gapless chain behaviour.
- **D-97 (2026-12-06):** Common ground (roadmap rank 51): the Jam can show "songs we all have" without anyone sharing a library. Opt-in twice and per Jam: the host's switch makes a 128-bit random session salt (memory only, new on every opt-in, never persisted, never leaves the encrypted Jam channel) and puts it in `JamState.commonSalt`; a guest opts in on its own, default off, and only while a salt is offered. An opted-in device sends `JamCommonHashes`: for each song the first 64 bits (16 hex) of SHA-256(salt, 0x00, normalized title, 0x1F, normalized artist), where normalizing lower-cases and collapses everything but letters and digits to single spaces (`CommonGround.normalize`, stable by contract; accents and kana are not folded, so tag spellings that differ beyond case/punctuation do not match). The host intersects its own list with every opted-in guest's (`CommonGroundRoom`) and answers each opted-in guest with `JamCommonResult` (participants + the hashes everyone has); each phone maps the hashes back to its own songs, so no title or artist is ever sent and a guest never sees another guest's list. An empty list opts a guest out, a guest that leaves or drops no longer counts, and a reconnect resends. Wire stays protocol 1 and backwards compatible: `commonSalt` is an additive optional state field (old guests ignore it), the two new frame types (10, 11) are sent only to peers that proved they know them (a host offers the salt only if it is a new build; a guest sends hashes only after seeing a salt; the host replies only to guests that sent hashes), so an old peer never receives a frame it would reject. At most 50 000 hashes per frame; SHA-256 is plain Kotlin in `commonMain` (no platform digest there). Unsolicited hashes are ignored while the host has not opted in. Queueing the shared songs reuses the normal add paths.
- **D-95 (2026-12-06):** Colour crate (roadmap rank 44) is a sort option of the Albums tab, not a separate screen, so it reuses search, the sort sheet and persistence. An album's colour is the seed shared by most of its songs (ties: the first). Buckets reuse `SeedColorBuckets` (30° sectors, neutral when saturation or lightness is extreme); red wraps around 0°. Seeds come from the existing background fill (D10 cache); albums whose seeds are not computed yet sit in the "No colour yet" group until that pass reaches them. The chip selection is screen state only (not persisted). Unverified on a device: how the rail looks with many chips, TalkBack announcements, colour quality on real covers.
- **D-94 (2026-12-06):** liner notes (roadmap rank 43), Room v10: `liner_notes` (`id` PK autoincrement, `song_id`, `file_path`, `position_ms`, `text`, `created_at`), `MIGRATION_9_10`, `MigrationTest` 9 to 10 (earlier chain tests now run to v10). A note is anchored to a position in the audio file (file time), so it keeps its place when a cue clip is edited; the seek bar and the player report clip-relative positions, hence `LinerNotes.ticks` shows only notes inside the current clip and converts with the clip start. The row is relinked by path after a rescan (the by-path relink moves every note of an old id, DISTINCT) and wiped with the other user data. Text is trimmed, 1 to 500 characters, 100 notes per song (`LinerNotes.check`, the repository enforces both; the position is clamped into the file). Notes are deliberately NOT in backup v1: the format is byte-compatible with the Flutter app (§5.5), which has no such field, and a note is free text the user may not want in a file they share; a separate opt-in export would need its own format version. Notes are not shown for virtual CUE tracks (their ids are outside the relink). The tick strip adds a 20 dp row above the seek bar only for songs that have notes. No network, no sharing, no analytics. Unverified on a device: tick alignment against the wavy track, tap target feel, the dialog with the IME open.
- **D-93 (2026-12-06):** batch tag edit and local cover embedding (roadmap rank 39), no schema change. Same write path as the single-song editor: `TagFileAccess.write` per file (temp copy, jaudiotagger via `TagWriter`, write back, rollback on failure), same MediaStore-URI approach and system write prompt; new `TagFileAccess.writeRequest(context, uris)` makes it one `createWriteRequest` for the whole batch on API 30+ and one prompt per file on API 29 (asked again after each approval, bounded). Files not in MediaStore or unreadable are skipped and reported, never written. Pure logic in commonMain (`BatchTagEdit`, JVM-tested): fields artist, album artist, album, genre, year, disc; a blank field keeps each song's own value and there is deliberately no way to clear a field for many songs at once; year/disc follow the single editor's rules. The plan is computed against what each file itself holds (not the library row), so a song that already has the value is a no-op and only differing fields are written (title, track, lyrics are never touched). Nothing is written before an explicit confirm on a preview that lists, per field and value, how many songs change and each song's before/after (first 30 songs). Cover: a JPEG or PNG up to 8 MB from the system picker (`GetContent("image/*")`), replaces the front cover in every written file; no folder.jpg is written and the library artwork cache is not refreshed by this feature itself (the post-write scan/sync does what it does after a single edit). Per-file report (written, write failed, library row not updated, skipped); the batch runs sequentially under `NonCancellable` so a recreated activity cannot stop it between a file and its row. Entry points: "Edit tags" in the multi-select bar of the Songs tab, album detail and artist detail, and an Edit button in the album detail top bar (all tracks of that album). Not built: other lists (favorites, playlists, recents, smart lists) have no bar action yet, title/track numbering and clearing fields in batch, cover as sidecar file.
- **D-99 (2026-12-06):** background search for Device sync senders, mirroring the Jam's. Design: (1) one shared switch, not two: the Jam's `jam_warm_discovery` (key and `AppSettings.jamWarmDiscovery` unchanged so nobody's choice is lost) becomes *Find nearby devices in the background* under Settings › Connect › Nearby devices and governs both searches; one rationale (a little battery, needs the local network grant, nothing sent). Device sync has no separate enable setting, so the switch plus the grant are the only conditions; the rules are the Jam's: only while the app is in the foreground (`STARTED`), released the moment it leaves, no wake locks and no foreground service (only the multicast lock discovery already holds), no permission prompt. There is no battery or charge-aware throttling in the Jam warm-up, so none was added. (2) `DiscoveryHub<T>` (the former `JamDiscoveryHub` logic, 5 s grace) is generic; `JamDiscoveryHub` and `DeviceSyncDiscoveryHub` are thin subclasses, so Koin keeps two distinct singletons. Jam and Device sync use different service types, so there are two NSD discoveries, not one. (3) The app-wide `resolveService` turn (`ResolveGate`, first come first served, one waiter per discovery, 4 s hold limit) is shared by both discoveries before Android 14, so a Device sync resolve never collides with or starves a Jam one; Android 14+ uses service-info callbacks, which need no turn. The Device sync warm-up also starts 1.5 s after the Jam's. (4) Pre-resolving = the existing remembered-sender probe (`mergeRemembered`: a plain TCP connect that is closed at once); no handshake or HELLO is sent because the pairing needs the code. (5) Pairing security is untouched: no auto-accept, no data before the user confirms, no new listener or registration (the sender's own registration is unchanged, `DeviceSyncDiscovery.advertisedServiceName` only lets the search skip it). Not verified on a device: see the PR.
- **D-98 (2026-12-06):** playback hardening of the merged, device-untested audio code, no schema change. (1) Every processor in the chain returns `AudioFormat.NOT_SET` (skipped) for an encoding other than PCM 16-bit or float instead of throwing `UnhandledAudioFormatException`, which would fail the whole sink configuration; `SonoraGainProcessor` and `ParametricEqProcessor` now behave like `CrossfeedProcessor`. (2) EQ headroom: `AutoEqParser.parseForPlayback` gives a profile with no `Preamp:` line the `EqResponse.autoPreampDb` of its filters (an explicit preamp, even 0, is kept); `AudioEffects` uses it, so a boosting AutoEQ profile cannot clip 16-bit output on its own. Switching flat to non-flat still takes effect only when the sink is reconfigured (next track or seek-triggered reconfigure): there is no existing re-configuration hook and a forced one would cost an audible glitch, so this stays documented, not changed. (3) `SonoraRenderersFactory` enables decoder fallback so a platform decoder that fails to start tries the next decoder, then the FFmpeg extension renderer. (4) The crossfade tail player's chain is built by `AudioChain.forTail()`: fresh gain, EQ and crossfeed processors in the same order, EQ profile and crossfeed strength copied when the tail is built, so the outgoing song keeps its EQ during the overlap. (5) CUE scanning is labelled Beta in the settings title (en, ja, tr). A virtual (negative id) song always plays from its file path (`QueueController.usesFileUri`). (6) Relink collisions (both the old and the new song id already have a row): favorites keep one row (never lost); ratings and cues keep the new-id row and drop the stale old one; song stats are summed into the new-id row (later last-played wins), as the stats repository already does. Previously `UPDATE OR REPLACE` let the old row overwrite the newer one. Not verified on a device: audible EQ/crossfeed during a crossfade, decoder fallback on a real failing codec, Beta label wording.
- **D-108 (2026-12-07):** on-device tempo and energy analysis (roadmap rank 54), Room v11: `songs.bpm` (REAL, null), `bpm_confidence` (REAL, default 0), `energy` (REAL, null), `analysis_state` (0 never, 1 done, 2 failed), `MIGRATION_10_11`, schema `11.json`, `MigrationTest` 10 to 11. No second decoder or worker: `LoudnessScanRunner` decodes a song once and feeds both `R128Meter` (only for untagged, never measured songs) and `TrackAnalyzer` (every never analysed song), and `LoudnessStore.write` takes either or both results; `SongDao.getPendingScan` / `observePendingScanCount` replace the loudness-only pending queries and the worker is queued whenever anything is pending. The setting keeps its DataStore key `scan_loudness` and default (on) but is worded *Analyse loudness and tempo while charging and idle*, because the user-visible promise (heavy work only while charging and idle, nothing written to files) is unchanged; its constraints (charging, device idle, battery not low, storage not low), 8-minute runs, per-song checkpoint and stop on `isStopped` are the ones of D-80. A rescan keeps the analysis of an unchanged file and drops it for a rewritten one through the same `merge` that carries the r128 columns; a result is written only while path, size and mtime still match (`writeAnalysisResult`). Tempo and energy are estimates by autocorrelation of a spectral-flux envelope and a simple blend of level, flux and brightness: they can be wrong by an octave or on music without a steady pulse, so they are shown as estimates, a missing tempo is stored as null rather than guessed, and nothing is ever written to the audio files. Virtual CUE tracks carry none (the values describe the whole file). Used by two features only: the smart rule fields *BPM* and *Energy* and the *Start a similar-energy queue* action (`MoodQueue`). Accuracy on real music, octave errors and the CPU / battery cost are not verified on a device.
- **D-105 (2026-12-07):** embedded `SYLT` lyrics and the lyric line card (roadmap rows 19 and 24), no schema change. (1) `SYLT` is read by `SyltReader` with an own frame reader because jaudiotagger does not expose the frame; ms format only, MPEG-frame stamps are ignored rather than approximated. Embedded order is `SYLT` before the text tag, since a timed source beats a plain one; the sidecar still wins over both and a fetched LRCLIB copy is last. (2) The card shares ONE line only, never a whole lyric (copyright; LRCLIB lyrics are for personal display only): `LyricCard` cuts to the first non-blank row and 140 characters, the sheet is offered only on synced lyrics, and the file name carries the title slug, never lyric text. A line that came from LRCLIB carries "Lyrics: LRCLIB" on the card to keep the credit; this is the one place a fetched lyric leaves the app, and only that single line, as an image the user chose to share. (3) Rendering uses `android.graphics` Canvas + `StaticLayout` rather than a Compose graphics layer so it is independent of composition and the window. (4) FileProvider scope: the card folder is `cache/share/lyric-cards/`, covered by the existing `share/` entry from D15; no root or wider path was added, old cards are deleted before each new one. Not verified on a device: the card's look and text fit across scripts (ja/tr), the share sheet hand-off, a real SYLT-tagged MP3.
