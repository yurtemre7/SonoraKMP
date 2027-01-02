# Audio roadmap design memo

Advisor memo (Opus) for ROADMAP ranks 33, 40, 42, 45-48, 53. Order of work: PR0 -> 4a-4e -> 3a-3e -> 1a-1c -> 5a-5e -> 2a-2b.
Every PR must pass `testDebugUnitTest lintDebug assembleDebug` in CI and list its "Not verified on a device" items
in the PR description and CHANGELOG ("needs device check"). Never claim on-device behaviour.

## Today
- `PlayerFactory.create` builds a plain `ExoPlayer.Builder` (no RenderersFactory/AudioSink customisation, no ABI filters).
- ReplayGain is applied as player volume in `VolumeComposer` (user x fade x transition x RG): the R-01 boundary lag.
- "Fade between songs" (`TransitionFader` + `TransitionFade`) is fade-out then fade-in on one player, 100 ms tick.
- EQ is `audiofx.Equalizer` on the session id (`AudioEffects`). Room is v6. App licence MIT.
- `.cue` files are only reachable via SAF trees from `FolderPicker` (only `READ_MEDIA_AUDIO` held).

## PR 0: shared audio foundation (before items 1-4)
- `playback/SonoraRenderersFactory : DefaultRenderersFactory`, `EXTENSION_RENDERER_MODE_ON` (extension = fallback, platform
  decoders win for battery). `buildAudioSink` returns `DefaultAudioSink.Builder(ctx).setAudioProcessorChain(
  DefaultAudioProcessorChain(gain, peq, crossfeed))` (Sonic stays at the tail). `buildAudioRenderers` builds a
  `SonoraAudioRenderer : MediaCodecAudioRenderer`. Wire with `.setRenderersFactory(...)` in `PlayerFactory`.
- Every processor supports PCM_16BIT and PCM_FLOAT, outputs the encoding it receives, `isActive=false` when neutral
  (a neutral processor is skipped entirely). JVM tests per processor with ByteBuffers.
- 24-bit songs: `HiResAudioSink` behind the *Hi-res output* setting (D-152).
- Unverified: gapless album playback unchanged with a custom chain; 24-bit FLAC float path on real decoders.

## 1) FFmpeg decoder extension (rank 47)
- Prebuilt `org.jellyfin.media3:media3-ffmpeg-decoder`, version must match Media3 minor exactly (`1.11.x+N`). If no 1.11 build
  exists, build natives in a CI workflow (`ffmpeg-natives.yml`, NDK + Media3 `build_ffmpeg.sh`, LGPL config, never
  `--enable-gpl`/`--enable-nonfree`) and publish an AAR release asset.
- Plays: ALAC in .m4a, AC-3/E-AC-3/DTS/TrueHD in MKV/MP4/TS; MP3/AAC/FLAC/Vorbis/Opus as fallbacks only.
  APE and WavPack do NOT play (no extractor; weeks of work): document as not supported. AIFF: write `AiffExtractor` (Kotlin;
  COMM/SSND, big-endian PCM, 80-bit float rate) registered through a custom `ExtractorsFactory`.
- LGPL with an MIT app: dynamic `.so` is fine. Add `docs/licenses/LGPL-2.1.txt`, an FFmpeg entry on the Licenses screen with
  version + configure flags, link the exact source/build script in release notes. Note patent-encumbered codec grey area in README.
- APK size: `ndk { abiFilters += listOf("arm64-v8a","armeabi-v7a") }` (x86_64 for debug only).
- PRs: 1a AiffExtractor + registration (+ fixture test); 1b FFmpeg dependency + abiFilters + licence entry + CI step
  asserting `lib/*/libffmpegJNI.so` for 2 ABIs and recording APK size delta; 1c codec info row "decoder: platform/ffmpeg"
  via `AnalyticsListener.onAudioDecoderInitialized`.
- Unverified: `FfmpegLibrary.isAvailable()` loading; ALAC on API 24-27; AC-3 passthrough vs decode; software seek accuracy; battery.

## 2) True overlapping crossfade (rank 45) - riskiest, ship as experimental, off by default
- A second short-lived ExoPlayer plays the outgoing tail; the primary stays the session player. At T-(fade+5 s) build the tail
  player (same factory, `handleAudioFocus=false`, same audio session id), clip to the last fade+5 s, prepare paused. At T-fade:
  `tail.seekTo(primary.currentPosition); tail.play(); primary.seekToNextMediaItem()`, equal-power ramps (sin/cos), then release tail.
- Session/notification/stats see an ordinary early transition (`ListenStatsRecorder` needs an end-reason flag so it counts as completed).
- Skip crossfade: consecutive tracks of one album (gapless stays), repeat-one, Jam guest, manual skip (keep fade-in), track < 3x fade,
  sleep timer ending inside the fade. Pause pauses both; seek/skip aborts the fade. Tail keeps the outgoing item's RG.
- Battery: two decoders only for fade+5 s; schedule with `player.createMessage` instead of polling.
- PRs: 2a `shared/audio/CrossfadePolicy.kt` + JVM tests; 2b `CrossfadeController` behind "Overlap (experimental)" toggle.
- Unverified: hand-off glitch size; shared session id with two AudioTracks on OEM ROMs; Bluetooth latency; Doze behaviour.

## 3) Parametric EQ + crossfeed + per-output profiles (ranks 53, 33, 48)
- `ParametricEqProcessor : BaseAudioProcessor`, RBJ biquads (peaking, low/high shelf), TDF-II float state, up to 10 filters, coefficients
  recomputed in `onConfigure` and on change via volatile snapshot. Preamp default = -max(positive peak of summed response, 0).
- Pure math in commonMain: `shared/audio/eq/Biquad.kt`, `EqResponse.kt`, `AutoEqParser.kt` (`Preamp: -6.2 dB`,
  `Filter N: ON PK|LSC|HSC|LS|HS Fc <Hz> Hz Gain <dB> dB Q <q>`; ignore OFF/unknown; export as inverse).
- audiofx coexists one release: `EqMode.Parametric` on top; when active `AudioEffects` sets `eq.enabled=false`. Later port presets to
  biquads and delete audiofx (removes R-03).
- Crossfeed: Bauer-style `CrossfeedProcessor` (3 strengths), stereo only, headphones only.
- Per-output profiles: `AudioDeviceCallback` (API 23+), key `type + productName` (no permission), stored in DataStore/Room, applied by
  `playback/OutputProfileController.kt` (EQ id, crossfeed, RG preamp, volume cap).
- AutoEQ: bundle nothing until licence verified; import a user-picked `ParametricEQ.txt` via SAF first.
- PRs: 3a Biquad + response + AutoEqParser (JVM tests vs RBJ values and round trip); 3b processor in chain (1 kHz sine PK +6 dB => +6 dB +-0.1;
  flat => inactive); 3c settings model + editor UI + import/export; 3d crossfeed; 3e output profiles.
- Unverified: CPU/battery at 192 kHz float; clicks on live edits; OEM `productName` values.

## 4) EBU R128 scan feeding ReplayGain (rank 40)
- Own implementation in commonMain `shared/audio/loudness/R128Meter.kt` (~200 lines): K-weighting per BS.1770 (pre-filter + RLB biquads
  per sample rate), 400 ms blocks 75% overlap, absolute gate -70 LUFS, relative gate -10 LU, sample peak. Test against EBU tech 3341
  signals generated in the test (1 kHz at -23 dBFS => -23.0 +-0.1 LUFS).
- `androidMain` `PcmDecoder` (MediaExtractor + MediaCodec, platform decoders only). `R128ScanWorker : CoroutineWorker`, unique work KEEP,
  constraints charging + device idle + battery not low + storage not low; batches, checkpoint each result, check `isStopped`. "Analyse now"
  never measures loudness (D-175): that is left to the idle job, which decodes a song once for the analysis and the loudness.
- Room v7: `songs` columns `r128_track_lufs`, `r128_peak`, `r128_blocks`, `r128_state` (0 never,1 done,2 failed), `r128_file_sig` (size+mtime).
  Album loudness = energy mean weighted by blocks. `ReplayGainMath`: tag first, else computed (`gain = -18 - LUFS`); source enum for display.
  Never write tags to files.
- `GainProcessor` applies RG + user preamp with soft-knee peak limiter above 0 dB, replacing the RG factor in `VolumeComposer`
  (fixes R-01). Sample-accurate switching: `SonoraAudioRenderer.onStreamChanged` arms the next gain by `mediaPeriodId.periodUid`,
  `onProcessedStreamChange` applies it on the playback thread; `QueueController` keeps `ConcurrentHashMap<periodUid, Gain>` rebuilt at
  `onTimelineChanged`. The FFmpeg `DecoderAudioRenderer` needs the same hook.
- PRs: 4a R128Meter + reference tests; 4b Room v7 columns + migration test + DAO; 4c PcmDecoder + worker + scheduling (fake decoder test);
  4d RG source merge + ledger/SongInfo display; 4e GainProcessor + limiter + preamp.
- Unverified: worker cadence under charging+idle on OEM ROMs; MediaCodec PCM for 24-bit/high rate; gapless-boundary gain timing.

## 5) Cue points + CUE sheets (ranks 42, 46)
- Playback: `ClippingConfiguration` in `QueueController.toMediaItem` from nullable `Song.clipStartMs/clipEndMs`; positions/stats
  become clip-relative automatically. Ignore cue points in Jam (host sends unclipped).
- Cue points: `song_cues` table (song_id, start_ms, end_ms?, source user|suggested). Suggestion rule from `play_events`: >= 3 skips within
  +-2 s of the same offset, only when the skip is in the first 20% of the song.
- CUE sheets: `shared/library/cue/CueParser.kt` (FILE, TRACK nn AUDIO, TITLE, PERFORMER, INDEX 01 mm:ss:ff at 75 fps, REM GENRE/DATE/REPLAYGAIN_*);
  UTF-8 +- BOM, fallback Shift-JIS then windows-1252 by validity heuristic; track i ends at i+1 INDEX 01. Discovery limited to SAF trees picked
  with `FolderPicker`. `cue_tracks` table; virtual songs replace the parent with a "show as single file" toggle; virtual ids in their own
  (negative) id space. Chapters (MP4/ID3 CHAP) reuse `cue_tracks` with source=chapter (separate PR).
- Built in 5d (see SPEC D-87): CUE track transitions are NOT sample-gapless; every virtual track is a separate clipped item.
- PRs: 5a CueParser + encoding + tests; 5b clip fields + `song_cues` (user-set only) + SongInfo UI; 5c skip suggestions; 5d `cue_tracks` + SAF
  discovery + library integration; 5e CHAP.
- Unverified: virtual-track transitions are NOT sample-gapless (each clipped item re-seeks); measure before claiming gapless for CUE
  albums. Fallback: play the whole file as one item and present virtual metadata from the position.

## Global
The Media3 minor version is pinned by the FFmpeg artifact; a Media3 bump needs a matching Jellyfin release or CI-built natives.
