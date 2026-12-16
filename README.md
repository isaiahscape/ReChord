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

> [!IMPORTANT]
> **Built on [BitChord](https://github.com/kushagrasinghx/BitChord) and [ReChord](https://github.com/dabestakoh/ReChord).** Shift is a free, open-source modified version of **ReChord** by [@dabestakoh](https://github.com/dabestakoh), which added audiophile audio, local Hi-Res tools, Now Playing skins and DAP/car layouts to **BitChord** by [**Kushagra Singh (`@kushagrasinghx`)**](https://github.com/kushagrasinghx) and [contributors](MAINTAINERS.md). BitChord is the foundation of everything here; the core architecture and original credit belong to its creator and contributors. Changed in 2026 by [@isaiahscape](https://github.com/isaiahscape).

## Screenshots

<table width="100%">
  <tr><th align="center" width="33%">Default</th><th align="center" width="33%">Vinyl</th><th align="center" width="33%">Poster</th></tr>
  <tr>
    <td align="center"><img src="docs/screenshots/now-playing-default.jpg" alt="Now Playing Default skin" width="220" /></td>
    <td align="center"><img src="docs/screenshots/now-playing-vinyl.jpg" alt="Now Playing Vinyl skin" width="220" /></td>
    <td align="center"><img src="docs/screenshots/now-playing-poster.jpg" alt="Now Playing Poster skin" width="220" /></td>
  </tr>
</table>

<sub>Vinyl (black) and Poster skin concepts inspired by <a href="https://github.com/realidkroo/Mochy-Music">Mochy Music</a> by <a href="https://github.com/realidkroo">@realidkroo</a>.</sub>

<details>
<summary>More screenshots — Landscape, Vinyl Studio &amp; Audio Pipeline</summary>

<table width="100%">
  <tr><th align="center" width="33%">Landscape Default</th><th align="center" width="33%">Landscape Vinyl</th><th align="center" width="33%">Landscape Poster</th></tr>
  <tr>
    <td align="center"><img src="docs/screenshots/landscape-default.jpg" alt="Now Playing Default Landscape" width="260" /></td>
    <td align="center"><img src="docs/screenshots/landscape-vinyl.jpg" alt="Now Playing Vinyl Landscape" width="260" /></td>
    <td align="center"><img src="docs/screenshots/landscape-poster.jpg" alt="Now Playing Poster Landscape" width="260" /></td>
  </tr>
  <tr><th align="center">Vinyl Studio</th><th align="center">Local Music</th><th align="center"></th></tr>
  <tr>
    <td align="center"><img src="docs/screenshots/vinyl-studio.jpg" alt="Vinyl Studio 16 finishes" width="220" /></td>
    <td align="center"><img src="docs/screenshots/local-music.jpg" alt="Local Music Hi-Res library" width="220" /></td>
    <td></td>
  </tr>
  <tr><th align="center">Fidelity Score</th><th align="center">USB DAC Pipeline</th><th align="center"></th></tr>
  <tr>
    <td align="center"><img src="docs/screenshots/audio-pipeline-fidelity.jpg" alt="Audio Pipeline Fidelity Score" width="220" /></td>
    <td align="center"><img src="docs/screenshots/audio-pipeline-dac.jpg" alt="Audio Pipeline USB DAC Output" width="220" /></td>
    <td></td>
  </tr>
</table>

<sub>Audio Fidelity UI &amp; score inspired by <a href="https://github.com/OreoMuncher45/Auris">Auris</a> by <a href="https://github.com/OreoMuncher45">@OreoMuncher45</a>.</sub>

</details>

## Highlights

Shift plays **your own music**: files on the device, SMB and WebDAV shares, and add-on servers whose address you enter yourself. It has no built-in online catalogue and no music-service login.

Built on upstream **[BitChord](docs/UPSTREAM-SYNC-POLICY.md)** (synced lyrics, AutoMix, Listen Together, open add-ons) and on ReChord, Shift offers:

- **Bit-Perfect & USB DAC Audio** — Direct USB (`libusb`) up to 32-bit/384 kHz, DAP hi-res PCM, gapless rate switching, 12-band EQ, ReplayGain, and live Fidelity Score.
- **Now Playing Skins** — **Default**, **Vinyl** (16 finishes + tonearm), and **Poster** (word-by-word lyrics + rim visualizer).
- **Local Hi-Res & Network Shares** — Multi-folder indexing (internal/SD/USB), SMB and WebDAV, `.cue` splitting, `.m3u8`/`.pls` playlists, tag editing, and downloads from add-ons that allow them.
- **Lyrics & Replay** — Online synced lyrics, translation, auto-romanization, lyrics share cards & videos, per-song offset & Auto-Sync, and on-device listening stats.
- **Listen Together** — Listen in sync through a party server you choose; each device plays the song from its own library or add-ons.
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
