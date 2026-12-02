# Review: feat(069): merge policy (origin/main...069-merge-policy)

**Verdict:** Request changes
**What it does:** A repository states in `.specify/merge-policy.json` whether a person merges every pull request (`reviewed`) or a pull request whose design a declared signer signed off merges when its checks and a tree-only gate pass (`gated`). It adds the gate script (`gate.py`: check, sign-off, digest, reasons) and its `pull_request_target` workflow. It also adds the sign-off stage to `/speckit-design`, and the gated merge, catch-up wait and merge report to `/speckit-build`. ankka turns `gated`, the template ships `reviewed`, and the page and limitations describe it all.
**Should it exist:** yes. The person's role moves from reading every diff to signing off designs, and the change names what that gives up. The mechanism fits where it lives (the extension carries the script, the settings sit outside it) and reuses the existing review, tasks and features as evidence.
**Read:** in full: `.specify/extensions/design-build/scripts/gate.py`, `.github/workflows/gate.yml` (and its template copy, byte-identical), both `merge-policy.json` files, the `speckit-build` and `speckit-design` skill diffs, the `docs/get-started/design-and-build.md` and `docs/reference/limitations.md` diffs, `ProjectTemplateSuite` and `DesignAndBuildDocumentationSuite` diffs, `Justfile`, `CLAUDE.md`, `ci.yml`, `extension.yml`, `.scaffold-modes`, `.claude/rules/testing.md` diff. `MergeGateSuite.scala`: the fixture, the stand-in `gh`, the settings, signer, review, marked-read and workflow tests; the remaining per-reason cases skimmed. Against the change: spec FRs and edge cases, `plan.md`, `contracts/gate.md`, `data-model.md` reasons, `tasks.md` (44 of 44 done), and `research.md` "Found during implementation". Skimmed: the command-file copies under `.specify/extensions/design-build/commands/` (held equal to the skills by `DesignAndBuildExtensionSuite`) and the rendered copies under `marketplace/` and `ankka.g8/` (written by `just docs-sync`). The eight feature files and GLOSSARY were checked only for the scenarios cited here. Not reviewed: the sibling repositories' draft pull requests and `../ankka-brain/conventions.md` (FR-034, FR-036), which are outside this range.
**Size:** 53 files, +5396 -60. About 2,000 lines are hand-written code (Python 693, Scala 1,313). The rest is the spec set (~1,800), docs and skill prose, and rendered copies. That is above the size where defect-finding falls off, but script, workflow, skills and page are one decision that does not work in part, so no split is asked for.

## Blocking

- `.specify/extensions/design-build/scripts/gate.py:429-438` — issue (blocking): on a pull request from a fork, the gate reads the merge policy, the protected paths and the signers from the **fork's** default branch, not the repository's.
  Under `--head head`, `judge` takes `top = toplevel(head)` and `read_settings(top, default)` reads `origin/<default>:.specify/merge-policy.json` inside `head/`. The workflow checks `head/` out from `github.event.pull_request.head.repo.full_name`, so for a fork `origin` is the fork, and its author controls its `main`. The merge base, and so `protected-path` and `settings-altered`, are also computed against the fork's `main`. The base checkout, which holds the real default branch, is used only for the script.
  Confirmed by a run: an upstream stating `gated` with `.github/**` protected, and a fork whose `main` states `reviewed` and whose branch alters `.github/x.yml`. Run from the upstream checkout as the workflow runs it (`gate.py check --head head`), the gate prints `merge policy: reviewed` / `passed`. The same head judged against upstream's `main` is held for `no-change-directory`, `protected-path` and `settings-altered`. (Script: `fork-demo.sh` in the review's scratchpad.)
  This breaks FR-005 and the property the change rests on, stated in `gate.yml`'s header ("a change cannot rewrite the check that judges it"), in `docs/get-started/design-and-build.md:95` ("a change cannot loosen the rules it is judged by") and in `.claude/rules/testing.md:57`. ankka is public, so anyone can open such a pull request, and the `gate` check goes green on it. The build would not ask to merge it, but a person or a later automation reading "gate passed" as "may merge without a person" would be wrong.
  `MergeGateSuite` never runs `--head` against a second repository. Every case runs the script inside the judged clone, and the workflow test only greps `gate.yml` for lines, so the suite cannot go red on this. The recorded runs used same-repository branches only.
  Suggestion: read the settings, the default branch and the base commit from the script's own checkout, not from `--head`, and judge `--head` against that base. For example:
  - compute `top_base = toplevel(os.getcwd())` and `read_settings(top_base, default)`;
  - in the workflow, fetch `${{ github.event.pull_request.base.sha }}` (or the default branch) from the base repository into `head/` (`git -C head fetch <base checkout path> <default>:refs/gate/base`, a local fetch that runs nothing from the head);
  - take the merge base against that ref, never against `head/`'s `origin`.

  Then add a `MergeGateSuite` case with a fork-shaped `--head` whose own `origin/main` states `reviewed`, and break it once as the quickstart does for the others.
  Resolved: the settings and the merge base come from the gate's own checkout, its default branch fetched into the head as `refs/gate/default`; the fork case in `MergeGateSuite` is red against the old script and green now; the workflow's header says so, 3cafe5140

## Should fix

- `.specify/extensions/design-build/scripts/gate.py:583-619` — issue (non-blocking): "marked read" outlives the code that was read.
  An approval counts whatever commit it was given on, because the reviews API's `commit_id` is not compared with the head. The label `read-by-a-person` stays through any later push. A person who read commit A and approved it therefore leaves every later commit passing the `gate` check with its reasons named. FR-020a ties "marked read" to a person having read the pull request.
  Suggestion: count an approval only when its `commit_id` is the event's `pull_request.head.sha`. For the label, either have the build remove it after any push it makes (the build already edits labels), or compare the time of the last `labeled` event with the head commit's push. At least, say on the page under "Held for a person", and in `limitations.md` under "The gated merge policy", that a later push is not re-read unless GitHub's "dismiss stale approvals" is on and the label is removed.
  Resolved: an approval counts only when its `commit_id` is the head's (a stale-approval case added); the label stands until removed, said on the page and in `limitations.md` (the gate's token is read-only, so it cannot remove the label, and a push time is not in the reviews API), 3cafe5140, 7919ed84f
- `.specify/extensions/design-build/scripts/gate.py:156-161` — issue (non-blocking): `protected-paths` or `signers` given as a string, not a list, is accepted.
  `all(isinstance(p, str) for p in ".github/**")` is true, and each character becomes a one-character glob that matches almost nothing. A slip in the settings file therefore silently unprotects every path, where the script's rule elsewhere is "cannot decide, exit 2". A `signers` string fails the next check only by accident.
  Suggestion: `if not isinstance(paths, list) or not all(isinstance(p, str) for p in paths): raise Undecided(...)`, the same for `signers`, and one `MergeGateSuite` case.
  Resolved: either one not a list cannot be decided (exit 2), with a case for each, 3cafe5140

## Nits

- `specs/069-merge-policy/contracts/gate.md:26` — nitpick (non-blocking): the contract's example prints `(altered)`, but the script prints the verb form `(alters)`, `(adds)`, `(renames)`, `(removes)` (`gate.py:107`, `208`), as `gate.feature` does. Align the contract.
  Resolved: the contract says `(alters)`, 7919ed84f
- `modules/testkit/src/test/scala/com/thinkmorestupidless/ankka/testkit/MergeGateSuite.scala:129` — nitpick (non-blocking): `FunFixture[Repo](_ => makeRepo(), _ => ())` leaves every temporary repository, with its private test keys, in the temp directory. Delete the fixture's directory on teardown.
  Resolved: the fixture's teardown removes the test's directory, keys included, 3cafe5140
- `.specify/extensions/design-build/scripts/gate.py:131,352,458,592` — nitpick (non-blocking): `open()` without `encoding=` where the rest of the script names `utf-8`. An event payload with a non-ASCII login read under a non-UTF-8 locale would raise. A malformed event JSON also escapes `main` as a traceback with exit 1 ("held") rather than exit 2 ("cannot decide"). That fails safe, but differs from the contract's exit table.
  Resolved: every text `open()` names `utf-8`, and an event payload that is not JSON cannot be decided (exit 2), 3cafe5140, f2560aae3

## Questions

- `.specify/extensions/design-build/scripts/gate.py:556` — question: a blocking or should-fix finding resolved `Answered:` passes `finding-not-fixed`. FR-015.7 holds what was "declined or left rather than fixed", and an answer is not a fix. Is `Answered` meant to be accepted only under `Questions`? If so, holding `Answered` on blocking or should-fix findings settles it. If it is meant for every kind, a sentence in `data-model.md` would settle it.
  Resolved: an answer settles a question only; under a blocking or should-fix finding it now holds the change (`finding-not-fixed`), with two cases; FR-015.7, the reason's sentence and the page say "declined, answered or left", f2560aae3
- `.claude/skills/speckit-build/SKILL.md:237` — question: after the build merges the default branch in and pushes, the earlier `gh pr merge --auto` request still stands. GitHub can merge as soon as the new checks go green, before the build's own `gate.py check` on the new head has run, which is the second half of FR-020. Since the gate judges relative to the merge base this is likely harmless, but is that ordering intended? Withdrawing the request before the push and asking again after both gates pass would make FR-020 hold literally.
  Answered: intended. The request stands across the push, but `main` requires the `gate` check on a head up to date, so GitHub cannot merge before the gate's run on the new head passes; that run is the same script over the same tree as the build's own check, so withdrawing and asking again would add a window without adding a decision. The build's own check still runs on the new head and withdraws the request if it holds.
- `.specify/extensions/design-build/scripts/gate.py:600-606` — thought: the label counts whoever applied it, the pull request's author included. In ankka the build acts as the signer's own account, so "the build never applies `read-by-a-person`" is held only by the skill's text. That may be the accepted trade, but `What gated gives up` could say it.
  Resolved: "What `gated` gives up" says the label counts whoever applies it and that the build never does, f2560aae3

## Praise

- `.specify/extensions/design-build/scripts/gate.py:86-87, 687-689` — praise: "cannot decide" is its own exit code and never reads as passed. `ProjectTemplateSuite` proves it on a template with no `origin/main`. This is the project's "could this check pass while false" rule built into the script.
- `.specify/extensions/design-build/scripts/gate.py:441-472` — praise: each signer is written into `allowed_signers` under a principal of its position, not its name. This closes the pattern-matching trap (a signer named `*`) that a direct name would have opened, and `research.md` records why.
- `modules/testkit/src/test/scala/com/thinkmorestupidless/ankka/testkit/MergeGateSuite.scala:679-695` — praise: the review parser is held against every real `review.md` under `specs/`, not a fixture written to match it. The suite clears `GITHUB_*` from the environment, so CI cannot leak into a case.
- `specs/069-merge-policy/research.md` "Found during implementation" — praise: the recorded runs on a scratch repository found three real defects that no offline test could (the label re-triggering the required check, a required review waiting for ever, duplicate push and pull request checks). The skill was fixed for each.
- `docs/get-started/design-and-build.md` "What `gated` gives up" — praise: the page states plainly that nobody read the code and that a sign-off is only as good as the key. `DesignAndBuildDocumentationSuite` holds the page's reason list to `gate.py reasons` both ways.

## Out of scope

- note: `research.md` records that the project template's `ci.yml` fails its push run after a force-push, diffing from a `before` commit the remote no longer has. Worth an issue against the template.

## Checks applied

**General checklist:**
- Applied: Correctness, Design and scope, Error handling, Security (a CI workflow on `pull_request_target`, a credential-bearing `gh` call, and settings read across a trust boundary), Tests, API and compatibility (a new extension version, a new required check, a template addition), Documentation, and Commit and PR hygiene (19 commits, all Conventional with scope `069`; no pull request yet, so its title and template were not checked).
- Skipped: Data and migrations (no schema), Concurrency (no threads; the build's polling was read as part of Correctness), Performance (the plan's five-second goal is recorded in `research.md`, not re-measured), and Dependencies (none added; `python3` and `ssh-keygen` are declared in `extension.yml`).

**Language checklists:**
- Python (`gate.py`): `pr-review-python`'s groups applied from the summary: subprocess with argument lists (no shell), exception handling and exit codes, file encodings, and `typing` on 3.9.
- Scala (test suites only): fixtures, hermeticity (temp dirs, no fixed ports, `GITHUB_*` cleared) and assertions that can fail.

**Project rules read:** `CLAUDE.md`, and from `.claude/rules/`: `testing.md` (the new gate entry), `build-and-release.md` (scaffold modes, the `specKit` copy in `build.sbt`) and `docs.md`.

**REVIEW.md, "every sample in every language":** applied. The changed page (`docs/get-started/design-and-build.md`, `kind: guide`) names no `languages` and documents tooling, not something a service can do. The diff reaches no SDK (`tasks.md`: "Languages reached: none"), so no tab set, sample or language reason is owed. The only code blocks are JSON settings and shell commands. The limitations page gains a section for the policy, which the blocking finding would extend (fork pull requests).

**Enforced by tooling, not reviewed:** scalafmt (pre-commit hook), the commit-message hook, `docs check`, `just features`, and `ci-coverage.py` (`ci.yml` claims the two new files).

**Tests run:**
- A scratch reproduction of the fork case against this branch's `gate.py`, with the output quoted above.
- `MergeGateSuite`, `DesignAndBuild*Suite` and `ProjectTemplateSuite`: not run. Each needs an sbt compile of `testkit` or `cli`, which takes minutes, and `research.md` T042 records them green. No run of them can show the blocking finding, because no case exercises `--head` against another repository.

## Second round

# Review: fixes to the first round (ed1b30807...eddfb77cd)

**Verdict:** Approve with comments. The two should-fix findings are spec-set drift, and fixing them is expected before merge.
**What it does:** Under `--head`, the gate now reads the settings and the merge base from the default branch of the checkout it runs from, fetched into the head as `refs/gate/default`. An approval counts only on the head commit. Settings lists that are not lists cannot be decided. `Answered` under a blocking or should-fix finding holds the change. Text files are opened as UTF-8, and the page and limitations say how long the label and an approval count for.
**Should it exist:** yes. It answers the first round's findings.
**Read:** in full: the diff of `gate.py` (`judge`, `pinned_default`, `read_settings`, `merge_base`, `marked_read`, `default_branch`) with `findings` and `decide` around it, `.github/workflows/gate.yml` (byte-identical to the template's copy), and the `MergeGateSuite` diff with its workflow test (lines 860-886). Also the page and limitations hunks (the rendered copies under `marketplace/` and `ankka.g8/` carry identical hunks), and the `spec.md` and `contracts/gate.md` hunks. Outside the diff: `contracts/gate.md` in full, `data-model.md` reasons and its "Marked read" row, `features/design-and-build/gate.feature`, and `.claude/rules/testing.md`.
**Size:** 17 files, +262 -51. About 160 lines are hand-written code (Python 89, Scala 72). The rest is prose, its rendered copies, and this review.

### First-round resolutions

- Blocking, a fork's settings: **holds.** In the workflow, the default branch is checked out at the top with `fetch-depth: 0`, so `refs/remotes/origin/<default>` exists there, and the head is a separate repository in `head/`. `judge` therefore takes the pinned branch (`here` differs from `top`). It takes the default branch's name from the event, and fetches `refs/remotes/origin/<default>` from the top checkout into `head/` as `refs/gate/default`. The settings (`read_settings(top, PINNED)`) and the merge base (`merge_base(top, PINNED)`) are both read against it. The first round's `fork-demo.sh` against this `gate.py` now prints `merge policy: gated` and holds for `no-change-directory`, `protected-path` and `settings-altered`. That is the same answer as the head judged against upstream's `main`. The fetch runs nothing from the pull request. `upload-pack` runs in the top checkout, which is trusted. `head/.git` (its config and hooks) is written by `actions/checkout`, not by the pull request, and has no credentials. No submodule is populated. The script already ran `git diff`, `merge-base` and `cat-file` in `head/` before this change, so the fetch adds no new surface. `MergeGateSuite`'s fork case lays the repositories out the way the job does, and would fail against the old script, which printed `merge policy: reviewed`. The local paths (no `--head`, and `sign-off`) still read the checkout's own `origin`, which is correct there.
- Should fix, stale approval: **holds.** `marked_read` compares `commit_id` with the event's `pull_request.head.sha`, which is the commit the workflow checks out, and a missing `commit_id` counts as not read. The stale case can fail. The label standing through later pushes is the documented fallback the suggestion allowed, and it is now on the page and in `limitations.md`. `data-model.md` and the contract were not updated (see Should fix).
- Should fix, string lists: **holds.** Both lists are type-checked before their elements, and there is a case for each. Note that `"signers": null` is now undecided, where `or []` used to accept it. That is stricter and consistent with exit 2.
- Nit, `(alters)` in the contract: **holds.**
- Nit, fixture teardown: **holds.** The fixture removes the whole per-test parent directory, which holds the repositories, the keys and the stub.
- Nit, encodings and malformed payload: **holds in part.** Every text `open()` names `utf-8`, and a payload that is not JSON exits 2. A payload that is not UTF-8, or JSON that is not an object, still escapes as exit 1 (see Nits).
- Question, `Answered` on a finding that needed a fix: **holds** in the script, a test of two rows, FR-015.7, the user story, the reason's sentence and the page. It does not hold in `gate.feature` or `data-model.md` (see Should fix).
- Question, the auto-merge request standing across a catch-up push: **the answer holds.** The required `gate` check on an up-to-date head orders the merge after the gate's run, and that run is the same script over the same tree.
- Thought, who may apply the label: **holds.** "What `gated` gives up" now says it.

### Blocking

None.

### Should fix

- `features/design-and-build/gate.feature:52-62` — issue (non-blocking): FR-015.7 now holds an `Answered` blocking or should-fix finding, but the living feature's outline is still "declined or left" with four rows. `MergeGateSuite.scala:578`, the test named after that outline, now runs six rows, `answered` among them. `specs/069-merge-policy/data-model.md:53` still gives reason 7 as "declined or left". `.claude/rules/testing.md` says the acceptance scenarios live in the features, so the feature now says less than the spec and the test.
  Suggestion: rename the outline (and the test) to "declined, answered or left", add the two `answered` rows, and update `data-model.md` row 7 to the reason's new sentence.
  Resolved: the scenario is "…declined, answered or left…" with six rows, the spec and the test name it, and `data-model.md` says the same, f74afffb8
- `specs/069-merge-policy/contracts/gate.md:9-11, 82-85` and `specs/069-merge-policy/data-model.md:72` — issue (non-blocking): the contract still says the settings are `.specify/merge-policy.json` "as `origin/<default>` holds it", and marked read is "its latest review ... is an approval". Neither is what the script now does. Under `--head` in another checkout, the settings and the merge base come from the running checkout's default branch, fetched as `refs/gate/default`. An approval counts only on the head commit. The exit-2 table also omits the new undecided causes: the default branch cannot be fetched into the head, a list setting is not a list, and the event payload is not JSON.
  Suggestion: state both rules in the contract's `check` and "Marked read" sections, extend the exit-2 row, and make `data-model.md`'s "Marked read" row say "an approval of the head commit".
  Resolved: the contract says where the settings come from under `--head`, the approval of the head commit, the label standing and the new undecided cases; the data model's row follows, f74afffb8

### Nits

- `.specify/extensions/design-build/scripts/gate.py:200-212` — nitpick (non-blocking): the default-branch checkout's full history is now load-bearing, and no test holds it. With a shallow top checkout and a fork head that lacks upstream's tip, `git fetch` refuses the shallow update but exits 0, and the gate then says "refs/gate/default is not known here: fetch the default branch first". I reproduced this by cloning the base with `--depth 1` in a variant of `fork-demo.sh`. The gate exits 2 and fails safe, but the message points the wrong way. `MergeGateSuite`'s workflow test (`:864-876`) checks `persist-credentials: false` but not `fetch-depth: 0`.
  Suggestion: after the fetch, verify `refs/gate/default` in `head` and raise `Undecided` naming a shallow default-branch checkout. Also add `fetch-depth: 0` (once per checkout) to the workflow test's required lines.
  Resolved: a default branch that does not arrive in the head says the gate's own checkout must hold its full history, and the workflow test holds both checkouts to `fetch-depth: 0`, f74afffb8
- `.specify/extensions/design-build/scripts/gate.py:131-135, 624-628` — nitpick (non-blocking): only `json.JSONDecodeError` is caught. A payload that is not UTF-8 raises `UnicodeDecodeError`, and a JSON array raises `AttributeError` on `.get`. Both still leave `main` as a traceback with exit 1, and no case covers a malformed payload. This fails safe, but it differs from the contract's exit table.
  Suggestion: catch `ValueError` (which covers both decode errors), raise `Undecided` when the payload is not a `dict`, and add one case.
  Resolved: any payload that is not JSON, not UTF-8 or not an object cannot be decided, with a case, f74afffb8
- `features/design-and-build/gate.feature:120` — nitpick (non-blocking): the two new behaviours have tests but no scenario. One test is "a pull request from a fork is judged by the repository's settings, not the fork's". The other is the stale-approval case, which sits inside the marked-read test. Each states something a reader of the feature would want to see.
  Suggestion: add the scenarios "a pull request from a fork is judged by the repository's settings, not the fork's" and "an approval of an earlier commit does not mark the pull request read", and name the stale case's test after the second.
  Left: nit. The fork and the stale approval are held by tests named for them; a scenario each needs glossary words (fork, head commit) the design did not settle, which is a design change for a later feature.

### Questions

- `.specify/extensions/design-build/scripts/gate.py:209` — thought: the fetch into `head/` is safe today because no submodule in `head/` is populated, and `fetch.recurseSubmodules` defaults to on-demand. Passing `--no-recurse-submodules` would make "runs nothing from the pull request" independent of the runner's git configuration and version. No answer is needed beyond taking it or not.
  Resolved: the fetch passes `--no-recurse-submodules`, f74afffb8

### Praise

- `.specify/extensions/design-build/scripts/gate.py:198-212` — praise: the fix follows the first round's suggestion and goes one better. Pinning the default branch into the judged repository under a ref of the gate's own (`refs/gate/default`) means every later git call reads one commit, with no second remote to mix up. The docstring says why.
- `modules/testkit/src/test/scala/com/thinkmorestupidless/ankka/testkit/MergeGateSuite.scala` fork case — praise: it reproduces the job's layout (a bare fork, the fork's `main` stating `reviewed`, and the head cloned beneath the default branch's checkout). It asserts the policy line as well as the hold, so it is red against the old script for the right reason.

### Checks applied

**General checklist:**
- Applied: Correctness, Error handling, Security (a `pull_request_target` workflow and a fetch run across a trust boundary), Tests, Documentation, and Commit and PR hygiene (4 commits, all Conventional with scope `069`, types matching their content; still no pull request).
- Skipped: Data and migrations, Concurrency, Performance, Dependencies, and API and compatibility (nothing new beyond the gate's stricter answers, which only move "passed" to "held" or "cannot decide").

**Language checklists:**
- Python: exceptions and exit codes, subprocess argument lists, and encodings.
- Scala (tests): fixtures and teardown, whether each new case can fail, and hermeticity.

**Project rules read:** `CLAUDE.md` and `.claude/rules/testing.md`, which holds the merge policy's entry and the rule on living features.

**REVIEW.md, "every sample in every language":** applied. The diff reaches no SDK and adds no sample. The page's changes are prose about the gate, and the limitations entry is about the policy, not a language. Nothing is owed.

**Tests run:**
- `sbt 'testkit/testOnly *MergeGateSuite'`: 37 passed, 0 failed. This was on the machine's JDK 27, since no JDK 21 is installed, but the suite drives a Python script and git.
- `fork-demo.sh` against this `gate.py`: held, `merge policy: gated` (quoted above).
- A shallow-base variant of it: exit 2, with the misleading message quoted in Nits.
