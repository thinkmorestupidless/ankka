---
title: ankka's own protocol models
description: Run the protocol models of ankka's runtime, decide whether a change to ankka needs one, and keep a model in step with the code it describes through marked regions and recorded digests.
kind: contributing
related: [build/protocol-models.md, concepts/replicated-entities.md, contributing/documentation.md]
---

# ankka's own protocol models

ankka keeps a [protocol model](../build/protocol-models.md) of each part of the runtime where several
parties act on shared state with delay between them. They are Quint files under `models/`, one
directory per area, and the build checks each as its own header says. [Protocol models](../build/protocol-models.md)
describes what a model is and how one is written for a service; this page says what is particular to
the models of ankka itself.

| Model | Describes |
|---|---|
| `models/replication/handover.qnt` | A replicated entity's home, followers, replication set and handover. |
| `models/examples/checkout.qnt` | Nothing of ankka's: the example [Protocol models](../build/protocol-models.md#write-the-model) shows, kept here so that the build checks it. |

## Run the models

`just models` checks every model. It needs Node, a JDK, and the pinned Quint installed once:

```bash
npm ci --prefix models      # once: the Quint release models/package.json pins
just models                 # every model, as its header says it is checked
```

```text
ok   replication/handover.qnt: asBuilt holds safe: no violation in every reachable state
ok   replication/handover.qnt: confirmsAlone holds safe: no violation in every reachable state
ok   replication/handover.qnt: before311 violates safe: the violation it is kept to find
```

A run that finds no model, and a model with no `check` line or no `mirrors` line, fail, so that nothing
missing can read as passing.

## A model's header

The comment at the top of a model says how it is checked and what code it stands for, in lines the
checker reads.

| Line | Meaning |
|---|---|
| `// check: <module> holds <invariant>` | An exhaustive search of every state the module can reach finds no state that breaks the invariant. Complete for the module's bounds and for nothing larger. |
| `// check: <module> violates <invariant>` | A simulation from a fixed seed must find a state that breaks the invariant. Every model keeps one, on the design before a fix or with a guard taken out, because a model that cannot fail proves nothing by passing. |
| `// mirrors: <region> in <path> <digest>` | The code an action stands for, and a digest of it. |
| `// mirrors: nothing yet, <why>` | The model describes a design with no code yet, or none of ankka's. |

## When a change to ankka needs a model

A plan for a change says in its Model Check section whether the change needs a model, in one line
either way. It needs one when all three hold, and the plan can state in one sentence each what must
never happen:

1. **More than one party acts**: installations, instances of one service during a rolling update, the
   operator and a provider, a host and its process.
2. **They share state they cannot change together**: a journal each holds a copy of, a row two writers
   touch, a resource one reads and another deletes.
3. **Something between them can be late, repeated or lost**: a message, a poll, a pass that read before
   another wrote, a timer that fires after its reason has gone.

One actor and its own state, a question of shape, and a question of time or load need none, and "No
protocol: one actor" is a complete answer.

## Regions hold a model to the code

The code an action stands for sits between two comment lines, and the model's header records a digest
of what is between them:

```text
// model:start handover.confirms
...
// model:end handover.confirms
```

```bash
python3 models/check.py --mirrors   # fails when a region's code no longer matches its digest
python3 models/check.py --record    # writes each region's digest as it is now into its model
```

`--mirrors` needs Python alone and runs on every pull request. Comments and layout are left out of the
digest, so a reformat does not fail it. When it fails, or before changing code inside a region:

1. Read the region as it is now beside the action of the model it stands for.
2. Decide whether what the code does changed, as the model sees it. A renamed variable did not. A new
   condition, a removed one, a different order of writes or a new case did.
3. If it did, change the model first and run `just models`. A new counterexample is a finding: stop and
   treat it as one.
4. Only then run `--record`, and say in the pull request which regions moved and whether the model
   changed with them.

`--record` is the statement that the model was read beside the change. It is never run to make a check
pass, and a digest that moved with no word about the model is a finding in review.

## Drift a digest cannot see

A digest sees a change inside a region and nothing else. Open the model when a change in a modelled
area does any of these, wherever it is in the tree:

- adds a party, a record kind, a message or a mode the model does not have;
- adds a second place that does what a region does, which needs a region of its own;
- moves a check from the moment something is asked for to the moment it is done, or the reverse;
- fixes a fault the model did not find. Make the model show the fault first, keep that instance as a
  `violates` check, then fix the code.

A model that no longer earns its place, because the code it described is gone or it has been wrong
twice, is deleted with its regions in one pull request.
