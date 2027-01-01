# Sonora design system — "Sleeve"

Sonora plays music files people own and keep. The visual language comes from
that world: the printed record sleeve, the CD spine on a shelf, the label
sticker. It borrows their **flatness, type and colour** — not their textures.
No skeuomorphic grain, no fake chrome, and **no gradients anywhere**.

It is Material 3 Expressive underneath (`MaterialExpressiveTheme`,
`MotionScheme.expressive()`, expressive components) but never stock M3.

Revision 2 (2026-11-10) replaced "Afterglow" (cream + terracotta, animated
gradient backdrop, gradient placeholders, all-caps eyebrows) after review: those
read as generic generated design.

## 1. Color

Flat colours only. A surface is one colour; tone changes come from stepping
between palette values, never from blending them.

| Token | Hex | Role |
| --- | --- | --- |
| **Fog** | `#E9EBEF` | light background (cool grey, not cream) |
| **Ink** | `#141A2E` | light text; dark-mode deep surfaces |
| **Cobalt** | `#2A44D4` | primary: play, progress, current track, links |
| **Label** | `#F2C230` | sticker yellow: fills only (badges, selected chip, "new version"), always with Ink text |
| **Moss** | `#4F7A5A` | tertiary: success, stats highlights |
| **Night** | `#10142A` | dark background |

| Role | Light | Dark |
| --- | --- | --- |
| background / surface | `#E9EBEF` | `#10142A` |
| surfaceContainerLow / Container / High | `#F3F4F7` / `#E1E4EA` / `#D6DAE2` | `#171C36` / `#1D2341` / `#252C4D` |
| onSurface / onSurfaceVariant | `#141A2E` / `#454C63` | `#E4E7F2` / `#A9AFC6` |
| primary / onPrimary | `#2A44D4` / `#FFFFFF` | `#9DB0FF` / `#0B1A6B` |
| primaryContainer / on | `#DDE2FF` / `#0B1A6B` | `#2234A8` / `#DDE2FF` |
| secondary (Label) / on | `#F2C230` / `#141A2E` | `#F2C230` / `#141A2E` |
| tertiary (Moss) / on | `#4F7A5A` / `#FFFFFF` | `#9CC7A6` / `#12301B` |
| outline / outlineVariant | `#767D93` / `#C3C8D4` | `#7C839C` / `#363D5C` |
| error | `#B3261E` | `#FFB4AB` |

AMOLED ("Pitch black"): dark scheme with background/surface `#000000` and
containers `#0B0D18` / `#11142A` / `#181C36` (navy-tinted, not neutral grey).

### Color sources (parity with the Flutter "Color source" setting)

1. **Sleeve** (default): the hand-tuned roles above. Not generated.
2. **Named palettes**, hand-tuned like Sleeve, each with a light, dark and pitch black scheme (`NamedThemes.kt`, from
   three accents, an ink and a surface): *Greenery* (botanical green), *Sakura* (cherry pink, leaf, dusk violet),
   *Lagoon* (deep teal, coral, blue), *Ultraviolet* (violet, acid lime, magenta), *Cassette* (burnt orange, amber,
   teal on tape grey), *Glacier* (ice blue, aurora mint, dusk), *Merlot* (wine red, brass, olive) and *Mono* (black
   and white, one red).
3. **System (Material You)** on Android 12+; hidden below API 31.
4. **Album art**: seed from the current cover (AndroidX Palette, vibrant →
   dominant), scheme via MaterialKolor `PaletteStyle.TonalSpot`. Colour changes
   animate as a solid crossfade (450 ms, emphasized), never a gradient.
5. **Custom accent**: user-picked seed from the swatch picker.

The picker is a grid of cards, each drawn in the theme's own colours for the current brightness (`ThemePicker.kt`): 3 per
row, 2 from 1.3x text size. Sources that follow something carry its icon.

### Contrast

* Text ≥ 4.5:1, large text and icons ≥ 3:1. Label yellow never carries text in
  light mode except Ink on Label (10:1).
* `ContrastTest` checks onPrimary/primary and onSurface/surface for every source
  in light, dark and AMOLED; generated album-art schemes that fail fall back to
  `Contrast.Medium`.
* Text never sits on artwork. Overlays use a flat `surface` at 88% opacity.

## 2. Typography

**One family: Bricolage Grotesque** (variable `opsz`, `wdth`, `wght`;
`res/font/bricolage_grotesque.ttf`, OFL). Its width axis does the work a second
family would: condensed for titles and spines, normal width for reading.
Japanese falls back to the system CJK font (Noto Sans CJK JP).

| Role | Size / line | Weight | Width | Use |
| --- | --- | --- | --- | --- |
| displayLarge | 64/64 | 800 | 75 | **Spine** title (rotated) |
| displaySmall | 40/44 | 750 | 75 | stats figures |
| headlineLarge | 32/38 | 700 | 80 | screen titles |
| headlineMedium | 26/32 | 700 | 80 | album/artist/playlist titles |
| titleLarge | 20/26 | 650 | 90 | sheet and dialog titles |
| titleMedium | 16/22 | 600 | 100 | song title in rows |
| bodyLarge / bodyMedium | 16/24 · 14/20 | 400 | 100 | text, artist lines |
| labelLarge | 14/20 | 600 | 100 | buttons |
| labelMedium | 12/16 | 600 | 100 | chips, counts |

Rules:
* Sentence case everywhere. **No all-caps labels or eyebrows.**
* Times, durations and counts use tabular figures (`fontFeatureSettings = "tnum"`).
* No single highlighted word in a title (no colour/weight accent on one word).
* `opsz` follows the font size; line length ≤ 70 characters on tablets.

## 3. Shape

* Corner scale: 4 / 8 / 12 / 20 / 28; pills only for buttons and chips.
* **Artwork is a sleeve**: square with 8 dp corners (rows: 6 dp). Never round.
* **Typographic sleeves** (missing artwork): a flat block in Cobalt, Ink or Moss
  (picked by title hash), album title set left-aligned at the bottom in
  condensed 800 weight, artist above it in body weight, 12% inset. Like a
  white-label promo pressing. No gradients, no generated patterns.
* Artist avatars: `MaterialShapes.Cookie9Sided` (the only organic shape outside
  the play button), filled flat when no image exists, with the initial.
* Play/pause button: `Circle` (paused) ↔ `Cookie9Sided` (playing) morph on tap,
  spring. It does **not** rotate.

## 4. Motion

* `MotionScheme.expressive()`; motion answers the user (open, expand, reorder,
  confirm) and shows what changed.
* Ambient motion always means "this is playing": the wavy seek bar (amplitude 0
  when paused), the equalizer bars on the current row, and on Now playing the cover,
  which pulses with the kick and gathers and bursts around a drop (D-169). What is
  drawn there stays behind text and controls, uses the accent colours, and never
  flashes: at most three beats a second, each a small change of brightness.
* Navigation: shared-axis X for push; predictive back scales the outgoing scene
  to 0.94 with 28 dp corners.
* Mini player → Now Playing: shared element on the sleeve and title.
* Reduce motion (animator scale 0): wave, bars and cover freeze, transitions become fades.

## 5. Signature: the Spine

The one bold element. Everything around it stays quiet.

* **Now Playing (portrait)**: the song title runs bottom-to-top along the left
  edge in displayLarge condensed, Ink on Fog (or onSurface), clipped by the
  screen edge if long rather than shrunk; the sleeve sits to its right, the
  controls below. Artist and album sit horizontally under the sleeve.
* **Album / playlist header**: the title as a spine beside the sleeve, track
  count and total time below in tabular figures.
* **Tablet / landscape**: the spine is the divider between the library pane and
  Now Playing.
* Accessibility: the rotated text is decorative for TalkBack; the same title is
  exposed once as a heading.
* **Long titles** (Modern, Vinyl, Minimalist): the Spine is the only title treatment. A title the Spine has to cut also
  shows in full, under the cover (Minimalist: above the time), decided before layout so the cover is sized once. The
  former *Title style* setting is gone; Gallery is the style with a plain title under the cover.
* **Seek bar style and action buttons** (Settings → Now playing, both shown in the live preview): the seek bar
  is *Wavy* (default; waves while playing), *Flat* (a straight line, nothing animated) or *Waveform* (the song's loudness
  as bars, its bass as their solid core, not animated; flat until the song was analysed); key `seekbar_style`. The
  secondary buttons beside shuffle/repeat (Favorite, Sound effects, Audio output, Sleep timer) each have a switch and
  move up / down buttons; the shown subset in order is stored as a comma list (`np_actions`, e.g. `favorite,sleep`;
  unknown keys ignored, missing = all four in the old order, empty = none). Both keys are KMP only, per device, not in
  backups. Shuffle and repeat stay fixed.
- Home screen (*Settings › General › Home screen*, or the pencil on Home): pick one of the five styles of §6b, then set up
  the picked one. The pictures show the user's own Home in each style, drawn live. The Cards, the Shelf and the Page have parts to put in
  order or turn off (drag, or "Move up" / "Move down" for TalkBack); all keys (`home_*`) are per device and not in backups.
- Home search: the magnifier on Home, or pulling Home down past its top, opens a
  full-screen search layer (same field as the Library). It lists every song by title while the query is blank, then
  the matches (title, artist, album); tapping a song, Play or Shuffle starts a session from the listed songs. Back or
  the close button leaves it and clears the query.

## 6. Other components

1. **Play button** — the morphing cookie (§3), 56–88 dp.
2. **Seek bar** — `LinearWavyProgressIndicator` track with a draggable thumb;
   elapsed/remaining in tabular figures (h:mm:ss when ≥ 1 h). Moments of the song
   are marked along its upper edge (`MomentMarks`: arrowhead in `primary` = drop, only its outline = *Drop?*, dot in `onSurfaceVariant` = any other)
   and the next one is named between the two times; neither adds height (UI-49).
3. **Now Playing background** — flat `surfaceContainerLow` tinted 12% toward the
   cover's dominant colour. One colour, no blur. The "Blurred backgrounds"
   setting keeps parity: API 31+ only, blur of the sleeve at 40% behind a flat
   88% surface overlay.
   **Backdrops (revised).** The background is one of five, chosen in Settings →
   Now playing, each with a live preview that renders the real backdrop
   on the current cover: *Tint* (default, the flat tinted surface above), *Blur* (the
   blurred sleeve above), *Mesh* (a bilinear blend of the cover's four corner colours), *Aurora* (soft
   moving glows in the corner colours; still with reduce motion) and *Duotone* (the
   cover mapped onto two tones). Key `player_backdrop` (`tint`, `blur`,
   `mesh`, `aurora`, `duotone`), KMP only, per device, not in backups. A stored `poster` (the
   removed copy of the Poster style) reads as Blur. The setting shows only for styles that draw it (Modern, Vinyl,
   Minimalist, Gallery); the others fill the screen with the cover. Legacy mapping:
   when nothing is stored, `blurred_backgrounds = true` reads as Blur and false as
   Tint; choosing a backdrop writes `blurred_backgrounds = !Tint` so backups still say
   whether an image backdrop is on. *Corner palette*: the average of a 15% square at
   each cover corner (pixels with alpha < 16 ignored; a transparent corner takes the
   average of the others). When the four corners are nearly equal (within 24 per
   channel) the theme colour is mixed 35% into the two bottom corners so a flat
   border still gets some depth. Every image backdrop sits under a surface scrim
   whose alpha (0.35 to 0.92) is the smallest that keeps the text at 4.5:1 against
   the palette's average and each corner.
4. **Mini player** — a flat `surfaceContainerHigh` bar docked above the
   navigation bar (not floating), 2 dp Cobalt progress line on its top edge;
   swipe up = open, down = close (with undo), left/right = skip.
5. **Song row** — sleeve thumbnail or track number in tabular figures; the
   playing row swaps the number for equalizer bars and colours the title Cobalt.
   No card per row; rows are separated by space, not dividers.
6. **Section headers** — titleMedium sentence case with a right-aligned count
   ("Albums  42"), only where the count is useful.
7. **Button groups / connected toggles** — repeat, shuffle and the Now Playing
   view switcher (Lyrics / Up next / Related).
8. **Loading** — expressive `LoadingIndicator` for scans and downloads.
9. **Badges** — Label yellow fill with Ink text, used sparingly (new version,
   selection count).
9b. **Quick Settings tile** — one tile, system-drawn. Icon: a solid music note (24 dp vector,
    white, the system tints it). Playing: tile on, the song title as label, the artist as
    subtitle. Paused: tile off, label "Play / pause", the song as subtitle. Nothing loaded:
    off, a tap opens the app. Long-press opens the system tile settings.
9a. **Output switcher** (Now Playing secondary row, between sound effects and the sleep
    timer) — a plain 48 dp `IconButton` with the Speaker icon in `onSurfaceVariant`, no
    state tint because the system sheet owns the state. It opens the system output
    picker (Android 14+) or the volume panel (Android 10 to 13) and is hidden on older
    versions where neither exists.
9c. **Dialogs and the buttons that end them.** Every dialog is a `SonoraDialog` (`ConfirmDialog` and `TextInputDialog` are
    built on it), never a bare `AlertDialog` (`SonoraDialogTest` checks). The caller names the role of a button and the
    role decides its look and place. Editor sheets end in the same row (`ActionButtons`).

    | Role | Look | Place |
    |---|---|---|
    | `confirm`: what the dialog is for | filled; error colour when it deletes, overwrites or ends something | end |
    | `dismiss`: leave without doing it | plain text | before `confirm` |
    | `other`: a real second choice, only where there is one | outlined; error-coloured label when it deletes something | start, apart from the pair |

    When the labels do not fit on one line (long translations, large text), all of them become full width, one below the
    other: `confirm`, `other`, `dismiss`. A dialog that only shows something, or closes when a row is picked, has
    `dismiss` alone. What cannot be brought back asks first in a dialog of its own, also from a red `other`. The label of `confirm` says what happens ("Delete", "Move"), not "OK".
9d. **Sheets.** Every sheet is a `SonoraSheet`, never a bare `ModalBottomSheet`. The window it opens in decides its form:

    | Window | Sheets (menus, editors, pickers) | Dialogs (questions, one field) |
    |---|---|---|
    | Phone, also sideways; a folded foldable; a narrow desktop window | bottom sheet | dialog |
    | From 600 dp wide and 480 dp high: tablet, unfolded foldable, desktop window | centred dialog, at most 560 dp wide | dialog |

    The form stays until it closes, so folding the device or resizing the window keeps what was typed. A tap beside the
    dialog and Back leave it like a swipe down leaves the sheet, with the same question when something is unsaved.
10. **Listening diary** (Stats → Overview → Listening diary) — a year heat grid
    of 12 dp cells with 3 dp gaps, GitHub-style, one column per week (week start
    follows the locale). Level 0 is `surfaceContainerHighest`; levels 1 to 4 blend
    toward the theme primary (Cobalt in Sleeve) at 30, 50, 75 and 100 %, ranked by
    quartile among the active days so one huge day does not wash out the rest. The
    picked day has an `onSurface` outline; a Less/More legend sits under the grid.
    The grid is a canvas, so the day header has previous/next day buttons as the
    non-touch way to move. Streaks are two flat tiles (current on Cobalt, longest on
    `surfaceContainerHigh`) in the same figure style as Statistics. "On this day"
    cards use the Label-yellow year badge with Ink text. Retention is a connected
    toggle group (3 months / 1 year / 3 years / Forever); a choice that deletes
    stored plays asks first. "Forget this day" is a destructive outlined button
    with a confirm dialog; it removes that day's `play_events` rows only, the
    counters on the Statistics pages are not recomputed. Export (CSV or JSON) goes
    through the system document picker, so the file location is the user's choice
    and nothing is uploaded.
11. **Sleep timer: end of album** — a second switch row under "Finish current song"
    in the sleep sheet (same 56 dp row, `titleMedium` label, `bodySmall` helper line,
    `Switch`). The helper line says how many songs are left on the album in the queue
    and the row is disabled with a hint when the current song has no album. Turning it
    on clears the minute and song-count choices; it starts a song-count timer for the
    contiguous run of the current album, so the last song plays to its end (with the
    chosen fade).

## 6b. Home: five styles

Home is the user's own, so it is not one screen. Five styles show the same music and differ in what they are, not in
their colours. The first time, Home asks which one (the pictures are the user's own library); putting it off keeps the
Shelf. The pencil on Home leads back to the choice at any time.

| Style | What it is | What a tap does | The user's own |
|---|---|---|---|
| **Cards** | One card for each thing: where an album was left, this week, mixes, favorites, the library | Opens what it shows, or plays it where there is no page for it (a favorite song, a mix). Cards for one thing have a round play button; in rows of covers a long press plays | Which cards and their order (or a new order every day); *Mixed*, *Classic* or *Compact* |
| **Shelf** | Albums as record spines, thicker the longer they are, in the flat colour of their cover | Pulls the record out: it runs into a slab of its own colour with cover, play and *Side B*. A second tap opens it | Name; shelves in any order (*Go on, Mixes, Forgotten, New here, Unheard, By color, Handpicked*); standing or lying; what makes a spine thick |
| **Page** | Sentences in large type about the user's music | A name opens what it names. A word on a coloured ground can be changed ("Play me *something calm* from *the 1990s*") | Which sentences and their order, the words, large print |
| **Day** | Today from top to bottom: blocks as tall as they were long, a full-width *now*, what usually comes later; the last seven days below | Plays the block again | Whether *later* shows |
| **Jukebox** | Ten or twenty plates with codes | Plays it. So do a letter and a number on the keys, without looking | What each code holds, name, 10 or 20, keys on or off |

The Cards are the first Home (up to 1.31), grown up, and keep its keys, so an old arrangement still counts
(cards that are new since then come after it). The look
decides how they are drawn, never what they say (`CardInfo`): **Mixed** gives every kind its own shape (a large card in
the colour of the cover, a mosaic of the last albums, bars for the week, a numbered list, round covers for *Dust off*),
**Classic** is close to the quiet look of the first Home, **Compact** is one line for each. Two small cards share a row; one whose
neighbour has nothing to say takes the whole width (`Cards.rows`). A wide window has four places in a row instead of two.

When a style is added, `HomeStyle.OFFER` counts up and Home asks once more; "Keep" stays with the present one.

Rules for all of them:

- **Nothing moves under the finger.** The order is made when Home is opened, not while it is looked at (`visit()`).
- **Going on is exact:** "Go on from 2:14" starts the album at that song and that second (`Bookmarks`, from the play log).
- Colours come from the cover's seed and are moved until the text on them reads at 4.5:1 and the block stands out from
  the surface (`spineColors`); with *Colors from the covers* off they are the theme's.
- Library and Shuffle all are at the lower right, within a thumb's reach (`HomeDock`); in a low window they are at the top.
- Large text (from 1.3): the Shelf lies down, the Jukebox gets one column, so names grow instead of being cut.
- With reduce motion records change place without moving. Nothing on Home runs forever.
- A new style is an entry in `HomeStyle` with a name, a description and one composable that reads `HomeUi`.

**Dust off** (the Shelf's *Forgotten*, the Page's "You used to love…"): songs once loved (a favorite, or 5+ plays) but not
played for 90+ days, most played first. Pure selection in shared `DustOff`; a song with no recorded last play is skipped.

## 6b-2. The library lists (revised after the P5-27 identity check)

Side by side with the Flutter app, the first version kept Flutter's structure (greeting title,
search pill with round buttons, "N songs • duration" line, rows ending in duration + ⋮). The lists now
follow the record-collection idea instead:

1. **No section dividers** (tried record-bin divider tabs; removed at the maintainer's request —
   they added noise). Lists run uninterrupted; fast scrolling is a quiet thumb on the right edge
   with a small neutral bubble (surfaceContainerHighest, onSurface text) showing the current
   letter, minute or play band for the active sort.
2. **Rows without ⋮.** Swipe right = play next, swipe left = add to queue (coloured reveal with
   icon, haptic at threshold, snackbar with undo); long-press opens the song action sheet.
   Duration stays at the end in small tabular figures. TalkBack exposes the same actions.
3. **Header.** Condensed screen title (greeting only when a name is set) with the count and
   total time as tabular figures beside it; below it one connected button group:
   Search · Sort · Shuffle. Search expands in place into a field (shared-axis motion); pulling the
   list down also opens it.

**"Why this?" on picks.** Weekly mix rows carry a small secondary line under the artist
(`labelMedium`, primary colour, one line, ellipsized) with the reason the song was picked, e.g.
"Favourite, not played for 3 months". The same text appears in the song action sheet as a
non-interactive "Why this?" row with the sentence as supporting text. Reasons are computed from local
data only (`PickReasons` in `shared`, a typed `PickReason` kind plus parameters; the UI maps it to
plural-aware strings in all three languages). A pick no reason applies to shows no line.

## 6c. Settings map

The root lists every topic in six titled cards; each topic is one tap away and opens a page that is not split further
unless it is an editor or a list of its own. A hub row has a 40 dp tile in the flat colour of its card (App primary,
Listening ink, Music collection tertiary, Connections secondary, Your data primary container, About neutral), the topic
and one line that shows the current value where there is one.

Above the cards a search field (SET-13) opens the search over every topic and setting; results are plain rows with the
page's name below, in one card.

- **App**: Appearance (light or dark, pitch black, colour theme, accent); Now playing (live preview, player style,
  background where the style shows it, seek bar, visualizer, action buttons); General (language, start page, Home screen, song row
  swipes, notification action).
- **Listening**: Playback (between songs; queue; pick up where you left off, with remember position for long songs;
  background and other apps, with Keep playback alive: battery-optimisation status, the system exemption request and
  per-maker steps); Sound (volume levelling, preamp, analysis); Equalizer (parametric EQ); Headphones and Bluetooth
  (connecting, headset buttons, crossfeed, Bluetooth patch, output profiles); Sleep timer and alarm.
- **Music collection**: Library (folder and sync card; exclusions; CUE sheets and M3U. The M3U switch `m3u_relative_paths`
  is KMP-only, on by default and not in backups: paths are written relative to the music folder and stay absolute for
  songs outside it); Titles, artists and genres (title formatting with its preview, artist delimiters, never-split names,
  local artist images, genre splitting); Lyrics (fetch missing, restore hidden); Cleanup and files (Collector's ledger,
  duplicates, album lookup, suggested cue points; unfinished repairs, All files access, diagnostics, Recently deleted);
  Statistics.
- **Connections**: Connect and share (Device sync, Jam, nearby devices, speaker delay); Online features (disclosure, global
  switch, one switch per feature; all off by default; the update check keeps its own switch under Updates).
- **Your data**: Backup and restore; Privacy and data (permissions, app reset).
- **About**: Updates (check, automatic checks, channel, changelog); Info and support; Diagnostics & logs. Debug caches
  appear in debug builds only.

A setting lives where its subject is, not where it was first built.

**Cards.** `settingsGroup` draws a titled card of cells on `surfaceContainerLow`, 2 dp apart, 20 dp corners outside and
4 dp between cells. Cells are at least 64 dp high with 14 dp above and below. Longer help goes under the card as a note,
not into the row.

**Which control.** One kind of value always gets the same control:

| Value | Control |
|---|---|
| On or off | `SwitchRow`: the whole row toggles |
| 2 to 4 short words | `SegmentedRow`: connected buttons |
| Steps of a number, or options with their own mark | `ChipsRow`: all chips visible, wrapping |
| A longer list of names | `ChoiceRow`: the value in a pill that opens a menu |
| A range | `SliderRow`: slider with the live value and minus / plus buttons |
| Something with a look | cards with a picture (colour theme, player style, background) |
| Another page | `SettingsRow` with a chevron |

**When there is little room.** Connected buttons become chips as soon as one label would not fit on its line. A long
dropdown value moves below its title, and from 1.3x text size every dropdown and slider value does. From 1.5x the plain
row icons, which are decoration only, make way for the words. Labels are never cut or shrunk.

Jam recap sheet (modal bottom sheet over any screen when a Jam ends): title, one summary line (duration, song count), "Who was there" (names, with Host / You tags), "Songs played" (numbered title and artist), a note that it stays on this phone, then *Save as playlist* (hidden once saved; the result is a line of text) and *Close*. Pass the aux: on the host Jam screen each guest row has a headphones icon button (primary tint and a "Has the aux" subtitle for the holder) that passes or takes back the aux; a guest holding it sees a note replacing "only the host controls".

QR joining (Jam host screen, device sync sender screen, and a "Scan QR code" button on both join screens): the host
shows a QR card (black modules on a white square with a quiet zone in every theme, 220 dp, one-line caption) between the
code and the address note; it changes with the code and is hidden once the code is used up. The scanner is a plain
settings-style screen: first an explanation of why the camera is needed ("used only to scan a join code, never to take
or save photos") with *Allow camera* and *Enter code instead*; once allowed a square camera preview, a hint and
errors for a wrong or unknown code in the error card. Denied: an explanation with *Open settings* and *Enter code
instead*. Buttons are at least 48 dp; the camera runs only while the scanner is open.

## 6c-2. Tag editor lookup

Inside the tag editor sheet, under the lyrics field: an outlined *Look up on MusicBrainz* button, a one-line privacy
note, then up to five plain rows (title in body, "artist · album · year" in small muted text; the picked one in the
accent colour). Picking fills the fields above and nothing else. *Find cover* appears only once a release is picked and
shows up to four 88 dp square thumbnails with 8 dp corners (a sleeve, never round); tapping one marks it as chosen with a
one-line note and a *Don't use it* text button. The line "Data from MusicBrainz / Cover Art Archive" closes the section
in the small label style. With the switches off the section shows a muted explanation and a text button to Settings.

## 6c-3. ListenBrainz account (removed)

Removed with the ListenBrainz integration (SPEC D-107). Settings → Online features no longer has an account block.

## 6d. Collector's ledger

A read-only library health report, opened from Settings → Cleanup and files. Plain settings-style list, no
cards: a lyrics coverage line, then one collapsible section per finding group (duplicates, split albums, track number
gaps, missing artwork, low bitrate, no ReplayGain tags), each a section header with its count and a one-line hint.
Empty groups are hidden; with nothing to fix the screen says so. A finding row is a title, one subtitle line and two icon
buttons: Show (opens the song's album) and Ignore (hides the finding; remembered per device in settings under
`ledger_ignored`, never synced or backed up). Ignored findings are counted at the bottom with a Restore button. The scan
(`CollectorsLedger`, pure, in shared) runs on `Dispatchers.Default` only while the screen is open; nothing runs in the
background.

## 6f. Record mode

"Play as record" (album screen, outlined button under Play/Shuffle) lays an album out as a record: tracks in album order,
split into **Side A** and **Side B** at the track boundary nearest half the total duration (ties go to the earlier cut;
a single track is Side A only). While the queue is exactly that album in order, Now Playing shows a small Label-yellow
chip ("Side A · 2 of 5", Ink text, tabular figures) under the top bar, and every Up Next row carries its side as the
supporting line. Shuffling or editing the queue ends record mode.

When Side A ends, a dismissible **Flip the record** card (secondary container, album icon, close button) appears under the
chip. Settings › Playback › Queue has "Pause when the record flips" (off by default): playback then waits about eight
seconds, the card offers "Play Side B now", and Side B starts by itself afterwards.

"Albums heard start to finish" is a tile on Stats > Overview and a small badge under the album's meta line (Label fill, Ink
text; "Heard start to finish", with the count from the second time). It is computed from `play_events` on demand.

## 6e. Smart playlists and ratings

Rule-based playlists sit under the three built-in smart list chips on the Playlists tab: a small "Your smart playlists"
header with a plus button, then one plain list row per playlist (sparkle icon in the primary colour, name, live song
count, overflow menu with Edit rules and Delete). Opening one shows the usual song list with Shuffle and Save as playlist
plus a Tune button for the rules. The editor is a full-height modal sheet: name field, two filter chips (match all rules /
match any rule), then one block per rule separated by hairlines. A block is two outlined dropdown buttons (field,
operator), a remove button and the value input fitted to the field (text, two year fields, a number with a unit suffix,
or Yes/No chips). Save stays disabled until the name is set and every rule is complete; an error-coloured line explains why.

The rating is five 48 dp star buttons in a row under the quick actions of the song menu, label on the left. Filled stars use
the theme primary, empty ones `onSurfaceVariant`; tapping the current rating clears it.

## 7. Layout

* Edge-to-edge with inset padding; transparent system bars.
* Left-aligned content; titles align to the same 16 dp (compact) / 24 dp
  (medium+) margin as list text.
* Compact: bottom `ShortNavigationBar`, docked mini player.
* Medium: `NavigationRail`, album grid 3–4 columns. On any width a two-finger pinch on the album grid sets 2–5 columns (spread = bigger sleeves, with a segment-tick haptic); the choice is KMP-only key `grid_columns`, per device, not in backups, and 0 (default) keeps the automatic 160 dp adaptive grid. The Artists tab does the same with its own key `artist_grid_columns` (0 = the plain list, the default; 2-5 = an artist grid of cookie avatars with name and counts below); spreading from 2 columns returns to the list. One-finger scrolling and taps are untouched.
* Expanded (and at least 480 dp high; a phone held sideways stays Medium, D-130): `WideNavigationRail` + list-detail; Now Playing in the right pane
  with the Spine as the divider.
* Settings and text screens max 720 dp wide.

## 8. Accessibility

* Every icon button has a `contentDescription` from resources.
* 48 dp minimum touch targets.
* Song rows merge semantics ("Title, Artist, 3:42, now playing") and expose
  custom actions (play next, add to queue, favourite).
* At font scale ≥ 1.5 the Spine falls back to a horizontal title and marquee is off.
* Contrast verified by `ContrastTest` (§1).

## 9. Website (`/site`)

Same tokens as CSS custom properties, Bricolage Grotesque only (self-hosted
woff2), light/dark via `prefers-color-scheme` plus a toggle.

* **Hero**: a shelf of spines. A row of vertical spines in flat Cobalt, Ink,
  Moss, Fog and one Label-yellow spine, each carrying a real feature name in
  condensed type ("Gapless", "ReplayGain", "Synced lyrics", …); the tallest
  spine reads "Sonora". Headline beside it: "Play the music you own." Then a
  short line and the Download button. No gradient, no glow; one load moment:
  the spines slide into the shelf once (skipped under reduced motion).
* **Features**: a plain two-column list (name + one sentence), grouped by
  Library / Playback / Yours (backup, privacy, languages). No cards, no icons
  grid, no numbers.
* **Screenshots**: phone frames on a flat Fog/Night band.
* Copy: plain verbs, sentence case, no arrows appended to links, no middle-dot
  meta strings.
