<div align="center">
  <img src="docs/banner.svg" alt="Shift" width="880" />
  <p>
    <a href="https://github.com/isaiahscape/shift/releases"><img src="https://img.shields.io/github/v/release/isaiahscape/shift?style=flat-square&color=E11D2E" alt="Latest Release" /></a>
    <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0-F43F5E?style=flat-square" alt="License GPL-3.0" /></a>
    <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-1F2937?style=flat-square" alt="Android 8.0+" />
    <a href="https://github.com/isaiahscape/shift/actions/workflows/preview-apk.yml"><img src="https://img.shields.io/badge/Preview-Develop%20APK-374151?style=flat-square" alt="Develop Preview APK" /></a>
  </p>
  <p>
    <a href="#highlights">Highlights</a> · <a href="#download">Download</a> · <a href="#credits">Credits</a> · <a href="#license">License</a> · <a href="#build-from-source">Build</a> · <a href="#support">Support</a>
  </p>
</div>

<p align="center">
Drop the needle, shift the mood.</p>

## Screenshots

<table width="100%">
  <tr><th align="center" width="33%">Vinyl</th><th align="center" width="33%">Poster</th><th align="center" width="33%">Stage</th></tr>
  <tr>
    <td align="center"><img src="docs/screenshots/Screenshot%203.png" alt="Now Playing Vinyl layout" width="220" /></td>
    <td align="center"><img src="docs/screenshots/Screenshot%204.png" alt="Now Playing Poster layout with interactive lyrics" width="220" /></td>
    <td align="center"><img src="docs/screenshots/Screenshot%201.png" alt="Now Playing Stage layout" width="220" /></td>
  </tr>
</table>

<sub>Vinyl (black) and Poster skin concepts inspired by <a href="https://github.com/realidkroo/Mochy-Music">Mochy Music</a> by <a href="https://github.com/realidkroo">@realidkroo</a>. Stage layout concept inspired by <a href="https://github.com/mornyeapp/Mornye">Mornye</a> by <a href="https://github.com/zarzet">zarzet</a>.</sub>

## Highlights

Shift plays **your own music**: files on the device, SMB and WebDAV shares, and your own Jellyfin and Plex servers. It has no built-in online catalogue and no music-service login; Plex sign-in is used only to find your servers.

Built on upstream **[BitChord](docs/UPSTREAM-SYNC-POLICY.md)** (synced lyrics, AutoMix, Listen Together, open add-ons) and on ReChord, Shift offers:

- **Bit-Perfect & USB DAC Audio** — Direct USB (`libusb`) up to 32-bit/384 kHz, DAP hi-res PCM, gapless rate switching, 12-band EQ, ReplayGain, and live Fidelity Score.
- **Now Playing Skins** — **Default**, **Vinyl** (16 finishes + tonearm), **Poster** (word-by-word lyrics + rim visualizer), and **Stage** (full-bleed cover, wavy seekbar, and inline synced lyrics).
- **Local Hi-Res & Network Shares** — Multi-folder indexing (internal/SD/USB), SMB and WebDAV, `.cue` splitting, `.m3u8`/`.pls` playlists, tag editing, and downloads from your servers.
- **Jellyfin & Plex** — Sign in to your own servers, browse albums, artists and playlists, play the original file (FLAC stays FLAC), keep your server's play counts up to date, and show the lyrics Jellyfin keeps.
- **Lyrics & Replay** — Online synced lyrics, translation, auto-romanization, lyrics share cards & videos, per-song offset & Auto-Sync, and on-device listening stats.
- **Listen Together** — Listen in sync through a party server you choose; each device plays the song from its own library or servers.
- **Smooth Everywhere** — Adaptive phone, tablet, DAP, and car layouts with fast cold startup and shared shimmer skeletons.
- **Free & Open** — No ads, no paywalls, and local backups that also restore those made by ReChord and BitChord.

## Download

Get signed APKs from [Releases](https://github.com/isaiahscape/shift/releases) or testing builds from [Develop Preview](https://github.com/isaiahscape/shift/actions/workflows/preview-apk.yml).

| Build | Package | Notes |
| --- | --- | --- |
| **Release** (`prodRelease`) | `app.shift.player` | Signed production builds for daily listening |
| **Preview** (`devRelease`) | `app.shift.player.preview` | Testing builds; installs side-by-side with Release |

Every APK is built from this repository, where complete **Corresponding Source** is freely available under **GNU GPL-3.0**.

## Build from Source

Requires Android Studio, Android SDK, NDK 27, and JDK 17 ([CONTRIBUTING.md](CONTRIBUTING.md) · [STANDARDS.md](docs/STANDARDS.md)).

```bash
./gradlew :app:assembleDevDebug      # Preview debug build
./gradlew :app:assembleProdRelease   # Signed release build (needs keystore.properties)
```

## Credits

- **[BitChord](https://github.com/kushagrasinghx/BitChord)** by **[Kushagra Singh (`@kushagrasinghx`)](https://github.com/kushagrasinghx)** and [contributors](MAINTAINERS.md) *(GPL-3.0)* — **Code foundation** (core architecture, playback, lyrics, AutoMix, Listen Together, and upstream releases).
- **[ReChord](https://github.com/dabestakoh/ReChord)** by **[@dabestakoh](https://github.com/dabestakoh)** and contributors *(GPL-3.0)* — **The version Shift is modified from** (bit-perfect audio, local library, Vinyl and Poster skins, adaptive layouts).
- **[Mochy Music](https://github.com/realidkroo/Mochy-Music)** by **[@realidkroo](https://github.com/realidkroo)** *(GPL-3.0)* — **Original design inspiration** for the **Vinyl (black)** and **Poster** skin concepts. Shift keeps full credit intact.
- **[Auris](https://github.com/OreoMuncher45/Auris)** by **[@OreoMuncher45](https://github.com/OreoMuncher45)** *(GPL-3.0)* — **Behavioral inspiration & adapted components** for the **Audio Fidelity UI & score**, **skeleton loading**, and **startup optimization**.
- **[Cider](https://cider.sh)** by the Cider Collective — **UI design inspiration** for the **player bar** and **queue**. Shift uses no Cider code or assets.
- **Third-Party Components** — Full third-party copyrights and licenses live in **[NOTICE](NOTICE)**.

## License

Licensed as a whole under **GNU General Public License v3.0 (GPL-3.0)** — see [LICENSE](LICENSE) and [NOTICE](NOTICE).

- **Derivative Work:** Modified from [BitChord](https://github.com/kushagrasinghx/BitChord) (© BitChord / Kushagra Singh & contributors) by way of [ReChord](https://github.com/dabestakoh/ReChord) (© 2026 [@dabestakoh](https://github.com/dabestakoh) & contributors); Shift changes © 2026 [@isaiahscape](https://github.com/isaiahscape) & contributors.
- **Copyleft:** Free to use, study, share, and modify under GPL-3.0 while preserving credits, marking changes, and sharing Corresponding Source under GPL-3.0.
- **No Warranty:** Provided **"as is"**, without warranty of any kind.
- **Independence:** Not affiliated with YouTube, Google, Spotify, Apple, Qobuz, or any music service. Hosts no copyrighted media; users are responsible for local laws and service terms.

## Support

Shift is free and open-source forever. Please consider starring or supporting the projects it comes from: **[BitChord](https://github.com/kushagrasinghx/BitChord#support)**, and ReChord through its developer:

<a href="https://buymeacoffee.com/dabestakoh"><img src="https://img.shields.io/badge/Buy%20Me%20a%20Coffee-Support%20ReChord-FFDD00?style=for-the-badge&logo=buymeacoffee&logoColor=000000" alt="Buy Me a Coffee" /></a>

<details>
<summary><strong>More screenshots</strong></summary>

<table width="100%">
  <tr><th align="center" width="25%">Default</th><th align="center" width="25%">Lyrics</th><th align="center" width="25%">Home</th><th align="center" width="25%">Library</th></tr>
  <tr>
    <td align="center"><img src="docs/screenshots/Screenshot%202.png" alt="Now Playing Default layout" width="180" /></td>
    <td align="center"><img src="docs/screenshots/Screenshot%205.png" alt="Full-screen synced lyrics with romanization and translation" width="180" /></td>
    <td align="center"><img src="docs/screenshots/Screenshot%206.png" alt="Home screen" width="180" /></td>
    <td align="center"><img src="docs/screenshots/Screenshot%207.png" alt="Library screen" width="180" /></td>
  </tr>
  <tr><th align="center">Profile</th><th align="center">Replay</th><th align="center">About Shift</th><th align="center">What's new</th></tr>
  <tr>
    <td align="center"><img src="docs/screenshots/Screenshot%208.png" alt="Profile sheet" width="180" /></td>
    <td align="center"><img src="docs/screenshots/Screenshot%209.png" alt="Replay listening stats" width="180" /></td>
    <td align="center"><img src="docs/screenshots/Screenshot%2010.png" alt="About Shift and in-app updater" width="180" /></td>
    <td align="center"><img src="docs/screenshots/Screenshot%2011.png" alt="What's new release highlights" width="180" /></td>
  </tr>
</table>

</details>
