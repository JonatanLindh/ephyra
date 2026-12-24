---
name: player-verify
description: >-
  Run the player checklist (docs/mpv-checklist.md) on both player backends, ExoPlayer and mpv,
  with adb on an emulator or a device, and write the report for the pull request. Use this before
  merging any PR that touches player/local, PlayerViewModel, the phone or TV player screens, the
  device profile (JellyfinDeviceProfiles.kt) or libmpv, whenever someone asks to "test the
  player", "run the mpv checklist", "check both backends" or "verify playback", and when reviewing
  someone else's player PR.
---

# Player verify

`docs/mpv-checklist.md` says what to check; this skill says how to check it with adb, which test
item to use and what output decides pass or fail. Run every item on both backends with the same
item, and write down what differed. A failure on both backends is not an mpv bug; a difference
between them is.

The scripts are in `scripts/` next to this file (run them from the repository root):

- `pv.sh` drives the phone app: settings, opening the player, the log since then, the media
  session, the refresh rate vote, keys, screenshots. `sh .claude/skills/player-verify/scripts/pv.sh`
  without arguments lists its commands.
- `ui.py` reads the player's controls from a uiautomator dump (enabled or not, where to tap), taps
  them by id or text, taps the seek bar at a fraction, and scrubs it for trickplay.
- `item-ids.sh` lists the ids of the test items as one test user sees them.

Below, `PV` stands for `sh .claude/skills/player-verify/scripts/pv.sh`, `UI` for
`python3 .claude/skills/player-verify/scripts/ui.py`, and `$S` for the device's serial.

In Git Bash on Windows, prefix every `ui.py` call with `MSYS_NO_PATHCONV=1`, for example:
`MSYS_NO_PATHCONV=1 python .claude/skills/player-verify/scripts/ui.py "$S" exo_ btn_`.
For a `scrub` screenshot, give Windows Python a Windows path such as `C:/Temp/trickplay.png`.

## Before you start

1. **A device nobody else is using.** List the other sessions and ask any that test on devices
   before you take one; then `PV preflight $S`. It prints the installed build and when it was
   installed, the screen in front, whether the app has a media session (someone playing), the
   backend, and turns the media volume down to 0. A real device (a serial that is not
   `emulator-…`) only when the task names it. The `test-devices` skill creates, starts and
   installs emulators; use its `ce_phone`.
2. **The right renderer.** `preflight` prints the GPU line. On an emulator it must say
   SwiftShader: mpv crashes emulators that render on the host GPU (the whole emulator goes
   offline). `scripts/avds.sh start` uses software rendering unless you pass `--gpu`.
3. **The PR's build.** `./gradlew :app:phone:assembleLibreDebug`, then
   `scripts/avds.sh install ce_phone` (in Git Bash, run `avds.sh` without `MSYS_NO_PATHCONV=1`:
   with it, `adb install` gets a `/c/…` path it cannot open). The debug build is needed: the
   scripts read and write its settings through `run-as`.
4. **The test server and a login.** The `test-server` skill. Take a test user of your own
   (`tools/test-server/user.py add <name>`) when other sessions test at the same time, and log the
   app in once (the `test-devices` skill). Look up the item ids, once per server:
   `sh .claude/skills/player-verify/scripts/item-ids.sh <user>` where the server's scripts run (on
   Windows: `wsl -d <distro> -- sh .claude/skills/player-verify/scripts/item-ids.sh <user>`).
   Keep WSL running between checks on Windows; follow the
   [test-server skill's WSL keepalive rule](../test-server/SKILL.md#rules).
5. **Root, for opening the player.** `adb -s $S root` (google_apis images; no reboot).
   `PlayerActivity` is not exported, so only a root shell can start it. Without root (Android TV
   and Play Store images, real devices) open each item in the app instead.
6. **Save the settings.** `PV save $S` now, `PV restore $S` when you are done. The backend and
   the quality cap you pick in the player are settings that stay, and the next session would test
   with yours.
7. **The first fullscreen prompt.** If first playback on a fresh AVD shows Android's "Viewing
   full screen" overlay, dismiss "Got it" on the intended emulator before `ui.py` reads the
   player's controls.

## How to read the player

- **Pause before you read or tap the controls** (`PV pause $S`, `PV resume $S`). While video
  plays, `uiautomator dump` often waits for an idle screen for seconds or gives up, and the
  controls hide before the dump returns. Paused, the controls stay up and `PV pos` is exact.
- `PV pos $S`: the media session's state and position, with the time since its last update added
  while it plays. Both backends report it.
- `PV status $S`: the player states (`Changed player state to ExoPlayer.STATE_…`, the same names on
  mpv), the start and stop reports with their positions (`Sending start <id> at <ticks>`,
  `Sending playback stop for <id> at <ms> / <ms>`), errors of the player classes, `mpv END_FILE`,
  the media session, the refresh rate vote, and how often `PlayerActivity` finished, all since the
  last `PV play`.
- `UI $S <filter>…`: the controls whose id, description or text contains a filter, with `on` or
  `OFF` and their centre. `UI $S tap <filter>` taps one; both tap the video once first when the
  controls are hidden. A tap toggles the controls, so a tap meant to show them can hide them.
  A tap near the top of the video can be taken as the start of a swipe and show nothing; `ui.py`
  taps at 85 % of the width and 40 % of the height.
- Trust the log over a screenshot: a picture can move while the state is still `BUFFERING`.
  Look at every screenshot you take; one you did not look at is not evidence.

## The items

Run them in this order on one backend, `PV backend $S mpv` (it stops the app), and again on the
other. Every PR runs 1 to 6; 7 to 9 when the PR touches the playlist, segments or the end of an
item; 10 to 12 when it touches loading, the profile or the quality switch. Ids come from
`item-ids.sh`; the items are in the media table of `docs/dev-environment.md`, except the three
q837 clips: `tools/test-server/setup.sh` does not generate them yet, so a server set up from
scratch has none. There, run 10 and 11 on an item the table gives a bitrate for (Tracks Show and
Image Subs Movie are about 2 Mbps, so a cap of 1.5 Mbps transcodes them).

| # | Item | Test item |
|---|---|---|
| 1 | From 0 | Resume Show S01E01 (12 min, an episode with a next one) |
| 2 | Seek | the same, while it plays |
| 3 | Media session | the same |
| 4 | Refresh rate vote | the same (all test media is 24 fps) |
| 5 | Back out | the same while playing, then Test Show S01E01 while it loads |
| 6 | Resume | Resume Show S01E01 again, after 5 |
| 7 | Next and previous | Test Show S01E02 (episodes of 90 s) |
| 8 | Segments | Test Show S01E04 |
| 9 | Autoplay and the end | Test Show S01E05, then S02E02 (the last) |
| 10 | Quality switch | q837 Mid Movie (1 minute, about 5 Mbps) |
| 11 | Over https | Plain Movie and q837 Mid Movie |
| 12 | Slow link | Plain Movie |

**1. From 0.** `PV play $S <Resume Show S01E01> Episode start`, wait 8 s, `PV status $S`.
Pass: `STATE_BUFFERING`, then `STATE_READY` within a few seconds, and `Sending start <id> at 0`.
Then `PV pause $S` and `UI $S exo_ btn_`: `exo_play_pause`, `exo_rew`, `exo_ffwd`, `exo_next`,
`btn_quality`, `btn_speed`, `btn_audio_track` and `btn_subtitle` all `on`. Trickplay:
`UI $S scrub <file.png>` drags along the seek bar and takes a screenshot halfway; the preview
image must be above the bar. `PV resume $S`. Once per backend, also start an episode from its
page in the app (the play button): `PV status` must show the same `BUFFERING`, `READY` and
`Sending start <id> at 0`, and the pause, `UI $S exo_ btn_` and scrub checks above must pass on
that start too. `PV play` starts `PlayerActivity` directly, so it does not run the
page's own way in. Run `PV mark $S` right before the tap, so `status` shows only this start.

**2. Seek.** Paused, after each step `PV pos $S`: `UI $S tap exo_ffwd` is +15 s, `UI $S tap exo_rew`
is -5 s, `UI $S seekbar 0.5` is half the runtime (360.0 s here), a double tap at a quarter of the
width (`adb -s $S shell "input tap <x> <y>; sleep 0.1; input tap <x> <y>"`, mid-height) is -5 s,
at four fifths +15 s. Pass: each position lands exactly, the state goes back to `PAUSED` (or
`PLAYING`), and `PV status` shows one `BUFFERING`/`READY` pair per seek, not two.

A double tap sent this way does nothing when the two taps fall outside Android's double-tap
window, 40 to 300 ms from the first to the second (#1319). Each `input tap` starts a process, so
the gap depends on the device. On a busy emulator the second tap can come too late: of 52 pairs,
the 34 that seeked were 75 to 379 ms apart (measured around the two commands) and 15 of the 18
that did nothing 316 to 999 ms. On a fast phone, without the `sleep 0.1`, it comes too early: on
an OPPO the pairs 36 to 41 ms apart did nothing and those 47 to 62 ms apart seeked. With the
`sleep 0.1` the pairs there were about 170 ms apart and every one seeked, on both backends. So
keep the sleep, and when a double tap does nothing, measure the gap (print `date +%s%N` between
the two taps) before calling it the player's fault. A forward double tap at the end of the item
does nothing either: there is nowhere to go.

**3. Media session.** Playing, `PV status $S`. Pass: `state=PLAYING(3)`, a position that moves
between two calls, `description=` with the episode's title, a queue (`queueTitle=null, size=` 2 or
more for an episode).

**4. Refresh rate vote (#338).** Playing, `PV vote $S`. Pass: the player's SurfaceView row ends in
`24.00 Hz ExactOrMultiple OnlySeamless` on both backends. An empty "Frame Rate (Explicit)" column
means no hint was sent, and a 120 Hz phone stays at 120 Hz for the whole playback. ExoPlayer has
to keep its default frame rate strategy and mpv has to hint the surface itself on every device;
`PlayerInvariantsTest` pins both
(`./gradlew :player:local:testDebugUnitTest --tests '*PlayerInvariantsTest'`): run it on any PR
that touches `ExoEngine.kt`, `MPVPlayer.kt` or `DisplayRefreshRateManager.kt`. The emulator shows
the vote but has a single 60 Hz mode, so whether the display follows it needs a real device with
90 or 120 Hz: there, the log line `Video 24.0fps, display <rate>Hz of [<rates>] after 5s` (in
`PV status`) and `adb shell dumpsys display | grep mActiveRenderFrameRate` must read 24, 48 or 72,
not the maximum. On a TV that tunnels (the layer's composition reads `SIDEBAND`), ExoPlayer's
direct play of an mkv must vote too (#1024): `PV status` then shows
`Video stream: tunneling=true, format frame rate=[-1.0], server's=…`. mpv logs the `Video …fps` line on every start; ExoPlayer only when the video
format carries a frame rate, which the test server's files did not, so its absence on ExoPlayer is
not a failure.

**5. Back out.** Playing, past 10 % of the runtime (over 72 s here): `PV back $S`, then
`PV status $S` and `PV crashes $S`. Pass: `Sending playback stop for <id> at <position> / 720023 ms`
with the position you left at, no crash or ANR, and the launcher or the item page in front. During
loading: `PV play $S <Test Show S01E01> Episode start &`, `PV back $S` within a second. Pass: no
crash, and either `No playback stop for <id>: neither loaded nor started` or a stop at 0.

**6. Resume.** `PV play $S <Resume Show S01E01> Episode resume` after 5. Pass: `Sending start <id>
at <ticks>` with the position of the stop in 5 (ticks are milliseconds times 10,000), `PV pos`
there, and the checks of 1. Once per backend, also start the item from the Continue Watching row
on Home by hand: back out of the direct start first, read the position of that stop in
`PV status`, then `PV mark $S` and start from the row; it must resume there (not at the stop of item 5). The row has its
own way into the player, which `PV play` skips.

**7. Next and previous.** `PV play $S <Test Show S01E02> Episode start`, `PV pause $S`,
`UI $S tap exo_next`. Pass: `description=` says S01E03 within a few seconds. Then `PV resume $S`
for five seconds, `PV pause $S`, and tap `exo_prev` twice: the first goes back to 0 of S01E03, the second to S01E02. In the first
seconds of an item a single `exo_prev` already goes to the previous item, so tap it a few seconds
in.

**8. Segments.** `PV segments $S on` (a fake intro from 10 to 40 s and an outro from 60 s to the
end, debug builds only), then `PV play $S <Test Show S01E04> Episode start`. At about 12 s,
`PV pause $S` and `UI $S tap btn_skip_segment`. Pass: `PV pos` reads 40.0 s. Then
`UI $S seekbar 0.69`, `PV resume $S` for three seconds, `PV pause $S`, `UI $S "Play now" Cancel`:
the outro shows an "Up next" card with a countdown, Play now and Cancel (not the skip button).
`UI $S tap "Play now"`. Pass: S01E05 plays, and `PV status` has the stop for S01E04 `as finished`.
`PV segments $S off` afterwards.

**9. Autoplay and the end.** Paused on S01E05, `UI $S seekbar 0.96`, `PV resume $S`, wait 10 s.
Pass: S02E01 plays (across the season). Tap `exo_next` to S02E02, seek it to 0.96 and let it end.
Pass: the player closes, `STATE_ENDED` once, and `PV status` says `player closed since play: 1
time(s)`. Two means `NavigateBack` came twice.

**10. Quality switch.** `PV play $S <q837 Mid Movie> Movie start` (the clip is a minute long and
the player closes at the end: be quick). `PV pause $S`, `UI $S tap btn_quality`, `UI $S kbps Mbps`:
`quality_now_playing` says what plays; note the centre of a cap below it. `PV resume $S`, then
`adb -s $S shell input tap <x> <y>` on that cap (no dump while it plays), wait 6 s. Pass:
`Sending start <id> at <ticks>, transcoded: true` at the position of the switch, `PV pos` says
`PLAYING` and moves, and with the controls shown (`adb -s $S shell input tap <x> <y>` at 85 % of
the width and 40 % of the height, then `PV shot $S <file.png>`) the middle button shows the pause
icon. The cap stays set: `PV restore $S` at the end.

**11. Over https.** `tools/test-server/setup.sh https` prints a public address; add it in the app
as a server and log in (by hand or as the `test-devices` skill says). One start from 0 and one
quality switch, as 1 and 10. mpv reads https through its own TLS library, so the http server does
not cover it. When the PR touches how mpv opens a stream or its network options, also one start
through `tools/test-server/caddy-tls.sh`'s `verify_if_given` site (#960). Close the tunnel with
`setup.sh https stop` and say so in the report.

**12. Slow link.** Phone and tablet images only (the TV image ignores it):
`adb -s $S emu network speed umts` and `adb -s $S emu network delay umts`, then
`PV play $S <Plain Movie> Movie start` and wait 45 s. Pass: `PV status` shows the state settle
(`READY` and staying there, or a few `BUFFERING`/`READY` pairs that stop); mpv must not flap
between them every second. Put it back with `speed full` and `delay none`.

## The TV app

The TV player is a Compose screen in `MainActivity`, not `PlayerActivity`, and the TV image has no
root, so `PV play` and `ui.py` do not work there. Open the item with `scripts/tv-dpad.sh` (the
`test-devices` skill says why not `input keyevent`), and use `PV backend`, `pause`, `resume`,
`back`, `status`, `pos`, `vote` and `crashes` as on the phone (they need no root; not yet tried on
the TV image, so check their output the first time). The `player closed since play` count in
`status` counts `PlayerActivity` and reads 0 on TV: there, item 9 passes on one `STATE_ENDED` in
`status` and the screen going back to the item page. How many `NavigateBack` events came cannot be
seen on TV: the TV navigation pops the player's route only while it is on top, so a second one
changes nothing on screen, and nothing logs it. Write "NavigateBack count: not verified on TV" in
the report's notes. `status` and `crashes` read the log since the
last `PV play` or `PV mark`: on TV, run `PV mark $S` before you open each item. Run the TV app when the PR touches
`app/tv` or the TV player; say in the report when you did not.

## Emulator or real device

| Check | Emulator (`ce_phone`, software rendering) | Real device |
|---|---|---|
| Items 1 to 3, 5 to 10, 12 | Yes, on both backends | Also |
| 4, the vote itself | Yes | Also |
| 4, the display following the vote | No (one 60 Hz mode) | Needs 90 or 120 Hz |
| 11, https | Yes | Also |
| Hardware decoders, HDR10, Dolby Vision, AV1 (Hdr Ten Movie, Av1 Movie) | No: it decodes in software | Needed |
| Audio passthrough, performance, frame drops | No | Needed |
| TV remote behaviour | `ce_tv_1080p` with `tv-dpad.sh` | A TV box |

Old images: API 37 cannot play H.264 on ExoPlayer (test on mpv there), and the API 28 TV image has
only GLES 2.0, where mpv's default `gpu-next` shows black (`pref_player_mpv_vo=gpu` shows video).
A host-GPU emulator crashes as soon as mpv starts.

## Pitfalls

- **Test loading over http,** which the test server speaks. ExoPlayer's default load control
  skips its byte limits for `asset://` and `file://`, so a loading test on a local file passes
  where the same stream over http fails.
- **The media volume at 0** before anything plays: the test media is a sine tone. `preflight` and
  `play` set it with volume keys; `cmd media_session volume --set 0` reports success and changes
  nothing on API 34.
- **Someone else's device.** Another session can reinstall the app or restore its data in the
  middle of your run (`am_kill … installPackageLI` in `logcat -b events`), which also resets the
  backend. Check `preflight` again when a result looks odd.
- **Item ids with dashes.** The server prints 32 hex digits; the app wants the UUID form and logs
  `Invalid UUID string` otherwise. `PV play` adds the dashes.
- **Resume positions.** Jellyfin keeps one only for items of 5 minutes or more, and a stop under
  10 % of the runtime resets it to 0. Use Resume Show or Long Movie, never the 90-second Test Show
  episodes.
- **The 1-minute q837 clips** end and close the player while you are still reading a dialog.
- **Git Bash** rewrites `/sdcard/…` and `/data/…` in `adb shell` arguments: `pv.sh` sets
  `MSYS_NO_PATHCONV=1` itself; set it for `ui.py` and your own `adb shell` lines.
- A difference you have not reproduced is a hypothesis: write it as one in the report, with the
  log lines.

## The report

Paste this into the PR description (or a comment), filled in. Every cell is `pass`, `fail` (with
the log line in the notes), `not checked` with the reason, `needs a real device`, or `n/a` (the PR
does not touch it).

```markdown
### Player checklist (player-verify)

Build: `<commit>` · Device: <AVD or model>, API <n>, <GPU line from preflight> · Server: test server over http · App: phone, libre debug

| # | Item | ExoPlayer | mpv | Notes |
|---|---|---|---|---|
| 1 | From 0 (state, buttons, trickplay) | | | |
| 2 | Seek (+15, -5, seek bar, double tap) | | | |
| 3 | Media session | | | |
| 4 | Refresh rate vote (`dumpsys SurfaceFlinger`) | | | |
| 4b | Display follows the vote | needs a real device | needs a real device | |
| 5 | Back out (playing, loading) | | | |
| 6 | Resume | | | |
| 7 | Next and previous | | | |
| 8 | Segments (skip intro, up next) | | | |
| 9 | Autoplay, end closes once | | | |
| 10 | Quality switch | | | |
| 11 | Over https | | | |
| 12 | Slow link | | | |
| | TV app | | | |

Differences between the backends: <none, or each one with its log lines>
Seen but not reproduced: <or none>
```
