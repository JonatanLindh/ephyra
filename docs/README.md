# Docs

What is in this folder, and whether it is still kept up to date. The
[development site](https://midasvo.nl/ephyra/dev/) is built from these files: the pages under
"Start here" and "Architecture", the decision records, the visual identity and the history files
of the architecture. `devsite/scripts/sync-docs.mjs` has the list; the rest is read here.

## Start here

Kept current, and checked against the tree on every pull request (`check-docs.py`).

| Doc | For |
|---|---|
| [get-started.md](get-started.md) | From an empty machine to the app on an emulator: what to install, `scripts/doctor.sh`, the first build, the test server, an emulator |
| [areas.yaml](areas.yaml) | The map: one entry per area of the app, with its keywords, the paths to open first, its docs, its rules and a fast test command |
| [areas/](areas) | A guide per area: where the code is, the ports, the rules, how to test it and what went wrong before. Sixteen of the nineteen areas have one |
| [testing.md](testing.md) | The kinds of test, which one a change needs, what is checked by hand, and the commands |
| [dev-environment.md](dev-environment.md) | The throwaway Jellyfin test server, its media and users, and the emulators |
| [track-test-series.md](track-test-series.md) | Generated test series for track selection and subtitle styling |
| [mpv-checklist.md](mpv-checklist.md) | The checks to run on both player backends for every player PR |

## Architecture

| Doc | For |
|---|---|
| [architecture/README.md](architecture/README.md) | The module layout, the ports and stores, the architecture rules R1 to R29, and what is not done |
| [architecture/modules.md](architecture/modules.md) | Every module, what it is and what it depends on. Generated from the build files |
| [architecture/rules.md](architecture/rules.md) | The rules with the test that enforces each. Generated from the Konsist tests |
| [architecture/adr/](architecture/adr) | The architecture decisions: ports and adapters, hexagonal with DDD, the use cases of playback and downloads, and (proposed) a download that names its version |
| [architecture/model/](architecture/model) | The LikeC4 model behind the [interactive view](https://midasvo.nl/ephyra/dev/architecture/model/) |
| [tv-research/adr/](tv-research/adr) | The eight architecture decisions for the TV app |

## Design and product

Kept current. Follow these when you work on the matching part of the app.

| Doc | For |
|---|---|
| [identity/VISION.md](identity/VISION.md) | The visual identity: palette, type, shape, motion and glow rules |
| [tablet/4-design.md](tablet/4-design.md) | How each phone screen behaves at tablet and wider widths |
| [tablet/6-test-matrix.md](tablet/6-test-matrix.md) | The five test sizes, the AVD script and the acceptance checklist |
| [features.yaml](features.yaml) | One entry per feature Ephyra adds to Findroid, and which apps have it. The user guide and the README's chart are drawn from it |
| [performance.md](performance.md) | The baseline profile, the benchmark and what to record in a performance PR |
| [screenshots.md](screenshots.md) | How the README, website and Play listing screenshots are made |

## Releases, stores and Findroid

| Doc | For |
|---|---|
| [upstream-sync.md](upstream-sync.md) | Syncing with Findroid, releasing and publishing a beta |
| [upstream-ledger.md](upstream-ledger.md) | Every Findroid commit since the sync of 2026-11-22 with what Ephyra did with it and why |
| [play-store.md](play-store.md) | Signing, uploading and the listing on Google Play |
| [amazon-appstore.md](amazon-appstore.md) | The plan for the Amazon Appstore: which Fire devices, signing and the release checks |
| [amazon-appstore-submission.md](amazon-appstore-submission.md) | The listing text and the fields for the first Amazon submission |

## Open questions

| Doc | For |
|---|---|
| [open-decisions.md](open-decisions.md) | The two product questions from the code audit of 2026-07-23 that nobody has decided yet. Kept current: a decided one is removed |

## Records

Written at one moment and not kept up to date. Where one differs from the code, the code is right.

| Doc | What it records |
|---|---|
| [audit/](audit/README.md) | The quality audit of November 2026 on v2.4.0: a checklist of 423 feature rows per form factor, the static checks, the Android versions and the upgrade path, with the ranked list of issues it filed. All of those are closed |

Research from before the work was done. Each folder's README says what came of it.

| Folder | Question | Outcome |
|---|---|---|
| [tv-research/](tv-research/README.md) | How to turn `app/tv` into a first-class Android TV client | Built, #121 |
| [tablet/](tablet/README.md) | How to make the phone app a first-class tablet client | Built, in v2.2.0 |
| [mpv-research/](mpv-research/README.md) | How healthy the mpv backend is | Follow-up issues and the mpv checklist, #284 |
| [architecture/](architecture/README.md) | How to move to ports and adapters, so a second server type and the two player engines sit behind boundaries the build enforces; then further towards hexagonal with DDD where there are rules | Built, #733 (ADR 0001, files 1 to 4), ADR 0002 (file 5) and ADR 0003 (#970) |

## Images

`player/` holds the screenshots shown in the pull requests for the sleep timer and the up next
card; no document uses them. `profiles/` holds the ones for the profile PIN, which the
[profiles guide](areas/profiles.md) points at as the reference for phone and TV. The pull
requests themselves link to the copy on their own branch, so those images disappear when the
branch is deleted.
