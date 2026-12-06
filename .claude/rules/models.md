---
paths:
  - "models/**"
  - "specs/**/plan.md"
  - "specs/**/research.md"
  - ".specify/templates/plan-template.md"
  - "modules/runtime/src/main/scala/**/replication/**"
  - "modules/runtime/src/main/scala/**/EventSourcedEntityHost.scala"
  - "modules/runtime/src/main/scala/**/remote/RemoteEventSourcedHost.scala"
---

# Models: when to write one, and how one is kept in step with the code

A model is a [Quint](https://quint-lang.org) file under `models/<area>/`: the state of a protocol,
the steps that change it, and the properties that must hold in every state it can reach. The tools
search every order the steps can happen in. A model is not the code and proves nothing about it;
it finds the orders nobody wrote a scenario for, and a scenario and a test then hold the code to
what it found. `models/README.md` lists the models; `just models` checks them.

## When a plan needs a model

Answer these while planning, before tasks. A model is written when **all three** are true:

1. **More than one party acts.** Installations, instances of one service during a rolling update,
   the operator and a provider, a host and its process, a home and a sweeper.
2. **They share state they cannot change together.** A journal each holds a copy of, a row two
   writers touch, a resource one reads and another deletes.
3. **Something between them can be late, repeated or lost.** A message, a poll, a pass that read
   before another wrote, a timer that fires after its reason has gone.

And when the plan can state, in one sentence each, what must never happen ("two homes", "a home
outside its set", "a credential issued twice"). A plan that cannot state one is not ready for a
model, and usually not for tasks.

Signs in a spec that the answer is yes: a state-transition table with more than one actor, the words
*eventually*, *until*, *while it waits*, *at most once*, *exactly one*, a new record kind or message
between copies, a rule checked at one moment and relied on at a later one.

## When it does not

- One actor and its own state: an entity's handlers, a workflow's steps on one engine, an endpoint.
  The test kits already run every order one actor has.
- Shape, not order: a codec, a wire format, an API, a schema, a CLI, a page.
- A property about time or load: a latency, a throughput, a timeout's length. A model has no clock.
- A flake whose cause is known and accepted. Write the trap down instead.

The plan says which it is in its **Model check** section, in one line either way. "No protocol: one
actor" is a complete answer. Leaving the section empty is not.

## How a model is written

- **Start from the spec's own words**, before reading the implementation's known issues: the parties,
  what each holds, what travels between them. Then read the code and make each action say what the
  code does, not what the spec hoped.
- **State is what survives.** Model what is journalled or stored, and derive the rest from it as the
  code does. What is in flight is a set of messages any of which may arrive late or never.
- **Keep it small.** Three parties, a bound of six to eight records. These faults show at that size;
  a bigger model is slower and no more convincing. Say in the header what the model leaves out.
- **Every action names the code it stands for**, by a `// mirrors:` line and a region (below).
- **Every property names what holds the running code to it**: a scenario in `features/` or a suite.
  A property with no such name is a claim about the model alone.
- **Every model keeps an instance that must fail.** `// check: <module> violates <invariant>` on the
  design before the fix, or with a guard taken out. A model that cannot fail proves nothing by
  passing; this is the repository's "could this pass while the thing it checks is false?" for models.
- **A counterexample is a finding, not a fix.** Each becomes a scenario in `features/`, traced from
  the spec, and a test that fails without the change. Replay the trace by hand through the test kit
  first: if the running code does not do what the model did, the model is wrong, and that is the
  first thing to fix.
- **A decision the model forces is the person's.** When a counterexample has more than one fix, put
  the options and what each costs to them; the model can check each, and says nothing about which
  is wanted.

## Keeping a model in step with the code

A model drifts silently: the code changes, the model still passes, and it now describes a system
that no longer exists. Three things hold it.

**Regions.** The code an action stands for sits between `// model:start <model>.<name>` and
`// model:end <model>.<name>`, and the model's header records a digest of it
(`// mirrors: <region> in <path> <digest>`). `python3 models/check.py --mirrors` runs on every pull
request and fails when a region's code no longer matches its digest. Comments and layout are left
out of the digest, so a reformat or a reworded comment does not fail it.

**When the mirror check fails, or you are about to change code inside a region:**

1. Read the region as it is now beside the action of the model it stands for.
2. Decide: did what the code *does* change, as the model sees it? A renamed variable did not. A new
   condition, a removed one, a different order of writes, a new case did.
3. If it did, change the model first. Run `just models`. A new counterexample is a finding: stop
   and treat it as one.
4. Only then `python3 models/check.py --record`, and say in the pull request which regions moved
   and whether the model changed with them.

Never run `--record` to make a check pass. It is the statement "I read the model beside this
change", and a reviewer reads a digest that moved with no word about the model as a finding.

**Drift the check cannot see.** A digest sees a change inside a region and nothing else. Stop and
open the model when a change in a modelled area does any of these, wherever it is in the tree:

- adds a party, a record kind, a message or a mode the model does not have;
- adds a second place that does what a region does (a new host, a new path to the same write):
  it needs a region of its own, or the model holds one copy and not the other;
- moves a check from the moment something is asked for to the moment it is done, or the reverse;
- fixes a fault in a modelled area that the model did not find. That is a gap in the model: make
  the model show the fault first, keep that instance as a `violates` check, then fix the code.

**A model that no longer earns its place** (the code it described is gone, or it has been wrong
twice) is deleted with its regions in one pull request, and `models/README.md` says why.

## Traps

- **A model's `holds` is complete for its bounds and for nothing larger.** Three installations and
  six records is not "any number"; say the bound wherever the result is quoted.
- **The simulator's `violates` check depends on its seed and sample count** (`models/check.py`).
  A model changed so that the fault is rarer can turn that check red with the fault still there:
  raise the samples or shorten the path before believing the fault has gone.
- **Quint reserves names a model would naturally use** (2026-12-02): `Rec` and `fold` are built in,
  and a type or definition of either name fails to parse with errors far from the cause.
- **TLC writes `_apalache-out/` where it is run.** `check.py` runs Quint inside `models/`, where the
  directory is ignored; run by hand from the repository root it leaves one there.
