# SonoraKMP roadmap

One priority-ranked list of everything proposed for SonoraKMP after 1.0: audit fixes, offline features,
parity gaps and opt-in online features. It replaces scattered backlog notes in `FEATURE_IDEAS.md` for
planning purposes (that file stays the status board for shipped work). Last reviewed 2027-01-02.

## Status as of 2027-01-02

This covers `main` up to #322. The latest stable release is 1.33.2 (2027-01-02).

Everything marked **Done** below is merged to `main` and was built and tested in CI. **Only one
feature has a recorded check on a real phone:** editing the tags of a single Opus song (#222), confirmed by the owner on
a Pixel 10 Pro with Android 17 on 2026-12-23 (Main build `1.31.1-main.202612230834`). Read every other **Done** as
"merged, not confirmed on a phone"; the open checks are listed in [Needs a device check](#needs-a-device-check). Some faults were found in real use and fixed: the player controls
flashing between views (#219), album matches that could not be applied in 1.31.0 (#221) and tag editing on a Pixel 10
Pro with Android 17 (#222). Of those fixes, only the single-song Opus edit is confirmed.

In the master table the *Tier* column now holds the status: **Done** (with the PR numbers), **Partial** (with what is
missing), **Deferred** (with the reason), **Not started** and **Rejected**. The old tiers (Now, Next, Later, Maybe) are
gone from those rows; read the rank as the order the items were built in.

**Not built yet in the table:** QuickTime chapters and chapters as virtual songs (row 46), Jam delay calibration
(row 49, deferred), bit-perfect output (row 55), USB DAC driver (row 56), AutoEQ profile download (row 60) and
Wikipedia artist info (row 64).

**Shipped in 1.33.2 (not confirmed on a phone):** the app icon and the status bar icon have a mark of their own, a build-up and a drop between the ear cups (#322).

**Shipped in 1.33.1 (not confirmed on a phone):** the song analysis no longer measures loudness, which has its own switch and runs only while the phone charges and sits idle (#320, D-175), and a new sync keeps the file details already read (#319).

**Shipped in 1.33.0 (not confirmed on a phone):** podcasts have their own section, and long files that are songs can go back to the library (#302, D-165); sound effects can be saved for single songs (#304, D-166); drops, other moments, intro, outro and a waveform on the seek bar (#306, #310, #312, #315, D-167, D-170, D-172, D-173); the song analysis has a settings page, runs without a charger and does several songs at once (#307, #311, #316, D-168, D-171, D-174); one set of dialog buttons, and sheets that become dialogs on wide screens (#303); Driving mode leads back to Now playing (#301, D-164); the Home buttons stay in place when search closes (#308).

**Shipped in 1.32.2 (not confirmed on a phone):** removed covers go, and a sync says why it could not read the music (#299, D-163).

**Shipped in 1.32.1 (not confirmed on a phone):** the first Home is back as a fifth style, *Cards*, in three looks (#296, D-161), and a library sync finds every change and always finishes (#297, D-162).

**Shipped in 1.32.0.** "Not confirmed" means not confirmed on a real phone.

| Change | PRs | Phone check |
| --- | --- | --- |
| Now Playing controls and accent stay steady across the player, Lyrics, Up next and Related views (D-119) | #219 | Not confirmed |
| Lyrics button with three states: off, on the cover, full view (D-120) | #220 | Not confirmed |
| Apply several album matches at once, with crash-safe tag writes and a repair flow (row 61, D-118) | #221 | Not confirmed |
| Tag file access rebuilt around *All files access*, Opus tag reading and writing, file access diagnostics (D-121) | #222 | Confirmed for editing one Opus song (Pixel 10 Pro, Android 17); batch editing and other formats not confirmed |
| Review screen for suggested cue points with a before/after preview (row 42, D-122) | #223, #225 (test fix #224) | Not confirmed |
| Smart shuffle eases tempo and energy between songs (row 54, D-123) | #226 | Not confirmed |
| M3U import matches absolute paths from other devices by folder (row 30) | #227 | Not confirmed |
| Lossless detection for AIF and DSD files; year in review counts albums by album artist | #228, #229 | Not confirmed |
| Folder scan finds DSF, OGA, M4B and MKA files (DSF playback itself is unverified) | #230 | Not confirmed |
| Faster folder scans: fewer re-parses, shared covers, parallel tag parsing, skipped subtrees | #231 to #235 | Not confirmed |
| An incomplete folder scan no longer removes songs from the library | #236 | Not confirmed |
| Select duplicate candidates in bulk (row 36) | #240 | Not confirmed |
| Choose among several front covers in album lookup (row 61, D-124) | #243 | Not confirmed |
| Save fetched lyrics as a file next to the song (row 59, D-125) | #244 | Not confirmed |
| The same song menu everywhere, with Delete (D-127) | #249 | Not confirmed |
| Widget buttons, sideways player, missing songs in the queue and other app review fixes (D-130) | #253 | Not confirmed |
| App shortcuts, *Quick start* and *Jump back in* widgets (D-131) | #254 | Not confirmed |
| Quiet library scan on opening, Settings search, Device sync deletions in *Recently deleted*, turning the phone keeps your place (D-132) | #255 | Not confirmed |
| Favorites, play counts and the queue stay with their songs when Android renumbers them; long moves survive turning, leaving and closing the app (D-136) | #260 | Not confirmed |
| Turning a tablet keeps your place, also in the library beside an open page (D-139) | #261 | Not confirmed |
| Tag edits never break M4A audio, a deleted duplicate hands over its data, restores keep missing songs, backup and reset survive leaving the screen (D-140) | #264 | Not confirmed |
| Hi-res output: 24-bit songs without the cut to 16 bit, behind a switch that is off (D-152) | #272 | Not confirmed |
| Folders open at the top, setup can't get stuck, Up next's buttons cover nothing, TalkBack on songs and checkboxes, Turkish and Japanese texts corrected, the release build is started in CI (D-149) | #268 | Not confirmed |
| Lyrics and playlists in older encodings, lookups that go on after being offline, *Year in review* without skipped songs, a diary that keeps the last song (D-147) | #267 | Not confirmed |
| Device sync keeps CUE albums and songs the other phone has, and counts every play once (D-137) | #259 | Not confirmed |
| Calmer first scan of a large library, unfinished scans go on at the next start, covers return after the cache was cleared (D-145) | #266 | Not confirmed |
| Genres, bitrates and sample rates for every song, the song analysis while charging really runs (D-134) | #257 | Not confirmed |
| A hidden song leaves the queue at once (D-158) | #279 | Not confirmed |
| Home in four styles (D-159) | #280 | Not confirmed |
| Performance: colours, Now Playing, large libraries, queue, sync, start and smart shuffle (D-160) | #281 to #292 | Not confirmed, measured on a desktop JVM only |

#237 to #239 (CI and tests) and #241 (dependency updates) add no features.

**Shipped in 1.31.0 (not confirmed on a phone):**

- Ranked: the duplicate finder and batch lyrics (rows 36 and 59, #165, #190), the pinch-to-zoom artist grid (row 29,
  #207), batch album lookup with a review list (row 61, #216) and the remaining test gaps (row 14, #217).
- Now Playing: seven cover-led styles with a full-screen preview (#193, #194), which follow the app theme and keep text
  readable (#195, #197, #198, #201, #203, #205, #209, #211; D-110 to D-116).
- Artwork: sharper thumbnails and full-size covers on demand (#196, #200, #208, #210, D-112).
- Search: one matcher everywhere, better folding and ranking (#212, #214), and faster search on large libraries (#215,
  measured on a desktop JVM only).
- Lyrics: per-song offset (#184), two-line bilingual LRC (#185), removing or hiding bad lyrics (#206, D-117) and an
  accurate *Has lyrics* filter (#213).
- Library and stats: genre and decade browsing (#179), search history and quick filters (#180), hiding songs (#181), a
  year in review screen (#182) and folder cover names (#213).
- Playback and queue: A-B loop (#174), clear upcoming with undo (#176), a configurable notification action (#177),
  Driving mode (#178, #191) and Jam guests fetching missing songs from the host (#187).
- App: the Greenery theme and true-black AMOLED (#161), the *Shuffle all* button (#163, #164, #169), configurable swipe
  actions (#175), a backup reminder (#183), artwork card sharing (#186), local session logs (#189), overflow menus
  (#199), the window and splash following the theme (#202, D-115), and four rounds of safety, playback, library and UI
  fixes (#170 to #173).

**Shipped in 1.30.0 or earlier, not ranked in the table (not confirmed on a phone):** playback hardening (#139), the
real FFT visualizer without a microphone permission (#142, D-100; a pulse on the seek bar is not built), background
search for Device sync senders (#140), the follow-ups in #146 (localized unknown artist in the media session and widget,
"local artist images" moved to Settings › Library), and the removal of ListenBrainz scrobbling (#153, D-107).

Not built and not planned: Last.fm (rejected), Wear OS, Android Auto and Chromecast (out), APE and WavPack
(unsupported), bundled AutoEQ profiles (licence), renaming or moving whole folders and recursive folder delete.

Ground rules from the owner, which every item below must follow:

- **Sideloaded, not on Google Play.** Any Android permission is fine if the app shows a short rationale
  screen before asking (what it is for, what happens if you say no).
- **Battery comes first.** Heavy work (scans, analysis, batch lookups) runs only through WorkManager with
  `setRequiresCharging(true)` + `setRequiresDeviceIdle(true)` (API 23+), and online batches also with
  `NetworkType.UNMETERED`. Nothing heavy runs during playback on battery.
- **Offline by default.** Online features are opt-in, off by default, behind one global *Online features*
  switch plus a switch per feature, each with a "what is sent where" note. The app stays fully usable offline.
- **No owner-run servers, no accounts the owner must host.** Third-party accounts (none are used now; ListenBrainz was removed, D-107)
  are the user's own and optional.
- **Out:** Android Auto (D-52) and Chromecast. See [Rejected / not planned](#6-rejected--not-planned).

---

## 1. How to read this

Each item is scored 1-5 on four axes; the **Score** is their sum (max 20).

| Axis | 5 means | 1 means |
| --- | --- | --- |
| **Value** | most users notice it weekly | niche or invisible |
| **Fit** | strengthens privacy-first, offline, Sleeve identity | generic or pulls toward online/cloud |
| **Unblocks** | gates other items or removes a real risk (data loss, crash, privacy leak) | stands alone |
| **Effort** (inverse) | S = 5, S-M = 4, M = 3, M-L = 2, L = 1 | |

**Tiers:** **Now** = next release cycle; **Next** = after the Now items land; **Later** = planned, needs
groundwork; **Maybe** = only if someone asks or volunteers. The table is grouped by kind (as asked), then by
score inside each group, so ranks are a build order, not a pure score sort: *Foundation fixes* come first
because they are cheap or gate everything after them, even when their user value is low.

Codes in the *Source* hint: **A** unique idea, **B** parity gap, **C** online opt-in, **D** audit fix.
Notes verified against the code on 2026-12-05: Room is at v4 but `shared/schemas/` only holds 1-3.json;
`Song.sampleRate` **is** stored (only a rating field is missing); `LyricsParser` strips `<mm:ss.xx>` word
stamps; `RecordSkip(songId)` carries no position; `file_paths.xml` has `<root-path path=".">`.

---

## 2. Master table

Effort: S (≤ 2 days), M (≤ 1-2 weeks), L (multi-week, risky). Perm/online lists only what the item **adds**.

### 2.1 Foundation fixes (D)

| Rank | Item | Status (was Tier) | Effort | Value | Fit | Unblocks | Score | Permission / online | Battery note | One-line why |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | D6 Commit Room v4 schema JSON, add 3→4 `MigrationTest`, CI fails on uncommitted schema diff | Done (#68) | S | 2 | 4 | 5 | 16 | - | - | Every later table (play_events, song_cues, ratings) needs a trusted migration chain; D-68 requires it |
| 2 | D3 DataStore `corruptionHandler` (`ReplaceFileCorruptionHandler` → defaults + log) | Done (#69) | S | 3 | 4 | 5 | 17 | - | - | A corrupt prefs file currently bricks startup; cheap insurance |
| 3 | D1 One shared, hot library songs flow (`stateIn` in repo, mapping on `Dispatchers.Default`) | Done (#70) | M | 4 | 4 | 5 | 16 | - | Less CPU on every library change | ~9 separate reads incl. main-thread mapping; Dust off, ledger, colour crate, smart playlists build on it |
| 4 | D2 + D13 Home reorder: drag only from section header handle or an explicit edit mode; TalkBack "move up/down" custom actions | Done (#76) | M | 5 | 4 | 3 | 15 | - | - | Long-press on tiles currently fights the drag; handle is useless for TalkBack |
| 5 | D15 FileProvider paths: drop `root-path` and `external-path "."`, share only cache/updates and explicit files | Done (#71) | S | 2 | 5 | 3 | 15 | - | - | Today any file on the device could be exposed through a crafted URI; privacy promise |
| 6 | D5 Poster backdrop: stronger flat top scrim (surface 88 %, DESIGN.md rule) behind top-bar icons | Done (#74; #104 fades the Poster top scrim into the cover) | S | 4 | 5 | 1 | 15 | - | - | Icons unreadable on bright covers; Sleeve says text never sits on artwork |
| 7 | D4 Move the saved queue (~1 MB) out of settings DataStore into its own file store, write on change + debounce | Done (#72) | M | 3 | 4 | 4 | 14 | - | Fewer 1 MB writes every 15 s (flash wear, CPU) | Settings reads stall behind queue rewrites; also gates "remember position" |
| 8 | D16 Backup/restore keeps time-of-day slot counts | Done (#78) | S-M | 3 | 4 | 2 | 13 | - | - | Silent stats loss on restore |
| 9 | D12 Segmented buttons: no clipping at 200 % font, correct TalkBack selected state | Done (#77) | S | 3 | 4 | 1 | 13 | - | - | Accessibility bug in Settings |
| 10 | D7 Home search: 250 ms debounce, idle while closed | Done (#75) | S-M | 3 | 3 | 2 | 12 | - | Removes needless work while typing/closed | Jank on big libraries |
| 11 | D11 Locale-aware percent format (`NumberFormat.getPercentInstance`) | Done (#77) | S | 2 | 4 | 1 | 12 | - | - | ja/tr show wrong format |
| 12 | D10 CornerPaletteLoader: memory + disk cache keyed by art path + mtime | Done (#80) | S | 2 | 3 | 2 | 12 | - | Fewer Palette passes | Repeated bitmap decode; Colour crate reuses it |
| 13 | D8 Store sentinel values (null / key) for Unknown artist/album and default user name; localize at display | Done (#85; #146 also localizes the unknown artist in the media session, notification and widget) | M | 3 | 4 | 2 | 12 | - | - | English stored in DB/prefs, untranslated in ja/tr; needs a data migration |
| 14 | D9 Test gaps: gesture classes, Home VM, PlaybackPersistence, Compose UI tests in CI (Robolectric) | Done (#147: persistence, dashboard VM, gestures, media items, Compose smoke test; #217: HomeViewModel library tabs and Home search Play/Shuffle on virtual time, the pinch pointer-input composable, FastScroller and MiniPlayer drag handlers as Robolectric gesture tests plus pure release/target math) | M | 1 | 3 | 4 | 11 | - | CI only | Most later PRs touch these areas |
| 15 | D14 Docs drift: README "29 tests", SPEC §1 "out of scope: tag editing / online lyrics", SPEC §5.2 "version 1", D-68 "frozen at v3", FEATURE_IDEAS QR "Not planned" | Done (#82) | S | 1 | 3 | 2 | 11 | - | - | Docs contradict shipped code and this roadmap |

### 2.2 Quick wins (S / S-M)

| Rank | Item | Status (was Tier) | Effort | Value | Fit | Unblocks | Score | Permission / online | Battery note | One-line why |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 16 | B Folder exclude list + minimum track length + honour `.nomedia` toggle (merges FEATURE_IDEAS item) | Done (#79) | S | 5 | 5 | 3 | 18 | - | Smaller library = cheaper scans | Top user request: keeps voice memos, ringtones, WhatsApp audio out |
| 17 | A Dust off: Home section of once-loved songs (high plays/favourite) unplayed 90+ days | Done (#81) | S | 4 | 5 | 1 | 15 | - | Pure query on shared flow | Unique, offline, uses data we already keep; new `HomeSection` key |
| 18 | B User-configurable artist delimiters + genre splitting (`;`, `/`, `feat.`, exceptions list like "AC/DC") | Done (#84) | S | 4 | 4 | 2 | 15 | - | Triggers one re-group, no rescan | Wrong artist pages are a daily annoyance; feeds smart playlists |
| 19 | B Enhanced-LRC word-level highlight (keep word stamps) + ID3 `SYLT` reading | Done (#89 word highlight, #151 ID3 `SYLT`, D-105) | S-M | 4 | 5 | 1 | 14 | - | - | Parser already sees the stamps and throws them away |
| 20 | B QR-code joining for Jam and Device sync (code + host:port in QR; 6-digit code stays) | Done (#91) | S-M | 3 | 4 | 3 | 14 | `CAMERA` | Camera only while scanner open | Faster join; unblocks the hotspot fallback DSYNC-14 (D-74 was gated on "no QR") |
| 21 | B OEM battery-killer guidance screen (per-maker steps, link to dontkillmyapp.com text bundled) + optional battery-optimisation exemption | Done (#93) | S | 4 | 4 | 1 | 14 | `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` (optional) | Exemption only on user request | Background playback/Jam die on Xiaomi/Samsung/OnePlus |
| 22 | A "Why this?" line on weekly mix / smart shuffle picks ("favourite, not played since May") | Done (#94) | S-M | 3 | 5 | 1 | 13 | - | - | Explainable, local recommendations; trust |
| 23 | A Jam recap (who joined, songs played) + "pass the aux" (host hands queue control to a guest) | Done (#102) | S-M | 3 | 5 | 1 | 13 | - | - | Makes Jam social without any server |
| 24 | A Lyric lines: save/share a synced line as a locally rendered Sleeve card; tap to replay from that moment | Done (#151; a long-press sheet with "Replay from here" and "Share line as card"; one line only, never a whole lyric, D-105) | S-M | 3 | 5 | 1 | 13 | - | - | Shareable, on-brand, no upload (share sheet only) |
| 25 | B Sleep timer "until end of album" | Done (#92) | S | 3 | 4 | 1 | 13 | - | - | Natural next step after "finish this song" |
| 26 | B Quick Settings tile (play/pause, long-press opens app) | Done (#98; tap toggles; opens the app when nothing is loaded; long-press is the system default) | S | 3 | 4 | 1 | 13 | - (service bind permission only) | - | System-level control without the widget |
| 27 | B Output switcher button on Now Playing (`MediaRouter2` system output picker, API 30+) | Done (#95; API 34+ system switcher; API 29-33 volume panel; hidden below) | S | 3 | 4 | 1 | 13 | - | - | One tap to move to headphones/speaker |
| 28 | B Configurable Now Playing action buttons + seekbar style choice (wavy / flat) | Done (#105) | S | 3 | 4 | 1 | 13 | - | Flat bar = no animation cost | Common request; stays within Sleeve components |
| 29 | B Pinch-to-zoom album/artist grids (2-5 columns, persisted) | Done (#100: Albums grid zooms; #207: the Artists tab pinches from the list into a 2-5 column grid, remembered per device) | S | 3 | 4 | 1 | 13 | - | - | Tablet/foldable friendliness |
| 30 | B Relative-path M3U export (option, default on for files saved next to music) | Done (#106; #227 import matches absolute paths from other devices by folder) | S | 3 | 4 | 1 | 13 | - | - | Playlists portable to PCs and other players |
| 31 | A Record mode: play an album as Side A/B with a "flip" moment; "albums heard start to finish" stat | Done (#103; no migration: the stat is derived from `play_events` on demand) | S-M | 3 | 5 | 1 | 13 | - | - | Pure Sleeve identity |
| 32 | B Remember position for long files (> 20 min or genre podcast/audiobook), per-song | Done (#101) | S-M | 3 | 4 | 1 | 12 | - | - | Needs D4's queue store split |
| 33 | B Crossfeed (headphone, Bauer-style `AudioProcessor`, 3 strengths) | Done (#127) | S | 2 | 4 | 1 | 12 | - | Tiny DSP cost | Cheap audiophile nicety |
| 34 | B Bluetooth codec display (where exposed) + headset button mapping (double/triple press) | Done (#152; headset double/triple press mapping and Bluetooth output details from `AudioDeviceInfo`; the active codec is not shown, D-106) | S-M | 3 | 3 | 1 | 11 | `BLUETOOTH_CONNECT` (API 31+) | - | Codec info is OEM-dependent; mapping is reliable |

### 2.3 Flagship features (M / M-L)

| Rank | Item | Status (was Tier) | Effort | Value | Fit | Unblocks | Score | Permission / online | Battery note | One-line why |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 35 | Enabler: `play_events` table (song, start, end, end position, reason: completed/skipped/seeked), `RecordSkip` gains position; Room v5 + migration test | Done (#83) | M | 2 | 4 | 5 | 14 | - | One insert per play | Shared by Listening diary, Cue points, Record mode stat, better smart shuffle |
| 36 | A Collector's ledger: library health (duplicates, split albums, track-number gaps, missing art, low bitrate, no ReplayGain, lyrics coverage), each with a fix or "ignore" | Done (#86, #165: multi-signal duplicate finder with verified full-file SHA-256 hashing, interactive A/B audio preview, explicit copy choice and 30-day trash; #240 bulk selection) | M | 4 | 5 | 3 | 15 | - | Full scan only charging + idle | Turns metadata mess into a to-do list; feeds batch tag edit and online lookup |
| 37 | A Listening diary: per-play log with retention setting, "on this day", heat grid, streaks/year in review, forget-this-day, local CSV/JSON export (merges FEATURE_IDEAS streak + export items) | Done (#88; #182 year in review screen) | M-L | 4 | 5 | 2 | 13 | - | Aggregation in background | The private alternative to cloud scrobblers |
| 38 | B Rule-based smart playlists (field/op/value rules, live) + 5-star rating field (migration) | Done (#97; rules, ratings, Room v6; both in backups since D-126) | M | 4 | 4 | 2 | 13 | - | - | Only 3 presets today; `sampleRate`, genre, year already on `Song` |
| 39 | B Batch tag edit + embed cover art from a local image (single-song edit is done) | Done (#136) | M | 4 | 4 | 2 | 13 | Write access (SAF tree or `MANAGE_EXTERNAL_STORAGE`) | - | Fixes what the ledger finds |
| 40 | B EBU R128 loudness scan for untagged files + ReplayGain pre-amp/boost with limiter + gain in an `AudioProcessor` (fixes R-01 boundary lag) | Done (#110 meter, #113 stored loudness, #116 scan while charging and idle, #119 ReplayGain fallback, #122 gain stage with limiter, #132 preamp) | M | 4 | 4 | 2 | 13 | - | Scan only charging + idle | Untagged libraries get no levelling today |
| 41 | B Folder browsing tab + rename / move / delete | Partial (#133 browser, #148 rename and delete with app trash and Undo, #149 move to and multi-select; #154 saves `folder.jpg`; not built: renaming or moving whole folders, recursive folder delete) | M | 4 | 3 | 2 | 12 | `MANAGE_EXTERNAL_STORAGE` | - | Long-standing idea; owner now allows all-files access |
| 42 | A Cue points: suggest trimming an intro/outro you skip repeatedly; play via Media3 `ClippingConfiguration`; `song_cues` table; ignored in Jam | Done (#123 cue points, #126 skip-based suggestions, #223 and #225 review screen with before/after preview, D-122) | M | 3 | 5 | 1 | 12 | - | - | Needs `play_events` skip positions |
| 43 | A Liner notes: private time-anchored notes per song, ticks on the seek bar | Done (#135) | M | 3 | 5 | 1 | 12 | - | - | Personal, offline, on-brand |
| 44 | A Colour crate: browse albums by cover colour (`SeedColorBuckets`) | Done (#134) | M | 3 | 5 | 1 | 12 | - | Seeds already stored | Unique Sleeve browsing mode; needs D10 cache |
| 45 | B True overlapping crossfade (two ExoPlayer instances or mixing `AudioProcessor`) | Done (#125 policy, #129 overlap; experimental, off by default) | M | 4 | 3 | 1 | 11 | - | Two decoders during fade only | Current fade is out/in, no overlap; must keep gapless albums untouched |
| 46 | B CUE sheets and chapters (virtual tracks via `ClippingConfiguration`; MP4/ID3 `CHAP`) | Partial (#109 CUE parser, #130 CUE tracks as virtual songs (Beta), #131 read-only ID3 `CHAP` and MP4 `chpl` chapters; not built: QuickTime chapter tracks, chapters as virtual songs) | M | 3 | 4 | 1 | 11 | - | - | Single-file albums and mixes |
| 47 | B Media3 FFmpeg decoder extension (ALAC on old devices, AC-3/E-AC-3/DTS, TrueHD). **APE and WavPack also need extractors ExoPlayer does not ship**; claim only what is tested | Done (#114 and #118 natives build, #120 decoder; #112 AIFF; APE and WavPack stay unsupported) | M | 3 | 3 | 2 | 11 | - | Software decode costs more | Must be built from source with the NDK (no prebuilt in Google Maven at last check); APK grows ~2-4 MB per ABI |
| 48 | B Per-output-device profiles (EQ, ReplayGain, volume cap per headset/speaker) | Done (#128, #159: output profile deduplication and loudness-preserving crossfeed) | M | 3 | 4 | 1 | 11 | `BLUETOOTH_CONNECT` | - | Needs parametric EQ to shine |
| 49 | B Jam speaker-delay auto-calibration via microphone chirp | Deferred (needs two phones and a Bluetooth speaker to develop and verify; would use `RECORD_AUDIO` at the moment of use, a 2-8 kHz chirp and cross-correlation; the manual offset exists) | M | 3 | 4 | 1 | 11 | `RECORD_AUDIO` | Mic only during the 5 s test | Bluetooth speakers add 100-300 ms; manual offset is fiddly |
| 50 | B Wake-up alarm from library (song/playlist, gentle fade-in, snooze) | Done (#143; exact-alarm permission and alarm volume D-133) | M | 3 | 4 | 1 | 11 | `SCHEDULE_EXACT_ALARM` / `USE_EXACT_ALARM`, `USE_FULL_SCREEN_INTENT`, `RECEIVE_BOOT_COMPLETED` | One exact alarm, no polling | Uses your music, not a stock tone |
| 51 | A Common ground: Jam shows songs every guest owns (opt-in, salted hashes of normalized title+artist exchanged on the LAN only) | Done (#138) | M | 3 | 4 | 1 | 11 | - (LAN only) | - | Answers "what can we all play?" |
| 52 | A Mixtape handoff: gift a playlist with its files over Device sync (scoped manifest, typographic sleeve) | Done (#137 manifest and planner, #144 transport, confirm screen, playlist import, sleeve) | M-L | 3 | 5 | 1 | 11 | - (LAN only) | Uses existing FGS | Builds on DSYNC; one-way like D-69 |

### 2.4 Big projects (L)

| Rank | Item | Status (was Tier) | Effort | Value | Fit | Unblocks | Score | Permission / online | Battery note | One-line why |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 53 | B Parametric EQ (10-band biquads in an `AudioProcessor`, preamp, bundled AutoEQ snapshot import/export) | Done (#111 math and parser, #115 processor, #117 editor with `ParametricEQ.txt` import and export, #159 tail limiter and EQ UX clarity; the bundled AutoEQ snapshot was dropped, licence not cleared) | L | 4 | 4 | 2 | 11 | - | DSP cost small | OEM `audiofx.Equalizer` varies by device; unlocks per-device profiles |
| 54 | B On-device BPM / energy analysis for mood queues and smarter shuffle | Done (#155; tempo and energy in the loudness pass, smart-rule fields and a similar-energy queue, Room v11, D-108; #226 smart shuffle eases tempo and energy steps, D-123) | L | 3 | 4 | 2 | 10 | - | **Only charging + idle**, resumable, per-song cache | Fully offline "radio" quality |
| 55 | B Native / bit-perfect output (AAudio exclusive where supported, sample-rate switching) | Not started (Maybe) | L | 3 | 3 | 1 | 8 | - | Higher sample rates cost power | Android mixer resamples; real gain only with USB DACs |
| 56 | B USB DAC driver (USB host audio class 2, DSD via DoP) | Not started (Maybe) | L | 3 | 3 | 1 | 8 | USB device grant dialog (no manifest permission) | DAC draws phone power | Custom userspace driver is a project of its own |
| 57 | ~~Wear OS companion~~ | Rejected | - | - | - | - | - | - | - | Owner decision 2026-12-05: no Wear OS |

### 2.5 Online opt-ins (C) — all off by default, see [§3](#3-online-features-rules-of-engagement)

| Rank | Item | Status (was Tier) | Effort | Value | Fit | Unblocks | Score | Permission / online | Battery note | One-line why |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 58 | Online foundation: shared HTTP client, per-host limiter, disk cache, backoff, offline queue, global + per-feature switches, disclosure screen | Done (#87) | M | 2 | 3 | 5 | 13 | `INTERNET` (exists) | Batches on unmetered + charging | Nothing online ships without it |
| 59 | LRCLIB synced lyrics (on demand for the playing song; save as `.lrc` sidecar or DB cache) | Done (#90 on tap, #165 opt-in batch fetch in Settings › Lyrics, one song after another at LRCLIB's published limit as a background download, D-128; app-private store; #244 *Save next to song* in the lyrics menu, D-125) | S-M | 4 | 3 | 1 | 12 | lrclib.net | One or two requests per song (one at a time, 80 a minute), hits cached a year | Biggest gap users feel; SPEC §1 "online lyrics out of scope" must be amended |
| 60 | AutoEQ profile download (pick headphone, fetch one file) | Not started (the one-file download is not built; `ParametricEQ.txt` import exists, #117) | S | 2 | 3 | 1 | 11 | raw.githubusercontent.com | One-time | Only after rank 53; bundled snapshot covers offline |
| 61 | MusicBrainz lookup + Cover Art Archive art (fix tags/missing art; save `folder.jpg` or embed) | Done (#96 tag editor lookup, #154 album lookup, Cover Art Archive embed and `folder.jpg`, D-109; #216 batch lookup across albums with a review list, #221 applying several matches at once, D-118; #243 choosing among several front covers, D-124; matches checked against the song titles, D-135) | M | 4 | 3 | 1 | 11 | musicbrainz.org, coverartarchive.org, archive.org | Batch: owner-started, Wi-Fi only by default, per-album review, 1 req/s | Fixes what the ledger finds; open data |
| 62 | ~~ListenBrainz scrobbling (user token, offline queue, `playing_now` + `single`/`import`)~~ | ~~Done (#99)~~ Removed (owner decision, D-107; token and queue deleted on update) | M | 3 | 3 | 1 | 10 | api.listenbrainz.org | Batched flush, not per song when offline | Open, non-commercial; user's own account |
| 63 | ~~Last.fm scrobbling~~ | Rejected | - | - | - | - | - | - | - | Owner decision 2026-12-05: no Last.fm feature (ListenBrainz scrobbling shipped in #99 and was removed later, D-107) |
| 64 | Wikipedia / Wikimedia artist bio + image | Not started (Maybe) | M | 2 | 2 | 1 | 8 | *.wikipedia.org, upload.wikimedia.org | Cached 30 days | Per-image licences and attribution make it heavy for small value |

### 2.6 Maybe / rejected (details in §6)

| Rank | Item | Status (was Tier) | Why |
| --- | --- | --- | --- |
| 65 | Discogs metadata/images | Rejected | Duplicates MusicBrainz/CAA; needs per-user token for images; data/image terms unclear |
| 66 | Android Auto | Rejected | D-52, owner decision |
| 67 | Chromecast / casting | Rejected | Owner decision; needs Play services |
| 68 | DLNA/UPnP, Subsonic/Jellyfin/streaming clients | Rejected | Out of scope: "music files you own", no streaming |

---

## 3. Online features: rules of engagement

**Verification status.** Rules below were checked on 2026-12-05 by web search against the providers'
documentation (the LRCLIB row again on 2026-12-23). musicbrainz.org and lrclib.net could not be fetched directly from the research sandbox, so the
implementer of each PR must re-read the primary page linked in the row and update this table if it changed.

### 3.1 Per-API rules

| API | Endpoint used | Limit (documented) | Required headers / auth | Attribution | Cache policy | Failure behaviour | In-app disclosure (what is sent where) |
| --- | --- | --- | --- | --- | --- | --- | --- |
| **MusicBrainz** ([rate limiting](https://musicbrainz.org/doc/MusicBrainz_API/Rate_Limiting)) | `GET https://musicbrainz.org/ws/2/recording?query=…&fmt=json`, `/ws/2/release/{mbid}?inc=…` | **1 request/s per IP on average**; over it, *all* requests get 503 | Descriptive `User-Agent` with contact (generic library UAs are blocked) | Data CC0 (core); credit "Metadata from MusicBrainz" in the result sheet | By MBID and by normalized (artist, album, title) query: 90 days; negative results 7 days | 503 → stop the queue, back off 2 s → 4 s → … max 5 min; never retry in parallel | "Artist, album and title of the songs you look up are sent to MusicBrainz (MetaBrainz Foundation)." |
| **Cover Art Archive** ([API](https://musicbrainz.org/doc/Cover_Art_Archive/API)) | `GET https://coverartarchive.org/release/{mbid}/front-500` (or `release-group/{mbid}/front-500`); answers **307 → archive.org** | No published limit today, but docs still list 503 for "exceeded rate limit" → share the MusicBrainz 1 req/s budget | Same User-Agent; follow redirects to `archive.org` | Images are uploaded by the community, copyright stays with the rights holder: personal use only, no re-sharing feature | Store the image as the song's artwork (or `folder.jpg`/embedded only when the user taps "Save to files"); never refetch an MBID that has art | 404 = "no art", cache as negative 30 days; 503 → back off | "The release ID is sent to the Cover Art Archive; the image is downloaded from archive.org." |
| **LRCLIB** ([docs](https://lrclib.net/docs)) | `GET https://lrclib.net/api/get?track_name&artist_name&album_name&duration` (exact match first); `/api/search` only when that answers 404 | About **90 requests/min per IP** for an app that names itself in the `User-Agent` (about 45 for one that does not); 429 with `Retry-After`, ignoring it can lead to a temporary ban; batch jobs should send requests one after another → self-limit **one request at a time, at least 750 ms apart (80/min)**. The whole library only as a download the user starts (D-128), never as a prefetch | `User-Agent: SonoraKMP/<ver> (+https://github.com/yurtemre7/SonoraKMP)` (LRCLIB asks for name, version, link); no key | Show "Lyrics from LRCLIB" under fetched lyrics; licence of lyric text not stated → personal display only, no sharing of whole lyrics | Save hit as `.lrc` sidecar (if write access) or in DB; misses cached 30 days | 404 = no lyrics; 429/503 or no connection → back off, then pause and say until when, with *Try now* (D-128) | "Title, artist, album and duration of the song are sent to lrclib.net." |
| ~~**ListenBrainz**~~ (removed, D-107; was [API](https://listenbrainz.readthedocs.io/en/latest/users/api/)) | `POST https://api.listenbrainz.org/1/submit-listens` (`playing_now`, `single`, `import` for queued batches) | Dynamic: obey `X-RateLimit-Limit/Remaining/Reset-In/Reset` on every response; 429 when exceeded; batch size capped by server constants | `Authorization: Token <user token>` (user pastes it; stored in EncryptedFile / Keystore); same UA | Link "ListenBrainz" in settings | Offline queue in Room, flushed in `import` batches ≤ the server's max listens per request | 429 → wait until reset; 401 → disable feature, tell user; 5xx → backoff | "When you finish a song, its title, artist, album and time are sent to your ListenBrainz account." |
| **Wikipedia / Wikimedia** ([User-Agent policy](https://meta.wikimedia.org/wiki/User-Agent_policy), [access policy](https://www.mediawiki.org/wiki/Wikimedia_APIs/Access_policy)) | `GET https://{lang}.wikipedia.org/api/rest_v1/page/summary/{title}` | 2026 per-client tiers, 429 when exceeded; identified clients get higher tiers. Serial requests only | UA with contact required; unidentified clients may be blocked | Text CC BY-SA: show "From Wikipedia, CC BY-SA 4.0" + link; images: show each file's own licence and author | 30 days | 429 → backoff; 404 → nothing | "The artist's name is sent to Wikipedia (Wikimedia Foundation)." |
| **AutoEQ** (GitHub [AutoEq](https://github.com/jaakkopasanen/AutoEq)) | One `GET https://raw.githubusercontent.com/…/ParametricEQ.txt` for the chosen headphone | Unauthenticated raw fetches are rate limited by GitHub → one file per user action, never crawl | Same UA | Credit AutoEQ project + its licence in About | Keep the profile forever | Failure → offer the bundled snapshot | "The headphone model you pick is requested from GitHub." |
| **GitHub releases** (exists) | `api.github.com/repos/…/releases` | 60 req/h/IP unauthenticated (R-11, 6 h throttle) | UA now the shared UA (done in the online foundation PR) | - | Existing | Existing | Existing update text |

### 3.2 Shared HTTP client requirements (`shared/…/net/OnlineClient`)

- **One Ktor client** for all online features, injected via Koin, MockEngine in tests (like `GitHubReleasesClient`).
- **User-Agent:** `SonoraKMP/<versionName> ( https://github.com/yurtemre7/SonoraKMP )` — MusicBrainz's
  `Name/Version ( contact )` form, accepted by all others. Contact is the project URL; no personal email.
- **Per-host rate limiter** (token bucket, process-wide, persisted "next allowed time"):
  musicbrainz.org + coverartarchive.org share 1 req/s; lrclib.net one request every 750 ms;
  Last.fm ≤ 1 req/s; Wikimedia serial; GitHub per R-11. Requests are serialized per host, never parallel.
- **Disk cache** (Room table `http_cache` keyed by normalized request; TTLs from §3.1; negative caching).
- **Backoff:** on 429/503/5xx/timeouts, exponential 2 s → 5 min with jitter; honour `Retry-After` and
  rate-limit reset headers; after 5 failures a host is paused for 1 h (longer if
  `Retry-After` says so). The user may lift the pause, but never a wait the server asked for (D-128).
- ~~**Offline queue** for scrobbles~~ (removed with ListenBrainz, D-107) (Room), flushed by WorkManager with `CONNECTED` (or `UNMETERED` if the user
  chose "Wi-Fi only").
- **Kill switches:** global *Online features* switch (off by default) wraps every request in a guard that
  throws before any socket opens; each feature has its own switch; turning a feature off drops its queue on
  request. Debug builds log every request host for review.
- **No bulk scraping:** library-wide lookups run only from an explicit user action (e.g. ledger "Fix with
  MusicBrainz"), on Wi-Fi unless the user allows mobile data, at the limits above, and are resumable
  (D-118 and D-128 dropped the charging requirement: the user is waiting for the result).
- **No embedded third-party secrets** except where the provider's model requires an app key (Last.fm), and
  only after its terms are confirmed. User tokens live in Android Keystore-encrypted storage, excluded from
  backups and Device sync.
- **Disclosure screen** (Settings → Online features), shown before the first switch turns on:
  > "SonoraKMP works fully offline. Online features are off until you turn them on. Each one sends only what
  > is listed below, to the service named, and nothing else. Your music files are never uploaded."
  followed by the per-feature lines from §3.1.

### 3.3 README / SPEC wording that must change (with PR 58, not before)

- README tagline: "No account, no analytics, no uploads." → keep "No account, no analytics" and change to
  **"Your music never leaves your phone. Optional online extras (lyrics, artwork) are off unless
  you turn them on."**
- README *Privacy*: replace "The only network requests check GitHub…" with a list: update check (as today),
  plus each opt-in feature, its host and what it sends; state "off by default".
- README *Permissions*: add the new permissions from §4 with one line each.
- SPEC §1 *Out of scope*: remove "online lyrics" and "tag editing" (the latter already shipped).

---

## 4. Permissions the roadmap would add

Each permission is requested only when its feature is first used, after a one-screen rationale with
"Not now". Denial disables that feature only.

| Permission | Feature | Rationale shown to the user | Status (2026-12-23) |
| --- | --- | --- | --- |
| `CAMERA` | QR joining (Jam, Device sync) | "To scan the code on the other phone. The camera is used only while the scanner is open; nothing is saved." | In the manifest (#91) |
| `RECORD_AUDIO` | Jam delay calibration | "To hear a short test tone from each speaker and line them up. Audio is analysed on this phone and never saved or sent." | Not added: the calibration is deferred (row 49). The FFT visualizer does not need it (it analyses the app's own audio chain, D-100) |
| `MANAGE_EXTERNAL_STORAGE` (Android 11+), `WRITE_EXTERNAL_STORAGE` (up to API 29) | Folder rename, move and delete | "To show your folders and let you rename, move or delete files and save cover art next to them. SonoraKMP only changes files when you ask." | In the manifest (#148, D-103); asked after an in-app rationale when a file action needs it, and since #222 also up front by the tag editors, with an optional onboarding row (D-121). Saving `folder.jpg` shipped with the album lookup (#154, D-109) |
| `SCHEDULE_EXACT_ALARM` (API 31-32) / `USE_EXACT_ALARM` (33+) | Wake-up alarm | "So your alarm rings at the exact minute you set." | Granted at install, never asked: `AlarmManager.setAlarmClock` needs it, and Android 17 mutes the alarm without it (D-133) |
| `USE_FULL_SCREEN_INTENT` | Wake-up alarm | "To show the alarm on the lock screen." | In the manifest (#143) |
| `RECEIVE_BOOT_COMPLETED` | Wake-up alarm (re-arm after reboot) | "So your alarm still rings after the phone restarts." (no dialog; listed in Settings → Privacy and data) | In the manifest (#143) |
| `BLUETOOTH_CONNECT` (API 31+) | Bluetooth output details ("Show Bluetooth details") | "To show what your Bluetooth headphones report: link type, sample rates and formats." | In the manifest (#152, D-106); asked only on tap, after an in-app rationale. Per-output profiles still use the audio device type and name without it (D-88); the active codec is not shown |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | OEM guidance (optional exemption) | "Some phones stop music apps in the background. Allowing this keeps playback and Jam running; it does not make SonoraKMP use more battery when idle." | In the manifest (#93), optional |
| USB device grant (runtime dialog, no manifest permission) | USB DAC | "To send audio directly to your USB DAC." | Not started (row 56) |
| `INTERNET` (already present) | Online opt-ins | Covered by the Online features disclosure (§3.2) | Present |

Settings → Privacy and data lists every permission and its feature (`PermissionCardsTest` compares the list with the manifest).

### Needs a device check

Apart from single-song Opus tag editing (#222), everything merged so far was verified by unit tests and CI only. These need a real phone before anyone relies on them:

- Gapless playback with the custom audio chain
- AIFF, ALAC and the FFmpeg fallback (AC-3, E-AC-3, DTS, TrueHD)
- Audibility and levels of the parametric EQ, crossfeed and per-output profiles
- The overlapping crossfade (experimental)
- CUE albums (virtual tracks)
- Clipped songs (cue points)
- Queue restore after the app is killed
- Bluetooth reconnect
- EBU R128 scan while charging and idle
- The wake-up alarm under Doze and OEM battery killers, and the full-screen intent on API 34+
- Folder file operations on an SD card, and the All files access flow on different Android versions
- Mixtape transfer between two phones
- The QR scanner
- The quick settings tile
- Headset double and triple press timing with real headsets, and what Android reports for Bluetooth outputs ("Show Bluetooth details", permission flow on Android 12 and newer)
- Synced lyrics from a real SYLT-tagged MP3, and the lyric card's look and text fit (including ja and tr) and share sheet hand-off
- Album lookup against real MusicBrainz and Cover Art Archive answers (multi-disc, various artists), saving `folder.jpg` (also on an SD card) and the rescan after writing
- BPM and energy analysis: accuracy on real music (octave errors), CPU and battery cost while charging, and the Room v11 upgrade on an existing library
- Tag editing after #222, beyond editing one Opus song: batch editing, other formats, All files access taking effect without a restart on Android 17, the MediaStore id staying the same after an in-place write, and writes through picked folders and MediaStore
- Batch album lookup and batch apply: the notification and Stop action, pausing and resuming on Wi-Fi changes, resume after the process is killed, per-file prompts on Android 10, SD card writes, and the repair flow after a cut-off write
- Suggested cue points: the hand-over between the preview and the main player, and preview start time on large FLAC files
- Smart shuffle's tempo and energy steps, by ear
- Now Playing: the look of every cover-led style and its Lyrics, Up next and Related views in light, dark and AMOLED, the steady controls (#219), the three lyrics button states (#220), and TalkBack on them
- Style preview: the grow transition, insets and swiping cost
- Sharper artwork: rebuild time and cache size on a large library, and memory use while swiping Now Playing
- App theme: the splash on Android 12 and newer after changing Appearance, and system bar icons on Android 7 to 10
- Search speed on a large library
- Large library: warmth and smooth scrolling during the first scan, closing the app halfway through it, and *Clear cache* in Android's settings (covers return after opening the app)
- Folder scan: speed on a large library, songs staying after an incomplete scan, and playback of DSF, OGA, M4B and MKA files
- The duplicate finder: A/B preview, bulk selection, delete and Undo
- A-B loop, Driving mode, the notification action, and Jam guests fetching missing songs

---

## 5. Suggested order of pull requests (first 12)

One feature per PR, Conventional Commit titles, all strings in en/ja/tr. Small foundation fixes not listed
(D5, D7, D10-D12, D14, D16) can go as independent `fix:` PRs in parallel at any time.

| # | PR | Scope | Depends on | Test notes |
| --- | --- | --- | --- | --- |
| 1 | `build(shared): commit room v4 schema and test 3 to 4 migration` (D6) | Export `4.json`, `MigrationTest` 3→4, CI step `git diff --exit-code shared/schemas` | - | MigrationTest with real v3 fixture; CI fails on a schema change without JSON |
| 2 | `fix(settings): recover from corrupt datastore` (D3) | `ReplaceFileCorruptionHandler` on every DataStore, log once | - | Host test writing garbage bytes → defaults, no crash |
| 3 | `perf(shared): move saved queue to its own store` (D4) | New file store, one-time migration from prefs key, write on change with debounce | 2 | PlaybackPersistence tests (also closes part of D9): migrate, restore, 10k items |
| 4 | `perf(library): share one songs flow` (D1) | `LibraryRepository.songs: StateFlow`, mapping off main thread, all 9 call sites | - | Test that one emission feeds all collectors; Home VM test |
| 5 | `fix(home): reorder sections from a handle only` (D2 + D13) | Drag handle or edit mode, tiles keep long-press, TalkBack move actions | 4 | Compose UI test: long-press tile opens menu, handle drags; a11y actions present |
| 6 | `fix(security): limit fileprovider paths` (D15) | Remove `root-path`/`external-path .`; audit all `getUriForFile` callers (share, updater) | - | Robolectric: update install + share still resolve; arbitrary path throws |
| 7 | `feat(library): exclude folders and short tracks` | Exclude list, min length (default 30 s off), `.nomedia` toggle, applied in both scanners | 4 | Scanner unit tests per rule; rescan removes rows but keeps stats (relink by path) |
| 8 | `feat(home): dust off section` | New `HomeSection` key, query over shared flow + stats (plays ≥ N or favourite, last played ≥ 90 days) | 4, 5 | Pure logic test with clock; HomeLayout parse keeps unknown keys |
| 9 | `feat(shared)!: record play events` (enabler) | Room v5 `play_events`, `RecordSkip` gets position, retention setting (default 1 year), backup excluded (v1 format unchanged) | 1 | MigrationTest 4→5; tracker tests for completed/skipped/seek |
| 10 | `feat(stats): collector's ledger` | Read-only report first (dupes, split albums, gaps, missing art, low bitrate, no RG, lyrics coverage), worker charging + idle | 4 | Rule tests on fixture libraries; worker constraints asserted |
| 11 | `feat(stats): listening diary` | Diary screen, on this day, heat grid, forget-this-day, CSV/JSON export via SAF | 9 | Aggregation tests across DST/timezones; forget deletes rows and caches |
| 12 | `feat(net): online features foundation` | `OnlineClient`, limiter, cache, backoff, switches, disclosure, README/SPEC privacy wording (§3.3), UA change for updater | 1 | MockEngine: UA header, 1 req/s spacing, 429/503 backoff, global switch blocks sockets |

Then: LRCLIB lyrics (needs 12), artist delimiters, enhanced LRC, QR joining, smart playlists + rating
(migration v6), batch tag edit, R128 scan, cue points (needs 9), FFmpeg extension (before any codec claim in
README).

---

## 6. Rejected / not planned

| Item | Reason |
| --- | --- |
| Android Auto | Owner decision (D-52); the service stays a `MediaLibraryService` for system controllers only. |
| Chromecast / casting | Owner decision; requires Google Play services and a network route out of the LAN-only model. |
| DLNA/UPnP renderers, Subsonic/Jellyfin/Plex/streaming clients | SonoraKMP plays files you own on the phone; streaming is out of scope (SPEC §1). Jam covers "play together". |
| Discogs | Duplicates MusicBrainz/CAA (open data, no token); Discogs needs a per-user token for images, 60 req/min per IP authenticated (25 unauthenticated), and its data/image terms restrict reuse; no gain worth the extra account. |
| Cloud sync / any owner-run server or account | Owner constraint; Device sync (LAN, one-way, D-69) is the sync story. |
| Wear OS | Owner decision 2026-12-05: not planned (also needs Google Play services, conflicting with D-70). |
| Spotify/Apple Music/YouTube metadata | Commercial APIs with keys and terms that forbid this use or need accounts. |
| Scraping lyric sites (Genius, Musixmatch HTML) | Violates terms; LRCLIB is the only lyrics source. |

Of the `FEATURE_IDEAS.md` items not ranked here, genre/year browsing, per-song hide, search history, swipe actions,
queue undo for clear, the notification action, the backup reminder and Jam fetch missing songs have shipped (#175 to
#177, #179 to #181, #183, #187), and so has sharing a song file. Jam mid-song seek stays in that backlog.


---

## Owner decisions (2026-12-05)

- No Wear OS.
- Update check stays on by default and keeps its own switch.
- No Last.fm feature. ListenBrainz scrobbling (shipped in #99) was removed again: "Remove ListenBrainz integration." Stored token and queue are deleted on update (D-107). There is no scrobbling target now.
- Lyrics: personal display only, credit LRCLIB, never share whole lyrics.
- Cover Art Archive images: personal use, saved/embedded only on explicit request.
- User-Agent: `SonoraKMP/<version> ( https://github.com/yurtemre7/SonoraKMP )`.
- Play events: 1-year retention by default, which keeps all of last calendar year (D-138); in backups and Device sync since D-126.
- AutoEQ: only use it if its licence is verified to permit it; otherwise skip bundling and download only the one profile the user picks. Outcome: nothing is bundled; `ParametricEQ.txt` import and export exists (#117); the one-profile download is not built (row 60).
- MANAGE_EXTERNAL_STORAGE approved for folder browsing and file operations (shipped with rename and delete in #148, move in #149; D-103, D-104).
- Wake-up alarm: uses `setAlarmClock` with the exact-alarm permission, and plays at the alarm volume (D-133).
- Execution: implement one item per PR in rank order; Opus advises on decisions, Sonnet implements, Haiku summarizes.
