# Tasks: Merge policy

**Input**: Design documents from `specs/069-merge-policy/`

**Prerequisites**: plan.md, spec.md, research.md (R1 to R15 and its verify list), data-model.md,
contracts/ (gate.md, skills.md, merge-report.md, page.md), quickstart.md

**Tests**: every scenario the spec names ends as a test that fails without the feature, or as a
recorded run (research R14). The suite tasks are not optional, and each suite is written before the
code it proves.

**Organization**: by user story, in the order they can be built: the gate (US4) comes before the
gated merge (US3) that depends on it. Every path is relative to the repository root unless it
starts with `../`, which is a sibling checkout. Languages reached: none; the page documents tooling
and carries no service sample.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: can run in parallel (different files, no dependency on an unfinished task)
- **[Story]**: US1 the merge policy, US2 the sign-off, US3 the gated merge, US4 the gate and held
  pull requests, US5 the merge report, US6 every repository, US7 the page

## Phase 1: Setup

**Purpose**: the script's skeleton and its two recipes, so every later task has a place to write to

- [X] T001 Create `.specify/extensions/design-build/scripts/gate.py`: Python 3.9+, standard library only, executable, an `argparse` entry with the subcommands `check`, `sign-off`, `digest` and `reasons` and the flags `contracts/gate.md` gives each; every subcommand prints "not implemented" and exits 2
- [X] T002 [P] Add the `gate` and `sign-off` recipes to `Justfile` exactly as `contracts/gate.md` gives them, each with a one-line comment above it
- [X] T003 [P] In `.specify/extensions/design-build/extension.yml` set `version: "0.2.0"`, add `python3` and `ssh-keygen` under `requires.tools` (both `required: true`), and extend `description` with one sentence: the merge policy, the gate and the sign-off

---

## Phase 2: Foundational

**Purpose**: the suite's fixture and the gate's reading of a repository, which every story needs

- [X] T004 Write `modules/testkit/src/test/scala/com/thinkmorestupidless/ankka/testkit/MergeGateSuite.scala` (munit, no actor system, finds the repository root as `DesignAndBuildExtensionSuite` does): a fixture that makes a throwaway directory holding a bare `origin`, a clone whose default branch `main` is pushed with an optional `.specify/merge-policy.json`, a helper that cuts a change's branch and writes a change's directory (`spec.md` naming one scenario of a feature file it also writes, `plan.md`, `contracts/a.md`, `tasks.md` with two work items, `review.md` in the build's format), a helper that makes an ed25519 key with `ssh-keygen -N ""`, and `gate(args*)` that runs `python3 <root>/.specify/extensions/design-build/scripts/gate.py` in the clone and returns exit code and output. Every `git` call sets `user.name`, `user.email` and `commit.gpgsign=false` itself. A missing `python3`, `git` or `ssh-keygen` fails the suite, never skips it. One first test, "the fixture's repository has an origin and a default branch", green
- [X] T005 In `gate.py`, implement the shared reading (research R3, R7): the default branch (`origin/HEAD` with `origin/` taken off, else `main`); the settings from `git show origin/<default>:.specify/merge-policy.json` (absent file or field: `reviewed`; unreadable JSON: exit 2); the base (`--base`, else `GITHUB_BASE_REF`, else the default branch); `--head <dir>`; the change as `git diff --name-status -M <merge-base>` plus uncommitted and untracked files when judging a working tree, a rename counted under both names; the change's directory as the directories under `specs/` with no file at the merge base; glob matching as `.github/ci-coverage.py` reads globs (`**` spans directories, `*` stays within one, dotfiles included). Exit 2 with a plain message when not in a git repository or `origin/<default>` is missing
- [X] T006 In `gate.py`, implement `reasons`: the ten ids of `data-model.md` in order, each with the sentence the page will list, tab-separated, from one table in the script that `check` also uses for its messages

**Checkpoint**: `sbt 'testkit/testOnly *MergeGateSuite'` green with one test; `python3 .specify/extensions/design-build/scripts/gate.py reasons` prints ten lines

---

## Phase 3: User Story 1 - A repository states its merge policy (Priority: P1) 🎯 MVP

**Goal**: one setting on the default branch, `reviewed` when absent, and nothing changes under it

**Independent Test**: quickstart section 1 for the gate's part; the first recorded run (policy absent) ends as today

- [X] T007 [US1] In `MergeGateSuite`, add tests named after their scenarios, red first: "the gate passes a pull request under the reviewed policy without reading it" (settings `reviewed`, and no settings file: `passed`, exit 0, output names `reviewed`, with a change that would have every reason); "a merge policy the build does not know is said and treated as reviewed" (settings `trunk`: output says `"trunk" is not a merge policy`, exit 0); "the merge policy is read as the default branch states it, not as the change states it" (default `reviewed`, the change's branch writes `gated`: `reviewed`)
- [X] T008 [US1] In `gate.py`, implement `check`'s first lines and the `reviewed` and unknown-value answers so T007 is green; under `gated` it goes on to the reasons (none implemented yet: `passed`)
- [X] T009 [US1] In `.claude/skills/speckit-build/SKILL.md`, add the section "The merge policy" after "What it reads" as `contracts/skills.md` ("Reading the merge policy", "At the start") gives it, add the merge policy to what "The end" prints, and reword the closing rule as that contract's last bullet says; under `reviewed` no other sentence changes. Copy the body to `.specify/extensions/design-build/commands/speckit.build.md` so the two stay equal
- [X] T010 [US1] In `DesignAndBuildExtensionSuite`, add tests named after the scenarios of `features/design-and-build/merge-policy.feature` that a file read can prove: the build's body reads the policy from `origin/<default>` and never from the working tree; it says an unknown value and goes on as `reviewed`; its end prints the policy; and for "the build neither merges, tags, publishes nor deploys" (`build.feature`, changed) that the closing rule still forbids tagging, publishing and deploying and allows a merge only by asking GitHub under `gated`. Run the suite: green, and the body-equality test with it

**Checkpoint**: a repository with no settings file behaves as before; the gate says `reviewed`

---

## Phase 4: User Story 2 - The design signed off by a named person (Priority: P1)

**Goal**: a sign-off recorded under a declared signer's key, naming exactly the design signed

**Independent Test**: quickstart section 1: sign, change a spec line, see it differ, sign again

- [ ] T011 [US2] In `MergeGateSuite`, add tests named after the scenarios of `features/design-and-build/sign-off.feature` that files can prove, red first: "a sign-off records who signed, when, and the design they signed"; "a sign-off carries the signature of the developer who signed" (the `.sig` verifies with `ssh-keygen -Y verify` against the declared key); "a developer whose signature cannot be made records no sign-off" (three cases: no signers declared, a key that is no signer's, a key path that does not exist; each exits 2, says why, and leaves no `sign-off.json`); "a design that changed after its sign-off is no longer signed off" (one case per row of the outline: the spec, the plan, a contract, a scenario the spec names, the wording of a work item, the number of work items; each makes `digest` differ from the record); "a work item marked done does not change the design that was signed off" (`[ ]` to `[X]` and to `[x]`: the digest is the record's)
- [ ] T012 [US2] In `gate.py`, implement the parts and the digest (research R4, `data-model.md` "Sign-off"): `spec.md`, `plan.md`, each file under `contracts/`, `tasks.md` with every `- [x]`/`- [X]` read as `- [ ]`, and each scenario the spec names (references under "Acceptance Scenarios" with `added`, `changed` or no marker; `removed` is not a part) sliced from its feature file from its `Scenario`/`Scenario Outline` line to the next scenario or the end, with the file's `Background`; a named scenario the file lacks is a part whose digest is `missing`. Implement `digest` to print them
- [ ] T013 [US2] In `gate.py`, implement `sign-off` as `contracts/gate.md` gives it (research R5): signers from the default branch; the key from `--key` or `git config user.signingkey`; the declared signer found by comparing public keys; `sign-off.json` written, signed with `ssh-keygen -Y sign -n sign-off@design-build`, `sign-off.json.sig` beside it; any failure removes what was written and exits 2 with the reason. Resolve the verify-list item about a principal containing spaces here and record what was chosen in `research.md` under `## Found during implementation`. T011 green
- [ ] T014 [US2] In `.claude/skills/speckit-design/SKILL.md`, add the `sign-off` stage as `contracts/skills.md` ("/speckit-design") gives it: the stage table's last row, `--from sign-off` and its refusals, the stage's section with the AskUserQuestion options word for word, the commit `docs(NNN): sign off the design`, the one more line at the end, and the reading of the merge policy; say that under `reviewed` the stage does not run and nothing else changes. Copy the body to `.specify/extensions/design-build/commands/speckit.design.md`
- [ ] T015 [US2] In `DesignAndBuildExtensionSuite`, add tests named after the remaining scenarios of `sign-off.feature`, as file facts: the design asks for the sign-off only after `## Design finished` and only under `gated` ("a design that ends under the gated policy asks…", "a design under the reviewed policy asks for no sign-off"); "Not now" ends the design saying the pull request will be held; `--from sign-off` runs no earlier stage; a session without AskUserQuestion is refused before any stage; the design writes a sign-off only by running `gate.py sign-off`; and "the build never writes or alters a sign-off": the build's body never names `gate.py sign-off` except to say it never runs it. Green

**Checkpoint**: `just sign-off` in a fixture repository records a sign-off that `ssh-keygen` verifies

---

## Phase 5: User Story 4 - A pull request held for a person (Priority: P1)

**Goal**: the gate holds for each of the ten reasons, names them all, and runs on the pull request from the default branch

**Independent Test**: quickstart section 1: one change per reason, held and named; two reasons, both named

- [ ] T016 [US4] In `MergeGateSuite`, add one test per scenario of `features/design-and-build/gate.feature` not yet covered, named after it, red first, each under settings `gated` with one declared signer and a change that is otherwise signed off, done and reviewed: no sign-off; design changed after its sign-off; a sign-off whose signature does not hold (the outline's three rows: `.sig` deleted, `sign-off.json` edited after signing, signed by a key that is not declared); the signers read from the default branch (the change adds a signer and is signed by them: held); a work item not done (the output names its id); no review; the outline of blocking and should-fix findings declined or left (four rows, the output names the finding); a declined nit and an answered question pass; the outline of a protected path added to, altered, renamed and removed (the output names the pattern and the path); the outline of the settings altered (the policy, the protected paths, the signers); the base not the default branch (`--base other`); several reasons all named, each with what removes it; the protected paths read from the default branch; the same answer on a checkout with uncommitted changes as committed; no change's directory. Add one that runs the review reader over `specs/061-design-and-build/review.md` and expects every finding to have a resolution
- [ ] T017 [US4] In `gate.py`, implement reasons 1 to 4 (`no-change-directory`, `not-signed-off`, `design-changed` naming each differing part, `signature` verified with `ssh-keygen -Y verify` against an allowed-signers file written to a temporary directory from the default branch's `signers`; `ssh-keygen` missing: exit 2)
- [ ] T018 [US4] In `gate.py`, implement reasons 5 to 7 (research R6): unchecked work items by id; `review.md` missing or a finding with no resolution line; a `Blocking` or `Should fix` finding resolved `Declined:` or `Left:`, in any round. Settle the verify-list item about an empty findings section from the `review.md` files under `specs/` and record it in `research.md`
- [ ] T019 [US4] In `gate.py`, implement reasons 8 to 10: each changed path matched against the default branch's `protected-paths`; `.specify/merge-policy.json` touched; the base not the default branch. Print every reason found, in order, each with its "removes it" line, to stdout and to `GITHUB_STEP_SUMMARY` when set; exit 1 when held. T016 green
- [ ] T020 [US4] In `gate.py`, implement `check --pull-request` (research R8, `contracts/gate.md` "Marked read"): only when the answer is held, read the pull request from `GITHUB_EVENT_PATH` and ask `gh api` for its labels and reviews; marked read when it carries `read-by-a-person` or its latest review by a collaborator other than its author is an approval; then print the last line the contract gives and exit 0, the reasons still printed. `gh` failing: exit 2. In `MergeGateSuite` add, named after their scenarios, "a held pull request a person marked read passes the gate's check with its reasons named" (a stub `gh` on `PATH` answering from a file: with the label, with an approving review by another collaborator, and with only the author's own approval, which stays held) and "a pull request marked read is still held on a checkout" (no `--pull-request`: exit 1)
- [ ] T021 [US4] Create `.github/workflows/gate.yml` as `contracts/gate.md` ("The workflow") gives it: `pull_request_target` with the seven types, `permissions` read-only, one job `gate` that checks out the default branch with full history, the pull request's head into `head/` with `persist-credentials: false`, and runs `gate.py check --head head --pull-request` with `GH_TOKEN`; a comment at its top saying why the script is the default branch's and that nothing under `head/` is executed
- [ ] T022 [US4] In `.github/workflows/ci.yml`, make the filters claim `.specify/merge-policy.json`, `.specify/extensions/design-build/scripts/**` and `.github/workflows/gate.yml` under the job that runs `MergeGateSuite` and the extension suite (`build`), and run `python3 .github/ci-coverage.py`: every file claimed, every pattern matching

**Checkpoint**: `sbt 'testkit/testOnly *MergeGateSuite'` green; breaking `check` to stop at the first reason turns "several reasons" red

---

## Phase 6: User Story 3 - A gated pull request merges itself (Priority: P1)

**Goal**: under `gated`, a signed-off change whose checks and gate are green is merged by GitHub on the build's request; a held one is left for a person

**Independent Test**: quickstart section 4, rows two to seven

- [ ] T023 [US3] In `.claude/skills/speckit-build/SKILL.md`, write the gated procedure as `contracts/skills.md` ("/speckit-build") gives it: the decision recorded in the spec's `## Clarifications` under `gated`; the new rows of "Where to start" from `data-model.md`; under "Watching the checks" a subsection "Under the gated merge policy" with its four numbered steps (the gate missing from the checks, the red check the default branch shares, the gate's answer with the held and the asking branches, waiting to merge and bringing the branch up to date) and every command the contract names (`gate.py check --base`, `gh pr ready`, the `gated-merge` label, `gh pr merge --auto --squash`, never `--admin`, `gh pr merge --disable-auto`); the three endings under "The end". Copy the body to `.specify/extensions/design-build/commands/speckit.build.md`
- [ ] T024 [US3] In `DesignAndBuildExtensionSuite`, add tests named after the scenarios of `features/design-and-build/gated-merge.feature` and the two build scenarios of `merge-policy.feature` ("a repository that states the gated policy without the gate among its checks…"), as file facts of the build's body: it asks for the merge only after every work item, the review and the pull request; never while a check is running or red; a red check the default branch shares is shown and not excused under `gated`; a refusal leaves the pull request ready with GitHub's words; `--admin` appears only as forbidden; a held pull request is marked ready with the reasons and never merged, labelled `read-by-a-person` or changed to pass the gate; behind the default branch it merges the default branch in and waits again; a conflict ends it ready; the states resume without redoing work; nothing is tagged, published or deployed. Green
- [ ] T025 [US3] Make the scratch repository for the recorded runs (quickstart section 4): `ankka init --language project` from this branch's CLI into a new directory, this branch's extension, skills, `gate.yml` and a `.specify/merge-policy.json` stating `gated` with one signer whose key is made for the scratch repository; ask the person through AskUserQuestion before creating it on GitHub ("create a private repository `<login>/merge-policy-scratch`" or "I will make it"); then `gh repo create --private`, push, and with `gh api` set its default branch to require the `gate` check and up-to-date branches and allow merge-when-ready. Record its name in `research.md` under `## Found during implementation`. This repository's rules are the proof's fixture; no rule of ankka's is touched
- [ ] T026 [US3] In the scratch repository, settle the first verify-list item: raise a pull request and confirm the `pull_request_target` job's check named `gate` appears on it and satisfies the required check. If it does not, stop and ask the person through AskUserQuestion with research's alternative as the other option; record the outcome in `research.md`
- [ ] T027 [US3] Recorded runs in the scratch repository, each with `/speckit-build` on a small designed change, recorded in `research.md` with the pull request's number and what was seen: (a) policy absent on the default branch: ends ready, never merged, says `reviewed`; (b) `gated`, signed off: merged with no review, label `gated-merge`, the build says where; (c) one spec line changed after the sign-off: held with `design-changed`, then signed off again and the build restarted: merged; (d) a change touching `.github/`: held with `protected-path`; the person labels it `read-by-a-person`: the check goes green and the build, started again, still does not merge it; (e) two signed-off changes green together: the second is brought up to date by its build and merges; (f) the `gate` job removed from the checks: the build says the gate is missing and ends as `reviewed`; (g) merge-when-ready disallowed: left ready with GitHub's refusal said. A run that does not go as the row says is a defect in the skill or the script: fix it, rerun, record both

**Checkpoint**: SC-001 seen: a signed-off change reached the scratch repository's default branch with no action by a person

---

## Phase 7: User Story 5 - A merge report to read afterwards (Priority: P2)

**Goal**: after a gated merge, one comment saying what landed, who signed, and each scenario's evidence

**Independent Test**: quickstart section 4, rows two and eight

- [ ] T028 [US5] In `.claude/skills/speckit-build/SKILL.md`, add the section "The merge report" as `contracts/merge-report.md` and research R10 and R11 give it: when it is written (the pull request carries `gated-merge` and GitHub merged it on the build's request), the comment's shape with `## Merge report` as its first line, where each field is read from, how evidence is found for each scenario (a suite that runs its feature file, else a test named after it; the check that runs it and that check's conclusion; "not run on this pull request"; "no evidence found"), the sentence that the result is the check's, the query that lists every gated merge, that a failure to write it is said and changes nothing, and the "reporting" state for a build started again. Copy the body to `.specify/extensions/design-build/commands/speckit.build.md`
- [ ] T029 [US5] In `DesignAndBuildExtensionSuite`, add tests named after the scenarios of `features/design-and-build/merge-report.feature`, as file facts of the build's body: the report follows a gated merge; it names the change, the signer and time, the commit, the review's outcome and every check; every scenario the spec names has a row; no evidence and not run are said in those words; `gh pr list --state merged --label gated-merge` is the listing; a report that cannot be written undoes nothing; a build started again writes a missing report and nothing else; a pull request a person merged gets none. Green
- [ ] T030 [US5] Recorded runs in the scratch repository, in `research.md`: (h) the merge report written on run (b)'s pull request, pasted whole, with one scenario that a test runs, one whose test's check was skipped, and one with no test; (i) a build stopped after its merge and started again: writes the report and nothing else; (j) the pull request of run (d), merged by the person: no report, not in the listing. Settle research R10's timeline question here; if a person's merge of a pull request the build had asked to merge cannot be told apart, ask the person through AskUserQuestion whether the edge case is narrowed, before changing any spec text

**Checkpoint**: SC-005 and SC-006 seen in the scratch repository

---

## Phase 8: User Story 6 - Every family repository, and new projects (Priority: P2)

**Goal**: ankka `gated`; the template `reviewed` with the gate ready; every sibling given the extension and stating nothing

**Independent Test**: `ProjectTemplateSuite`; a sibling's build ends as `reviewed`

- [ ] T031 [US6] Create `.specify/merge-policy.json` for ankka: `"merge-policy": "gated"`; `protected-paths` `.github/**`, `.githooks/**`, `action/**`, `homebrew/**`, `.specify/extensions/design-build/**`, `.claude/skills/speckit-design/**`, `.claude/skills/speckit-build/**`, `kustomization/components/postgres/ddl/**`; one signer, the maintainer: `name` from `git config user.name`, `key` the public half of `git config user.signingkey`. No email is written. In `MergeGateSuite` add a test that this file parses, states a known policy, and that every protected path matches a tracked file
- [ ] T032 [P] [US6] Add to the project template `cli/src/main/templates/project/.specify/merge-policy.json` (`reviewed`; `protected-paths` `.github/**`, `.specify/extensions/design-build/**`, `.claude/skills/speckit-*/**`; `signers` empty) and `cli/src/main/templates/project/.github/workflows/gate.yml`, the same file as ankka's; confirm in `build.sbt` that `specKit` carries `scripts/gate.py` into the template (it walks the extension's directory) and that `.scaffold-modes` marks it `exec` if the template's other scripts are
- [ ] T033 [US6] In `cli/src/test/scala/com/thinkmorestupidless/ankka/cli/ProjectTemplateSuite.scala` and `DesignAndBuildExtensionSuite`, add tests named after "a project made from the template has the merge policy, stated as reviewed, and the gate" and "a repository given the merge policy stays reviewed until it states otherwise" (the extension's directory holds no settings file, so a copy states nothing), and extend "design and build copied into a repository and registered can be started there" to require `scripts/gate.py`. Assert that the template's `gate.yml` and ankka's are byte for byte the same. Run `sbt -Dankka.template.tests=project 'cli/testOnly *ProjectTemplateSuite'` and the extension suite: green
- [ ] T034 [P] [US6] Rewrite `.specify/extensions/design-build/README.md` to cover the merge policy: the settings file and why it is outside the extension, the gate and its four subcommands, the workflow, the two labels, installing by copy (the directory, the two skills, and for `gated` the workflow and the settings file), and that a copy changes nothing until the repository states `gated`
- [ ] T035 [US6] For each sibling checkout that has spec-kit, a `.specify/` directory (the directories beside this one and `~/Documents/projects/eitheror/ankka-modules`; one per repository, skipping extra worktrees of the same repository and this repository's own): cut a worktree and branch `chore/merge-policy` from its default branch, copy `.specify/extensions/design-build/` and `.claude/skills/speckit-design/` and `speckit-build/` over (where the sibling did not have `design-build`, also register it under `installed` in its `.specify/extensions.yml` and copy whichever of `bdd` and `review` it lacks, as spec 061 installed them), write no settings file and no workflow, commit (`chore: design-build 0.2.0, the merge policy and the gate`), push, and raise a draft pull request whose body says the repository stays `reviewed` until it states otherwise. List each repository and its pull request in `research.md`; a repository that cannot be pushed to is listed with why
- [ ] T036 [P] [US6] In `../ankka-brain/conventions.md`, change the feature workflow from the person approving and merging to: the person signs off the design, reads the merge reports, and marks read and merges what is held; say it takes effect in a repository when that repository states `gated`, and that ankka does from the merge of this feature. Commit and push to the brain's `main` in the same step
- [ ] T037 [P] [US6] In `.claude/rules/testing.md` add a dated paragraph beside the design-build one: the gate, `MergeGateSuite`, that the settings and the script are read from the default branch, and that `gate.yml` runs on `pull_request_target`; in `CLAUDE.md` add `just gate` and `just sign-off` to Commands and one sentence under the CI paragraph that `gate` runs on every pull request and is never skipped by `changes`

**Checkpoint**: ankka's tree states `gated`; this change's own pull request is still `reviewed`, because the default branch states nothing until it lands

---

## Phase 9: User Story 7 - The merge policies in the documentation (Priority: P3)

**Goal**: the page says the two policies, the sign-off, every reason, the settings, what GitHub must be set to, where the reports are, and what `gated` gives up

**Independent Test**: `just docs`; `DesignAndBuildDocumentationSuite`

- [ ] T038 [US7] In `DesignAndBuildDocumentationSuite`, add four tests named after the new scenarios of `features/documentation/design-and-build.feature`, red first: the page names both policies and what the developer does under each, what a sign-off records and stands for, and where the merge reports are read; the page lists every reason, each line of `gate.py reasons` (run by the suite) appearing on the page and no reason listed that the script lacks, and says how protected paths and signers are declared and how a held pull request is marked read; the page says `gate` must be a required check and that pull requests must be allowed to merge when their checks pass; the page says nobody has read the code, that a sign-off is as trustworthy as the signer's key, and that a key that signs without its owner present does not show a person signed
- [ ] T039 [US7] Edit `docs/get-started/design-and-build.md` as `contracts/page.md` gives it: the frontmatter `description`, the three changed sections, and the new `## How the pull request merges` with its seven parts in order, the settings file shown whole, the reasons as the script prints them. The page stands alone, tells no history, names no other product. T038 green
- [ ] T040 [P] [US7] In `docs/reference/limitations.md`, add what the gated merge policy does not do: hosts other than GitHub; setting up branch rules or a merge queue; each test's own result in a merge report; gated merges of pull requests the build did not raise
- [ ] T041 [US7] Run `just docs-sync` then `just docs`: the rendered copies under `marketplace/` and `ankka.g8/` updated, every page passing

**Checkpoint**: the page read alone is enough to turn the scratch repository `gated` (SC-010)

---

## Phase 10: Polish & cross-cutting

- [ ] T042 Run `sbt scalafmtAll scalafmtSbt`, then `sbt 'testkit/testOnly *MergeGateSuite *DesignAndBuildExtensionSuite *DesignAndBuildDocumentationSuite'`, `just features` (0 findings), `just docs`, `python3 .github/ci-coverage.py`; all green; time `just gate` on this tree and record it in `research.md` (the plan's goal is under five seconds)
- [ ] T043 Walk `specs/069-merge-policy/quickstart.md` sections 1 to 3 as written and break each suite once the way its entry says, recording in `research.md` that each went red and was restored
- [ ] T044 Write in `research.md`, under `## Found during implementation`, what the person does by hand when this merges (allow merge-when-ready on ankka, add `gate` to the required checks, create the label `read-by-a-person`), and say the same in the pull request's "Left out" section; ask the person through AskUserQuestion whether the scratch repository is to be deleted by them or kept

---

## Dependencies & execution order

- Phase 1, then Phase 2; both block everything.
- US1 (Phase 3) first: every later story reads the policy.
- US2 (Phase 4) before US4 (Phase 5): the gate verifies sign-offs.
- US4 before US3 (Phase 6): the build's gated steps call the gate. US3 before US5 (Phase 7): a report needs a merge.
- US6 (Phase 8) needs US4's workflow and script; T035 needs T034. US7 (Phase 9) needs T006 and the final skill text.
- T009, T023 and T028 edit one file in turn; T010, T015, T024, T029 and T033 another. Not parallel with each other.

## Parallel opportunities

- T002 and T003 beside T001.
- T032, T034, T036, T037 beside each other in Phase 8.
- T040 beside T039.

## Implementation strategy

MVP is Phases 1 to 3: the setting exists, the gate answers `reviewed`, nothing else changes. Each
later phase adds one capability that is proven before the next starts: sign-off, the gate's
reasons, the gated merge, the report, the installs, the page. The recorded runs (T025 to T027, T030)
are the only proof of what a coding agent does; they are not skipped when the suites are green.
