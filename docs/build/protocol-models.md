---
title: Protocol models
description: Decide whether a design needs a protocol model, write one in Quint from the design's own words, search every order its steps can happen in, and turn each order that breaks a rule into a scenario and a test.
kind: guide
components: [event-sourced-entity, key-value-entity, view, consumer, workflow, timed-action]
related: [concepts/designing-services.md, concepts/consistency.md, build/testing.md, build/workflows.md, build/timers.md, concepts/replicated-entities.md]
---

# Protocol models

A protocol model is a small executable description of how several parts of a design act on state they
share: the state, the steps that change it, and the rules that must hold in every state the steps can
reach. A tool then searches every order the steps can happen in and prints an order that breaks a rule.
ankka's test kits run one component through every order that one component has; a protocol model is for
the orders between components, which no test runs unless somebody thought of them first.

The models are written in [Quint](https://quint-lang.org), a specification language with a simulator
and two model checkers behind one command. A protocol model is not the service's code and proves
nothing about it. It finds the orders nobody wrote a scenario for while the design is still a design,
and a scenario and a test then hold the code to what it found.

## When a design needs a protocol model

Write a protocol model when all three of these are true of some part of the design, and the design can
say in one sentence what must never happen there.

1. **More than one party acts.** A workflow and a timer. A consumer and an endpoint. Two services. A
   service and a payment provider. Two installations of a replicated entity.
2. **They hold state that no single step changes together.** Two entities. An entity and what an
   external system holds. A workflow's state and the entity it coordinates. Rows in two services.
3. **Something between them can be late, repeated or lost.** A consumer's change delivered again. A
   timer that fires after the situation changed. A step that acts twice. A call that timed out and
   still happened. A view that has not caught up.

The sentence is the rule the model checks: "a customer is never charged for a cancelled order", "a seat
is never held by two bookings", "a credential is never issued twice". A design that cannot state one is
not ready for a model, and usually not for code.

These phrases in a requirement are signs that the answer is yes: *eventually*, *until*, *while it
waits*, *at most once*, *exactly one*, *unless it has already*, a state table with more than one actor,
and a rule checked at one moment and relied on at a later one.

## When it does not

A protocol model is the wrong tool for each of these, and a design says so in one line instead of
writing one.

| The design has | Why no model | What checks it instead |
|---|---|---|
| One entity and its own state | An entity handles one command at a time, so a check and the change it guards cannot be separated by anything. | The entity's unit test kit. |
| One workflow whose steps touch nothing another party changes | The steps run in the order the workflow says, one at a time. | The workflow's unit test kit. |
| A question of shape: a codec, a stored type, a route, a schema, a descriptor | Nothing happens in an order. | A test of the shape, and [Serialization and evolution](serialization.md). |
| A question of time or load: a latency, a throughput, how long a timeout should be | A model has no clock and no cost. | A measurement. |
| A question of what a model behind an agent will say | A protocol model searches orders of steps, and the words an agent's model writes are not one. | A scripted model in the agent's tests, and guardrails. |

"No protocol: one entity" is a complete answer. Leaving the question unanswered is not, because the
reader of the design cannot tell a decision from an omission.

## How ankka's guarantees are written in a model

Each guarantee [Consistency and delivery](../concepts/consistency.md) states has one way of being
written, and a model that writes a guarantee more strongly than ankka gives it will pass while the
service fails.

| In the service | In the model |
|---|---|
| An entity | One variable. Each command is one action that checks and changes the variable together, because an entity handles one command at a time. |
| A workflow | One variable naming the step it is on. A step that calls something outside is two actions: the step acts, and its transition is recorded. The first may happen again before the second, because a step whose outcome was not recorded runs again. |
| A consumer, or a message on a topic | A set of messages. Delivering one is an action that leaves it in the set, because delivery is at least once. No action is forced to happen, so a message may also stay undelivered for as long as the search likes. |
| A timer | An action that may happen at any moment after the timer is scheduled, and again after that. A model has no clock: "thirty minutes later" is "at some point". |
| A call that timed out | Two actions: the callee applies the command, and the caller learns of it. The caller may retry between them. |
| A view | A second variable that a separate action copies from the entity. Any decision the design takes on the view reads the copy, which may be behind. |
| Another service, or an external system | A variable for what it holds and an action for each thing it can do, including refusing. |
| Two instances during a rolling update | Two sets of actions over the same variables, one per version. |

A model keeps only what survives: what is journalled, stored, or in flight. What a component holds in
memory is derived from those, as the runtime derives it.

## Write the model

Start from the design's own words: the parties, what each holds, what travels between them, and the
rule. This example is the checkout of [Designing a service](../concepts/designing-services.md#worked-example-a-checkout),
cut down to the three parties that share the order: the `checkout` workflow, which charges the customer
and then confirms the order; the `order-timeouts` timed action, which cancels an order that is still
unpaid; and the payment provider. The rule is that a customer is never left charged for an order that
was cancelled.

<!-- include: models/examples/checkout.qnt#model -->
```quint
module checkout {
  // The order refuses the timer's cancellation once a checkout has started.
  const ORDER_HOLDS: bool
  // The workflow's failover step refunds a payment it could not confirm.
  const FAILOVER_REFUNDS: bool

  // The order entity: "Placed", "CheckingOut", "Paid" or "Cancelled".
  var order: str
  // The step the checkout workflow is on: "NotStarted", "Charge", "Confirm", "Refund" or "Ended".
  var workflow: str
  // What the payment provider holds.
  var charged: bool
  var refunded: bool

  action init = all {
    order' = "Placed",
    workflow' = "NotStarted",
    charged' = false,
    refunded' = false,
  }

  /// The workflow's start: one command to the order, which checks and changes in one action.
  action start = all {
    workflow == "NotStarted",
    order == "Placed",
    order' = if (ORDER_HOLDS) "CheckingOut" else order,
    workflow' = "Charge",
    charged' = charged,
    refunded' = refunded,
  }

  /// The charge step acts. Its transition is not recorded yet, so it may act again: the provider
  /// is given the workflow id as the idempotency key, and a second charge changes nothing.
  action chargeActs = all {
    workflow == "Charge",
    charged' = true,
    order' = order,
    workflow' = workflow,
    refunded' = refunded,
  }

  /// The charge step's transition is recorded.
  action chargeRecorded = all {
    workflow == "Charge",
    charged,
    workflow' = "Confirm",
    order' = order,
    charged' = charged,
    refunded' = refunded,
  }

  /// The confirm step: the order records the payment, or refuses because it was cancelled.
  action confirm = all {
    workflow == "Confirm",
    order' = if (order == "Cancelled") order else "Paid",
    workflow' = if (order == "Cancelled" and FAILOVER_REFUNDS) "Refund" else "Ended",
    charged' = charged,
    refunded' = refunded,
  }

  /// The failover step.
  action refund = all {
    workflow == "Refund",
    refunded' = true,
    workflow' = "Ended",
    order' = order,
    charged' = charged,
  }

  /// The timed action: it asks the order to cancel, and the order agrees only while it is "Placed".
  action timerFires = all {
    order == "Placed",
    order' = "Cancelled",
    workflow' = workflow,
    charged' = charged,
    refunded' = refunded,
  }

  /// Nothing is left to do.
  action finished = all {
    workflow == "Ended" or order == "Cancelled",
    order' = order,
    workflow' = workflow,
    charged' = charged,
    refunded' = refunded,
  }

  action step = any { start, chargeActs, chargeRecorded, confirm, refund, timerFires, finished }

  /// A customer is never left charged for an order that was cancelled.
  val safe = not(order == "Cancelled" and workflow == "Ended" and charged and not(refunded))
}

// The design as first written: nothing stops the timer between the charge and the confirmation.
module asDesigned {
  import checkout(ORDER_HOLDS = false, FAILOVER_REFUNDS = false).*
}

// One fix: the order knows a checkout is under way and refuses the timer.
module orderHolds {
  import checkout(ORDER_HOLDS = true, FAILOVER_REFUNDS = false).*
}

// The other: the timer may still win, and the workflow gives the money back.
module failoverRefunds {
  import checkout(ORDER_HOLDS = false, FAILOVER_REFUNDS = true).*
}
```

How to read it:

- A `var` is a piece of state. `order'` is its value after an action.
- An `action` is one step some party takes. The lines of `all { }` with no `'` say when the action may
  happen; the lines with one say what it changes. Every variable is assigned in every action.
- `step` is every action there is. The tools pick any action that may happen, over and over.
- `safe` is the rule. It is a `val` over the state, true or false in each state.
- A `const` is a choice in the design, and each module at the end is one design: the same protocol with
  the choices made one way. A model that holds two designs can be asked which of them keeps the rule.

Hold a model to these rules:

- **Keep it small.** Three parties and a handful of records show the faults that thirty would. Say in
  the model's first comment what it leaves out; this one leaves out stock and a declined payment.
- **Every action names what it stands for** in the design, and later in the code: a command, a step, a
  handler.
- **Every rule names the scenario or the test that holds the running code to it.** A rule with no such
  name is a claim about the model alone.
- **Keep a design that must fail.** `asDesigned` is kept after the fix, so the model is known to see
  the fault it was written for. A model that cannot fail proves nothing by passing.

## Run it

Quint is a Node package, and its exhaustive search runs on a JVM. Install it once in the directory that
holds the models, pinned, so that everyone checks with the same release:

```bash
npm install --save-dev --save-exact @informalsystems/quint
```

Check that the model is well formed, then simulate the design that is expected to fail:

```bash
npx quint typecheck checkout.qnt
npx quint run checkout.qnt --main asDesigned --invariant safe
```

`run` takes random walks through the actions and stops at the first state that breaks the rule,
printing every state on the way to it:

```text
[State 1]  order: "Placed",    workflow: "Charge",  charged: false, refunded: false
[State 2]  order: "Cancelled", workflow: "Charge",  charged: false, refunded: false
[State 3]  order: "Cancelled", workflow: "Charge",  charged: true,  refunded: false
[State 4]  order: "Cancelled", workflow: "Confirm", charged: true,  refunded: false
[State 6]  order: "Cancelled", workflow: "Ended",   charged: true,  refunded: false

[violation] Found an issue
  ❌ safe
error: Invariant violated
```

That output is abridged to one line per state. Read as a story: the checkout starts on a placed order,
the timer cancels the order, the charge step charges anyway because it never asks the order again, and
the confirm step is refused and ends. The workflow checked the order at its start and relied on the
answer two steps later, with the timer free to act in between.

Then search a design that is expected to hold:

```bash
npx quint verify checkout.qnt --main orderHolds --invariant safe --backend tlc
```

```text
[ok] No violation found
```

`verify` visits every state the design can reach, so "no violation" is complete for the model as
written, and `run` is not: a simulation that finds nothing has only not found it. Use `run` to find a
fault quickly and to keep a failing design failing, and `verify` for the designs that must hold.

## From a counterexample to a test

A counterexample is a finding about the design, and three things follow from it, in this order.

1. **Replay it against the design by hand.** Walk each state of the trace through what the components
   would do. If the service would not do what the model did, the model is wrong, and that is the first
   thing to fix.
2. **Choose the fix, or ask.** A counterexample often has more than one fix, and the model can check
   each: here both `orderHolds` and `failoverRefunds` keep the rule. They are not the same product. One
   makes a customer who is paying safe from the timer; the other charges and refunds them. The model
   says nothing about which is wanted, so that choice is put to the person who owns the design, with
   what each costs.
3. **Write the scenario and the test.** The trace becomes an acceptance scenario in the trace's own
   order: given a placed order whose checkout has started, when the timed action runs, then the order
   is still open and the payment is confirmed. It is written as an integration test as
   [Testing](testing.md#acceptance-scenarios-as-integration-tests) describes, driving the timed action
   directly at the moment the trace names, and it fails without the fix.

The model stays beside the design, with its failing design kept, and is run by the same job that runs
the tests.

## Keep the model and the service in step

A model drifts silently: the service changes, the model still passes, and it now describes a system
that no longer exists. Open the model before the code whenever a change does one of these to a part it
describes:

- adds a party, a message, a state or a step the model does not have;
- adds a second path to something the model has one action for;
- moves a check from the moment something is asked for to the moment it is done, or the reverse;
- fixes a fault there that the model did not find. Make the model show the fault first, keep that
  design as one that must fail, and then fix the code.

Change the model first and run it. A new counterexample is a finding, treated as one. A model whose
service has moved on, or which has been wrong twice, is deleted rather than kept green.

## What a result does and does not say

- **"No violation" holds for the model's bounds and for nothing larger.** A search over three
  installations and six records says nothing of four or of seven. Quote the bounds with the result.
- **A model says nothing about the code.** Only the scenarios and tests named by its rules do.
- **A simulation's failure depends on its samples and its seed.** A change that makes a fault rarer can
  stop `run` finding it with the fault still there. Raise `--max-samples`, or shorten the path to the
  fault, before believing it has gone.
- **A model has no clock.** It finds that a timer can fire at a bad moment, never how likely that is.
