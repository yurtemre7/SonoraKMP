# Feature ideas

Suggestions collected for what users expect from a local music player. Only the
ones marked **Planned** are being built and **Done** ones are merged; the rest is a backlog, each
to be picked up on its own branch (`feat/<name>`) with its own pull request.

Status: **Planned** · **Done** · Idea (not requested yet) · Not planned (decided against)

## Library and browsing

| Idea | Status | Notes |
| --- | --- | --- |
| Embedded lyrics (ID3 `USLT`, Vorbis `LYRICS`) as a fallback to `.lrc`/`.txt` sidecars | Done | #20 |
| Smart lists: recently added, never played, most played | Done | #22 |
| Weekly mix (auto-generated every Monday from what you play, saveable as a playlist) | Done | Playlists tab card |
| "Why this?" reason on weekly mix picks ("favourite, not played for 3 months", "you often play this in the evening", ...) | Done | secondary line on weekly mix rows and a "Why this?" row in the song action sheet; computed locally from play stats (`PickReasons`), no network. Recommended row and smart shuffle do not show it yet |
| Folder browsing (file-tree view next to Songs/Albums/Artists) | Idea | |
| Genre and year browsing | Idea | `genre` and `year` are already on `Song` |
| Configurable artist delimiters, never-split names and genre splitting | Done | Settings > Library > Artists and genres; applied at grouping time (no rescan, no schema change), defaults match the old built-in splitting |
| Exclude folders and a minimum track length | Done | Settings > Library > Exclusions: excluded folders, minimum length (off/15/30/60 s), `.nomedia` switch; applied in both scanners, stats are kept |
| Per-song ignore/hide | Idea | |
| Search history / recent searches | Idea | |

## Playback and queue

| Idea | Status | Notes |
| --- | --- | --- |
| Save queue as playlist | Done | #21 |
| Fade between songs (fade out and in, no overlap) | Done | settings → Playback; a true overlapping crossfade needs a second player and is still an idea |
| Skip silence | Done | settings → Playback |
| ListenBrainz scrobbling (opt-in) | Done | Settings → Online features: paste your user token, validate, `playing_now` and one listen per finished song (> 30 s, played half or 4 min), offline queue flushed in batches by WorkManager. No Last.fm (owner decision) |
| Battery optimisation guidance (per-maker steps, optional exemption request) | Done | Settings > Playback > Keep playback alive; bundled text, optional `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, nothing runs in the background |
| Smart shuffle (weights skips, favourites and recency; avoids back-to-back artists) | Done | settings → Playback |
| Jam: synchronized playback on up to 8 phones on the same Wi-Fi (6-digit code, each phone plays its own copy) | Done | settings → Jam, Now Playing menu, weekly mix; see [JAM.md](JAM.md) |
| Jam: stream or fetch songs a guest lacks (via device sync) | Idea | today such songs show as "Not on this phone" and are skipped on that phone |
| Jam and device sync: QR-code joining | Done | host shows a QR with address + the same 6-digit code, guest scans it (optional CAMERA, only while the scanner is open); typing the code stays the fallback (ROADMAP rank 20, SPEC D-76) |
| Jam: session recap (who, duration, songs; save as playlist) and "pass the aux" (host hands queue control to a guest) | Done | memory-only recap sheet; additive `auxGuestId` in the Jam state (ROADMAP rank 23, SPEC D-78) |
| Jam: host seek mirrored mid-song | Idea | guests correct at the next pause or song change, by design (sound quality over sync) |
| Remember position for long files (audiobooks, podcasts) | Done | songs of 10 / 20 (default) / 45 min or more resume where they were left, or never; per song, last 200 kept (ROADMAP rank 32, SPEC PLAY-30) |
| Quick Settings tile for play/pause | Done | shows the song title while playing; opens the app when nothing is loaded (ROADMAP rank 26) |
| Sleep timer by number of songs (2, 3, 5, 10) | Done | #23 |
| Output switcher on Now Playing | Done | system picker on Android 14+, volume panel on 10 to 13, hidden below (ROADMAP rank 27) |
| Relative paths in M3U export | Done | switch in Settings > Library, default on; import resolves relative entries (ROADMAP rank 30) |
| Configurable Now Playing action buttons and seek bar style | Done | show/hide and reorder Favorite, Sound effects, Audio output and Sleep timer; wavy or flat seek bar, with live preview (ROADMAP rank 28) |
| Pinch to zoom the album grid | Done | two fingers set 2 to 5 columns with a tick, remembered per device; the Artists tab is a list, so it has no columns (ROADMAP rank 29) |
| Sleep timer until the end of the album | Done | switch in the sleep sheet; counts the contiguous album run left in the queue and runs as a song-count timer |
| Record mode: play an album as Side A / Side B | Done | "Play as record" on the album screen splits at the track boundary nearest half the duration; Side label on Now Playing and the queue, a dismissible "Flip the record" card, optional pause at the flip (Settings > Playback > Queue, off by default). Lasts while the queue is that album in order (ROADMAP rank 31) |
| Android Auto / media-browser service | Not planned | dropped on purpose (D-52); not wanted |
| Chromecast / casting | Not planned | decided against: needs Google Play services and the network |

## Quality of life

| Idea | Status | Notes |
| --- | --- | --- |
| Swipe actions on song rows (play next, add to queue) | Idea | |
| Queue undo covering clear-queue | Idea | `insertAt` already undoes single removals |
| Share a song's file | Idea | |
| Edit tags and lyrics in the app | Done | title/artist/album/album artist/genre/year/track/disc/lyrics; cover art editing and batch edit are still ideas |
| Notification / lock-screen custom actions (favourite, repeat) | Idea | |

## Stats and privacy

| Idea | Status | Notes |
| --- | --- | --- |
| Listening streak and year in review | Done | streaks and the year heat grid ship in the Listening diary (from `play_events`, no extra migration); a dedicated year-in-review summary is still an idea |
| Listening diary: per-day plays, "on this day", forget a day, history retention | Done | Stats → Overview → Listening diary |
| Export listening history to JSON/CSV (local only) | Done | Listening diary, saved through the system document picker |
| Albums heard start to finish | Done | Stats > Overview tile and a badge on the album screen; every track Completed in one session (no other album in between, gaps up to 45 min), derived from `play_events`, no schema change |
| Backup reminder | Idea | |

## Bugs to audit

Reviewed so far: queue, lyrics, M3U, search, stats tracker. Not yet audited:
playback service, device sync, updater.
