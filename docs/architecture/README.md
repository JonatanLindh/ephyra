# Ports and adapters

The move of Ephyra to a hexagonal (ports and adapters) architecture, with DDD where there are
rules. Tracked in [issue #733](https://github.com/midasvo/ephyra/issues/733).

**Status: built.** Researched and planned on 2026-11-20; ADR 0001 (ports and adapters) built from
2026-11-21 to 2026-11-22 in 37 task issues (#735 to #771); ADR 0002 (further towards hexagonal,
DDD where there are rules) built on 2026-11-22 and 2026-11-23 (#773, #774, #896 to #902); ADR 0003
(use cases for playback and downloads) built in 18 PRs that ended on 2026-12-03 (#970). This
README and `AGENTS.md` describe the code as it is after all three.
Files 1 to 4 describe the app as it was on 2026-11-20, file 5 as it was on 2026-11-22: they are
the record of why, and where they differ from the code, the code is right.

| Document | Contents |
|---|---|
| [1-inventory.md](1-inventory.md) | 2026-11-20: every place the Jellyfin SDK crossed a module boundary, what the repository exposed, how playback, setup, downloads and Cast were tied to Jellyfin |
| [2-enforcement-and-tests.md](2-enforcement-and-tests.md) | How the build enforces the boundaries (Gradle and Konsist, with the Konsist/ArchUnit comparison), the contract test suites, and the test gaps that made a phase risky |
| [3-target.md](3-target.md) | The target of ADR 0001: module layout and port signatures. Historical: ADR 0002 changed it (its status section says where) |
| [4-migration.md](4-migration.md) | The phases of ADR 0001, what each one cost an upstream sync, and the options that were rejected |
| [adr/0001-ports-and-adapters.md](adr/0001-ports-and-adapters.md) | The decision on ports and adapters, D1 to D5 |
| [5-hexagonal-ddd.md](5-hexagonal-ddd.md) | 2026-11-22: what was not hexagonal yet, where DDD pays, the tasks T1 to T10 |
| [adr/0002-hexagonal-ddd.md](adr/0002-hexagonal-ddd.md) | The decision on that, with the owner's answers (it replaces D1 and D2) |
| [adr/0003-playback-and-download-use-cases.md](adr/0003-playback-and-download-use-cases.md) | 2026-11-25, built by 2026-12-03 (#970): which flows of playback and downloads become rules in `domain` or services in `application`, the download state machine, and the order of the PRs |

## Why

1. All development here is done by AI agents. Boundaries the build enforces let an agent work on
   one adapter with little context, get fast feedback from pure Kotlin tests, and make it
   impossible to leak a type across a layer.
2. Emby support is wanted later, as a second server adapter next to Jellyfin. The Jellyfin Kotlin
   SDK does not work against Emby, so nothing outside the Jellyfin adapter may depend on SDK
   types.
3. ExoPlayer and mpv are already two implementations of one idea. That boundary should be
   explicit.

## What was built

```
app/phone, app/tv   (composition root, screens)
   │
   ├─► modes/film, setup, settings, player/*, core, downloads ─► application ─► domain
   │                                                                  ▲
   ├─► data  (Room: the stores, the downloaded files) ─────────────────┘
   ├─► server/jellyfin  (the server ports, the only module with the SDK) ───► application, domain
   ├─► ratings/mdblist  (the ratings ports: MDBList over HTTP, a file cache) ─► application, domain
   └─► device  (the device ports: codecs, networks, permissions) ───────────────► application, domain
```

- `domain` (pure Kotlin): the models without the `Findroid` prefix (`Item`, `Movie`, `ItemSource`,
  `Library`, …), the ids as value classes (`ItemId`, `UserId`, `ServerId`, `MediaSourceId`), the
  server ports (`MediaServer` with `ServerSession`, the catalog by role as `ItemPort`, `ItemListPort`,
  `ItemExtrasPort` and `ServerInfoPort` (#967), `UserDataPort`, `PlaybackPort`;
  `ServerConnector`, `UserDataSyncPort`), `ActiveServer`, `ServerCapabilities`, and the two domain
  models with rules: `PlayState` (marks, stops, the sync's merge) and `DownloadState`. `Ticks` for
  the unit conversions.
- `application` (pure Kotlin): the repository's roles (#967: `CurrentAccount`, `ItemCatalog`, `ItemLists`, `ItemExtras`, `UserDataUpdates`, `SeriesTrackPreferences`, `PlaybackMedia`, `PlaybackReports`) and, since #966, their implementation `MediaRepositoryImpl`, which composes the server in use with the store roles (stored fallback, local sources, write then report; Hilt binds each role to its one instance in `MediaRepositoryModule` in `core`), the event flows, and the store ports
  of the server store (`StoredServers`, `ServerAddresses`, `StoredUsers`, `UserLocks`, keyed by `ServerId` and `UserId`), of the download store (`DownloadList`, `DownloadedItemRows`, `DownloadSources`, `DownloadMediaStreams`, `DownloadSegmentsAndTrickplay`, `DownloadUserData`, `QueuedDownloads`, and since #966 the stored fallback's reads `StoredItems`, `StoredItemSources`, `StoredItemLists`: source rows by `ServerId`, user queries by `AccountKey(serverId, userId)`), `StoredTrackPreferences`, `DownloadedFiles` (the downloaded images and trickplay sheets) and `PendingUserDataStore` (by `AccountKey`),
  and the settings the adapters read (#918), which `core` implements over `AppPreferences`.
  Since #969 also the settings the view models read, per area in `application/.../application/settings/port/`
  (`PlayerSettings`, `StillWatchingSettings`, `MediaSegmentSettings`, `InterfaceSettings`,
  `DetailPageSettings`, `HomeSettings`, `LibrarySettings`, `SignedInUser`) and
  `CurrentServerSelection` (the current server to follow or pick), implemented in the same
  `AppPreferencesPorts.kt`. Only the view models of `settings` take `AppPreferences` (R23).
- `data`: Room, the three `Room*Store` behind the store ports, and `DownloadedFilesOnDisk` (the
  downloaded images and trickplay sheets). The repository was here until #966 moved it to
  `application`; no adapter names a port of another adapter (R22).
- `server/jellyfin`: the SDK, `JellyfinApi`, the mappers, the port implementations, the device
  profiles. `CurrentMediaServer` in `core` picks the adapter by the active server's type.
- `ratings/mdblist` (#331): the external ratings of the movie and show pages from MDBList, behind
  the ports `RatingsProvider` and `RatingsCache` of `application`. When to ask (the cache's
  lifetimes, the back-offs, a rejected key) is `ExternalRatingsService` in `application`.
- `device` (#965): the adapters that ask Android about the device: `DeviceCodecProbe` (the
  decoders and the display, behind `DeviceCodecs` of `domain`, which the device profiles are built
  from) and `NetworkConnectivityImpl` (behind `NetworkConnectivity` of `application`), bound in its
  `DeviceModule`. They were in `data` and `core`; `data` is Room and nothing else since (R20).
  Since #998 also `NetworkSignalsImpl` (behind `NetworkSignals`: is there a network, and a value
  when the default one changes or one with internet comes back; for `ServerReachability` and the
  player's wait for the network) and `RuntimePermissionsImpl` (behind `RuntimePermissions`: a
  permission's state and the system's name for its group, by id; for the setup's permission screen
  and `LocalNetworkAccessImpl`). Outside `device` only the apps ask Android about either (R28).
  Since #969 also `StorageVolumesImpl` (behind `StorageVolumes`: the storage the downloads are
  on, and its free space, for the Downloads screen).
- `http` (#964): `MediaHttpClient`, the API's OkHttp client, which `server/jellyfin` provides and
  `player/local` takes. ExoPlayer streams the media over it. mpv downloads external subtitle files
  with it, but gets the media's address and opens that with its own network code, so a problem
  with an mpv video stream is not in this client. It is a module of its own because no port may
  name a library type (R19).
- `downloads`: the download engine and queue, out of `core` and only linked by `app/phone` (`core` and `modes/film` use `DownloadQueuePort`, `DownloadDeleter`, and `SmartDownloadChecker` in `application`; `app/tv` binds no-ops, #1048).
- `player/local`: ExoPlayer and mpv behind `PlayerEngine`; playback logic in
  `player/local/.../domain/` (`PlaylistManager`, …). The playback reports are a service of
  `application` since step 13 of #970 (`PlaybackReporter`), and `ResolvePlayback` a use case
  there since step 15, the track choice since step 16 and the play queue (`PlayQueue`) since
  step 17.
- `testing`: `FakeMediaServer`, `FakeServerConnector` and the contract suites the Jellyfin adapter
  passes and an Emby adapter must pass.

The decisions: D3 (the device profile is the adapter's) and D4 (Konsist) stand, D5 was how phase
5 was tested; D1 (ids) and D2 (the repository's name) were replaced by ADR 0002, which made the
ids opaque and renamed the repository and the models at once.

## Packages

Since #971 the packages of `domain` and `application` are `<layer>.<area>.<kind>`: a model, a rule
or a port of `domain`, a port or a service of `application`, per area of the glossary (`catalog`,
`userdata`, `playback`, `downloads`, `server`, …). R29 checks it. The tables are in the
[architecture guide](../areas/architecture.md#packages-of-domain-and-application).

## The rules

`./gradlew :architecture:test` (part of `testDebugUnitTest`) runs them over the source tree. When
one fails, fix the code. `architecture/baseline/` has two allowlists, not debt: `uuid-imports.txt`
(files that may name `java.util.UUID`, for a random value the app makes itself; empty since #918)
and `player-media3.txt` (R27: the media session's service, whose class name the manifest holds).
The others are exceptions with an issue each: `pure-kotlin-*.txt` (R19) and
`room-adapter-imports.txt` (R20), both empty since #968, and `wide-ports.txt` (R21), empty since the third PR of #967 split
the server's catalog port. A line is added only with its reason,
given in the PR.

| Rule | Says |
|---|---|
| R1, R2 | No production file outside `server/jellyfin` mentions the SDK or imports `JellyfinApi` |
| R3 | Only `server/jellyfin` declares the SDK dependency |
| R4 | No production file outside `data` imports `ServerDatabaseDao` |
| R5 | `domain` and `application` import nothing from Android, the SDK, Room (or `data`) |
| R6 | The engine packages of `player/local` use neither each other nor are used by shared code |
| R7 | Only the apps depend on `server/jellyfin` |
| R8 | `testing` is only a test dependency |
| R9 | Only the apps depend on `data`, on `ratings/mdblist` and on `device` |
| R10 | No `java.util.UUID` outside the adapter (an allowlist), and no server or source id typed as `String` (no exceptions) |
| R11 | No production type is named `Findroid*`, and none `Jellyfin*` outside the adapter |
| R12 | Only `Ticks` declares tick constants and converts ticks by a literal |
| R13 | Only `DownloadState` (`DownloadFiles`) names the partial download suffix |
| R14 | The play state rules are declared in `domain` alone; `data` and the sync compare no dates |
| R15 | `downloads` depends on no adapter, not on `core` and not on an app, and nothing else names its engine's implementation |
| R16 | The server in use is written as one `ActiveServer` value, in one place |
| R17 | `data`, `server/jellyfin`, `ratings/mdblist`, `device` and `downloads` read no `AppPreferences`: their settings come through ports of `application` |
| R18 | No adapter (`data`, `server/jellyfin`, `ratings/mdblist`, `device`) depends on a feature module |
| R19 | `domain` and `application` import only Kotlin, kotlinx, the JDK and their own code, and declare no library but kotlinx (an allowlist, empty since #968 moved the library pagers to `modes/film`) |
| R20 | `data` is Room and nothing else: of Android it imports only Room, SQLite and `android.content.Context` (an allowlist, empty since #968) |
| R21 | No port (an interface in `domain/.../domain/<area>/port/` or in `application`) declares more than fifteen functions and properties, inherited ones included (#967: a wide port is split into roles) |
| R22 | No file of an adapter (`data`, `server/jellyfin`, `ratings/mdblist`, `device`) names a port another adapter implements: what uses two adapters is in `application` (#966; no exceptions since #1012) |
| R23 | No view model outside `settings` names `AppPreferences` or takes a `Context` (`Context`, `Application`, `@ApplicationContext`, `AndroidViewModel`): settings come through the ports of `application`, and what a `Context` was for through a port of its own (#969; no exceptions) |
| R24 | The largest files of playback and downloads (`PlayerViewModel`, `CastPlayerControllerImpl`, `CastViewModel`, `DownloaderImpl`, `DownloadQueue` and the queue's Android side, `DownloadQueueAndroid.kt`) stay under the line ceilings in `architecture/size-ceilings.txt`: a list of ceilings, not a baseline, lowered by the PRs of ADR 0003 (#970) |
| R25 | Only the reports service, `PlaybackReporter` in `application`, calls the report operations (`postPlaybackStart`, `postPlaybackProgress`, `postPlaybackStop`), and only `MediaRepositoryImpl` and the server adapter call those of the playback port (`reportStart`, `reportProgress`, `reportStopped`). Cast sends what its own decider returns through the service (step 14 of #970; no exceptions) |
| R26 | No production file of `domain` names `Dispatchers` or reads a clock (`System.currentTimeMillis`, `System.nanoTime`, the `now()` of the `java.time` types, `Clock.system…`, `TimeSource.Monotonic`); `application` names them only as the default of a constructor parameter. `delay` is fine (#1104; no exceptions) |
| R27 | No production file of `player/local` outside the packages `engine`, `mapping`, `presentation` and `di` names media3: the player's rules take our own types, and `mapping` turns media3's values into them (step 18 of #970; an allowlist for the media session) |
| R28 | No production file outside `device` and the apps names `ConnectivityManager` (or its `Compat`), `checkSelfPermission`, `checkCallingOrSelfPermission`, `checkPermission` or `getGroupOfPlatformPermission`: the rest takes `NetworkConnectivity`, `NetworkSignals` or `RuntimePermissions` (#998; no exceptions) |
| R29 | A file of `domain` or `application` is in the package and the folder of its layer, area and kind: `dev.jdtech.jellyfin.<layer>.<area>.<kind>` (#971; no exceptions) |

## Not done

- Renaming the packages (`dev.jdtech.jellyfin` → something of Ephyra's own): a possible
  follow-up, not a task (ADR 0002, Q2). It would lose queued WorkManager work and saved
  navigation state on update unless handled.
- Emby itself. The notes on #733 of 2026-11-22 for the first Emby task, as they stand now:
  - `ServerSession`, `MediaHttpClient` and `DeviceReportSource` are still bound once, to Jellyfin
    (`JellyfinServerModule`); `MediaServer`, `ServerConnector` and the sync ports are maps keyed by
    `ServerType`. The split switch is fixed (#899, R16).
  - Downloads of a server whose type this build does not know could not be listed or played in
    the emulator check of #835; `UnsupportedMediaServer` says they open from Room. Not checked
    again since: decide when Emby starts whether they should stay playable.
- The refactoring turned up three bugs outside its scope, filed as issues and fixed since: #907
  (an unplayed mark during a profile switch could clear the other user's last-played date), #909
  (playback reports did not name the chosen version), #912 (a download cut off by an unreachable
  server did not resume when it returned).
