# Research: Merge policy

Decisions the plan rests on. Each says what was chosen, why, and what was set aside.

## R1. Where the merge policy, the protected paths and the signers are stated

**Decision**: one file, `.specify/merge-policy.json`, outside the extension's directory:

```json
{
  "merge-policy": "gated",
  "protected-paths": [".github/**", "kustomization/components/postgres/ddl/**"],
  "signers": [{ "name": "A Person", "key": "ssh-ed25519 AAAA..." }]
}
```

A repository without the file states nothing and is `reviewed`. The file itself is always
protected, which covers the policy, the paths and the signers in one rule (FR-018, reason 9).

**Rationale**: the extension's directory is copied whole from ankka into every sibling and packed
whole into the project template (`build.sbt`, `specKit`), so a setting inside it would carry ankka's
`gated` everywhere. JSON because the gate reads it with Python's standard library alone; YAML would
need a dependency on every runner and machine. `.specify/feature.json` is the precedent.

**Alternatives**: a key in `.specify/extensions.yml` (spec-kit rewrites that file on `extension
add`); `.specify/extensions/design-build/design-build-config.yml` as `bdd` does (copied with the
extension, see above); branch protection as the source of truth (not in the repository, not changed
by a commit, FR-001).

## R2. What the gate is

**Decision**: one Python 3 script with no dependency outside the standard library,
`.specify/extensions/design-build/scripts/gate.py`, with the subcommands of `contracts/gate.md`:
`check`, `sign-off`, `digest`, `reasons`. It shells out to `git` and `ssh-keygen` only. ankka's
`Justfile` gains `gate` and `sign-off`, one line each.

**Rationale**: FR-014 wants no model and the same answer everywhere; FR-019 wants one command on a
checkout; FR-033 puts it in the extension so it travels by copy and in the template. Python 3, git
and OpenSSH are on every GitHub runner and every developer's machine the family uses; the
repository already keeps `.github/ci-coverage.py` and `.github/cluster-suites.py` in the same
style. Bash was set aside for the JSON, the globs and the Gherkin slicing; Scala for needing sbt on
the runner and not travelling to non-JVM siblings.

## R3. Read from the default branch, run from the default branch

**Decision**: `gate.py` reads `.specify/merge-policy.json` with `git show
origin/<default>:.specify/merge-policy.json`, never from the working tree (FR-005). On the pull
request the workflow that runs it is triggered by `pull_request_target`, checks out the default
branch's copy of the script, and reads the pull request's head as data (a second checkout, never
executed). The change is `git diff --name-status -M <merge-base of head and origin/default>` plus,
on a checkout, the uncommitted and untracked files; a rename counts under both names.

**Rationale**: a change cannot loosen the gate it passes through (SC-004) only if neither the
settings nor the judge come from the change. `pull_request_target` is the one trigger whose workflow
file and token come from the base. Diffing against the merge base makes bringing a branch up to date
add no reason (FR-028a).

**Residual risk, said in the page (FR-038)**: a change that adds a workflow posting its own status
named `gate` could show a green beside the real red. ankka and the template declare `.github/**`
protected, so the real gate holds such a change and the build, which also runs the gate itself
(R8), does not ask for the merge; a repository that removes that protected path gives this up.

**Alternatives**: `pull_request` (the change's own copy of the workflow and script judges it);
reading the settings from the merge commit (same flaw).

## R4. The sign-off record and the design's digest

**Decision**: two files in the change's directory, written only by `gate.py sign-off`:

- `sign-off.json`: `signer`, `signed-at` (UTC, seconds), and `design`: one SHA-256 per part and one
  over all of them. The parts are `spec.md`, `plan.md`, every file under `contracts/`, `tasks.md`
  with every checkbox read as unchecked, and each scenario the spec names (its text from its
  `Scenario` line to the next, its feature's `Background` with it), keyed
  `<feature file>#<scenario name>`.
- `sign-off.json.sig`: an OpenSSH signature over the bytes of `sign-off.json`, namespace
  `sign-off@design-build`.

The gate recomputes the parts from the tree, names each part that differs (reason 3), and verifies
the signature (R5). `research.md`, `data-model.md`, `quickstart.md`, `review.md` and the checklists
are not parts.

**Rationale**: FR-008 and FR-009 to the letter; per-part digests let the reason say what changed and
what would remove it (FR-016). A file, not a commit property, because the gate decides from the
tree (FR-014) and a squash, a rebase or a branch update would otherwise lose or change it.

**Alternatives**: a signed commit (lost on rebase; needs history, not the tree; the agent's commits
are signed by the same key on a machine that signs every commit); one digest of the whole directory
(marking a work item done would break it; cannot say what changed).

## R5. The signature

**Decision**: OpenSSH signatures. `gate.py sign-off` signs with `ssh-keygen -Y sign -n
sign-off@design-build -f <key>`, the key being `--key`, else `git config user.signingkey`. It first
finds which declared signer holds that public key and refuses, recording nothing, when none does,
when no signers are declared, or when the signing fails (FR-008a). The gate verifies with
`ssh-keygen -Y verify` against an allowed-signers file it writes from the default branch's
`signers`, the principal being the signer's `name`.

**Rationale**: SSH keys are what the family's developers already sign commits with, `ssh-keygen` is
everywhere git is, and verification needs nothing but the public keys in the settings file. A key
held in an agent that asks for a touch or a passphrase proves a person was there; one that does not
proves only that something running as them signed. The page says so (FR-038); the choice of key is
the signer's.

**Alternatives**: GPG (not installed everywhere, keyrings); Sigstore (needs the network and an
identity provider; not "from the tree alone"); minisign (another tool to install).

## R6. What the gate reads of the work list and the review

**Decision**: a work item is a line of `tasks.md` matching `- [ ]`, `- [x]` or `- [X]` followed by
an id; one with `[ ]` is not done (reason 5). The review is `review.md` in the change's directory,
read as the build already reads it: a finding is a top-level bullet under a `Blocking`, `Should
fix`, `Nits` or `Questions` heading in any round; its resolution is the first line under it
starting `Resolved:`, `Declined:`, `Answered:` or `Left:`. No `review.md`, or a finding with no
resolution, is reason 6; a `Blocking` or `Should fix` finding whose resolution is `Declined:` or
`Left:` is reason 7.

**Rationale**: the format is the `review` extension's and the build's already (spec 061); the gate
adds no format and changes neither (FR-033). `MergeGateSuite` runs the gate over
`specs/061-design-and-build/review.md` as a real sample.

## R7. The change's directory

**Decision**: the directory under `specs/` that the change adds: one with no file at the merge
base. None, or more than one, is reason 1. A change that only edits earlier specs has none.

**Rationale**: a change routinely edits other specs (a `*Superseded:*` note), so "touched" would
find several; `.specify/feature.json` is a per-checkout pointer the change could aim anywhere.

## R8. How the gate's answer reaches GitHub and the build

**Decision**: a workflow, `.github/workflows/gate.yml`, with one job named `gate`, on
`pull_request_target` (opened, synchronize, reopened, edited, ready_for_review, labeled,
unlabeled). It runs `gate.py check --pull-request`, which decides from the tree and then, only when
it holds, asks GitHub whether a person marked the pull request read: the label `read-by-a-person`,
or an approving review from a collaborator who is not the author. Held and not marked read exits 1;
passed, or held and marked read, exits 0; the reasons go to the job summary either way. A review
does not start the workflow, so a reviewer runs the check again after approving; the label does.

The build never trusts the check's colour alone: it runs `gate.py check --base <base>` on the pushed
head as well, and asks for the merge only when that passes and the `gate` check is green. Either
one holding is a hold. The reasons it writes in the pull request are the script's.

**Rationale**: FR-020 and FR-020a. The check is the judge for the host; the local run is how the
build tells "passed" from "held, marked read", which the check shows alike, and where it gets the
reasons. Two sources can only add holds.

**Alternatives**: `pull_request_review` as a trigger (its workflow is the change's own copy);
a commit status with a description (the build would parse prose); the gate not required (declined
by the person, clarification 9).

## R9. Asking for the merge, waiting, and staying up to date

**Decision**: `gh pr ready`, then `gh pr merge --auto --squash` (the repository's allowed method
when squash is not allowed), never `--admin`. Then wait, polling `gh pr view --json
state,mergeStateStatus,mergeCommit`: `MERGED` ends the wait; `BEHIND` makes the build `git fetch`,
merge `origin/<default>` into the branch, push, and wait for every check again; `DIRTY`, or a merge
it cannot make with every check green afterwards, ends the build with the pull request ready and
the person told (FR-028a). A refusal from `gh pr merge` (auto-merge not allowed on the repository,
a required review) is reported in GitHub's words (FR-026).

**Rationale**: `--auto` is GitHub's own means of merging once requirements are met, and merges at
once when they already are. ankka is on a user account, which has no merge queue, and requires
branches to be up to date (clarification 8).

## R10. Marking a gated merge, and the merge report

**Decision**: when the build asks for the merge it applies the label `gated-merge` (creating it when
the repository lacks it). After the merge it writes the merge report as one comment on the pull
request, beginning `## Merge report`, in the shape of `contracts/merge-report.md`. All gated merges:
`gh pr list --state merged --label gated-merge`. A held pull request never gets the label; the build
removes it when a wait ends without a merge. A build started again finds a merged pull request with
the label and no comment beginning `## Merge report`, and writes it (FR-028).

**Rationale**: a label is the one mark GitHub lists by with one query (FR-031); a comment is on the
record of what landed and can be written after the merge (FR-030, FR-032).

**Verify at implementation**: whether a person pressing merge while the build's request stands is
told apart in the pull request's timeline (`auto_merge_enabled` followed by `merged` with a
different actor is not available when both are one login). Where it cannot be told apart, the
report is written, and the spec's edge case is narrowed to pull requests the build did not ask to
merge. Raise it with the person if so.

## R11. Evidence

**Decision**: for each scenario the spec names, the build looks in the tree for (a) a suite that
runs its feature file (`GherkinSuite` or the repository's equivalent naming the file or its
directory), else (b) a test whose name is the scenario's. It then names the check that runs that
test, from the workflow that calls it, and gives that check's conclusion from `gh pr checks` on the
merged head. No test: "no evidence". A test whose check was skipped or does not run on pull
requests: "not run on this pull request". The report says the result is the check's.

**Rationale**: clarification 7. Finding tests is reading, which the build's model does; nothing new
is asked of any repository's checks.

## R12. The design's sign-off stage

**Decision**: `/speckit-design` gains a last stage, `sign-off`, that runs only when the default
branch states `gated`. After `## Design finished` is committed it prints the paths of the spec, the
plan and the work list and the scenarios the spec names, and asks through AskUserQuestion: "Sign
off" or "Not now". "Sign off" runs `gate.py sign-off` and commits the two files
(`docs(NNN): sign off the design`); a refusal from the script is printed and nothing is committed.
"Not now" ends the design, saying the pull request will be held. `--from sign-off` runs this stage
alone and needs `## Design finished`. A session without AskUserQuestion is refused as every design
is. Under `reviewed` the stage does not exist: not a word of the run changes (FR-003, FR-013).

## R13. The build under each policy

**Decision**: the build reads the policy once, at its start, from the default branch, and prints it
at its end (FR-006). Under `reviewed`, and under an unknown value (said, FR-004), every word of
today's procedure stands. Under `gated`: decisions found during implementation are written to the
spec's `## Clarifications` as well as `research.md` (so the design changes and the gate holds,
clarification 5); a red check the default branch shares is shown and not excused (FR-024); when the
checks have appeared and none is named `gate`, the build says the gate is missing and goes on as
`reviewed` (FR-027); the state table gains "asked to merge" and "merged, no merge report".

## R14. Proof

**Decision**: three layers, cheapest first.

1. `MergeGateSuite` (munit, `testkit`'s tests): each scenario of `gate.feature` and the file-fact
   scenarios of `sign-off.feature`, each a test named after it, run against throwaway git
   repositories with a bare `origin` and a key made by `ssh-keygen` in the test. It skips nothing:
   a missing `python3`, `git` or `ssh-keygen` fails it.
2. `DesignAndBuildExtensionSuite` and `DesignAndBuildDocumentationSuite`, extended: the file facts
   of the two skills, the template's settings file and workflow, the page's four scenarios, and the
   page's list of reasons held to `gate.py reasons` (FR-039).
3. Recorded runs in a scratch repository made from the project template, with the gate required and
   merge-when-ready allowed: a gated merge, each way a pull request is held and marked read, a
   branch brought up to date, and the merge report. Recorded in this file under `## Found during
   implementation`, as spec 061's were. What a coding agent does is not a file; these runs are the
   proof of `merge-policy.feature`, `gated-merge.feature`, `merge-report.feature` and the asking
   scenarios of `sign-off.feature`.

## R15. Installing it everywhere

**Decision**: ankka: the script, the workflow, `.specify/merge-policy.json` stating `gated` with the
protected paths of clarification 6 and the maintainer as its one signer, the two Justfile recipes.
The project template: the extension arrives through `specKit` in `build.sbt` unchanged; new in
`cli/src/main/templates/project/` are `.specify/merge-policy.json` stating `reviewed` with
`.github/**`, `.specify/extensions/design-build/**` and `.claude/skills/speckit-*/**` protected and
no signers, and `.github/workflows/gate.yml`. Siblings: the extension directory and the two skills
copied on a branch and a draft pull request each, no settings file, no workflow (FR-034). The
family's conventions: `../ankka-brain/conventions.md`.

ankka's host settings (allow merge-when-ready, require `gate`) are the person's, by hand, when this
merges; this change's own pull request is `reviewed`, because the default branch states nothing
until it lands.

## Verify at implementation

- A `pull_request_target` job's check counts towards a required check named `gate` on the pull
  request's head. If it does not, stop and ask: the alternative is `pull_request` with the script
  taken from the default branch by a second checkout.
- `ssh-keygen -Y verify` with a principal containing spaces; fall back to a principal derived from
  the name.
- `.github/ci-coverage.py` claims `.specify/merge-policy.json`, the script and `gate.yml`.
- How an empty findings section is written in `review.md` ("None." or absent), from the reviews on
  disk.
- R10's timeline question.

## Design finished

2026-12-02: analyze reported nothing above LOW, in its third round. The first round's seven
findings were applied (one high: a merge conflict is never resolved by the build). This section
was first written before a second round had run; that round ran at the start of the build, found
FR-020 and FR-022 letting a held pull request marked read be asked to merge (high, aligned with R8
and clarification 9) and "approval" used of the sign-off (medium), and both were applied. The
third round found nothing above LOW.

## Found during implementation

- **T013, a principal with spaces** (2026-12-02). `ssh-keygen -Y verify` accepts a quoted principal
  with spaces (OpenSSH 10.3), but an allowed-signers principal is a pattern: a signer named `*`
  would match every key. The gate therefore writes each declared signer under a principal of its
  own position, `signer-<n>` in the order the default branch lists them, and the name is read from
  the settings, never from the allowed-signers file.
- **T018, how a review records its resolutions** (2026-12-02). Read from the nine reviews under
  `specs/`: a resolution is a plain line (`  Resolved: …`, 061 to 065) or a nested bullet
  (`  - Resolved: …`, 042, 066 to 068), and one finding in 065 is split (`Resolved for TypeScript: …
  Declined for Rust: …`). The gate reads all three, and a line that names several outcomes counts as
  its worst (left, then declined, answered, resolved). An empty section is written `None.` as prose,
  never as a bullet, so it is no finding. With these rules every review on disk reads as finished,
  and the two should-fix findings that were declined (061's and 065's) are named.
  `MergeGateSuite` reads every review under `specs/`.
- **T025, the scratch repository** (2026-12-02). `thinkmorestupidless/merge-policy-scratch`,
  private, from `ankka init --project --services orders,stock` with this branch's extension,
  skills and `gate.yml`. `main` requires the `gate` check, branches up to date, admins included;
  merge-when-ready allowed, squash only. One signer, "Scratch Signer", with a key made for it and
  kept outside the repository. Two fixtures were merged by hand before the runs: the template's pin
  of this branch's unpublished snapshot moved to 0.19.0 (#2), and the gated policy (#3). The runs
  were driven by hand: each small designed change signed off with `gate.py sign-off`, then the
  build skill's commands in order, as a script, from "Raising the pull request" to the merge
  (the person's choice: a full `/speckit-build` per run tests an agent reading the skill, which
  this does not).
- **T026, does `pull_request_target` satisfy a required check** (2026-12-02). Yes: on #1 the job
  `gate` from `pull_request_target` is the check the rule names; with it green and other checks red
  the pull request was `UNSTABLE`, not `BLOCKED`, and `CLEAN` once those were green. The
  alternative in R3 is not needed.
- **T027 and T030, the recorded runs** (2026-12-02), on `merge-policy-scratch`:
  - (a) #1, no policy on `main`: the gate says `merge policy: reviewed` and passes; the pull
    request ends ready and `CLEAN`, never merged.
  - (b) #4, gated and signed off: merged at 8919d48 with no review, labelled `gated-merge`.
  - (c) #5, one spec line changed after the sign-off: held with `design-changed: changed since the
    sign-off: spec.md`, the `gate` check red, reasons written under `## Held for a person`; signed
    off again and the steps started again: merged at 1160744.
  - (d) #6, a change to `.github/workflows/deploy.yml`: held with `protected-path`. Labelled
    `read-by-a-person` by hand, the check went green, its log saying the reason and `marked read
    by thinkmorestupidless (label read-by-a-person)`; the steps started again ran the gate on the
    checkout, still held, and did not ask for the merge.
  - (e) #8 and #7, two signed-off changes at once: #8 merged; #7, behind, was brought up to date
    by merging `main` in and merged at 70bb936. Its first attempt found a defect (below).
  - (f) #9, the gate's workflow disabled: no `gate` check appeared; the steps said the gate is not
    among the checks and ended as `reviewed`, ready and `BLOCKED` by the missing required check.
  - (g) #10 and #11. With merge-when-ready disallowed and nothing else blocking, `gh pr merge
    --auto` on a pull request already mergeable merges it at once (#10): disallowing merge-when-ready
    blocks nothing GitHub's rules allow, so the row as written in quickstart did not happen. The
    scenario is about a required review, so it was run with one approving review required (#11):
    with merge-when-ready disallowed, refused in GitHub's words ("Auto merge is not allowed for
    this repository"), label removed, left ready; with it allowed, GitHub accepted the request and
    held the pull request `BLOCKED` on `REVIEW_REQUIRED`, which the skill as first written would
    have waited on for ever (below). Fixed, then left ready with the reason said.
  - (h) the merge reports on #4 and #5. #5's evidence: `a counted thing is done` by
    `ThingsFeaturesSuite` under `tests`, pass; `an ordered thing is recorded` by
    `OrderedThingSuite` under `checks (orders, scala) / orders`, pass; `a thing nobody tested`, no
    evidence found. No run produced a test whose check was skipped; that row is held only by the
    skill's text and its test.
  - (i) the steps started again after #7, #8 and #10 merged: each got its report, #4 and #5 were
    left alone, `main` unchanged.
  - (j) #6, merged by the person after it was held: no report, and `gh pr list --state merged
    --label gated-merge` lists #4, #5, #7, #8 and #10 and not #6.
- **Defects the runs found, fixed in the skill** (2026-12-02). (1) Applying `gated-merge` starts
  the gate again (`labeled` is one of its triggers), and a merge asked for before that run reported
  was refused: "Required status check "gate" is expected". The build now waits for the checks the
  label starts. (2) A required review: GitHub accepts the merge request and waits; the build now
  withdraws it, removes the label and says GitHub requires a person's approving review. (3) A job
  a repository runs on push and on pull requests is listed twice by `gh pr checks`; the report
  reads each check's pull request run.
- **R10, telling a person's merge from the build's** (2026-12-02). It cannot be done when both are
  one account: `gh pr merge --auto` on a mergeable pull request merges at once with no auto-merge
  event, and `MergedEvent`'s actor is the same login. Asked; the person narrowed the edge case: a
  merge while the build's request stands is a gated merge (clarification, FR-031, SC-006).
- **Seen in passing, not this feature's**: GitHub once left a finished job's check `IN_PROGRESS` on
  #4 for twenty minutes, so `gh pr checks --watch` never returned until the run was re-run; and the
  project template's `ci.yml` fails its push run after a force-push, diffing from a `before`
  commit the remote no longer has.
- **T035, the family's pull requests** (2026-12-02), each a draft on `chore/merge-policy`, the
  family and product repositories the person chose: ankka-affiliates#2, ankka-bus#1,
  ankka-cloud-website#2, ankka-flow#24, ankka-for-plumbers-android#4, ankka-for-plumbers-ios#2,
  ankka-for-plumbers#4, ankka-for-trades#3, ankka-games#2, ankka-papercast#1, ankka-predictions#11,
  ankka-projects#3, ankka-reasoning#17, ankka-replication#4, ankka-satisfaction#9,
  ankka-vendor#22, food-android#4, food-ios#4, village-food#11, voice#4, ankka-modules#49. Seven
  that had only `bdd` (the plumbers three, trades, projects, reasoning, voice) also got `review`
  and its `after_implement` hook. `programme` is not among them: its default branch has no
  `.specify/` at all. Left out by the person's choice: atlas-omnium, terraform-provider-akka,
  forecast-bench, tradingpit-design, ankka-experiment-proposals.
- **T042, the checks and the gate's time** (2026-12-02). `MergeGateSuite`, `DesignAndBuildExtensionSuite`
  and `DesignAndBuildDocumentationSuite`: 92 passed; `scalafmtAll scalafmtSbt` changed nothing;
  `just features` 0 findings in 3502 scenarios and 70 specs; `just docs` 116 pages, no problems;
  `ci-coverage.py` every tracked file claimed. `just gate` on this tree: 0.09 s (it stops at
  `reviewed`, which `main` states today); the design digest it computes under `gated`: 0.17 s. On
  the scratch repository the `gate` job took 6 to 11 s of runner time, most of it the two checkouts.
  The plan's goal, under five seconds for the decision, holds.
- **T043, each check broken once** (2026-12-02), and restored: `check` returning only the first
  reason turned three `MergeGateSuite` cases red ("a change with several reasons is held with every
  reason named" and the two that read the default branch's settings against a change's); a line
  only the build's command file had turned "each command file's body is its skill's body" red; the
  page without `base-not-default` turned "the page says every reason…" red; the template without
  `gate.yml` turned `ProjectTemplateSuite` 1a red; a spec naming a scenario no feature has failed
  `just features`.
- **T044, what the person does by hand when this merges** (2026-12-02). The merged policy file
  states `gated`, but the gate only decides once GitHub enforces it, and none of that is the build's
  to set: (1) allow merge-when-ready on ankka (Settings, General, "Allow auto-merge"); (2) add `gate`
  to the checks `main`'s branch rule requires; (3) create the label `read-by-a-person` (the build
  creates `gated-merge` itself when it first asks). Until (1) and (2) the build ends every gated
  pull request ready, saying which rule stands in the way. The scratch repository
  `merge-policy-scratch` and its signer key are the person's to keep or delete.
