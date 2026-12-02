# Data model: Merge policy

Nothing here is stored by a service. Every entity is a file in a repository or a fact GitHub holds.

## Merge policy settings

`.specify/merge-policy.json`, read from the default branch only.

| Field | Type | Rule |
|---|---|---|
| `merge-policy` | string | `reviewed` or `gated`. Absent file or absent field: `reviewed`. Any other value: said, treated as `reviewed` (FR-004). |
| `protected-paths` | list of strings | Globs over tracked paths; `**` spans directories, `*` stays within one, dotfiles included (as `.github/ci-coverage.py` reads them). Absent: none. |
| `signers` | list of objects | Each `name` (unique, the principal) and `key` (one OpenSSH public key line). Absent or empty: no sign-off can verify. |

Always protected, declared or not: `.specify/merge-policy.json`.

## Sign-off

`specs/NNN-name/sign-off.json` and `sign-off.json.sig`. Written only by `gate.py sign-off`.

| Field | Type | Rule |
|---|---|---|
| `signer` | string | The `name` of the declared signer whose key signed. |
| `signed-at` | string | UTC, `YYYY-MM-DDTHH:MM:SSZ`. |
| `design.digest` | string | `sha256:` over the sorted `parts` entries. |
| `design.parts` | object | Part key to `sha256:` of its content. |

Part keys: `spec.md`, `plan.md`, `tasks.md` (checkboxes read as unchecked), `contracts/<file>`,
`<feature file>#<scenario name>` for each scenario the spec names with `added`, `changed` or no
marker (a `removed` reference is not a part).

States of a design, as the gate reads them:

```text
no sign-off.json ──sign-off──▶ signed off ──a part changes──▶ changed after sign-off
                                   ▲                                   │
                                   └────────────sign-off──────────────┘
signed off, signature missing / not verifying / not a declared signer's ──▶ signature does not hold
```

## Reason

The ten reasons, with the id `gate.py` prints and the page lists.

| # | Id | Held when | What removes it, or who takes it on |
|---|---|---|---|
| 1 | `no-change-directory` | the change adds no directory under `specs/`, or more than one | a person marks the pull request read |
| 2 | `not-signed-off` | the change's directory has no `sign-off.json` | a signer signs off |
| 3 | `design-changed` | a part's digest differs from the record | a signer signs off again |
| 4 | `signature` | no `.sig`, it does not verify, or its signer is not declared on the default branch | a declared signer signs off |
| 5 | `work-item-not-done` | a work item is unchecked | the build finishes it |
| 6 | `review-missing` | no `review.md`, or a finding with no resolution | the review runs to its end |
| 7 | `finding-not-fixed` | a blocking or should-fix finding was declined, answered or left | fixing it, or a person marks the pull request read |
| 8 | `protected-path` | the change adds, alters, renames or removes a file a protected path matches | a person marks the pull request read |
| 9 | `settings-altered` | the change touches `.specify/merge-policy.json` | a person marks the pull request read |
| 10 | `base-not-default` | the base is not the default branch | the base's own pull request merges |

## Gate result

| Field | Values |
|---|---|
| policy | `reviewed`, `gated`, or the unknown value as stated |
| answer | `passed`, `held` |
| reasons | zero or more of the above, each with its subject (the part, the work item's id, the finding's first line, the path and the pattern) and what removes it |
| marked read | on a pull request only: by whom and how (label or review) |

## Facts on GitHub

| Fact | Where | Written by |
|---|---|---|
| The gate's check | job `gate` of `gate.yml` on the pull request | the workflow, from the default branch |
| Marked read | label `read-by-a-person`, or an approving review of the head commit by a collaborator other than the author | a person, never the build |
| Asked to merge / gated merge | label `gated-merge`; GitHub's merge-when-ready request | the build |
| Merge report | one comment on the merged pull request beginning `## Merge report` | the build, after the merge |

## Build states added under `gated`

| What the tree and GitHub say | State | What runs |
|---|---|---|
| open pull request, checks finished, gate holds | held | mark ready when the other checks are green, write the reasons, tell the person, end |
| open pull request, checks green, gate passes, no merge request | asking | mark ready, label, ask GitHub to merge |
| open pull request with the build's merge request | waiting to merge | wait; bring up to date when behind |
| merged pull request with `gated-merge` and no merge report | reporting | write the merge report |
| merged pull request with a merge report, or merged without the label | done | report its URL and stop |
