# Performance

Startup and scrolling work (epic #259) is measured with the `:baselineprofile` module. Details
and commands: `baselineprofile/README.md`.

## Baseline profile

The profile lives in `app/phone/src/libreRelease/generated/baselineProfiles/`. The proprietary
flavor and the staging builds ship the same profile (`onVariants` in `app/phone/build.gradle.kts`). Regenerate it
on a logged-in phone when screens or the startup path change a lot, and commit the result:

```
./gradlew :app:phone:generateLibreReleaseBaselineProfile -Pbaselineprofile.useConnectedDevices=true
```

Check it was installed: `adb shell dumpsys package dexopt | grep -A3 findroid.ce` should show a
profile-based compile state after installing a release build.

## Benchmark

```
./gradlew :baselineprofile:connectedLibreBenchmarkReleaseAndroidTest
```

Use the same phone, same server, same battery and thermal state for before and after. Close other
apps, and discard a run where the device was busy.

## What to record in a PR

For a performance change, paste a before/after table from the same device:

| Metric                              | Before | After |
| ----------------------------------- | ------ | ----- |
| `timeToInitialDisplayMs` median     |        |       |
| `frameDurationCpuMs` P50 / P90 / P99 |        |       |
| `frameOverrunMs` P90                |        |       |

Take it for both `journeyNoCompilation` and `journeyBaselineProfile`, plus the device model and
Android version. State whether the device was logged in (full journey) or not (setup screens only).

## TV

`app/tv` has its own profile and benchmark module, `:baselineprofile-tv` (#286), with a D-pad
journey: `baselineprofile-tv/README.md`. The profile lives in
`app/tv/src/libreRelease/generated/baselineProfiles/`. Regenerate it on a signed-in Android TV
emulator or box (sign in once with the module's `SignIn` test), with `ANDROID_SERIAL` set when
more than one device is attached:

```
./gradlew :app:tv:generateLibreReleaseBaselineProfile -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true
```

Benchmark (`suppressErrors=EMULATOR` only on an emulator):

```
./gradlew :baselineprofile-tv:connectedLibreBenchmarkReleaseAndroidTest -Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=EMULATOR -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true
```

On Windows from a deep checkout (a worktree) the pull of the results fails on the 260-character
path limit; the README has the `subst` workaround.

## R8

Both apps have the same two rules (`app/phone/proguard-rules.pro`, and `app/tv/proguard-rules.pro`
since #1047): `-keepnames` on `NavKey` implementations, because the back stack is restored by class
name, and `-keep,allowshrinking,allowoptimization` on `dev.jdtech.jellyfin.**`. The phone app has
two more for Cast (#641). App classes keep
their names, so a crash trace is readable and WorkManager finds a worker it stored by class name
after an update, while R8 still removes what is unused and inlines and merges the rest. Library
classes are renamed: retrace those with the build's `mapping.txt`.

What a rule does not name and no code reaches is removed. A class that is only reached by
reflection (created from a name in a file or a string, not from the manifest, a serializer or a
Hilt worker factory) needs a rule of its own. The TV app kept every class under `dev.jdtech` until
#1047, which shipped the download engine, its notifications and the phone's playback service in an
app that cannot run them.

## Measurements

### #249: baseline profile (2026-11-07)

OPPO CPH2359, Android 14 (`CPH2359_14.0.0.3001(EX01)`), logged in (full journey), battery
91-100 %, 28-30 °C, thermal status 0. `benchmarkRelease` build of `main` with the committed
profile, 10 iterations each.

| Metric                               | `journeyNoCompilation` | `journeyBaselineProfile` |
| ------------------------------------ | ---------------------- | ------------------------ |
| `timeToInitialDisplayMs` median      | 350.8                  | 353.5                    |
| `frameDurationCpuMs` P50 / P90 / P99 | 7.9 / 15.0 / 95.1      | 7.4 / 15.7 / 82.6        |
| `frameOverrunMs` P90                 | 3.46                   | 2.90                     |

Cold start with `am start -W`: median `TotalTime` of 5 runs per block, each block after one launch
and `pm compile -r bg-dexopt` (every block ended up `speed-profile`), order V, NP, P, P, NP:

| Build                                | Median TotalTime |
| ------------------------------------ | ---------------- |
| v2.1.0 release (no ProfileInstaller) | 227 ms           |
| main, library profiles only          | 225 / 238 ms     |
| main, library and app profile        | 222 / 234 ms     |

On this phone the profile makes no measurable difference to startup: runs inside one block spread
from 190 to 247 ms, more than any difference between builds, and the warm-up launch lets the
runtime record a profile of its own before `bg-dexopt`. The profile shortens the journey's long
frames (P99 95 → 83 ms). It should count more on slower devices and in the first launches after an
update, before the runtime has recorded anything.

### #286: TV baseline profile, emulator only (2026-11-12)

Android TV emulator `ce_tv_1080p` (Android TV 14, x86, `user` build, no root), 1080p, software
rendering, on a laptop with other emulators and Gradle builds running. Signed in to the local test
server, full journey (Home rows, a show, a season). `benchmarkRelease` build with the committed
profile, 10 iterations each.

| Metric                               | `journeyNoCompilation` | `journeyBaselineProfile` |
| ------------------------------------ | ---------------------- | ------------------------ |
| `timeToInitialDisplayMs` median      | 596.4 (552–645)        | 626.5 (568–753)          |
| `frameDurationCpuMs` P50 / P90 / P99 | 25.3 / 35.4 / 176.1    | 26.2 / 35.3 / 179.6      |
| `frameOverrunMs` P90                 | 30.1                   | 29.8                     |

These numbers only show a direction, and here they show none: the two runs overlap, and the
emulator's software rendering and shared CPU dominate both startup and frame times. The emulator
frame numbers are not meaningful at all. What is left for the Xiaomi box (32-bit ARM, the slowest
device the app runs on): the same benchmark there, `timeToInitialDisplayMs` and frame timing with
and without the profile, and cold `am start -W` times of a sideloaded release with and without it.

### #1005: both profiles regenerated after the architecture round, emulators only (2026-12-06)

The architecture round (#733) renamed and split classes, so the committed profiles named classes
that no longer exist. Both profiles were recorded again on `main` after #971. A script that looks
up every `Ldev/jdtech/jellyfin/…;` class name of the four files in the source tree (generated
names such as lambdas, Hilt factories and Room migrations checked through the class they come
from) found 26 names that match nothing before, and none after. It checks class names, not
methods.

Both emulators use software rendering on a desktop shared with other sessions, and both were
signed in to the local test server. `benchmarkRelease` builds, 10 iterations each. "Before" is the
profile committed before this change, "after" the new one. These numbers only show a direction.
No phone was available, so the OPPO numbers of #249 were not measured again.

Phone: `ce_phone` (Pixel 6 profile, Android 14 `google_apis`, x86_64). The journey opens Home and
a show, but the first card it finds on the show screen is the title, so it never reaches a season.
The old profile had no season screen either.

| Metric                               | Before, `None`      | After, `None`       | Before, profile     | After, profile      |
| ------------------------------------ | ------------------- | ------------------- | ------------------- | ------------------- |
| `timeToInitialDisplayMs` median      | 468.9 (429–569)     | 455.2 (394–538)     | 487.2 (444–555)     | 480.7 (446–525)     |
| `frameDurationCpuMs` P50 / P90 / P99 | 48.1 / 56.1 / 288.8 | 47.9 / 56.0 / 303.4 | 47.3 / 54.1 / 344.7 | 48.1 / 56.1 / 366.3 |
| `frameOverrunMs` P90                 | 67.2                | 66.9                | 62.1                | 70.4                |

TV: `ce_tv_1080p` (Android TV 14, x86). On the test server the last Home row ("Latest Real
Shows") now starts with an episode, so the journey goes Home, season, episode and skips the show
screen. The benchmark failed twice with "Observed no renderthread slices in trace" when the
emulator ran with `-no-window`, and it worked once the emulator had a window. One more run
failed with "No RT frame slice associated with UI thread frame slice", and the `None` test was
run again on its own. In the "before" `None` run, 8 of the 10 iterations returned a result.
Each iteration recorded about 2 frames, so the TV frame numbers say nothing.

| Metric                               | Before, `None`       | After, `None`       | Before, profile     | After, profile       |
| ------------------------------------ | -------------------- | ------------------- | ------------------- | -------------------- |
| `timeToInitialDisplayMs` median      | 329.3 (301–374)      | 353.0 (334–379)     | 347.2 (321–360)     | 375.6 (355–389)      |
| `frameDurationCpuMs` P50 / P90 / P99 | 95.9 / 105.1 / 106.6 | 37.0 / 64.8 / 189.9 | 32.2 / 53.3 / 185.5 | 97.9 / 110.2 / 112.4 |
| `frameOverrunMs` P90                 | 147.3                | 74.8                | 60.0                | 142.0                |

Neither emulator shows a difference that the profile could explain. The ranges overlap, and on TV
the `None` runs, which do not use the profile, moved by as much as the profile runs did. The new
profiles matter because they name the classes that exist now. A gain in speed, if any, has to be
measured on a phone and on the Xiaomi box.
