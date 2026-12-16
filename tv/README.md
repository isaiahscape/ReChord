# BitChord TV

Android TV / Google TV build of BitChord: a remote-first Compose-for-TV interface
(library, search, settings, a full-screen now-playing view with synced lyrics,
display refresh-rate switching, spatial audio, and an optional PIN lock).

It opens on Library: music on the TV and on USB drives, downloads, playlists kept
on the device, liked songs and history, plus an SMB share or WebDAV server once
one is set up. Search covers the library and any add-on servers that are on.
There is no online catalogue and no sign-in.

This module holds only what differs from the phone app. Everything else — the
data and playback layers, resources, native code — is built straight from
[`app/`](../app), together with the shared `:shared` and `:sharedUi` modules.

| Path | What it is |
| --- | --- |
| `src/main/java/.../ui/tv/**`, `TvActivity.kt` | The TV interface |
| `src/main/java/...` (same path as a file under `app/`) | A phone-app class TV patches; it replaces the `app/` one at build time |
| `src/main/res` | TV-only resources: banner, fonts, TV theme |
| `src/main/AndroidManifest.xml` | TV's own manifest (`LEANBACK_LAUNCHER`, `TvActivity`) |

## Build

```bash
./gradlew :tv:assembleProdDebug
```

The module is only included when an Android SDK is available, like `:app`.

> Part of the ReChord docs: see the [Documentation Map](../AGENTS.md#documentation-map).
