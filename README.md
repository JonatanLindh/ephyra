<p align="center">
  <img src="images/branding/ephyra/ephyra-banner.png" alt="Ephyra: a Jellyfin client for your phone, tablet and TV" width="720">
</p>

<p align="center">
  <a href="https://github.com/midasvo/ephyra/releases/latest"><img src="https://img.shields.io/github/v/release/midasvo/ephyra?label=release&color=4FD8F0" alt="Latest release"></a>
  <a href="https://github.com/midasvo/ephyra/releases"><img src="https://img.shields.io/github/downloads/midasvo/ephyra/total?label=downloads&color=4FD8F0" alt="Total downloads"></a>
  <a href="https://jellyfin.org/"><img src="https://img.shields.io/badge/Jellyfin-12.0%2B-B9A3FF" alt="Jellyfin 12.0 or newer"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPLv3-B9A3FF" alt="License: GPLv3"></a>
  <a href="https://github.com/midasvo/ephyra/actions/workflows/build.yaml?query=branch%3Amain"><img src="https://github.com/midasvo/ephyra/actions/workflows/build.yaml/badge.svg?branch=main" alt="Build and tests on main"></a>
</p>
<p align="center">
  <a href="https://midasvo.nl/ephyra/">Website</a> ·
  <a href="https://midasvo.nl/ephyra/guide/">Guide</a> ·
  <a href="#install">Install</a> ·
  <a href="#what-you-get">What you get</a> ·
  <a href="#what-runs-where">What runs where</a> ·
  <a href="#under-the-hood">Under the hood</a> ·
  <a href="https://midasvo.nl/ephyra/dev/">Developing</a>
</p>

# Testers wanted for Google Play

**Help Ephyra onto the Play Store.** Google only lets it go public after at least 12 people have
been in the closed test for 14 days in a row. You need a Jellyfin server you can sign in to.

1. **[Join the Google Group](https://groups.google.com/g/ephyra-play-alpha)** with the Google
   account you use on your phone or TV. You are in at once.
2. **[Become a tester](https://play.google.com/apps/testing/nl.midasvo.findroid.ce)** with the same
   account.
3. **Install Ephyra** from the Play Store link on that page. It can take a few minutes to appear.
   The Android TV app follows in the same test once Google has reviewed it.

Please stay in the test for the 14 days and use the app now and then. The
[announcement](https://github.com/midasvo/ephyra/discussions/1184) says what testers get, what
Google sees and where to leave feedback.

---

Ephyra plays the movies and series of your own [Jellyfin](https://jellyfin.org/) server on
Android phones, tablets and Android TV.

- Downloads that resume, in a quality you choose, a whole series at once, and they play when the
  server can't be reached.
- Dolby Vision, Atmos, image subtitles and films with more than one version, without the server
  converting what your device can play itself.
- One phone app that lays itself out for a tablet or a foldable, and a separate TV app built for
  the remote.

Free, GPLv3, and it collects nothing. It is a fork of
[Findroid](https://github.com/jarnedemeulemeester/findroid) and needs Jellyfin 12.0 or newer and
Android 10 or newer (Android 9 on TV).

<p align="center">
  <a href="https://midasvo.nl/ephyra/guide/"><img src="images/readme/hero.webp" alt="Ephyra's Home on an Android TV, a tablet and a phone: a backdrop for the focused movie on TV, a navigation rail and carousel on the tablet, Continue Watching and Next Up on the phone" width="860"></a>
</p>

## Install

| | How | Updates |
|---|---|---|
| **F-Droid** | Add [Ephyra's repository](https://midasvo.nl/ephyra/guide/install/#f-droid) in F-Droid: libre, for phones, tablets and TV | F-Droid finds them |
| **Obtainium** | Add `https://github.com/midasvo/ephyra` and set the APK filter for your device | Obtainium finds them; you confirm the install |
| **Releases** | Download the APK from [Releases](https://github.com/midasvo/ephyra/releases/latest) | By hand |
| **Google Play** | Closed test for now: [join as a tester](#testers-wanted-for-google-play) | The Play Store |

Phones and tablets take a `-libre-` file, or `-proprietary-` for Google Cast; Android TV takes a
`-libre-tv-` file. The [install guide](https://midasvo.nl/ephyra/guide/install/) has the
Obtainium filter per device, the two variants and the stores. Ephyra is also
[submitted](https://gitlab.com/fdroid/fdroiddata/-/merge_requests/56048) to F-Droid's own catalogue;
the repository doesn't wait for it. A change to the app is also published as
a [beta](https://midasvo.nl/ephyra/guide/beta/) that installs next to the stable app. Coming
from Findroid CE, the update installs over it and
[keeps everything](https://midasvo.nl/ephyra/guide/findroid/#moving-over).

## What you get

### [Downloads](https://midasvo.nl/ephyra/guide/downloads/)

A quality per download: any version the server has, or a conversion from 120 Mbps down to 720 kbps. Whole
seasons or only the unwatched episodes, to internal storage or an SD card, and home videos and music videos too. Smart
Downloads keeps the next episodes ready. There is no offline mode to switch on: downloads just
play, Home shows them while the server is away, and what you watched is sent to the server when
it is back.

<table>
  <tr>
    <td width="33%" align="center"><img src="images/screenshots/downloads.webp" alt="Downloads screen with a storage bar, two downloads with progress rings, one waiting, and a downloaded show"><br><sub>Downloads, with a storage breakdown</sub></td>
    <td width="33%" align="center"><img src="images/screenshots/season.webp" alt="Season episode list showing downloaded, downloading and not yet downloaded episodes"><br><sub>Progress per episode</sub></td>
    <td width="33%" align="center"><img src="images/screenshots/download-quality.webp" alt="Download quality dialog listing original quality and bitrates from 4K down"><br><sub>Every download asks for a quality</sub></td>
  </tr>
</table>

### [Playback](https://midasvo.nl/ephyra/guide/playback/)

Dolby Vision played directly where the device can, converted where it can't. A version picker
before playing, a quality switch during it, and a default quality for Wi-Fi and one for mobile
data. Intros and credits skipped, asked or left alone, per kind. An "Up next" card, a sleep
timer, and [subtitles](https://midasvo.nl/ephyra/guide/subtitles-and-audio/) you can style and
put back in sync, a subtitle file loaded from your device, audio in the original language, and
your audio and subtitle choice remembered per series.

<p align="center">
  <img src="images/screenshots/player-quality.webp" alt="Video quality dialog open over the player" width="49%">
  <img src="images/screenshots/up-next.webp" alt="Up next card in the corner of the player with the next episode, a countdown, Cancel and Play now" width="49%">
</p>

### [Cast](https://midasvo.nl/ephyra/guide/cast/)

Pick a Chromecast from the top bar and the phone becomes the remote, with a mini player while
you browse. In the proprietary variant, on phones and tablets.

<table>
  <tr>
    <td width="33%" align="center"><img src="images/screenshots/cast-devices.webp" alt="The Cast to a device sheet over Home, listing Living room TV and Bedroom"><br><sub>Pick a device from the top bar</sub></td>
    <td width="33%" align="center"><img src="images/screenshots/cast-player.webp" alt="The Cast player with the poster, seek bar, transport controls, audio, subtitle and chapter buttons and volume"><br><sub>The phone becomes the remote</sub></td>
    <td width="33%" align="center"><img src="images/screenshots/cast-mini.webp" alt="Home with the Cast button lit and a mini player above the bottom bar"><br><sub>A mini player while you browse</sub></td>
  </tr>
</table>

### [Tablet and foldable](https://midasvo.nl/ephyra/guide/tablet/)

The phone app, laid out for the window: a navigation rail, item pages in two columns, seasons as
list and detail, an episode panel in the player, keyboard and mouse, and tabletop mode on a
foldable.

<p align="center">
  <img src="images/screenshots/tablet-season.webp" alt="A season on a tablet as list and detail: the episode list on the left with an episode highlighted, that episode's details on the right" width="49%">
  <img src="images/screenshots/tablet-player.webp" alt="The player on a tablet with its controls and an episode panel open on the right" width="49%">
</p>

### [Android TV](https://midasvo.nl/ephyra/guide/tv/)

A separate app for the remote: a Home with a hero for the focused item, a library grid with a
jump bar, trickplay thumbnails while seeking, refresh rate switching, Watch Next on the Android
TV home screen and a screensaver with your library's artwork.

<p align="center">
  <img src="images/screenshots/tv-season.webp" alt="A season on TV with the details of the focused episode, Resume and Restart buttons, and a row of episodes" width="49%">
  <img src="images/screenshots/tv-trickplay.webp" alt="A trickplay thumbnail above the seek time while skipping forward on TV" width="49%">
</p>

And more: [profiles](https://midasvo.nl/ephyra/guide/profiles/) with a PIN and Quick Connect approval from the phone, [Home rows](https://midasvo.nl/ephyra/guide/library/) you choose, hide watched,
hide spoilers, fuller movie and show pages, ratings from IMDb, Rotten Tomatoes, Metacritic and
Letterboxd (opt-in, with your own MDBList key), and [a look of its own](https://midasvo.nl/ephyra/guide/look/).

<sub>Screenshots use the public-domain library of the Jellyfin demo server, except the download screens: the demo account can't download, so those come from the maintainer's server. All artwork shown belongs to its respective owners.</sub>

## What runs where

The number of things Ephyra adds to Findroid, per area, in the phone and tablet app and in the
TV app. The TV app has no downloads and no Cast, and more that is made for its own screen than
the phone app has for a tablet.

<p align="center">
  <a href="https://midasvo.nl/ephyra/guide/devices/">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="images/readme/radar-dark.svg">
      <img src="images/readme/radar-light.svg" alt="Radar chart of what Ephyra adds per area. Phone and tablet against Android TV: downloads 9 and 0, playback 13 and 10, subtitles and audio 4 and 4, Cast 1 and 0, library and Home 8 and 7, item pages 5 and 4, profiles 4 and 2, look 2 and 1, made for the device 7 and 12" width="640">
    </picture>
  </a>
</p>

The chart is drawn from [docs/features.yaml](docs/features.yaml), one entry per feature.
The guide has [every feature per device](https://midasvo.nl/ephyra/guide/devices/).

## Ephyra and Findroid

Ephyra is a fork of [Findroid](https://github.com/jarnedemeulemeester/findroid) by
[Jarne Demeulemeester](https://github.com/jarnedemeulemeester) and its
[contributors](https://github.com/jarnedemeulemeester/findroid/graphs/contributors), and was
called Findroid CE until 2.0.0. It stays 0 commits behind Findroid: translations are merged in,
and each code change is judged and, where it is worth having, built again in Ephyra's own
structure. The [upstream ledger](docs/upstream-ledger.md) lists every Findroid commit with what
Ephyra did with it and why, and the [changelog](CHANGELOG.md) has every release. The guide says
[how to move over](https://midasvo.nl/ephyra/guide/findroid/#moving-over) from Findroid or Findroid CE.

## Under the hood

```mermaid
flowchart LR
  apps["app/phone · app/tv"] --> features["modes/film · player · downloads<br/>setup · settings · core"]
  features --> pure["application · domain<br/>pure Kotlin, no Android"]
  apps --> adapters["data (Room)<br/>server/jellyfin (the only module with the Jellyfin SDK)<br/>ratings/mdblist · device"]
  adapters --> pure
```

Kotlin and Jetpack Compose, with Hilt, Room, Navigation 3, Coil, Media3 (ExoPlayer) and libmpv;
the versions are in [gradle/libs.versions.toml](gradle/libs.versions.toml), and
[every module](docs/architecture/modules.md) is listed with what it depends on.

- Ports and adapters, enforced by the build: [29 architecture rules](docs/architecture/rules.md)
  run with the unit tests, so a screen cannot reach the Jellyfin SDK or the database around a port.
- [About 3,600 unit tests](docs/testing.md), run on every pull request that changes code, with
  contract suites that a server adapter has to pass.
- Two player engines, ExoPlayer and mpv, behind one interface.
- Translations in 48 languages, checked on every pull request
  ([how the translations work](https://midasvo.nl/ephyra/guide/findroid/#translations)).
- Reproducible builds: every APK of a release (phone, TV and the Cast build) can be built
  again from its tag and matches the published file apart from the signature
  ([how to rebuild one](https://midasvo.nl/ephyra/dev/areas/releases/#rebuilding-a-release)); the
  F-Droid recipe checks the same for its APK. A release has checksums and a signed statement of
  where it was built: [checking a download](https://midasvo.nl/ephyra/guide/install/#checking-a-download).

The [development site](https://midasvo.nl/ephyra/dev/) has the
[architecture model](https://midasvo.nl/ephyra/dev/architecture/model/) to click through, a
guide per area of the code and every decision record.

## Bugs and contributions

[Open an issue](https://github.com/midasvo/ephyra/issues). For playback problems, attach the
device profile from About → Export device profile. A security problem is reported privately:
[SECURITY.md](SECURITY.md).

Pull requests are welcome: [CONTRIBUTING.md](CONTRIBUTING.md) has the build, the checks and the
conventions. With JDK 21 and the Android SDK, this builds the phone app:

```bash
./gradlew :app:phone:assembleLibreDebug
```

## Contributors

Thanks to everyone who has contributed directly to Ephyra, including those who opened issues! Contributions of all kinds are welcome. Findroid and its contributors are credited above.

<!-- ALL-CONTRIBUTORS-LIST:START - Do not remove or modify this section -->
<!-- prettier-ignore-start -->
<!-- markdownlint-disable -->
<table>
  <tbody>
    <tr>
      <td align="center" valign="top" width="14.28%"><a href="https://github.com/midasvo"><img src="https://avatars.githubusercontent.com/u/5385755?v=4&size=100" width="100px" height="100px" alt="midasvo"/><br /><sub><b>midasvo</b></sub></a><br /></td>
      <td align="center" valign="top" width="14.28%"><a href="https://github.com/jaretclifton"><img src="https://avatars.githubusercontent.com/u/20193366?v=4&size=100" width="100px" height="100px" alt="jaretclifton"/><br /><sub><b>jaretclifton</b></sub></a><br /></td>
      <td align="center" valign="top" width="14.28%"><a href="https://github.com/jorritsmit"><img src="https://avatars.githubusercontent.com/u/6299705?v=4&size=100" width="100px" height="100px" alt="jorritsmit"/><br /><sub><b>jorritsmit</b></sub></a><br /></td>
      <td align="center" valign="top" width="14.28%"><a href="https://github.com/kaixuantan"><img src="https://avatars.githubusercontent.com/u/116151241?v=4&size=100" width="100px" height="100px" alt="kaixuantan"/><br /><sub><b>kaixuantan</b></sub></a><br /></td>
      <td align="center" valign="top" width="14.28%"><a href="https://github.com/Emeseis"><img src="https://avatars.githubusercontent.com/u/86501554?v=4&size=100" width="100px" height="100px" alt="Emeseis"/><br /><sub><b>Emeseis</b></sub></a><br /></td>
      <td align="center" valign="top" width="14.28%"><a href="https://github.com/itsmrwalsh"><img src="https://avatars.githubusercontent.com/u/8258427?v=4&size=100" width="100px" height="100px" alt="itsmrwalsh"/><br /><sub><b>itsmrwalsh</b></sub></a><br /></td>
      <td align="center" valign="top" width="14.28%"><a href="https://github.com/BredMan0"><img src="https://avatars.githubusercontent.com/u/154546566?v=4&size=100" width="100px" height="100px" alt="BredMan0"/><br /><sub><b>BredMan0</b></sub></a><br /></td>
    </tr>
    <tr>
      <td align="center" valign="top" width="14.28%"><a href="https://github.com/craigchandler"><img src="https://avatars.githubusercontent.com/u/4081451?v=4&size=100" width="100px" height="100px" alt="Craig Chandler"/><br /><sub><b>Craig Chandler</b></sub></a><br /></td>
      <td align="center" valign="top" width="14.28%"><a href="https://github.com/DrHurt"><img src="https://avatars.githubusercontent.com/u/13777925?v=4&size=100" width="100px" height="100px" alt="DrHurt"/><br /><sub><b>DrHurt</b></sub></a><br /></td>
      <td align="center" valign="top" width="14.28%"><a href="https://github.com/lukeliu01"><img src="https://avatars.githubusercontent.com/u/69196223?v=4&size=100" width="100px" height="100px" alt="lukeliu01"/><br /><sub><b>lukeliu01</b></sub></a><br /></td>
      <td align="center" valign="top" width="14.28%"><a href="https://github.com/marcusai"><img src="https://avatars.githubusercontent.com/u/10726634?v=4&size=100" width="100px" height="100px" alt="Marcus Aidley"/><br /><sub><b>Marcus Aidley</b></sub></a><br /></td>
      <td align="center" valign="top" width="14.28%"><a href="https://github.com/Simsala91"><img src="https://avatars.githubusercontent.com/u/17149377?v=4&size=100" width="100px" height="100px" alt="Simsala91"/><br /><sub><b>Simsala91</b></sub></a><br /></td>
      <td align="center" valign="top" width="14.28%"><a href="https://github.com/SinTan1729"><img src="https://avatars.githubusercontent.com/u/35728385?v=4&size=100" width="100px" height="100px" alt="Sayantan Santra"/><br /><sub><b>Sayantan Santra</b></sub></a><br /></td>
    </tr>
  </tbody>
</table>

<!-- markdownlint-restore -->
<!-- prettier-ignore-end -->

<!-- ALL-CONTRIBUTORS-LIST:END -->

Add or update contributors with the [All Contributors CLI](https://allcontributors.org/en/cli/usage/).

## Privacy

Ephyra collects nothing. It talks to the Jellyfin servers you add, and to MDBList only if you
switch on external ratings.
[Privacy policy](https://midasvo.nl/ephyra/privacy.html).

## Thanks and license

An ephyra is a young jellyfish, the animal in the Jellyfin logo. The icon and banner were made
for this project: [images/branding/ephyra/](images/branding/ephyra/).

[GPLv3](LICENSE). The Outfit font is used under the
[SIL Open Font License 1.1](core/OUTFIT-LICENSE.txt).
