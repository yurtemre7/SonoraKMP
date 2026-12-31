# SonoraKMP — Agent Guidelines

Concise reference for coding agents working in this repository.

## 1. Project Overview & Layout

**SonoraKMP** is a privacy-first, offline-first Android music player written in Kotlin with Jetpack Compose and Material 3 Expressive (Android only; `minSdk = 24`, `targetSdk = 37`, `compileSdk = 37.1`, JDK 17+).

| Path | Purpose |
| --- | --- |
| `shared/` | KMP module (Android target): domain models, Room DB & migrations, DataStore settings, library grouping/search, `CollectorsLedger`, `DuplicatePicker`, ReplayGain/R128/BPM analysis, lyrics (`LrclibClient`, `FetchedLyricsStore`), M3U, stats, backup codec, `OnlineClient`, update checker |
| `androidApp/` | Compose UI (`ui/`), Navigation 3 (`ui/navigation/`), Media3/ExoPlayer audio service & DSP (`playback/`), `FileService` & `FileFingerprint` (`files/`), `BatchLyricsFetcher` (`lyrics/`), Koin DI (`di/`), resources (`values/`, `values-ja/`, `values-tr/`), Robolectric & unit tests |
| `site/` | Static landing page (`index.html`, `app.js`, `styles.css`, `assets/`) — vanilla HTML/CSS/JS, EN/JA/TR, auto-deployed to GitHub Pages on push to `main` |
| `docs/` | `DESIGN.md` (Sleeve design system), `AUDIO_DESIGN.md`, `SPEC.md`, `ROADMAP.md`, `TRANSLATING.md`, `JAM.md` |
| `scripts/` | CI check scripts (`check_product_name.sh`, `check_hardcoded_strings.sh`, `check_release_workflows.sh`, `prune_caches.sh`), the release smoke test (`smoke_release.py`) and `strings/`, the outdated generator of the first strings (do not run it) |

## 2. Commands & Verification

Run these checks before pushing any change:

```bash
bash scripts/check_product_name.sh
bash scripts/check_hardcoded_strings.sh
bash scripts/check_release_workflows.sh
./gradlew :shared:testAndroidHostTest
./gradlew lintDebug testDebugUnitTest assembleDebug
```

For `site/` changes, also verify JS syntax and EN/JA/TR i18n key parity:

```bash
node --check site/app.js
```

Note: `androidApp` fetches a pinned LGPL FFmpeg decoder AAR on first build (`gradle/ffmpeg-decoder.properties`).

## 3. Code & Architecture Invariants

### Localization & Strings
- **No hardcoded user-visible strings** in Kotlin or XML. Put all user-facing copy in feature-scoped XML files (`res/values/strings_<feature>.xml`, `res/values-ja/…`, `res/values-tr/…`).
- **100% EN / JA / TR key and format-specifier parity** is enforced by `StringsParityTest`. Follow `docs/TRANSLATING.md` (Japanese polite です/ます, Turkish informal *sen*, English sentence case).
- **Product name is always `SonoraKMP`** (enforced by `scripts/check_product_name.sh`).
- In Composables, read resources via `LocalResources.current` (not `LocalContext.current`, which fails lint) and locale via `currentLocale()` (not `Locale.getDefault()`).

### Privacy & Online Features
- All optional online features (`OnlineFeature`: Lyrics via LRCLIB, MetadataLookup via MusicBrainz, CoverArt via Cover Art Archive) are **off by default** and gated by `AppSettings.allowsOnline(feature)` / `OnlineClient`.
- Every online request must go through `OnlineClient` (sets `SonoraKMP/<version>` User-Agent, enforces per-host rate limits and caching, respects the global and per-feature switches).
- Online switches are **never** included in backups.
- Out of scope (do not add): Last.fm, ListenBrainz (removed), bundled AutoEQ profiles, APE/WavPack playback, Android Auto, Chromecast, Wear OS.

### Audio DSP & Playback
- `AudioProcessor` instances must **never** be shared across two `ExoPlayer` instances. Any secondary/short-lived player (e.g., crossfade tail or `DuplicateResolveSheet` A/B preview) must pass its own `AudioChain` (`PlayerFactory.create(context, ..., chain = AudioChain())`).
- Audio chain order: gain stage (`GainSchedule`) → `ParametricEqProcessor` → `CrossfeedProcessor` (loudness-preserving) → `TailLimiterProcessor` → `SpectrumTapProcessor` → ExoPlayer Sonic. It runs on float samples: `AudioChain.forSink()` adds the converters from and to ExoPlayer's 16 bit. With *Hi-res output* on, `HiResAudioSink` keeps songs with more than 16 bits as floats to the end; never use `setEnableAudioFloatOutput`, it skips the whole chain.
- The sink flushes processors at every gapless track change too: a stage with memory (filters) must keep it when the flush follows `queueEndOfStream` in the same format, and clear it otherwise (seek).
- Release secondary `ExoPlayer` instances in `DisposableEffect.onDispose` and stop/clear them before deleting a file.

### File Operations & Duplicate Detection
- Deleting songs must go through `FileService.delete(songs)` (30-day **Recently deleted** app trash, `StorageAccess` permission flow, Undo snackbar, metadata relink).
- Exact-file duplicate matching (`FileFingerprint.hashSameSizeCandidates`) uses a two-stage strategy: fast 3-region sample hash for same-size candidates followed by **full-file SHA-256 verification** whenever sample hashes collide. Never flag an exact match from partial samples alone.

### UI, Themes & Navigation
- Follow the flat "Sleeve" design system (`docs/DESIGN.md`): Bricolage Grotesque, sentence case, Material 3 Expressive components.
- Dialogs are `SonoraDialog`, `ConfirmDialog` or `TextInputDialog`, never a bare `AlertDialog`; sheets are `SonoraSheet` (a dialog from 600 dp wide), never a bare `ModalBottomSheet`. Rules in docs/DESIGN.md §6 (9c, 9d).
- Built-in themes include **Sleeve**, **Greenery**, Material You, album-art, and custom accents. In dark mode with **AMOLED** enabled, keep surfaces true black (`Color.Black`) including `surfaceVariant` and `surfaceTint` overrides.
- Navigation 3 keys live in `androidApp/.../ui/navigation/NavKeys.kt` and routes in `SonoraAppShell.kt`.
- Home has five styles the user picks from (`HomeStyle`: Cards, Shelf, Page, Day, Jukebox; docs/DESIGN.md §6b). All read the same `HomeUi`, and in every style **Shuffle all** and the way to the library stay on screen, also during playback (`HomeDock`).

### Database & Settings
- Any Room schema change requires incrementing the DB version, adding a migration in `shared/.../db/Migrations.kt`, and covering it in `MigrationTest`.
- Settings live in `AppSettings` (DataStore) and must preserve backwards compatibility with existing backups.

## 4. Git, Pull Requests & Releases

- **Commits & PR titles** must follow [Conventional Commits](https://www.conventionalcommits.org) (`feat(scope): ...`, `fix(scope): ...`, `docs: ...`) in imperative lowercase, max 72 chars. Changelogs are generated from commits by `git-cliff` (`cliff.toml`, sorted newest first with commit dates).
- **Never push feature work directly to `main`**: branch off `main`, open a PR, ensure all CI checks are green, and squash-merge.
- **Releases**:
  - **Stable / Pre-release**: push an empty commit `release: X.Y.Z` (or `release: X.Y.Z-beta.1`) to `main` → `.github/workflows/release.yml` tags `vX.Y.Z` and publishes signed APK, `.sha256`, and `.aab`.
  - **Main builds**: every push/merge to `main` triggers `.github/workflows/main-release.yml`, updating the rolling `main-build` pre-release (offered in-app only on the **Main** channel; clearly marked highly unstable for daily use).
