# The now-playing bar and its queue

Status: built, pushed for CI. Not seen on a screen (see Open).
Source: two pictures from the user: the bar close up, and the queue risen from it over Library. Built from them without a plan round, at the user's request.

## The bar

`ui/expressive/ExpressiveBars.kt`

- The card (`ExpressiveMiniPlayer`): cover, title and artist, then its own buttons (`MiniActions`): shuffle, repeat, heart, queue.
  - Each is a 34dp square in `pill`; lit in `play` with an `onPlay` glyph while what it stands for is on. Repeat shows the one-song glyph in that mode. The queue's is lit while the queue is up.
  - `miniActionCount(inner)` says how many fit: four where the card's inside is 282dp (a 411dp phone), three at 264dp, two at 231dp (360dp), one at least. They go in the order shuffle, repeat, heart, so the queue is always there and the song's name keeps 56dp.
  - The heart is still for a song that cannot be liked (not a file on this device), as in the player.
  - The progress wave is gone from the card.
- The play button (`PlayButton`): a disc as tall as the card, with how far into the song it is drawn as a ring just inside its edge. Read in drawing, so the clock redraws the ring alone.
- Colours: the mini player takes the cover's deep set in either theme (`rememberCoverColors(song, deep = true)`), as in the pictures, where the page is light and the bar is the cover's dark colour. The tabs keep the theme's.
- `MiniPlayerControls` carries `shuffle`, `repeatMode`, `liked`, `onToggleLike`, `onToggleShuffle`, `onCycleRepeat`, filled in `MainActivity` from what the player is already given.

## The queue

`ui/expressive/MiniQueueSheet.kt`

- `MiniQueue.open`: one holder, set by the card's queue button, read by the bars and the sheet.
- `MiniQueueSheet` is called in `MainActivity` after the page and its fades and before the bars, so the mini player stays on top at its foot. The page dims behind it. A tap there, the cross, Back, or the queue button again closes it; so does the player opening, or the song ending with nothing after it.
- The panel is 60% of the window's height, in the cover's deep `bar` colour, or a plain dark one where the bar's colours are the light theme's own (no cover, or Match album art off): its type is white.
- It lists what is playing, then what comes after it: cover, title, artist, length, and a handle.
  - A tap plays that row (`MediaController.jumpInQueue`).
  - A row is carried by its handle; the rows it passes step aside. Put down, it is shown in its new place at once and the player is told (`moveMediaItem`). If the player has not come round to the same order within 1.5 s, its own is shown again.
  - Rows are a fixed 64dp, which is what a drag is counted in.
- While it is up the tabs are away (`tabsUp` in `ExpressiveBars`).
- Motion is the theme's: the panel slides on `defaultSpatialSpec`, the page dims on `defaultEffectsSpec`, the rows step aside on `fastSpatialSpec`. "Reduce animation" makes each a cut.

This is the user's replacement for the look of the queue inside the player, which is not changed here.

## Shared

- `playback/PlayerConnection.kt`, `MediaController.jumpInQueue(index, queue, scope)`: the jump the player's queue made inline in `MainActivity`, now the one both call.

## Tests

- `MiniActionCountTest`: four, three, two and one button by the card's width.

## Open

- Not compiled or run locally, at the user's standing request: GitHub Actions compiles, tests and builds the preview.
- Not seen on a screen. The proportions were read off the pictures.
- The queue here has no swipe to remove, no long-press menu, no "added by you" and "from the album" sections, and does not scroll by itself while a row is carried past its edge. The player's own queue has all four.

## Known limits

- On a 360dp phone the card shows the heart and the queue; shuffle and repeat are in the player.
- The queue's heading says how many songs are still to come, not how many the queue holds.
