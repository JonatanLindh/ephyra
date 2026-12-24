# Upstream ledger

Ephyra is a fork of [Findroid](https://github.com/jarnedemeulemeester/findroid) and stays
**0 commits behind** it. This page says what that means and what Ephyra did with each of
Findroid's commits.

## What "0 behind" means

Every Findroid commit is in Ephyra's history. It does not mean Ephyra has Findroid's code.

- **Translations** come in as they are. The strings Ephyra shares with Findroid are translated
  on Findroid's Weblate, and a sync merges those files.
- **Code** does not come in by merging. Ephyra has changed most of Findroid's Kotlin files and
  has moved the code into a different module structure
  ([docs/architecture](architecture/README.md)), so a Findroid change no longer fits as text.
  Each one is read and gets a verdict below. One that is worth having is built again in Ephyra's
  structure, in a pull request of its own.

## Verdicts

| Verdict | Meaning |
|---|---|
| taken | Ephyra has the change as Findroid made it |
| re-implement | Worth having, but it cannot come in as it is; the linked issue will build it in Ephyra's form |
| covered | Ephyra already has the same thing in its own form |
| re-implemented | Built in Ephyra's form; the linked pull request did it |
| skipped | Not taken, with the reason |

Translation commits are not listed: they are always taken.

## Commits

Newest sync first. The ledger starts with the sync of 2026-11-22; what earlier syncs brought is
in the [changelog](../CHANGELOG.md) under **From Findroid**.

### Sync to `8bb218349` (2026-12-24)

Two commits and no translations. Findroid wrote down its scope, which Ephyra does not share in
every point, and moved to Media3 1.11.2.

| Commit | Date | Kind | What it does | Verdict | Where |
|---|---|---|---|---|---|
| [`8bb218349`](https://github.com/jarnedemeulemeester/findroid/commit/8bb218349) | 2026-12-22 | CI/metadata | `docs/scope.md` (what Findroid is and will never be: movies and shows only, official Jellyfin servers only, kept simple), an `AGENTS.md` for coding agents, and a README section that links both | skipped | Findroid's own scope and instructions. Ephyra has its own `AGENTS.md` and docs, and goes further on purpose in places the scope rules out (home videos and music videos, more settings, Google Cast in the proprietary variant) |
| [`c8aa91e51`](https://github.com/jarnedemeulemeester/findroid/commit/c8aa91e51) | 2026-12-22 | dependency | Media3 1.11.2 | re-implement | #1330: Ephyra is on 1.11.1 and its Renovate branch for this errored; a player change, so it goes through the player checklist on both backends (`gradle/libs.versions.toml`) |

### Sync to `e3ef26559` (2026-12-21)

Dependency updates only, and Ephyra's own Renovate had brought every one of them already. The
translations add two languages, Norwegian Bokmål (`nb`) and Esperanto (`eo`), and update Norwegian
Nynorsk and Traditional Chinese. Ephyra's own strings have no `nb` or `eo` translation yet, so
they show in English there.

| Commit | Date | Kind | What it does | Verdict | Where |
|---|---|---|---|---|---|
| [`ce6afca2a`](https://github.com/jarnedemeulemeester/findroid/commit/ce6afca2a) | 2026-12-21 | dependency | Hilt 2.61 | covered | Ephyra's own Renovate had it already (`gradle/libs.versions.toml`) |
| [`ed47d8dfd`](https://github.com/jarnedemeulemeester/findroid/commit/ed47d8dfd) | 2026-12-21 | dependency | `androidx.core` 1.20.0 | covered | Ephyra's own Renovate had it already |
| [`da645cc84`](https://github.com/jarnedemeulemeester/findroid/commit/da645cc84) | 2026-12-21 | dependency | Coil 3.7.0 | covered | Ephyra's own Renovate had it already |
| [`5c2c6243f`](https://github.com/jarnedemeulemeester/findroid/commit/5c2c6243f) | 2026-12-21 | dependency | `androidx.activity` 1.13.1 | covered | Ephyra's own Renovate had it already |
| [`28470d20d`](https://github.com/jarnedemeulemeester/findroid/commit/28470d20d) | 2026-12-20 | dependency | Kotlin 2.5.0, KSP 2.3.16 | covered | Ephyra's own Renovate had both already |
| [`c5cd139e9`](https://github.com/jarnedemeulemeester/findroid/commit/c5cd139e9) | 2026-12-20 | dependency | fastlane 2.243.0 | covered | Ephyra's own Renovate had it already (`Gemfile.lock`) |
| [`ea2c9871b`](https://github.com/jarnedemeulemeester/findroid/commit/ea2c9871b) | 2026-12-20 | dependency | Compose 1.13.1 | covered | Ephyra's own Renovate had it already |
| [`9897ad32d`](https://github.com/jarnedemeulemeester/findroid/commit/9897ad32d) | 2026-12-20 | dependency | Gradle 9.9.4 | covered | Ephyra's wrapper is on 9.9.4 through its own Renovate |

### Sync to `956574081` (2026-12-01)

Findroid 1.2.1. Its mpv fixes build on Ephyra's own call queue (#460), which Findroid took over
in `5365d05b7`.

| Commit | Date | Kind | What it does | Verdict | Where |
|---|---|---|---|---|---|
| [`956574081`](https://github.com/jarnedemeulemeester/findroid/commit/956574081) | 2026-11-30 | dependency | ktfmt Gradle plugin 0.29.0 | re-implemented | #1218: Ephyra moved to plugin 0.29.0 and its formatter together with a reformat of the whole tree (skipped before: it could not run the 0.62 formatter) |
| [`341e1bbe2`](https://github.com/jarnedemeulemeester/findroid/commit/341e1bbe2) | 2026-11-29 | CI/metadata | Version 1.2.1 (code 35) and its store changelog | skipped | Ephyra's version is `EphyraVersion`; Findroid's `APP_NAME` and `APP_CODE` are unused, and the changelog is of a version code Ephyra never ships |
| [`ae8f50547`](https://github.com/jarnedemeulemeester/findroid/commit/ae8f50547) | 2026-11-29 | dependency | fastlane 2.242.0 | covered | Ephyra's own Renovate had it already |
| [`817885987`](https://github.com/jarnedemeulemeester/findroid/commit/817885987) | 2026-11-29 | feature | Logs INFO and up in release builds (a `ReleaseTree` in both apps), asks mpv for info and up there, and stops logging the stream URL | skipped | Ephyra's phone release build plants no log tree, the TV app logs warnings and up, and mpv is asked for warnings only, so a release build logs no stream URL. What a release build should record for a bug report is #961 |
| [`20bf6f536`](https://github.com/jarnedemeulemeester/findroid/commit/20bf6f536) | 2026-11-29 | fix | On the Pixel 11 family mpv decodes with `mediacodec-copy` instead of `mediacodec`: the zero-copy path freezes playback for good when the subtitle track is switched | re-implemented | #1080 (issue #1073): the rule is `MpvDeviceRules` in `player/local/.../engine/mpv/`, plain Kotlin with Findroid's four models; `MpvEngine` reads the manufacturer and model, asks it and logs when it replaced the mode. The setting is not rewritten |
| [`5506667c6`](https://github.com/jarnedemeulemeester/findroid/commit/5506667c6) | 2026-11-29 | fix | Device rules for mpv (`MPVDeviceWorkarounds`); the first one uses `audiotrack` instead of `aaudio` on Samsung, where a seek freezes playback | covered | Ephyra's default audio output is `audiotrack` on every device (#52, `AppPreferences.playerMpvAo`). The rule table itself came with #1080 |
| [`625007894`](https://github.com/jarnedemeulemeester/findroid/commit/625007894) | 2026-11-29 | fix | Keeps the video track selected when the surface goes away: deselecting and reselecting it rebuilt mpv's video chain, which rendered black frames on some devices (gpu-next over ANGLE or Vulkan) | skipped | #1072: the picture never came back black after Home, screen off, rotation, split-screen or picture-in-picture, with gpu-next and gpu, on an OPPO CPH2359 (Mali-G77) and on tablet and TV emulators. No hang was seen on these devices with the current code, which deselects video; none of them renders through ANGLE or Vulkan, so Findroid's case was not reproduced. Ephyra keeps deselecting video (`MPVPlayer.detachVideoSurface`), because keeping it selected hung mpv in #460 |
| [`5365d05b7`](https://github.com/jarnedemeulemeester/findroid/commit/5365d05b7) | 2026-11-29 | fix | Runs every libmpv call on a thread of its own, so a stuck mpv no longer blocks the main thread; sends the playback state once instead of twice | covered | This is Ephyra's own #460 (`MpvCallQueue` in `player/local/.../engine/mpv/`), and the double playback-state callback is fixed there too. Small leftovers (repeat mode, audio attributes, a `println`) are #1074 |
| [`e08ce83af`](https://github.com/jarnedemeulemeester/findroid/commit/e08ce83af) | 2026-11-28 | dependency | Gradle 9.9.3, Android Gradle Plugin 9.5.3 | covered (plugin), skipped (Gradle) | The plugin came with Ephyra's own Renovate (#1066). Gradle 9.9.3 is not in Ephyra yet: a sync does not change the wrapper, and Ephyra's Renovate has the update queued (#196) |
| [`ea2fcf073`](https://github.com/jarnedemeulemeester/findroid/commit/ea2fcf073) | 2026-11-28 | fix | Loads each section of Home on its own, so one failing request no longer leaves Home empty | covered | `HomeViewModel.runLoad` (`modes/film`) loads the rows side by side and each catches its own failure (#251); Home shows an error only when every row failed |
| [`114ab903b`](https://github.com/jarnedemeulemeester/findroid/commit/114ab903b) | 2026-11-22 | fix | Guards mpv's event and surface callbacks against running after `release()` | covered | `MPVPlayer` checks `released` in every posted callback and surface callback, and drops the queued events before `destroy()` (#318) |
| [`b27828df5`](https://github.com/jarnedemeulemeester/findroid/commit/b27828df5) | 2026-11-22 | fix | Opens the Users screen with `navigateOrReuse`, so going between Servers and Users no longer stacks a Users screen each time | re-implemented | #1081 (issue #1071): the same four calls in `app/phone` and `app/tv`'s `NavigationRoot.kt` (`navigateToUsers` of `ServersScreen`, `onSuccess` of `AddServerScreen`). On Ephyra the stack held one extra Users screen, not one per round: "change server" already reused the server list |

### Sync to `cc3423a07` (2026-11-22)

| Commit | Date | Kind | What it does | Verdict | Where |
|---|---|---|---|---|---|
| [`cc3423a07`](https://github.com/jarnedemeulemeester/findroid/commit/cc3423a07) | 2026-11-22 | refactoring | Moves the search bar's state (`SearchBarState`) up to `NavigationRoot` | skipped | Material 3 1.5 does not deprecate the search bar API Ephyra uses, and Ephyra's search bar has fixes of its own (#387, #430, #439). Rebuilding it on `SearchBarState` gains nothing a user sees |
| [`a5e5d1725`](https://github.com/jarnedemeulemeester/findroid/commit/a5e5d1725) | 2026-11-22 | dependency | Compose 1.13.0, Material3 1.5.0 and compile SDK 37.1, with the bottom sheets, the password field and the search bar moved to the new APIs | re-implemented | #857 (issue #843): the versions and compile SDK 37.1, and the three places that no longer compiled. The bottom sheet, password field and search bar APIs upstream moved away from are not deprecated and stay |

### Sync to `c7a8b0b20` (2026-11-22, #831)

| Commit | Date | Kind | What it does | Verdict | Where |
|---|---|---|---|---|---|
| [`ba318d178`](https://github.com/jarnedemeulemeester/findroid/commit/ba318d178) | 2026-11-21 | refactoring | Reformats 115 Kotlin files with trailing commas (a newer ktfmt) | re-implemented | #1218 reformatted Ephyra's whole tree with the same formatter (skipped before, while Ephyra formatted with ktfmt 0.62) |
| [`c83c0d964`](https://github.com/jarnedemeulemeester/findroid/commit/c83c0d964) | 2026-11-21 | dependency | Ruby 4.0.10 | taken | |
| [`2258aa9f0`](https://github.com/jarnedemeulemeester/findroid/commit/2258aa9f0) | 2026-11-21 | dependency | ktfmt Gradle plugin 0.28.0 | re-implemented | #1218 went straight to 0.29.0 with the reformat above |
| [`17ae155b1`](https://github.com/jarnedemeulemeester/findroid/commit/17ae155b1) | 2026-11-21 | dependency | libmpv 1.1.0 | covered | Ephyra builds its own `io.github.midasvo:libmpv`, at 1.5.1 |
| [`bf4236a3c`](https://github.com/jarnedemeulemeester/findroid/commit/bf4236a3c) | 2026-11-20 | dependency | Android Gradle Plugin 9.5.2, lifecycle 2.11.1, navigation3 1.2.2, Gradle 9.9.2 | taken | |
| [`951eb51af`](https://github.com/jarnedemeulemeester/findroid/commit/951eb51af) | 2026-11-16 | dependency | Gradle 9.9.1 | taken | Superseded by 9.9.2 |
| [`3a06420d5`](https://github.com/jarnedemeulemeester/findroid/commit/3a06420d5) | 2026-11-15 | dependency | kotlinx-serialization 1.13.0, KSP 2.3.14 | covered | Ephyra's own Renovate had both already |
| [`c4567ad43`](https://github.com/jarnedemeulemeester/findroid/commit/c4567ad43) | 2026-11-15 | dependency | navigation3 1.2.1 | taken | Superseded by 1.2.2 |
| [`384c6c026`](https://github.com/jarnedemeulemeester/findroid/commit/384c6c026) | 2026-11-15 | dependency | Android Gradle Plugin 9.5.1 | taken | Superseded by 9.5.2 |
