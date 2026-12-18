# Menu cards, profile sheet and expandable Audio output

Reference: three screen recordings (Downloads\Nectarlink\screen-20261218-0826*/0827*/0849*). No Sign Out row: Shift has no account. Status: **approved, coded; verification in progress** (see Progress at the end). Effort: planning Medium (done), coding **Medium–High** (shared sheet gesture + in-card container transform).

## Motion spec (copied from the recordings, frame-sampled at 5–10 fps)

| Moment | Motion | Our spec |
|---|---|---|
| Sheet opens (profile) | slides up from bottom to ~half height, scrim fades in | `ModalBottomSheet` partial anchor, M3 default spring; scrim 0.5 |
| Sheet drag/scroll up | follows finger, settles at full height | nested-scroll → sheet expand (stock M3 behaviour) |
| Menu → Credits-style page | rows fade out (~90 ms), card height springs to new content, new page fades in (~220 ms, 90 ms delay); short morphing spinner if data loads | `AnimatedContent(fadeIn(tween(220, 90)) togetherWith fadeOut(tween(90)), SizeTransform { _, _ -> MenuMotion.defaultSpatialSpec() })` |
| Page ← back | same, reversed | same spec, `targetState` back to `Rows` |
| Page ✕ | whole card slides down + fades | existing `ExpressiveMenuPopover` close (`progress → 0`) |
| Menu → Add to Playlist | a second card grows out of the tapped row and spreads up over the menu; menu dims behind it; spinner, then list fades in | container transform: animate a `Rect` from the row's bounds to the page's bounds with `MenuMotion.defaultSpatialSpec()`; rows behind `alpha → 0.35`; corners 16 dp → panel corner |
| Add to Playlist ← back | card shrinks back into its row, menu un-dims | same, reversed |

| Profile → Settings / Listening history / Replay | the sheet grows up to the top of the screen and its rows fade into the page (container transform, ~350 ms); History shows the spinner while loading | sheet surface `Rect` springs from its own bounds to full window, sheet content `alpha → 0` (90 ms), page content fades in (220 ms, 90 ms delay); then the route is pushed with no extra page transition |
| Page ← back (from those) | page shrinks back down into the sheet, sheet rows fade back | reverse, only when the page was opened from the sheet (flag on the route push) |
| Profile → About Shift | same sheet, rows swap to the About page with ← header; sheet height springs | the in-card `AnimatedContent` spec |
| Profile → What's new | a second sheet slides up from the bottom over the profile sheet, which dims; drag to full | stacked `ModalBottomSheet`, partial → full, profile sheet stays under it |
| Updater row tap | label becomes "Checking for updates…" with a shimmer sweep across the row, then settles | `infiniteTransition` linear gradient sweep while `status == Checking` |

`reduceAnimation` / system animators off (`rememberMenuStill()`): every one of these becomes a 120 ms fade, no size or position motion.

Spinner: `androidx.compose.material3.LoadingIndicator` (material3 1.5.0, `@OptIn(ExperimentalMaterial3ExpressiveApi::class)`), shown only if loading lasts > 150 ms so fast local loads don't flash it. Verify the symbol compiles first; fallback `CircularProgressIndicator`.

## 1. Profile sheet (replaces the Settings gear)

New file `app/src/main/java/app/shift/player/ui/screens/ProfileSheet.kt` (Expressive theme, solid — no glass outside Now Playing).

- Container: material3 `ModalBottomSheet` with `rememberModalBottomSheetState(skipPartiallyExpanded = false)`, drag handle, content in `Column(Modifier.verticalScroll(...))` so scrolling up expands it to full height (stock nested-scroll). Insets per ui-compose rule 20/24 (horizontal `navigationBars ∪ displayCutout`, bottom-only inside).
- Header: round avatar (the profile photo, else the name's initial on a tinted circle) + name + ✎. Name = `ListenTogether.nickname()` (the name Replay already uses, MainActivity.kt:719).
- **Edit profile page** (✎ or tapping the avatar; same in-card `AnimatedContent` spec): ← "Edit profile" header, large avatar (96 dp) with a small camera badge, rows **Choose photo** / **Remove photo** (only when one is set), name field, **Save** button. Save calls `ListenTogether.setNickname()`.
- **Profile photo** (new):
  - Picker: Android Photo Picker, `rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia())` with `ImageOnly` — no storage permission, works API 21+ via the backported picker.
  - New `data/ProfilePhoto.kt` (object, IO on `Dispatchers.IO`): reads the picked `content://` URI, decodes bounded (`inSampleSize` to ≤ 1024 px, then centre-crop to a 512×512 square, EXIF rotation applied), writes `filesDir/profile/photo.jpg` (JPEG 90) via a temp file + atomic rename so a failed write never leaves a broken photo. Exposes `photo: StateFlow<File?>` plus a `version` counter so the image cache refreshes after a change; `remove()` deletes the file. Any failure → keeps the old photo and shows the existing error toast style; never crashes.
  - Shown with Coil (`model = file`, `memoryCacheKey = "profile-photo-$version"`, size 192 px) in the top-bar button, the sheet header and the edit page.
  - Backup: the photo is added to the existing app backup as a small file entry next to `AppSettings.exportPrefs()` only if that backup already carries files; otherwise it is a known limit (name and photo stay on the device). Checked during coding and reported.
  - `ShiftApplication.trimUiCaches()`: nothing to add (Coil's cache already trimmed there).
  - Tests: `ProfilePhotoTest` (Robolectric or pure JVM on the crop/scale maths) — square crop of portrait/landscape inputs, oversize input bounded, corrupt input leaves the old file.
- Grouped rows (`SettingsGroup`/`SettingsRow` look, joined cards with `CardGap`):
  1. Settings → `navigator.push(AppRoute.Settings)`
  2. Listening history → `navigator.push(AppRoute.History); viewModel.loadHistory()`
  3. Replay → `replayLandingPage = ReplayStoryPage.INTRO; navigator.push(AppRoute.Replay)`
  4. About Shift → page inside the sheet (third recording): ← "About Shift" header; centred app icon (launcher foreground), "Shift" + flavour chip ("Dev" on the dev build, nothing on prod), "Version X · build N" line. Collapsible group **Updates**: the updater row + a "What's new" row. Collapsible group **Links**: GitHub, Licence, Credits — each with an open-outside icon, links from `ProjectLinks`; Credits → `AppRoute.SettingsSection(SettingsCategory.CREDITS)` (with the grow-into-page motion). Footer: the GPL-3.0 line from `SettingsColophon`.
  5. What's new → a **second sheet stacked over the profile sheet** (third recording): "✦ What's new" label, headline, "Shift vX · date", summary paragraph, a card of feature rows (round icon well + bold title + description + small "Where to find it" line), then **Earlier updates** chips (last 6 releases) that switch the content in place, and a full-width **Got it** button that closes only this sheet.
     - Data: GitHub release list `ProjectLinks.RELEASES_API` (new constant next to `LATEST_RELEASE_API`, `?per_page=6`). Body parsed by a new pure `ReleaseNotesParser` in `:shared` (data) that reads our release-notes format (`# Shift vX` → version, first paragraph → summary, `## What's New` bullets `- **Title.** text` + `*Where to find it:* …` → feature rows, `## Improvements & Fixes` → plain list under "Also in this update"). Unparseable body → falls back to the richtext markdown render already used in `UpdateAvailableDialog.kt:188-193`. Headline = the release's `name` if it differs from the tag, else the summary's first sentence.
     - Spinner while loading; offline/error → "Couldn't load what's new" + "View on GitHub". Success cached in memory for the session only; failures never cached.
     - Unit test `ReleaseNotesParserTest` (jvmTest) against `docs/releases/v1.0.0.md` and `v1.1.0.md` shapes plus a garbage body.
  - Rows 1–3 (Settings, History, Replay) use the grow-into-page motion; the sheet closes underneath once the page is shown, and ← from that page plays it back into a re-opened sheet.
- Separate card: updater row, Cider-style.
  - `AppUpdateChecker` (data/AppUpdateChecker.kt) gains `status: StateFlow<UpdateStatus>` = `Idle | Checking | UpToDate | Available(UpdateInfo) | Failed`. `check()` (:76) sets it; existing `available` stays as is (derived) so MainViewModel.kt:423 and the auto-dialog are untouched. Network/timeout errors → `Failed`, never cached.
  - Row text: "Shift is up to date" / "Checking for updates…" (shimmer sweep) / "Update available — vX.Y" / "Couldn't check for updates". Subtitle: "arm64-v8a" (first of `Build.SUPPORTED_ABIS` that `selectUpdateApk` would match, else "universal").
  - Tap: Available → existing `UpdateAvailableDialog` (MainActivity.kt:3756) — it already downloads the ABI-matched APK, checks SHA-256 and installs. Otherwise → `check()` again.
  - Unit test: extend `UpdateAssetSelectionTest` / new `UpdateStatusTest` for the status transitions (fake fetch).
- Entry point: `FrostedTopBar.kt:437` `TopBarSettingsButton` → new `TopBarProfileButton` (avatar circle, content description "Profile"). MainActivity.kt:2777-2779 opens the sheet instead of pushing Settings. Its visibility rules stay exactly as today. The Home-only History and Update icons (:2643, :2665) stay.
- DEX budget: no new locals in `ShiftApp`. `profileOpen` goes in the existing state holder that owns `songActions` (MainActivity.kt:4161); the sheet is mounted from one new private top-level `ProfileSheetHost(...)` composable taking a small `ProfileActions` holder.

## 2. Audio output: half-height, expands on scroll

`sharedUi/.../ui/player/PlayerDrawer.kt`:
- New opt-in parameter `expandable: Boolean = false` (other 3 callers unchanged).
- When true, three anchors (Hidden / Half = 50 % of window / Full = `maxHeight` or window minus top inset) via `AnchoredDraggableState`; the existing `NestedScrollConnection` (:153-187) routes upward list scroll into Half → Full before the list scrolls, and downward overscroll into Full → Half → dismiss (existing 25 % rule from Half).
- Opens at Half with the existing `tween(260)` slide; if content is shorter than Half it opens at content height (no empty space).
- `AudioOutputSheet.kt:103` passes `expandable = true`.

## 3. Audio pipeline becomes a Credits-style page inside Audio output

- Split `app/.../ui/components/AudioPipelineDialog.kt`: body (`FidelitySummary` + `PipelineSection`s + signal-flow drawing) → `AudioPipelineContent(isPlaying)`; `AudioPopupCard`, centred title and "Done" are removed from this path (`AudioPopupCard` stays for `CastDialog`).
- `PlayerHost` (PlayerHost.kt:123-125, 398) / `AndroidPlayerHost.kt:317-323`: `AudioPipelineDialog` → `AudioPipelineContent`.
- `AudioOutputSheet` gets `var page by remember { mutableStateOf(OutputPage.Outputs) }`; `AudioPipelineRow` sets `Pipeline` instead of calling up. Body is `AnimatedContent` with the motion spec above. Pipeline page header: ← (back to outputs) · "Audio pipeline" · ✕ (close drawer). Section titles in upper-case label style (like "PERFORMING ARTISTS"); rows use the drawer's 40 dp round icon well.
- NowPlayingScreen.kt:1976-1979 and :2000-2006: remove `showAudioPipeline` flag and its overlay mount (check for any other setter first; keep `modals` holder shape).
- Back gesture on Pipeline page → Outputs, not close.

## 4. The ⋯ / ⋮ song menu: shorter, scrollable, pages inside the card

`app/.../ui/expressive/ExpressiveMenu.kt` + `ui/components/SongActionsMenu.kt`:
- Shorter: `ExpressiveMenuPopover` measure (:321-323) caps panel height at `min(available, 62 % of window)` (constant `MENU_MAX_HEIGHT_FRACTION`), so long menus scroll (the rows already `verticalScroll`, :190). Applies to every song menu (list ⋮ too) — intended.
- Pages: replace `showingSongInfo` / `pickingSleepTimer` booleans (:161-184) with `var page by remember(song.videoId) { mutableStateOf(MenuPage.Rows) }` (`Rows, SongInfo, AddToPlaylist, SleepTimer, CustomSleepTimer`), rendered via one `AnimatedContent` (motion spec). `MenuPanel`'s `animateContentSize` (:193) is dropped in favour of the `SizeTransform` so the two don't fight.
- `MenuPageHeader` (ExpressiveMenu.kt:576) gains optional `onClose` → ✕ button on the right (48 dp, `pressShape`). Sleep timer pages get the ✕ too.
- **Song info page** (`SongInfoPage`, new in SongActionsMenu.kt or own file): ← · "Song info" · ✕; Credits-style upper-case sections — TRACK (title, artist, album, year), FILE (duration, format/codec, sample rate & bit depth, bitrate, size), SOURCE (Local / SMB / WebDAV / Add-on, path) — each row: 40 dp round icon well + value + small label. Data from what `SongInfoDialog` and `LocalSongInfoDialog` show today (read their fields; no new metadata reads). For local files a last "Edit tags" row opens the existing `LocalTagEditorDialog`. `SongInfoDialog.kt` deleted if no other caller remains.
- **Add to playlist page** (`AddToPlaylistPage`): Cider layout — header (cover, "Add to playlist", "Song · Artist") with ← and an "Add (n)" pill when something is ticked (keeps Shift's multi-tick behaviour from `PlaylistPickerSheet`), "New playlist" row → inline name field in the same card, spinner, then `PlaylistRow`s (reuse `PlaylistPickerSheet.kt:343`, made `internal`). Empty: "You haven't made any playlists yet". Container-transform from the row as in the motion spec (row bounds captured with `onGloballyPositioned`, overlay drawn inside `MenuPanel`'s Box).
  - Wiring: `SongActionsMenu` gets `playlists: () -> List<UserPlaylist>`, `onAddToPlaylists`, `onCreatePlaylist` instead of `onAddToPlaylist`; MainActivity.kt:2973-2976 passes the same lambdas it gives `PlaylistPickerSheet` at :3444-3447 (no new locals in ShiftApp — pass existing ones through `songMenuBody`).
  - `PlaylistPickerSheet` stays for multi-song adds (`QueuePlaylistPicker`, selection mode).
- TV (`TvSongActionsDialog`) untouched — D-pad UI.

## Strings (locale-writer, all 19 locales, `LocaleStringsTest`)
`profile`, `edit_profile`, `choose_photo`, `remove_photo`, `profile_photo_failed`, `edit_name`, `about_shift`, `shift_up_to_date`, `checking_for_updates`, `update_available_version`, `update_check_failed`, `release_notes_unavailable`, `earlier_updates`, `also_in_this_update`, `got_it`, `updates`, `links`, `licence`, `view_on_github`, `no_playlists_yet`, `song_info_section_track`, `song_info_section_file`, `song_info_section_source`, `close`. Reuse existing `settings`, `listening_history`, `replay`, `whats_new`, `song_info`, `add_to_playlist`, `new_playlist`, `audio_pipeline`, `credits`.

## Verification
1. `:app:compileDevDebugKotlin`, `:shared:jvmTest :sharedUi:jvmTest`, `:app:testDevDebugUnitTest` (incl. `DexRegisterBudgetTest`, `PlayerIsolationTest`, `PlaybackArchitectureTest`, `LocaleStringsTest`, new update-status test), `:app:assembleDevRelease -PshiftArm64Only=true "-Pshift.bundleWear=false"` — via gradle-ci-scout.
2. ui-layout-reviewer on the diff.
3. Emulator (visible window): profile sheet half → full by scroll, each row; What's new online + airplane mode; updater row states; Audio output half → full, pipeline page ←/✕/back gesture; ⋯ menu scroll, Song info / Add to playlist (create, tick, add) / Sleep timer pages, from player and from a list ⋮ and long-press; reduce-animation on; light/dark; landscape; 360 dp-tall window.
4. `/neon-review` before commit; commit + push to `main` (note: pushes to main publish releases).

## Known limits / not in scope
- The Listen Together name is not in Settings backup today; unchanged.
- TV and Wear unchanged.

Gap Audit: passed (5/5 checks) — callers (TopBar, songMenuBody, HeldContextMenu, list ⋮, QueuePlaylistPicker, PlayerHost, CastDialog), track kinds (Local/SMB/WebDAV/Add-on/Downloaded/removed-platform rows in Song info & Add-to-playlist gated by `isOffline` as today), offline (What's new / update errors never cached), persistence/locales (nickname existing store; 19 locales), budgets (no ShiftApp/NowPlaying locals; PlaybackService untouched).

## Progress (2026-12-18)

### Done (coded, not yet compiled locally)
- §4 Song menu: `MENU_MAX_HEIGHT_FRACTION = 0.62f` cap in `ExpressiveMenuPopover`; `SongMenuPage` (`Rows, SongInfo, AddToPlaylist, SleepTimer, CustomSleepTimer`) rendered through one `AnimatedContent` + `menuPageTransform()`; `MenuPageHeader` has ✕ via new `LocalMenuDismiss` (provided by `ExpressiveMenuPopover` and `HeldContextMenu`); new `SongMenuPages.kt` (`SongInfoPage`, `AddToPlaylistPage`); `SongInfoDialog.kt` deleted, `LocalSongInfoDialog` removed (its detail loaders and formatters are now `internal` and feed the page); `SongActionsMenu(onAddToPlaylist)` → `onPlaylistNotice(String)` (MainActivity closes the menu and shows the notice).
- §2 Audio output: `PlayerDrawer(expandable = true)` half → full by upward scroll/drag, back to half on downward pull at the top; `title` is now nullable with a `PlayerDrawerTitle` helper.
- §3 Pipeline page: `AudioPipelineDialog` → `AudioPipelineContent(isPlaying)`; `PlayerHost.AudioPipelineContent`; `AudioOutputSheet` pages `Outputs`/`Pipeline` with ← · title · ✕ and back gesture; `showAudioPipeline` removed from `NowPlayingModals` and every reader.
- §1 Profile sheet: `ProfileSheet.kt` (main, Edit profile, About Shift pages; updater row with shimmer; stacked What's new sheet), `ProfileAvatar.kt` (`ProfileAvatar`, `TopBarProfileButton`, `ProfileNameChanges`), `data/ProfilePhoto.kt` (Photo Picker → centre square 512 px JPEG, temp file + rename), `data/WhatsNew.kt` (session cache, failures never cached), `shared/.../releases/ReleaseNotesParser.kt`, `ProjectLinks.RELEASES_API`/`RELEASES`, `AppUpdateChecker.status` + `checkWith(...)`; MainActivity: `profileOpen`/`profileReturn` in `AppChromeModals`, private `ProfileSheetHost`, top-bar gear → `TopBarProfileButton`.
- Tests added: `UpdateStatusTest`, `ProfilePhotoTest` (crop/scale maths), `ReleaseNotesParserTest` (commonTest).
- Strings: English added (app + sharedUi `back`, `close`, `audio_pipeline_subtitle`); translations delegated to locale-writer.

### Differences from the plan
- No local JDK / Android SDK / emulator on this PC: compile and unit tests run on GitHub CI from a feature branch (user's choice), not locally. Live emulator check of the animations is **not done**.
- Add to playlist "container transform": approximated by the page scaling in from the tapped row's position (`TransformOrigin` at the row's fraction of the card) while the rows fade, instead of a separate card drawn over dimmed rows.
- Settings / History / Replay "grow into page": the sheet expands to full height while its rows fade, then the route is pushed and the sheet removed; the route keeps its normal page transition. Back to exactly the page under it re-opens the sheet (slides up) rather than shrinking the page into it.
- Add to playlist page draws its own menu-coloured rows instead of reusing `PlaylistPickerSheet.PlaylistRow` (that row uses page colours, not the menu's cover colours). No spinner there: the list is local and immediate.
- Song info: one "Audio" row joins format · sample rate · bit depth · channels; `song_info_section_file` reused as the existing `local_info_section_file`; path row copies the path (user name/password stripped from server URLs); Share and Edit tags rows for files.
- `no_playlists_yet`, `close` already existed and are reused; extra strings added: `song_info_title`, `song_info_artist`, `source_addon_named`, `source_this_device`, `add_count`, `where_to_find_it`, `version_and_build`, `version_only`, `flavor_dev`, `about_licence_line`.
- `ProfilePhotoTest` covers the crop/scale maths only; "corrupt input keeps the old file" is enforced in code (decode or write failure returns false before the rename) but has no Robolectric test (not a test dependency here).
- Backup: the photo is **not** added to backups (`BackupFile` carries prefs, not files) — known limit, like the name.

### Verified on CI (branch `feat/menu-cards-profile-sheet`)
- Shift Check run 50200990841: compile + `:shared:jvmTest :sharedUi:jvmTest :app:testDevDebugUnitTest` (incl. `PlayerIsolationTest`, `PlaybackArchitectureTest`, `LocaleStringsTest`, new tests) passed; wear compile passed.
- Shift Check run 50202172079 (manual): `assembleDevDebug` + `DexRegisterBudgetTest` passed.
- TV run 50200997788: `:tv:testDevDebugUnitTest :tv:assembleDevDebug` passed.
- Preview APK run 50202177208: signed ARM64 preview built.
- Reviews: `agy` not installed, so ui-layout-reviewer plus an independent read-only audit stood in for `/neon-review`; valid findings fixed (updater stuck on "Checking" after cancellation, photo state after cancellation, Credits return, headline cut at "1.", ShiftApp register pressure, double sheet insets, shimmer slot structure, button wrap).

### Round 2 (after the user tried preview b31)
- Profile sheet: opening Settings / History / Replay / Credits paused on an empty sheet for ~0.7 s (the sheet's `expand()` had nothing to grow into). Now the page opens at once and the sheet slides down off it (`sheetState.hide()`), then is removed.
- Audio output (all `PlayerDrawer`s): closing dropped the drawer in one frame because the caller removed it before its exit played. The drawer now owns its motion: an `Animatable` reveal rises on a spring (0.9 damping, 420 stiffness) and falls on a quicker one, the scrim fades with it, and tap outside, pull down, back (`PlayerBackHandler`) and ✕ (`LocalPlayerDrawerClose`) all play it before `onDismiss`. Reduce animation: short fades.
- Audio output: the fixed bottom band (navigation inset + 20 dp outside the scroll) moved inside the scroll as navigation inset + 8 dp.
- Audio pipeline page restyled: one card per stage (24 dp corners, 40 dp round icon well, sentence-case title), readings as label over value, fidelity score in `CircularWavyProgressIndicator` with a filled chip, deductions as joined rows with a "−n" pill. Kept the player's white-on-frost palette and no `ui.expressive` import.

### Round 3: alerts to Material Expressive (user-approved)
- New `ui/components/AlertParts.kt`: `AlertScaffold` (28 dp card, 280–560 dp wide, scales + fades in on a spring and back out before it is removed; plain fades with Reduce animation; `LocalAlertExit` lets buttons and choices play the exit first), `AlertHeader` (left-aligned headline + message), `AlertBody`, `AlertButtons` (end-aligned wrapping row), `AlertAction` (filled main pill, text pills, red destructive; `closes = true` animates out), `AlertChoiceRow` (joined rows with a tick).
- Rebuilt on them: ListenBrainz token, Discord token, text value (Discord name/buttons, backup rename), server editors (WebDAV, SMB, add-on, party server, signature API), WebDAV conflict, confirmations (bit-perfect USB, fixed USB volume, backup), info (add-on left out), choice alerts (Discord ×3, MainActivity ×1), App language, Translation language, Lyrics sources (drag-to-reorder kept), Update available (wavy progress bar).
- Left alone: stock Material `AlertDialog`s in Settings, and the player's Cast card.

### Open
- Hands-on check of the preview APK against the recordings (no emulator on this PC); `assembleDevRelease -PshiftArm64Only=true` not run separately; push to `main` only after the user says so (it publishes a release).
