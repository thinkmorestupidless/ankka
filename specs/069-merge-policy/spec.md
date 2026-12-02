# Feature Specification: Merge policy

**Feature Branch**: `069-merge-policy`

**Created**: 2026-12-02

**Status**: Draft

**Input**: User description: "A merge-policy setting for the spec-kit extensions ankka ships, read by
the last step of the build, with two values. `reviewed` is today's flow and stays the default.
`gated` is for teams who do no human code review: the pull request merges itself on green, the
person's approval is the sign-off of the design, declared triggers hand a pull request back to a
person, and a report of what landed is written afterwards. Direct push to the default branch is out
of scope."

## Context

A change in an ankka family repository is designed with `/speckit-design` and built with
`/speckit-build` (spec 061). The build ends with a pull request marked ready for review, its checks
green and a fresh-context review recorded, and then waits: a person reads it, approves it and merges
it. The build never merges.

For a team that reviews code by reading it, that last step is the review. For a team that does not,
it is a click. Everything the person decided, they decided during the design: the spec, the plan,
the scenarios in the living features. Everything after is checked by machines: the work list, the
checks, the review. The approval at the end records a judgement nobody made, and the pull request
waits for it.

The pull request itself still earns its place without the click. It is where the checks run before
anything reaches the default branch, it lands changes one at a time against a default branch known
to be good, and it is the record of what landed and why. This feature keeps all of that and makes
the person's part a choice of the repository.

A repository states its **merge policy**. Under `reviewed`, the default, nothing changes. Under
`gated`, the person signs off the design, by name, and that sign-off stands in place of reading
the pull request;
the build raises the pull request as it does today, a required check called the gate decides from
the tree whether the pull request may merge without a person, and when the gate and every other
check pass, the pull request merges itself. When the gate finds a reason a person is needed, the
pull request is held for one and goes on as a reviewed pull request does. After a gated merge the
build writes a merge report: what landed, and the evidence for each scenario the spec names.

Two of the words the request used are taken in the glossary in other senses: an *approval* is a
person's decision on an agent's tool call, and a *digest* is the short value two descriptors share.
This spec says **sign-off** and **merge report**.

## Clarifications

### Session 2026-12-02

- Q: Under `gated`, who decides that a pull request may merge itself without a person? → A: A
  required check. A deterministic check runs on the pull request and computes the conditions from
  the tree; the build only asks the host to merge when the checks pass. The author of the change is
  never the judge of whether it needs a person.
- Q: Where is the merge policy installed as part of this feature? → A: Every family repository:
  ankka, the project template, and a branch and pull request in each sibling checkout that has
  spec-kit, as spec 061 did.
- Q: Which merge policy does the ankka repository itself take when this merges? → A: `gated`, in
  the same pull request, with its protected paths declared, and the family's conventions changed
  from the person approving and merging to the person signing off the design.
- Q: How far must the gate trust that the named person, and not the build's agent, wrote the
  sign-off? → A: A verified signature. A sign-off carries a cryptographic signature the gate
  verifies against the signers the repository declares; a sign-off with no signature, one that does
  not verify, or one by anyone else holds the pull request.
- Q: Do the eight proposed glossary terms stand? → A: All accepted as written, and with them
  "signer" and "signature", which the answer above added.
- Q: The build records a person's answer to a decision the design left open, which changes the
  signed design. What happens to the sign-off? → A: The pull request is held until the person signs
  off again. The build never asks for, writes or renews a sign-off.
- Q: Which of ankka's paths are protected when it turns `gated`? → A: Its checks and release
  channels (`.github/`, `action/`, `homebrew/`, `.githooks/`), the `design-build` extension with its
  gate and skills, and the schema's canonical copy (`kustomization/components/postgres/ddl/`). Not
  the wire protocol.
- Q: How precise must a scenario's evidence in the merge report be? → A: The test that runs it,
  found from the tree, and the result of the check that ran that test on the pull request. Not each
  test's own result; a test no check on the pull request ran is said not to have been run.
- Q: The default branch moves while a gated pull request waits to merge, and the host requires it
  to be up to date. Who updates it? → A: The build. While it waits it merges the default branch
  into the change's branch, pushes, and waits for the checks and the gate again. A conflict it
  cannot merge cleanly ends the build with the pull request left ready and the person told.
- Q: The gate is a required check, so a held pull request cannot be merged while it is red. How
  does a person take a held pull request on? → A: They mark it read on GitHub: a review that accepts
  it where someone other than its author can give one, otherwise a label they apply. The gate's
  check then passes on that pull request, still naming every reason, and the person merges it. The
  build never marks a pull request read. (Asked during the plan.)
- Q: A person who merges a pull request while the build's request to merge it stands cannot be told
  apart from the host merging it (one account, one merge event). Which is it? → A: A gated merge,
  reported and listed as one; only a pull request the build never asked to merge is a person's.
  (Asked during the build, from the scratch repository's runs.)

## User Scenarios & Testing *(mandatory)*

### User Story 1 - A repository states its merge policy (Priority: P1)

A maintainer decides how changes reach the default branch of their repository. The decision is one
setting, kept in the repository and changed by a commit, with two values: `reviewed` and `gated`. A
repository that states nothing is `reviewed`, and under `reviewed` the build behaves exactly as it
does today: it raises the pull request as a draft, watches its checks, marks it ready when they are
green, tells the person a review is waiting, and never merges. A value the build does not know is
not guessed at: the build says so and behaves as `reviewed`.

**Why this priority**: Everything else reads this setting, and the first promise of the feature is
that a team who wants today's flow notices nothing.

**Independent Test**: In a repository with no merge policy stated, run the build on a designed
change and check that it ends as it does today. State `reviewed` and check the same. State a value
that is neither and check that the build says so and ends as `reviewed` does.

**Acceptance Scenarios** *(each names a scenario in a living feature; none is written here)*:

- added `features/design-and-build/merge-policy.feature`: a repository that states no merge policy is reviewed
- added `features/design-and-build/merge-policy.feature`: under the reviewed policy the build ends with a pull request ready for review and never merges
- added `features/design-and-build/merge-policy.feature`: a merge policy the build does not know is said and treated as reviewed
- added `features/design-and-build/merge-policy.feature`: the merge policy is read as the default branch states it, not as the change states it
- added `features/design-and-build/merge-policy.feature`: the build tells the developer which merge policy it ran under
- changed `features/design-and-build/build.feature`: the build neither merges, tags, publishes nor deploys

---

### User Story 2 - The design signed off by a named person (Priority: P1)

In a `gated` repository the design ends with one more question. When the analysis has run to its
end, the design shows the person what it produced (the spec, the plan, the work list and the
scenarios the spec names) and asks them to sign it off. Their sign-off is recorded in the change's
directory: who signed, when, and exactly which design they signed, so that any later change to it
can be told, under a signature made with their own key. The repository declares its signers, each
with the key their signatures are checked against, and a sign-off counts only when its signature
verifies as one of theirs. The person may decline, and the design still ends; the change is simply not signed
off, and its pull request will be held for a person. A person can sign off later, or sign off again
after the design changed, without running the rest of the design again. Only a person signs off:
the design never signs for them, a session that cannot ask them records nothing, and the build
never writes or alters a sign-off.

In a `reviewed` repository the design asks nothing more than it does today.

**Why this priority**: The sign-off is what stands in place of the approval at the end. Without a
named person on record for the design, a gated merge has no approver at all.

**Independent Test**: In a `gated` repository run the design to its end, sign off when asked, and
check that the change's directory holds a record naming the person, the time and the design. Change
a line of the spec and check that the record no longer matches the design. Sign off again and check
that it does. Run the design in a `reviewed` repository and check that the question is not asked.

**Acceptance Scenarios** *(each names a scenario in a living feature; none is written here)*:

- added `features/design-and-build/sign-off.feature`: a design that ends under the gated policy asks the developer to sign it off
- added `features/design-and-build/sign-off.feature`: a sign-off records who signed, when, and the design they signed
- added `features/design-and-build/sign-off.feature`: a developer who declines to sign off ends the design with the change not signed off
- added `features/design-and-build/sign-off.feature`: a design under the reviewed policy asks for no sign-off
- added `features/design-and-build/sign-off.feature`: a design that changed after its sign-off is no longer signed off
- added `features/design-and-build/sign-off.feature`: a work item marked done does not change the design that was signed off
- added `features/design-and-build/sign-off.feature`: a developer signs off a changed design again without the earlier stages running
- added `features/design-and-build/sign-off.feature`: a design that cannot ask the developer records no sign-off
- added `features/design-and-build/sign-off.feature`: the build never writes or alters a sign-off
- added `features/design-and-build/sign-off.feature`: a sign-off carries the signature of the developer who signed
- added `features/design-and-build/sign-off.feature`: a developer whose signature cannot be made records no sign-off

---

### User Story 3 - A gated pull request merges itself (Priority: P1)

A person in a `gated` repository whose design is signed off types the build command and is not
needed again. The build implements the work list, reviews the branch and raises the pull request as
it does today. On the pull request, beside the repository's other checks, runs the gate: a check
that decides from the tree alone whether this change may merge without a person. When every check
has finished green, the gate among them, the build asks the host to merge the pull request by the
host's own means of merging once its requirements are met, and the pull request merges. The build
tells the person it merged, and where. Nobody approved it, and nothing was bypassed: a host whose
rules still ask for a person's approval refuses, and the build says so and leaves the pull request
ready for that person.

**Why this priority**: This is the feature: a change whose design a person signed off reaches the
default branch on the strength of its checks.

**Independent Test**: In a `gated` repository whose host requires the gate and allows a pull request
to merge once its checks pass, sign off a small design and run the build. Check that the pull
request merged with every check green and no approving review, that the build said so, and that the
default branch holds the change as one commit. Repeat on a host that requires an approving review
and check that the pull request is left ready, unmerged, with the reason said.

**Acceptance Scenarios** *(each names a scenario in a living feature; none is written here)*:

- added `features/design-and-build/gated-merge.feature`: a signed-off change whose checks and gate are green merges without a person
- added `features/design-and-build/gated-merge.feature`: the build asks for the merge only after the review is finished and the pull request is raised
- added `features/design-and-build/gated-merge.feature`: a gated pull request does not merge while a check is still running
- added `features/design-and-build/gated-merge.feature`: a gated pull request with a red check does not merge, whatever the default branch also fails
- added `features/design-and-build/gated-merge.feature`: a red check the branch causes is fixed and the pull request then merges
- added `features/design-and-build/gated-merge.feature`: a host that requires a person's approval leaves the pull request ready and the developer told why
- added `features/design-and-build/gated-merge.feature`: the build merges only by the host's own rules and bypasses none of them
- added `features/design-and-build/gated-merge.feature`: a build cut short while a gated pull request waits to merge resumes there when started again
- added `features/design-and-build/gated-merge.feature`: a gated pull request that falls behind the default branch is brought up to date by the build
- added `features/design-and-build/gated-merge.feature`: a gated pull request that conflicts with the default branch is left ready and the developer told
- added `features/design-and-build/gated-merge.feature`: after a gated merge the build neither tags, publishes nor deploys

---

### User Story 4 - A pull request held for a person (Priority: P1)

Some changes need a person however the repository is set. The gate holds a pull request, and says
every reason it found, when: the design is not signed off, or changed after it was; the sign-off's
signature is missing, does not verify, or is not a declared signer's; a work item is
not done; a review finding that mattered was declined, answered or left rather than fixed; the change touches
a protected path the repository declares; the change alters the merge policy, the protected paths
or the signers themselves; the pull request targets a branch other than the default branch; or the review is
missing. A held pull request is not a failure. It is marked ready when its other checks are green,
its reasons are written in it, the person is told, and from there it is a reviewed pull request: a
person reads it, marks it read on GitHub, which lets the gate's check pass on it with its reasons
still named, and merges it. A held pull request is never merged by the build, and
the build does not argue with the gate or work around it. When the reason is one the person can
remove, such as signing off the changed design, the next run of the gate sees it removed.

The gate is a check anyone can run. A developer runs it on their checkout and reads the same answer
the pull request will get.

**Why this priority**: A gate that cannot hold is not a gate. The team gives up the approval at the
end only because the cases that need a person still reach one.

**Independent Test**: For each reason in turn, make a change that has it and nothing else, run the
gate on the checkout and on the pull request, and check that both hold, name that reason, and that
the build left the pull request ready and unmerged. Make a change with two reasons and check both
are named. Remove the reason and check the gate passes.

**Acceptance Scenarios** *(each names a scenario in a living feature; none is written here)*:

- added `features/design-and-build/gate.feature`: a change with no sign-off is held
- added `features/design-and-build/gate.feature`: a change whose design changed after its sign-off is held
- added `features/design-and-build/gate.feature`: a change with a work item not done is held
- added `features/design-and-build/gate.feature`: a change with no review is held
- added `features/design-and-build/gate.feature`: a blocking or should-fix finding that was declined, answered or left holds the change
- added `features/design-and-build/gate.feature`: a nit that was declined and a question that was answered do not hold the change
- added `features/design-and-build/gate.feature`: a change that touches a protected path is held
- added `features/design-and-build/gate.feature`: a sign-off whose signature does not hold is held
- added `features/design-and-build/gate.feature`: the gate reads the signers as the default branch states them
- added `features/design-and-build/gate.feature`: a change that alters the merge policy, the protected paths or the signers is held
- added `features/design-and-build/gate.feature`: a pull request that targets a branch other than the default branch is held
- added `features/design-and-build/gate.feature`: a change with several reasons is held with every reason named
- added `features/design-and-build/gate.feature`: the gate reads the protected paths as the default branch states them
- added `features/design-and-build/gate.feature`: the gate gives the same answer on a checkout as on the pull request
- added `features/design-and-build/gate.feature`: the gate passes a pull request under the reviewed policy without reading it
- added `features/design-and-build/gate.feature`: a pull request with no change's directory is held under the gated policy
- added `features/design-and-build/gate.feature`: a held pull request a person marked read passes the gate's check with its reasons named
- added `features/design-and-build/gate.feature`: a pull request marked read is still held on a checkout
- added `features/design-and-build/gated-merge.feature`: a held pull request is marked ready with its reasons and the developer told
- added `features/design-and-build/gated-merge.feature`: the build never merges a held pull request
- added `features/design-and-build/gated-merge.feature`: a held pull request whose reason is removed merges on the next start of the build

---

### User Story 5 - A merge report to read afterwards (Priority: P2)

After a gated merge the person has not read the code, so the build tells them what landed. It writes
a merge report on the merged pull request: the change and its spec, who signed off the design and
when, the commit on the default branch, the review's outcome, the checks that were green, and for
every scenario the spec names, the evidence that it holds: the test that runs it and the result of the check that ran that test. A
scenario for which the build can find no such evidence is listed as having none, in plain words,
rather than left out. Every gated merge is marked so that one question to the host lists them all,
and the person reads them when they choose. The report never holds anything: it is written after the
merge, and a report that cannot be written is said to the person and changes nothing that merged.

**Why this priority**: The gated policy works without it, but a team that stops reading code needs
somewhere to look, and an auditor needs the approver and the evidence in one place.

**Independent Test**: After a gated merge, open the merged pull request and check that the report
names the spec, the signer, the commit, the review's outcome and each scenario with its evidence.
Merge a change with one scenario no test runs and check it is listed as having no evidence. List
the gated merges of the repository with one query and check both are in it.

**Acceptance Scenarios** *(each names a scenario in a living feature; none is written here)*:

- added `features/design-and-build/merge-report.feature`: a gated merge is followed by a merge report on its pull request
- added `features/design-and-build/merge-report.feature`: the merge report names the change, who signed off its design, the commit and the review's outcome
- added `features/design-and-build/merge-report.feature`: the merge report gives the evidence for every scenario the spec names
- added `features/design-and-build/merge-report.feature`: a scenario with no evidence is listed as having none
- added `features/design-and-build/merge-report.feature`: a scenario whose test no check ran is listed as not run
- added `features/design-and-build/merge-report.feature`: every gated merge can be listed with one question to the host
- added `features/design-and-build/merge-report.feature`: a merge report that cannot be written is said and undoes nothing
- added `features/design-and-build/merge-report.feature`: a build started again after a gated merge with no merge report writes it
- added `features/design-and-build/merge-report.feature`: a pull request a person merged gets no merge report

---

### User Story 6 - The merge policy in every family repository, and in new projects (Priority: P2)

The merge policy travels with design and build. Every family repository whose checkout has spec-kit
gets the changed extension, the gate and the setting, and stays `reviewed` until its maintainer
says otherwise: nothing about how its pull requests merge changes by receiving it. A project made
from the template gets the same. The ankka repository itself becomes `gated` in this feature, with
its protected paths declared, and the family's conventions say so: the person signs off the design
and reads the merge report, and marks read and merges only what is held.

**Why this priority**: The family is several repositories and the feature is for teams who build on
ankka, not for ankka alone; but a repository that never receives it loses nothing.

**Independent Test**: In a sibling repository after its copy, run the build on a designed change and
check that it ends as `reviewed` does. State `gated` there, wire the gate into its checks as the
documentation says, and check that a signed-off change merges. Make a project from the template and
check the same two things. In ankka, check that the policy is `gated` and the protected paths are
declared.

**Acceptance Scenarios** *(each names a scenario in a living feature; none is written here)*:

- added `features/design-and-build/merge-policy.feature`: a repository given the merge policy stays reviewed until it states otherwise
- added `features/design-and-build/merge-policy.feature`: a repository that states the gated policy without the gate among its checks is told and treated as reviewed
- changed `features/design-and-build/installing.feature`: design and build copied into a repository and registered can be started there
- added `features/design-and-build/installing.feature`: a project made from the template has the merge policy, stated as reviewed, and the gate

The sibling repositories and the family's conventions document are outside this repository; FR-034
to FR-036 cover them and no scenario here does.

---

### User Story 7 - The merge policies in the documentation (Priority: P3)

A developer reading how to build with ankka learns that the last step is theirs to choose. The page
that presents design and build says what the two merge policies are, what the person does under
each, what a sign-off is and what it stands for, every reason a gated pull request is held, how a
repository declares its protected paths, what its host must be set to for `gated` to take effect,
and where to read the merge reports. It says plainly what `gated` gives up: nobody has read the
code, and the sign-off is as trustworthy as the signer's key: a key that signs without its owner
present can be used by anything that runs as them.

**Why this priority**: The setting is useless to a team that does not know it exists, but nothing
else waits on the page.

**Independent Test**: Read the page as a developer who has used design and build and nothing else.
Follow it to turn a project made from the template to `gated`, and recognise each thing the page
said would happen. Run the documentation check and confirm the page passes.

**Acceptance Scenarios** *(each names a scenario in a living feature; none is written here)*:

- added `features/documentation/design-and-build.feature`: the page says what the two merge policies are and what the developer does under each
- added `features/documentation/design-and-build.feature`: the page says every reason a gated pull request is held and how protected paths are declared
- added `features/documentation/design-and-build.feature`: the page says what the host must require for the gated policy to take effect
- added `features/documentation/design-and-build.feature`: the page says what the gated policy gives up

---

### Edge Cases

- The repository states `gated` but its host does not let a pull request merge once its checks
  pass, or still requires an approving review. The build cannot make the merge happen and does not
  try another way: the pull request is left ready, and the person is told which rule of the host
  stands in the way.
- The repository states `gated` but the gate is not among the checks its pull requests run. Nothing
  independent would be deciding, so the build says the gate is missing and behaves as `reviewed`.
- The change itself turns the policy from `reviewed` to `gated`, or removes a protected path. The
  gate reads both as the default branch states them, and a change that alters either is held: a
  change cannot loosen the gate it passes through.
- The design changed after its sign-off because the build put a decision the design left open to
  the person and recorded the answer. That is a change to the design, and the pull request is held
  unless the person signs off again.
- The sign-off names a design, and the only later change is work items marked done. Marking a work
  item done is the build's work, not a change to what was signed, and does not hold the pull
  request. Adding, removing or rewording a work item does.
- The person signs off, then the repository turns `reviewed`. The sign-off stays in the change's
  directory as a record and decides nothing.
- The repository turns `gated` while a change designed under `reviewed` is being built. It has no
  sign-off, so its pull request is held; the person signs off, or marks it read and merges it themselves.
- A check is red for a reason the default branch shares. Under `reviewed` the build shows the
  evidence and marks the pull request ready, as today. Under `gated` the pull request does not
  merge on a red check: the build says which check, shows the evidence, and the person decides
  whether to run it again or merge it themselves.
- The pull request targets an unmerged feature branch. The gate holds it: a gated merge lands on
  the default branch or not at all.
- The repository states `gated` and declares no signers. No sign-off can verify, so every pull
  request is held; the design says so when it would ask for the sign-off, and the gate's reason
  says so.
- A signer's key is replaced or the signer is removed after they signed. The gate reads the signers
  as the default branch states them now, so the earlier sign-off no longer verifies and the pull
  request is held until a declared signer signs off.
- The person agrees to sign off but their key is not available to the session. No sign-off is
  recorded and the person is told why; they sign off later, from the sign-off alone.
- The repository declares no protected paths. Nothing is protected but the merge policy and the
  protected paths themselves, which always are.
- A protected path is renamed or deleted by the change. The change touched it, and is held.
- A pull request in a `gated` repository was not made by the build: a dependency update, or a
  person's own branch with no change's directory. It has no sign-off and no review on record, so
  the gate holds it and a person merges it as they would have.
- Two gated pull requests are green at once. Each merges by the host's rules, which decide whether
  the second must first be brought up to date with the default branch and checked again. Where they
  do and the host does not bring it up to date itself, the second's build merges the default branch
  into its branch, pushes, and waits for the checks and the gate again.
- The default branch cannot be merged into the change's branch without a conflict. The build
  resolves nothing: code it wrote to settle a conflict would be code no review read. It withdraws
  its request to merge, leaves the pull request ready, and tells the person the branches conflict.
- Bringing the branch up to date changes nothing the person signed and nothing the gate reads as
  the change: what the default branch already holds is not what the change touched.
- The review settled every finding, and one blocking finding was declined with a reason the person
  gave during the build. It was still not fixed, so the pull request is held; the person who
  declined it marks the pull request read and merges it.
- The merge happened but the session ended before the merge report. Typing the build again finds
  the merged pull request without a report and writes it.
- A person merges a gated pull request by hand while the build's request to merge it stands. The
  host records one merge by one account either way, so the two cannot be told apart: it is reported
  and listed as a gated merge. A pull request the build never asked to merge (one held for a
  person) is the person's merge: no merge report is written and it is not listed among the gated
  merges.
- The gate is run on a checkout with uncommitted changes to the design. It reads the tree as it is
  and says the design differs from the one signed off.
- The person who signs off is not the person who started the build. The record names who signed;
  nothing requires the two to be the same.
- The build runs in a session that cannot ask the person anything. Under `gated` with a sign-off
  already recorded it needs to ask nothing and goes on; a stop condition ends the run as it does
  today.

## Requirements *(mandatory)*

### Functional Requirements

**The merge policy**

- **FR-001**: A repository MUST be able to state its merge policy in one place kept in the
  repository and changed by a commit, with exactly two values: `reviewed` and `gated`.
- **FR-002**: A repository that states no merge policy MUST be treated as `reviewed`.
- **FR-003**: Under `reviewed`, the design and the build MUST behave as they do before this feature
  in every respect: the same stages, the same questions, the same pull request, the same end, and no
  merge.
- **FR-004**: A stated merge policy that is neither value MUST NOT be interpreted: the build and the
  gate MUST say what was stated, say that it is not a merge policy, and behave as `reviewed`.
- **FR-005**: The build and the gate MUST read the merge policy and the protected paths as the
  default branch states them, never as the change under build states them. The gate MUST read the
  signers the same way.
- **FR-006**: The build MUST say at its end which merge policy it ran under.

**The sign-off**

- **FR-007**: Under `gated`, the design MUST, after its analysis has run to its end, show the person
  what it produced and ask them to sign it off, in the form every design question is asked.
- **FR-008**: A sign-off MUST be recorded in the change's directory and MUST say who signed, when,
  and which design was signed, precisely enough that any later change to the spec, the plan, the
  work list's items, the contracts or the scenarios the spec names can be told from the record
  alone.
- **FR-008a**: A sign-off MUST carry a cryptographic signature, made with the signing person's own
  key, over who signed, when and which design. A repository MUST be able to declare its signers in
  the same place as its merge policy, each with the key their signatures are verified against. A
  sign-off that cannot be signed MUST NOT be recorded, and the person MUST be told why.
- **FR-009**: Marking a work item done MUST NOT count as a change to the signed design. Adding,
  removing or rewording a work item MUST.
- **FR-010**: A person who declines to sign off MUST end the design as it ends today, with the
  change recorded as not signed off and the person told that its pull request will be held.
- **FR-011**: A person MUST be able to sign off a design, or sign off again after it changed,
  without any earlier stage of the design running again.
- **FR-012**: Only a person's answer MUST produce a sign-off. The design MUST NOT sign off in a
  session where it cannot ask; the build MUST NOT ask for, write, alter or remove a sign-off under any
  policy. A decision the build records in the spec or the plan changes the design, and its pull
  request is held until the person signs off again through the design.
- **FR-013**: Under `reviewed`, the design MUST NOT ask for a sign-off.

**The gate**

- **FR-014**: The gate MUST be a check that decides from the tree and the pull request's target
  alone, with no model and no person, giving the same answer for the same tree wherever it runs.
- **FR-015**: Under `gated`, the gate MUST hold a pull request when any of these is true, and pass
  it when none is:
  1. the change has no change's directory, or more than one;
  2. the design has no sign-off;
  3. the design differs from the one signed off;
  4. the sign-off's signature is missing, does not verify, or is not that of a signer the
     repository declares;
  5. a work item is not done;
  6. the review is missing, or a finding has no resolution;
  7. a blocking or should-fix finding was declined, answered or left rather than fixed;
  8. the change adds, alters, renames or removes a file under a protected path;
  9. the change alters the merge policy, the protected paths or the signers;
  10. the pull request targets a branch other than the default branch.
- **FR-016**: A held gate MUST name every reason it found, each with what would remove it or how a
  person takes it on, and not stop at the first.
- **FR-017**: Under `reviewed`, the gate MUST pass without reading the change.
- **FR-018**: A repository MUST be able to declare its protected paths in the same place as its
  merge policy, as patterns over the repository's files. The merge policy, the protected paths and
  the signers MUST be protected in every repository without being declared.
- **FR-019**: A developer MUST be able to run the gate on a checkout with one command and get the
  answer the pull request would get.
- **FR-020**: The gate MUST NOT be something the build's run can satisfy by assertion: the build
  MUST NOT ask for a merge unless the check run on the pull request passed and the gate, run by the
  build on the same head, passed without the pull request being marked read. Either one holding is
  a hold; nothing the build runs can turn a held check into a pass.

**The gated merge**

- **FR-020a**: The gate's check on a pull request MUST fail while the gate holds it and no person
  has marked it read, and MUST pass, still naming every reason, once a person has: by a review that
  accepts it from someone other than its author, or by the label the repository's documentation
  names. Marking read changes nothing the gate decides from the tree: on a checkout the change is
  still held. The build MUST NOT mark a pull request read, and MUST NOT ask the host to merge a
  pull request the gate holds, marked read or not.
- **FR-021**: Under `gated`, the build MUST run every stage it runs under `reviewed`, in the same
  order, up to and including the pull request raised as a draft and its checks watched.
- **FR-022**: When every check on a gated pull request has finished green, the gate among them, and
  the gate passed without the pull request being marked read (FR-020), the build MUST mark the pull
  request ready and ask the host to merge it by the host's own means of merging a pull request once
  its requirements are met.
- **FR-023**: The build MUST NOT merge by any means that sets aside a rule of the host, and MUST NOT
  change the host's rules.
- **FR-024**: A gated pull request MUST NOT be merged while any check is pending or red. A red check
  the default branch also fails MUST NOT be excused under `gated`: the build MUST show the evidence
  and leave the pull request unmerged for the person.
- **FR-025**: When the gate holds, the build MUST mark the pull request ready once its other checks
  are green, write the gate's reasons in the pull request, tell the person that reading it,
  marking it read and merging it are theirs, and end. It MUST NOT merge a held pull request and
  MUST NOT alter the change for the purpose of passing the gate.
- **FR-026**: When the host refuses the merge because its rules ask for something the build cannot
  give, the build MUST leave the pull request ready, say which rule, and end.
- **FR-027**: When the repository states `gated` and the gate is not among the checks its pull
  requests run, the build MUST say so and behave as `reviewed`.
- **FR-028**: The build MUST wait for a requested merge to happen as it waits for checks, with no
  fixed bound, and a build started again MUST resume from what the tree and the host say: a held
  pull request whose reasons are gone is asked to merge; a pull request waiting to merge is waited
  on; a merged one without a merge report gets its report.
- **FR-028a**: While a gated pull request waits to merge and the host reports it behind the default
  branch, the build MUST merge the default branch into the change's branch, push, and wait for
  every check and the gate again. When that merge conflicts, the build MUST NOT resolve the
  conflict: it MUST withdraw its request to merge, leave the pull request ready and unmerged, say
  that the branches conflict, and end. The gate MUST judge a change by what it alters relative to the
  default branch, so that bringing a branch up to date adds no reason.
- **FR-029**: After a gated merge the build MUST NOT tag, publish or deploy.

**The merge report**

- **FR-030**: After a gated merge the build MUST write a merge report on the merged pull request
  holding: the change and its spec; who signed off the design and when; the commit on the default
  branch; the review's outcome; the checks and their results; and for every scenario the spec
  names, the test that runs it and the result of the check that ran that test on the pull request,
  or the words that no evidence was found.
- **FR-031**: Every gated merge MUST be marked on the host so that all of a repository's gated
  merges can be listed with one question, and a pull request the build did not ask to merge MUST
  NOT be so marked or given a merge report.
- **FR-032**: Nothing MUST wait on the merge report. A report that cannot be written MUST be said to
  the person and MUST NOT undo, hold or mark as failed anything that merged.

**Every repository**

- **FR-033**: The merge policy, the sign-off and the gate MUST be part of the `design-build`
  extension, installed as that extension is installed, and MUST NOT change any spec-kit command, the
  `bdd` extension, the `review` extension, the reviewer or the checker.
- **FR-034**: Every family repository whose checkout has spec-kit MUST receive the changed
  extension on a branch and pull request of its own, stating no merge policy, so that it remains
  `reviewed`. Nothing else in a sibling repository MUST change.
- **FR-035**: A project made from the template MUST have the changed extension, the merge policy
  stated as `reviewed`, and the gate ready to be added to its checks.
- **FR-036**: The ankka repository MUST state `gated` in this feature, declare its protected paths
  and its signers,
  and run the gate on its pull requests; the family's conventions document MUST say that the person
  signs off the design, reads the merge reports, and marks read and merges what is held.

**The documentation**

- **FR-037**: The page that presents design and build MUST say what the two merge policies are and
  what the person does under each; what a sign-off records and stands for; every reason the gate
  holds a pull request; how protected paths and signers are declared; what the host must require and allow for
  `gated` to take effect; and where the merge reports are read.
- **FR-038**: The page MUST say what `gated` gives up: that nobody has read the code, and that a
  sign-off is as trustworthy as the signer's key, which proves a person was there only when the key
  cannot sign without them.
- **FR-039**: The page MUST pass the documentation check, and the reasons it lists MUST be held to
  the gate's own list so that one cannot change without the other.

### Key Entities *(each a term in the project glossary)*

- **Merge policy**: what a repository states about how a change's pull request reaches the default
  branch; `reviewed` or `gated`; `reviewed` when nothing is stated.
- **Reviewed**: the merge policy under which a person reads, approves and merges every pull request.
- **Gated**: the merge policy under which a pull request whose design is signed off merges when its
  checks and the gate are green, and is held for a person otherwise.
- **Sign-off**: a named person's recorded statement that a design is what they want built; names
  the person, the time and the design; stands in place of a person's review of a gated merge.
- **Signed off**: of a design: it has a sign-off and has not changed since.
- **Signer**: a person the repository declares may sign off designs, with the key their signatures
  are verified against.
- **Gate**: the check that decides, from the tree alone, whether a pull request may merge without a
  person.
- **Held**: of a pull request under `gated`: the gate found a reason a person is needed; from then
  on a person marks it read and merges it.
- **Reason**: one of the things the gate holds a pull request for.
- **Marked read**: of a held pull request: a person has said on GitHub that they read it and take
  it on, by a review that accepts it or by a label; the gate's check then passes on it.
- **Protected path**: a part of the repository its maintainers declare no change may touch without
  a person.
- **Gated merge**: a merge the host made of a pull request the gate passed, with no person's
  approval.
- **Merge report**: what the build writes on a merged pull request after a gated merge: what landed,
  who signed off, and the evidence for each scenario.
- **Evidence**: of a scenario: the test that runs it, and the result of the check that ran that
  test on the pull request that merged. A scenario whose test no check on the pull request ran has
  a test named and is said not to have been run.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: In a `gated` repository, a change whose design is signed off goes from the build
  command to the default branch with zero actions by a person and zero approving reviews.
- **SC-002**: In a repository that states nothing, a build before this feature and a build after it
  leave the same pull request in the same state, and ask the same questions.
- **SC-003**: For each of the ten reasons, a change that has that reason alone is held every time,
  with the reason named, on the checkout and on the pull request alike; no change with a reason
  merges without a person.
- **SC-004**: A change cannot pass a gate it loosened: altering the merge policy, the protected
  paths or the signers in a pull request holds that pull request every time.
- **SC-005**: For any gated merge, a person who was not there can say, from the merged pull request
  alone and in under two minutes, who approved the design, what was built, and what evidence each
  scenario has.
- **SC-006**: All gated merges of a repository in a given period are listed by one query, with none
  missing and none included that the build did not ask to merge.
- **SC-007**: A held pull request costs the person one action more than today: it is ready, its
  reasons are written in it, and they mark it read and merge it.
- **SC-008**: Every family repository with spec-kit has the changed extension, and the way its pull
  requests merge is unchanged until its maintainer states `gated`.
- **SC-009**: The ankka repository's next feature after this one reaches the default branch by a
  gated merge, or is held with a reason the person recognises as one they would want to be asked
  about.
- **SC-010**: A developer who has read only the documentation page turns a project made from the
  template to `gated` and sees a signed-off change merge, without asking anyone how.

## Assumptions

- The host is GitHub in every family repository. "The host's own means of merging once its
  requirements are met" is its merge-when-ready setting or its merge queue; which one a repository
  uses is its own choice and the build works with either. A merge queue brings a pull request up
  to date itself; merge-when-ready does not, and GitHub offers no merge queue to a repository on a
  user account, which ankka is, so there the build keeps the branch up to date (FR-028a).
- Turning a repository `gated` takes five things the build does not do: stating the policy,
  declaring the signers, adding the gate to the checks the default branch requires, setting the
  host to allow a pull request to merge when its checks pass without an approving review, and
  making the label by which a held pull request is marked read. The host's settings are changed by a
  person with the rights to change them; for ankka that is done by hand when this feature merges.
- The sign-off is asked through the same question mechanism as every design question (spec 061), so
  it keeps the design's turn and its model.
- The person who signs is one of the repository's declared signers, and the gate verifies their
  signature with nothing but the tree and the signers the default branch declares. The record is as
  trustworthy as the signer's key: one that signs only with its owner present proves a person
  signed; one any process running as them can use does not, and the documentation says so. How the
  signature is made and carried is the plan's to choose.
- A design is "the one signed off" when the spec, the plan, the work list's items, the contracts and
  the scenarios the spec names are as they were at the sign-off. Research notes are not part of it,
  except that a decision recorded during the build is recorded in the spec or the plan as well, and
  so changes the design.
- "A finding that mattered" is one the review filed as blocking or should-fix. A declined nit, an
  answered question and anything fixed do not hold a pull request.
- A red check is never excused under `gated`, where under `reviewed` a failure the default branch
  shares is. With no person looking, the judgement that a failure is someone else's is not made on
  their behalf.
- Evidence for a scenario is found the way the repository already ties scenarios to tests: a suite
  that runs the feature file, or a test named after the scenario. A repository with neither gets a
  report that says no evidence was found for each scenario, which is true. The result beside a test
  is its check's, not the test's own: the report says a check that runs the test was green, and
  says so in those words. A check that was skipped, or a suite only a scheduled run reaches, ran
  nothing, and the report says the test was not run on the pull request.
- The merge report is written by the build's run, which waits for the merge. Nothing on the host
  writes it, so a merge whose build was never started again has no report until it is.
- A pull request the build did not raise is held under `gated`. Letting dependency updates or other
  automated pull requests merge themselves is a different decision with different evidence.
- The sibling repositories are the checkouts beside ankka; each receives a branch and a draft pull
  request, left for its maintainer, stating no policy. ankka-modules belongs to another company's
  brain and is given its copy the same way.
- ankka's protected paths are what its rules already call dangerous to change unread: the
  workflows, their coverage map and the commit hooks (`.github/`, `.githooks/`), the release
  channels edited by hand (`action/`, `homebrew/`), the `design-build` extension with its gate and
  its skills, and the schema's canonical copy (`kustomization/components/postgres/ddl/`). The wire
  protocol is not among them. The plan writes the exact patterns.
- The conventions document is in the family brain, a sibling checkout, and is changed in the same
  piece of work.

## Out of Scope

- A merge policy under which changes are pushed to the default branch with no pull request
  (`trunk`).
- Building the default branch on every push, reverting a merge automatically, or any other
  mechanism for repairing a default branch after a merge.
- Changing a host's settings, branch rules or required checks from the build.
- Gated merges of pull requests the build did not raise, dependency updates included.
- Holding a pull request because a scenario has no evidence. The merge report says so; making it a
  reason is a later decision.
- Any change to the reviewer, its brief, its report or the `review` extension.
- Reviewing a sample of gated merges after the fact, or any schedule for reading merge reports.
- Deciding the sign-off by anything but a person: a second model, a rule, or the passing of time.
- Tagging, publishing or deploying after a merge. Only a tag publishes, and a person makes it.
- Hosts other than GitHub.
