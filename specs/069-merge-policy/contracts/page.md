# Contract: the page

`docs/get-started/design-and-build.md`, the page spec 061 wrote. Its frontmatter `description` no
longer says the developer approves the pull request: "…and choosing how its pull request reaches
the default branch". Its existing sections stay, with these changes and one new section.

## Changed

- `## Build it`: ends by saying that what happens after the checks is the repository's merge
  policy, linking to the new section, in place of "it never merges".
- `## Where you are asked`: one more place, under `gated` only: the sign-off, at the design's end.
- `## Install`: the settings file and the workflow a project made from the template already has;
  for any other project, copying the extension brings the gate, and nothing changes until the
  repository states `gated`.

## New: `## How the pull request merges`, after `## Build it`

In this order:

1. **The two merge policies**: `reviewed` (the default; a person reads and merges every pull
   request) and `gated` (a pull request whose design is signed off merges when its checks and the
   gate are green); what the developer does under each, as a two-row table.
2. **The sign-off**: what it records (who, when, which design, under the signer's key), what it
   stands for, `/speckit-design --from sign-off`, and that a design that changes afterwards is no
   longer signed off (a work item marked done is not a change).
3. **The gate and its reasons**: that it is a check that decides from the tree; the ten reasons as a
   list whose items are the lines of `gate.py reasons`; `just gate` (or the script's path) to run
   it on a checkout.
4. **Held for a person**: what a held pull request looks like, and how a person marks it read: the
   label `read-by-a-person`, or an approving review followed by running the check again.
5. **Turning a repository `gated`**: the settings file with its three fields, shown whole; how
   protected paths and signers are declared; then what GitHub must be set to: the `gate` check
   among those the default branch requires, and pull requests allowed to merge when their checks
   pass. That the build changes none of this.
6. **Reading the merge reports**: where they are, the query that lists every gated merge, and that
   the result beside a scenario is its check's.
7. **What `gated` gives up**: nobody has read the code of a gated merge; a sign-off is as
   trustworthy as the signer's key, and a key that signs without its owner present does not show a
   person signed; a repository that stops protecting its workflows lets a change supply its own
   checks.

## Rules

- The page stands alone and tells no history (`.claude/rules/docs.md`); it names no other product.
- The reasons listed are exactly those of `gate.py reasons`, held by
  `DesignAndBuildDocumentationSuite` (FR-039).
- `just docs` passes; `just docs-sync` re-renders the orientation skill's copies under
  `marketplace/` and `ankka.g8/`.
- `docs/reference/limitations.md` gains what the gated policy does not do: hosts other than GitHub,
  a merge queue it sets up, per-test results in the merge report.
