# Poster player styles and style preview — design

## Intent
More variety of cover-led Now Playing looks. Poster, Cinema and Gallery (#193) feel alike: they share one composition
(cover, title at the bottom left, the same control stack) and differ mostly in how the cover is cropped. The owner wants
looks where the cover covers the whole screen, with vertical shadows behind the controls, and wants the Appearance
settings to let you try them quickly: a full-screen preview you swipe through.

## Approaches considered
- **Only cover-crop variants** (more crops, scrims and gradients on the same layout): rejected, too similar to what exists.
- **Free layout per style with shared controls** (chosen): each style owns its arrangement of title, cover and panel;
  the control stack (`Transport`, `SecondaryRow`, `ViewSwitcher`, seek bar, visualizer), the tap/swipe area
  (`CoverTapArea`) and the theming (`OnCoverTheme`) are shared.
- **A user-configurable layout builder**: rejected, far too big for the gain.

For the preview: a navigation3 route with a shared-element transition was rejected (fragile out of a lazy list); a
full-screen `Dialog` that scales out of the tapped card was chosen. Re-implementing each style as a mock was rejected:
the pages are the real layout.

## The four styles (storage names appended to `NowPlayingStyle`, nothing renamed or reordered)
1. **Magazine** (`magazine`): full-bleed cover, strong top scrim. A very large bold headline (displayMedium, up to three
   lines, shrinking in 10% steps to 55%) with the artist sits at the top under the header. The controls are in a dark
   translucent rounded panel (theme surface darkened, about 62% alpha, 32 dp corners, shadow) at the bottom over a soft
   bottom gradient. No title near the controls.
2. **Spotlight** (`spotlight`): full-bleed cover with a Ken Burns drift (scale 1.08 to 1.15, small translation, about 26 s
   loop) that advances only while playing and freezes when paused; still under reduce motion. Radial vignette plus a
   bottom gradient. Seek bar and transport are always shown; the secondary row and view switcher appear on a tap on the
   cover and hide after 4 s without touch (not with touch exploration on, not with lyrics on the cover). Immersive is a
   long press on the cover.
3. **Split tone** (`split_tone`): full-bleed cover whose lower part fades into a solid colour taken from the artwork
   (average of the bottom corners of the existing `CornerPalette`, darkened, or kept light for a light cover). Text and
   icons are white or near-black by WCAG contrast (at least 4.5:1). Top scrim as Poster.
4. **Polaroid** (`polaroid`): the cover blurred (RenderEffect on API 31+, small decode scaled up below) and darkened; a
   sharp square print with an off-white border, thicker at the bottom, rotated -3.5 degrees with a strong shadow in the
   upper area; title and artist under it in the system cursive face; controls over a bottom gradient. The print keeps the
   artwork behaviour (tap = immersive, swipe = skip, lyrics on art).

## Rules for all styles
- Every control stays reachable (Spotlight's extras are one tap away); swipe-to-skip and tap-immersive work as in Poster
  (shared `CoverTapArea`); Jam restrictions via `LocalJamPlayerUi` are unchanged.
- Landscape falls back to the Poster layout through `coverMode()`.
- Lyrics on the cover and the visualizer work; TalkBack labels; 48 dp touch targets.
- `isCoverLed` includes the new styles; each has a miniature of the real composition in the style picker; strings in
  en, ja and tr.

## Full-screen style preview (Settings › Appearance)
- Tapping a style card opens a full-screen `Dialog` that grows out of the card (spring scale plus fade, reversed on
  close; plain fades under reduce motion).
- A pager with one page per style, starting on the tapped style. Each page is the real `PlayerView` with the real
  backdrop and cover layer at full-screen size, scaled into a card. It shows the song playing now (cover, title, moving
  position, play state, visualizer if enabled, lyrics on the cover) and follows track changes; a sample song only when
  nothing is loaded. Controls do not act: an absorbing layer lets only the pager's swipe through.
- Depth effect from the pager offset: neighbours scale to 0.88, fade to 0.6 alpha and get rounded corners; the cover layer
  lags the controls; spring settle. Reduce motion: no scale or parallax, the pages crossfade.
- Chrome: close button and page dots on top; a bar at the bottom with the animated style name and description, a row of
  background chips (disabled with a hint for styles whose cover fills the screen), a *Lyrics on the cover* chip and a
  *Use this style* button (expressive shape morph). The saved style's page carries a check badge.
- *Use this style* saves the style (and the previewed background unless the style hides it), gives a haptic confirm and
  closes. Back or close saves nothing.
- TalkBack: each page reads "Style N of M, name" (with "Current style" on the saved one) and has previous and next
  actions.

## Testing
Pure logic is unit-tested: storage round trip and order of `NowPlayingStyle`, `coverMode`/`isCoverLed`/`ignoresBackdrop`,
the Split tone contrast maths, page-to-style mapping, saved marker, what "Use this style" saves and the depth maths.
Visual behaviour is not verified on a device (see D-110, D-111 in `docs/SPEC.md`).
