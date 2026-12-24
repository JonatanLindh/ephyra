# ADR 0004: A download names its version

**Status:** Accepted (2026-12-23, #1294). All seven decisions are built, in the three PRs of the
order below. What the third one left out is under "What the third PR found".

## Context

An item can have several versions on the server (a 2160p and a 1080p file merged into one item).
The player lets the user pick one (`VersionDialog`). A download cannot: `DownloadQualityDialog`
gives only a bitrate cap, and `DownloaderImpl.downloadItem` takes the first source the server
answers with.

Two things follow from that, both checked against the test server's Versions Movie (720p at
3.9 Mbps, 360p at 1.9 Mbps):

- "Original" always downloads the default version. The other file cannot be had as it is.
- A cap between the two versions transcodes the first one. The server marks the 360p file as
  playable under the cap, but leaves it second in the list, and the app never looks past the first.
  On a small server that is a slow transcode of a 4K file while a file that fits is already there.

A first design put the versions above the caps in one dialog. It left open which file a cap
converts: the dialog asked "how small" and the app guessed "which file". This ADR removes the guess
where there is a dialog, and gives it one rule where there is none.

What exists already: `Downloader.downloadItem` has an overload with a `MediaSourceId`, the download
path and the trickplay sheets are per source (#860), a movie or episode carries its versions in
`sources` (name, size, bitrate), the size of a capped download is estimated
(`estimateCappedDownloadSize`), and Smart Downloads repeats the cap of the series' most recent
download (`SmartDownloads.kt`).

What limits the design:

- One item has one download. The item tables have the item id as primary key and the queue dedups
  by it (#718, ADR 0003).
- Versions are not always the same film at another quality. Jellyfin also merges a theatrical and
  an extended cut into one item, so the app may not swap one version for another freely.
- Each episode has its own source ids. A choice made for one episode names nothing in the next.

## Decisions

1. **The dialog lists outcomes.** For the item it builds one list of what can end up on the
   device, each entry with its size and where it comes from:
   - every version as it is ("File on the server", its size);
   - every cap below the smallest version's bitrate, converted from that smallest version
     ("Converted from the 1080p file", an estimated size).

   A cap that a version already fits under is not listed: its outcome is that file, which is
   already in the list. An item with one version gets the same dialog (the original, then the
   conversions). The list is a pure function in `domain` (`domain.downloads.rule`) over the item's
   versions and the caps the server can apply; the dialog only draws it.

   Why the smallest: converting a 1080p file is far lighter for the server than converting a 4K
   one, and the result looks the same. Whether "smallest" compares resolution before bitrate is
   settled with the rule's tests.

2. **A download carries a version next to its cap.** Every entry of the list names its source and
   its cap, so nothing is guessed after the tap. `DownloadFacts` and `DownloadEvent.Enqueue` get
   `sourceId: MediaSourceId?` (null: no version named, see 4 and 5). It travels the same way as
   `maxBitrate`: `DownloadQueuePort.enqueue`, the pending row (a nullable column, schema 26),
   `Downloader.PendingDownload`, and `startDownload`, which calls the overload that takes the
   source. A resume keeps reading the source from its stored row, as today.

3. **One download per item stays.** A second version of an item that is downloaded or queued is
   not offered; the user removes the download first. Keeping two versions of one item would need
   new keys for the item tables and the queue, and nobody asked for it.

4. **A download without a dialog copies the nearest earlier choice.** Smart Downloads and the
   episodes of a season after the first have a choice to follow: the series' most recent download,
   or the entry picked for the season's first episode. The next episode takes the version most
   like that one, with the same cap:
   1. the version with the same name (Jellyfin names a version after the file's suffix, which is
      usually the same across a season, and which keeps a cut: extended stays extended);
   2. otherwise the same resolution, then the closest bitrate;
   3. with one version, that one.

   This is one rule in `domain`, used by `SmartDownloads` and by the season download. There is no
   setting for it: a fixed preference (smallest, largest) is wrong for someone with three files,
   and the right answer differs per series. Smart Downloads only runs for a series that has a
   download, so there is always a choice to copy.

5. **A quality set in Settings is a cap, and takes a file that fits.** With the setting (#1241)
   there is no dialog and no earlier choice. The default version when it fits under the cap.
   Otherwise, of the versions with the default version's runtime: the one with the highest
   bitrate under the cap, downloaded as it is; when none fits, the one with the lowest bitrate,
   converted. A version with another runtime (more than five seconds apart) is another cut and is
   never picked this way. "Original" in the setting stays the default version. Until decision 2
   is built this rule (`downloadSource`) also decides for a cap picked in the dialog.

6. **A named version that is gone fails the download.** It does not fall back to the default
   version: the user may have picked the small file because the large one does not fit. The failure
   has its own text, and Retry asks the server again. A download that was under way is held to
   the same: a resume asks for the version it was writing. When the server has other versions
   but no longer that one, the download fails as gone and its partial file is removed, because
   it can never be finished. When the server answers with no version at all, it fails without
   one and the partial stays. A retry that names another version, or has another cap, drops the
   partial and starts fresh; a start that names the partial's own download is a recovery and
   resumes it
   (#1304).

7. **The Downloads screen says what was taken.** Each download shows its version, and that it was
   converted when it was ("1080p", "720p, converted"). Decisions 4 and 5 pick without asking, so
   this is where a pick the user did not want is seen and removed.

## What the second PR found

- A season's episode rows open the dialog for one episode, but the episodes of a season list
  carry no versions, and `SeasonAction.DownloadEpisode` has no version. Those rows keep the list
  of caps and leave the version to decision 5, until decision 4 is built.
- With "Convert Dolby Vision downloads" on, a Dolby Vision version is converted by the server
  though no cap asks for it. Its row says so in place of "File on the server" and shows no size,
  because what comes out cannot be estimated (#1308, `DownloadOption.dolbyVisionConverted`). The
  row goes by what the download profile converts: HEVC in a Dolby Vision range. A server type
  that cannot convert sends the file, and the row says that. Whether this user may convert on
  the server is not known to the dialog, as with the capped rows.
- `Downloader.downloadItem` had two forms, with and without a source. It has one now, with an
  optional version, and asks the server once per start instead of twice.
- `DownloadFacts` and the pending row carry the version; the row of a download in progress does
  not need it, because a resume reads the source row.

## What the third PR found

- The earlier choice needs nothing new in the queue. When a download of an episode names no
  version, the downloader looks up the series' nearest earlier download itself
  (`earlierVersionFor`): one still in progress, otherwise the one that finished last. That covers
  Smart Downloads, a season, a show and an episode row in a season list with one rule.
- The choice is repeated only when the cap is the same. Another cap is a new choice, and decision 5
  picks. Without that, a quality set in Settings would convert the large version an old download
  took, while a file that fits is there.
- A stored download did not keep its video stream, so it now keeps the height, the bitrate and
  whether the server converted it (`sources.videoHeight`, `bitrate`, `transcoded`, schema 27). A
  download from before has only its name: it matches by name or not at all.
- The height is kept as the resolution the frame is named after, by its width as well as its
  height (`resolutionOf`), so a film in a wide frame (1920 by 800) or a cinema frame (4096 by 1716)
  counts as 1080 or 2160 and compares as equal to a 16:9 version of that resolution.
- Of several downloads in progress, the one started last is followed (the highest download id).
  Two versions of one name are told apart by height and bitrate.
- The season and show dialog lists the outcomes of the first episode it will queue, read from the
  server when the question opens (`DownloadPrompt.Loading`, then `Quality(first)`), with a note
  that the sizes are that episode's. That episode names the version picked; the others name none
  and follow it through the rule above, because it is started first. When the episode cannot be
  read, the dialog lists the caps only.
- An episode row in a season list still opens the dialog with caps only.
- Smart Downloads removes watched episodes before it queues the next. When a pass removes the
  series' nearest download, the next episode would follow another or nothing. Until #1309 it
  read the versions of the first episode it would queue and named the one most like the nearest
  download, and a version named that way was stored as taken: when that episode lacked the
  version, the ones after it followed what it took. See "What #1309 changed" below.
- A download that took its version after an earlier one keeps what it was meant to be like
  (`sources.likeName`, `likeHeight`, `likeBitrate`, also schema 27), and the next download is
  compared with that before with what was taken (`asEarlierVersion`). So the choice is handed
  down unchanged: an episode that lacks the version chosen and takes another does not change
  what the rest follows, and the chosen download may be removed. The nearest download is still
  the reference, so the cap is the latest one. A comparison that found no version is not kept:
  that download is then the reference with what it took.
- When the episode the season dialog listed is no longer the first to queue, the new first takes
  what the pick was like with it into the queue (#1309, below).
- A portrait frame is named after its short side, and a width alone is enough to name a frame.
- A read of the first episode that answers after its question was closed is dropped
  (`EpisodeDownloadPrompts.askQuality`: each question has a number, and a read answers only the
  question it was started for).
- The Downloads screen names the resolution ("1080p", "Converted from 1080p"), not the version's
  name: for an item with one version the name is the file's name. A download from before schema 27
  shows nothing.
- Checked against a server with several versions per episode since #1309: the test server's
  Versions Show.

## What #1309 changed

A caller that knows what a download should be like no longer names a version for it. It hands
the comparison to the queue, and the downloader does the rest at the start.

- `DownloadQueuePort.enqueue` takes `like: EarlierVersion?` next to the version id. It travels as
  the version id does: `DownloadEvent.Enqueue`, `DownloadFacts.like`, the pending row
  (`pending_downloads.likeName`, `likeHeight`, `likeBitrate`, schema 28) and
  `Downloader.downloadItem`.
- `DownloaderImpl` compares it with the episode's own versions when the download starts, in place
  of the lookup of the series' nearest download, and stores it with the download. So an episode
  that lacks the version takes its closest and still hands the choice down. It says nothing for a
  download that names its version.
- Smart Downloads reads what the nearest download says (`asEarlierVersion`) before it removes
  anything and passes it with every episode it queues. It no longer reads an episode's versions
  from the server, and it no longer keeps a download back when that read fails: a queued episode
  that starts a pass later, with the nearest download gone, still has the choice.
- The season and show dialog does the same when the episode it listed is no longer the first:
  the new first names no version and takes what the pick was like. `versionToRepeat` and
  `versionMostLike` are gone.
- Once the series' last download is gone, the choice lives in queue entries only (#1326). Two
  paths that rebuilt an entry without it now keep it: Smart Downloads reads the choice of the
  newest entry of the series that holds one when no download is left, so an episode it queues
  again after a failed start keeps it; and a partial restored at process start takes the
  comparison of its source row (`ActiveDownload.like`, `DownloadEvent.RestoredPartial`), for a
  start that has to pick again because the partial's version is gone. Still open: a start that
  fails with no sources drops its pending row, so after a restart the choice is gone unless
  another stored entry or download of the series holds it.
- Seen before the change on the test server's Versions Show (five episodes; the second and the
  fourth have only 720p, the others 360p as well), with Smart Downloads keeping one episode ready
  and the first episode downloaded as 360p: the fourth took 720p and stored nothing it was meant
  to be like, and the fifth then took 720p, though it has 360p.

## Consequences

- A Room migration (25 to 26, and 27 to 28 for #1309), so the PR gets an independent review.
- New strings (where an entry comes from, the failure text, the Downloads screen's line) in all 38
  languages.
- `DownloaderImpl` no longer takes the first source: it is given one, or asks the rule of
  decision 5.
- Decision 4 matches on the stored download's name and cap, which `StoredSource` has. Matching on
  resolution needed a second migration (26 to 27), see above.
- Decision 5 needs each version's runtime, which `ItemSource` does not carry yet.
- `isTranscode` in `DownloadQueue.startDownload` looks at every source for Dolby Vision; it has to
  look at the version being downloaded.
- The player needs no change: a finished download is played from its `LOCAL` source, whichever
  version it is, and the reports already name the stored source id.

## To check before building

- Done: with the app's download transcoding profile (a `ts` stream over HTTP) the server answers
  with every version, a convert URL for each one over the cap, and the file for each one under
  it. The default version stays first either way.
- The Versions Movie in the app: a cap between its two versions transcodes the first today.

## Considered and not chosen

- **Versions above the caps, in two sections.** The smallest change, but it does not say which
  file a cap converts.
- **File first, convert on request** (a file row downloads it, an arrow opens the conversions of
  that file). The only design that lets the user convert the large file, at the cost of a second
  step. It draws the same list as decision 1, so it can replace it later without changing what a
  download carries.
- **A setting for Smart Downloads** (smallest, largest, default). See decision 4.
- **Following the version chosen for playback.** The player asks for the version on every play and
  does not remember it.

## The order of the PRs

1. `fix`: the rule of decision 5 and `DownloaderImpl` using it. No screen, no schema.
2. `feat`: the outcome list, the version through the queue and the pending row, the dialog
   (decisions 1, 2, 6).
3. `feat`: Smart Downloads and the season download copy the earlier choice, and the Downloads
   screen shows the version (decisions 4, 7).
