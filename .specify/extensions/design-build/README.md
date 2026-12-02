# Design, then build

A spec-kit extension of two commands that run the whole feature workflow:

- **`/speckit-design <description>`** takes a feature from a description to an analysed task list.
  It runs `/speckit-specify`, puts the spec's clarifications to you, runs `/speckit-clarify`, holds
  the living features and the glossary to the checker, runs `/speckit-plan` and `/speckit-tasks`,
  then `/speckit-analyze`, applying every remediation that changes no decision and no scenario and
  running it again until nothing above low remains. It ends by printing the command that starts the
  build.
- **`/speckit-build`** takes the task list to a pull request ready for review. It runs
  `/speckit-implement`, task by task, committed as it goes; the review before the pull request
  (`/speckit-review`, a reviewer with a fresh context); the draft pull request on the right base;
  the wait for every check to finish; and marks it ready when each is green, or red only as the
  same job fails on the default branch, said in the pull request. It never tags, publishes or
  deploys, and merges only under the gated merge policy (below), by asking GitHub. It refuses a
  task list whose design did not record that analyze finished.

## The merge policy

How a pull request the build raised reaches the default branch is the repository's merge policy,
stated in `.specify/merge-policy.json`:

```json
{
  "merge-policy": "gated",
  "protected-paths": [".github/**", ".specify/extensions/design-build/**"],
  "signers": [{ "name": "A Person", "key": "ssh-ed25519 AAAA…" }]
}
```

- **`reviewed`**, and no file at all: the build ends with the pull request ready for review; a
  person reads it and merges it. A value the extension does not know is said and treated as
  `reviewed`.
- **`gated`**: the design ends with a signer's sign-off, and the build asks GitHub to merge the pull
  request itself when every check is green and the gate passes. What the gate holds stays with a
  person.

The file is read as the default branch states it, never as a branch does, so a change cannot loosen
the rules that judge it. It lives outside this directory on purpose: copying the extension into a
repository brings no settings, and the repository stays `reviewed` until it states otherwise.

### The sign-off

Under `gated`, `/speckit-design` ends by asking you to sign the design off. The record,
`specs/NNN/sign-off.json`, holds who signed, when, and a digest of each part of the design (the
spec, the plan, the contracts, the task list with its boxes unticked, and each scenario the spec
names); `sign-off.json.sig` is an SSH signature over it, by a key the default branch declares under
`signers`. A design changed after its sign-off is signed off again with `/speckit-design --from
sign-off`.

### The gate

`scripts/gate.py` (Python 3.9 or later, the standard library, git and `ssh-keygen`) decides whether
a change may merge without a person reading it:

| Subcommand | Does |
|---|---|
| `check [--base <b>] [--head <dir>] [--pull-request]` | passes (exit 0), holds naming every reason (1), or cannot decide (2) |
| `sign-off [--key <file>] [--dir <spec dir>]` | writes and signs the sign-off, as a declared signer |
| `digest [--dir <spec dir>]` | prints each part of the design and the design's digest |
| `reasons` | lists every reason the gate can hold a change for |

A change is held when it has no sign-off, its design changed or its signature does not hold, a work
item is not done, its review is missing or unfinished, a blocking or should-fix finding was not
fixed, it touches a protected path or the settings file, or its pull request targets another
branch. `just gate` and `just sign-off` run the first two.

### The workflow

`.github/workflows/gate.yml` runs the default branch's `gate.py` on every pull request, on
`pull_request_target`, with the pull request's head checked out as data and nothing of it executed.
Make its check, `gate`, required on the default branch, with branches required to be up to date
and merge-when-ready allowed.

### The two labels

- **`gated-merge`**: the build applies it when it asks GitHub to merge. Every gated merge is listed
  by `gh pr list --state merged --label gated-merge`, and each has a merge report as a comment.
- **`read-by-a-person`**: a person applies it to a held pull request they have read (an approving
  review by a collaborator other than the author counts too, once the check is run again). The
  gate's check then passes on the pull request; the build still never merges it.

## Where you are asked

The design asks you each clarification the spec raises, clarify's questions one at a time, each
checker finding that is a question, whether the proposed glossary terms stand, and every
remediation that would change a decision or a scenario. It does not ask about the plan, the tasks
or a remediation that changes neither.

The build asks only about a decision the spec and plan left open, a change to a contract, a check it
cannot make pass, or a blocking review finding it disagrees with.

Every question goes through Claude Code's question tool, which keeps the run in one turn.

## Two models

Each command runs on the model named by the `model:` line in its skill's frontmatter, which Claude
Code applies for the turn the command is invoked in:

| Command | Line | As shipped |
|---|---|---|
| `/speckit-design` | `.claude/skills/speckit-design/SKILL.md` | `fable` |
| `/speckit-build` | `.claude/skills/speckit-build/SKILL.md` | `opus` |

They differ on purpose: the deeper-thinking model makes every decision, from the description to the
analysed tasks, and a cheaper one writes the code once everything is decided. Those two lines are
the only record of the choice. To change either, edit its line; nothing else in this extension
names a model.

## What it needs

- spec-kit 0.14 or later, initialised with the Claude integration and skills.
- The `bdd` extension: the living features, the glossary and the checker the design writes and runs.
- The `review` extension: the review the build runs before the pull request.
- The `pr-review` plugin in the session, for the review's reviewer:

  ```text
  /plugin marketplace add thinkmorestupidless/ankka-marketplace
  /plugin install pr-review@ankka
  ```

- `gh`, logged in, for the pull request and its checks.

## Installing

Copy, from the ankka repository, these to the same paths in your repository:

```text
.specify/extensions/design-build/
.claude/skills/speckit-design/
.claude/skills/speckit-build/
```

and add `design-build` under `installed:` in `.specify/extensions.yml`. It registers no hook. A copy
changes nothing about how pull requests merge. For `gated`, also copy
`.github/workflows/gate.yml`, write `.specify/merge-policy.json` and merge it, and require the
`gate` check.

Do not install it with `specify extension add`: spec-kit renders an extension's commands into
skills with a fixed set of frontmatter keys, and the `model:` line is not one of them, so both
commands would run on whatever model the session is on.

The command files under `commands/` and the skills hold the same text below their frontmatter.
Change the command file, then copy its body into the skill.

## Repairing one stage

Every stage is still its own command: `/speckit-specify`, `/speckit-clarify`, `/speckit-plan`,
`/speckit-tasks`, `/speckit-analyze`, `/speckit-implement` and `/speckit-review`. Run one alone to
repair it. `/speckit-design --from <stage>` resumes a design at `clarify`, `check`, `plan`, `tasks` or
`analyze`; `/speckit-build` resumes wherever the tree says it stands.
