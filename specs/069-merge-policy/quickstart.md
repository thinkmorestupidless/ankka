# Quickstart: proving the merge policy

What shows the feature works, cheapest first. Contracts: [gate](contracts/gate.md),
[skills](contracts/skills.md), [merge report](contracts/merge-report.md), [page](contracts/page.md).

## Prerequisites

- The worktree on `069-merge-policy` with the implementation committed.
- `python3`, `git` and `ssh-keygen` on `PATH`; `uv` for the checker; `gh` logged in for section 4.
- JDK 21 for sbt. Docker is not needed.

## 1. The gate, the sign-off and the digest

```bash
sbt 'testkit/testOnly *MergeGateSuite'
```

Green means: each of the ten reasons holds a change that has it alone and names it; two reasons are
both named; the settings are read from the default branch whatever the change states; a signed
design passes; a changed spec, plan, contract, scenario, work item's wording or count no longer
does, and a work item marked done still does; a missing, altered or undeclared signer's signature
holds; a key that is no signer's records nothing. Break it once: make `check` return at the first
reason and watch "a change with several reasons" go red.

By hand, on any checkout:

```bash
just gate            # the answer the pull request will get
just sign-off        # under gated, with a declared signer's key
```

## 2. The skills, the template and the page

```bash
sbt 'testkit/testOnly *DesignAndBuildExtensionSuite *DesignAndBuildDocumentationSuite'
sbt -Dankka.template.tests=project 'cli/testOnly *ProjectTemplateSuite'
just docs
```

Green means: each command file's body still equals its skill's; the design has the `sign-off` stage
and the build the gated steps; a project made from the template has `.specify/merge-policy.json`
stating `reviewed` and `.github/workflows/gate.yml`; the page's reasons are `gate.py reasons`.

## 3. The living features

```bash
just features        # 0 findings
```

## 4. The recorded runs

In a scratch repository made from the project template (`ankka init --language project`), private,
with `gate` required on its default branch, merge-when-ready allowed, branches required to be up to
date, and one signer declared. Each run is recorded in `research.md` under `## Found during
implementation` with the pull request's number and what was seen.

| Run | Expect |
|---|---|
| policy absent, a designed change built | ends ready for review, never merged; the build says `reviewed` |
| `gated`, design signed off, built | merged with no review; the build says where; label `gated-merge`; a merge report with every scenario |
| the same, one spec line changed after the sign-off | held, `design-changed`; signed off again and the build restarted: merged |
| a change touching `.github/` | held, `protected-path`; labelled `read-by-a-person` by hand: the check goes green, the build still does not merge, a person does; no merge report |
| two signed-off changes green together | the second is brought up to date by its build and merges |
| the gate job removed from the scratch repository's checks | the build says the gate is missing and ends as `reviewed` |
| merge-when-ready disallowed | the pull request is left ready with GitHub's refusal said |
| the build stopped after the merge, started again | writes the merge report and nothing else |

## 5. ankka itself

After this merges and the maintainer has allowed merge-when-ready and required `gate`: the next
designed feature is signed off and either merges by itself or is held with a reason (SC-009).
