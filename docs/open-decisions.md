# Open decisions

Design questions raised by the 2026-07-23 codebase audit that were deliberately **not** fixed,
because each one changes visible behaviour and the intended behaviour is a product call rather
than a bug. Everything else the audit found shipped in `v1.1.0-ce.1`, when the app was still
called Findroid CE.

The two below were checked against `main` on 2026-12-16 and are still as described. Neither has an
issue yet; when one is decided, open an issue for the work and remove it here. A third, setup-02
(the active user can delete themselves), was decided in code: the delete asks the server to end
the session, which fails silently when the server does not answer, and clears the current user and
the token (#334).

## data-02 — `OnConflictStrategy.IGNORE` on the download inserts

`insertMovie` / `insertShow` / `insertSeason` / `insertEpisode` all use `OnConflictStrategy.IGNORE`.
Metadata for an already-downloaded item is therefore never refreshed when it is downloaded again.

That may well be intentional — never silently overwrite local rows while a download exists.
Switching to `REPLACE` visibly changes re-download behaviour.

**Decision needed:** should re-downloading refresh metadata (`REPLACE`, or an explicit update path),
or is freeze-on-first-download the intent?

## data-04 — `File(path).length()` on every list render

Called per source per render, and silently returns 0 when the file has gone missing.

The real fix is persisting the size at download completion, which needs a schema column plus a write
in `DownloaderImpl` — touching the same tables as data-02. **Proposal:** fold this into the next
schema bump together with the outcome of data-02, rather than fixing it in isolation.
