# Performance

Status: baseline profiles and startup benchmarks exist for both `app/phone` (`:baselineprofile`) and `app/tv` (`:baselineprofile-tv`), alongside R8 shrinking in both apps, deferred startup in `BaseApplication`, and cached Home rows in `HomeCache`.

## Start here

- Phone baseline profile and macrobenchmark: [`baselineprofile/src/main/kotlin/dev/jdtech/jellyfin/baselineprofile/Journey.kt`](../../baselineprofile/src/main/kotlin/dev/jdtech/jellyfin/baselineprofile/Journey.kt), `BaselineProfileGenerator.kt`, and `StartupBenchmark.kt`.
- TV baseline profile and macrobenchmark: [`baselineprofile-tv/src/main/kotlin/dev/jdtech/jellyfin/baselineprofile/tv/Journey.kt`](../../baselineprofile-tv/src/main/kotlin/dev/jdtech/jellyfin/baselineprofile/tv/Journey.kt), `BaselineProfileGenerator.kt`, `StartupBenchmark.kt`, and `SignIn.kt`.
- Committed profiles: `app/phone/src/libreRelease/generated/baselineProfiles/` and `app/tv/src/libreRelease/generated/baselineProfiles/`. Both apps set `automaticGenerationDuringBuild = false`.
- R8 rules: [`app/phone/proguard-rules.pro`](../../app/phone/proguard-rules.pro) and [`app/tv/proguard-rules.pro`](../../app/tv/proguard-rules.pro).
- Startup and caches: [`app/phone/src/main/java/dev/jdtech/jellyfin/BaseApplication.kt`](../../app/phone/src/main/java/dev/jdtech/jellyfin/BaseApplication.kt), [`app/tv/src/main/java/dev/jdtech/jellyfin/BaseApplication.kt`](../../app/tv/src/main/java/dev/jdtech/jellyfin/BaseApplication.kt), and [`HomeCache.kt`](../../modes/film/src/main/java/dev/jdtech/jellyfin/film/presentation/home/HomeCache.kt).
- Measurement log and commands: [docs/performance.md](../performance.md), [baselineprofile/README.md](../../baselineprofile/README.md), and [baselineprofile-tv/README.md](../../baselineprofile-tv/README.md).
- Test fast, without a device (the Home cache only): `./gradlew :app:phone:testLibreDebugUnitTest --tests '*HomeCacheIdsTest'`. The benchmark needs a logged-in device or emulator: `./gradlew :baselineprofile:connectedLibreBenchmarkReleaseAndroidTest`.

## What it does

`:baselineprofile` and `:baselineprofile-tv` are `com.android.test` modules using the `androidx.baselineprofile` plugin, each targeting the `libre` flavour of its app. In `app/phone/build.gradle.kts`, `androidComponents.onVariants` adds `src/libreRelease/generated/baselineProfiles` as a static source directory for `release` and `staging` variants other than `libreRelease`, so the `proprietary` flavour and staging builds ship the same profile (#641). Both apps keep `profileinstaller` active so sideloaded APKs install the profile on first run.

Each module's `BaselineProfileGenerator` calls `rule.collect(packageName = PACKAGE_NAME, includeInStartupProfile = true) { appJourney() }`, and `StartupBenchmark` runs `appJourney()` cold for 10 iterations under `CompilationMode.None()` (`journeyNoCompilation`) and `CompilationMode.Partial(baselineProfileMode = BaselineProfileMode.Require)` (`journeyBaselineProfile`) with `StartupTimingMetric` and `FrameTimingMetric`.

Both journeys avoid translated text and find screens by structure plus two test tags exposed as resource ids: `ce_movie_screen` (`MovieScreen.kt`, #1164) and `ce_show_seasons` (`ShowScreen.kt`, #1159). On phone (`baselineprofile/.../Journey.kt`), a logged-in run scrolls Home up and down, then opens the leftmost card of each row (up to `MAX_CARDS = 8`, scrolling down once) until it sees a movie (waits for it to load and scrolls) and a show (scrolls to `ce_show_seasons` and opens the first season). If not logged in, it scrolls the setup screen twice and returns `false`. On TV (`baselineprofile-tv/.../Journey.kt`), a logged-in run moves along the first row with the D-pad, goes down up to 12 rows, and opens cards starting from the last row (up to `MAX_CARDS = 12`) until it visits a movie and a show's first season, stopping if Back fails to return to Home. `SignIn` in `:baselineprofile-tv` signs in the separate `nonMinifiedRelease`/`benchmarkRelease` install once using `jfUser`, `jfPassword`, and `jfServer` instrumentation arguments.

Both apps enable `isMinifyEnabled = true` and `isShrinkResources = true` for release builds using `proguard-android-optimize.txt` and their `proguard-rules.pro`. Both keep `SourceFile,LineNumberTable` (renamed to SourceFile), `-keepnames` on `androidx.navigation3.runtime.NavKey` implementations (saved/restored by class name), and `-keep,allowshrinking,allowoptimization class dev.jdtech.jellyfin.** { *; }` so crash traces stay readable and WorkManager finds stored workers while R8 still shrinks, inlines, and merges unused code (#249, #1047). `app/phone/proguard-rules.pro` adds two rules for Cast's `OptionsProvider` and `CastOptionsProvider` (#641).

`BaseApplication.onCreate()` in `app/phone` defers `databaseStartup.canOpen()` into `databaseReady` on `Main.immediate`, starts `smartDownloads`, `serverSessionKeeper`, `userDataPushListener` (#660), `serverReachability`, and `userDataSync` only after the database opens, and moves `WorkManager.getInstance`, `userDataSync.request(initialDelaySeconds = 10L)`, `MpvCleanupWorker`, the daily `OrphanSweepWorker`, and `downloadQueue.restoreAll()` onto `Dispatchers.IO` (#250). On TV, `BaseApplication` starts `watchNextSync`, `serverSessionKeeper` and `userDataPushListener` after `databaseStartup.canOpen()`. Both apps also plant `PlaybackLogTree` in every build (#961): its `isLoggable` is false outside playback, so a release build formats no log line then. Both apps configure Coil's `SingletonImageLoader.Factory` with `JellyfinImageSizeInterceptor`, `JellyfinImageCacheStrategy`, and a disk cache controlled by `imageCache` and `imageCacheSize`. Phone keeps `AppPreferences.imageCacheSize`'s default of 20 MB, while TV raises it once via `useTvImageCacheSize()` to `TV_IMAGE_CACHE_SIZE_MB = 100` and sets a memory cache cap of `MEMORY_CACHE_PERCENT = 30` up to `MEMORY_CACHE_MAX_MB = 96` so 1080p hero backdrops do not evict posters (#155).

`HomeCache` persists the last Home rows per `(serverId, userId)` in `filesDir/home-cache/<serverId>_<userId>.json` (schema `VERSION = 2`, overview truncated to `OVERVIEW_MAX = 400`). `HomeViewModel.showCachedRows` reads it on cold start when `homeSettings.cacheRows` is true, `serverAway != true`, and the screen is empty; if `homeSettings.cacheRows` is false it clears the cache. `HomeViewModel.saveRows` writes atomically via a `.tmp` file rename after a full online load (#251). `AppCachesModule` in both apps clears Coil's memory and disk caches plus `HomeCache` from the settings "Clear cache" action.

## Where the code is

| Path | What |
|---|---|
| [`baselineprofile/build.gradle.kts`](../../baselineprofile/build.gradle.kts) | Test module targeting `app/phone` (`libre`), `pixel6Api34` managed device (AOSP, used when `-Pbaselineprofile.useConnectedDevices` is unset) |
| [`baselineprofile/src/main/kotlin/.../Journey.kt`](../../baselineprofile/src/main/kotlin/dev/jdtech/jellyfin/baselineprofile/Journey.kt) | Phone UIAutomator journey (`appJourney`, `ce_movie_screen`, `ce_show_seasons`) |
| [`baselineprofile/src/main/kotlin/.../BaselineProfileGenerator.kt`](../../baselineprofile/src/main/kotlin/dev/jdtech/jellyfin/baselineprofile/BaselineProfileGenerator.kt), [`StartupBenchmark.kt`](../../baselineprofile/src/main/kotlin/dev/jdtech/jellyfin/baselineprofile/StartupBenchmark.kt) | Phone profile collection and 10-iteration cold-start/frame benchmark |
| [`baselineprofile-tv/build.gradle.kts`](../../baselineprofile-tv/build.gradle.kts) | Test module targeting `app/tv` (`libre`), always `useConnectedDevices = true` |
| [`baselineprofile-tv/src/main/kotlin/.../tv/Journey.kt`](../../baselineprofile-tv/src/main/kotlin/dev/jdtech/jellyfin/baselineprofile/tv/Journey.kt), [`SignIn.kt`](../../baselineprofile-tv/src/main/kotlin/dev/jdtech/jellyfin/baselineprofile/tv/SignIn.kt) | TV D-pad journey (`appJourney`) and one-time sign-in test |
| [`baselineprofile-tv/src/main/kotlin/.../tv/BaselineProfileGenerator.kt`](../../baselineprofile-tv/src/main/kotlin/dev/jdtech/jellyfin/baselineprofile/tv/BaselineProfileGenerator.kt), [`StartupBenchmark.kt`](../../baselineprofile-tv/src/main/kotlin/dev/jdtech/jellyfin/baselineprofile/tv/StartupBenchmark.kt) | TV profile collection and 10-iteration cold-start/frame benchmark |
| [`app/phone/src/libreRelease/generated/baselineProfiles/`](../../app/phone/src/libreRelease/generated/baselineProfiles/), [`app/tv/src/libreRelease/generated/baselineProfiles/`](../../app/tv/src/libreRelease/generated/baselineProfiles/) | Committed `baseline-prof.txt` and `startup-prof.txt` files |
| [`app/phone/proguard-rules.pro`](../../app/phone/proguard-rules.pro), [`app/tv/proguard-rules.pro`](../../app/tv/proguard-rules.pro) | R8 keep rules for `NavKey`, `dev.jdtech.jellyfin.**`, OkHttp warnings, and Cast (`app/phone` only) |
| [`app/phone/src/main/java/dev/jdtech/jellyfin/BaseApplication.kt`](../../app/phone/src/main/java/dev/jdtech/jellyfin/BaseApplication.kt), [`app/tv/src/main/java/dev/jdtech/jellyfin/BaseApplication.kt`](../../app/tv/src/main/java/dev/jdtech/jellyfin/BaseApplication.kt) | Deferred startup, WorkManager setup, Coil image loader and cache sizes |
| [`app/phone/src/main/AndroidManifest.xml`](../../app/phone/src/main/AndroidManifest.xml), [`app/tv/src/main/AndroidManifest.xml`](../../app/tv/src/main/AndroidManifest.xml) | Removes only `WorkManagerInitializer` (keeps `InitializationProvider` and `ProfileInstallReceiver`) |
| [`modes/film/.../presentation/home/HomeCache.kt`](../../modes/film/src/main/java/dev/jdtech/jellyfin/film/presentation/home/HomeCache.kt), [`HomeViewModel.kt`](../../modes/film/src/main/java/dev/jdtech/jellyfin/film/presentation/home/HomeViewModel.kt) | Cached Home rows JSON store and cold-start read/write logic |
| [`app/phone/.../di/AppCachesModule.kt`](../../app/phone/src/main/java/dev/jdtech/jellyfin/di/AppCachesModule.kt), [`app/tv/.../di/AppCachesModule.kt`](../../app/tv/src/main/java/dev/jdtech/jellyfin/di/AppCachesModule.kt) | Settings "Clear cache" wiring for Coil and `HomeCache` |
| [`server/jellyfin/.../utils/JellyfinImageSizeInterceptor.kt`](../../server/jellyfin/src/main/java/dev/jdtech/jellyfin/utils/JellyfinImageSizeInterceptor.kt), [`JellyfinImageCacheStrategy.kt`](../../server/jellyfin/src/main/java/dev/jdtech/jellyfin/utils/JellyfinImageCacheStrategy.kt) | Image request sizing and cache strategy used by Coil in both apps |

## Rules

- Keep `automaticGenerationDuringBuild = false` in both apps so normal builds do not try to run benchmarks or overwrite committed profiles.
- Phone's `src/libreRelease/generated/baselineProfiles` directory must stay wired to `proprietary` and `staging` release-like variants in `app/phone/build.gradle.kts` (#641).
- Never remove `androidx.startup.InitializationProvider` or `profileinstaller`'s `ProfileInstallReceiver` from the manifests; remove only `androidx.work.WorkManagerInitializer` so `ProfileInstaller` still installs baseline profiles in sideloaded APKs (#249).
- Keep the narrow shrinking rule `-keep,allowshrinking,allowoptimization class dev.jdtech.jellyfin.** { *; }` in both apps' `proguard-rules.pro` and add explicit rules for anything reached only by reflection (such as `CastOptionsProvider` in `app/phone`).
- Record phone baseline profiles on a phone in portrait, not a tablet: `ce_movie_screen` and `ce_show_seasons` are only attached to the narrow phone layouts (`baselineprofile/README.md`).
- When recording or benchmarking with a logged-in install, pass `-Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true` so Gradle keeps the signed-in data, and set `ANDROID_SERIAL` when more than one device is attached.
- Regenerate baseline profiles after large renames or package moves (such as after the architecture series in #1005) so the committed files do not reference removed classes.

## How to test it

Unit tests (no device):

```bash
./gradlew :modes:film:testDebugUnitTest --tests '*HomeViewModelOfflineRowsTest' --tests '*HomeViewModelDownloadsAwayTest'
./gradlew :app:phone:testLibreDebugUnitTest --tests '*HomeCacheIdsTest'
./gradlew :app:tv:testLibreDebugUnitTest --tests '*TvImageCacheSizeTest' --tests '*HeroImagesTest'
./gradlew :server:jellyfin:testDebugUnitTest --tests '*JellyfinImage*'
```

`HomeCacheIdsTest` checks that the ids in a `HomeCache` file read back as the same ids (#773); it runs under Robolectric in `app/phone`. `TvImageCacheSizeTest` covers `useTvImageCacheSize()` and `HeroImagesTest` the TV memory cache size (`imageMemoryCacheBytes`). Nothing tests the startup order in `BaseApplication` or the R8 rules: check those on a release build.

Profile generation and benchmarks require a connected phone, TV box, or emulator:

```bash
# Phone (logged in, portrait)
./gradlew :app:phone:generateLibreReleaseBaselineProfile -Pbaselineprofile.useConnectedDevices=true
./gradlew :baselineprofile:connectedLibreBenchmarkReleaseAndroidTest

# TV (sign in once with SignIn first; see baselineprofile-tv/README.md)
./gradlew :app:tv:generateLibreReleaseBaselineProfile -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true
./gradlew :baselineprofile-tv:connectedLibreBenchmarkReleaseAndroidTest -Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=EMULATOR -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true
```

Verify the profile is installed after installing a release build:

```bash
adb shell dumpsys package dexopt | grep -A3 findroid.ce
```

For a performance PR, record `timeToInitialDisplayMs` median, `frameDurationCpuMs` P50 / P90 / P99, and `frameOverrunMs` P90 for both `journeyNoCompilation` and `journeyBaselineProfile` on the same device, with device model, Android version, and login state (`docs/performance.md`).

**What cannot be verified on an emulator:**
- Real startup and frame timings: software rendering and shared host CPU dominate emulator measurements, so emulator runs only verify that the journey runs and profiles reference current classes (`docs/performance.md`).

## Before a PR

```bash
./gradlew ktfmtCheck
./gradlew :modes:film:testDebugUnitTest --tests '*HomeViewModelOfflineRowsTest' --tests '*HomeViewModelDownloadsAwayTest'
./gradlew :app:phone:testLibreDebugUnitTest --tests '*HomeCacheIdsTest'
./gradlew :app:tv:testLibreDebugUnitTest --tests '*TvImageCacheSizeTest' --tests '*HeroImagesTest'
./gradlew :server:jellyfin:testDebugUnitTest --tests '*JellyfinImage*'
```

For R8 rule changes, build the release APKs (`:app:phone:assembleLibreRelease`, `:app:phone:assembleProprietaryRelease`, `:app:tv:assembleLibreRelease`) and verify the changed flows on a release build. For profile regeneration or benchmark changes, run the connected tasks above and update the measurements table in `docs/performance.md`.

## Decisions and history

- [#155](https://github.com/midasvo/ephyra/issues/155): TV image cache defaults raised (`TV_IMAGE_CACHE_SIZE_MB = 100`, 30 % memory cache up to 96 MB) so prefetched 1080p backdrops do not evict posters.
- [#249](https://github.com/midasvo/ephyra/issues/249), [#260](https://github.com/midasvo/ephyra/pull/260), [#269](https://github.com/midasvo/ephyra/pull/269): phone `:baselineprofile` module, `StartupBenchmark`, narrower R8 keep rule, and keeping `InitializationProvider` for `ProfileInstaller`.
- [#250](https://github.com/midasvo/ephyra/issues/250): WorkManager setup, daily `OrphanSweepWorker`, and delayed initial sync moved off `BaseApplication.onCreate`.
- [#251](https://github.com/midasvo/ephyra/issues/251), [#268](https://github.com/midasvo/ephyra/pull/268): `HomeCache` JSON rows for instant cold-start Home display.
- [#286](https://github.com/midasvo/ephyra/issues/286), [#582](https://github.com/midasvo/ephyra/pull/582): TV `:baselineprofile-tv` module with D-pad journey and `SignIn`.
- [#641](https://github.com/midasvo/ephyra/issues/641), [#644](https://github.com/midasvo/ephyra/pull/644): phone's `libreRelease` baseline profile wired to `proprietary` and `staging` variants; Cast R8 keep rules added to `app/phone/proguard-rules.pro`.
- [#1005](https://github.com/midasvo/ephyra/issues/1005), [#1158](https://github.com/midasvo/ephyra/pull/1158): both profiles regenerated after the #733 architecture renames.
- [#1047](https://github.com/midasvo/ephyra/issues/1047), [#1049](https://github.com/midasvo/ephyra/pull/1049): TV R8 keep rule narrowed to match phone so unused download and phone playback-service code is stripped.
- [#1159](https://github.com/midasvo/ephyra/issues/1159), [#1164](https://github.com/midasvo/ephyra/issues/1164): `ce_show_seasons` and `ce_movie_screen` test tags added so both journeys reach movie, show, and season screens (after the #1005 run recorded in `docs/performance.md`).

## Pitfalls

- **Windows 260-character path limit during profile pulls.** Deep checkouts such as a git worktree folder fail `adb.exe` pulls with "No baseline profile rules were generated". Use `subst` to map a short drive letter (`baselineprofile-tv/README.md`).
- **TV benchmark fails on `-no-window` emulators.** Start the TV emulator with a window; `-no-window` produces "Observed no renderthread slices in trace" (`docs/performance.md`, #1158).
- **Phone managed device is never logged in.** `pixel6Api34` starts with an empty app and only profiles the setup screen (`baselineprofile/README.md`). Use `-Pbaselineprofile.useConnectedDevices=true` on a logged-in phone in portrait.
- **Wide phone layouts lack the journey test tags.** `ce_movie_screen` and `ce_show_seasons` exist only on the narrow layouts, so recording on a tablet skips the movie/season branches (`baselineprofile/README.md`).
- **Removing the whole `InitializationProvider` drops `ProfileInstaller`.** Sideloaded APKs silently stop getting AndroidX baseline profiles (#249). Remove only `WorkManagerInitializer`.
- **Release profile/benchmark builds use the local debug key.** They cannot be installed over a GitHub or Google Play build of `nl.midasvo.findroid.ce`, and Gradle uninstalls them after a run unless `-Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true` is passed.
- **TV `proguard-rules.pro` used to keep all of `dev.jdtech`.** That shipped download and phone playback code in the TV APK (#1047). Do not broaden `-keep,allowshrinking,allowoptimization`.
- **A stale `HomeCache` must not appear when the server is away.** `HomeViewModel.showCachedRows` skips reading when `serverAway == true` and clears the cache if `homeSettings.cacheRows` is turned off.
- **Generated baseline profiles go stale after class renames.** After #733 renamed classes, 26 class references in the committed profiles matched nothing until regenerated in #1005.
