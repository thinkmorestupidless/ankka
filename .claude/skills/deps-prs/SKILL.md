---
name: deps-prs
description: "Merge every open dependency pull request (Scala Steward, Dependabot) in one run: rebase one on the latest main, wait for its checks, merge it without review when they are green, fix a trivial failure, set a hard one aside for the person, and repeat until none is left."
argument-hint: "optional pull request numbers, to handle only those"
disable-model-invocation: true
---

# Merge the dependency pull requests

One run takes every open dependency pull request to `main`, one at a time. Running this command is
the person's word that a dependency pull request with green checks merges without a review. It is
their word for nothing else: a pull request that is not a bot's dependency update is not touched.

## User input

```text
$ARGUMENTS
```

Pull request numbers limit the run to those. With none, the run takes every open pull request whose
author is `app/dependabot` or `app/ankka-steward`:

```bash
gh pr list --state open --json number,title,author,headRefName,labels \
  --jq '.[] | select(.author.login == "app/dependabot" or .author.login == "app/ankka-steward")'
```

A number given that is not one of these is refused, with the reason, and the run goes on.

## The loop

Branch protection wants a head up to date with `main`, so every merge makes the others stale. Take
one pull request through every step before the next one starts; never rebase them all at once.

1. **Pick.** List what is open again: a merge can make a bot close a pull request and open another
   under a new number. Order: the pull requests most likely to merge untouched first; a scalafmt
   update after them; a change to `.github/dependabot.yml` or `.scala-steward.conf` last, because
   merging one makes its bot close and reopen what it has open.
2. **Rebase** on the latest `main`: `gh pr update-branch <n> --rebase`. When that reports a conflict,
   check the branch out in a worktree, `git rebase origin/main`, and resolve it only if it is
   mechanical: two version lines beside each other, or a lockfile, which is regenerated with its own
   tool and never merged by hand. Push with `--force-with-lease`. A conflict in anything else is a
   hard failure (step 5).
3. **Wait** for the checks of the new head: `gh pr checks <n> --watch --interval 60`, in the
   background. Then read them as data (`gh pr checks <n> --json name,bucket,link`) and check they are
   the new head's, not the runs of the commit before the rebase.
4. **Green: merge.** Green is every check passed or skipped, `gate` aside (below). Merge with
   `gh pr merge <n> --squash --delete-branch`; auto-merge is off in this repository, so the merge is
   made here, after the checks, and never with `--admin`. Then `git fetch origin main` and go to 1.
5. **Red: read the failed job's log first** (`gh run view --job <id> --log-failed`), then decide
   which of three it is:
   - **Not the change's.** A test that fails with no connection to what was bumped, a 429 or a
     timeout from a registry, a runner that died. Re-run the failed jobs once
     (`gh run rerun <run> --failed`) and go back to 3. The same failure twice is the change's.
   - **Trivial.** The fix follows mechanically from the update and needs no judgment: a lockfile or
     generated file to regenerate, `npm dedupe`, a renamed import or method with the same meaning, a
     deprecation with a documented replacement, formatting, an expected output that names the
     version. Fix it on the pull request's branch in a worktree, commit as `fix(deps): ...`, push,
     and go back to 3.
   - **Hard.** Everything else: behaviour changed, a test's expectation would have to change, a
     public API or wire format moves, the migration reaches past a handful of lines, the answer
     might be a pin or an ignore rule, or a trivial fix did not turn the checks green. Leave the
     pull request open and untouched, write down what failed and what you would do, and go on to the
     next one.
6. **When nothing mergeable is left**, ask the person about each hard one through AskUserQuestion,
   one question per pull request, the failure in the question itself and the options spelt out (fix
   it as proposed; pin or ignore the dependency, with the line that would be written; close it;
   leave it open). Act on the answers, each through this same loop, and ask again only for what is
   new.

The run ends when no dependency pull request is open, or when each one still open has an answer from
the person that leaves it open.

## The gate

This repository's merge policy is `gated`, and `gate` reports **held** on every dependency pull
request: none adds a directory under `specs/`, and an actions update touches `.github/**`. `gate`
is not a required check. For these pull requests the person's word is this command, so a held `gate`
is expected and is not red. Do not apply `gated-merge`, and do not change the gate, its settings or
branch protection to let one through.

## What a fix may not do

- Weaken, skip or delete a test, or widen a tolerance, to turn a check green.
- Add a pin, an ignore rule or a version override without the person's answer.
- Change anything the update did not make necessary.
- Merge on red, or on checks that belong to an earlier head.

## Known in this repository

- **scalafmt.** Steward reformats the tree in the same pull request. Merge it with `--merge`, not
  `--squash`, so the reformat's SHA lands on `main`; after the rebase that SHA is new, so
  `.git-blame-ignore-revs` must name the rebased one. The commit hook refuses Steward's message on
  an amend: add a commit.
- **npm.** A lockfile that nests `react-router` under `console/host` or `console/package` breaks the
  console image at its first import; `npm dedupe` in `console/` hoists it back
  (`.claude/rules/console.md`).
- **Two updates on neighbouring lines** of `project/Dependencies.scala` conflict after the first one
  merges. That is the mechanical conflict of step 2.
- **Pins and ignores have reasons**, written beside them in `.scala-steward.conf` and
  `.github/dependabot.yml`. An update that needs Jackson 3, Pekko 2 or sbt 2 is a migration: hard.
- **A Pekko update** merged here is mirrored across the family afterwards (`ankka-brain/family.md`).
  Say so in the report; do not start it.
- A failure that turns out not to be the change's gets an issue if it has none, and a trap in the
  rule file for its area if it cost time.

## The report

End with one table: each pull request, what happened to it (merged with its commit, fixed and
merged with what the fix was, re-run and why, closed, left open on the person's answer), then what
`main` is at, and any follow-up the run found and did not do.
