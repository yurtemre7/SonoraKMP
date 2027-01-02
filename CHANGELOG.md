# Changelog

All notable changes to SonoraKMP. Generated from Conventional Commits.

## 1.33.2 - 2027-01-02

### Features

- **ui:** The app icon has a mark of its own: two lines between the ear cups, a build-up and the drop. The icon in the status bar matches and is larger

## 1.33.1 - 2027-01-02

### Features

- **library:** The song analysis is now only about moments, waveform, tempo and energy, so *Analyse now* gets through songs without a ReplayGain tag faster. Loudness for volume levelling is measured separately, only while the phone charges and sits idle, with its own switch: *Settings › Sound › Measure loudness while charging*. What was measured before stays

### Fixes

- **library:** A sync that starts while SonoraKMP reads genres and bitrates no longer makes it read some files twice

## 1.33.0 - 2027-01-02

### Features

- **library:** Podcasts have a section of their own: long files leave your library, albums, shuffle and mixes, and pick up where you left off. Open it from the library's ⋮ menu or the Playlists tab
- **library:** *Move to podcasts* and *Move to library* in a song's menu and in a selection work for files of any length, and your choice always counts more than the length. *Settings › Playback › Treat long files as podcasts* (before: *Remember position*) is only the first guess
- **library:** When new files land in Podcasts because of their length, Home and the library remind you to check that no song is among them. After the update this includes the long files you already have
- **player:** Now playing marks the drops, breaks and new parts of a song on the seek bar and names the next one below it. Tap it for the list of all moments and play from any of them. The song you open is analysed right away; the rest of the library while the phone charges. Songs analysed before are heard once more for this
- **library:** New page *Settings › Song analysis*: see how many songs are done, waiting or failed, pause and continue, try failed songs again, or start over. Your own drop marks stay
- **library:** *Analyse now* and *Analyse again* in a song's menu analyse just that song
- **library:** The song analysis is faster: it works on several songs at once, fewer while music plays or when the phone gets warm. *Settings › Song analysis* shows how many songs it does per minute and about how long the rest takes
- **library:** *Settings › Song analysis › Analyse now* no longer waits for the charger. It runs on battery and pauses while the battery is low
- **player:** Tell the app where the drop is: *Mark a drop* in the list of moments (also in Now playing's ⋮ menu), or tap a flag to correct one. When the app is not sure it shows *Drop?* and asks. Your marks are in backups and device sync
- **player:** More songs get moments: smaller changes count in songs that are equally full all the way, the next song is analysed ahead of time, and songs that failed or were edited are tried again. When there are none, the seek bar says why
- **player:** Now playing shows where the intro ends and the outro begins, also for songs that are already analysed. What builds up straight to a drop does not count as an intro. In the list of moments you can move or remove both
- **library:** *Settings › Song analysis* explains what each kind of moment means
- **player:** New seek bar style *Waveform* shows how loud the song is over time, with its bass. *Settings › Now playing › Seek bar*
- **playback:** Save sound effects for one song: set speed and filters in Effects and tap *Save for this song*. It plays with them in every queue and playlist, also after a restart, and the next song goes back to what the queue had. *Reset for this song* removes them
- **playback:** Effects you set for the queue win over saved ones. *Settings › Sound › Saved song effects come first* turns that around
- **jam:** The host chooses whether songs play with the effects saved for them
- **sync:** Device sync can bring the effects saved for songs along, and the receiving phone can leave them out
- **ui:** All dialogs share one set of buttons: the main action is filled (red when it deletes or replaces something), Cancel is plain text and a third choice is outlined. Long labels and large text get full-width buttons instead of being squeezed. The tag, alarm, smart playlist and duplicates sheets end the same way
- **ui:** On tablets, unfolded foldables and desktop windows, menus and editors open as a dialog in the middle of the screen instead of a sheet at the bottom. Phones keep the sheets
- **ui:** Deleting a liner note asks first, and restoring a backup is marked in red, because it replaces your settings and statistics

### Fixes

- **player:** Leaving Driving mode returns to Now playing when you opened it from there, instead of the screen underneath
- **home:** The Library and Shuffle buttons no longer jump beside the title for a moment when you close the search on Home

## 1.32.2 - 2026-12-26

### Fixes

- **library:** A cover you remove from your files or their folder now goes from SonoraKMP too, instead of staying for good. After the update, the first sync looks at every album's cover once
- **library:** After a cover was replaced, the colors taken from the old one no longer stay
- **library:** When a sync can't read your music, SonoraKMP says why: the folder is missing (perhaps its SD card is out), access to music is not allowed, or something else went wrong

## 1.32.1 - 2026-12-26

### Features

- **home:** The Home with cards is back as a fifth style, *Cards*, with your old order and what you had hidden (new cards come after your own order). It is new too: *Mixed* gives every card its own shape and color, *Classic* stays close to the old look, *Compact* fits the most on a screen. New cards show where you left off, your last seven days, today's record, new albums, what you played a year ago, a song you never played and your playlists; *New order every day* changes their places. Home asks once more which style you like, and you can keep the one you have

### Fixes

- **library:** *Sync now* is reliable: it goes on when you leave the page, notices songs another app edited even when Android has not yet, finds covers that were added or changed later, and applies a setting you change while it runs
- **library:** Songs you delete in another app, such as Files by Google, no longer come back while they are in Android's trash, and unfinished downloads no longer show up
- **library:** Songs Android could not read get their title, artist and length from the file, and *Recently added* keeps its order when Android rebuilds its index
- **library:** A file whose name only changed in upper or lower case no longer shows up twice, and keeps its plays, favorite and playlists
- **library:** A new cover no longer makes SonoraKMP measure a song's loudness and tempo again

## 1.32.0 - 2026-12-25

### Features

- **home:** Home comes in four styles, and it asks once which one you like: *Shelf* (your albums stand side by side like records), *Page* (sentences about your music with words you can change), *Day* (what you played today and what fits now) and *Jukebox* (press B, then 2). The pencil on Home changes the style and sets it up; an album you left in the middle goes on at the same second
- **playback:** *Settings › Sound › Hi-res output (experimental)*: plays 24-bit FLAC, ALAC, WAV and AIFF songs in full quality instead of 16 bit, with levelling, equalizer, crossfeed and speed still working. Off by default; if your phone refuses it, songs play as before
- **library:** New music shows up by itself: when you open the app and Android reports new, changed or deleted songs, SonoraKMP updates the library quietly. Songs on an SD card that is out are kept
- **settings:** Search in Settings: finds every setting by its name, page or description and takes you there
- **devicesync:** Songs that Device sync deletes now wait 30 days in *Recently deleted*
- **playlist:** Importing a playlist now says how many of its songs were found
- **widget:** Two new widgets that play with one tap, without opening the app: *Quick start* (Shuffle all, Favorites, Weekly mix) and *Jump back in* (the albums you played last)
- **ui:** App shortcuts: long-press the SonoraKMP icon for *Shuffle all*, *Search*, *Favorites* and *Driving mode*
- **settings:** Seven new color themes: Sakura, Lagoon, Ultraviolet, Cassette, Glacier, Merlot and Mono, each with its own light, dark and pitch black look; *Settings › Appearance* now shows every theme as a card in its own colors
- **settings:** *Settings › Now playing* is simpler: the preview is the real player and opens the full preview with a tap, *Background* only shows for styles that use it, and two options are gone: *Title style* (a title that doesn't fit always shows in full as well) and the *Poster* background, a copy of the Poster style (now shown as Blur)
- **settings:** Settings is rebuilt from the ground up: 20 topics in six cards (App, Listening, Music collection, Connections, Your data, About), each one tap away, with roomier rows and one kind of control per kind of value (switches, connected buttons, chips, dropdowns, sliders with − and +). New pages of their own for Now playing, Sound, Equalizer, Headphones and Bluetooth, Lyrics, and Cleanup and files; every setting is still there and keeps its value
- **ui:** The same song menu everywhere: long-press a song in Home search, Genres & decades, Related or Up next (which adds *Remove from queue*); *Delete* is in every song menu, with a confirmation, Undo and 30 days in *Recently deleted*; *Select* works in Recommended, smart lists, the weekly mix and Genres & decades
- **lyrics:** Save lyrics fetched from LRCLIB as a `.lrc` (or `.txt`) file next to the song: ⋮ › *Save next to song* in the lyrics view; an existing lyrics file is only replaced after you confirm it
- **cue:** Review suggested cue points in one place: *Settings › Cleanup and files › Suggested cue points* (also in the Collector's ledger, with a count) lists every song whose intro you keep skipping at the same spot; play about 12 seconds of the original and of the version that starts at the suggestion, nudge the start by 2 seconds either way, then accept, dismiss or mark several and *Accept all marked*; your music pauses while you listen and picks up again afterwards, and your queue is never touched
- **library:** Apply several album matches at once: *Review matches* gets *Select* (with *Select all strong matches*; only rows Apply can write can be ticked), *Apply N selected* opens one combined preview (every change per album, track titles, cover embed, an optional `folder.jpg` per album with the usual rules, files per album and in total) and writes only after one *Write to N files*, album by album with progress, Cancel after the current album and one combined report; file access is asked once for the whole batch, covers are downloaded only after the confirm, the write keeps going when you leave the screen, and each album is marked applied only when it fully succeeded; *Skip N selected* dismisses several rows. Tag writes are crash-safe: a file is swapped in whole where possible, otherwise a synced backup is kept until the new tags are verified by hash, and a file cut off mid-write is put back on the next start (only if nothing else changed it since; anything else shows as *N files need repair* in Settings › Library, re-checked before anything is restored); two writes never touch the same file at once
- **library:** Choose the album cover: when a release has several front covers, *Look up album online* shows them side by side, and *Review matches* gets *Choose cover*; your pick is what *Apply* and *Apply N selected* use, and the extra previews are only downloaded when you ask to see them
- **player:** The Lyrics button now shows where your lyrics are: *Lyrics* when off, a lighter *Cover* when they sit on the cover, and a solid *Full* in the full view; a long press jumps straight to the full view, and TalkBack reads the state
- **shuffle:** Smart shuffle eases tempo and energy from one analysed song to the next
- **library:** The duplicate finder can select many copies at once

### Fixes

- **playback:** Hiding the song that plays skips to the next one, and hidden songs leave the queue
- **library:** Opening a folder in *Folders* starts at the top of its list, and going back returns to where you were
- **onboarding:** Setup no longer gets stuck on Android 7 to 12 after music access was refused for good: the button now opens the system settings
- **player:** The buttons at the bottom of *Up next* no longer cover the last songs
- **ui:** TalkBack no longer says "Not selected" on every song, and reads the checkboxes of the album lookup
- **l10n:** Many Turkish and Japanese texts are corrected: wrong meanings, wrong names of settings, a mix of formal and informal Turkish, and Japanese punctuation
- **jam:** After a call or a voice message, a guest's phone rejoins the host by itself instead of playing out of step
- **jam:** All phones change songs together again when *Overlap* is on: during a Jam every song plays to its end
- **jam:** A long queue no longer freezes the phone of a guest who doesn't have most of its songs
- **jam:** Going back while joining a Jam no longer leaves the screen stuck on connecting
- **devicesync:** Songs in folders such as *R.E.M.* or with characters such as *?* in their name are now sent, under a name every phone accepts. The sending phone says how many songs it can't send
- **devicesync:** Corrected lyrics and covers now replace the old ones on the other phone instead of arriving as an unused *(2)* copy. The old file waits 30 days in *Recently deleted*, and a file you changed later on the receiving phone stays
- **lyrics:** A broken time stamp in downloaded lyrics no longer closes the app or holds up *Fetch missing lyrics*
- **lyrics:** Lyrics files, playlists and CUE sheets saved in older Japanese, Turkish or Western encodings are readable instead of garbled, and playlists written on a Mac find songs with ş, ü or é in their names
- **library:** Looking up tags, albums or covers works again as soon as you are back online; before, one failed try blocked it for an hour
- **stats:** *Year in review* and *On this day* count a song as played only when you heard at least 80 % of it, as Statistics does; skipped songs no longer end up among your top songs
- **stats:** The listening diary keeps the last song when you close the app, counts the full time you listened, and no longer lists songs that never played
- **playback:** Tapping a track of an album that is one file with a CUE sheet plays that track, not the first one
- **playback:** A queue you sorted by hand keeps its order when you open the app again
- **playback:** After you edit a title, artist or cover, the notification, lock screen and widget show it at once, and songs you moved still play when their turn comes in the queue
- **playback:** With *Pause for notifications* on, music pauses for calls again when you started it after a queue had ended
- **alarm:** You can always stop a ringing alarm: its notification comes back when it is swiped away, and opening SonoraKMP shows *Snooze* and *Dismiss*, also without the notification permission
- **audio:** No more clicks between the songs of a gapless album when the parametric equalizer or crossfeed is on
- **audio:** Songs made louder by ReplayGain or the preamp no longer distort when the equalizer turns them down again
- **library:** The first scan of a large library no longer keeps the phone busy reloading all songs again and again: while covers, lengths and genres come in, the lists catch up every few seconds. What you change yourself still shows at once
- **library:** Closing SonoraKMP during the first scan no longer leaves songs without covers, colors, lyrics marks, exact lengths or volume data: it goes on where it stopped the next time you open the app
- **library:** Album covers come back by themselves after Android cleared the app's cache, the next time you open the app
- **playback:** Other apps on your phone can no longer put their own songs or web addresses into the player. Play, pause, seek and skip still work from everywhere
- **settings:** *Privacy and permissions* and the liner notes now say exactly what leaves your phone: notes are part of backups and Device sync, and online features send song, artist and album names once you turn them on. The camera has its own entry, and Jam explains that a host can let guests fetch missing songs
- **ui:** Turning a tablet keeps your place: scroll position, selected songs, tags you are typing and the view open in Now playing stay as they were. Opening an album or a page beside the library no longer sends the library back to the top
- **library:** Deleting a duplicate no longer loses what belonged to it: the copy you keep takes over its favorite, rating, notes, cue points, playlist places and play counts, and Undo gives them back
- **library:** Some M4A files played noise after a tag edit. SonoraKMP now recognizes them, says so and leaves them as they are
- **backup:** Songs that are missing during a restore, such as those on an SD card that is out, stay in their playlists and are back when the files are
- **backup:** Export, restore and *Reset the app* go on when you leave the screen or turn the phone, and tell you how they ended
- **stats:** Last year's *Year in review* stays complete: with *Keep history for* on *1 year* (the default), the listening diary now keeps all of last year instead of deleting it day by day
- **alarm:** The alarm page now says that after a restart the phone must be unlocked once before an alarm can ring
- **library:** Favorites, ratings, play counts, notes, cue points, playlists and the listening diary stay with their song when Android gives songs new numbers; before, two songs could end up as one. The queue stays on its songs too
- **library:** Moving many songs goes on when you turn the phone or leave the screen, and Folders shows how far it is. If Android closes the app midway, the songs already moved keep their favorites, playlists and play counts, and Folders tells you how many were moved
- **devicesync:** Receiving a single song no longer replaces a whole album that is one file with a CUE sheet
- **devicesync:** *Remove songs that aren't on the other phone* now only lists songs the other phone really doesn't have. A second copy in another format, hidden songs and songs with file names that can't be sent no longer count as missing. The other phone needs this version too; until then nothing is offered for removal
- **devicesync:** Play counts no longer grow when phones sync both ways or in a circle, or after music was moved. Counts that are already too high stay as they are
- **library:** Genres, bitrates and sample rates are filled in for every song, so *Genres & decades*, genre search, genre playlists and the low bitrate check work. SonoraKMP reads them from your files in the background, once per file; a library you already scanned gets them the next time you open the app
- **library:** The song analysis while charging really runs now: until now only *Analyse now* did anything. A large library continues run after run through the night, and very long files come last
- **library:** The album lookup no longer takes another album of the same name for yours (such as Weezer's blue album for the green one): it now compares the song titles, *Strong match* needs them to agree, and matches already waiting in *Review matches* are checked again. Missing titles, *Track 01*, other spellings and titles in another script don't count against a match
- **alarm:** The wake-up alarm can be relied on: on Android 12 and later it could fail to ring at all, on Android 17 it could ring without a sound. It now plays at your phone's alarm volume (a muted media volume no longer silences it), and the phone's own alarm sound takes over whenever the music can't be heard, also when it breaks off later. SonoraKMP needs Android's permission for exact alarms for this, which is granted without asking
- **playback:** Pressing Play on a headset or in a car no longer crashes the app when there is no last queue to go on with
- **ui:** Turning the phone no longer jumps back to the top of a list or loses what you typed, and empty screens fit on small phones held sideways
- **widget:** The widget's buttons no longer crash the app when SonoraKMP isn't running: Play picks up your last queue, and with nothing to resume the widget says so. One tap is enough after the queue ended (also for the Quick Settings tile), and narrow widgets no longer cut off *Next*
- **ui:** Now Playing has its controls again on large phones held sideways, and *Driving mode* fills the whole screen there and on tablets
- **playback:** A queue with a song that is no longer in the library no longer crashes: the song is skipped. Songs you get from the host in a Jam now really play, and show up in the queue
- **playlist:** Playlists open again when *Swipe right* is set to *Off*
- **player:** Songs without a cover no longer show their title a second time behind the controls in the full-screen player styles
- **playlist:** Playlists no longer lose songs: reordering a playlist keeps its hidden songs in place, removing one copy of a repeated song (swipe, song menu or multi-select) leaves the other copies, Undo puts songs back where they were without undoing later changes, and editing a playlist while an SD card is out no longer stops its songs from coming back
- **backup:** Backups and Device sync now include everything you create: star ratings, smart playlists, cue points, liner notes, the listening diary, lyrics timing and hidden songs were left out without a word, and so were CUE tracks in playlists and favorites; older backups still restore, older app versions can still read new ones, and nothing you already have is removed. A playlist that holds a song twice keeps both after a restore
- **library:** The tag editors no longer lose your edits when you swipe them away, tap outside, go back or press Cancel: they ask *Discard changes?* first, and still close at once when nothing changed
- **ui:** All actions for selected songs stay reachable on narrow phones and with large text: what doesn't fit moves into a ⋮ menu instead of being squeezed out (*Edit tags* was the first to go)
- **ui:** "Added to queue" and other messages of the song menu no longer vanish as soon as the menu closes, and rotating the phone keeps an open tag editor with what you typed
- **library:** Tag editing works again, also for Opus files: SonoraKMP now reads and writes Opus tags and covers itself (the tag library it used can't), and file access is built around *All files access*: the tag editors, batch editing, *Apply N selected* and *Restore originals* ask for it up front, a save that waited for it continues once it's granted, and with it nothing is asked on save; tags are written in place, so the file keeps its identity; every *can't be edited* now says why (no access, restart needed, format not supported with its name, missing file, read error with its cause, CUE track or unfinished repair); new *Settings › Library › All files access* row, an optional onboarding row and *File access diagnostics* with *Copy report*
- **library:** Album matches can be applied to songs found by the library folder scan: tags of songs outside the system media library are written directly once you allow file access, and every tag editor (single song, batch, album lookup and *Review matches*) asks for that access, then continues with the same preview, instead of saying the song can't be edited; *can't be edited* now only shows for files that are missing or unreadable, with that reason, and the preview offers *Close* with an explanation when there is nothing to write instead of a disabled *Save folder.jpg*
- **library:** *Review matches* no longer offers changes that differ only in letter case or accents (such as *Skaiwater → skaiwater*), neither in the row nor in the preview; an album with nothing left says *Already matches*, Apply is a clear filled button and only shows when there is something to write (not for a track-count mismatch without a cover), and each row shows the album's own cover next to the Cover Art Archive preview
- **lyrics:** *Fetch missing lyrics* keeps going when you leave the app, with a progress notification and Stop, and picks up where it was after an interruption; it now stays within LRCLIB's published limit (about 1 song per second instead of 10 at once), waits for Wi-Fi unless you tap *Use mobile data*, and when LRCLIB isn't available it says when it goes on and offers *Try now* instead of failing every remaining song; *Get lyrics* for a single song explains the same pause
- **player:** Switching between the player and the Lyrics, Up next or Related view no longer rebuilds the controls: the seek bar, play button, shuffle and repeat and the view switcher stay exactly where they are (no flash of 0:00, no fade), and only the content above them changes; the controls also keep your theme's accent colour in those views instead of turning black over a cover-led style

### Performance

- **theme:** Colors change smoothly with far less work: a song change with *Album art* colors redrew the whole app about 27 times, now at most 8, and pitch black or Material You no longer redraw it all the time. The app opens straight in your own colors
- **player:** Aurora, the wave of the seek bar and the equalizer bars rest while music is paused or nobody can see them
- **player:** Dragging a song in Up next is one change when you let go, and two quick drags both land where you dropped them
- **playback:** Smart shuffle works out its order two to three times faster
- **playback:** *Fade between songs* sleeps until the fade is due instead of checking ten times a second
- **library:** Large libraries open faster: albums, artists and their pages, folders and lists with many covers. Marking a favorite no longer touches every other song
- **stats:** Album pages no longer read your whole listening history, and Statistics does less while music plays
- **app:** Less work before the first screen, and Android can now prepare the app's own code ahead of time (it does so while the phone is idle, some time after an update)
- **files:** Undoing the deletion of several songs scans the library once, and the length of an MP3 is found by reading a small part of it
- **devicesync:** Device sync encrypts much faster, and looks for remembered devices only on a local network
- **jam:** A Jam host does less while music plays

## 1.31.0 - 2026-12-19

### Features

- **library:** Look up many albums at once: *Settings › Library › Look up albums online* (also in the Collector's ledger) searches MusicBrainz for albums that miss a year, a cover or an album artist (or every album), one tap to start, with live progress, Stop and a notification; it keeps going when you leave the screen, waits for Wi-Fi unless you allow mobile data, and picks up where it left off; matches wait in *Review matches*, where you apply each album through the usual preview (nothing is written before you confirm it), skip it or pick another release (opt-in, needs *Online features › Metadata lookup*)
- **library:** Pinch to zoom the Artists tab: spread or pinch to switch between the list and a 2 to 5 column artist grid (remembered per device, the list stays the default), with accessibility actions as an alternative to the gesture
- **lyrics:** Remove bad lyrics per song: a ⋮ menu in the lyrics view deletes a fetched LRCLIB copy or hides embedded and sidecar lyrics in the app (your music files are never changed), with Undo, *Show original lyrics* and *Settings › Library › Restore hidden lyrics*; lyrics that are only an instrumental note such as "纯音乐，请欣赏" or only credits are treated as no lyrics automatically, so *Get lyrics* is offered instead
- **ui:** Less cramped top bars: the Library header keeps only Favorites and a new ⋮ menu (Recently played, Genres & decades, Folders, Settings), the Now Playing bar keeps only the collapse button, active badges and one ⋮ menu (Song info, Driving mode, A-B loop, Jam); the library stats line never wraps (compact total time), and both menus are opaque rounded cards in the real app theme, also over cover-led styles
- **library:** Batch lyrics fetching from LRCLIB in *Settings › Library* (opt-in, respects the *Online features › Lyrics* gate and 1 req/s rate limit, runs in the background while navigating away, with live progress and a Stop button)
- **library:** Interactive duplicate song finder (*Settings › Library › Find duplicate songs* and Collector's ledger): multi-signal matching combining verified full-file SHA-256 fingerprinting (for byte-identical copies even if renamed or retagged) with metadata, duration and on-device loudness/tempo/energy checks; built-in A/B audio preview with scrubber, explicit copy choice, "Not a duplicate" ignore and 30-day *Recently deleted* trash
- **ui:** Greenery botanical green theme (*Settings › Appearance*)
- **home:** Floating **Shuffle all** button on Home replacing the Shuffle and Scan tiles; hides on bottom-page navigation and stays available on Home to reshuffle and play anytime
- **player:** Four more cover-led Now Playing styles: Magazine (huge headline on top, controls in a frosted panel), Spotlight (slowly drifting cover, tap for the extra controls), Split tone (the cover fades into a colour from the artwork) and Polaroid (a tilted print on a blurred cover)
- **settings:** Tapping a player style opens a full-screen preview you can swipe through, showing the song that is playing now, with a live background picker and a *Use this style* button
- **artwork:** Sharper album covers: thumbnails are rebuilt from the embedded picture (then a folder image, the system thumbnail last) at 512 px, and Now Playing, Driving mode and the album header load the original cover on demand at full screen resolution; existing thumbnails are upgraded in the background without losing the old ones meanwhile

### Fixes

- **library:** The *Has lyrics* filter matches what the lyrics view shows right after a sync: lyrics files that only say "instrumental" (纯音乐，请欣赏) or only list credits no longer count, songs with lyrics only inside the file (USLT, SYLT, Vorbis LYRICS) now count for folder-scanned songs (and for MediaStore songs from the first time their lyrics are shown), and hidden lyrics stay hidden during a rescan; the first sync after updating reads each lyrics file once, later syncs only re-read lyrics files that are new or changed. Upper-case sidecars such as `Song.LRC` are found on case-sensitive SD cards and folders too
- **library:** Folder covers named `folder`, `front`, `album` or `AlbumArt` (any letter case, jpg, png or webp) are found for every song, not only `cover.*`, also for songs already in the library after the next sync; `folder.*` still wins over `cover.*`, so your covers and a cover saved with *Save as folder.jpg* stay as they are; an album's own image always wins over the artist folder's, which now only fills albums without one (never from the library root or a folder with songs of its own), and disc or bonus subfolders (`CD2`, `Disc 2`, `Bonus`) show the album's cover; one list of cover names is shared by the scan, the full-size cover, device sync and the file actions
- **search:** Better search matching and ranking: Turkish ı, German ß, Greek final ς and letters such as Ł, ø, æ now match their plain spellings ("isik" finds IŞIK, "strasse" finds Straße), typographic apostrophes match ', Japanese パ no longer matches バ or ハ, and Indic vowel signs no longer split words; an exact title wrapped in punctuation ("Help!") and a title equal to the whole query ("Bohemian Rhapsody") rank first, songs by an artist rank alongside titles that start with the name, genre matches only whole words, two-letter terms no longer match across words ("eh" no longer finds The Hives), a four-digit term finds songs from that year, equally relevant albums and artists keep a stable order, and search history no longer keeps "Beyonce" and "Beyoncé" as two entries
- **search:** Faster search on large libraries: typing no longer stutters, because the library is prepared for search once in the background (a favourite, play count or analysis update no longer redoes it) and every keystroke only compares; the library tabs wait for a short pause while typing, like the Home search, and a song playing no longer re-runs the Songs tab search unless it is sorted by plays; the Home search no longer shows "No results" before the first results appear, Play and Shuffle always play the songs of what is in the search field, the quick filters stay on when you rotate the phone, and *Add songs* no longer shows "no songs" while the library loads
- **search:** The same search everywhere: *Add songs* to a playlist, the Jam *Add a song* sheet, the alarm song, album and playlist pickers and the Playlists tab now match like the Home search (accents, kana, punctuation and Turkish ı are ignored, every word must match, so "beyonce" finds Beyoncé, "abbey beatles" finds Abbey Road and "acdc" finds "AC/DC Hits"), rank the best matches first, and search off the main thread with a short pause while typing, so long libraries no longer stutter on every keystroke
- **artwork:** Covers of songs found by the folder scan refresh when the picture changes: the extracted cover gets a new file name per picture (`embedded_art/<id>.<hash>.jpg`) instead of being overwritten in place, so the list, Now Playing, widgets and notification show the new cover after the next scan without restarting the app; the previous file is kept for a day and then removed, and covers extracted by older versions keep working until the picture is re-read
- **player:** The Lyrics, Up next and Related views no longer drop the Now Playing style you chose in Appearance: the cover-led styles keep their own cover layer (Split tone's tone field, Polaroid's blurred cover, Magazine, Spotlight, Cinema) behind the list or lyrics under a veil that keeps body text readable in light, dark and AMOLED (portrait Gallery keeps the normal backdrop), Minimalist keeps its title and artist header, and landscape fits the safe area; switching between them now fades smoothly, without the cover jumping in size
- **theme:** The window background, splash and system-styled surfaces (bottom sheets, dialogs, the alarm screen, bar icons on sheets) now follow the Appearance setting instead of the phone's light or dark mode, so there is no bright flash at launch with Dark on a light phone (or the reverse); the splash follows from the second launch on Android 12 and later, and always on older versions; changing Appearance applies at once
- **player:** Cover-led Now Playing styles fade their text, accent and glass colours together with the rest of the theme when it changes (for example Light to Dark), instead of the new text colour showing on the old surface for a moment
- **player:** Cover-led Now Playing text now keeps 4.5:1 where it really sits: the scrims are solved from the part of the cover that is on screen after cropping (darkest and lightest colours of the header, title and control bands) and hold their strength exactly from where the title, text column or headline starts, at any screen size and font scale; Cinema and landscape Poster use the solved scrims too, the Magazine artist line and the accent are checked against the real colours under them, bar icons have one owner (the theme) and also follow the theme in the style preview, the alarm screen waits for your Appearance settings, lyrics on the cover lost a leftover dark layer, the Polaroid paper follows the theme, and switching Player, Lyrics and Up next keeps their state
- **artwork:** Follow-ups to the sharper covers: songs without embedded art no longer show another file's cover, regenerated thumbnails refresh on screen right away (new file name per version instead of an in-place rewrite), a failed thumbnail write can no longer remove a working one, songs with no art are not searched again on every Now Playing open, and the album header uses one track for both its thumbnail and full-size cover
- **ui:** The app now follows the Appearance setting everywhere: lyrics on the cover use the theme surface and text colours, Duotone backdrops follow light and dark, status and navigation bar icons match the app theme instead of the system's, the alarm screen uses your theme, and placeholder sleeves, artist initials, colour swatch ticks and the square widget cover keep readable contrast
- **player:** Cover-led Now Playing styles (Poster, Cinema, Gallery, Magazine, Spotlight, Split tone, Polaroid) follow the app theme (Light, Dark, System, AMOLED) instead of forcing a dark look: scrims, text, buttons and system bar icons use the theme colours, with text kept at 4.5:1 contrast or better
- **player:** Readable cover-led Now Playing styles in the light theme: buttons and the seek track are translucent glass over the cover, Split tone fades into its colour without a hard edge, and the status bar icons stay light over the cover
- **ui:** True-black AMOLED dark mode overrides (`surfaceVariant`, `surfaceTint`, neutral dynamic AMOLED) and a battery-saving note for OLED displays
- **release:** Sort generated changelogs newest first with commit dates

## 1.30.0 - 2026-12-08

### Features

- **update:** Rename the Nightly update channel to **Main** and publish a fresh signed `main-build` APK on every push to `main` (marked highly unstable for daily use)
- **audio:** Loudness-preserving headphone crossfeed, tail limiter, output profile deduplication and clearer EQ UI

- **playlists:** Rule-based smart playlists (artist, genre, year, rating, play count, last played, date added, format, sample rate, favorite; match all or any) that update live, and a 5-star rating in the song menu
- **playlists:** M3U export can write paths relative to the music folder (Settings › Library, on by default); import matches relative entries by folder
- **home:** Home dashboard with tiles, a continue card, recommendations, a time-of-day mix, jump back in and a favorites row; sections can be reordered and hidden
- **home:** Dust off section: favorites and songs with 5+ plays that you have not played for 90 days
- **recommend:** "Why this?" explains weekly mix picks from local data
- **library:** Exclude folders, set a minimum track length and respect `.nomedia` files (Settings › Library › Exclusions)
- **library:** Configurable artist delimiters, never-split names and optional genre splitting
- **library:** Folder browser with play, shuffle, play next and add to queue for a folder (file operations below)
- **library:** Pinch to zoom the album grid (2 to 5 columns)
- **library:** Colour crate: sort albums by cover colour and filter them with a colour chip rail
- **library:** Batch tag edit for several songs with a preview, a per-file report and optional cover embedding from a local image
- **library:** Liner notes: private notes pinned to a time in a song, shown as ticks above the seek bar (on device only, not in backups)
- **library:** Embedded chapters (ID3 `CHAP`, MP4 `chpl`) in Song info; tap to seek while the song plays
- **library:** CUE sheet tracks as virtual songs (Beta, off by default; needs a picked folder, not MediaStore mode)
- **album:** Play as record: Side A and B at the track boundary nearest half the duration, a flip card, an optional pause when the record flips and an "Albums start to finish" stat
- **player:** Now Playing: reorder or hide the action buttons, pick a flat or wavy seek bar, six backdrops, an output switcher button and a live Appearance preview
- **player:** Fade the Poster top scrim into the cover instead of a flat band
- **playback:** Remember position for long tracks (10, 20 default, 45 minutes, or never)
- **playback:** Cue points per song that clip playback, with start suggestions from skip history that you accept or dismiss
- **playback:** Experimental overlapping crossfade (off by default) that reuses the fade length
- **playback:** AIFF, AIFC (uncompressed and `sowt`) playback
- **playback:** FFmpeg decoder fallback for ALAC, AC-3, E-AC-3, DTS and TrueHD (LGPL 2.1, built in CI); APE and WavPack are not supported
- **playback:** Song info shows which decoder plays a song and where its ReplayGain value comes from
- **audio:** Gain stage with a soft-knee limiter replaces the player-volume ReplayGain, plus a ReplayGain preamp setting (-12 to +12 dB)
- **audio:** Measure EBU R128 loudness of untagged songs while charging and idle (Settings › Playback › Sound, on by default) and use it as ReplayGain fallback; nothing is written to your files
- **audio:** Parametric EQ with up to 10 filters, a response curve and AutoEQ `ParametricEQ.txt` import and export (no bundled profiles)
- **audio:** Crossfeed for headphones (low, medium, high)
- **audio:** Per-output audio profiles (EQ, crossfeed, preamp and volume cap per headphone, speaker or Bluetooth device)
- **sleep-timer:** Stop at the end of the album
- **lyrics:** Word-level highlight for enhanced LRC
- **lyrics:** Read synced lyrics embedded in MP3 files (ID3 `SYLT`, millisecond timestamps only); they rank after a sidecar `.lrc` and before the plain embedded lyrics
- **lyrics:** Long-press a synced lyric line for "Replay from here" or to share that one line as a card image (never a whole lyric; a line fetched from LRCLIB carries a "Lyrics: LRCLIB" credit)
- **playback:** Headset buttons (Settings › Playback › Interruptions › Headset buttons): remap double and triple press to next, previous, forward 30 s, back 10 s or nothing; one press stays play/pause. With both on Default nothing changes. A remapped single press waits about 350 ms to see if more presses follow
- **playback:** "Show Bluetooth details" on a Bluetooth output (Output profiles and Song info) lists the link type and the sample rates, encodings and channel counts that Android reports. Asks for the optional `BLUETOOTH_CONNECT` permission (Android 12 and newer) after an explanation, only on tap. The active codec is not shown
- **audio:** Estimate tempo (BPM) and energy for each song on the device in the same pass as the loudness scan (charging and idle only, nothing written to your files); shown in Song info, usable as BPM and Energy fields in smart playlist rules, and a "Start a similar-energy queue" action in the song menu. The loudness switch is now worded "Analyse loudness and tempo while charging and idle" (same setting, on by default). Estimates can be off by an octave or on music without a steady pulse
- **stats:** Listening diary with a year heat grid, streaks, "On this day", per-day forgetting, retention choice and CSV or JSON export
- **stats:** Collector's ledger: a read-only library health report (duplicates, split albums, track gaps, missing artwork, low bitrate, no ReplayGain, lyrics coverage)
- **jam:** Common ground (opt-in, off in every new Jam): phones that opt in compare salted hashes of title and artist over the encrypted Jam channel and show "Songs we all have" with a "Queue them all" action; no titles or artists are sent
- **jam:** Session recap (local only, optionally saved as a playlist) and pass the aux to one guest
- **connect:** Join Jam and Device sync by scanning a QR code; the camera is only used while the scanner is open
- **jam:** Smart shuffle toggle, a weekly mix with a one-tap save, and Jam over the local network for up to 8 phones; find Jams in the background (Settings › Playback › Jam, on by default)
- **alarm:** Wake-up alarm (Settings › Playback › Wake-up alarm): wake to a song, playlist, album or the system sound, with repeat days, fade-in and snooze. Needs the optional `RECEIVE_BOOT_COMPLETED` and `USE_FULL_SCREEN_INTENT` permissions; notification and full-screen access are asked with an explanation first
- **playback:** Real FFT visualizer on Now Playing (off by default, in Appearance); it analyses the audio the app already plays, so it needs no microphone permission, and it rests with audio offload or passthrough
- **device-sync:** Mixtape handoff: gift one playlist to another phone with "Send as mixtape" in the playlist menu. One way, over the same encrypted pairing as Device sync; a sleeve dialog (title, note, from) comes first, and only that playlist's song files are served (no lyrics, covers, stats or other data). The receiver sees a confirm screen with the sleeve card, song count, size and destination, and nothing is written until you tap Receive. Songs go to `Mixtapes/<playlist>/`, never overwriting a file, and one new playlist is added in the sender's order
- **library:** Folder file operations in the folder browser: rename (a `.cue` and a same-name cover go with it), move to another folder (with an "Other folder..." picker) and delete, for songs only (no folder rename, folder move or recursive delete). Delete goes to an app trash with an Undo snackbar; Settings › Library › Recently deleted restores items for 30 days, then removes them. Favorites, playlists, ratings, stats, cue points and liner notes follow the file. Multi-select in the folder browser (long-press a song) offers Rename (one song), Move and Delete. Needs "All files access" on Android 11 and newer (write access on Android 10 and older), asked only when you tap one of these actions, with an in-app explanation first; nothing changes a file unless you ask
- **device-sync:** Find Device sync senders in the background like Jams; one shared "Find nearby devices in the background" switch (Settings › Connect, on by default) covers both
- **system:** Quick settings tile for play and pause
- **settings:** Battery optimisation guidance with steps per phone maker (optional `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` permission)
- **settings:** Settings hub with Library, Playback, Connect and share, Appearance, General, Privacy and data, Updates and Info
- **online:** Opt-in online features (Settings › Online features): one global switch plus one per feature, all off by default, with a shared client that sets a user agent, rate limits per host and sends nothing while the switch is off. The update check keeps its own switch and stays on by default
- **lyrics:** Get synced lyrics from LRCLIB on tap, saved in app-private storage
- **metadata:** Look up tags and cover art on MusicBrainz and Cover Art Archive from the tag editor; nothing is written until you save
- **metadata:** Look up an album online from the album page: pick a MusicBrainz release, preview album, album artist, year and track titles (only when the tracks line up), and optionally embed the Cover Art Archive cover or save it as `folder.jpg`; nothing is written until you confirm
- **l10n:** Turkish language support, with fresh greetings in English, Japanese and Turkish; translation rules for contributors in `docs/TRANSLATING.md`

### Removed

- **scrobble:** ListenBrainz scrobbling removed; any stored token and queue are deleted on update

### Fixes

- **playback:** Hardening of the audio chain: processors skip unsupported formats instead of failing, AutoEQ profiles without a preamp line get automatic headroom, a platform decoder that fails to start falls back to the next decoder and then FFmpeg, the crossfade tail keeps its EQ and crossfeed, and relinking after a rescan no longer lets a stale row overwrite a newer one (favorites keep one row, ratings and cues keep the newer, stats are summed)
- **library:** "Local artist images" moved from Settings › Appearance to Settings › Library (same setting, nothing to reconfigure)
- **playback:** The media session, notification, widget and tile show "Unknown artist" in your language
- **library:** Show "Unknown artist" and "Unknown album" and the default user name in your language; legacy rows and new rows merge into one group
- **library:** Search ranks by relevance, covers more fields, ignores punctuation and keeps supplementary-plane letters
- **settings:** Recover from a corrupt settings file by falling back to defaults instead of crashing
- **backup:** Keep time-of-day play counts through backup and restore
- **jam:** Guests follow the host's seeks and playback speed; sleep timer and effects settings are hidden from guests
- **ui:** Reorder Home sections from a handle with TalkBack actions, locale-aware percentages and segmented button accessibility
- **ui:** Readable Scan library tile in dark mode with exact progress; debounced Home search

### Performance

- **library:** Share one songs flow between screens
- **playback:** Keep the saved queue in its own file instead of rewriting the whole settings file on every edit
- **backdrop:** Cache corner palettes in memory and on disk

### Security

- **share:** Limit the FileProvider to the share and update cache folders; shared files are copied there first

### Not yet device-tested

Everything above was verified by unit tests and CI only. Open questions include real headset multi-tap timing and what Android reports for Bluetooth outputs, a real SYLT-tagged MP3 and the lyric card's look in Japanese and Turkish, the accuracy of BPM and energy estimates and their battery cost, the album lookup flow with real MusicBrainz and Cover Art Archive answers and `folder.jpg` on an SD card, the All files access flow on different Android versions and phone makers, renaming, moving and deleting on an SD card, mixtape transfer between two phones, audible quality of the gain stage, parametric EQ, crossfeed and output profiles, cue clipping accuracy, alarm behaviour under Doze and OEM battery killers, Common ground with real phones, the visualizer timing, AIFF and FFmpeg playback on hardware, the overlapping crossfade, and the look of new screens.

### Tests

- More tests for queue persistence, the Home dashboard, Now Playing gestures, media items and a Compose smoke test (internal, no change for users)

## 1.29.0 - 2026-11-17

First regular release.

### Features

- **library:** Edit song tags (title, artist, album, album artist, genre, year, track and disc) with a safe write-back that restores the original file if anything fails
- **library:** Smart lists for recently added, never played and most played; save a smart list or the Up Next queue as a playlist
- **sleep:** Stop playback after a number of songs, with a notification for the timer
- **settings:** Skip silence, fade between songs, and a player style picker with live previews
- **lyrics:** Fall back to lyrics embedded in the file's tags; strip enhanced-LRC word stamps
- **home:** Night greeting between 22:00 and 04:59
- **device-sync:** Add device sync (Settings › Device sync): send songs, lyrics, covers, playlists, favorites, settings and listening stats from one phone to another on the same Wi-Fi with a 6-digit code. One way, encrypted, never overwrites files, and replaces another format of a song only after you confirm
- **ui:** Add gestures, optimistic controls and M3 seek bar
- **ui:** Add song sheets, playlist dialogs and playlist page
- **ui:** Add album, artist and playlist tabs and details
- **update:** Add nightly update channel
- **ui:** Add Songs tab, sync banner and plays sort
- **ui:** Add Now Playing with the Spine
- **ui:** Add home header, search and sort
- **ui:** Add onboarding, mini player, seek bar and Up Next
- Rename app to SonoraKMP
- **playback:** Add playback service and UI connection
- **playback:** Add player with fades and queue window
- **widget:** Add now playing home-screen widget
- **playback:** Add stats recorder and position ticker
- **playback:** Add equalizer, focus and headphone handling
- **playback:** Add sleep timer and session restore
- **app:** Wire repositories into DI
- **shared:** Add backup export and restore
- **shared:** Add library sync with relink by path
- **scan:** Add combined library scanner
- **shared:** Add playlist, favorites and stats repos
- **scan:** Add folder scanner and SAF sidecar index
- **app:** Add share, URL and folder helpers
- **scan:** Add MediaStore scanner and tag reader
- **scan:** Add artwork cache and seed colours
- **ui:** Switch to flat Sleeve design system
- **site:** Redesign with flat sleeve identity
- **shared:** Add backup codec and restore planner
- **shared:** Add ReplayGain, effects and sleep timer logic
- **shared:** Add library grouping, sort and search
- **shared:** Add lyrics, M3U and stats logic
- **shared:** Add update checker
- **shared:** Add queue logic
- **app:** Add DI and navigation shell
- **shared:** Add settings store and repo contracts
- **ui:** Add core components
- **shared:** Add Room database schema
- **app:** Add manifest, components and playback contract
- **ui:** Add locale-aware format helpers
- **ui:** Add Afterglow theme
- **l10n:** Add English and Japanese strings
- **shared:** Add domain models
- **site:** Add landing and download page

### Bug fixes

- **scan:** Show audio files that Android's media library does not list, even when it lists part of the same folder
- **platform:** Open a song's folder in the system Files app
- **library:** Ignore media library entries whose file no longer exists
- **search:** Match every term for albums and fold accents in playlist search
- **playback:** Fixes from the playback audit
- **ui:** Wire Up Next, fix seek bar, Opus covers and permissions
- Skip broken files and adopt quirk fixes on Android
- **shared:** Fix Flutter grouping, search and queue quirks
- **playback:** Keep custom EQ when toggling presets
- **stats:** Arm listen timer when speed is zero

### Performance

- **scan:** Return songs first, enrich in background

### Refactoring

- Drop Android Auto support

### Build

- Add markdown, licenses and test deps
- Derive versionCode from versionName
- Add MaterialKolor and reorderable
- Switch to Gradle KMP scaffold

### CI

- Prune Actions caches after CI and daily
- Run shared tests with testDebugUnitTest
- Drop version heading from nightly notes
- Release on release: commits, add nightly builds
- Bump actions to latest majors
- Deploy site to GitHub Pages
- Add tagged release workflow
- Add git-cliff release notes config
- Add build and test workflow

