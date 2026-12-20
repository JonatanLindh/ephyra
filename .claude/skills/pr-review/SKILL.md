---
name: pr-review
description: >-
  Deal with the reviews on an Ephyra pull request and merge it: wait for the CodeRabbit review,
  check each finding against the code, answer every inline comment in its thread, get an
  independent review when the bot did not review the latest commit, and merge once nothing is
  left. Use this after opening a pull request or pushing to one, whenever someone asks to answer,
  address or reply to review comments ("what did the bot say", "deal with CodeRabbit"), and before
  every merge, also of a pull request someone else wrote.
---

# PR review

These are the steps behind the review and merge rules in `AGENTS.md` ("Commits and Pull
Requests"). The script `scripts/unanswered.py` does the counting: it lists the bot comments
without an answer and says whether the bot reviewed the latest commit.

```bash
python3 .claude/skills/pr-review/scripts/unanswered.py <pr>
```

On Windows without WSL, use `python` or `py -3` if `python3` is the Microsoft Store alias.

| Exit | Meaning |
| --- | --- |
| 0 | Nothing left: every bot comment has an answer and the bot reviewed the latest commit. |
| 1 | A bot comment has no answer, or the bot is still reviewing the latest commit. |
| 2 | The script could not run (`gh` missing or not logged in, no such PR). |
| 3 | Nothing unanswered, but the bot did not review the latest commit: step 5. |

Besides the comments that block a merge, it lists threads where the bot wrote again after your
answer, and findings that sit only in a review body. Neither blocks, but read both.

## The bot

CodeRabbit (`coderabbitai[bot]`, check "CodeRabbit") reviews every ready-for-review pull request,
but not a draft. Its review body has a "Prompt to fix all issues" block, and some findings live
only in the body (nitpicks, outside-diff and architecture findings), with no thread to reply in.
It often answers your reply in the thread, and sometimes resolves the thread itself. It can skip a
review, for example when it is rate limited: it says so in a comment, or posts nothing. After a
push with nothing new to say, it posts no review either, but its check summary says "Review
completed"; the script counts that as reviewed.

A green CodeRabbit check means the bot finished. Review its findings before merging.

The script knows the bot by its login, in `BOTS` at the top of the file. A second review bot
goes there too.

## 1. Wait for the review

CodeRabbit reviews a pull request a couple of minutes after it opens, and again after each push.
Run the script. While the bot is `reviewing`, wait in the foreground and run it again;
`gh pr checks <pr> --watch` waits for every check, the bot's included. When the script says
`inactive` right after a push, the bot may not have started yet: give it five minutes before you
treat the commit as unreviewed.

After many pushes in a row, CodeRabbit pauses: its check says "Review paused" and the script says
`skipped`. Ask for a review of the latest commit with a PR comment, `@coderabbitai review`
(`@coderabbitai resume` turns its automatic reviews back on), and wait again. Only when it
still doesn't review the commit, go to step 5.

## 2. Check each finding against the code

For every comment the script lists, read the whole comment, not only its title:

```bash
gh api repos/midasvo/ephyra/pulls/comments/<id> --jq .body
```

Then open the file at that line on the PR's head and decide. The bot is often wrong or
theoretical: it misses that a setting only exists on phones, that a value cannot be null there,
or that the code it worries about runs once. A finding ends in one of three ways:

- **It holds and belongs to this PR.** Fix it, commit, push. Don't add code only to make a
  comment go away.
- **It does not apply.** Say why, with the fact the bot missed. Disagreeing with a reason is a
  complete answer.
- **It holds but is outside this PR.** File an issue (`gh issue create`) and link it in the reply.

Read the whole review body for findings that have no inline thread. Check them against the code
too. The script reports the review ID when it recognises a section of body-only findings. The PR's
Conversation tab also shows the full review.

```bash
gh api repos/midasvo/ephyra/pulls/<pr>/reviews/<review-id> --jq .body
```

When one needs an answer (a wrong
architecture finding, a nitpick you won't take), answer them together in one PR comment
(`gh pr comment <pr> --body-file <file>`).

## 3. Answer in the thread

```bash
gh api repos/midasvo/ephyra/pulls/<pr>/comments/<id>/replies -f body='Fixed in 1a2b3c4d5: ...'
```

- Push before you reply, so the commit you name exists on GitHub. Name it by its short hash.
- Keep it to what changed or why not, in a sentence or two. Run it through the `humanizer` skill
  (embedded mode).
- A body with an apostrophe breaks a single-quoted shell string: write it to a file and pass
  `-F body=@<file>`.
- When the bot writes again after your answer, read it. An acknowledgement needs nothing. A new
  argument gets an answer like any other comment.

## 4. After every push

A push brings a new review. Go back to step 1 for the new head commit and answer that review too.

## 5. When the bot did not review the latest commit

The script exits 3 when the bot did not review the latest commit (skipped, rate limited, inactive). Don't
merge on the green checks alone. What it takes depends on the change:

- **A few lines, outside the areas below.** Whoever merges reads the diff of one commit, the SHA
  the script printed: `git fetch origin main pull/<pr>/head` and `git diff origin/main...<sha>`. They
  say so in a PR comment: which commit the bot did not review and why, and what they checked.
- **Anything larger, and anything in the player, a Room migration or the setup flow.** It gets an
  independent review posted on the PR first. The player is `player/`, the player screens and the
  device profile (`JellyfinDeviceProfiles.kt`). A Room migration is a new schema in `data/schemas/`
  or a migration in `data`. The setup flow is `setup/`.

The independent review covers the whole pull request, not only the commit the bot skipped, unless
an earlier review (the bot's or an independent one) covered the commits before it. Say in the PR
comment which commits each review covered. A review ordered by the session that wrote the change
does not settle a large change or one in the areas above: whoever merges orders a second one (the
`overseer` skill, "The second reading").

Run the script again with `--allow-unreviewed <sha>`, the commit that was read or reviewed (the
independent reviewer reviews `<head-sha>` from its brief). It accepts only that commit: after a push, the new commit needs
the bot's review or this step again.

### Briefing the independent reviewer

The reviewer must not be the one that wrote the change. In Claude Code that is an `Agent`
subagent with a fresh context (not a fork of the writing session); another agent can use a new
session of its own. Give it this brief, filled in:

```text
Review pull request <pr> of midasvo/ephyra. You did not write it; nobody has reviewed it yet.
What it is for: <one or two sentences, the issue number>.

1. Get the change: `gh pr diff <pr> --repo midasvo/ephyra`, and
   `gh pr view <pr> --repo midasvo/ephyra` for the description. For each changed
   file, compare the old version with the new one, after `git fetch origin main pull/<pr>/head`:
   `git show <base>:<path>` and `git show <head-sha>:<path>`, where `<base>` is
   `git merge-base origin/main <head-sha>`, the commit the PR's diff starts from.
2. Find the area in docs/areas.yaml and read its guide's pitfalls (docs/areas/<id>.md).
3. For every behaviour the change touches, say what it did before and what it does now, and look
   for what breaks: wrong results, lost data, a crash, a case the change forgot (no network, an
   empty list, a second server, TV versus phone, an upgrade from an older database).
4. For each requirement of the issue, and each point its owner made in the comments, say "met",
   "not met" or "could not verify", from the code and not from the PR's description. Say for each
   new test whether it exercises what its name claims.
5. Don't change any code.
6. Post one review with your findings as inline comments, on the lines they are about:
   write the JSON below to a file and run
   `gh api repos/midasvo/ephyra/pulls/<pr>/reviews --input <file>`:
   {"commit_id": "<head-sha>", "event": "COMMENT",
    "body": "Independent review (no review bot reviewed <head-sha>). Checked: <what you checked>.",
    "comments": [{"path": "<path>", "line": <line in the new file>, "side": "RIGHT", "body": "<finding>"}]}
   For a finding on a removed line or a deleted file, use "side": "LEFT" with the line number on
   the old side of the PR's diff (the `<base>` version). A finding on code outside the diff (an
   unchanged caller the change breaks) can't be an inline comment: put it in the review body,
   with its file and line. With no findings, post the review with an empty "comments" list and
   say what you checked.
7. Report back: the review's URL and one line per finding.
```

Its comments are answered like the bot's (steps 2 and 3), and the findings in its review body in
a PR comment. The script only follows bot threads, and the reviewer posts under the same account
that answers, so check by hand that each of its comments has a reply.

## 6. Merge

1. Note the head commit first: `gh pr view <pr> --repo midasvo/ephyra --json headRefOid`. Then
   check that the checks are green: `gh pr checks <pr> --repo midasvo/ephyra`. `main` has no
   required checks, so `gh pr merge --auto` merges at once. Never use it: wait for the checks
   yourself.
2. Right before the merge, as a command of its own, run the script once more with that commit:
   `python3 .claude/skills/pr-review/scripts/unanswered.py <pr> --head <checked-sha>` (and
   `--allow-unreviewed <sha>` only after step 5).
   A comment can arrive late, and the output has to be read before anything merges. It must exit
   0; when the head moved since step 1, it says so and fails: start again at step 1.
3. Merge with a merge commit, pinned to the same commit. If someone pushed after step 2, the merge
   fails: start again at step 1.

   ```bash
   gh pr merge <pr> --repo midasvo/ephyra --merge --match-head-commit <checked-sha>
   ```

   For a pull request that changes only tests or CI, keep the beta back:

   ```bash
   gh pr merge <pr> --repo midasvo/ephyra --merge --match-head-commit <checked-sha> --body "[skip beta]"
   ```

Never chain steps 2 and 3 in one command (`... && gh pr merge`).
