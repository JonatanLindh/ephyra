# Subtitles and tracks

Status: works on both engines, phone and TV. A subtitle file from the device is phone only ([#853](https://github.com/midasvo/ephyra/issues/853)). Open: libass in Media3 ([#668](https://github.com/midasvo/ephyra/issues/668)).

## Start here

- The player is `PlayerViewModel` in `player/local`; both engines are a media3 `Player`, so shared code reads media3 `Tracks`, never an engine class (rule R6).
- Which tracks start: `TrackPreferences` and `TranscodeAudio`, services in `application/.../playback/service/` since step 16 of ADR 0003, over the matching in `SeriesTrackPreference.kt` (in `domain/.../playback/rule/` since step 10). The view model resets media3's track selection and applies what `TrackPreferences.onTracks` returns; `PlaylistManager` asks `TranscodeAudio` for the audio of a transcode. Subtitle files: `mapping/SubtitleFiles.kt`, then `engine/exo/` or `engine/mpv/MpvSubtitleFiles.kt`.
- Styles: `AppPreferences` → `core/.../SubtitleStyle.kt` (ExoPlayer) or `engine/mpv/MpvSubtitleOptions.kt` (mpv).
- What the server sends: the device profile in `server/jellyfin/.../JellyfinDeviceProfiles.kt`.
- Ports: `SeriesTrackPreferences` (`getSeriesTrackPreferences`, `saveSeriesTrackPreference`), `PlaybackPort` (the `audioStreamIndex` of a `PlaybackRequest`, for a transcode), `EnginePlayer` (`setSubtitleDelayMs`).
- Test fast: `./gradlew :application:test --tests '*TrackPreferences*' --tests '*TranscodeAudio*' --tests '*SessionTrackPicks*'`, `./gradlew :player:local:testDebugUnitTest --tests '*Subtitle*' --tests '*Track*' :domain:test --tests '*SeriesTrackPreference*'`. On a device: Tracks Movie, Image Subs Movie, Tracks Show on the test server.
- Before the PR: `docs/mpv-checklist.md` on both backends, and `docs/track-test-series.md` for the series choice.
- Seen before: transcodes drop embedded tracks (#597, #613), a delay after a seek (#650), the ASS override on mpv (#833).

## What it does

- Lists the audio and subtitle streams of the playing item in the track dialogs, with readable names that are the same on ExoPlayer and mpv.
- Picks the start tracks: the saved choice of the series, else the preferred audio and subtitle languages (Settings → Language), else the file's defaults. The preferred audio language can be "Original language" (#1215): each item then starts in its own original language, which comes from the server's metadata (Jellyfin 12.0 and later).
- Remembers a track picked by hand: per series and user in Room, or for a movie while the player is open.
- Loads subtitles that do not come with the stream as files of their own: external files, the tracks the server extracts during a transcode, image subtitles (PGS, VobSub, DVB).
- Switches audio during a transcode by asking the server for a new stream.
- Shifts subtitles in time (subtitle delay and sync sheet, ±180 s, for the playing item only).
- Loads a subtitle file from the device (phone, #853): "Load from device" under the track list of the subtitle sheet opens the system's file picker. An SRT, ASS, SSA or VTT file (told apart by its content; the name decides only when the content does not) becomes a track of the playing item, kept with that item until the player closes (also through a new playback in the same player; it is not saved for the next time the item is opened). The file is for the item that played when the picker opened (`PlayerActivity` keeps its id in the saved state while the picker is open, so a result that arrives in a new activity, or after the process died behind the picker, cannot land on another item: such a pick is refused unless the same item plays again by then; `DeviceSubtitleTracks.load` compares it with what plays): with background audio the next episode can start behind the picker, and a file picked then is not read or added, and the user gets the "could not be read" toast ([#1307](https://github.com/midasvo/ephyra/issues/1307)).
- Styles text subtitles (colour, edge, background, font, size) and optionally overrides the styles of ASS/SSA tracks.

Both engines are a media3 `Player` to the rest of the app: `MPVPlayer` extends `BasePlayer` and builds media3 `Tracks`. So the shared code reads `Tracks` and `Format`, not `player/core`'s `Track`, which is the Cast model.

## Where the code is

| Path | What |
|---|---|
| [PlayerViewModel.kt](../../player/local/src/main/java/dev/jdtech/jellyfin/player/local/presentation/PlayerViewModel.kt) | `trackChoices`, `switchToTrack`, `rememberTrackChoice`, `onTracksChanged` (the reset, and the picks `TrackPreferences` returns carried out on media3's groups), `setSubtitleDelay`, the sync cues |
| [application/.../TrackPreferences.kt](../../application/src/main/kotlin/dev/jdtech/jellyfin/application/playback/service/TrackPreferences.kt) | `TrackPreferences` (`onTracks`: reset alone or the picks, ready now or once read; `remember`, `awaitSaved`, `readAhead`, `tracksReplaced`), `trackSelections`, `TrackKind`, `TrackPick`, `SessionTrackPicks` (movies), `trackPreferenceKey`. One per player, built by the view model with its scope |
| [application/.../TranscodeAudio.kt](../../application/src/main/kotlin/dev/jdtech/jellyfin/application/playback/service/TranscodeAudio.kt) | `TranscodeAudio.choose`: the audio index a transcode is asked for (the pick, the playing track, the saved series choice, the last request, the preferred language) and the second request; `audioStreamIndex`, `transcodeAudioStreams`, `preferredAudioStreamIndex` (the track of the preferred language, which Cast's `CastAudioChoice` uses too, #1225; none for a source with one audio track). One per `PlaylistManager` |
| [application/.../OriginalAudioLanguage.kt](../../application/src/main/kotlin/dev/jdtech/jellyfin/application/playback/service/OriginalAudioLanguage.kt) | #1215: the language an item starts in with "Original language": the item's `originalLanguage`, an episode's series' one (read once per series), then the audio stream marked `isOriginal` (in the source played, then the item's server sources). A download stores the marked stream's language as the item's `originalLanguage` when the metadata has no language, since it keeps no rows for embedded audio (`storedOriginalLanguage`). Codes that say there is no language (`xx`, `N/A`) count as none (`originalLanguageCode`). `PlaylistManager` puts it on `PlayerItem.originalAudioLanguage` (for a transcode, the language of the one track `TranscodeAudio` chose, which a saved choice can make another), which `TrackPreferences` applies as a start pick (`TrackedItem.audioLanguage`) when nothing was picked, and gives it to `TranscodeAudio` as the language to ask for. The setting's value is `AppPreferences.ORIGINAL_LANGUAGE`; `PlayerSettings.preferredAudioLanguage` is null then and the engines get no global audio language, so mpv reads the item's language from the `MediaItem`'s extras (`startAudioLanguage()` in `mapping/ItemMetadata.kt`) for a forced subtitle file (#1134). A hand pick of audio, or audio turned off, while the series' choice is still read drops the audio pick that read returns |
| [domain/.../playback/rule/OriginalLanguage.kt](../../domain/src/main/kotlin/dev/jdtech/jellyfin/domain/playback/rule/OriginalLanguage.kt) | `originalLanguageCode`: the server's value as a code. TMDB gives "en", OMDb "English, Spanish" (the first is the original, a name is looked up in English) |
| [domain/.../playback/rule/SeriesTrackPreference.kt](../../domain/src/main/kotlin/dev/jdtech/jellyfin/domain/playback/rule/SeriesTrackPreference.kt) | `normalizeLanguage`, `matchSeriesTrack`, `seriesTrackChoice`: finding a stored choice again in the next file. Tested in `:domain:test` |
| [domain/ServerAudioTracks.kt](../../player/local/src/main/java/dev/jdtech/jellyfin/player/local/domain/ServerAudioTracks.kt) | `serverAudioTracks`: the server's audio streams of a transcode as the audio dialog lists them |
| [mapping/TrackPicks.kt](../../player/local/src/main/java/dev/jdtech/jellyfin/player/local/mapping/TrackPicks.kt) | `TrackChoices` (what a dialog lists), `TrackKind.trackType` and `trackKindOf` (our kinds to media3's track types) |
| [mapping/SubtitleFiles.kt](../../player/local/src/main/java/dev/jdtech/jellyfin/player/local/mapping/SubtitleFiles.kt) | Which subtitles of a source load as files, in dialog order, with media3's MIME types |
| [application/.../StreamSwitches.kt](../../application/src/main/kotlin/dev/jdtech/jellyfin/application/playback/service/StreamSwitches.kt) | Quality and transcode audio switches; the latest one wins (a service in `application` since step 18 of #970) |
| [domain/PlaylistManager.kt](../../player/local/src/main/java/dev/jdtech/jellyfin/player/local/domain/PlaylistManager.kt) | Builds each `PlayerItem` with the stream `TranscodeAudio` chose |
| [mapping/Extensions.kt](../../player/local/src/main/java/dev/jdtech/jellyfin/player/local/mapping/Extensions.kt) | `trackName`, `serverTrackName`: the names in the dialogs. The word for a forced track comes from `PlayerTexts.forcedTrack`, so `trackChoices` takes no `Context` (#969) |
| [domain/DeviceSubtitles.kt](../../player/local/src/main/java/dev/jdtech/jellyfin/player/local/domain/DeviceSubtitles.kt) | #853, plain Kotlin: `DeviceSubtitleImport` (the format from the content, the name only when the content says nothing, the check that the text has cues, the 5 MB limit, the copy as `<hash>~.<ext>` in UTF-8 whatever the file's encoding: `decodeSubtitleText` reads a BOM, else UTF-8, else Windows-1252), `DeviceSubtitleList` (the files per item; the same content twice is one track), `deviceSubtitleTrack` (where a device file is in the track list) |
| [DeviceSubtitleFiles.kt](../../player/local/src/main/java/dev/jdtech/jellyfin/player/local/DeviceSubtitleFiles.kt) | #853: the port the view model takes in place of a `Context`; `AndroidDeviceSubtitleFiles` reads the picked document through the content resolver into `cacheDir/device-subtitles` |
| [presentation/DeviceSubtitleTracks.kt](../../player/local/src/main/java/dev/jdtech/jellyfin/player/local/presentation/DeviceSubtitleTracks.kt) | #853: what the view model does with a device file: copy, add it to the playing item (`EnginePlayer.addSubtitleFile` on mpv, else a reload at the same position: `swapInQueue` with `subtitlesChanged`), keep its track selected until the user picks another, never remember it as the series' choice, keep every item's files until the player closes, then delete the copies (Previous back to an item still finds its file); a file picked with no item, or read while the player moved to another item, is not added and shows "Could not read this file"; the sync sheet reads a device file's cues from its copy (`fileOfTrack`). It sees the player's text tracks through `TextTracks` (`PlayerTextTracks` over media3), so its tests use a fake |
| [presentation/PlaylistSwap.kt](../../player/local/src/main/java/dev/jdtech/jellyfin/player/local/presentation/PlaylistSwap.kt) | #853: `swapInQueue`'s playlist replacement at the same item and position; while it puts the same streams in again (a device file on ExoPlayer), `reportsTransition()` is false |
| [domain/AutoSyncSubtitleCueParser.kt](../../player/local/src/main/java/dev/jdtech/jellyfin/player/local/domain/AutoSyncSubtitleCueParser.kt) | Reads SRT, WebVTT, ASS/SSA, TTML cues for the sync sheet |
| [engine/EngineDefaults.kt](../../player/local/src/main/java/dev/jdtech/jellyfin/player/local/engine/EngineDefaults.kt) | The track selector with the preferred languages; mpv takes its parameters |
| [engine/exo/](../../player/local/src/main/java/dev/jdtech/jellyfin/player/local/engine/exo/) | `SubtitleFileMediaSource` (files load beside the stream), `ImageSubtitleFiles` (whole `.sup`/`.mks` files), `SubtitleDelayMediaSource`/`SubtitleDelayMediaPeriod`, `SubtitleOffsetRenderer`, `SubtitleReplaySampleStream` (delay) |
| [engine/mpv/](../../player/local/src/main/java/dev/jdtech/jellyfin/player/local/engine/mpv/) | `MpvSubtitleFiles` (files fetched when wanted), `MpvSubtitleOptions` (style options), track list in `MPVPlayer.kt` |
| [player/core/.../models/](../../player/core/src/main/java/dev/jdtech/jellyfin/player/core/domain/models/) | `ExternalSubtitle`, `SubtitleSyncCue`, `ServerAudioTrack`, `Track` (Cast) |
| [JellyfinDeviceProfiles.kt](../../server/jellyfin/src/main/java/dev/jdtech/jellyfin/server/jellyfin/JellyfinDeviceProfiles.kt) | Subtitle profiles per engine: embed, external, burn-in; mpv's profile under a cap |
| [JellyfinPlayback.kt](../../server/jellyfin/src/main/java/dev/jdtech/jellyfin/server/jellyfin/JellyfinPlayback.kt) | Sends `audioStreamIndex` to the server |
| [SeriesTrackPreferences.kt](../../application/src/main/kotlin/dev/jdtech/jellyfin/application/playback/port/SeriesTrackPreferences.kt) | `getSeriesTrackPreferences`, `saveSeriesTrackPreference`; model in [domain](../../domain/src/main/kotlin/dev/jdtech/jellyfin/domain/playback/model/SeriesTrackPreference.kt), Room in [data](../../data/src/main/java/dev/jdtech/jellyfin/models/SeriesTrackPreferenceDto.kt) |
| [AppPreferences.kt](../../settings/src/main/java/dev/jdtech/jellyfin/settings/domain/AppPreferences.kt) | `preferredAudioLanguage`, `preferredSubtitleLanguage`, `subtitle*`, `subtitleOverrideEmbeddedStyles` |
| [SubtitleStyle.kt](../../core/src/main/java/dev/jdtech/jellyfin/utils/SubtitleStyle.kt) | Settings to ExoPlayer's `CaptionStyleCompat` |
| [settings/.../subtitle/](../../settings/src/main/java/dev/jdtech/jellyfin/settings/presentation/subtitle/) | `SubtitleStyleViewModel` and its State/Action/Event |
| Phone [presentation/player/](../../app/phone/src/main/java/dev/jdtech/jellyfin/presentation/player/) | `TrackSelectionDialogFragment`, `SubtitleSyncDialog(Fragment)` (with "Load from device", whose file picker `PlayerActivity` registers, #853); [SubtitleStyleScreen.kt](../../app/phone/src/main/java/dev/jdtech/jellyfin/presentation/settings/SubtitleStyleScreen.kt) |
| TV [ce/presentation/player/](../../app/tv/src/main/java/dev/jdtech/jellyfin/ce/presentation/player/) | `TvSelectionDialog`, `TvSubtitleDialog`, the CC and audio keys in `TvPlayerKeyHandler`. TV has no style screen: the settings list shows the subtitle style group |

## Rules

- **R6** (engine boundary): `engine/exo` and `engine/mpv` do not use each other, and no other production file uses either; only `engine.di` binds both. An engine feature goes behind `EnginePlayer` (as `setSubtitleDelayMs` does).
- **R1, R2, R3**: no Jellyfin SDK outside `server/jellyfin`. Subtitle delivery, stream types and codecs in the player are our own enums (`dev.jdtech.jellyfin.domain.catalog.model.SubtitleDeliveryMethod`, `MediaStreamType`). Device profile changes go in the adapter.
- **R4**: the player reads and writes the series choice through `SeriesTrackPreferences`, never `ServerDatabaseDao`.
- **R10**: ids are value classes (`ItemId`, `UserId`, `MediaSourceId`, `MediaStreamId` in `domain/.../domain/common/model/Ids.kt`); no `java.util.UUID` and no `String` id in a signature outside the adapter. A random name that is not an id (mpv's subtitle folder, the media session) is not a reason for `java.util.UUID` either: `kotlin.uuid.Uuid.random()` gives the same text ([#930](https://github.com/midasvo/ephyra/pull/930)).
- **R12**: tick conversions only through `Ticks`.
- **R27**: in `player/local` only `engine`, `mapping`, `presentation` and `di` name media3 (and `PlaybackService.kt`, the one allowlisted file). The view model reads `Tracks` and `Format`; a rule in `domain/` or `application` takes our own types, which the view model or `mapping` makes of them (see [player](player.md)).
- Player PRs: run [docs/mpv-checklist.md](../mpv-checklist.md) on both backends. `PlayerInvariantsTest` pins that mpv adds external subtitles off the main thread (#617).
- A change to the series choice table is a Room migration: when CodeRabbit did not review the latest push, it gets an independent review before the merge (AGENTS.md, "Reviews and merging").
- New strings: all 38 languages through the `translate-strings` skill. Subtitle and track strings are in `player/local` and `core` (`ce_subtitle_delay`, `ce_track_sdh`, …).

## How to test it

Unit tests, no device (`player/local`, `data` and `server/jellyfin` have no flavor; `core` has `libre`):

```bash
./gradlew :player:local:testDebugUnitTest --tests '*Subtitle*' --tests '*Track*' --tests '*AudioChoice*' --tests '*SwitchFailureText*' --tests '*PlayerInvariantsTest'
./gradlew :domain:test --tests '*SeriesTrackPreference*' --tests '*OriginalLanguage*'
./gradlew :application:test --tests '*MediaRepositoryImplTest' --tests '*TrackPreferences*' --tests '*TranscodeAudio*' --tests '*SessionTrackPicks*' --tests '*StreamSwitches*' --tests '*OriginalAudioLanguage*'
./gradlew :data:testDebugUnitTest --tests '*RoomStoredReadsTest'
./gradlew :server:jellyfin:testDebugUnitTest --tests '*JellyfinDeviceProfilesTest' --tests '*PlaybackSourceMappingTest'
./gradlew :core:testLibreDebugUnitTest --tests '*SubtitleStyleTest'
```

They cover: series matching (`SeriesTrackPreferenceTest` in `domain`, `ServerAudioTracksTest`, `MediaRepositoryImplTest`, `RoomStoredReadsTest`, `PlaylistManagerAudioChoiceTest`), the order of reset, read and apply and what a pick is remembered as (`TrackPreferencesTest`, `SessionTrackPicksTest`, `TranscodeAudioTest` in `application`; `TrackKindTest`), names (`TrackNamesTest`), files (`SubtitleFilesTest`, `DeviceSubtitlesTest`, `DeviceSubtitleConfigurationsTest`, `DeviceSubtitleTracksTest`, `PlaylistSwapTest`, `ImageSubtitleFilesTest` with `src/test/resources/subtitles/`, `SubtitleFileMediaPeriodTest`, `MpvSubtitleFilesTest`), delay (`SubtitleDelayMediaPeriodTest`, `SubtitleReplaySampleStreamTest`), sync cues (`AutoSyncSubtitleCueParserTest`), mpv style (`MpvSubtitleOptionsTest`).

On the test server ([docs/dev-environment.md](../dev-environment.md), `tools/test-server/setup.sh`, the `test-server` skill):

- **Tracks Movie**: two audio tracks (English stereo, Dutch 5.1), two embedded subtitles (one forced), an external `.de.srt`.
- **Image Subs Movie**: PGS and VobSub. Set a quality cap of 1.5 Mbps to make it transcode: that tests image subtitles delivered as files.
- **Tracks Show**: two audio tracks (`dut`-tagged Dutch); with the 1.5 Mbps cap, the series audio choice on a transcode.
- **Und Audio Show**: an audio track tagged `und`.

For the per-series choice and the ASS override, generate the series in [docs/track-test-series.md](../track-test-series.md) (Track Test, Other Show and Subtitle Style Test; `scripts/make-track-test-series.sh`, needs `ffmpeg`) and add them to a TV shows library by hand: `setup.sh` does not. That doc has the step lists. The audit rows PLY-33 to PLY-47 in [docs/audit/checklist.md](../audit/checklist.md) list what to look at.

Emulators: the `test-devices` skill. `scripts/avds.sh start <name>` uses software rendering, which mpv needs. Switch the backend under Settings → Player. Mute the emulator first.

The mpv checklist asks for the same item on both backends: resume with the audio and subtitle buttons enabled, a seek, the media session, the refresh rate vote, backing out. Write down what differs.

## Before a PR

```bash
./gradlew ktfmtCheck
./gradlew :architecture:test
./gradlew :application:test :player:local:testDebugUnitTest :data:testDebugUnitTest :server:jellyfin:testDebugUnitTest
./gradlew :app:phone:compileLibreDebugKotlin :app:tv:compileLibreDebugKotlin
python3 .claude/skills/translate-strings/scripts/check-translations.py   # when strings changed
```

Add `:app:phone:compileProprietaryDebugKotlin` when Cast's `Track` or `TrackFormatter` changes. Then the mpv checklist on both backends.

## Decisions and history

- [#19](https://github.com/midasvo/ephyra/issues/19): PGS, VobSub and DVB delivered without a transcode.
- [#24](https://github.com/midasvo/ephyra/issues/24): subtitle style settings.
- [#115](https://github.com/midasvo/ephyra/issues/115), [#120](https://github.com/midasvo/ephyra/issues/120): audio and subtitle choice per series; audio is never remembered as off.
- [#296](https://github.com/midasvo/ephyra/issues/296): the saved choice is applied with the first track selection.
- [#300](https://github.com/midasvo/ephyra/issues/300), [#308](https://github.com/midasvo/ephyra/issues/308): "Override embedded styles", and the style reaching mpv.
- [#451](https://github.com/midasvo/ephyra/issues/451): readable track names, the same on both backends.
- [#580](https://github.com/midasvo/ephyra/issues/580), [#834](https://github.com/midasvo/ephyra/issues/834): the series choice and the preferred language sent to the server for a transcode.
- [#596](https://github.com/midasvo/ephyra/issues/596), [#726](https://github.com/midasvo/ephyra/issues/726): audio switch during a transcode; picks kept for a movie; the latest switch wins.
- [#597](https://github.com/midasvo/ephyra/issues/597), [#613](https://github.com/midasvo/ephyra/issues/613): embedded text and image subtitles offered during a transcode.
- [#612](https://github.com/midasvo/ephyra/issues/612): mpv's capped profile never lets the server burn in a subtitle.
- [#617](https://github.com/midasvo/ephyra/issues/617), [#711](https://github.com/midasvo/ephyra/issues/711): subtitle files load off the main thread and only when wanted.
- [#1215](https://github.com/midasvo/ephyra/issues/1215): "Original language" as the preferred audio language. Ephyra picks the track itself instead of following the server's default track: its preferred language is an app setting, not the user's server setting, and a direct stream plays whatever track the engine selects. Downloads keep the language (schema 24). Cast follows in [#1225](https://github.com/midasvo/ephyra/issues/1225): see the [cast](cast.md) guide.
- [#619](https://github.com/midasvo/ephyra/issues/619), [#650](https://github.com/midasvo/ephyra/issues/650): subtitle delay and sync sheet; cues after a seek with a delay.
- [#1223](https://github.com/midasvo/ephyra/issues/1223): the phone's subtitle sheet opens on the track list, or on the tab used last while the player screen lives (`BasePlayerActivity.subtitleSheetTab`; a player screen opened again from the notification starts on the list; the sync tab only while a subtitle plays). Picking a track stays on the list; it used to jump to the sync tab and open there next time.
- [#833](https://github.com/midasvo/ephyra/issues/833): toggling the ASS override during mpv playback.
- [#853](https://github.com/midasvo/ephyra/issues/853): a subtitle file from the device, phone only, for the playing item only (not kept for the next time it plays). Any MIME type in the picker, since providers give subtitle files all kinds; the player checks the file itself.
- [#750](https://github.com/midasvo/ephyra/issues/750): the series choice through the repository, not the DAO. [ADR 0001](../architecture/adr/0001-ports-and-adapters.md), [ADR 0002](../architecture/adr/0002-hexagonal-ddd.md).
- [TV ADR 0004](../tv-research/adr/0004-tv-player-ui.md): TV track dialogs call the shared `switchToTrack()`.

## Pitfalls

- **A transcode drops the tracks inside the file.** The server extracts them and lists each with its own URL; they must be loaded as files (`subtitleFiles`, #597, #613). For direct play the server can list the same URLs, so they would show twice: only transcodes take them.
- **A forced track becomes a forced file in a transcode (#1134).** Delivered apart, the stream's own tracks keep their forced and default flags; real sidecar files have none. mpv shows a forced file by itself (`MpvSubtitleFiles.defaultSubtitleFile`) only in the audio's language, as mpv's `subs-fallback-forced` and ExoPlayer do. Before #1134 any forced file was shown, so a quality switch with English audio turned on the forced Dutch track of Tracks Movie.
- **The first subtitle request of a transcode can take minutes**, until the server has extracted every track. ExoPlayer stalled in BUFFERING and mpv lost the tracks (#711). Never let a subtitle file hold up the video.
- **media3 draws nothing from a whole image subtitle file**: it expects one picture per sample. `ImageSubtitleFileParser` splits `.sup` and Matroska files (#613).
- **Language codes differ**: `en` (ExoPlayer), `eng` (mpv), `dut` (Matroska), `nld` (server). Compare through `normalizeLanguage` (#580).
- **mpv draws subtitles itself**: ExoPlayer's `SubtitleView` style never reaches it; it gets `MpvSubtitleOptions` (#308). mpv applies a style change while it plays, ExoPlayer on the next playback.
- **Changing `sub-ass-override` while mpv plays loses a cue** unless the track is selected again (`MpvSubtitleOptions.kt`, #833).
- **A positive delay** left cues missing after a forward seek (#650) and kept the item on its last frame for the delay (#619). The delay belongs to the playing item only; the next item starts at 0.
- **On a downloaded (LOCAL) source every subtitle row is a sidecar file**, whatever `isExternal` says (`mapping/SubtitleFiles.kt`).
- **A track with neither language nor title cannot be found again**: it is not remembered (`TrackPreferences.remember`).
- **mpv lists subtitle files after the stream's tracks**, so the item's track count changes and the choice is applied again (`trackPreferenceKey`).
- **The saved rows hold media3's numbers.** `SeriesTrackPreference.trackType` is `C.TRACK_TYPE_AUDIO` (1) or `C.TRACK_TYPE_TEXT` (3), as Room stores them; `TrackKind.storedType` keeps those numbers, and `TrackKindTest` fails if the two part. Changing them is a Room migration.
- **A device file's copy can belong to two items**: it is named after its content. So copies are deleted only when the player closes (`DeviceSubtitleTracks.close`), and the leftovers of a player that never closed when the next one starts; a copy that is there is not written again.
- **Opening the file picker leaves the player activity**, which would go to picture-in-picture (`onUserLeaveHint`, auto-enter). `PlayerActivity.pickingDeviceSubtitle` keeps it out while the picker is open.
- **mpv drops a subtitle file's title when its path ends in it** (`createTracksGroupfromMpvJson`), and a device file's track is found by its title. So the copy is named after its content (`<hash>~.srt`), never after the file on the device (#853).
- **A device file on ExoPlayer reloads the same stream; on mpv it does not.** ExoPlayer's subtitle files are sources merged with the stream's, so `swapInQueue(items, subtitlesChanged = true)` sets the playlist again; ExoPlayer reports a transition to the same item from inside `setMediaItems`, and `PlaylistSwap` keeps that from owing a second playback start (`PlaylistSwapTest` runs it on a real ExoPlayer) (a transcode is asked for again at the same position, as after a seek). On mpv that reload of the same file reached READY with the duration and seekability unknown (00:00, no seek buttons), so `EnginePlayer.addSubtitleFile` adds the file to the one that plays (`MPVPlayer.addSubtitleFile`, `MpvSubtitleFiles.add`); MPVPlayer keeps such files per media id for a later load of the item.
- **mpv lists an item's tracks in steps**, and `TrackPreferences` applies the item's choice again each time the count changes, which reset a device file selected the step before. `DeviceSubtitleTracks` keeps the device file as the item's subtitle until the user picks another track, and selects it again after every such step.
- **The content decides a device file's format, not its name.** A `.srt` that holds WebVTT or ASS is read as what it holds, and the copy gets that extension and MIME type: media3 picks its parser by the MIME type, and a wrong one finds no cues. The name decides only when the content shows none of the formats, and the cue check then refuses most such files.
- **UTF-16 without a byte order mark is refused as "not a subtitle file".** `decodeSubtitleText` knows UTF-16 by its BOM only; without one the bytes read as UTF-8 or Windows-1252 with a zero byte between letters, and no format is found. Such files are rare; the user can save the file as UTF-8.
- **Emulators** cannot run mpv with host GPU rendering (`docs/dev-environment.md`); on Android 17 images ExoPlayer cannot decode H.264.
