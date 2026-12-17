# Google Play

How Ephyra gets onto Google Play (issue #177). Phone and TV share one application ID
(`nl.midasvo.findroid.ce`, ADR 0005). The TV bundle has a versionCode one higher than the phone
bundle (`EphyraVersion.TV_CODE`) and goes to the Android TV form factor track.

The phone bundle is the `proprietary` flavor and the TV bundle is `libre` (#641). Cast needs Google
Play services, which Play devices have, and the TV app has no `proprietary` flavor. Every other
channel (F-Droid, Amazon Appstore) ships `libre`. All flavors share the application ID and the
signing key, so a user can switch between a Play install and a GitHub or F-Droid APK in either
direction.

## Signing

Use Play App Signing with our **existing** release key, the one in the `KEYSTORE_BASE64` secret. If
Google generates the app signing key instead, installs from GitHub and F-Droid can't update to the
Play build or the other way around. This choice can't be undone.

1. In the Play Console, on the first upload, choose **Use existing app signing key** and then
   **Export and upload a key from Java keystore**. Download `pepk.jar` and the encryption key, run
   the command shown with our release `.jks`, and upload the zip it writes.
2. Make a separate upload key for CI and register its certificate in the same screen:

   ```bash
   keytool -genkeypair -keystore ephyra-upload.jks -alias upload -keyalg RSA -keysize 4096 -validity 10000
   keytool -export -rfc -keystore ephyra-upload.jks -alias upload -file upload_certificate.pem
   ```

Keep both keystores out of the repo. If the upload key is lost, Google can reset it; the app signing
key can't be replaced.

## Building and uploading

Until the app has its first live release, the Play API only accepts drafts.

The TV track `tv:alpha` has to be made by hand in the Play Console, once. Without it the upload of
the TV bundle fails with `Track not found: tv:alpha`, as it did for 2.11.1:

1. Add Android TV under *Test and release → Advanced settings → Form factors*. By default it shares
   the phone's tracks. Under *Manage*, choose a dedicated release track for Android TV.
2. Under *Closed testing*, pick *Android TV only* in the form factor menu and create a track named
   `alpha`.
3. Give it the same countries, testers and feedback address as the phone track.

The API can't create the app's first release: upload the first bundle by hand in the Play Console
(the signing choice above is made there). After that, CI or fastlane can upload.

### In CI

`.github/workflows/play.yml` runs on every release tag (`vX.Y.Z`, the same tags as `release.yml`)
and by hand. It builds both bundles signed with the upload key, keeps them and their R8 mappings
as the run's `play-bundles` artifact, and uploads them with `fastlane android upload`. It is
separate from `release.yml`, so a Play failure never holds up the GitHub release or F-Droid.

Secrets (*Settings → Secrets and variables → Actions*), apart from the release key's `KEYSTORE_*`:

| Secret | What |
|---|---|
| `PLAY_UPLOAD_KEYSTORE_BASE64` | `base64 -w0 ephyra-upload.jks` |
| `PLAY_UPLOAD_KEYSTORE_PASSWORD` | its store password |
| `PLAY_UPLOAD_KEY_ALIAS` | `upload` |
| `PLAY_UPLOAD_KEY_PASSWORD` | its key password |
| `PLAY_SERVICE_ACCOUNT_JSON` | the service account's JSON key, with release access to the app |

Without the four upload key secrets a tag run builds nothing and says so in the run's summary,
so a release stays green before Play is set up; a run by hand fails. Some of them but not all is
always a failure. Without `PLAY_SERVICE_ACCOUNT_JSON` the bundles are built and kept, and the
upload is skipped with a note in the summary. The summary also has the SHA-256 of the certificate
each bundle is signed with: it must match the upload key under *Test and release → App integrity*.

A tag run takes its options from repository variables (same page, *Variables*), so they change
without a code change:

| Variable | Unset | Values |
|---|---|---|
| `PLAY_TRACK` | `alpha` | the phone track; the TV bundle goes to `tv:<track>` |
| `PLAY_RELEASE_STATUS` | `draft` | `draft` or `completed` |
| `PLAY_TV` | `false` | `true` to upload the TV bundle too |

Once the first release is live, set `PLAY_RELEASE_STATUS` to `completed`; once the TV
track exists, set `PLAY_TV` to `true`. By hand, for a tag that is already out or a retry:

```bash
gh workflow run play.yml --ref v2.10.0 -f track=alpha -f release_status=draft -f tv=false
```

Play refuses a versionCode it already has, so a rerun only helps when the upload didn't get
through. When the phone bundle did and the TV bundle didn't, upload TV alone:

```bash
gh workflow run play.yml --ref v2.12.0 -f track=alpha -f release_status=completed -f phone=false -f tv=true
```

A run uses the workflow file of its ref, so `phone` works for tags after v2.11.1.

### On a laptop

`fastlane android deploy` builds both bundles and uploads them (see the comments in
`fastlane/Fastfile`); `fastlane android upload` uploads bundles that are already built. They sign
with whatever the `KEYSTORE_*` variables point at, so point them at the **upload** key, and set
`PLAY_API_CREDENTIALS` to the path of the service account JSON key.

```bash
fastlane android deploy tv:false release_status:draft
```

Without fastlane:

```bash
./gradlew :app:phone:bundleProprietaryRelease :app:tv:bundleLibreRelease
```

The bundles are in `app/phone/build/outputs/bundle/proprietaryRelease/` and
`app/tv/build/outputs/bundle/libreRelease/`. Each carries its R8 mapping
(`BUNDLE-METADATA/com.android.tools.build.obfuscation/proguard.map`), which Play uses for its crash
reports.

## Store listing

The listing comes from `fastlane/metadata/android/en-US/`: title, short and full description,
icon, feature graphic, TV banner and the changelog per versionCode.

All four screenshot sets in `images/` are Ephyra's own, five each (`1_en-US.png` to
`5_en-US.png`), taken on emulators signed in to the Jellyfin demo server
(`demo.jellyfin.org/stable`, user `demo`, no password), which only has public-domain films. Keep
it that way when retaking them: never a personal server, since third-party artwork in listing
screenshots risks an IP rejection.

| Set | Emulator | Size | Shots |
|---|---|---|---|
| `phoneScreenshots/` | `ce_phone_tmp` (`pixel_6`), dark theme | 1080×2160 (cropped from 1080×2400 for Play's 2:1 limit), player 2160×1080 | Home, Sahara, Movies, Pioneer One Season 1, player with controls |
| `sevenInchScreenshots/` | `ce_tablet_8` set to 2048×1280 at 320 dpi (1024×640 dp), landscape, dark theme | 2048×1160 (taskbar cropped), player 2048×1280 | Home, Sahara, Movies, Pioneer One Season 1 in list-detail, player with controls |
| `tenInchScreenshots/` | `ce_tablet_10` (`pixel_tablet`), landscape, dark theme | 2560×1480 (taskbar cropped), player 2560×1600 | as the seven-inch set |
| `tvScreenshots/` | a throwaway `tv_1080p` AVD (`android-34;android-tv;x86`), x86 TV APK | 1920×1080 | Home with a focused card, Movies with the A–Z bar, Pioneer One Season 1, Sahara, player overlay |

The phone and tablets run with the status bar in demo mode (12:00, full battery and Wi-Fi), and
the player shots are taken a tap after playback starts so the controls show. On TV, the D-pad
drives everything (`adb shell input keyevent DPAD_*`), the player overlay comes up with Down,
and the open drawer is never captured. [docs/tablet/6-test-matrix.md](tablet/6-test-matrix.md)
has the AVD script, the demo-mode commands and the crop.

## App content forms

| Form | Answer |
|---|---|
| Privacy policy | https://midasvo.nl/ephyra/privacy.html (source: `site/privacy.html`) |
| App access | Login needed: the Jellyfin demo server, user `demo`, empty password |
| Ads | No ads |
| Content rating | Media player; no user-generated content shared by the app |
| Target audience | 18 and over only, so the Families policy doesn't apply |
| Data safety | Collected, not shared: *App activity → App interactions* and *App info and performance → Diagnostics*, both required, for analytics, not ephemeral. These come from the Google Cast SDK in the `proprietary` phone bundle, which sends anonymous usage and diagnostic logs to Google ([Google's disclosure](https://developers.google.com/cast/docs/android_sender/data_disclosure)). Encrypted in transit; the app creates no accounts, and users sign in with an account made outside the app (their Jellyfin server's). The Jellyfin server and the optional MDBList ratings (the user's own key) are not declared: the user picks both. Revisit this if a new SDK joins the phone bundle |
| Advertising ID | Not used. The merged manifest of the `proprietary` bundle has no `com.google.android.gms.permission.AD_ID`; if a dependency ever adds it, change this answer |
| Foreground services | `dataSync` for downloads, `mediaPlayback` for playback, each with a short video |

## Closed test

New personal developer accounts need a closed test with at least 12 opted-in testers for 14 days in
a row before they can apply for production. Testers join with their Google account through a Google
Group or an opt-in link.
