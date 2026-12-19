# Batch album lookup (MusicBrainz + Cover Art Archive)

Status: approved by the owner on 2026-12-19. Roadmap row 61, the part D-109 left out ("batch lookup across many albums").

## Why

The single-album lookup (D-109, `AlbumLookupSheet`) fixes one album per visit. A library with dozens of albums
that lack a year, a cover or an album artist needs the same fix in one go, without giving up D-109's rules:
nothing is sent without a tap, and nothing is written to a music file without the owner seeing it first.

## Goals

- One tap starts a lookup over many albums. A live progress bar shows in Settings and in a notification, with Stop.
- The run keeps going when the owner leaves the screen. If the process is killed, it resumes from the next album
  that has not been looked up yet.
- Results wait in a persistent **Review matches** list until the owner applies or skips each one.
- Applying uses the existing preview-then-write path (`BatchTagEditSheet(prefill)`), so every D-109 safety rule
  carries over:
  - tags are offered only when the track count and order match (`AlbumLookup.matchTracks`);
  - writing waits for *Write to N files*;
  - an existing `folder.jpg` needs the extra confirmation.

## Non-goals and anti-goals

- **Never** write tags, embed art or save `folder.jpg` without the owner's review and confirmation for that album.
  There is no "apply all" that skips the preview.
- **Never** start on its own. There is no schedule, no trigger after a scan and no automatic resume after an app
  update or reboot beyond finishing a run the owner started. D-109: "no automatic bulk lookups".
- No new online switch. The run needs the global Online features switch and `OnlineFeature.MetadataLookup`.
  Cover previews also need `OnlineFeature.CoverArt`; with only that switch off, the run still finds tag matches,
  but without covers.
- No choosing among several front images, release-group art or disc-level matching (still out of scope, as in D-109).
- Do not touch the single-album sheet's behaviour.

## Decided by the owner

- **Approach:** "A and B". It starts at once on a tap with live progress, like `BatchLyricsFetcher`. It survives
  leaving the screen and process death, and the results wait in a review list.
- **Review before write:** every match is reviewed per album (option 4a). Nothing is auto-applied.
- **Network:** Wi-Fi (unmetered) only by default, plus a switch *Also use mobile data* (default off). There is no
  charging requirement.

## Behaviour (proposed in conversation, not objected to)

### Entry point

The entry is **Settings › Library › Look up albums online**, with a second entry from the Collector's ledger.

- The screen shows:
  - how many albums are candidates;
  - Start and Stop;
  - the progress (*14 / 38 · about 1 min*);
  - the *Also use mobile data* switch;
  - a *Review matches (n)* row.
- With a switch off, the screen explains why and links to Settings › Online features. Nothing is sent.

### Candidates

By default, candidates are albums that miss something:

- no artwork;
- no year on any track;
- or a blank or unknown album artist.

An *Include all albums* option widens it to every album. Compilations (*Various Artists*) are still candidates;
the existing query rule leaves the artist out for them.

Albums are grouped exactly as the Albums tab groups them.

### Run

The run works through one album at a time, at the shared musicbrainz and coverartarchive budget of 1 req/s, via
`OnlineClient`. Each album costs about three requests, plus one preview:

1. Search (`searchReleases`) and rank (`AlbumLookup.rank`).
2. Load the track list for the best release when its quality is Strong or Good, then `matchTracks`.
3. When `CoverArt` is allowed and the album has no art: fetch the cover index and a 250 px preview.

The 500 px image is downloaded only when the owner applies the cover, as in D-109.

A Weak best match, or no result, is stored as **No match**, with the ranked list kept so the owner can pick
another release.

### Lifecycle

- The run is a WorkManager job with an unmetered constraint, or connected when mobile data is allowed. It is
  expedited or runs in the foreground with a notification while it works.
- Stop cancels the job.
- Losing Wi-Fi pauses the run. It continues when Wi-Fi is back, because WorkManager holds the constraint, and the
  notification says it is waiting for Wi-Fi.
- Each finished album is persisted before moving on, so a killed run resumes at the next album.
- An album already in the review list (pending, applied or skipped) is not looked up again in later runs unless the
  owner chooses *Look up again*.

### Review matches

The list is persistent, with one row per album:

- the album and its cover;
- the proposed release (title, artist, year, track count, country, format);
- the Strong, Good or Weak label;
- a diff of old and new values for album, album artist, year and track titles;
- a cover preview when one was found.

Each row has these actions:

- **Apply:** opens the existing `BatchTagEditSheet` prefilled exactly as `AlbumLookupSheet` hands it over (fields,
  per-song titles, cover bytes after downloading the 500 px image, `folder.jpg` option with its rules). The row is
  marked applied only after a successful write.
- **Skip:** dismissed, and not looked up again.
- **Other release:** opens the album's single lookup sheet with its stored results, so no new search is needed when
  they are still cached.

**No match** rows offer *Search yourself* (the single sheet).

When the library changes so that an album's songs no longer match the stored track ids, the row says the album
changed and offers *Look up again* instead of Apply.

### Privacy and backups

- The review list lives in app-private storage.
- It is not included in backups, consistent with online results being local, and it is cleared by the app's data
  wipe (`AppWiper`).
- *Also use mobile data* is an online setting, so it is **not** backed up (AGENTS.md: online switches never are).

## Approaches considered

- **A. Background job plus review list.** Survives leaving the app and runs gated, but there is no live sense of
  progress unless one is added.
- **B. Foreground sheet like the batch lyrics fetch.** Live progress and simple, but runs on any network and is
  lost when the app is killed.
- **C. Ledger-only, one album at a time.** The least code, but it is a faster single lookup, not a batch.

The owner chose a blend of A and B: B's tap-to-start and live progress, with A's persistence, network gate and
review list. The candidate list follows C's "only what is missing" idea, with an option to include every album.

## Left to the builder

- **Storage for the review list and run state.** Room needs a version bump, a migration and a `MigrationTest` per
  AGENTS.md. An app-private JSON or TSV file avoids that, as `FetchedLyricsStore` and `HiddenLyricsStore` do;
  prefer the file unless queries need Room.
- **Exact WorkManager shape:** expedited versus a foreground service, and notification channel reuse.
- **Where the shared lookup logic lives:** commonMain, reusing `MusicBrainzClient` and `AlbumLookup`, with tests.
- **Wording.** All strings go in a new `strings_album_lookup_batch.xml` with EN, JA and TR parity
  (`docs/TRANSLATING.md`).
- **Docs.** A SPEC decision entry (D-118), a ROADMAP row 61 status, a CHANGELOG Features entry and a FEATURE_IDEAS
  status if it applies.
- **Tests.**
  - Candidate selection.
  - Resume after kill (the persisted cursor).
  - Gating with every switch combination: nothing is sent when one is off.
  - Rate limiting goes through `OnlineClient`.
  - Weak matches are stored as No match.
  - Apply never writes without the sheet's confirmation.
  - The changed-album check.
  - The store round trip and the `AppWiper` cleanup.
