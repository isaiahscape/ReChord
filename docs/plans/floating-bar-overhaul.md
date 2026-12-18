# The floating bars, redrawn

Status: built and pushed. GitHub Actions passed on 138c6d3d (Shift Check, Shift Preview APK). Not seen on a screen (see Open).
Source: a picture from the user of the bars as they should look. Built from it without a plan round, at the user's request.

## What changed

`ui/expressive/ExpressiveBars.kt`

- Mini player (`ExpressiveMiniPlayer`): a row of two pieces.
  - The card: cover, title and artist, and the progress wave beside them on the same line (it was under them). `MiniProgress` takes a modifier, is 16dp tall and has a 24dp wavelength.
  - The play button: outside the card, a slab as tall as it (`MINI_PLAY`, 66dp), in `play` / `onPlay`, with the bars' shadow. Round at rest, 20dp corners while playing, squarer under a finger.
  - The Next button is gone from the card, as in the picture. A swipe along the card still skips (`miniPlayerGestures`), and the card is still what the player grows out of (`playerDockBar`).
- Tabs (`NavigationPill`):
  - The selected tab's pill is the bar's strongest colour, `play`, with its glyph and name in `onPlay` (it was `barPill` with `content`).
  - A tab that stands out (`BottomTab.standsOut`, set for Search in `MainActivity.buildBottomTabs`) rests on a disc in `barPill`, a closed tab wide. It fades out by how near the travelling pill is, so the two are never both there.
- `sharedUi/.../icons/ShiftIcons.kt`, `TabSearch`: the same glyph at a heavier weight (ring 54 units for 36, handle to match).

`ui/components/FloatingBottomBar.kt`: `BottomTab(standsOut = false)`.

Unchanged: the bars' height and the room lists leave for them, the side-by-side layout on wide short windows (the mini player there is the same two pieces), the colours themselves (`CoverColors`).

## Open

- Not compiled or run locally, at the user's standing request: GitHub Actions compiles, tests and builds the preview.
- Not seen on a screen and not reviewed. The proportions were read off the picture: the wave's share of the card, the disc's size and tint, the play button's corners.
- On a 320dp-wide screen the title has little room beside the wave.

## Known limits

- No Next button on the mini player: skipping is a swipe, or the player itself.
