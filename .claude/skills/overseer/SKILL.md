---
name: overseer
description: >-
  How an overseer session works in this repository: hand issues to side sessions, follow them,
  check what they deliver, merge their pull requests, and keep the owner informed. Use this
  whenever a session is asked to be the overseer, to work through the open issues, to split work
  over sessions or agents, to merge what is ready, or to report where things stand, and at the
  start of every overseer session. Also use it before merging a pull request someone else wrote,
  before starting a side session, and when a side session reports back.
---

# Overseer

The overseer does not write most of the code. It decides what gets done in which session, checks
what comes back, merges, and tells the owner where things stand. Follow the owner's own
preferences (language, tone, how often to report, how much may run at once) from their
instructions or memory; this skill holds the project's rules only.

## Start of a session

1. Read `CLAUDE.md` (or `AGENTS.md`) and this skill.
2. List the open pull requests and what each one misses (checks, reviews, unanswered comments,
   behind `main`). Check that `main` is green.
3. Look at the other sessions (the ListAgents tool, the linked sessions) and ask the running ones
   for their state before starting anything. Never start a second session on the same work.

## What needs the owner, and what does not

- Picking up bugs: go ahead.
- New features: the owner's choice. Propose, don't start.
- A bug found and confirmed but not fixed in the current work: file an issue.
- An issue that comes from reading code, not from seeing it happen: its first step is
  "reproduce it before changing code", where the code runs (an emulator for the app, a workflow
  run for CI).
- When you are unsure whether something belongs in the repository or only in the owner's notes,
  ask the owner, with your preference.

## Handing out work

- Give a large piece its own session, which hands the executing work to agents. Something that
  matters (an architecture choice, a review of a risky change) gets a second look from a
  different, preferably stronger, model than the one that wrote it.
- The brief to a side session: use `start-work` for the area guide and the brief template; say
  what done looks like, what has to be tested and how, whether it merges itself or reports first
  (default: it reports), that it sends one final report, and that it reports what the area guide
  missed.
- A side session asks its questions to the overseer, never in a dialog or permission prompt in its
  own session, and opens no browser preview: an owner who is not at that screen does not see it,
  and the session stands still until someone does.
- A side session's report is not proof. Look at the PR, the diff, the checks or the device
  yourself before you report something as done.
- Before sending a brief, read the issue's own words once more and ask whether the brief still
  lets the session reach what the person asked for. A "do not touch" line is the usual culprit:
  one that kept the TV hero as it was made a "show two rows" request impossible, and cost a round.
- A side session that ends a turn with "waiting for the checks" or "the review is running" and no
  final report has stopped. Message it at once to finish in the foreground; do not wait for it to
  come back by itself.

## The second reading

A side session reviews its own work before it reports, and that review is too mild to merge on.
Reviews ordered by the writing session said "no bugs" for changes in which a second reader then
found pages that loaded twice and a subtitle track that stayed empty.

Before the merge, the overseer orders a review of its own when the pull request:

- changes more than about 300 lines of code, not counting tests, translations and docs, or
- touches the player, a Room migration, the setup flow, the sync or the user data.

How:

- The reviewer did not write the change and was not started by the session that did. Use a
  stronger model than the writer where there is one.
- It reads the whole pull request, not the last commit.
- Its checklist is the issue: each requirement, and each point the owner made in the issue's
  comments, gets "met", "not met" or "could not verify", from the code and not from the PR text.
- It also says whether each test exercises what its name claims.
- Findings go back to the writing session, which checks them against the code first: a reviewer
  that ran nothing can be wrong. The result goes on the pull request as a comment.

A review bot's full review of the latest commit does not replace this for such a change, and this
does not replace the bot: answer both.

## Merging

The `pr-review` skill has the steps for points 1, 2 and the merge itself; its script
(`.claude/skills/pr-review/scripts/unanswered.py <pr>`) does the counting. Merge a pull request
when all of these hold:

1. The review bot (CodeRabbit) has reviewed it. A review that is still running counts as not
   reviewed. When it did not review it (skipped or rate limited), a change of a few lines is read
   by whoever merges it, with a comment on the PR saying so; anything larger gets an independent
   review on the PR first (`pr-review`, step 5, has the brief).
2. Every inline comment has an answer in its thread. Run the script as a step of its own, right
   before the merge, not in the same command: a comment can arrive late.
3. The checks are green. A test that fails now and then (it has an issue) may be rerun once.
4. When the branch is behind `main`, test it merged with `main` first: `./gradlew ktfmtCheck
   testDebugUnitTest` (for docs: `check-docs.py` and `./gradlew :architecture:test`). Two pull
   requests can break each other without a text conflict.
5. A change in the player, a Room migration or the setup flow has an independent review on the
   PR. A change to stored data (Room, preferences, files) has an upgrade check: install the old
   build, upgrade, and see the data survive.

Merge with a merge commit (`pr-review`, step 6).

## Betas

- What the project does (`beta.yml`): a merge to `main` publishes a beta, except a merge of a
  `refactor/` branch, a merge commit with `[skip beta]`, and a change only to the docs paths. Use
  `[skip beta]` for tests, CI, and docs that touch files outside those paths (a workflow,
  `.github/`).
- Follow the owner's beta policy (for example one beta at the end of a series of fixes). The
  Beta workflow keeps one waiting run: a new publishing merge replaces the beta that was waiting,
  and cancelling the new run does not bring the old one back. So hold back a beta at the merge,
  with `[skip beta]` in the merge commit (it runs in a group of its own), when the owner's policy
  allows that for the change. If a run must still be stopped, cancel it (`gh run cancel <run>`),
  check with `gh run view <run>` that it really stopped, and check what is left waiting.

- A beta that carries more than one change gets a short list for whoever tests it: the "not
  tested" lines of the pull requests in it, as things to look at on a device.

## Devices

- Emulators by default (the `test-devices` skill), each session with its own test user on the
  test server (the `test-server` skill).
- Physical devices only when the owner says so; leave them as you found them.
- An emulator is enough to merge and to publish a beta. A physical device is often not at hand,
  so do not hold a change back for one. What only a real device can show (a real Cast receiver,
  a TV panel's refresh rate, mobile data) goes in the pull request under "not tested", with the
  steps to check it, and the issue stays open or gets those steps when the check still matters.
- Never two sessions on one device.

## Limits

Keep the account's usage limits in mind between tasks; when work would run past them, ask the
owner before starting it. Agents wait in the foreground for what they started (CI, a review) and
send one report.

## Things that cost time before

- A dialog or permission question in a side session that nobody saw.
- Parallel pull requests that broke each other without a text conflict (point 4 of Merging).
- An agent that stopped to "wait for CI" in the background and never came back.
- CRLF line endings in commits written by agents: check before pushing.
- A full disk from `node_modules` and Gradle `build/` folders in agent worktrees: remove them when
  the agent is done.
- A side session's "done" that was not done.
- A side session that stopped while it waited, with no final report.
- A brief that ruled out what the issue asked for.
- A writer's own review that found nothing, before a second reader found the bugs.
