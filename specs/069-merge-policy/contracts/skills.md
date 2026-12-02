# Contract: the two skills

The command files under `.specify/extensions/design-build/commands/` and the skills under
`.claude/skills/` keep one body each (`DesignAndBuildExtensionSuite`). Neither `model:` line
changes. Everything below is added; under `reviewed` no existing sentence of either procedure
changes its meaning.

## Reading the merge policy (both)

`git fetch origin <default>` (quietly; a failure is not fatal), then
`git show origin/<default>:.specify/merge-policy.json` and read `merge-policy`. No file, no field:
`reviewed`. A value that is neither: say `"<value>" is not a merge policy` and go on as `reviewed`.
The working tree's copy of the file is never what is read.

## `/speckit-design`

- **Stage table**: a last row. `sign-off` | needs `## Design finished` in `research.md`, and the
  default branch stating `gated` | runs the sign-off question | leaves `sign-off.json`,
  `sign-off.json.sig`.
- **`--from sign-off`**: runs that stage alone. Refused, naming `--from analyze`, when
  `## Design finished` is missing. Under `reviewed` it says the repository's merge policy asks for
  no sign-off and ends.
- **The stage**: after the `Design finished` commit, print the paths of `spec.md`, `plan.md` and
  `tasks.md` and the scenarios the spec names, then ask through AskUserQuestion, header "Sign-off":
  - "Sign off": "Record, under your key, that this design is what you want built. Under the gated
    merge policy this stands in place of reading the pull request."
  - "Not now": "End the design without a sign-off. The pull request will be held for a person until
    a signer signs off: `/speckit-design --from sign-off`."

  On "Sign off": run `gate.py sign-off`. Exit 0: commit the two files, `docs(NNN): sign off the
  design`. Any other exit: print what it said, commit nothing, say the design is not signed off.
  The design never writes either file itself and never passes a key the person did not configure.
- **Before anything runs**, item 4 already refuses a session without AskUserQuestion; that covers
  `--from sign-off`.
- **The end**: under `gated`, one more printed line before the build command: `Signed off by <name>
  at <time>` or `Not signed off: the pull request will be held for a person`.

## `/speckit-build`

- **At the start**: read the merge policy; keep it for the end.
- **Implementing, under `gated` only**: a decision the spec and the plan left open is recorded in
  the spec's `## Clarifications` as well as in `research.md`. The build says this changes the
  signed design and that the pull request will be held until it is signed off again. It does not
  ask for a sign-off and never runs `gate.py sign-off`.
- **Where to start**: the rows of `data-model.md` ("Build states added under `gated`") join the
  table. A merged pull request is no longer always the end: one carrying `gated-merge` and no
  merge report is reported on.
- **Watching the checks, under `gated`**:
  1. When the checks have appeared and none is named `gate`: say the gate is not among the checks
     this repository's pull requests run, and follow the `reviewed` procedure from here.
  2. A red check is fixed on the branch as today. One the default branch shares is shown in the
     body with its evidence and is **not** excused: the pull request stays unmerged, the person is
     told which check and that the merge is theirs. It is marked ready only if every other check is
     green.
  3. When every check has finished: run `gate.py check --base <base>` on the pushed head.
     - It holds, or the `gate` check is red: **held**. Mark the pull request ready when every other
       check is green; put the script's reasons in the body under `## Held for a person`; tell the
       person that reading it, marking it read and merging it are theirs; end. Change nothing in
       the branch to make the gate pass. Never apply `read-by-a-person`. Never ask for the merge,
       whatever the check's colour becomes.
     - It passes and every check is green: `gh pr ready`; ensure the label `gated-merge` exists and
       apply it; `gh pr merge --auto --squash` (never `--admin`). A refusal: remove the label,
       leave the pull request ready, say which rule in GitHub's words, end.
  4. **Waiting to merge**: poll the pull request. Merged: go to the report. Behind the default
     branch: fetch, merge `origin/<default>` into the branch, push, wait for the checks from step 1
     of today's procedure, run the gate again. A conflict is never resolved by the build; a conflict, or checks that cannot be made green
     after it: withdraw the request (`gh pr merge --disable-auto`), remove the label, leave it
     ready, say the branches conflict, end. No bound on the wait.
- **The merge report**: `contracts/merge-report.md`. A failure to write it is said and changes
  nothing.
- **The end**: also print the merge policy the build ran under; under `gated`, either "merged into
  `<default>` at `<commit>`" with the pull request's URL, or "held for a person" with the reasons,
  or "ready, not merged" with why. The person's next step is named accordingly.
- **The closing rule** becomes: never tag, publish or deploy; never merge except by asking GitHub
  under `gated` for a pull request the gate passed; never set aside or change a rule of GitHub.
