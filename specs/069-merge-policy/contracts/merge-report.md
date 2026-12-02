# Contract: the merge report

One comment on the merged pull request, written by the build after a gated merge
(`gh pr comment`). Its first line is exactly `## Merge report`; a build started again finds it by
that line.

```markdown
## Merge report

**Change**: 070-thing, [spec](<link to specs/070-thing/spec.md at the merge commit>)
**Merged**: <commit on the default branch>, by GitHub under the gated merge policy
**Signed off**: <signer> at <signed-at>, design <first 12 characters of the digest>
**Review**: <the review's verdict line>; <n> findings: <n> fixed, <n> declined, <n> answered

### Checks

| Check | Result |
|---|---|
| gate | pass |
| build | pass |

### Evidence

The result beside a test is its check's, not the test's own.

| Scenario | Test | Check | Result |
|---|---|---|---|
| `features/x/y.feature`: a thing happens | `ThingFeatures` | build (rest) | pass |
| `features/x/y.feature`: another thing | `OtherSuite`: "another thing" | cluster | not run on this pull request |
| `features/x/z.feature`: a third thing | no evidence found | | |
```

Rules:

- Every scenario the spec names with `added`, `changed` or no marker has a row; none is left out.
- Signer, time and digest are read from `sign-off.json` at the merge commit; the review's line and
  counts from `review.md`; the checks from `gh pr checks` on the merged head.
- Written only when the pull request carries `gated-merge` and GitHub merged it on the build's
  request. A pull request a person merged gets none.
- All gated merges of a repository: `gh pr list --state merged --label gated-merge`.
- If the comment cannot be written, the build says so and ends; nothing is reverted, relabelled or
  reported as failed.
