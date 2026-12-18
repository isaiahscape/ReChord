# Jellyfin and Plex as music sources (replacing add-ons)

Status: **approved 2026-12-18; in progress.** The user chose to build it on `feat/menu-cards-profile-sheet` itself (not a separate branch, not after merge). Base: branch `feat/menu-cards-profile-sheet` at `73ed443e`; line numbers are from that commit and must be re-checked after that branch merges.
Planning effort: **High** (cross-module, playback, auth). Coding effort: **High** overall, built as four phases of **Medium** each (see "Phases").
Gap Audit: passed (5/5 checks), see the end. All five decisions made 2026-12-18 (see "Decisions"); approved 2026-12-18.

## In plain English (for the user)

Today Shift can play from four places: files on the phone, SMB shares, WebDAV folders, and "add-on" servers (a web address that answers search and stream requests). This plan replaces add-ons with two proper media servers: **Jellyfin** and **Plex**.

How it fits:
- Shift already has one "source" system that add-ons plug into. It handles the on/off switch, the order sources are tried in, encrypted storage, the track ids that playlists and history keep, Listen Together, downloads and the "Source" line in Song info. Jellyfin and Plex plug into the **same** system as two new kinds of source. One shared "media server" layer does the common work, and Jellyfin and Plex each add only a small translator for their own API. Nothing is copied twice.
- **Signing in:** for Jellyfin you type the server address, then your username and password (or use Quick Connect: Shift shows a code and you approve it in the Jellyfin web app). Shift keeps only the access token the server hands back, never your password, in encrypted storage.
- **Plex is the tricky one.** The normal Plex sign-in goes through Plex's own website (plex.tv), which is a hosted online service. The project rules currently forbid logins to online music platforms, so **you need to decide** (see Decisions). The options are: plex.tv sign-in, a local "server address + token" only mode, or both.
- **Browsing:** each server gets a row in Library (like SMB and WebDAV today) with Songs, Albums, Artists and Playlists. Search gets a "Servers" tab in place of "Add-ons".
- **Sound quality:** on Wi-Fi with Lossless selected, Shift asks for the **original file** (FLAC stays FLAC, bit-perfect to a USB DAC). On a capped connection the server converts it down to the bitrate you set.
- **Play counts:** Shift tells the server what you played, so your Jellyfin or Plex "recently played" and play counts stay correct.
- **Downloads** work as they do for add-ons today: the original file is saved and plays offline.
- **Add-ons:** removed in the same release that adds Jellyfin and Plex (your choice). Songs saved from an add-on stay in playlists and history: downloaded ones keep playing, and the others are looked up by title and artist on your Jellyfin or Plex server. Anything not found shows dimmed, like songs from removed platforms today.

## How add-ons work today (everything that touches them)

### The source contract
- `data/sources/MusicSource.kt` — `interface MusicSource { configId; kind; displayName; health(); search(query, limit, request); searchForMatch(query, limit, request); stream(trackId, request): SourceStream? }`. `SourceStream(url, format, headers, belowRequest, durationSec, sourceConfigId)`. `StreamRequest = Lossless | Capped(maxKbps) | Best`. `SourceHealth = Ok | Unreachable | Rejected`.
- `data/sources/SourceKind.kt:20` — enum with one value, `ADDON(label, detail, labels, needsServer, canServeLossless)`.
- `data/sources/SourceRegistry.kt`
  - `SourceConfig` (:34) — `id` (random UUID), `kind`, `label`, `baseUrl`, `enabled`, plus add-on manifest policy: `allowDownloads`, `checkValidLossless`, `qualityOptions`, `pickedQuality`; derived `awaitsLosslessOutput`, `displayName`, `isComplete`.
  - Stored as a JSON list in `EncryptedPrefs.open(context, "shift_sources", "shift_sources_plain")` (:118). `decodeStored` (:151) decodes one entry at a time; `RETIRED_KINDS` (:460) drops kinds a build no longer has.
  - `active()` (:170), `activeForDownload()` (:180), `DownloadExclusion` (:184) + `addonsLeftOutOfDownloads()` (:198), `updatePolicy()` (:216), `add/update/remove/setEnabled/reorderAddons` (:253-:303), `publish()` (:305, rebuilds warm instances, calls `AddonSource.release()`), `identify(url)` (:344, `SourceFormats.identify`), `duplicateOf` (:379), `probeCandidate` (:413), `build(config)` (:415, `when(kind) { ADDON -> AddonSource(config) }`), `ConfigBacked` (:429).
  - Track identity: `trackKey(configId, trackId) = "src:<configId>::<trackId>"` (:444), `parseTrackKey` (:447) → `SourceTrackKeys.parse` (`shared/src/jvmSharedMain/kotlin/app/shift/player/data/sources/SourceTrackKeys.kt:13`), `trackUri() = shift://source?s=<configId>&t=<trackId>` (:450).
- `data/sources/SourceResolver.kt` — `requestForNow()` (:45, from `AppSettings.effectiveAudioQuality`), `requestForDownload()` (:73), `resolve(uri)` (:85) → pinned source first, then `bestAcross` (:236) over the other active sources by title/artist/duration (`TrackMatcher`, shared). `MIX_PARAM` Atmos/stereo (:104-:116) is add-on-only. `forDownloadOfRow` (:127).
- `data/sources/AddonSource.kt` (465 lines) + `data/sources/addon/` (`AddonClient.kt` 591, `AddonModels.kt` 468, `SharedCalls.kt` 120, `SourceFormats.kt` 238): manifest, `/search`, `/stream`, TTL caches (`AddonClient.kt:495` manifest 10 min, `:498` search 10 min, `:508` stream 5 min).
- `data/sources/SourceTiers.kt`, `DeviceCodecs.kt`, `CleartextPolicy.kt`, `BoundedReads.kt` — shared helpers (tiers, Atmos, cleartext HTTP policy, bounded body reads). `CleartextPolicy` and `BoundedReads` are reused by the new clients.

### Callers outside `data/sources/` (from the search scout)
| Area | Where | What |
|---|---|---|
| App start | `ShiftApplication.kt:119`, `:185` | `SourceRegistry.init`, `requestForNow` |
| Playback open | `playback/resolve/PlaybackStreamResolver.kt:46-51` (via `PlaybackService.kt:1108` `ResolvingDataSource.Factory`) | `SourceResolver.resolve(uri)` under a timeout |
| Cast | `PlaybackService.kt:1296-1300` | a downloaded source row hands the receiver the source's stream URL |
| Settings watch | `PlaybackService.kt:1778` | `SourceRegistry.configs` in `observeSettings()` |
| Queue | `playback/PlayerConnection.kt:738-743, :778, :904`; `playback/queue/QueueUndo.kt:66` | `trackUri`, `trackKey` |
| Cache | `playback/AudioCache.kt:253, :506, :738` | cache key `source|track`, `MIX_PARAM` |
| Direct stream | `playback/DirectSourceGate.kt:30, :72` | "Direct Source Stream" needs an active source |
| Stats for nerds | `playback/diagnostics/NerdStatsPublisher.kt:117-127` | source name and format |
| Android Auto | `playback/library/AutoBrowseCatalog.kt:167-176` | `searchAll` → add-on search |
| Search | `ui/MainViewModel.kt:64` `SearchSource { LIBRARY, ADDONS }`, `:77`, `:617-640` `runAddonSearch` (filters `AddonSource`) | |
| TV search | `tv/.../screens/TvSearchScreen.kt:40, :69-75` | `SearchSource`, `enabledConfigs` |
| Downloads | `download/Downloads.kt:1891-1910, :2000-2008, :2033-2039`; `ui/LocalPages.kt:97-100` `canDownload` | `forDownloadOfRow`, `activeForDownload`, `bestAcross` |
| Song info | `ui/components/SongMenuPages.kt:195-202` `sourceName` | `smb:` / `webdav:` / `parseTrackKey` → `source_addon_named` / this device |
| Listen Together | `data/listentogether/PartyTracks.kt:55, :62-69, :121-130, :207-223`; `PartyTrackKeys.kt:57-58, :110` | exact `src:` key when the member has a source with the same `baseUrl`, else title/artist match via `matchQueries` + `searchForMatch` + `preferred`; artwork from own servers is not shared |
| Settings UI | `ui/screens/SourcesScreen.kt` (1149 lines): `:201` order group, `:409` `ReorderableAddons`, `:712` `SourceRow`, `:889` `statusLine`, `:913` `SourceEditorAlert`, `:1031` `BulkSourceImportDialog`; `MainActivity.kt:4061-4316, :4973` (edit, quality, download exclusions); `SettingsSheet.kt:3571` | |
| Alert | `ui/components/AccountAlerts.kt:385` `AddonEditorAlert(title, description, urlValue, onUrlChange, urlPlaceholder, status, statusIsGood, testing, canSubmit, onTest, onSave, onRemove, removeLabel, onDismiss)` | callers `SourcesScreen.kt:999`, `PartyServerEditor.kt:106`, `SignatureApiEditor.kt:63` — the last two are **not** music sources and keep the alert |
| Quality | `data/settings/AppSettings.kt:51-52` `AudioQuality.permits(kind)` | `ADDON -> true` |
| Sources screen extras | `SourcesScreen.kt:159` (`SourceRegistry.instance`, health checks), `:175` (`AddonSource.manifestName` for naming), `:180` (rename via `update`), `:241` (new row is always `SourceKind.ADDON`), `:920` (`isNew`) | |
| Resolver internals | `SourceResolver.kt:440` `streamBest` (`parseTrackKey`), `SourceRegistry.kt:348` `identify` (`SourceKind.ADDON`) | |
| Tests that construct `SourceKind.ADDON` / `AddonSource` (all must keep passing, and Phase 4 rewrites them for server kinds) | `SourcesTest.kt` (:45-61 track keys, :513-517 enabled filter, :873, :927 fake sources), `RetiredSourcesTest.kt` (:29-74), `AddonPolicyTest.kt`, `AddonSourceTest.kt` (~55 tests), `AddonOrderTest.kt`, `AudioQualityCeilingTest.kt:22`, `Issue39PlaybackMismatchTest.kt:29`, `data/listentogether/PartyTrackKeysTest.kt:18-24`, `RemovedPlatformsTest.kt` | |

Cross-checked with graphify (index built at `706db57` on `main`, an ancestor of this branch's HEAD `73ed443e`; lines above re-read at HEAD). The index still has `ui/components/SongInfoDialog.kt:46-47` reading `parseTrackKey`/`config`; that file was deleted on this branch in `52d4b1eb` (replaced by `SongMenuPages.kt`). **Build Phase 1 on top of the menu-cards branch after it merges**; if it starts from older `main`, `SongInfoDialog` needs the same source-label change as `sourceName`.

### Storage and backups
- Source configs live in `shift_sources` (encrypted), **not** in `AppSettings`, so `AppSettings.exportPrefs()` (`AppSettings.kt:2904-2910`, filters `SECRETS` :3000 and `DEVICE_LOCAL` :3019) never exports them. `BackupFile` (`data/stats/Backup.kt:199`) therefore carries no source list and no add-on URL/token. Playlists, history and likes that hold `src:` ids **are** exported.
- SMB/WebDAV passwords live in `auth/AuthStore.kt:21` (`shift_auth`, encrypted); their host/URL settings are in `AppSettings` (`:3180-3186`).

### SMB / WebDAV as the model for a browsable library
- Library row: `ui/screens/LibraryPhoneParts.kt:42-90` `libraryLinks()` adds a row per configured share (`SmbConfig.BROWSE_ID = "local:smb"`, `WebDavConfig.BROWSE_ID = "local:webdav"`).
- Page loader: `ui/MainViewModel.kt:715-752` `RemoteLibrary(emptyRes, songs)` + `remoteLibrary(browseId)` + `RemoteListing.state` (`data/remote/RemoteListing.kt`). Detail pages are `DetailPage(songs: UiState<List<Song>>)` pushed by `openDetail` (:758).
- Cover auth: `data/webdav/WebDavCoilAuth.kt` (Coil 3 interceptor adding headers, registered at `ShiftApplication.kt:282-284`).

### Rules that mention add-ons
- `AGENTS.md` "Music sources" line and Code Safety "`q`-only add-on support"; `.agents/rules/data-network.md` Networking bullet ("user-entered add-ons, SMB and WebDAV are the only music-related network calls").
- `RemovedPlatformsTest.kt:52-61` forbids `youtube.com, youtu.be, googlevideo.com, saavn, spotify.com, tidal.com, innertube, newpipe`. Jellyfin and Plex are not on it. A word-bounded grep finds no `jellyfin`/`plex` code in the repo today.

## Design

### 1. Where Jellyfin and Plex plug in
Two new `SourceKind` values. They go through `SourceRegistry` / `SourceResolver` / `src:` keys exactly like add-ons, so queue, cache, downloads, Listen Together, Cast, Song info, nerd stats, Android Auto and TV search work without new branches. On top of `MusicSource`, two optional capabilities, so add-on code never has to implement them:

```kotlin
// data/sources/MusicSource.kt (additions)
interface BrowsableSource : MusicSource {
    suspend fun browse(node: BrowseNode, page: PageRequest): BrowsePage
}
sealed interface BrowseNode {            // ids are the server's own
    data object Root : BrowseNode        // Songs / Albums / Artists / Playlists
    data object AllSongs : BrowseNode; data object Albums : BrowseNode
    data object Artists : BrowseNode;  data object Playlists : BrowseNode
    data class Album(val id: String) : BrowseNode
    data class Artist(val id: String) : BrowseNode
    data class Playlist(val id: String) : BrowseNode
}
data class PageRequest(val start: Int, val size: Int = 200)
data class BrowsePage(val songs: List<Song>, val folders: List<BrowseFolder>, val total: Int?)
data class BrowseFolder(val node: BrowseNode, val title: String, val subtitle: String?, val artwork: String?)

interface PlayReportingSource : MusicSource {
    suspend fun reportStart(trackId: String, positionMs: Long)
    suspend fun reportProgress(trackId: String, positionMs: Long, paused: Boolean)
    suspend fun reportStop(trackId: String, positionMs: Long, finished: Boolean)
}

interface LyricsSource : MusicSource {
    suspend fun lyrics(trackId: String): ServerLyrics?   // null = none, never throws to the UI
}
```

### 2. One media-server layer, two thin protocol clients
New package `data/sources/server/`:
- `MediaServerClient.kt` — the protocol interface each server implements: `serverInfo()`, `authenticate(...)`, `health()`, `search(text, limit)`, `browse(node, page)`, `streamFor(itemId, request): ServerStream`, `downloadFor(itemId)`, `report(...)`, `lyrics(itemId)`, `artworkUrl(itemId, size)`, `logout()`. Returns neutral models: `ServerTrack(id, title, artist, album, albumId, artistIds, durationMs, container, codec, bitrate, sampleRate, bitDepth, channels, imageTag)`.
- `MediaServerSource.kt` — `class MediaServerSource(config, client) : MusicSource, BrowsableSource, PlayReportingSource, LyricsSource, SourceRegistry.ConfigBacked`. The single place that turns `ServerTrack` into `Song` (`videoId = SourceRegistry.trackKey(config.id, track.id)`, `thumbnailUrl = ServerArtwork.uri(config.id, track.imageKey)`, `durationText`, `sourceQuality` via `SourceTiers.qualityTier`, `sourceHiRes = bitDepth > 16 || sampleRate > 48000`), maps `StreamRequest` to a server stream, and holds a bounded LRU (`MAX_ROWS = 512`) of recent `ServerTrack`s for `durationSec`/format. **This is the no-band-aid seam: all parsing to `Song`, all caching and all quality decisions live here once.**
- `MediaServerHttp.kt` — one Ktor/OkHttp client per source (reuse the shared OkHttp the add-on client uses), JSON via `kotlinx-serialization` (`ignoreUnknownKeys`), `BoundedReads` caps on bodies, `CleartextPolicy` for `http://` LAN servers, timeouts 10 s connect / 20 s read, 401/403 → `SourceHealth.Rejected`, IO/5xx → `Unreachable`.
- `MediaServerTokens.kt` — `EncryptedPrefs.open(context, "shift_media_servers", "shift_media_servers_plain")`, one JSON entry per `configId`: `{ token, userId, serverId, clientId }`. Separate from `shift_sources` so a future source-list export can never carry a token. Password is never stored.
- `ServerArtwork.kt` + `ServerArtworkAuth.kt` — artwork is saved on `Song.thumbnailUrl` as a token-free `shift-art://<configId>/<imageKey>`; a Coil interceptor (registered next to `WebDavCoilAuth`, `ShiftApplication.kt:284`) maps it to the real URL and adds the auth header. Reason: `thumbnailUrl` is persisted in history, playlists, `BackupFile` and is shared in Listen Together — a token in it would leak. `PartyTracks.artworkOf` (:121) treats `shift-art://` as private (no sharing).
- `jellyfin/JellyfinClient.kt`, `jellyfin/JellyfinModels.kt` and `plex/PlexClient.kt`, `plex/PlexModels.kt`, `plex/PlexAuth.kt` — only protocol translation.

Config changes in `SourceRegistry.kt`:
- `SourceKind`: add `JELLYFIN(label "Jellyfin", labels ["FLAC","Lossless","Hi-Res"], needsServer = true, canServeLossless = true)` and `PLEX(...)`.
- `SourceConfig`: add `serverId: String? = null` and `userName: String? = null` (display only, defaulted, so old stored entries still decode). Reuse `baseUrl` (server address, no token) and `allowDownloads` (from the server's user policy).
- **Stable ids:** for server kinds `id = "jf-" + sha256(serverId + userId).take(16)` / `"px-" + sha256(machineIdentifier + accountId).take(16)` instead of a random UUID. A restored backup or a re-added server then resolves the same `src:` keys in playlists and history; two Shift devices on the same server share ids for Listen Together.
- `tidied()` (:271): `AddonClient.normalizeBase` only for `ADDON`; servers use a new `MediaServerUrls.normalize` (trim, drop trailing `/`, `/web/index.html`, add `http://` when no scheme, keep port).
- `build()` (:415): `JELLYFIN -> MediaServerSource(config, JellyfinClient(...))`, `PLEX -> MediaServerSource(config, PlexClient(...))`.
- `publish()` (:305): release any removed `MediaServerSource` too (clear its LRU). `remove(configId)`: also `MediaServerTokens.remove` and a best-effort `logout()`.
- `AppSettings.kt:51` `AudioQuality.permits`: `JELLYFIN, PLEX -> true`.

### 3. Jellyfin
Endpoints confirmed in the official OpenAPI spec (`https://api.jellyfin.org/openapi/jellyfin-openapi-stable.json`, snapshot `info.version 12.4.0`, fetched 2026-12-18):

| Use | Call |
|---|---|
| Server check (no auth) | `GET /System/Info/Public` → `ServerName`, `Version`, `Id` |
| Sign-in | `POST /Users/AuthenticateByName` body `{"Username","Pw"}` → `AccessToken`, `User.Id`, `ServerId` |
| Quick Connect | `GET /QuickConnect/Enabled`, `POST /QuickConnect/Initiate` → `Code`, `Secret`; poll `GET /QuickConnect/Connect?secret=` every 5 s until `Authenticated`; `POST /Users/AuthenticateWithQuickConnect` body `{"Secret"}` |
| Me / policy | `GET /Users/Me` → `Policy.EnableContentDownloading` → `allowDownloads` |
| Sign-out | `POST /Sessions/Logout` |
| Music libraries | `GET /UserViews?userId=` → views with `CollectionType == "music"` |
| Songs / albums / artists | `GET /Items?userId=&parentId=&recursive=true&includeItemTypes=Audio|MusicAlbum|MusicArtist&fields=MediaSources,ParentId,Path&sortBy=SortName&startIndex=&limit=&enableTotalRecordCount=true`; album tracks `parentId=<albumId>`; artist albums `artistIds=` / `albumArtistIds=` (`/Artists` is marked deprecated in the spec, so not used) |
| Playlists | `GET /Items?includeItemTypes=Playlist&recursive=true` (filter `MediaType == "Audio"`), items `GET /Playlists/{playlistId}/Items?userId=&startIndex=&limit=` |
| Search | `GET /Items?userId=&searchTerm=&includeItemTypes=Audio&recursive=true&limit=` (returns full items with media info; `/Search/Hints` returns hints only) |
| Original file | `GET /Audio/{itemId}/stream?static=true&mediaSourceId=&deviceId=` (spec: "the original file will be streamed without encoding") |
| Capped / Best | `GET /Audio/{itemId}/universal?userId=&deviceId=&maxStreamingBitrate=<bps>&container=flac,mp3,aac,m4a,ogg,opus&transcodingContainer=mp3&transcodingProtocol=http&audioCodec=mp3` (or `aac` in `mp4` where the device decodes it) |
| Download | `GET /Items/{itemId}/Download` (original file) |
| Artwork | `GET /Items/{itemId}/Images/Primary?maxWidth=&quality=90&tag=` (album id when the track has none) |
| Lyrics | `GET /Audio/{itemId}/Lyrics` → `LyricDto { Metadata, Lyrics[ { Text, Start (ticks) } ] }`; 404 = none |
| Play reporting | `POST /Sessions/Playing` (`ItemId, PositionTicks, PlayMethod, PlaySessionId, CanSeek`), `POST /Sessions/Playing/Progress` (every 30 s and on pause/seek), `POST /Sessions/Playing/Stopped`; Jellyfin marks it played itself; `POST /UserPlayedItems/{itemId}` only as fallback |

- **Auth header** (spec `securitySchemes.CustomAuthentication` = header `Authorization`): `Authorization: MediaBrowser Client="Shift", Device="<Build.MODEL>", DeviceId="<deviceId>", Version="<versionName>", Token="<token>"`. Header, never `api_key` in the URL, so tokens stay out of server logs, `TrackLog` and Diagnostics. Exception: the Cast fallback (`PlaybackService.kt:1296`) gives a receiver a bare URL, so `MediaServerSource.castUrl()` adds `api_key=`; this URL is never logged or saved.
- **DeviceId:** Jellyfin keeps one session per DeviceId and replaces it on a new sign-in (to confirm in Phase 0). Use `sha256(installId + configId)` so two Jellyfin accounts on one phone don't sign each other out.
- Ticks: 1 tick = 100 ns (`ms * 10_000`).
- Minimum version: not stated in any doc we could read. Phase 0 records `Version` from `/System/Info/Public`; lyrics need a server that has `/Audio/{itemId}/Lyrics` (404 on older ones → treated as "no lyrics").

### 4. Plex
Confirmed (sources: `https://forums.plex.tv/t/authenticating-with-plex/609370`, `https://developer.plex.tv/pms/`, `https://plexapi.dev/` endpoint pages):

| Use | Call |
|---|---|
| PIN sign-in (plex.tv) | `POST https://plex.tv/api/v2/pins` form `strong=true, X-Plex-Product, X-Plex-Client-Identifier` → `id`, `code`; open `https://app.plex.tv/auth#?clientID=<id>&code=<code>&context%5Bdevice%5D%5Bproduct%5D=Shift` in a Custom Tab; poll `GET https://plex.tv/api/v2/pins/{id}` once a second until `authToken` is set or it expires |
| Token check | `GET https://plex.tv/api/v2/user` (200 ok, 401 discard; anything else is not proof) |
| Server list | `GET https://plex.tv/api/v2/resources?includeHttps=1&includeRelay=1` → servers with `connections[] { uri, local, relay, protocol }`, per-server `accessToken` (**params and fields to confirm in Phase 0**; the same shape is documented for the server's own `GET /security/resources`) |
| Server identity (no auth) | `GET /identity` → `machineIdentifier` |
| Music libraries | `GET /library/sections` → `type == "artist"` |
| Artists / albums / tracks | `GET /library/sections/{key}/all?type=8|9|10` with `X-Plex-Container-Start` / `X-Plex-Container-Size` headers; children `GET /library/metadata/{ratingKey}/children` |
| Playlists | `GET /playlists` (filter `playlistType == "audio"`), `GET /playlists/{id}/items` |
| Search | `GET /library/sections/{key}/search?type=10&query=` (per music section) or `GET /hubs/search?query=&limit=` |
| Original file | `Media[0].Part[0].key` → `GET /library/parts/{id}/{ts}/file.flac`; download the same with `?download=1` |
| Capped | universal audio transcoder (`/music/:/transcode/universal/start.mp3?path=/library/metadata/{ratingKey}&protocol=http&directPlay=0&directStream=0&maxAudioBitrate=<kbps>` — **path and params unconfirmed, Phase 0**). If it can't be confirmed, Capped/Best on Plex fall back to the original file and set `belowRequest = false`, `SourceStream.format` honest |
| Artwork | `GET /photo/:/transcode?url=<thumb>&width=&height=` |
| Play reporting | `POST /:/timeline?ratingKey=&key=&state=playing|paused|stopped&time=<ms>&duration=<ms>` every 10 s and on state change; `POST /:/scrobble?ratingKey=` at the scrobble point (same threshold as `ScrobblePresence.onTrackListen`) |
| Lyrics | Plex lyric streams (`streamType=4`) — **unconfirmed, Phase 0**; if not confirmed, Plex lyrics are left out and the existing lyrics providers are used |

- Headers on every call: `X-Plex-Token` (header, not query), `X-Plex-Client-Identifier` (one random UUID per install, in `MediaServerTokens`), `X-Plex-Product: Shift`, `X-Plex-Version`, `X-Plex-Platform: Android`, `X-Plex-Device`, `X-Plex-Device-Name`, `Accept: application/json`.
- **Connection choice** (plex.tv mode): try in order local `https` (`*.plex.direct`), local `http` (only if `CleartextPolicy` allows), remote `https`, relay last. Store the winner in `baseUrl`; `health()` re-runs the choice on `Unreachable` (phone moved from home Wi-Fi to mobile data). Relay is used only when `allowRelay` is on (decision 4). Relay is bandwidth-limited by Plex, so on a relay connection `requestForNow()` is capped (Lossless → Capped(320)) and `belowRequest = true`.
- **Local token mode:** the user types the server address and a token (or leaves the token blank if their server allows the phone's network without sign-in — that server setting is not confirmed in the docs we could read). `serverId` from `GET /identity`. No plex.tv calls at all.

### 5. Streaming, quality and bit-perfect
`MediaServerSource.stream(trackId, request)`:
- `Lossless` → original file (Jellyfin `stream?static=true`, Plex part key). `format` from the item (container, codec, sample rate, bit depth), so the existing bit-perfect route (`playback/audio/bitperfect/route/RoutingInputs.kt`) sees real numbers. If the original is lossy, return it with `belowRequest = false` — it is the best the server has.
- `Capped(k)` → original when its bitrate is ≤ k, otherwise a transcode at k (`belowRequest = false`, it is what was asked).
- `Best` → original when lossy; a 320 kbps transcode when the original is lossless.
- `headers` carry the auth header (Jellyfin) / `X-Plex-Token` (Plex). Check in Phase 1 that `AudioCache` and the USB/native path keep `SourceStream.headers` on every open, as they do for add-ons today.
- Downloads (`Downloads.kt:2000-2008`) always ask for the original file (`downloadFor`) when `requestForDownload()` is `Lossless`, else follow `stream()`.

### 6. Library, search, Android Auto, TV
- Library row per enabled server config: `libraryLinks()` (`LibraryPhoneParts.kt:42`) adds `link(config.displayName, kind label, "server:<configId>")` for every enabled `BrowsableSource`. `libraryLinks` collects `SourceRegistry.configs` once (no new collector in a giant composable).
- `MainViewModel.remoteLibrary(browseId)` (:726) gets a `server:` branch. Pages:
  - `server:<configId>` → folder list (Songs, Albums, Artists, Playlists). This needs a list-of-folders page: add `folders: List<BrowseFolder>` to `DetailPage` (defaulted empty), rendered above the songs by the existing detail page as `SettingsRow`-style rows / shelf cards. Exact composable to be confirmed with `ui-layout-reviewer` before coding.
  - `server:<configId>:album:<id>`, `:artist:<id>`, `:playlist:<id>`, `:songs` → `DetailPage.songs` with paging (load 200, load more on scroll end).
- `SearchSource.ADDONS` → `SOURCES` (`MainViewModel.kt:64`); `runAddonSearch` (:617) asks every active source, not just `AddonSource` (drop the `filterIsInstance`, :620). Tab label "Servers". TV search (`TvSearchScreen.kt:69-75`) follows the enum rename. Android Auto `AutoBrowseCatalog.kt:167-176` uses all active sources, and gains a "Servers" browse root later (not in this plan).
- Wear OS: plays through the phone's session; no change. TV: search only in this plan; no TV sign-in screen (TV shares nothing with phone settings today — confirm in Phase 1; if TV needs its own sign-in, Quick Connect is the TV-friendly way and becomes a follow-up).

### 7. Play reporting
- New `playback/presence/ServerPlayReporter.kt`, created and driven from `ScrobblePresence` (`playback/presence/ScrobblePresence.kt:77` `onPlayingChanged`, `:97` `pushIfPlaying`, `:102` `onQueueEnded`, `:119` `onTrackListen`). **No code in `PlaybackService.kt`** (1985 lines, budget 2000).
- Looks up `parseTrackKey(mediaId)` → `SourceRegistry.instance(configId) as? PlayReportingSource`; ignores everything else. Runs on its own `SupervisorJob` IO scope; every call is best-effort with a 5 s timeout; failures are logged with the type only. Not queued offline (a missed "now playing" is meaningless later). Setting: **Settings → Sources → server row → "Report plays to server"** (default on), stored in `SourceConfig.reportPlays` (defaulted `true`).
- Not reported during a Listen Together party as a guest when the track came from the host's server (no `src:` key of ours).

### 8. Lyrics
`LyricsSource` is asked first for a `src:` track whose source implements it; on null the existing provider chain runs unchanged. Hook point is where embedded lyrics are tried today (`data/lyrics/EmbeddedLyrics.kt` callers in `MainActivity.kt` / `MainViewModel.kt` — locate exact line with an outline before coding). Jellyfin `Start` ticks → ms, synced when any line has `Start`.

### 9. Sources screen UI (Material Expressive)
- `SourcesScreen.kt`: the order group (:201) lists all source kinds together (it already lists by config). `SourceRow` (:712) shows the kind chip (Jellyfin / Plex / Add-on) and `userName @ host`. Add-on-only bits (quality picker, lossless-output wait) shown only for `ADDON`.
- `AddSourceRow` (defined :596, used :240/:246) opens a chooser `AlertScaffold` (`ui/components/AlertParts.kt:95`) with `AlertChoiceRow`s: Jellyfin, Plex (and Add-on while it still exists).
- New `ui/components/ServerSignInAlert.kt` (keeps `SourcesScreen.kt` and `AccountAlerts.kt` from growing): `AlertScaffold` + `AlertHeader` + `AlertBody` + `AlertButtons`/`AlertAction`. Steps: address field + Test (calls `/System/Info/Public` or `/identity`, shows server name and version) → Jellyfin: username + password fields, or "Use Quick Connect" showing the code; Plex: "Sign in with Plex" (Custom Tab, waiting state with Cancel) or "Use a server token" (address + token). Errors in place, like `AddonEditorAlert`'s status line. Password field uses `KeyboardType.Password` + visual transformation and is cleared from state after sign-in.
- Plex server picker when the account has more than one server: `AlertChoiceRow` per server, showing local/remote.
- Status line (`statusLine`, :889): `Rejected` → "Sign in again" action that reopens the alert at the credentials step with the address filled.
- `AddonEditorAlert` stays for `PartyServerEditor.kt:106` and `SignatureApiEditor.kt:63`; when add-ons are removed it is renamed `AddressEditorAlert` (its doc already says it is shared).

### 10. Song info
`SongMenuPages.kt:195-202` `sourceName`: the `parseTrackKey` branch uses the config's kind: `R.string.source_server_named` ("%1$s on %2$s", e.g. "Jellyfin on Home server") for server kinds, `source_addon_named` for add-ons. A row whose config no longer exists shows `song_info_unavailable` as today.

### 11. Listen Together
- Exact match: `PartyTracks.localAddon` (:62, :110) matches a member's source by `baseUrl`. For servers match by `serverId` instead (same Jellyfin/Plex server reached by different addresses, e.g. LAN vs. remote), falling back to `baseUrl`. With stable config ids (§2) the keys are usually identical already.
- Otherwise the existing title/artist path (`PartyTracks.kt:207-223`) runs through `searchForMatch`, which `MediaServerSource` implements via server search — no party code changes besides the `serverId` match and the artwork rule (§2).
- `ownServers()` (:129) adds server `baseUrl`s so their artwork is never shared. Go `backend/` only relays ids; no change (to re-check by grep in Phase 1).

## Add-ons: removal path and saved rows

**Decided 2026-12-18: remove in the same release as Jellyfin and Plex.** There is no release where both exist.
- **Delivery:** pushes to `main` publish a release, so Phases 1-4 are built on `feat/menu-cards-profile-sheet` (user's choice, 2026-12-18) and that branch is merged to `main` once, after all four phases pass CI and the emulator check. Phase 4 can still be its own commit for review. Until then the branch's preview APKs are the only builds with servers.
- **Phase 4 (same release):** remove `SourceKind.ADDON`, `AddonSource.kt`, `data/sources/addon/`, `BulkSourceImportDialog`, the quality picker, `DownloadExclusion.NEEDS_LOSSLESS_OUTPUT`, `checkValidLossless`/`awaitsLosslessOutput`, `MIX_PARAM`/Atmos pinning, `TrackSearchQuery.addonQuery`, `AddonOrderTest`; add `"ADDON"` to `RETIRED_KINDS` (`SourceRegistry.kt:460`) so stored add-on configs are dropped cleanly on upgrade; keep `SourceConfig`'s policy fields as defaulted (old JSON still decodes). Rename `AddonEditorAlert` → `AddressEditorAlert`.
- **Saved add-on rows** (`src:<addonId>::<trackId>` in playlists, likes, history, queue):
  - Downloaded → keep playing from the file (`Downloads.saved`, unchanged).
  - Not downloaded → `SourceResolver.resolve` already falls back to `bestAcross` over the active sources by title/artist/duration when the pinned source is gone, so they play from Jellyfin/Plex if the server has the song. Requires the `n/a/d` target params on the URI (`PlayerConnection.kt:738-778` already adds them for source rows — confirm).
  - No match → `isFromRemovedCatalogue()` (`ui/LocalPages.kt:108`) extended to `src:` rows whose config id no longer exists **and** whose kind is retired, so they show dimmed and are skipped in queues, exactly like rows from removed platforms. History and play counts are never deleted.
- Rule/doc updates in Phase 4 (need your OK, they change project rules): `AGENTS.md` Music sources line and the "`q`-only add-on support" clause; `.agents/rules/data-network.md` Networking bullet → "user-entered Jellyfin and Plex servers, SMB and WebDAV"; README feature list.

## Decisions (all made 2026-12-18)

1. **DECIDED 2026-12-18: (a) both** — plex.tv PIN sign-in for the token and server list only, plus "Use a server token" with no plex.tv contact. Rule change in Phase 3 (not Phase 4): `AGENTS.md` Music sources line and `.agents/rules/data-network.md` Networking bullet allow `plex.tv` for sign-in and server discovery only; `RemovedPlatformsTest` checks `plex.tv` appears only in `plex/PlexAuth.kt`.
   Original question — **Plex sign-in vs. the "no online platform login" rule.** plex.tv is a hosted account service, not a music catalogue, but Shift would be calling an outside company's server. Options:
   - (a) **Both** (recommended): "Sign in with Plex" (plex.tv PIN, only for the token and server list; music always comes from your own server) plus "Use a server token" for people who want no plex.tv contact. Needs a rule change: allow plex.tv for sign-in and server discovery only; `RemovedPlatformsTest` gets a check that `plex.tv` appears only in `plex/PlexAuth.kt`.
   - (b) **Local token only**: no plex.tv at all; the user finds their token in Plex Web (fiddly) and must type a reachable address (no automatic remote/relay connection).
   - (c) **plex.tv only**.
2. **DECIDED 2026-12-18: remove add-ons in the same release** as Jellyfin/Plex (one feature branch, merged to `main` once; see "Add-ons: removal path").
3. **DECIDED 2026-12-18: play reporting on by default** per server (`SourceConfig.reportPlays = true`), switchable per server under Settings → Sources.
4. **DECIDED 2026-12-18: both, as a per-server switch.** Plex server row in Settings → Sources gets "Use Plex relay when away" (`SourceConfig.allowRelay: Boolean = true`, defaulted). On: relay is tried last and streams are capped (Lossless → Capped(320), `belowRequest = true`). Off: relay connections are skipped and the server shows as unreachable when no direct route works. String keys `plex_allow_relay`, `plex_allow_relay_detail`.
5. **DECIDED 2026-12-18: add the new strings** (list below) in the default catalogue and all 19 locales via `locale-writer`; no "add-ons are going away" notice.

## Phases

| Phase | Content | Effort |
|---|---|---|
| 0 | Check against real servers (no app code; this PC has no Docker or JDK, so it runs on a server the user provides, or on the emulator check at the end): a Jellyfin server (Docker `jellyfin/jellyfin`) and a Plex server with a test music library. Save sanitised JSON answers (no tokens) as fixtures in `app/src/test/resources/jellyfin/` and `.../plex/`. Confirm: Jellyfin DeviceId session replacement, lyrics on the version in use; Plex `/api/v2/resources` fields, the audio transcoder path/params, lyric streams, unauthenticated local access. Fix this plan where answers differ. | Low |
| 1 | Shared layer + Jellyfin: `SourceKind.JELLYFIN`, `SourceConfig` fields, stable ids, `MediaServerTokens`, `MediaServerClient`/`MediaServerSource`/`MediaServerHttp`, `JellyfinClient`, `ServerArtwork` + Coil interceptor, `ServerSignInAlert` (Jellyfin), search tab rename, Song info label, `permits`, downloads, Listen Together `serverId`, Cast `castUrl`. | Medium |
| 2 | Browsing + play reporting + lyrics: `BrowsableSource` pages and Library rows, `DetailPage.folders`, paging, `ServerPlayReporter`, `LyricsSource` (Jellyfin). | Medium |
| 3 | Plex: rule/doc update allowing `plex.tv` for sign-in and discovery only (decision 1a) + `RemovedPlatformsTest` check, `PlexAuth` (PIN flow and server-token mode), connection choice, `PlexClient`, Plex sign-in steps and server picker. | Medium |
| 4 | Remove add-ons (per decision 2), retire kind, saved-row handling, rule/doc updates. | Medium |

Each phase ends with: unit tests, `:app:compileDevDebugKotlin` + `:tv:compileDevDebugKotlin`, `LocaleStringsTest`, `DexRegisterBudgetTest`, `PlaybackArchitectureTest`, full `:app:testDevDebugUnitTest` (via `gradle-ci-scout` on CI, this PC has no JDK/SDK), `/neon-review`, `ui-layout-reviewer` for UI phases, then an emulator check with a visible window against the Phase 0 servers (online, server stopped, airplane mode). What is not checked on a physical device (USB DAC bit-perfect from a server FLAC, Android Auto, real Plex relay) is listed in the report.

## Tests (JVM, `app/src/test/java/app/shift/player/data/sources/server/`)
- `JellyfinClientTest` / `PlexClientTest` — MockWebServer with the Phase 0 fixtures: auth header shape and no token in any URL (except `castUrl`), paging, search, 401 → `Rejected`, timeout/5xx → `Unreachable`, malformed JSON fails closed, oversized body capped.
- `MediaServerSourceTest` — `ServerTrack` → `Song` (ids via `trackKey`, `shift-art://` artwork, quality tier, hi-res flag); `StreamRequest` mapping for lossless/lossy originals under `Lossless`/`Capped`/`Best`; relay cap; LRU bound.
- `SourceRegistryServerTest` — old stored JSON (add-on only, no new fields) decodes; server kinds round-trip; stable id derivation; `remove` clears tokens; `withoutRetired` drops `ADDON` (Phase 4).
- `MediaServerTokensTest` — tokens absent from `AppSettings.exportPrefs()` and from `BackupFile` JSON.
- `ServerPlayReporterTest` — reports only own `src:` rows, respects the per-server switch, never throws, guest rows ignored.
- `RemovedPlatformsTest` — add `plex.tv` allowed only in `PlexAuth.kt` (if decision 1a/1c).
- Existing: `AddonOrderTest`, `AddonSourceTest`, `AddonPolicyTest` stay until Phase 4 and are then deleted with the add-on code; `SourcesTest`, `RetiredSourcesTest` (add an `ADDON`-retired case), `AudioQualityCeilingTest` (add `JELLYFIN`/`PLEX`), `Issue39PlaybackMismatchTest` and `PartyTrackKeysTest` (add a same-`serverId`, different-address case) switch their fakes from `SourceKind.ADDON` to a server kind in Phase 4; `LocaleStringsTest`, `DexRegisterBudgetTest`, `PlaybackArchitectureTest` every phase.

## Strings (via `locale-writer`, all 19 locales + default)
`source_kind_jellyfin`, `source_kind_plex`, `source_server_named`, `add_source_choose`, `server_address`, `server_address_hint`, `server_test`, `server_found` ("%1$s, version %2$s"), `server_not_found`, `server_username`, `server_password`, `server_sign_in`, `server_sign_in_again`, `server_sign_out`, `server_quick_connect`, `server_quick_connect_code` ("Enter %1$s in Jellyfin under Quick Connect"), `server_quick_connect_off`, `server_bad_login`, `plex_sign_in`, `plex_waiting`, `plex_use_token`, `plex_token`, `plex_pick_server`, `plex_local`, `plex_remote`, `plex_relay`, `plex_allow_relay`, `plex_allow_relay_detail`, `server_report_plays`, `server_report_plays_detail`, `server_songs`, `server_albums`, `server_artists`, `server_playlists`, `server_empty`, `search_sources_tab`, `search_sources_none`. Removed in Phase 4: `search_addons_none`, `addon_url_description`, `sources_no_lossless` (if unused).

## Known limits
- No offline browsing of a server's library beyond what is downloaded (the listing is in memory only, re-fetched on visit). A disk cache of listings is a possible follow-up.
- Plays made while offline are not reported to the server later.
- Plex transcoding and lyrics depend on Phase 0 confirmation.
- Video, podcasts, audiobooks and Live TV on the servers are ignored.
- TV sign-in is not in this plan.

## Gap Audit
Gap Audit: passed (5/5 checks)
1. **Full pipeline & sibling surfaces:** producer (`JellyfinClient`/`PlexClient`) → one translator (`MediaServerSource`) → registry/cache (`SourceRegistry`, `AudioCache` key) → consumers listed in the caller table (playback, Cast, queue, downloads, search, TV search, Android Auto, Song info, nerd stats, Listen Together, Library links, detail pages). Both non-source users of `AddonEditorAlert` are kept.
2. **Track edge cases:** Local / SMB / WebDAV untouched (`smb:`/`webdav:` checks run before `parseTrackKey`); server rows use `src:` keys; downloaded server rows keep the real id and play from `file://` (existing `Downloads.saved` path), Cast uses `castUrl`; saved add-on rows and removed-platform rows handled in "Add-ons: removal path".
3. **Offline, error & cache hygiene:** `Unreachable` vs `Rejected` kept distinct; no error, timeout or empty answer cached; LRU bounded (512) and cleared in `publish()` and in `ShiftApplication.trimUiCaches()` (`:256`, new `MediaServerSource.trimMemory()` through `SourceRegistry.trimMemory()`); Plex connection re-chosen after `Unreachable`; resolver fallback still works when a server is down.
4. **Persistence, backup & localization:** tokens only in `shift_media_servers` (encrypted, never exported, test checks it); `SourceConfig` new fields defaulted; `RETIRED_KINDS` for add-on removal; stable ids keep restored playlists valid; strings across all 19 locales with `LocaleStringsTest`.
5. **Safety & budgets:** no tokens in URLs, logs, Diagnostics, artwork URLs or backups; server addresses user-entered only (no hardcoded hosts; `plex.tv` only per decision 1); JSON via serializers, URL params via `HttpUrl.Builder`; `PlaybackService.kt` untouched (1985/2000); no new locals or collectors in `MainActivity`/`NowPlayingScreen`/giant composables (`ServerSignInAlert` is its own file); `DexRegisterBudgetTest` each phase.

## Progress

### Phase 1 (Jellyfin + shared layer) — committed `13f7ef42` on `feat/menu-cards-profile-sheet`, CI green 2026-12-18
Built on `feat/menu-cards-profile-sheet`. This PC has no JDK, Docker or `agy`, so compile and tests run on CI, and Phase 0 (real servers) is still open.
- New: `data/sources/server/` `MediaServerModels.kt`, `MediaServerClient.kt`, `MediaServerHttp.kt` (shared HTTP, same-host redirects only, 8 MB body cap, `normalizeBase`), `MediaServerTokens.kt` (`openSecure`, no plain fallback), `MediaServerSource.kt`, `MediaServerIds.kt`, `ServerArtwork.kt` (+ Coil `Auth`); `server/jellyfin/` `JellyfinModels.kt`, `JellyfinClient.kt`, `JellyfinAuth.kt` (password and Quick Connect); `ui/screens/MediaServerEditor.kt` (reuses `ServerEditorAlert`; empty user name = Quick Connect).
- Changed: `SourceKind` (+`JELLYFIN`, `isMediaServer`), `SourceRegistry` (new `SourceConfig` fields, `isComplete` needs a session, `addMediaServer`, `trimMemory`, `remove` signs out, `build`), `AppSettings.permits`, `ShiftApplication` (Coil interceptor, `trimUiCaches`), `SessionArtworkLoader` (`shift-art` via Coil), `MediaTagger.fetchCover` (resolves `shift-art`), `PartyTracks.artworkOf` (server covers private), `MainViewModel` (search asks every active source), `SongMenuPages.sourceName`, `SourcesScreen` (Add Jellyfin row, editor by kind), 11 strings in all 20 catalogues, `AGENTS.md` and `data-network.md` source lists.
- Tests: `JellyfinSourceTest`, `MediaServerBasicsTest`.
- Differences from the plan so far: the search tab keeps its `ADDONS` enum name until Phase 4; Quick Connect is started by leaving the user name empty (the shared editor has no spare button); the session's `deviceId` is random per sign-in and stored with it, instead of `sha256(installId + configId)`, because the config id is only known after sign-in.
- Cast: `PlaybackService.resolveForCast` (+1 line, now 1986/2000) asks `MediaServerCast.urlFor(mediaId)` first, which returns `JellyfinClient.castUrl` (`/Audio/{id}/stream.<ext>?static=true&api_key=`), because a receiver cannot send the auth header.
- ALAC / M4A (user request 2026-12-18): `JellyfinClient.codecOf` takes the audio stream's codec first (`alac` = lossless, `aac`/`mp4a` = lossy), and reads a bare MP4 container list (`mov,mp4,m4a,...`) as `m4a` (ranked lossy, never claimed lossless). Lossless plays ALAC as stored; a cap transcodes ALAC but keeps an AAC file already within it; Cast URLs end in `.m4a` (`audio/mp4`); downloads are already named by their bytes (`ftyp` → MP4). **Phase 3 (Plex) must apply the same rule** to `Media.audioCodec` / `Media.container`.
- Review fixes in the same commit: token store excluded from Auto Backup / device transfer (`backup_rules.xml`, `data_extraction_rules.xml`) and recreated if a restored keyset can't be opened; editing a server into another account replaces the old entry (`addMediaServer` returns the id); 30 s back-off after an unreachable server (`MediaServerSource.reach`), and `searchForMatch` throws so the resolver stops asking it; signed-out lookups cached (`MediaServerTokens.missing`); Sources probe key includes the session; Quick Connect timeout message (`quick_connect_timed_out`); IPv6 addresses keep their brackets.
- Verified: `Shift Check` run 50219867903 (re-run after a Maven Central 429): compile + all unit tests pass. Not verified: `DexRegisterBudgetTest` (runs only on manual dispatch; no giant composable touched), a real Jellyfin server, a device. No Preview APK built for `13f7ef42` yet.

### Phase 2 (browsing, play reports, lyrics) — committed `c0830409`, CI green 2026-12-18 (run 50225412702)
- New: `data/sources/SourceCapabilities.kt` (`BrowsableSource`, `BrowseNode`, `PageRequest`, `BrowsePage`, `BrowseFolder`, `PlayReportingSource`, `TrackLyricsSource`), `server/ServerPages.kt` (page ids `server:<configId>[:album|artist|playlist:<id>]`, front page, `more`, `all`), `data/lyrics/OwnLyrics.kt`, `playback/presence/ServerPlayReporter.kt`, `AlertSwitchRow`.
- Changed: `MediaServerClient` (+`browse`, `report`, `lyrics`), `MediaServerSource` (implements the three capabilities; reports 5 s best effort, a timeout starts the 30 s down back-off; lyrics LRU of 16, 3 s limit, 404 kept as "none"), `JellyfinClient` (`/Items` paging with totals, `/Playlists/{id}/Items`, `/Artists/AlbumArtists`, `/Sessions/Playing[/Progress|/Stopped]`, `/Audio/{id}/Lyrics`), `MainViewModel` (server pages load page by page while open, up to 5,000 songs; Play/queue on a card reads all pages), `DetailScreen` (carousels extracted to `sectionCarousels`; above the songs on a server page, below on a local artist), `LibraryPhoneParts` (one row per enabled signed-in server), `ScrobblePresence` (drives the reporter), `MediaServerEditor` + `ServerEditorAlert.extra` (Report plays switch, saved at once for an existing server), `SessionLyrics` / `PlaybackService` loop mix (+1 import line, 1987/2000) use `OwnLyrics`.
- Tests: `JellyfinBrowseTest`, `ServerPagesTest`, `ServerPlayReporterTest`.
- Differences from the plan: no `DetailPage.folders` field; the existing `DetailPage.sections` carousels (with "Show all" grid) carry albums/artists/playlists, which needed no new composable. The lyrics capability is `TrackLyricsSource` (`LyricsSource` is already the lyrics-services enum). Progress is reported every 10 s (both servers accept it). A carousel card opens through `onArtistClick(id, name)`, so a server page shows "Artist" as its subtitle for the moment it loads. Artist pages use the playlist layout.
- Known limits: a server page reads at most 5,000 songs; a page opened twice on the stack only fills the newest copy; no listing cache (re-read on each visit).

### Phase 3 (Plex) — committed `7dfa2447` + test fix `5c9ba4dc`, CI green 2026-12-18 (run 50227048036)
- New: `server/plex/` `PlexModels.kt`, `PlexAuth.kt` (the only file naming plex.tv: PIN at `/api/v2/pins`, `/api/v2/user`, `/api/v2/resources`), `PlexConnections.kt` (order: local https, local http, remote https, remote http, relay only when allowed; probe `/identity` with a 3–6 s client), `PlexClient.kt` (sections, `all?type=8|9|10` paged across music libraries with `X-Plex-Container-*` headers, `children`/`allLeaves`, playlists, search, part-key streams, `/photo/:/transcode`, `/:/timeline` + `/:/scrobble`; on a network failure, not an HTTP error, re-picks an address, with a 30 s cool-down when none answers); `server/ServerCodecs.kt` (ALAC/AAC rule shared with Jellyfin); `ui/screens/PlexServerEditor.kt` (choose → Plex page in the browser → wait → pick server; or address + token; a saved server opens on Report plays / Use Plex relay when away / Sign in again).
- Changed: `SourceKind.PLEX`, `SourceRegistry.build`, `MediaServerIds` (`px-`, `tokenAccountId`), `ServerSession.connections`, `ServerTrack.streamKey`, `MediaServerException.httpStatus`, `MediaServerHttp` quick probe, `AppSettings.permits`, `SourcesScreen` (Add a Plex server row), `RemovedPlatformsTest` (`plex.tv` allowed only in `PlexAuth.kt`), 20 strings in all 20 catalogues.
- Tests: `PlexClientTest`.
- Differences from the plan: no transcoding on Plex yet (Phase 0 unconfirmed): every request plays the stored file with its true format, so a data cap and the relay cap (decision 4) do not apply to Plex; no Plex lyrics (the lyrics services are used). The account token is never stored, only the chosen server's token; one client id per install (`MediaServerTokens.installId`). A server-token entry's account id is a fingerprint of the token.
- **Not done: the rule text.** Auto mode refused the edit of `AGENTS.md` (Music sources line) and `.agents/rules/data-network.md` (Networking bullet) to allow plex.tv for sign-in and discovery only. Needs the user's OK; the test already enforces the rule.
- Not verified: a real Plex server (PIN flow, resources fields, part-key streaming, timeline/scrobble), `DexRegisterBudgetTest` (manual dispatch only; no giant composable touched in Phase 3).

### Phase 4 (remove add-ons) — committed `5e6b9ec6` + fix `a9591f4d`, CI green 2026-12-18 (run 50231176615)
- Removed: `SourceKind.ADDON`, `AddonSource.kt`, `data/sources/addon/` (client, models, shared calls, format detection), `BulkSourceImportDialog`, the add-on quality picker, the lossless-output wait and its Bluetooth permission row, `DownloadExclusion` and its alert, `SourceRegistry.identify` / `duplicateOf` / `probeCandidate` / `updatePolicy`, `SourceResolver` mix pinning (`MIX_PARAM`) and `TrackSearchQuery.addonQuery`; the add-on tests (`AddonOrderTest`, `AddonPolicyTest`, `AddonRedirectPolicyTest`, `AddonSourceTest`, `AddonTransportAuthTest`, `SharedCallsTest`, `SourceFormatsTest`); 17 app strings and 3 sharedUi strings.
- Changed: `"ADDON"` is a retired kind, so stored add-ons are dropped on upgrade; `SourceConfig` keeps only `allowDownloads` of the add-on fields (old keys are ignored on reading); `reorderAddons` → `reorder`; Search's second tab is "Servers" (`SearchSource.SERVERS`, `serverResults`, `SearchHistory.queries`), on phone, sharedUi and TV; Listen Together keys hash a server's own id (`server:<serverId>`, else its address) under the unchanged `rcp1a.` prefix and "addon" salt, so two accounts on one server share exact tracks (`sameServer`, `servers`); `AddonEditorAlert` → `AddressEditorAlert`; Song info always says "<kind> on <server>"; cached-songs badge says "Server".
- Saved add-on rows: downloaded ones play from the file; the rest keep their title/artist/length in the play URI and are matched on an enabled server by `SourceResolver.bestAcross`.
- Differences from the plan: rows with no match are **not** dimmed in advance (`isFromRemovedCatalogue` unchanged): whether a server has the song is only known when it is asked, so they stay playable and are skipped at play time if nothing matches. The download-exclusion explanation alert is gone rather than reworded for servers (a Jellyfin account without download rights simply isn't used for downloads).
- **Not done: rule and doc text.** `AGENTS.md` (Music sources line, "`q`-only add-on support"), `.agents/rules/data-network.md`, `.agents/rules/architecture-state.md` ("preserve `q`-only add-on compatibility") and `README.md` still mention add-ons; auto mode refused rule edits in Phase 3, so these wait for the user's OK.
- Not verified: `DexRegisterBudgetTest` (manual dispatch; `MainActivity` only lost code), a device or emulator.

### Next
All four code phases are done. Before merging to `main`: the rule/doc text above (needs the user's OK), Phase 0 checks against real Jellyfin and Plex servers, and the emulator check.
Same branch (`feat/menu-cards-profile-sheet`, user's choice). Another session shares this checkout and owns the menu-cards UI work: stage only your own files, never switch branches, pull before committing. Follow the phase table above; Phase 3 starts with the plex.tv rule change; Phase 4 removes add-ons in this same release.
