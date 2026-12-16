# Shift Upstream Sync Policy (BitChord)

This document is the canonical record of which upstream **BitChord** (`kushagrasinghx/BitChord`) features Shift intentionally omits, which upstream features are scoped or gated, and which Shift implementations always take precedence during future upstream syncs.

Read this guide alongside [STANDARDS.md](STANDARDS.md) before assessing, planning, or porting any future upstream release.

> **Hard Git Naming Rule:** Never mention `BitChord` / `bitchord` (case-insensitive) in any Git branch name, commit message, or PR title. Describe branches and commits strictly in Shift feature/fix terms; keep upstream attribution in `README.md`, `NOTICE`, and this document only.

> **Hard Source Rule:** Shift plays device files, SMB, WebDAV and add-on servers the user enters. A sync must never bring back the removed online music platforms, the `web/` player and extension, or downloaded plugin modules. See the first row below. `RemovedPlatformsTest` fails if one returns.

---

## 1. Intentionally Omitted Upstream Features (Do Not Pull)

Do **not** port or reintroduce any of the following upstream features, dependencies, routes, settings, or string keys unless explicitly re-authorized by the maintainer:

| Upstream Feature | Why Shift Omits It | Files, Symbols, Dependencies & Keys to Skip |
| --- | --- | --- |
| **Online Music Platforms, Web Player & Plugin Modules** | Shift is for the user's own files, network shares and self-chosen add-ons. | Anything that searches, signs in to, streams or downloads from YouTube / YouTube Music, JioSaavn, Spotify, Apple Music or Tidal: `data/innertube`, `data/jiosaavn`, `YtMusicRepository`, `YouTubeSource`, `JioSaavnSource`, login screens, animated canvas, music videos, Home / Explore / Radio / moods, recommendations, account library and playlist sync. Also `web/**`, downloaded JS modules (`ModuleSource`, `data/sources/module`), and the InnerTubeX, NewPipeExtractor, nanojson, Rhino and QuickJS dependencies. Port fixes to local playback, shares, add-ons, lyrics, Listen Together and the audio engine by hand, without these parts. Never bundle an add-on address or a default party server. |
| **Upstream's On-Demand AutoMix Model Downloads** | Shift has its own: on the phone, Automix is an add-on (engine and models) attached to each Shift release and fetched the first time it is turned on (`AutomixPack`, `automix.properties`, `automixPacks`); the TV app carries it. Maintainer decision, 2026-12-16; before that it was bundled. | `AutomixModels`, `ignoreAssetsPattern` excluding `*.onnx` in `app/build.gradle.kts` and `tv/build.gradle.kts`, stripped `onnxruntime-android-*-automix.aar`, `native/onnxruntime/*`, `automix_model*` string keys, and model-download changes in `TrackAnalyzer`, `BeatTracker`, `VocalTracker`, `SettingsSheet`, and `TvSettingsScreen`. Keep `beat_this_final0_q8.onnx` and `vocals_umxhq_int8.onnx` in `native/automix/`, matching `app/src/main/assets/automix.properties`. *(Packaging excludes for unused BouncyCastle data are fine to keep.)* |
| **Radio Tab in Bottom Navigation Bar** | Shift has three tabs (**Local**, **Library**, **Search**) and no radio. | `TAB_RADIO`, `AppRoute.Radio`, `MixesScreen`, 5-tab `FloatingTabBar` merges (`mergeStandaloneWhenExpanded`). |
| **Seasonal / Festive Overlays** | Shift keeps its split-record branding consistent year-round. | `DiwaliGate`, `DiwaliGreetingScreen`, `DiwaliGateTest`, `GoldenLogo`, `diwali_greeting.jpg`, and festive logo branches in `MainActivity.kt`. |
| **Upstream Branding, Icons, Package IDs & Versioning** | Shift is its own app with its own identity. | Never bring back the old package names or ids. Shift is `app.shift.player` (phone and watch), `app.shift.player.tv`, with `.preview` for Preview builds; the source packages are `app.shift.player.*`, native names `Java_app_shift_player_*`, libraries `shift_*`. Keep the split-record logo, `shiftVersionName`/`shiftVersionCode`, and user-facing `"Shift"` copy (including share watermarks, gallery folders `Pictures/Shift` & `Movies/Shift`, and filenames `shift-lyrics-*`). Rename ported code on the way in: `OldNamesTest` fails on an old name outside its allowlist, `NativeNamesTest` on a native function that no longer matches. Keep upstream attribution. |

---

## 2. Scoped / Gated Upstream Features

Features adopted from BitChord with explicit Shift scope boundaries that must be preserved on future syncs:

- **AutoMix Artwork Transitions (`#1870`):**
  - Enabled **only** on the **Default** Now Playing skin when layout previews are inactive.
  - Must remain gated off on **Vinyl**, **Poster**, and layout previews across [`NowPlayingScreen.kt`](../sharedUi/src/jvmSharedMain/kotlin/app/shift/player/ui/player/NowPlayingScreen.kt) (`artworkGate`), [`PlaybackService.kt`](../app/src/main/java/app/shift/player/playback/PlaybackService.kt) (`allowsAutoMixArtwork`), and [`MainActivity.kt`](../app/src/main/java/app/shift/player/MainActivity.kt) (`nowPlayingLayout == NowPlayingLayout.DEFAULT`).
  - Mini-player AutoMix artwork (`rememberMiniAutoMixArtwork` in [`AutoMixCover.kt`](../sharedUi/src/jvmSharedMain/kotlin/app/shift/player/ui/player/AutoMixCover.kt)) must preserve `PlayerDock.reportMiniImage` so Shift's synchronized dock-flight transitions remain intact.

- **Google Drive Backup & Cross-Device Replay Sync:**
  - Uses Google Play Services `play-services-auth:21.3.0` (`drive.appdata` scope) in both `:app` and `:tv`, with Shift's package IDs (`app.shift.player`, `app.shift.player.preview`) which have to be registered, with the signing key, in a Google Cloud project of Shift's own (not done yet: until then Drive sign-in fails).
  - Preserves Shift's local SAF Export/Import (`Backup.kt` with `localViewPrefs` and `"shift"` branding), initializes `ListeningStats` + `PeerListening` synchronously before `DriveBackup.init()`, excludes Drive prefs/caches from Android Auto Backup (`backup_rules.xml`, `data_extraction_rules.xml`), refreshes `ReplayYearModel` on `peerRevision`, and clears `listening-synced/` on Reset listening stats.

- **Split playback service:** `PlaybackService.kt` is divided into units (see [PLAYBACK-ARCHITECTURE.md](PLAYBACK-ARCHITECTURE.md)). Port upstream changes to that file into the unit that now owns the code.

---

## 3. Shift Implementations That Always Take Precedence

When upstream changes conflict with any of the following Shift areas, retain Shift's implementation and port only targeted, non-conflicting bug fixes:

- **Add-Ons:** Attestation-free `AddonSource.kt`, capability-checked structured metadata in `AddonClient.kt`, `AddonSourceTest.kt`, `SourcesTest.kt`, and multiline batch import in `SourcesScreen.kt`.
- **Local Music:** Incremental Local Music index, embedded + album-folder artwork resolution, and multi-disc track ordering in `LocalMediaRepository.kt` and `DetailScreen.kt`.
- **Listen Together:** Local display name with a per-install identity, portable track keys that carry no address, and matching each song in the listener's own library (`PartyTracks`).
- **Now Playing Skins & Lyrics:**
  - **Vinyl Studio** (16 finishes, off-thread LRU raster bitmaps, turntable choreography, headshell-only scrub hitbox, edge-to-edge landscape vinyl).
  - **Poster** expressive lyrics (`PosterExpressiveLyrics`, `PosterSpectrumTap`, curved rim visualizer).
  - Per-song lyrics offset & one-tap Auto-Sync (`LyricsAutoSyncEngine`, `LyricsOffsetSheet`), lighter visibility-gated lyric strip clock, and clearer provider statuses.
  - Synchronized `PlayerDock.artworkInFlight` dock-flight.
- **Adaptive Layouts & Settings:** Portrait, Landscape, DAP (`560–720 × 360 dp`), and 720p Car Head-Unit (`640 × 360 dp`, `853 × 480 dp`, `1280 × 720 dp`) parity; reorganized `SettingsSheet.kt` with row alignment and text boundaries.
- **Audio Engine & Diagnostics:** Direct USB DAC, Direct Source Stream, memory budgeting, and opt-in Diagnostics submission.

---

## 4. Upstream Sync History & Pre-Merge Audit Checklist

### Sync Log
| Upstream Tag | Upstream Commit | ReChord Merge Commit (`develop`) | Notes |
| --- | --- | --- | --- |
| `v1.10` | `2135620` | `43dab3b` | Selectively ported playback, queue, lyrics, Replay Year, Best Part, Animated Lyrics Share, and Default-skin-only AutoMix artwork transitions; omitted Google Drive Backup, on-demand AutoMix model downloads, Radio tab, Diwali overlay, and manual YT Premium toggle. |
| `v1.10.1` | `f4170ce2` | `0ac597b9` | Ported security/privacy, scrobble outbox, account transition journal, addon/WebDAV hardening, download durability, JNI guards, updater verification, playback safety fixes, StableSessionPlayer facade, lyrics provider removal (Musixmatch, PaxSenix). Skipped: usb_transport short-packet policy, BitPerfect sink/idle-release, TV CI upload, debug download harness, version bumps. ReChord additions kept on top: seamless quality upgrade with held start, lossless look-ahead 3 tracks deep in every mode, parties follow BitChord's plain restart swap (no party upgrade setting) except Direct USB, which is never swapped mid-track, joiner follows a same-track restart after ending, a stopped joiner is prepared again after an output error, a USB DAC still being released no longer condemns Direct USB, pipeline dialog names a replayed cached FLAC's source, Best Part off by default. |

These entries record what was ported at the time. Parts that belonged to an online platform have since been removed.

### Pre-Merge Audit Commands
Before committing any future upstream sync, run these checks from the repository root:

```bash
# 1. Confirm zero references to omitted upstream features
rg -n "AutomixModels|TAB_RADIO|DiwaliGate|GoldenLogo" shared/ sharedUi/ app/ tv/
./gradlew :app:testDevDebugUnitTest --tests "app.shift.player.RemovedPlatformsTest" --console=plain --quiet
test ! -e web && echo "OK" || echo "ERROR: web/ is back"

# 2. Confirm the Automix add-on's models are in place
ls -lh native/automix/*.onnx

# 3. Confirm no user-facing "BitChord" copy leaked into strings or share/replay UI
rg -n "BitChord" app/src/main/res/values*/strings.xml sharedUi/src/commonMain/composeResources/values*/strings.xml

# 4. Confirm active branch name does not mention the upstream project name
git branch --show-current | rg -i "bitchord" && echo "ERROR: rename branch!" || echo "OK"
```

> Part of the Shift docs: see the [Documentation Map](../AGENTS.md#documentation-map).
