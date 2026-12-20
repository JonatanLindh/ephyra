# Playback reporting

Status: works on phone, TV and Cast; no open bugs known.

## Start here

- The local player's reports come from `PlaybackReporter`, a service of `application` (`application/.../application/playback/service/`, step 13 of #970), which `PlayerViewModel` gets from Hilt (`PlaybackReporterModule` in `player/local/.../di/`) and tells what happened. It takes each stream as a `ReportedStream` of its own, which the view model makes from the `PlayerItem` (`toReportedStream`, `player/local/.../presentation/ReportedStreams.kt`), and logs through `AppLog`, the log port of `application` (Timber in `core`, `TimberAppLog`). `PlaybackStartGate` (a rule in `domain/.../domain/playback/rule/`, ADR 0003) holds a start until the item has loaded; `playbackStopReport`, in the same package since step 10, decides which stop is owed. What the server was told plays is a `PlayingSnapshot` (`domain/.../domain/playback/model/`), whose duration is `null` until the player knows it. The service keeps it with the start report's `Job` as a `ReportedItem`: the job is the service's state, not a fact of `domain`.
- The chain: `PlaybackReporter` to `PlaybackReports.postPlaybackStart/Progress/Stop` (`MediaRepositoryImpl`) to `PlaybackPort.reportStart/Progress/Stopped` with a `PlaybackReport` to `JellyfinPlayback`, which builds the SDK's `PlaybackStartInfo`, `PlaybackProgressInfo` and `PlaybackStopInfo`.
- What plays per item is `PlaySessions` (`domain/.../domain/playback/rule/PlaySessions.kt`): the play session and the version as one `PlayingStream` (#909), and the play method (Transcode with the transcode's session, else DirectPlay without one). The way through the layers: the `PlayerItem` → `ReportedStream` → `PlaybackReporter.onStreamQueued` → `PlaybackReports.setPlaySession` → `PlaySessions` → `MediaRepositoryImpl.postPlayback*` builds the `PlaybackReport` → `JellyfinPlayback`.
- Cast decides its own reports in `CastPlaybackReporter` (proprietary flavour): its own gate (the receiver plays the current item, no load pending), its own interval, and the stop's percentage from `playbackStopReport` with `clampPercentage = true`. `CastPlayerControllerImpl` sends what it decided through the same `PlaybackReporter` (`sendDecidedStart`, `sendDecidedProgress`, `sendDecidedStop`, step 14 of #970). TV's `TvProgressReports` is only a loop that asks the view model for a progress report.
- One sender (R25): only `PlaybackReporter` calls `postPlaybackStart`, `postPlaybackProgress` and `postPlaybackStop`, and only `MediaRepositoryImpl` (and the adapter) calls `PlaybackPort.reportStart/Progress/Stopped`. The sync of a downloaded item's stop (`SyncWorker`, `UserDataSyncPort.reportStopped`, #584) is a port of its own and outside the rule.
- Rules: R1, R2 (no SDK outside the adapter), R12 (`Ticks`), R14 (`PlayStop` and `PlayState`), R6 (no engine package), R25 (one sender), and for the service in `application` R10, R19 and R26.
- Test fast: `./gradlew :application:test --tests '*PlaybackReporter*'` (no Android) and `./gradlew :domain:test --tests '*PlaybackStartGate*' --tests '*PlaybackStopReport*'`; request bodies: `./gradlew :server:jellyfin:testDebugUnitTest --tests '*PlaybackReportRequestTest'`.

## What it does

While an item plays, the app tells the server three things, so its dashboard, "now playing", resume position and played state follow.

- **Start** (`POST /Sessions/Playing`): once per item, after the player has loaded it (#601), with the position (#868).
- **Progress** (`.../Progress`): every 5 s while playing, and at once on pause and resume (#674). One at a time; a newer one replaces a waiting one.
- **Stop** (`.../Stopped`): when the item is left (next, previous, end, close). It carries the play session, so the server ends a transcode at once.

The reports keep two orders. Between items: the previous item's stop must reach the server before the next item's start, or it can clear the session's now-playing item; `stopJob?.join()` in `PlayerViewModel.onMediaItemTransition` holds the start until then. Within one item: a stop waits up to 5 s for its own start (`START_REPORT_WAIT_MS`), and progress waits for the start.

Progress and stop also write user data through `reportUserData`: a downloaded item gets its position and a `toBeSynced` mark ([user-data](user-data.md)). The start writes nothing locally.

With the server away, `PlaybackReporter` catches and logs each failure; playback goes on. A download's progress and stop are kept in its row and sent by `SyncWorker`, which also ends a play session the server still shows for this device (#584). A streamed item has no row: a lost report is lost.

## Where the code is

| Path | What |
|---|---|
| [`application/.../playback/service/PlaybackReporter.kt`](../../application/src/main/kotlin/dev/jdtech/jellyfin/application/playback/service/PlaybackReporter.kt) | `onItemTransition`, `onTransitionHandled`, `onStreamReplaced`, `sendPlaybackStart`, `reportStopped`, `reportProgress`; `ReportedItem`, `ItemTransition`; Cast's `sendDecidedStart`, `sendDecidedProgress`, `sendDecidedStop` |
| [`application/.../playback/service/ReportedStream.kt`](../../application/src/main/kotlin/dev/jdtech/jellyfin/application/playback/service/ReportedStream.kt), [`player/local/.../presentation/ReportedStreams.kt`](../../player/local/src/main/java/dev/jdtech/jellyfin/player/local/presentation/ReportedStreams.kt) | The stream the service takes, and the mapping from `PlayerItem` |
| [`player/local/.../di/PlaybackReporterModule.kt`](../../player/local/src/main/java/dev/jdtech/jellyfin/player/local/di/PlaybackReporterModule.kt) | One service per player, with the application's scope, `Dispatchers.IO` and the log |
| [`domain/.../playback/rule/PlaybackStartGate.kt`](../../domain/src/main/kotlin/dev/jdtech/jellyfin/domain/playback/rule/PlaybackStartGate.kt), [`domain/.../playback/rule/PlaybackStopReport.kt`](../../domain/src/main/kotlin/dev/jdtech/jellyfin/domain/playback/rule/PlaybackStopReport.kt) | The start gate; which stop is owed, with Cast's clamp of the percentage as an input |
| [`player/local/.../presentation/PlayerViewModel.kt`](../../player/local/src/main/java/dev/jdtech/jellyfin/player/local/presentation/PlayerViewModel.kt) | `onMediaItemTransition`, `swapInQueue` (the reload once a switch of `StreamSwitches`, in `application` since step 18 of #970, has its streams; on mpv it tells `PlaybackReporter.onStreamReplaced`), `updatePlaybackProgress`, `reportedPlayer` |
| [`application/.../application/playback/port/PlaybackReports.kt`](../../application/src/main/kotlin/dev/jdtech/jellyfin/application/playback/port/PlaybackReports.kt) | `postPlaybackStart`, `postPlaybackProgress`, `postPlaybackStop`, `setPlaySession` |
| [`application/.../application/catalog/service/MediaRepositoryImpl.kt`](../../application/src/main/kotlin/dev/jdtech/jellyfin/application/catalog/service/MediaRepositoryImpl.kt) | Builds each `PlaybackReport`; progress and stop through `reportUserData` |
| [`domain/.../domain/playback/rule/PlaySessions.kt`](../../domain/src/main/kotlin/dev/jdtech/jellyfin/domain/playback/rule/PlaySessions.kt) | The transcode session per item; `playReport` |
| [`domain/.../domain/playback/port/PlaybackPort.kt`](../../domain/src/main/kotlin/dev/jdtech/jellyfin/domain/playback/port/PlaybackPort.kt) | `PlaybackReport` and the three report calls |
| [`server/jellyfin/.../JellyfinPlayback.kt`](../../server/jellyfin/src/main/java/dev/jdtech/jellyfin/server/jellyfin/JellyfinPlayback.kt) | The request bodies; `playMethod()` |
| [`application/.../application/playback/service/PlaybackEvents.kt`](../../application/src/main/kotlin/dev/jdtech/jellyfin/application/playback/service/PlaybackEvents.kt) | Tells screens an item was reported, so they reload |
| [`app/tv/.../ce/presentation/player/TvProgressReports.kt`](../../app/tv/src/main/java/dev/jdtech/jellyfin/ce/presentation/player/TvProgressReports.kt) | TV: the 5 s loop with a 1 s guard, used in `TvPlayerScreen.kt` |
| [`player/cast/src/proprietary/.../CastPlaybackReporter.kt`](../../player/cast/src/proprietary/java/dev/jdtech/jellyfin/player/cast/CastPlaybackReporter.kt) | Cast: which reports a receiver's state owes, its stop from `playbackStopReport`; `CastPlayerControllerImpl.kt` sends them through `PlaybackReporter`. The "item ran out, position 0 for a moment" rule is `CastPositions.ranOut` in `src/main`, which the segment skip reads too (#851) |

On the phone the progress loop is in `PlayerActivity.kt` and a report on pause in `BasePlayerActivity.kt`. Both call `PlayerViewModel.updatePlaybackProgress`, as TV does.

## Rules

- **R1, R2**: SDK types stay in `server/jellyfin`; everything else uses `PlaybackReport`.
- **R12**: positions go through `Ticks`. **R14**: what a stop writes locally is `PlayStop` and `PlayState`. **R6**: `PlaybackReporter` reads the player through `ReportedPlayer`. **R19**: it is in `application`, so it names no media3 type, no `PlayerItem` and no Timber. **R26**: it takes its dispatcher; its waits (`START_REPORT_WAIT_MS`) are `withTimeoutOrNull`, so the tests run them in virtual time. **R10**: ids are `ItemId` and `MediaSourceId`. **R25**: only `PlaybackReporter` calls the three report operations of `PlaybackReports`, and only `MediaRepositoryImpl` those of `PlaybackPort`; a new sender goes through the service (`ReportSenderTest`).
- A report runs in `reportScope` (the application's), not the ViewModel's: the stop must outlive the player.
- **The previous item's stop goes before the next item's start.** `PlaybackReporter.sendPlaybackStart` waits for the stops still in flight (`stopsInFlight`) before it records and sends a start, whichever way the start comes: a transition, a ready state, a quality switch (a second transition on ExoPlayer, `onStreamReplaced` on mpv). A transition that a newer one overtook while it waited sends nothing (`ItemTransition`). Before #890 the order was kept only by `stopJob?.join()` in `PlayerViewModel.onMediaItemTransition`, and a switch went around it.
- `PlayerInvariantsTest` reads the source of `onMediaItemTransition` with a regex and expects `playbackReporter.onTransitionHandled(` in it: change that signature or call and the test fails; look there first. It also reads `PlaybackReporter.kt` in `application` (`moduleSource`), for the gate, `onItemReady` and the progress report's checks of `playingItem?.startJob`.

## How to test it

```bash
./gradlew :application:test --tests '*PlaybackReporter*'
./gradlew :domain:test --tests '*PlaybackStopReport*'
./gradlew :domain:test --tests '*PlaybackStartGate*' --tests '*ReportedPause*'
./gradlew :server:jellyfin:testDebugUnitTest --tests '*PlaybackReportRequestTest'
./gradlew :domain:test :application:test :architecture:test        # PlaySessionsTest, R1, R2, R12, R14
./gradlew :app:tv:testLibreDebugUnitTest --tests '*TvProgressReports*'
./gradlew :player:cast:testProprietaryDebugUnitTest --tests '*CastPlaybackReporterTest*' --tests '*CastReportSendingTest*'
```

Which test pins what: `PlaybackReportRequestTest` (`server/jellyfin`, Robolectric with a stand-in server) the JSON bodies; `PlaybackReporterTest` the order and timing, in virtual time; `PlaySessionsTest` what is stored per item; `PlayerInvariantsTest` the calls in `onMediaItemTransition`; `CastPlaybackReporterTest` which reports Cast owes, and `CastReportSendingTest` what the server gets for each of them.

On a device: the test server (`test-server` skill, `docs/dev-environment.md`). What the server was told is in `GET /Sessions`: `NowPlayingItem`, `PlayState.MediaSourceId`, `PlayState.PlayMethod`, `PlayState.PositionTicks`. Call it with a DeviceId of your own in the `Authorization` header (`tools/test-server/jf.py` has the login and call helpers and its own DeviceId); a DeviceId the app uses signs the app out. The dashboard's activity log says only that something is playing: no version, no method.

- Versions Movie: pick a version, play, read the session (#909).
- Plain Movie: start, pause, resume, leave: one start, progress, one stop at the right position.
- A quality switch on both ExoPlayer and mpv: one new start after each switch (#870).
- Next while the server holds the stop (#890). The steps: cap the quality, play an episode, press Next (the proxy now holds that episode's stop), switch the next episode to Original quality while the stop is held, and let the stop through. The next episode must then have exactly one start, after the stop, with the switched stream's `PlayMethod` (DirectPlay). In a unit test: a fake whose `postPlaybackStop` suspends until the test releases it (`PlaybackReporterTest`), switch during the wait, count the starts and their play method. On a device: a proxy that holds `POST /Sessions/Playing/Stopped`: `tools/test-server/forward.py <port> 8096 --hold POST /Sessions/Playing/Stopped --log` (press Enter or create the `--release-file` to let it through; `--log` numbers each request and logs when the forwarder passed it on (close to, not proof of, the server's order across connections) and the first 1000 bytes of its body), with the app's address pointed at it (in the app's database, as root: `update serverAddresses set address='<proxy>' where address='<old>'`, and set it back after the test; without the `where` every saved server moves). Two traps for a proxy of your own on Windows: `SO_REUSEADDR` binds silently to a port another process already uses (`forward.py` uses `SO_EXCLUSIVEADDRUSE` there and refuses a busy port); and a hard close of the client socket at the server's EOF gives mpv "Connection reset by peer" on `master.m3u8` (ExoPlayer copes): half-close instead (`shutdown(SHUT_WR)`, which `forward.py` does since [#941](https://github.com/midasvo/ephyra/issues/941)). Have the proxy log every `/Sessions/Playing` request in order with its body, and count the starts and read each one's `PlayMethod` there: `GET /Sessions` shows only the current state, which the next progress report changes.
- A quality cap set during a test stays in the preferences (`pref_player_max_bitrate`): the next test then starts transcoded. Reset it to Auto first, or set a cap on purpose before a #890 test, so that the switch to Original changes the play method.
- Leave while the item loads: no start, progress or stop for it.

## Before a PR

```bash
./gradlew ktfmtCheck
./gradlew :domain:test :application:test :architecture:test
./gradlew :player:local:testDebugUnitTest :server:jellyfin:testDebugUnitTest :data:testDebugUnitTest   # PlayerInvariantsTest
```

Anything under `player/local` runs `docs/mpv-checklist.md` on both backends ([player](player.md)). A change to `PlaybackReport` changes the pinned bodies in `PlaybackReportRequestTest`. A change in `player/cast` compiles in both flavours and needs a real receiver for anything about a receiver.

## Decisions and history

- [#461](https://github.com/midasvo/ephyra/issues/461), [#601](https://github.com/midasvo/ephyra/issues/601): a stop is owed once the start was sent; the start waits for the item to load.
- [#599](https://github.com/midasvo/ephyra/issues/599), [#728](https://github.com/midasvo/ephyra/issues/728): Transcode only with its session; the session follows the stream that plays.
- [#674](https://github.com/midasvo/ephyra/issues/674): pause and resume at once, in order. [#868](https://github.com/midasvo/ephyra/issues/868): the start carries the position.
- [#757](https://github.com/midasvo/ephyra/issues/757), [#765](https://github.com/midasvo/ephyra/issues/765): `PlaybackPort`; `PlaybackReporter` out of `PlayerViewModel`.
- [#970](https://github.com/midasvo/ephyra/issues/970), step 13 of [ADR 0003](../architecture/adr/0003-playback-and-download-use-cases.md): `PlaybackReporter` a service of `application`, with `ReportedStream` and `AppLog`; the start's `Job` left `PlayingSnapshot` for the service's `ReportedItem`. Cast keeps `CastPlaybackReporter` and its own three report calls until step 14.
- #970, step 14: Cast's stop takes its percentage from `playbackStopReport` (the clamp to 0..100 an input), and its three report calls go through `PlaybackReporter`; Cast keeps its own gate. Rule R25 since.
- [#870](https://github.com/midasvo/ephyra/issues/870) / [#889](https://github.com/midasvo/ephyra/pull/889): a quality switch on mpv reports its new stream (`onStreamReplaced`).
- [#846](https://github.com/midasvo/ephyra/issues/846): leaving without a stop still lets screens reload.

## Pitfalls

- **An item's stop does not release its queued download (#1143).** `PlaybackEvents.onStopped` announces the report, while `onPlaying` tracks the current item. The local player also accumulates download ids in `queuedDownloadIds` until `onPlaying(null)` on release, so a stop triggered by Previous cannot let Smart Downloads remove Next. Queue replacements keep outgoing files protected even if engine installation fails; see [downloads](downloads.md#pitfalls).
- **The reports name the version (#909).** `setPlaySession` records the version of the stream that is loaded with its play session, as one `PlayingStream` per item in `PlaySessions` (`domain/.../domain/playback/rule/PlaySessions.kt`), and every report sends it as `MediaSourceId`. A report reads the session and the version from that one value. Without it the server shows the item's first version. `PlaySessions` is keyed by item id: the last stream loaded for an item is the one named.
- **A start goes out after the previous item's stop, once (#890).** `onMediaItemTransition` takes the item before it waits for the previous item's stop. A quality or audio switch in that wait (ExoPlayer: a second transition; mpv: `onStreamReplaced`) used to send the new stream's start ahead of the stop, and the waiting transition a second start after it. Now `PlaybackReporter` numbers the transitions (`ItemTransition`): one handled after a newer one sends nothing. And `sendPlaybackStart` waits for the stops still being sent (`stopsInFlight`), whichever way the start comes. A new way into `sendPlaybackStart` keeps both.
- **A reload that keeps the stream sends no report (#853).** Loading a subtitle file from the device reloads the item on ExoPlayer with the same stream URL. `swapInQueue(subtitlesChanged = true)` replaces the playlist through `PlaylistSwap`, whose `reportsTransition()` is false during `setMediaItems` (reset in a `finally`), and the transition ExoPlayer reports inside that call skips `onItemTransition`: the server already has this play session, so a second start would be wrong. mpv adds the file without a reload, and `onStreamReplaced` is called only when a stream changed. `PlaylistSwapTest` covers it with a real ExoPlayer and `PlaybackReporter`.
- **A start before the stream is fetched says DirectPlay**; `PlaySessions.playReport` sends Transcode only with a known session, and the first progress corrects it.
- **A quality switch leaves the old transcode to the server's timer**: there is no call to end it.
- **No start, no progress.** `reportProgress` returns while `playingItem?.startJob` is null: the server marks an item without a runtime played at its first position report.
- **`PlaybackReporter` is not thread-safe**: the player's listener and the main thread only.
