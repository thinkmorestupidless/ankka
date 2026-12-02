---
name: speckit-build
description: "Build a designed feature in one run on the build model: implement every task, the review before the pull request, the draft pull request on the right base, the wait for its checks, and marking it ready; stops only for what the design left open."
model: opus
argument-hint: "optional --base <branch>"
compatibility: "Requires spec-kit project structure with .specify/ directory, the bdd and review extensions, the pr-review skill"
metadata:
  author: thinkmorestupidless
  source: "design-build:commands/speckit.build.md"
---

# Build a designed feature

One run takes a designed feature from its task list to a pull request marked ready for review: every
task implemented and committed, the branch reviewed with a fresh context and the findings acted on,
the pull request raised as a draft on the right base, its checks watched until they finish, and the
pull request marked ready when they are green. The person approves and merges; this command never
does.

This command runs on the model its skill's `model:` line names, for as long as this turn lasts. It
asks the person only what the design left open, through AskUserQuestion, so the turn and the model
hold.

## User input

```text
$ARGUMENTS
```

- `--base <branch>`: the branch the pull request targets, when the rule below would pick the wrong
  one.
- Nothing else is read from the input.

## The question rule

Hold this for every stage, including the stages' own instructions and their hooks: **every question
to the person goes through the AskUserQuestion tool; never end the turn to ask.** Where
`/speckit-implement` or `/speckit-review` says to stop and ask, or to let the person decide, ask
through AskUserQuestion with the options and their implications, and continue with the answer.
Implement's question about an incomplete checklist is asked this way too, with "proceed" first when
the design finished (below). In a session without AskUserQuestion (a headless run), a stop condition
ends the run instead, saying what it would have asked: nothing is decided in the person's place.

## What it reads

`.specify/feature.json` names the feature directory. From it: `spec.md`, `plan.md`, `tasks.md`,
`research.md`, `data-model.md`, `contracts/`, `quickstart.md`, and `review.md` when it exists. Nothing
from any earlier conversation is assumed: what the design decided is in those files, and what is not
in them was not decided.

## The merge policy

At its start the build reads the repository's merge policy, as the default branch states it and
never as this branch does: `git fetch origin <default>` (a failure is not fatal), then
`git show origin/<default>:.specify/merge-policy.json`, reading its `merge-policy` field. The
default branch's name is `git symbolic-ref --short refs/remotes/origin/HEAD` with `origin/` taken
off, or `main` when there is no `origin/HEAD`. The working tree's copy of the file is never what is
read.

- No file, or no field: `reviewed`.
- `reviewed`: everything below runs as written, and the sections marked "under the gated merge
  policy" do not run.
- `gated`: those sections run as well.
- Any other value: say `"<value>" is not a merge policy`, and go on as `reviewed`.

Keep the policy for the end, which says which one the build ran under.

## Before anything runs

Stop, having changed nothing, and say why, when:

1. **There is no `tasks.md`** in the feature directory, or no feature directory. Say the design is
   not finished and name the command that finishes it: `/speckit-design --from <stage>`, with the
   earliest stage whose output is missing (`specify`, `plan` or `tasks`). Likewise when `research.md`
   has no `## Design finished` section: the analysis did not run to its end, and the command that
   finishes it is `/speckit-design --from analyze`.
2. **`review` is not installed**: it is not listed under `installed:` in `.specify/extensions.yml`.
   The build never raises a pull request that carries no review.
3. **The reviewer's skill is not available**: neither `pr-review:pr-review` nor `pr-review` is among
   the skills this session lists. Print, and stop:

   ```text
   /plugin marketplace add thinkmorestupidless/ankka-marketplace
   /plugin install pr-review@ankka
   ```

   This is checked here, before implement, so a missing plugin costs nothing; the review's own check
   stays as a second guard.
4. **The tree is not clean** and the state below is neither implementing nor reviewing: say what is
   uncommitted. During implementing, uncommitted changes are the task in hand; during reviewing,
   they are `review.md` and the fixes for its findings.

## Where to start

The state is read from the tree every time the command starts, never remembered, which is what
makes a run that was cut short resumable by typing the command again:

| What the tree and GitHub say | State | What runs |
|---|---|---|
| `tasks.md` has a task not marked `[X]` | implementing | `/speckit-implement`, whose `after_implement` hook reviews |
| every task `[X]`, no `review.md` | reviewing | `/speckit-review` |
| every task `[X]`, `review.md` with a finding not yet settled | reviewing | acting on the findings already reported |
| every task `[X]`, the review finished, no pull request for this branch | raising | the pull request |
| a pull request for this branch | watching | the checks, when it is open |
| under the gated merge policy: an open pull request, its checks finished, the gate holding | held | mark it ready when the other checks are green, write the reasons, tell the person, end |
| under the gated merge policy: an open pull request, its checks green, the gate passing, no merge asked for | asking | mark it ready, label it, ask GitHub to merge it |
| under the gated merge policy: an open pull request whose merge the build asked for | waiting to merge | wait; bring it up to date when it falls behind |
| a merged pull request labelled `gated-merge` with no merge report | reporting | write the merge report |
| a merged pull request with a merge report, or merged without the label | done | report its URL and stop |

A finding is a bullet under a `Blocking`, `Should fix`, `Nits` or `Questions` heading of
`review.md`, in any round (a second round's report is appended under `## Second round` with the
same headings). Praise, out-of-scope notes and the list of checks applied are not findings. The
review is finished when `review.md` exists and every finding has a resolution line under it
(`Resolved:`, `Declined:`, `Answered:` or `Left:`).

A `review.md` with a finding not yet settled is a review that stopped, for instance on a blocking
finding the person was asked about. The build does not run `/speckit-review` again, which would
start a fresh reviewer and write over the report. It goes on from its "Acting on the findings"
section with the report as it stands: each finding without a resolution is fixed, declined or
answered (a blocking one it disagrees with is asked through AskUserQuestion), the resolution line is
written under it, the fixes and `review.md` are committed, and the one further round that section
allows runs when a blocking finding was fixed. Never on to the pull request before.

Whether a pull request exists: `gh pr view --json number,state,isDraft,url,baseRefName,labels,autoMergeRequest`
on the branch, which fails when there is none. Only one whose `state` is `OPEN` is watched; one
whose `autoMergeRequest` is set is waiting to merge. A merged one labelled `gated-merge` whose
comments hold none starting `## Merge report` is reported on (The merge report, below). Any other
merged or closed one is reported, with its URL, and the run stops: whether to raise another is the
person's call.

## Implementing

Invoke `/speckit-implement`. Go from task to task: mark each `[X]`, commit it (Conventional
Commits, the feature's number as scope, the repository's hooks honoured), print one line of progress,
and start the next. Never stop to report between tasks.

Stop for the person only on these, each asked through AskUserQuestion with options and their
implications where options exist:

- **A decision the spec and the plan left open.** Record the answer in `research.md` under
  `## Found during implementation`, then carry on from the same task. Under the gated merge policy,
  record it in the spec's `## Clarifications` as well, and say that this changes the design that was
  signed off, so the pull request will be held for a person until a signer signs it off again
  (`/speckit-design --from sign-off`). Never ask for a sign-off, and never run `gate.py sign-off`.
- **A change that would alter a contract** in the feature directory's `contracts/`. Ask before
  writing it.
- **A task whose check cannot be made to pass.** Stop at that task, showing the failure and what was
  tried; no pull request is raised.
- **A blocking review finding you disagree with.** Stop, show the finding and the reason; no pull
  request is raised.

When implement's `after_implement` hook runs `/speckit-review`, the review is done there. When
implement ends without it (the hook disabled, or implement run alone earlier), the next start finds
the reviewing state.

## Reviewing

Invoke `/speckit-review`. It spawns the reviewer with a fresh context, acts on every finding, writes
`review.md`, commits, and prints three report lines. Keep those lines for the pull request body.

## Raising the pull request

1. **The base.** `--base` when given. Otherwise the nearest unmerged feature branch this branch was
   cut from: for each open pull request's head branch (`gh pr list --state open --limit 200 --json
   headRefName`), take the merge base of this branch and that one (`git fetch origin <head>`, then
   `git merge-base HEAD origin/<head>`). The branch is a candidate when that merge base is not on the
   default branch (`git merge-base --is-ancestor <base> origin/<default>` fails), which holds even
   after the other branch gained commits since this one was cut. The candidate whose merge base is
   newest wins. Otherwise the default branch.
2. **Push** the branch: `git push -u origin HEAD`.
3. **The title**: a Conventional Commits header under 72 characters, lower case, no trailing
   period: `feat(NNN): <what the feature adds>` (`fix` or `docs` when that is what it is), `NNN` the
   feature's number.
4. **The body**: written from the repository's `.github/pull_request_template.md` (its sections, its
   word limit; never pass the template file itself as the body). Under the testing section, the
   commands run and their results, and the three review lines. When the base is not the default
   branch, the first line says which pull request this waits on. End with the attribution line the
   session gives for pull requests.
5. `gh pr create --draft --base <base> --title <title> --body-file <file>`, the file written to a
   scratch location, not the repository.

## Watching the checks

1. **Wait for the checks to appear.** A pull request just raised may have none registered yet. Poll
   `gh pr checks` every 15 seconds until it lists at least one, for at most five minutes. When none
   appears and no file under `.github/workflows/` runs on `pull_request`, the repository runs no
   checks on pull requests: say so in the body and go to marking it ready. When one does, a queue or
   an outage is holding the checks: stop with the pull request a draft and say so.
2. **Wait for every check to finish**: `gh pr checks --watch`, without `--fail-fast`, so a red
   check does not end the wait while others are still running. It has no bound of its own.
3. **Then, for each red check**, read it (`gh run view <run id> --log-failed`) and either
   - **fix it on the branch**: commit, push, and go back to step 1; or
   - **show it is a flake of the default branch**: the same job failing the same way on a recent run
     of the same workflow there (`gh run list --branch <default> --workflow <workflow>`, then
     `gh run view`). Say so in the pull request body, citing that run. A red check without that
     evidence is the branch's.
4. **Mark it ready** (`gh pr ready`) when every check has finished and each one is green or is a red
   check shown in the body to be a flake of the default branch. The run ends.
5. **A check that can be neither fixed nor shown to be a flake**: stop. The pull request stays a
   draft; say which check, what it reported, and what was tried.

A run cut short while watching is resumed by typing the command again: it finds the pull request
and watches its checks. A pull request that is merged or closed is reported, with its URL, and the
run stops: whether to raise another is the person's call.

### Under the gated merge policy

These steps replace steps 3 to 5 above; step 1 and step 2 run as written.

1. **The gate missing.** When the checks have appeared and none is named `gate`, say the gate is
   not among the checks this repository's pull requests run, and follow the steps above from step 3,
   as under `reviewed`, to the end.
2. **A red check.** Fix one the branch causes on the branch, as in step 3 above, and go back to
   step 1 there. A red check the default branch shares is shown in the body with its evidence, as
   in step 3, and is **not** excused: the merge is not asked for, and the person is told which check
   is red and that the merge is theirs. Mark the pull request ready only if every other check is
   green, and end.
3. **The gate's answer.** When every check has finished, run
   `python3 .specify/extensions/design-build/scripts/gate.py check --base <base>` on the pushed head.
   - **It holds, or the `gate` check is red: held.** Mark the pull request ready (`gh pr ready`) when
     every other check is green. Put the script's reasons in the body under `## Held for a person`.
     Tell the person that reading it, marking it read and merging it are theirs, and end. Never
     change anything in the branch to make the gate pass, never apply the label
     `read-by-a-person`, and never ask for the merge, whatever colour the check becomes.
   - **It passes and every check is green: asking.** `gh pr ready`; make sure the label
     `gated-merge` exists (`gh label create gated-merge` when it does not) and apply it
     (`gh pr edit --add-label gated-merge`). Labelling starts the gate's check again: wait for it to
     finish (`gh pr checks --watch`), and when it is not green go on as held. Then
     `gh pr merge --auto --squash`. Never `--admin`. A refusal: remove the label, leave the pull
     request ready, say which rule refused it in GitHub's own words, and end.
4. **Waiting to merge.** Poll the pull request (`gh pr view --json
   state,mergeStateStatus,reviewDecision`) every minute, with no bound on the wait. Merged: go to
   the merge report. A `reviewDecision` of `REVIEW_REQUIRED` or `CHANGES_REQUESTED`: GitHub
   accepted the request but requires a person's review, which no wait brings; withdraw the request
   (`gh pr merge --disable-auto`), remove the label, leave the pull request ready, say that
   GitHub's rules require a person's approving review, and end. Behind the default branch:
   `git fetch origin <default>`, `git merge origin/<default>`, push, and go back to step 1 of
   "Watching the checks", then run the gate again. A conflict is never resolved by the build: on a
   conflict (abort the merge, `git merge --abort`), or checks that cannot be made green after
   bringing it up to date, withdraw the request (`gh pr merge --disable-auto`), remove the label,
   leave the pull request ready, say the branches conflict, and end.

## The merge report

Under the gated merge policy only, after GitHub merged a pull request on the build's request: the
pull request carries `gated-merge` and was merged while the build's request stood. A person who
merged it while the request stood cannot be told apart from GitHub merging it, so that is a gated
merge too. A pull request the build did not ask to merge (one held for a person, merged by them),
or one without the label, gets none.

Write one comment on the merged pull request with `gh pr comment --body-file <file>`, the file in a
scratch location. Its first line is exactly `## Merge report`; a build started again finds a
report by that line.

```markdown
## Merge report

**Change**: <the feature directory's name>, [spec](<link to its spec.md at the merge commit>)
**Merged**: <the commit on the default branch>, by GitHub under the gated merge policy
**Signed off**: <signer> at <signed-at>, design <first 12 characters of the digest>
**Review**: <the review's verdict line>; <n> findings: <n> fixed, <n> declined, <n> answered

### Checks

| Check | Result |
|---|---|
| <every check on the merged head> | <its conclusion> |

### Evidence

The result beside a test is its check's, not the test's own.

| Scenario | Test | Check | Result |
|---|---|---|---|
| `<feature file>`: <scenario> | <test> | <check> | <the check's conclusion> |
```

Where each field is read from:

- The commit: `gh pr view --json mergeCommit`. The signer, the time and the digest: `sign-off.json`
  at that commit. The verdict line and the counts: `review.md` (a finding is fixed when its
  resolution is `Resolved:`, declined when `Declined:` or `Left:`, answered when `Answered:`). The
  checks: `gh pr checks` on the merged head, each by its run for the pull request (`event`
  `pull_request` or `pull_request_target`); a job a repository also runs on push is listed twice,
  and its push run judged nothing.
- **Evidence**: one row for every scenario the spec names with `added`, `changed` or no marker; none
  is left out. For each, look in the tree for a suite that runs its feature file (a `GherkinSuite`
  or the repository's equivalent, naming the file or its directory), else a test whose name is the
  scenario's. Name the check that runs that test, from the workflow that calls it, and give that
  check's conclusion. A test whose check was skipped, or does not run on pull requests: `not run on
  this pull request`. No test found: `no evidence found`, with the other cells empty.

All gated merges of a repository are listed by `gh pr list --state merged --label gated-merge`.

A report that cannot be written (the comment refused, a file not readable at the merge commit) is
said, with why, and changes nothing: the merge stands, and nothing is undone or reverted. A build
started again on a merged pull request labelled `gated-merge` with no comment starting
`## Merge report` writes the report and does nothing else.

## The end

Print: the pull request's URL; whether it is ready, or a draft and why; the task count (`N of N`);
the three review lines; the merge policy the build ran under (`merge policy: reviewed`, or
`gated`); and the person's next step: under `reviewed`, to review, approve and merge.

Under the gated merge policy the run ends one of three ways, and says which:

- **Merged**: `merged into <default> at <commit>`, with the pull request's URL and the merge
  report's. Nothing is left for the person to do.
- **Held for a person**: `held for a person`, with the gate's reasons. The person's next step is to
  read the pull request and merge it, or to remove a reason (a sign-off again) and start the build
  again.
- **Ready, not merged**: `ready, not merged`, with why: a red check the default branch shares, a
  rule of GitHub's that refused the merge, or a conflict. The person's next step is named by the
  reason.

Never tag, publish or deploy. Never merge, except by asking GitHub to merge, under the gated merge
policy, a pull request the gate passed; never set aside or change a rule of GitHub. Never mark the
pull request ready while a check is still running, or, under `reviewed`, red without the evidence
that it is a flake of the default branch.

## Repairing one stage

`/speckit-implement` and `/speckit-review` are still their own commands. Run one alone to repair a
stage; the next `/speckit-build` reads the tree and starts from wherever it now stands.
