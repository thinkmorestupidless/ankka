# Implementation Plan: Merge policy

**Branch**: `069-merge-policy` | **Date**: 2026-12-02 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/069-merge-policy/spec.md`

## Summary

A repository states, in `.specify/merge-policy.json` on its default branch, whether a person reads
and merges every pull request (`reviewed`, the default) or a pull request whose design a declared
signer signed off merges when its checks and the gate are green (`gated`). The gate is one
dependency-free Python script in the `design-build` extension: it decides from the tree, with the
settings and the script both taken from the default branch, and names every reason it holds a
change for. `/speckit-design` gains a last stage that asks for the sign-off and has the script
record it under the signer's SSH key; `/speckit-build` gains, under `gated` only, the gate step,
the request to GitHub to merge, the wait that keeps the branch up to date, and the merge report. A
held pull request is merged by a person once they mark it read. ankka turns `gated`; the project
template ships `reviewed` with the gate's workflow; every sibling receives the extension and states
nothing. The page that presents design and build says all of it, and what `gated` gives up.

## Technical Context

**Language/Version**: Python 3.9+ standard library for the gate (one script); Markdown for the two
skills, their command files and the page; YAML for the workflow; JSON for the settings and the
sign-off; Scala 3.9.0 (munit) for the proving suites.

**Primary Dependencies**: `git`; OpenSSH's `ssh-keygen -Y sign` / `-Y verify`; `gh` for the build's
steps and for the check's marked-read lookup; GitHub's `pull_request_target`, merge-when-ready,
labels and required checks; Claude Code skills and AskUserQuestion; spec-kit's `design-build`,
`bdd` and `review` extensions, unchanged in their own files except `design-build`.

**Storage**: the repository tree; labels and one comment on GitHub.

**Testing**: `MergeGateSuite` (new, `modules/testkit/src/test`, runs the script against throwaway
repositories); `DesignAndBuildExtensionSuite` and `DesignAndBuildDocumentationSuite` (extended);
`ProjectTemplateSuite` (extended); `just features`; `just docs`; the recorded runs of
[quickstart.md](quickstart.md) section 4.

**Target Platform**: a developer's machine running Claude Code in a spec-kit repository, and a
GitHub Actions runner.

**Project Type**: tooling and documentation; no service, no runtime, no wire format, no schema.

**Performance Goals**: the gate answers in under five seconds on ankka's tree; the gate's job in
under a minute.

**Constraints**: under `reviewed` nothing the design or the build does changes (FR-003); the gate
uses no model and no network to decide (FR-014); the build never merges but by asking GitHub, never
with `--admin`, never changes a rule of GitHub (FR-023); only a person's answer produces a sign-off
and only `gate.py sign-off` writes one (FR-012); no spec-kit command, `bdd`, `review`, the reviewer
or the checker changes (FR-033); each sibling's change is its own branch and draft pull request and
states no policy (FR-034).

**Scale/Scope**: one script (about 500 lines), one workflow, one settings file, two skills and
their command files edited, one page section, three suites touched, one template addition, the
sibling copies, one conventions edit. The spec names 66 scenarios in eight feature files.

## Constitution Check

`.specify/memory/constitution.md` is the unfilled template; ankka's `CLAUDE.md` principles stand in.

| Principle | Holds? | How |
|---|---|---|
| Ask of every check: could it pass while the thing is false? | yes | the gate exits 2, never 0, when it cannot decide; its settings and its code come from the default branch (R3); the build asks for the merge only when the check and its own run both pass (R8); each suite's quickstart entry names how to break it |
| Effects are described, one thing touches the world | yes | `gate.py check` only reads; only `sign-off` writes, two files; only the build talks to GitHub |
| No second copy to keep in step | yes | one script, copied with the extension; the page's reasons are held to `gate.py reasons`; command file and skill bodies stay equal |
| The Justfile is thin | yes | two one-line recipes |
| Every spec's scenarios live in living features; the checker is green | yes | `just features` green after clarify and after the plan's one question |
| A page stands alone, tells no history | yes | [contracts/page.md](contracts/page.md) |
| CI's coverage map claims every file | yes | the new files are added to `ci.yml`'s filters (verify list, research) |
| Nothing installation-specific in a public repo | yes | a signer's public key and name are public by nature; no email is written |
| Only a tag publishes; nothing tagged or deployed by an agent | yes | FR-029 |

No violations; Complexity Tracking is empty.

## Project Structure

### Documentation (this feature)

```text
specs/069-merge-policy/
├── plan.md
├── research.md          # R1 to R15, the verify-at-implementation list
├── data-model.md        # the settings, the sign-off, the ten reasons, the facts on GitHub, the build's states
├── quickstart.md        # the suites, then the recorded runs
├── contracts/
│   ├── gate.md          # gate.py's subcommands, output and exits; the workflow; marked read
│   ├── skills.md        # what each skill gains
│   ├── merge-report.md  # the comment's shape
│   └── page.md          # the page's new section
├── checklists/requirements.md
└── tasks.md             # /speckit-tasks
```

### Source Code (repository root)

```text
.specify/merge-policy.json                         # new: gated, ankka's protected paths, one signer
.specify/extensions/design-build/
├── extension.yml                                  # version 0.2.0; description; requires python3, ssh-keygen
├── README.md                                      # the merge policy, the gate, installing by copy
├── scripts/gate.py                                # new: check, sign-off, digest, reasons
└── commands/{speckit.design.md,speckit.build.md}  # bodies as the skills'
.claude/skills/{speckit-design,speckit-build}/SKILL.md
.github/workflows/gate.yml                         # new: job `gate` on pull_request_target
.github/workflows/ci.yml                           # filters claim the new files
Justfile                                           # gate, sign-off
cli/src/main/templates/project/
├── .specify/merge-policy.json                     # new: reviewed, default protected paths, no signers
└── .github/workflows/gate.yml                     # new: the same workflow
build.sbt                                          # only if `specKit` does not already carry scripts/ (it walks the directory)
docs/get-started/design-and-build.md               # the new section and three edits
docs/reference/limitations.md
marketplace/…, ankka.g8/…                          # rendered by `just docs-sync`
modules/testkit/src/test/scala/com/thinkmorestupidless/ankka/testkit/
├── MergeGateSuite.scala                           # new
├── DesignAndBuildExtensionSuite.scala
└── DesignAndBuildDocumentationSuite.scala
cli/src/test/scala/…/cli/ProjectTemplateSuite.scala
.claude/rules/testing.md, CLAUDE.md                # the gate and the policy, where a session needs them
../ankka-brain/conventions.md                      # the person signs off, reads merge reports, marks read and merges what is held
../<sibling>/                                      # the extension and the two skills, a branch and draft pull request each
```

**Structure Decision**: the gate lives in the extension so that copying the extension installs it;
the settings live outside it so that copying the extension states nothing (R1). Proof of the script
is a suite of its own beside the two that already hold the extension; proof of what an agent does
is recorded runs, as in spec 061.

## Phase 0 and Phase 1 outputs

[research.md](research.md) resolves every unknown and lists what to verify at implementation.
[data-model.md](data-model.md), [contracts/](contracts/) and [quickstart.md](quickstart.md) are
beside this file. One decision the spec had left open was put to the person during the plan (how a
held pull request is taken on, clarification 9) and is in the spec, the features and the glossary.
The Constitution Check was re-evaluated after the design: unchanged.

## Complexity Tracking

None.
