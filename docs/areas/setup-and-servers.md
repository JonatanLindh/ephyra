# Setup, servers and users

Status: built, on phone and TV; Jellyfin is the only server type with an adapter.

## Start here

- Setup is `setup/`: `SetupRepositoryImpl` (servers, addresses, users in Room through the roles of the server store, `StoredServers`, `ServerAddresses`, `StoredUsers`, `UserLocks`, #967) and the ViewModels in `setup/.../presentation/`.
- It talks to a server through the `ServerConnector` port; Jellyfin's is `JellyfinServerConnector` in `server/jellyfin`.
- The server in use is one `ActiveServer` on `ActiveServerHolder`, switched whole (rule R16); `CurrentMediaServer` in `core` picks the adapter.
- Ports: the device's `RuntimePermissions` (the permission screen and `LocalNetworkAccessImpl`) and `NetworkSignals` (`ServerReachability`), both implemented in `device` (#998, R28); `ServerConnector` (before a session), `MediaServer` and its `ServerSession` (after: the session keeper and reachability), the roles of the server store (`StoredServers`, `ServerAddresses`, `StoredUsers`, `UserLocks`: servers, addresses, users and their locks in Room), `ActiveServerHolder`.
- Test fast: `./gradlew :setup:testDebugUnitTest :core:testLibreDebugUnitTest`. On a device: users `tester`, `second`, `nopass`; `forward.py` for a second address.
- A setup flow PR that no review bot read gets an independent review before it merges.

## What it does

Setup finds a server (discovery on the local network, or an address typed in), checks it, saves it and signs a user in: with a password, a public user's tile or Quick Connect. Later the user adds and removes servers, addresses and users, and switches between them. The server in use is one `ActiveServer` value (type, address, token, user) on `ActiveServerHolder`: a switch replaces it whole, so a request never sees one server's adapter with another's address or token ([#899](https://github.com/midasvo/ephyra/issues/899)). `CurrentMediaServer` picks the adapter by the server's type. At start, `SavedSessionRestorer` puts the last session back from a copy in preferences, without waiting for Room. While the app runs, `ServerSessionKeeper` keeps the server's session open and signs out a revoked token, `UserDataPushListener` passes on the user data the server pushes over the same socket (a subscription of its own, so it cannot close the socket that keeps the session, [#660](https://github.com/midasvo/ephyra/issues/660)), and `ServerReachability` follows whether the server answers (phone only). Profiles and the PIN lock are their own area (`profiles`: `setup/.../presentation/pin/`, `docs/profiles/`).

## Where the code is

| Path | What |
|---|---|
| [`setup/.../setup/data/SetupRepositoryImpl.kt`](../../setup/src/main/java/dev/jdtech/jellyfin/setup/data/SetupRepositoryImpl.kt) | Servers, addresses and users in Room; talks to a server through its connector; one of the two places that call `switchTo` |
| [`setup/.../setup/domain/SetupRepository.kt`](../../setup/src/main/java/dev/jdtech/jellyfin/setup/domain/SetupRepository.kt) | Its interface; also `AddressRejected`, `LocalNetworkAccess`, `ServerLocalNetworkBlock` there |
| [`setup/.../setup/presentation/`](../../setup/src/main/java/dev/jdtech/jellyfin/setup/presentation/) | ViewModels and State/Action: `addserver`, `addresses`, `login`, `servers`, `users`, `welcome` (actions only), `localnetwork`, `permission`, `quickconnect` (approving another device's code from the profile sheet, [#855](https://github.com/midasvo/ephyra/issues/855)) |
| [`domain/.../domain/server/port/ServerConnector.kt`](../../domain/src/main/kotlin/dev/jdtech/jellyfin/domain/server/port/ServerConnector.kt) | The port before there is a session: discover, resolve, find an address, public users, login, Quick Connect, end a session. Two calls take a token: `endSession` and `authorizeQuickConnect` (#855), which approves the code another device shows |
| [`server/jellyfin/.../server/jellyfin/JellyfinServerConnector.kt`](../../server/jellyfin/src/main/java/dev/jdtech/jellyfin/server/jellyfin/JellyfinServerConnector.kt) | The Jellyfin implementation; bound in [`JellyfinServerModule.kt`](../../server/jellyfin/src/main/java/dev/jdtech/jellyfin/server/jellyfin/di/JellyfinServerModule.kt) |
| [`domain/.../domain/server/port/ActiveServer.kt`](../../domain/src/main/kotlin/dev/jdtech/jellyfin/domain/server/port/ActiveServer.kt) | `ActiveServer` and `ActiveServerHolder` (`switchTo`, `onSameServer`) |
| [`core/.../core/server/`](../../core/src/main/java/dev/jdtech/jellyfin/core/server/) | `CurrentMediaServer`, `ServerConnectors` (by `ServerType`), `UnsupportedMediaServer`, `StoredType.kt` |
| [`core/.../di/ApiSession.kt`](../../core/src/main/java/dev/jdtech/jellyfin/di/ApiSession.kt) | `SavedSessionRestorer`: the session at start, and its copy in preferences; the other `switchTo` caller |
| [`core/.../core/session/ServerSessionKeeper.kt`](../../core/src/main/java/dev/jdtech/jellyfin/core/session/ServerSessionKeeper.kt) | The WebSocket that keeps the server's session; sign-out after a revoked token ([#334](https://github.com/midasvo/ephyra/issues/334)) |
| [`core/.../core/session/UserDataPushListener.kt`](../../core/src/main/java/dev/jdtech/jellyfin/core/session/UserDataPushListener.kt) | The server's pushed user data on the same socket, for the current user only ([#660](https://github.com/midasvo/ephyra/issues/660), see [user data](user-data.md)) |
| [`core/.../core/reachability/`](../../core/src/main/java/dev/jdtech/jellyfin/core/reachability/) | `ServerReachability`, `ServerReachabilityMonitor`, `ServerReachabilityTracker` (the pure rules); the network itself comes from `NetworkSignals` (#998) |
| [`application/.../application/server/port/StoredServers.kt`](../../application/src/main/kotlin/dev/jdtech/jellyfin/application/server/port/StoredServers.kt) | One of the roles of the server store (#967: `StoredServers`, `ServerAddresses`, `StoredUsers`, `UserLocks`); Room in [`data/.../database/RoomServerStore.kt`](../../data/src/main/java/dev/jdtech/jellyfin/database/RoomServerStore.kt) |
| [`core/.../viewmodels/MainViewModel.kt`](../../core/src/main/java/dev/jdtech/jellyfin/viewmodels/MainViewModel.kt) | Whether there are servers and a user at start, the unreachable banner |
| [`app/phone/.../presentation/setup/`](../../app/phone/src/main/java/dev/jdtech/jellyfin/presentation/setup/) | Phone screens: welcome, add server, addresses, login, servers, users, permission |
| [`app/tv/.../presentation/setup/`](../../app/tv/src/main/java/dev/jdtech/jellyfin/presentation/setup/) | TV screens (no addresses screen) |
| [`application/.../application/server/service/AddressFallback.kt`](../../application/src/main/kotlin/dev/jdtech/jellyfin/application/server/service/AddressFallback.kt) | The move to another saved address when the one in use stops answering ([#1167](https://github.com/midasvo/ephyra/issues/1167)); wired in `core`'s `AddressFallbackModule`, it switches through `AddressSelection`, which `setup` binds to `setCurrentAddress` |
| [`testing/.../testing/FakeServerConnector.kt`](../../testing/src/main/kotlin/dev/jdtech/jellyfin/testing/FakeServerConnector.kt), [`ServerConnectorContract.kt`](../../testing/src/main/kotlin/dev/jdtech/jellyfin/testing/ServerConnectorContract.kt) | The fake and the contract suite every connector passes |

## Rules

- **R16**: the server in use is written as one `ActiveServer`. Only `ActiveServer.kt` keeps a mutable one; only `ApiSession.kt` and `SetupRepositoryImpl.kt` call `.switchTo(`; no `copy(type = …)` on an `ActiveServer` outside the holder; nothing calls the SDK client's `update(…)`.
- **R1, R2, R3**: the SDK is only in `server/jellyfin`. Setup talks to a server through `ServerConnector`; failures are `ServerException`.
- **R4, R9**: Room through the roles of the server store; `setup` and `core` do not depend on `data` (their tests may).
- **R10**: `ServerId`, `UserId` and `ServerAddressId` ([#929](https://github.com/midasvo/ephyra/pull/929)), in `domain/.../domain/common/model/Ids.kt`; never a `String` or `java.util.UUID` id outside the adapter. Do not add a line to `architecture/baseline/` to get past the rule.
- **R11**: no `Jellyfin*` type outside the adapter.
- What a server can do is `ServerCapabilities` (Quick Connect, public users, the login disclaimer), never a version check.
- Project rules (`CLAUDE.md`): a setup flow PR that no bot reviewed gets an independent review posted on the PR before it merges. CE strings in 36 languages; upstream's setup texts are not edited, a `ce_` key replaces them.

## How to test it

Unit tests:

```bash
./gradlew :domain:test :application:test :architecture:test   # ServerTypeTest, ServerFailuresTest, R16
./gradlew :setup:testDebugUnitTest                             # SetupRepositoryConnectorTest, AddSavedServerSessionTest, Login*, AddServer*, ServerAddressesFeedbackTest, ServerAddressSelectTest
./gradlew :application:test --tests '*AddressFallbackTest*'     # the fallback's order, timeouts, switch and the move back after a network change
./gradlew :core:testLibreDebugUnitTest                         # CurrentMediaServer*Test, ServerConnectorsTest, ServerSessionKeeperTest, UserDataPushListenerTest, ServerReachability*Test, SavedSessionRestorerTest
./gradlew :data:testDebugUnitTest --tests '*RoomServerStoreTest*'
./gradlew :server:jellyfin:testDebugUnitTest                   # JellyfinServerConnector*Test, SwitchDuringRequestTest, SocketAcrossASwitchTest, SocketUserDataChangesTest, contract tests
./gradlew :testing:test                                        # the fake against the contract suites
./gradlew :app:tv:testLibreDebugUnitTest                       # LoginKeyboardTest, LoginServerButtonFocusTest, UsersFocusRestoreTest
```

The connector contract tests replay recordings in `server/jellyfin/src/test/resources/contract/`. With `EPHYRA_TEST_SERVER=http://localhost:8096` they run against the test server instead, as `EPHYRA_TEST_USER` (default `contract`, which `setup.sh` does not create) and `EPHYRA_TEST_PASSWORD`; `-Dcontract.record=true` records again. `.github/workflows/live-contracts.yml` runs the suites live once a week against the latest Jellyfin image, and on a pull request that changes it; other pull requests only replay.

On a device: the test server (`docs/dev-environment.md`, `tools/test-server/setup.sh`, `test-server` skill). From an emulator the address is `http://10.0.2.2:8096`.

- Users: `tester` (normal), `nodownload` (may not download), `second` (a second user on the same server, for user switching), `nopass` (empty password). Never log in to the app as `admin`. Add your own with `python3 tools/test-server/user.py add <name>` (`--no-password`) when someone else tests at the same time.
- A second address of the same server: `python3 tools/test-server/forward.py` listens on 8097 and passes to 8096; add `http://10.0.2.2:8097` on the Addresses screen, or through Settings > Servers > Add server. Stopping the script takes that address away. With other sessions testing, give it a port of your own (`forward.py 8984 8096`). For the automatic switch (#1167): move that address to the top and tap it, stop the script and open a screen, and logcat shows `AddressFallback` moving to 8096; start the script again and turn Wi-Fi off and on (`adb shell svc wifi disable`, then `enable`), and it moves back. With the switch off the unreachable banner shows instead.
- A second server: `setup.sh` with other `EPHYRA_TEST_SERVER_DIR`, `EPHYRA_TEST_SERVER_PORT` and `EPHYRA_TEST_SERVER_NAME` runs one next to the first.
- Server gone, internet still there (phone or tablet AVD): `adb root`, then `adb shell iptables -I OUTPUT -d 10.0.2.2 -p tcp --dport 8096 -j REJECT --reject-with tcp-reset`; `-D` removes it. On TV use `forward.py` instead.
- A fresh login: `ce_phone_tmp` is the AVD for throwaway logins. On TV, move focus and press OK with `scripts/tv-dpad.sh`, not `adb shell input keyevent`, and send text with `adb shell input text` in short pieces.
- The local network permission (`LocalNetworkAccess`, [#376](https://github.com/midasvo/ephyra/issues/376)) applies from Android 17 only; the standard AVDs are Android 14.
- A script that logs in to the server needs its own `DeviceId`: a second login with the same one ends the first session.

## Before a PR

```bash
./gradlew ktfmtCheck
./gradlew :domain:test :application:test :architecture:test
./gradlew :setup:testDebugUnitTest :core:testLibreDebugUnitTest :server:jellyfin:testDebugUnitTest
./gradlew :app:phone:compileLibreDebugKotlin :app:tv:compileLibreDebugKotlin
python3 .claude/skills/translate-strings/scripts/check-translations.py   # when strings changed
```

Then walk the flow on an emulator: add the server, log in, switch user, switch server, remove an address. If no review bot reviewed the PR, get the independent review first.

## Decisions and history

- ADR [0001](../architecture/adr/0001-ports-and-adapters.md) and [0002](../architecture/adr/0002-hexagonal-ddd.md); T7 in [`docs/architecture/5-hexagonal-ddd.md`](../architecture/5-hexagonal-ddd.md); the ports as they are now in [`docs/architecture/README.md`](../architecture/README.md).
- [#761](https://github.com/midasvo/ephyra/issues/761): discovery, login and Quick Connect move behind `ServerConnector`.
- [#763](https://github.com/midasvo/ephyra/issues/763): session keeper and reachability go through `ServerSession`.
- [#770](https://github.com/midasvo/ephyra/issues/770): servers have a type; the `MediaServer` and connector are chosen by it.
- [#819](https://github.com/midasvo/ephyra/issues/819): adding a server does not count as traffic of the server in use.
- [#899](https://github.com/midasvo/ephyra/issues/899): the server store (split by role in #967; [#913](https://github.com/midasvo/ephyra/pull/913)) and the switch as one `ActiveServer` ([#915](https://github.com/midasvo/ephyra/pull/915)), rule R16.
- [#281](https://github.com/midasvo/ephyra/issues/281): `ServerReachability` and the unreachable banner.
- [#334](https://github.com/midasvo/ephyra/issues/334): sessions closed with the app; a revoked token signs out.
- [#250](https://github.com/midasvo/ephyra/issues/250): the session at start from a copy in preferences, not Room.
- [#425](https://github.com/midasvo/ephyra/issues/425): adding a saved server again keeps its user signed in.
- [#376](https://github.com/midasvo/ephyra/issues/376), [#571](https://github.com/midasvo/ephyra/issues/571): say when Android 17's local network permission blocks a server.
- [#998](https://github.com/midasvo/ephyra/issues/998): the permission checks and the network callbacks move to `device` behind `RuntimePermissions` and `NetworkSignals`; `LocalNetworkAccessImpl` passes the permission's id, as `device` may not take `settings` (R18), and rule R28 keeps `ConnectivityManager` and `checkSelfPermission` in `device` and the apps.
- [#606](https://github.com/midasvo/ephyra/issues/606): Quick Connect failures in plain words.
- [#1167](https://github.com/midasvo/ephyra/issues/1167): a server's addresses have an order (`ServerAddress.position`, schema 25; the migration puts the address in use first) and a switch per server, on by default (`Server.autoSwitchAddress`). `AddressFallback` runs inside the reachability probe, so it is phone only: when the address in use does not answer it tries the others from the top, in parallel, and moves to the first that answers as the same server (`ServerConnector.findAddress`, without the token). It moves back to an earlier address only after a network change, on the first probe that reaches anything (a new network often carries nothing for a moment, #1168), so two flaky addresses do not take turns. The move goes through `setCurrentAddressIfStill`: under the same lock as a tap, only while the server in use is still the one the move started from, and not cancellable once begun, so a probe that runs out of time never leaves Room and the client on different addresses. Running streams and downloads keep their URL; a retry gets the new one.
- [#855](https://github.com/midasvo/ephyra/issues/855): a signed-in user approves the Quick Connect code of another device (`ServerConnector.authorizeQuickConnect`, `QuickConnectApproval`). It sits on the connector rather than on `ServerSession`, next to the rest of Quick Connect and its contract tests, and takes the address and the token as one read of `ActiveServerHolder` (`SetupRepositoryImpl.authorizeQuickConnect`). Jellyfin answers an unknown code with 404, and Quick Connect turned off with 401.
- [#918](https://github.com/midasvo/ephyra/issues/918): `data`, the adapter and `downloads` read settings through ports, not `AppPreferences` (rule R17); address ids are `ServerAddressId` ([#929](https://github.com/midasvo/ephyra/pull/929)).

## Pitfalls

- **The current server id is a preference, not only `ActiveServer`.** `AddServerViewModel` and `ServersViewModel` write it through `CurrentServerSelection.select` (#969); `SetupRepositoryImpl` switches the holder. Several ViewModels read the preference through `CurrentServerId` or `CurrentServerSelection`, and so does `MediaRepositoryImpl`. A change to the switch must keep both in step ([#918](https://github.com/midasvo/ephyra/issues/918), [#926](https://github.com/midasvo/ephyra/pull/926)).
- **What runs and what is saved must name the same address.** The copy of the session in preferences (`pref_session_base_url`) follows Room's `currentServerAddressId`, not `ActiveServer`, and a start reads that copy. Re-adding a saved server by another address pointed `ActiveServer` there and left Room's current address as it was, so a restart went back to the old address ([#984](https://github.com/midasvo/ephyra/issues/984)). Now `saveServerInDatabase` makes that address current in Room in the same step, and every write of `baseUrl` (`setCurrentServer`, `setCurrentAddress`) comes from Room's current address. This happens at Connect, before anyone signs in, on purpose: the running session moves there at Connect, so the saved address does too (R16), and backing out of the login screen or picking the server's LAN entry in discovery leaves that address current until the user picks another one on the Addresses screen or Home's server sheet. `setCurrentAddress` and `saveServerInDatabase` share one lock, so two of them never leave Room and the session on different addresses. Check it on a device with `run-as … sqlite3 databases/servers` and the preferences file, then force-stop and start.
- **A server row changes one column at a time.** `StoredServers` has no whole-row update: the name, the current address and the current user each have their own write (`renameServer`, `setCurrentAddress`, `setCurrentUser`, `clearCurrentUser`). Writing back a `Server` read a moment before undid a write in between, such as a sign-out clearing the current user ([#988](https://github.com/midasvo/ephyra/issues/988)). A new column gets its own `UPDATE` query too.
- **The order is written whole.** `moveAddress` writes every address's position, so addresses that share a place after the migration (all but the one in use have position 1) get one each at the first move. A new address goes last; saving a saved address again keeps its place (`insertServerAddressInOrder`).
- **A tap on the Addresses screen makes the address current** (of any server; the app moves only for the server in use). Upstream's Compose screen (#1012 upstream) had left the tap empty; Home's server sheet could always switch the address of the server in use. The server lists show `ServerWithAddresses.currentAddress`, not the first address.
- **Checking another server's address must run unwatched**, or its silence shows the unreachable banner for the server in use ([#819](https://github.com/midasvo/ephyra/issues/819), `addAddress`).
- **Users and Servers reuse each other's entry on the back stack.** Both `NavigationRoot.kt` files open the server list from the Users and Login screens, and the Users screen from the Servers and Add server screens, with `navigateOrReuse`: when the route is already on the stack, everything above it is popped instead of a second entry being added ([#1071](https://github.com/midasvo/ephyra/issues/1071): with a plain push, Back from Users went to the server list and then to an older Users screen). The reused Users entry keeps its `UsersViewModel`; it shows the server just picked only because the screen calls `loadUsers()` each time it enters composition, and `loadUsers()` cancels the load before it: the previous server's public users are a network request and may answer last (`UsersReloadTest`). A Users screen opened from Settings, the profile button or "ask who is watching" is still a plain push.
- **Deleting the active user is allowed**: the guard in `SetupRepositoryImpl.deleteUser` is commented out on purpose. The delete asks the server to end the session and clears the current user and the token (#334). When the server does not answer, the user is still removed here and the session stays open on the server.
- **A server type without an adapter** gets `UnsupportedMediaServer`: every request fails; its downloads open from Room.
- **Reachability follows the app's own requests.** `ServerReachability` also probes the server on a network change, on return to the app and after a failed request, with conditions: no probe for a failed request while the server already counts as unreachable, none on return when it answered seconds ago (`ServerReachabilityTracker` has the rules). Phone screens read it through `LocalServerStatus` and show the unreachable banner (`ServerOrErrorCard`) with a way to Downloads.
- **A handoff can leave no network for a moment** ([#1168](https://github.com/midasvo/ephyra/issues/1168)). Wi-Fi to mobile data can pass through a gap with no default network, and the server used to count as unreachable at once. Now `ServerReachabilityMonitor` waits `NO_NETWORK_GRACE_MS` (3 s) after a network change before it says "no network" (`tracker.onNoNetwork()`), and a later change starts that wait again. The state stays what it was meanwhile, unreachable included. The first probe on a new network often fails or times out. When it fails, the next probe comes after `QUICK_RETRY_MS` (1 s), and the usual retry steps (`RETRY_STEPS_MS`: 5, 10, 20, 30 s) follow it. The emulator steps that make the gap are in the issue. The probe makes a connection of its own every time (`probeClient` in `JellyfinApi`): a connection from the shared pool may date from before the change, and a probe written to it got no answer and no error, so the banner showed 3 s after the new network was there (4 of 6 handoffs on the emulator, none with a connection of its own). The app's other requests still share the pool. To make a real gap on the emulator, turn mobile data off with `adb shell svc data disable` first: `adb emu gsm data unregistered` only suspends it, and the suspended network becomes the default at once.
- **Every subscription to the socket watches the address and the token** ([#660](https://github.com/midasvo/ephyra/issues/660)). `keepAlive()` and `userDataChanges()` both run `watchSocketAddress()`, so a switch reconnects the socket even when only one of them is still collected. The last address and token the socket was told about are kept under one lock, and each watcher compares the holder's value of now with them: a change reconnects once, and a watcher that runs late never reconnects to an older value. The SDK counts its subscriptions in a plain field, so `JellyfinServerModule` gives the session one serial dispatcher (`socketContext`) where both subscriptions start and end. `SocketAcrossASwitchTest` and `SocketUserDataChangesTest` cover it.
- **Reachability does not run on TV** (`serverReachability.start()` is only in `app/phone`'s `BaseApplication`).
- **Profile switch race** (fixed, [#907](https://github.com/midasvo/ephyra/issues/907)): an unplayed mark during a profile switch could clear the other user's last-played date. `markAsUnplayed` now reads the user once and hands it on; a new write that touches the row after a server call must do the same (see [user data](user-data.md)).
- **Downgrade**: builds with the #1127 startup check preserve the database and show a message when they cannot open a newer schema. Install a compatible build to access the saved account. APKs released before #1127 can still erase the database on downgrade, including saved servers and logins.
