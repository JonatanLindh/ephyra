# Testing

What kinds of test the app has, where each lives, which one to write for a change, and what is
still checked by hand. For contributors and for agents.

Every test that checks what the app does is a unit test that runs on the JVM, without a device: `./gradlew
testDebugUnitTest` runs all of them, and CI runs the same command. What needs a device (the
player on a real decoder, layouts on five screen sizes, a real server) has a checklist instead:
see [What the unit tests do not cover](#what-the-unit-tests-do-not-cover).

## The kinds of test

| Kind | Where | What it checks |
|---|---|---|
| Pure Kotlin | `domain/src/test/`, `application/src/test/` | The rules and the models, with no Android: `PlayStateTest`, `SyncMergeTest`, `TicksTest`, `IdsTest`, `ReloadPolicyTest` |
| Architecture rules | `architecture/src/test/` | R1 to R29 of [rules.md](architecture/rules.md), read from the source tree with Konsist and plain file reading. Nothing is compiled first |
| Generated docs | `GeneratedDocsTest` in `architecture` | That `docs/architecture/modules.md`, `rules.md` and `model/modules.generated.c4` match the build files and the rule tests |
| Contract suites | `testing/src/main/` | What every implementation of a server port must do: `ItemContract`, `ItemListContract`, `ItemExtrasContract`, `ServerInfoContract` (the catalog's roles, #967), `UserDataContract`, `PlaybackContract` (all extend `MediaServerContract`) and `ServerConnectorContract` |
| Adapter tests | `server/jellyfin/src/test/` | The Jellyfin adapter: the contract suites, the requests it sends, the mapping of SDK types (`ItemMapperGoldenTest`) |
| Room and repository | `data/src/test/` | The stores and `MediaRepositoryImpl` on an in-memory database, and the migrations (`ServerDatabaseMigrationTest`) |
| ViewModel and logic | `modes/film`, `setup`, `settings`, `core`, `downloads`, `player/local`, `player/cast`, `ratings/mdblist`, `device` | ViewModels with fakes, the download queue, the playlist, both player engines' own logic |
| Screens | `app/phone/src/test/`, `app/tv/src/test/` | Compose layouts and TV focus on the JVM, with Robolectric and `runAndroidComposeUiTest` |
| Guard tests | `PlayerInvariantsTest` in `player/local` | Source lines that a compile cannot catch and a device test is easy to skip |

`player/core` has no tests.

### The libraries

- Everything runs on the JUnit Platform (the root `build.gradle.kts` sets it for every
  Android module), and the tests are JUnit Jupiter, the contract suites in `testing` too. A
  test that needs Robolectric has `@ExtendWith(RobolectricExtension::class)` and
  `@Config(sdk = [34], …)`. Robolectric's own engine (`org.robolectric:junit-platform`, still
  marked experimental in 4.19) runs it in its sandbox. A JUnit 4 rule does nothing under
  Jupiter, and the extension fails a class that still has one. The one JUnit 4 class left is
  `ServerDatabaseMigrationTest`, because Room's `MigrationTestHelper` is a JUnit 4 rule. The
  Vintage engine runs it, sharing Robolectric's sandboxes with the Jupiter tests.
- A Compose test runs its body in `runAndroidComposeUiTest<ComponentActivity> { … }` (or
  `runComposeUiTest`, from `androidx.compose.ui.test.v2`) instead of the JUnit 4 rule. Inside it,
  `setContent`, `onNodeWithTag`, `mainClock` and `activity` are members of the receiver. A helper
  that needs them takes the test as its receiver, as the helpers in `HomeScreenLayoutTest` do.
  Don't name a helper `setContent`: the member wins. The modules with Compose tests opt in to
  `ExperimentalTestApi` for their unit tests in their build file.
- Two traps under Jupiter: a test function that returns a value (an expression body ending in
  `assertNotNull`, say) is not run at all, so give it `: Unit` or a block body. And Robolectric's
  engine cannot find a test whose name has a parenthesis in it, and then every Robolectric class
  of the module fails. Compare the test counts per class in `build/test-results` when you move
  tests.
- Assertions are `kotlin.test` (`assertEquals`, `assertIs`, `assertFailsWith`), which work
  under Jupiter and JUnit 4 alike.
- Coroutines are tested with `kotlinx-coroutines-test`: `runTest`, and `setMain` with a test
  dispatcher for a ViewModel. A ViewModel that moves work to `Dispatchers.Default` or `IO` takes
  that dispatcher as a constructor parameter (the `@Inject` constructor passes the real one, as in
  `MovieViewModel` or `DownloadsViewModel`), and its test passes the same `StandardTestDispatcher`
  it gives `setMain` and `runTest`, then `advanceUntilIdle()`. No `runBlocking` with real
  dispatchers: work a test did not wait for comes back to `Main` after `resetMain()`, and the
  next `runTest` in the module fails with "uncaught exceptions before the test started" although
  that test did nothing wrong ([#809](https://github.com/midasvo/ephyra/issues/809)).
- Robolectric where a test needs Android classes: `data`, `core`, `downloads`, `setup`,
  `server/jellyfin`, `player/local`, `player/cast` and both apps.
- Room tests use `inMemoryDatabaseBuilder`; the migration test uses `MigrationTestHelper`.
  `SyncWorkerRunTest` in `core` uses WorkManager's test artifact.
- Konsist only in `architecture`.

There is no mocking library and no Turbine. A test double is a fake written by hand:
the ones in `testing` (`FakeMediaServer`, `FakeServerConnector`, `FakeDownloader`, `FakeDevice`,
`FakeResumeThresholdsStore` and the fakes of the stores and roles), and small
ones next to the tests that use them (`FakeServerSession`, `FakeConnection`, `FakeMdbList`). A
fake built with `java.lang.reflect.Proxy` uses the helpers in `ProxyCalls.kt`, which handle the
id value classes.

### The contract suites and the fake

`testing` is a pure Kotlin module that other modules take with
`testImplementation(projects.testing)` only (rule R8, `TestingModuleTest`). It holds the fakes,
the suites, and `ContractLibrary`: the small library every suite expects a server to present.

Two implementations run the suites:

| Who | Classes | How |
|---|---|---|
| The fake | `FakeMediaServerContractTest.kt` in `testing/src/test/` | `FakeMediaServer` and `FakeServerConnector`, with and without the optional server features (the `WithoutFeatures` classes). The suites are what keep the fake honest |
| The Jellyfin adapter | `JellyfinContractTests.kt` in `server/jellyfin/src/test/.../contract/` | `JellyfinMediaServer` and `JellyfinServerConnector` over a local stand-in HTTP server (`ContractServer`) that replays recordings from `server/jellyfin/src/test/resources/contract/` |

A request without a recording fails the test. With the environment variable
`EPHYRA_TEST_SERVER` set to the address of the Docker test server, the adapter's suites talk to
that server instead, and `-Dcontract.record=true` writes its answers as the new recordings (see
the comment on `ContractServer`, and [setup-and-servers](areas/setup-and-servers.md)). A pull
request only replays, unless it changes `live-contracts.yml`. Once a week (and by hand, before a release) `live-contracts.yml` runs the
suites against the latest Jellyfin image, and a failure opens or updates an issue. `ContractRecordingsTest` checks that no recording holds a token or a host name.

### The architecture rules and their baseline

Each rule is a test named after its number, such as `R8 the testing module is only a test
dependency`. When one fails, fix the code. `architecture/baseline/` holds allowlists read by
`Baseline`: the check is exact, so a new violation fails and a listed entry that no longer
violates fails too. There are six files today, and one has an entry: `player-media3.txt` lists `PlaybackService.kt`, with its reason.

A new module, a module dependency or a rule changes the generated docs. Write them again and
commit the result:

```bash
EPHYRA_WRITE_GENERATED=1 ./gradlew :architecture:test --rerun --tests '*GeneratedDocsTest*'
```

### What does not exist

- No instrumented tests of what the app does: no module has an `androidTest` source set, and
  no test in CI runs on a device or an emulator.
- No screenshot tests.
- `baselineprofile` and `baselineprofile-tv` are the exception: Macrobenchmark modules whose
  classes (`StartupBenchmark`, `BaselineProfileGenerator`) are instrumented tests. They record the baseline
  profiles and measure startup on a connected device, by hand: [performance.md](performance.md)
  and [`baselineprofile/README.md`](../baselineprofile/README.md). They are not part of
  `testDebugUnitTest`.

### Rough numbers

Counted as `@Test` annotations in tracked files: about 3,600 tests. A contract suite runs once
per subclass, so more tests run than are written. `check-docs.py` counts them again on every
pull request. It fails when the total is more than a tenth off, or a row of the table by more than
a fifth and more than 15 tests.

| Module | About | Module | About |
|---|---:|---|---:|
| `player/local` | 430 | `core` | 185 |
| `domain` | 355 | `player/cast` | 180 |
| `application` | 345 | `data` | 150 |
| `app/tv` | 320 | `setup` | 130 |
| `app/phone` | 310 | `downloads` | 110 |
| `server/jellyfin` | 290 | `testing` (mostly the suites) | 75 |
| `modes/film` | 245 | `architecture` | 75 |
| `settings` | 30 | `ratings/mdblist` | 20 |
| `device` | 7 | | |

## Which test for which change

| Change | Write or run |
|---|---|
| A user-data rule (played, favourite, resume position, the sync's merge) | The rule goes into `PlayState`, with a test in `PlayStateTest`, `PlayStopTest` or `SyncMergeTest`. R14 (`PlayStateRulesTest`) fails if the rule is written elsewhere. See [user-data](areas/user-data.md) |
| A new method on a server port | A test in the port's contract suite, an implementation in `FakeMediaServer` and in the Jellyfin adapter, and a recording for the adapter's run. Both runs must pass |
| A new port | The interface in `domain/.../domain/<area>/port/`, a fake in `testing`, and a suite there when more than one implementation is expected |
| A new adapter for a server type | Subclass every suite (the seven server suites of the table above) as `JellyfinContractTests.kt` does. Add mapping tests of its own for what the suites cannot see (the exact request, odd answers) |
| A store (Room behind a port of `application`) | A Robolectric test in `data/src/test/` on an in-memory database, as `RoomServerStoreTest` and `PendingUserDataSyncTest` do |
| A new Room schema version | `ServerDatabaseMigrationTest`: its target is the highest schema in `data/schemas/`, so a version without a migration fails it. Add the rows the new version must keep |
| A ViewModel | A test in the same module with `FakeMediaServer` or a small fake, `setMain` and `runTest`: `SearchViewModelTest`, `HomeViewModelUserSwitchTest` |
| A phone or TV screen | A Robolectric test of the stateless layout in `runAndroidComposeUiTest`: `HomeScreenLayoutTest`, `MainScreenTest`. For TV, test where focus lands |
| The player | Unit tests in `player/local` for the logic (the `Mpv*Test` classes, `NetworkRecoveryTest`), in `application` for the queue, the switches and the reports (`PlayQueueTest`, `StreamSwitchesTest`, `PlaybackReporterTest`), then [mpv-checklist.md](mpv-checklist.md) on both backends. A line that must never come back gets a test in `PlayerInvariantsTest` |
| Cast | `player/cast/src/testProprietary/`; compile both flavours |
| A string | Follow the `translate-strings` skill, then `python3 .claude/skills/translate-strings/scripts/check-translations.py` |
| A doc, a rename or a move | `python3 .claude/skills/start-work/scripts/check-docs.py`. When the change touches a file an area guide names, `check-guides-follow.py` in the same folder |

## What the unit tests do not cover

| What | How it is checked |
|---|---|
| Playback on a real decoder, on ExoPlayer and on mpv | [mpv-checklist.md](mpv-checklist.md), for every PR that touches `player/local`, the player screens or the device profile |
| The app against a real Jellyfin server | The throwaway test server: `tools/test-server/setup.sh`, described in [dev-environment.md](dev-environment.md). It has generated media for the awkward cases and test users |
| The app on a phone, tablet, foldable and Android TV | The emulators of `scripts/avds.sh` ([dev-environment.md](dev-environment.md)) |
| Tablet and foldable layouts | [tablet/6-test-matrix.md](tablet/6-test-matrix.md): five sizes, for a PR that touches a screen in its matrix |
| Track selection across episodes | [track-test-series.md](track-test-series.md) |
| Decoders, HDR, refresh rates, audio passthrough, performance | A real device. The emulator plays everything in software |
| Cast to a real receiver | A real receiver. A debug build of the `proprietary` flavour has a stand-in (`FakeCast.kt`) for the states of the UI only |

The area guides in [areas/](areas/) have a "How to test it" section with the steps for their
area.

## Commands, fastest first

```bash
# A second, no build: the docs against the tree, and the translations
python3 .claude/skills/start-work/scripts/check-docs.py
python3 .claude/skills/translate-strings/scripts/check-translations.py

# Seconds, no Android: the pure Kotlin modules and the architecture rules
./gradlew :domain:test :application:test :architecture:test

# The fake against the contract suites
./gradlew :testing:test

# Formatting
./gradlew ktfmtCheck

# One module
./gradlew :data:testDebugUnitTest
./gradlew :core:testLibreDebugUnitTest
./gradlew :player:cast:testProprietaryDebugUnitTest

# One class, or the classes that match a pattern
./gradlew :domain:test --tests '*PlayStateTest'
./gradlew :player:local:testDebugUnitTest --tests '*PlayerInvariantsTest'
./gradlew :server:jellyfin:testDebugUnitTest --tests '*ContractTest'

# Everything: every module and flavour
./gradlew testDebugUnitTest
```

A module with flavours (`app/phone`, `app/tv`, `core`, `player/cast`) names the flavour in the
task: `testLibreDebugUnitTest`. The plain `testDebugUnitTest` exists there too and runs every
flavour. The pure Kotlin modules have `test`, and `testDebugUnitTest` as a second name for it, so
the one command at the end reaches them.

The translation check compares with upstream's strings: it needs a git remote named `upstream`
that has been fetched. Without it the check reports thousands of problems and does not say why:

```bash
git remote add upstream https://github.com/jarnedemeulemeester/findroid.git
git fetch upstream main --depth=1
```

## What CI runs

| Workflow | When | What |
|---|---|---|
| `build.yaml` | Pull requests and pushes to `main`, unless only docs-like paths changed | `check-translations.py`; a debug build of every app variant; `./gradlew testDebugUnitTest --continue`, with a table of the test counts per module in the run's summary and the reports uploaded when a test fails |
| `format.yaml` | When a Kotlin file or `gradle/libs.versions.toml` changes | `./gradlew ktfmtCheck` |
| `docs.yml` | Every pull request and every push to `main` | `check-docs.py`; on a pull request also `check-guides-follow.py`, and `GeneratedDocsTest` when the pull request changes a generated file |
| `pages.yml` | A pull request or a push to `main` that touches `docs/`, `devsite/`, `site/`, the screenshots, `images/readme/` or `CLAUDE.md`, and a run started by hand | Validates the LikeC4 model, checks the README's radar against `docs/features.yaml` and builds the site. A pull request only builds; a push to `main` and a run by hand also publish |

The build jobs do not compile the test sources, so a test that stops compiling shows up only in
the unit test job. A pull request that changes only docs runs no unit tests. `main` has no
required checks: wait for the checks yourself before merging.
