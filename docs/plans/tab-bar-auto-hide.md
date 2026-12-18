# The navigation bar hides itself, and is not in Settings

Status: built and pushed. The rule was changed at the user's request after the first build (see Behaviour). GitHub Actions passed on e8b774e6 (Shift Check, Shift Preview APK). Not seen on a screen (see Open).
Gap Audit: passed (5/5 checks).

"Navigation bar" is the floating pill of tabs (`NavigationPill`, `ui/expressive/ExpressiveBars.kt`). The mini player above it is not part of this and never hides.

## Behaviour

Second rule, asked for after the first build: the bar goes at the top of a page too.

- The bar goes 3 seconds after it came up or the page last moved, wherever the page stands, the top included.
- It is back on a scroll toward the top, and on a pull down at the top of a page or on a page with nothing to scroll. It then goes again after 3 seconds.
- Every page and tab arrives with it up, and it is up again when a page is uncovered (the player or a page over it closing, the app coming back) and when the active tab is tapped.
- With TalkBack's touch exploration on, it does not go.
- On Settings and every page opened from it (`AppRoute.Settings in navigator`) it is not drawn. Those pages are left by going back.
- Gone, the bar folds away and fades, and the mini player takes its room. "Reduce animation" makes it a cut.

## Code

- `ui/components/FloatingBarAutoHide.kt`:
  - `BarAutoHide` holds `visible`, `pending` (a hide is owed) and `lastMovedAt`, and a `NestedScrollConnection` that watches a page's scrolling and takes none of it. `FloatingBarAutoHide` is the one instance the pages and the bars share, so `ShiftApp` holds nothing for it.
  - `show()`: up, and a hide is owed. Scroll down: the wait starts again. Scroll up, or a scroll or fling up with nowhere to go: `show()`. `keep()`: nothing owed until the page moves (TalkBack).
  - `Modifier.drivesFloatingBar()`: the nested-scroll connection, plus a watch on the page's own touches (initial pass, nothing consumed) that calls `show()` when a finger is drawn down by two touch slops. That is what reaches a page with nothing to scroll, so the bar is never out of reach.
- `ui/expressive/ExpressiveBars.kt`:
  - `ExpressiveBars(showTabs)`.
  - `tabsShown(allowed)` counts out the wait in a `LaunchedEffect(pending)`, re-reading `lastMovedAt` after each sleep. Only `visible` and `pending` are read in composition, and they change when the bar comes or goes, not per scroll frame.
  - The pill is in `AnimatedVisibility` in both the stacked and the side-by-side layouts (expand / shrink unclipped, with a fade). `BARS_GAP` is padding on the pill, so no gap stays behind.
- `MainActivity.kt`:
  - `PageDestinationSlot`: `drivesFloatingBar()` on each page box, and `LaunchedEffect(key, barsMotion) { if (barsMotion) FloatingBarAutoHide.show() }`.
  - `ExpressiveBars(showTabs = !(route != null && AppRoute.Settings in navigator))`.
  - `onActiveTabTap`: `FloatingBarAutoHide.show()`.
- The player, sheets and dialogs are outside the page slot: their scrolling does not move the bar.

Unchanged: the room a list leaves for the bars, `FloatingBarsTapGuard` (it reads the bars' measured height), `BottomFadeScrim`.

## Tests

`BarAutoHideTest`: up until a page has it; a page has it up to go after the wait, scrolled or not; scrolling down restarts the wait and does not bring it back; scrolling up brings it back to go again; it goes at the top and a pull there brings it back; kept, it stays; sideways and resting fingers change nothing.

## Open

- Not compiled or run locally, at the user's standing request: GitHub Actions compiles, tests and builds the preview.
- Not seen on a screen: the feel of the 3 seconds and of the fold needs a look in the preview.

## Review

- Layout review (read-only) of the first rule: no must-fix. Kept from it: the bar is up again whenever a page becomes the visible one. The second rule was not reviewed by it: the user asked for it to be changed and pushed at once.
- Gemini Neon did not review: the `agy` CLI is not installed on this machine.

## Known limits

- The bottom fade keeps its height while the bar is gone.
- There is no setting to switch this off.
- A scroll the app makes itself is not counted as scrolling.
