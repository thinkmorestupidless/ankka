# Contract: the gate

`.specify/extensions/design-build/scripts/gate.py`. Python 3.9 or later, standard library only; it
runs `git` and `ssh-keygen`. Run from anywhere inside the repository.

## `gate.py check [--base <branch>] [--head <dir>] [--pull-request]`

Decides whether the change may merge without a person.

- The default branch is `origin/HEAD` with `origin/` taken off, else `main`. The settings are
  `.specify/merge-policy.json` as `origin/<default>` holds it. With `--head` naming another
  repository's checkout (the gate's job), the default branch is that of the checkout the script runs
  from: it is fetched into the head as `refs/gate/default`, and the settings and the merge base are
  read from that ref, never from the head's own `origin`, which for a fork is the fork.
- Cannot decide (exit 2), besides an unknown default branch: `protected-paths` or `signers` that is
  not a list, an event payload that cannot be read, a default branch that cannot be fetched into the
  head (a shallow checkout).
- `--base`: the branch the change is to merge into; the default branch when absent; `GITHUB_BASE_REF`
  when set and `--base` is not.
- `--head <dir>`: the checkout to judge, when it is not the one the script is in (the workflow
  judges the pull request's head from the default branch's script).
- `--pull-request`: when the answer is held, ask GitHub (through `gh`, `GH_TOKEN` in the
  environment, the pull request from `GITHUB_EVENT_PATH`) whether a person marked it read.

Output, on stdout, and appended to `GITHUB_STEP_SUMMARY` when set:

```text
merge policy: gated
held for a person: 2 reasons
- not-signed-off: specs/070-thing has no sign-off
  removes it: a signer signs off the design: /speckit-design --from sign-off
- protected-path: .github/workflows/ci.yml (alters) is under .github/**
  taken on: a person reads the pull request and marks it read
```

or `merge policy: gated` / `passed`, or `merge policy: reviewed` / `passed` (nothing else read), or
`"trunk" is not a merge policy; treated as reviewed` / `passed`. With `--pull-request` and a hold a
person marked read, a last line: `marked read by <login> (label read-by-a-person)` or
`(approving review)`.

| Exit | Meaning |
|---|---|
| 0 | passed; or held and marked read (`--pull-request` only) |
| 1 | held |
| 2 | could not decide: not a git repository, no `origin/<default>`, unreadable settings JSON, `ssh-keygen` missing. Never read as passed. |

Every reason found is printed, in the order of `data-model.md`; the script does not stop at the
first. The same tree, base and default-branch settings give the same output.

## `gate.py sign-off [--key <path>] [--dir <change's directory>]`

Records a sign-off of the design in the change's directory (found as `check` finds it; `--dir` when
the change's directory is already merged or there are several).

1. Reads the signers from the default branch. None declared: exit 2, "this repository declares no
   signers", nothing written.
2. The key: `--key`, else `git config user.signingkey`. None, or its public half is no declared
   signer's: exit 2, saying which, nothing written.
3. Computes the parts and the digest, writes `sign-off.json`, signs it with `ssh-keygen -Y sign -n
   sign-off@design-build`, writes `sign-off.json.sig`. A failed signature removes `sign-off.json`
   and exits 2 with `ssh-keygen`'s message.
4. Prints the signer, the time and the digest. It commits nothing.

It asks nothing and has no flag that signs without a key. It is run by a person, or by the design
after the person answered "Sign off"; never by the build.

## `gate.py digest [--dir <change's directory>]`

Prints each part and its digest, and the design's digest. Changes nothing.

## `gate.py reasons`

Prints the ten reasons, one per line: `<id>\t<what the page says>`. The documentation suite holds
the page's list to this output.

## The workflow

`.github/workflows/gate.yml`, the same file in ankka and in the project template:

- `on: pull_request_target` with types `opened`, `synchronize`, `reopened`, `edited`,
  `ready_for_review`, `labeled`, `unlabeled`.
- `permissions: contents: read, pull-requests: read`.
- One job, `gate`, `ubuntu-latest`: check out the default branch with full history; check out the
  pull request's head into `head/` with full history, `persist-credentials: false`; run
  `python3 .specify/extensions/design-build/scripts/gate.py check --head head --pull-request`.
- Nothing from `head/` is executed.

## Marked read

A held pull request is marked read when it carries the label `read-by-a-person`, or its latest
review from some collaborator other than its author is an approval of its head commit. The label
stands until it is removed. The script reads; it never
writes either.

## Justfile (ankka)

```just
gate *ARGS:
    python3 .specify/extensions/design-build/scripts/gate.py check {{ARGS}}

sign-off *ARGS:
    python3 .specify/extensions/design-build/scripts/gate.py sign-off {{ARGS}}
```
