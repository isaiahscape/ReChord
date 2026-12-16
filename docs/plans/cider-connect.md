# Cider Connect: Shift as a remote for the Cider desktop app

Status: **proposed, waiting for approval.** No code written. Base: `main` at `a2a7f8fd`. Line numbers are from that commit.
Coding effort: **Medium**. Gap Audit: passed (5/5 checks), see the end.

## Goal

Shift shows what Cider (Windows desktop app) is playing and controls it: play, pause, next, previous, seek, volume, shuffle, repeat.

Decided by the user:
- Control the Cider app from Shift.
- Display only on the Shift side: Shift never plays, matches, queues, scrobbles or records the Cider track.

Not in this plan: sending Shift's own playback to Cider, browsing or searching Cider, its queue, ratings, lyrics, notification or lock screen controls, widgets, TV and Wear.

## What the two APIs can do

| | Public link (the sample) | Cider's API on the PC |
|---|---|---|
| Address | `https://<host>/api/v2/link/public/<id>` | `http://<pc>:10767/api/v1/playback/...` |
| Sign-in | The id in the link is the only key | `apptoken: <token>` header |
| Reads | Track, state, position | Track, state, position, volume, modes |
| Controls | **None** (`GET, HEAD, OPTIONS` only) | Yes |
| Works away from home | Yes | Only on the same network or VPN |

So control uses the PC API, and the link is a read-only fallback. When the developer releases a Cider Connect control API, it becomes a third `CiderTransport` and the screen stays as it is.

### Confirmed by calling the sample (2026-12-16)
- `Cache-Control: max-age=5`, weak `ETag`, `If-None-Match` answers `304`.
- `x-ratelimit-limit: 120`, with `x-ratelimit-remaining` and `x-ratelimit-reset` (seconds).
- Unknown id: `404 {"error":"not found","code":"NOT_FOUND"}`.
- `playback.at` is the epoch ms at which `positionMs` was true. Only `status: "paused"` was seen. `lastPlayed` was `null`, so its shape is unknown.

### From documentation only, not confirmed
- PC API paths, port 10767 and `apptoken` come from a third-party client (`cider-api` 0.1.1 on docs.rs). Cider's own older page shows port 10769 and other paths (`GET /playPause`). This plan targets `/api/v1`.
- No source says whether Cider listens on the network or only on `localhost`.
- Nothing was listening on 10767 on this PC when checked.

## Phase 0: check against the real app (gate, before any code)

On the PC with Cider running, create a token in Cider: **Settings > Connectivity > Manage External Application Access**.

1. `Get-NetTCPConnection -State Listen -LocalPort 10767 | Select-Object LocalAddress`
   - `0.0.0.0` or `::`: the phone can reach it, once Windows Firewall allows it.
   - `127.0.0.1` or `::1`: Cider answers only on the PC. Look for a network access setting in Cider first. Otherwise the user chooses between an HTTPS proxy on the PC (for example a VPN's serve feature) and a Windows port proxy. Shift cannot solve this from the phone.
2. Call each endpoint in the table below and save the responses, with no token in them, as fixtures in `app/src/test/resources/cider/`.
3. Record the units of `currentPlaybackTime` and the exact wrapper of each answer.
4. From the phone's browser, open `http://<pc-ip>:10767/api/v1/playback/active`.
5. Take the sample link once while Cider is **playing**, to confirm `status`, `rate` and how `at` moves.

If an answer differs from this plan, fix the models here first.

| Use | Call | Body | Expected answer |
|---|---|---|---|
| Test | `GET active` | | 200 or 204; 401/403 bad token |
| Track | `GET now-playing` | | `{status, info:{name, artistName, albumName, artwork.url, durationInMillis, currentPlaybackTime}}`; 204/404 nothing playing |
| State | `GET is-playing` | | `{status, is_playing}` |
| Toggle | `POST playpause` | | |
| Skip | `POST next`, `POST previous` | | |
| Seek | `POST seek` | `{"position": seconds}` | |
| Volume | `GET volume`, `POST volume` | `{"volume": 0.0..1.0}` | `{volume}` |
| Shuffle | `GET shuffle-mode`, `POST toggle-shuffle` | | `{value: 0 off, 1 on}` |
| Repeat | `GET repeat-mode`, `POST toggle-repeat` | | `{value: 0 off, 1 one, 2 all}` |

## Plain HTTP in release builds

Cider speaks plain HTTP. Preview builds allow it (`app/src/dev/AndroidManifest.xml:7`). Release builds block it (`app/src/main/AndroidManifest.xml:85`), and Android cannot allow a *range* of home IP addresses, only exact names.

Choice: allow plain HTTP for `*.local` names only, so `http://my-pc.local:10767` works in release and everything else stays blocked. A numeric address in a release build gets a message asking for the `.local` name or an `https://` address. `cleartextPermitted()` (`data/sources/CleartextPolicy.kt:16`) already asks Android per host, so it honours this without changes.

- New `app/src/main/res/xml/network_security_config.xml`:
  ```xml
  <network-security-config>
      <base-config cleartextTrafficPermitted="false" />
      <domain-config cleartextTrafficPermitted="true">
          <domain includeSubdomains="true">local</domain>
      </domain-config>
  </network-security-config>
  ```
- New `app/src/dev/res/xml/network_security_config.xml` with `<base-config cleartextTrafficPermitted="true" />`. **Required:** once a config file exists Android ignores `usesCleartextTraffic`, so without this file Preview would stop reaching HTTP add-ons and WebDAV.
- `AndroidManifest.xml:85`: add `android:networkSecurityConfig="@xml/network_security_config"`. Keep the `usesCleartextTraffic` lines.
- Side effect to accept: add-ons and WebDAV on a `.local` name may then use HTTP in release too.
- To check on a device: `.local` lookup depends on the Android version and on the PC answering it.

## Code changes

### New: `app/src/main/java/app/shift/player/data/cider/`

**`CiderModels.kt`**: what the screen sees, plus the wire types.
```kotlin
data class CiderTrack(val title: String, val artist: String, val album: String, val artworkUrl: String?, val durationMs: Long)

/** [positionMs] was true at [anchorMs] on elapsedRealtime. */
data class CiderPlayback(
    val track: CiderTrack?, val playing: Boolean,
    val positionMs: Long, val anchorMs: Long, val rate: Float = 1f,
    val volume: Float? = null, val shuffle: Boolean? = null, val repeat: CiderRepeat? = null,
) {
    fun positionAt(nowMs: Long): Long {
        val moved = if (playing) ((nowMs - anchorMs).coerceAtLeast(0) * rate).toLong() else 0L
        val end = track?.durationMs?.takeIf { it > 0 } ?: Long.MAX_VALUE
        return (positionMs + moved).coerceIn(0L, end)
    }
}
enum class CiderRepeat { Off, One, All }
enum class CiderProblem { Unreachable, BadToken, HttpBlocked, LinkNotFound, Unsupported }
class CiderException(val problem: CiderProblem) : Exception(problem.name)

data class CiderState(
    val configured: Boolean = false, val loading: Boolean = false,
    val playback: CiderPlayback? = null, val canControl: Boolean = false,
    val problem: CiderProblem? = null,
)
```
- All wire fields are optional with defaults; `Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }`.
- `playing` comes from `playback.playing`, never from `status`, whose other values are unknown. `lastPlayed` is not modelled.
- PC artwork: replace `{w}` and `{h}` with `600`. Link artwork: use `artwork.url`. Accept `https` only, otherwise null.
- `remainingTime` is never read: the sources disagree on its unit.

**`CiderAddress.kt`**: pure functions, no Android types.
- `normalizePc(raw): String?`: trims, adds `http://` when there is no scheme, adds port 10767 when an `http` address has none, keeps 443 for `https`. Returns null for a path, query, fragment or user info.
- Plain `http` is accepted only for a home address: `10/8`, `172.16/12`, `192.168/16`, `169.254/16`, `100.64/10` (VPN), loopback, IPv6 `fc00::/7` and `fe80::/10`, a name with no dot, or `*.local`. This keeps the token off the internet in clear text.
- `normalizeLink(raw): String?`: `https` only, path exactly `/api/v2/link/public/<id>`, id `[A-Za-z0-9_-]{16,64}`. The host is whatever the user pasted. No Cider host is written in the source.

**`CiderTransport.kt`**
```kotlin
internal interface CiderTransport {
    val canControl: Boolean
    val pollMs: Long
    suspend fun read(): CiderPlayback            // throws CiderException
    suspend fun send(command: CiderCommand)
}
sealed interface CiderCommand {
    data object PlayPause : CiderCommand; data object Next : CiderCommand; data object Previous : CiderCommand
    data object ToggleShuffle : CiderCommand; data object ToggleRepeat : CiderCommand
    data class Seek(val positionMs: Long) : CiderCommand
    data class Volume(val level: Float) : CiderCommand
}
```

**`CiderPcClient.kt`** (`canControl = true`, `pollMs = 1_000`)
- Client: `Http.transportClient.newBuilder().followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).connectTimeout(3 s).callTimeout(5 s)`. `transportClient` never carries the WebDAV login. No redirects, so the token cannot be passed to another host. No silent retry, so `next` cannot skip twice.
- Checks `cleartextPermitted(url)` first and throws `HttpBlocked`.
- `read()`: `now-playing` and `is-playing` on every poll. Volume, shuffle and repeat on the first poll, after a command, then every fifth poll. A failed optional read leaves that value null and never fails the poll.
- `position = currentPlaybackTime * 1000`, anchored halfway between send and receive.
- 401/403 is `BadToken`; `IOException` is `Unreachable`; 404 on `active`, or JSON that does not parse, is `Unsupported`. `CancellationException` is always rethrown.
- Responses are capped at 256 KB. The token and address are never logged.

**`CiderLinkClient.kt`** (`canControl = false`, `pollMs = 5_000`)
- Sends `If-None-Match`. On `304` it returns the last playback unchanged: position keeps counting from its anchor.
- Age at receipt is the response's `Date` header minus `playback.at`, floored at 0, so the phone's clock does not matter. With no `Date`, age is 0.
- `429`: wait `x-ratelimit-reset` seconds, limited to 5..60. `404`: `LinkNotFound`, and stop polling until the settings change.

**`CiderRemote.kt`**: singleton holder, the only thing the UI uses.
```kotlin
object CiderRemote {
    val state: StateFlow<CiderState>   // stateIn(scope, SharingStarted.WhileSubscribed(2_000), CiderState())
    fun send(command: CiderCommand)
    suspend fun test(address: String, token: String, link: String): Result<Unit>
}
```
- The upstream flow is `combine(ciderAddress, ciderToken, ciderLink).distinctUntilChanged().flatMapLatest { poll }`. Nothing polls unless the screen is on show, so there is no background battery or data use, and changing the settings drops late answers.
- Order: PC first. On `Unreachable` with a link saved, show the link with `canControl = false` and try the PC again every 15 s. On `BadToken`, also show the link, but keep the problem visible.
- Failures back off 2, 4, 8, then 15 s. The last playback stays on screen for 10 s of failures, then clears, so a stale song is never shown as live. Nothing is written to disk.
- `send` runs under a `Mutex`. Seek and volume keep only the newest value waiting. After a command it reads at once and again after 400 ms. A failed command is not repeated; the next read shows the truth.

### Settings: `data/settings/AppSettings.kt`
- Beside line 890: `ciderAddress`, `ciderToken`, `ciderLink` as `MutableStateFlow("")`.
- Load beside line 1408: address from `prefs`, the other two with `secret(...)` (line 1164). The link is a secret too: anyone holding it can see what the user plays.
- `fun setCider(address: String, token: String, link: String)` writes all three together, so a token is never used with a new address by accident. `clearCider()` passes empty strings.
- Keys beside line 3237: `KEY_CIDER_ADDRESS = "cider_address"`, `KEY_CIDER_TOKEN = "cider_token"`, `KEY_CIDER_LINK = "cider_link"`.
- Add token and link to `SECRETS` (3045). Add the address to `DEVICE_LOCAL` (3064), so an imported backup cannot point the saved token at another address. Cider is therefore set up again after a restore.

### Screens
- New `ui/screens/CiderEditor.kt`: wraps `ServerEditorHost` (`ui/components/AccountAlerts.kt:388`) with three fields: PC address, token (`isPassword = true`), link. Has its own `BackHandler`. `canSubmit` needs a valid address **with** a token, or a valid link, or all fields empty (which disconnects). Problems become text through string resources, passed as the `Result.failure` message.
- New `ui/screens/CiderScreen.kt(onEdit, contentPadding)`:
  - Not set up: `SettingsPageTitle("Cider")` and one `SettingsRow` that opens the editor.
  - Set up: artwork (`rememberCompactArtworkRequest`, placeholder underneath), title, artist, album, seek bar, control row, volume bar, then an "Edit connection" row.
  - Bars reuse `ThinSlider` (`sharedUi/.../ThinSlider.kt:59`). Dragging is local state, sent once in `onValueChangeFinished`. The position ticks every 500 ms inside a small child composable.
  - `canControl == false`: the seek bar only displays; buttons and volume are hidden.
  - Scrolls vertically. From 560 dp wide in landscape, artwork and controls sit side by side. Buttons are at least 48 dp, have content descriptions and follow the Liquid Glass and solid fallbacks.
  - Now Playing is not touched.
- `ui/icons/SfIcons.kt`: add `Pause`, `SkipNext`, `SkipPrevious`, `Repeat`, `RepeatOne`. `Play`, `Shuffle`, `VolumeUp` exist (224, 231, 203).
- `ui/navigation/AppNavigator.kt:28`: `data object Cider : AppRoute`.
- `ui/screens/AccountAndScrobblingScreen.kt`: `onOpenCider` parameter; after the Discord group, a `SettingsGroup` with a "Cider" row, subtitle `connected` or `tap_to_connect`.
- `ui/screens/SettingsSheet.kt`, the `row(accountTitle, "discord", ...)` call just above line 422: add `"cider"` and `"remote"` as search words.
- `MainActivity.kt`:
  - 2669: title `AppRoute.Cider -> "Cider"`.
  - 4370: `var editingCider by mutableStateOf(false)` in `AppChromeModals`.
  - 4392: add `AppRoute.Cider` to `isSettingsOrIntegrationRoute`. Missing this leaves a blank page.
  - 4434: pass `onOpenCider = { navigator.push(AppRoute.Cider) }`; add `AppRoute.Cider -> CiderScreen(onEdit = { editingCider = true }, contentPadding = contentPadding)`.
  - Beside 4246: `if (editingCider) CiderEditor(hazeState, onDismiss = { editingCider = false })`.
  - No new collectors or other locals in `ShiftApp`.

### Text
About 16 new strings through `locale-writer`, in `values/strings.xml` and every language. "Cider" is a name and stays untranslated. Reuse `play`, `pause`, `shuffle`, `repeat`, `connected`, `tap_to_connect`, `widget_next`, `widget_previous`.

New: `cider_footer`, `cider_editor_description`, `cider_address_hint`, `cider_token_hint`, `cider_link_hint`, `cider_edit_connection`, `cider_nothing_playing`, `cider_view_only`, `cider_volume`, `cider_seek`, `cider_test_failed` (`%1$s`), `cider_unreachable`, `cider_bad_token`, `cider_http_blocked`, `cider_link_not_found`, `cider_unsupported`.

### Docs
- `AGENTS.md` architecture map: one line for `data/cider` as a remote, not a music source. Add this plan to the documentation map.
- `.agents/rules/data-network.md`: its networking rule lists the only music-related network calls allowed. Add the user-entered Cider address and link, for display and control, never audio.
- `RemovedPlatformsTest` needs no change: none of its names are used.

## Tests (`app/src/test/java/app/shift/player/data/cider/`)
- `CiderAddressTest`: bare IP, name, port, `https`, IPv6; refuses public `http`, user info, paths; link accepts the sample's shape and refuses `http`, other paths and short ids.
- `CiderModelsTest`: the saved sample and the Phase 0 fixtures; missing and unknown fields; `{w}x{h}`; `positionAt` while paused, playing, past the end and with the clock going backwards.
- `CiderPcClientTest` (MockWebServer): header sent, body and path per command, 204/401/403/404, bad JSON, redirect not followed, `next` sent once when the connection drops, failed volume read does not fail the poll.
- `CiderLinkClientTest`: ETag and 304, `Date` age, 404, 429 wait.
- `CiderRemoteTest` (virtual time): no calls without a subscriber; PC to link and back; stale playback cleared after 10 s; late answer after a settings change ignored; only the newest seek sent.
- Extend the `AppSettings` import/export tests: none of the three keys is exported, and an import changes none of them.
- `AppNavigatorTest`: push and pop of `Cider`.

## Order of work
1. Phase 0 and fixtures. **Stop and report** if Cider answers only on `localhost`.
2. Models, address, both clients, tests.
3. Settings, `CiderRemote`, tests.
4. Network config, icons, screen, editor, wiring, strings.
5. `ui-layout-reviewer`, then Gemini Neon medium review; fix findings.
6. Checks run in GitHub Actions: unit tests, `LocaleStringsTest`, `RemovedPlatformsTest`, `PlaybackArchitectureTest`, `DexRegisterBudgetTest`, Preview build.
7. Live test with Cider playing: every control; wrong token; PC asleep and back; Wi-Fi off and on; link only on mobile data; a release build with a `.local` name; an HTTP add-on in Preview still working.

Branch `feature/cider-connect` from `main`, once approved.

## Known limits
- Control works only where the phone can reach the PC.
- The link runs about 5 s behind and only displays.
- The link API is unreleased and may change. A change shows as "not supported", never a crash.
- Controls exist only on the Cider page while it is open.

## Gap audit
1. **Callers and sibling surfaces:** route title, route gate, page switch, modal mount, settings search and account row are all listed. TV and Wear have no Account page and are out of scope.
2. **Track cases:** no `Song` is created, so local, SMB, WebDAV, add-on and downloaded tracks, history and scrobbles are unaffected.
3. **Offline and cache:** nothing is cached on disk; errors are never stored as "nothing playing"; reconnect is covered. The holder keeps one small object, so `trimUiCaches()` needs no hook.
4. **Saved data and languages:** secrets encrypted, all keys kept out of backups, strings in every language, no migration.
5. **Safety and budgets:** JSON bodies are serialized, never built as text; `PlaybackService` untouched; no new collectors in giant composables.
