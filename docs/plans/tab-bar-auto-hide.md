# The navigation bar hides itself, and is not in Settings

Status: built and pushed. GitHub Actions passed on 978e202f (Shift Check, Shift Preview APK). Not seen on a screen (see Open).
Gap Audit: passed (5/5 checks).

"Navigation bar" is the floating pill of tabs (`NavigationPill`, `ui/expressive/ExpressiveBars.kt`). The mini player above it is not part of this and never hides.

## Behaviour

- The bar goes 3 seconds after the last scroll, once a page has been scrolled down.
- It is back on a scroll toward the top, and stays at the top of a page.
- Every page and tab arrives with it up, and it is up again when a page is uncovered (the player or a page over it closing, the app coming back). Tapping the active tab (which goes to the top) keeps it up.
- A page that does not scroll, or has not been scrolled, keeps it: there would be no gesture to bring it back.
- With TalkBack's touch exploration on, it does not go.
- On Settings and every page opened from it (`AppRoute.Settings in navigator`) it is not drawn. Those pages are left by going back.
- Gone, the bar folds away and fades, and the mini player takes its room. "Reduce animation" makes it a cut.

## Code

- `ui/components/FloatingBarAutoHide.kt`: `BarAutoHide` holds `visible`, `pending` (a hide is owed) and `lastScrollAt`, and a `NestedScrollConnection` that watches a page's scrolling and takes none of it. `FloatingBarAutoHide` is the one instance the pages and the bars share, so `ShiftApp` holds nothing for it.
  - Consumed scroll down: a hide is owed. Consumed scroll up: shown, and a hide is owed. Scroll or fling up with nowhere to go (the top): shown, nothing owed.
  - `depth` adds up what the page has been scrolled since it arrived or was last at its top; scrolled back to nothing counts as the top, for a list that lands on it exactly.
- `ui/expressive/ExpressiveBars.kt`:
  - `ExpressiveBars(showTabs)`.
  - `tabsShown(allowed)` counts out the wait in a `LaunchedEffect(pending)`, re-reading `lastScrollAt` after each sleep. Only `visible` and `pending` are read in composition, and they change when the bar comes or goes, not per scroll frame.
  - The pill is in `AnimatedVisibility` in both the stacked and the side-by-side layouts (expand / shrink unclipped, with a fade). `BARS_GAP` is padding on the pill, so no gap stays behind.
- `MainActivity.kt`:
  - `PageDestinationSlot`: `nestedScroll(FloatingBarAutoHide.connection)` on each page box, and `LaunchedEffect(key, barsMotion) { if (barsMotion) FloatingBarAutoHide.show() }`.
  - `ExpressiveBars(showTabs = !(route != null && AppRoute.Settings in navigator))`.
  - `onActiveTabTap`: `FloatingBarAutoHide.show()`.
- The player, sheets and dialogs are outside the page slot: their scrolling does not move the bar.

Unchanged: the room a list leaves for the bars, `FloatingBarsTapGuard` (it reads the bars' measured height), `BottomFadeScrim`.

## Tests

`BarAutoHideTest`: up until scrolled; down owes a hide; up brings it back to go again; the top keeps it; a pull at the top brings it back; a new page clears what is owed; sideways and resting fingers change nothing; each scroll restarts the wait.

## Open

- Not compiled or run locally, at the user's standing request: GitHub Actions compiles, tests and builds the preview.
- Not seen on a screen: the feel of the 3 seconds and of the fold needs a look in the preview.

## Review

- Layout review (read-only): no must-fix. Fixed from it: a list landing exactly on its top no longer loses the bar (`depth`), and the bar is up again whenever a page becomes the visible one.
- Gemini Neon did not review: the `agy` CLI is not installed on this machine.

## Known limits

- A page that arrives part way down its list counts as at its top until it is scrolled down: the bar stays rather than going.
- The bottom fade keeps its height while the bar is gone.
- There is no setting to switch this off.
- A scroll the app makes itself is not counted as scrolling.
