---
name: ankka-design
description: Design or review the architecture of an ankka application before writing components — decompose a domain into event sourced and key value entities, views, consumers, workflows, timers, agents and endpoints; decide where each rule lives, what may be eventually consistent, where service boundaries go, how events, wire names and manifests evolve, and whether a protocol between components needs a protocol model in Quint that searches every order its steps can happen in. Use when a task asks how to structure, model, architect or plan an ankka service, which component to use for something, whether a design is sound, whether a race, a retry, a redelivery or a timer can break a rule, or names Quint, a model checker, a formal model or a specification of a protocol.
---

# Designing an ankka application

The component kinds are fixed, so design is deciding which things are entities, what each guarantees,
how the rest of the system learns of their changes, and what may lag. Work through the questions below
in order, write the answers down as a table, and only then write code. When the design goes into a
written plan (a `plan.md`, a design document, a pull request description), the table goes in with it.

## One service, or several

Decide this first, before any component table, and say which it is.

Look for parts of the domain that differ in **ownership** (a team that releases on its own cadence),
**scaling** (a part with very different load) or **consistency** (a rule that must hold across them at
the same moment). Only those differences justify a boundary. When nothing differs, the design is one
service: it has no context map, and the rest of this skill designs it.

When the design is several services, write the context map before designing any of them, as
`context-map.json` at the root of the project (`references/concepts/projects.md` shows the file):

- **Every service**, with what it owns and, for its boundary, the criterion (`ownership`, `scaling` or
  `consistency`) and why.
- **Every crossing**, and nothing else. A crossing is one of two things: a declared topic with the
  contract it carries and the path of that contract's schema, published by one service and read by the
  other; or a route of an endpoint of one service, with the service that calls it.

Then design each service in turn with the component table below. Its rows that publish to or read a
topic, or call another service, are the crossings, and agree with the map.

Hold the map to these rules, and say so in the design when one applies:

- **Two services that must be released together are one service.** The platform deploys each service on
  its own, never several as one. When a rule must hold across two parts at the same moment, merge them
  and write in the design that they are one service because they must be consistent together.
- **A cycle of calls is named.** When each of two services calls a route of the other, write that it is
  a cycle and ask which of the two calls becomes a declared topic. Do not choose for the person.
- **Anything else that passes a boundary is a defect, not a crossing.** A service reading another's
  database, the events of another's entities, or a topic that carries no contract: do not record it in
  the map, and name it in the design as a defect to remove, with the crossing that replaces it.

## A change that crosses services

A feature that changes several services of a project is one spec in the project's repository
(`references/concepts/projects.md`, "A change that crosses services"). Its plan names each service's
part and every contract it adds or changes. Its work list changes each contract before either side
depends on it. An incompatible change is a new contract name (`order.v2` beside `order.v1`), and the
reading side reads both until no service publishes the old one. Each service is released on its own
service tag when its part is done.

When a service of the change lives in a repository of its own, the spec, the context map and the
contracts stay in the project's repository; the moved service's repository holds a spec for its part
that names the project's spec it implements.

## The component table

One row per requirement, rule, process or question, with four columns, as in the worked checkout example
in `references/concepts/designing-services.md`:

| Requirement | Component | Why this one | The close alternative, and why not |
|---|---|---|---|

The last column is what makes the table reviewable: it records the choice a reader would otherwise have
to reconstruct. It is **required** for every row that is one of these close calls, and a table with a
close-call row whose last column is empty is not finished:

- event sourced entity or key value entity (step 3)
- one entity or several, and at what grain (step 2)
- a view, or queries to entities whose ids the caller already holds (step 4)
- a consumer, or a workflow started by a consumer (steps 5 and 6)
- a named timer and a timed action, or a paused workflow step (step 7)
- an agent, or a workflow with a fixed sequence (step 8)
- one endpoint, or one per audience (step 9)
- one service, or two (step 10, and "One service, or several" above)

For an obvious choice, leave the last column empty rather than invent an alternative nobody would pick.
Pure logic with no state, subscription, schedule or route is a plain function or class, not a component,
and has no row.

**The table fixes the components.** Code written from it implements each row as the component the row
names. A task that turns out to need a component the table does not have, or a different one, changes
the table first, with its alternative recorded, and only then changes the code — so the table and the
service never disagree.

## The decision procedure

1. **List the rules the system must never break.** For each, ask: *which one thing with an id can
   enforce it?* A rule about one cart is the cart entity's. A rule spanning an order and a customer
   cannot be enforced by one handler and becomes a workflow with a reserving step and a confirming step.
   The entity is the only place in ankka where a check and the change it guards are atomic.
2. **Size entities by their rules, not their nouns.** Too big (one entity for all stock) serialises
   unrelated changes through one queue and becomes the throughput ceiling. Too small cannot enforce the
   rule that justified it. Never keep an unbounded list in an entity to make listing easy; listing is a
   view's job.
3. **Event sourced or key value?** Event sourced when the history matters: anything reacts to individual
   changes, a view counts or sums, an audit trail has value, or you may want read models later. Key value
   when only the latest value matters and nobody reacts to how it got there. When unsure, event sourced;
   a key value entity's past is gone. Name events in the past tense after what happened in the domain,
   and put everything needed to apply them into them, including anything non-repeatable.
4. **Every other question is a view.** An entity answers about itself, by id. "All orders for a customer",
   "carts containing product X" are views: one row per source id, queried by attributes, eventually
   consistent. Shape one view per screen or API; views are cheap. A view reads exactly one source; it
   cannot join two. A handful of ids the caller already holds is not a view but a fan-out of entity
   queries with `invokeAsync`.
5. **Every reaction is a consumer.** "When an order ships, email the customer / tell the warehouse" is a
   consumer over the source's events, delivered at least once, so the reaction must be safe to repeat. A
   multi-step reaction, or one that must be undone, is a consumer that starts a workflow under an id
   derived from the source.
6. **Every process spanning entities or leaving the service is a workflow.** Each step's transition is
   journalled before the next runs, so a crash resumes rather than restarts. Every step may run twice:
   pass the workflow id as an idempotency key to anything external. Recovery (timeouts, retries, the
   failover step that compensates) is declared in settings, not improvised in steps. Retries default to
   zero because the runtime cannot know a step is safe to repeat.
7. **Every deadline is a timer or a paused step.** A deadline that belongs to one workflow instance is
   `thenPause(after, onTimeout)`. A deadline on something that is not a workflow is a named timer calling a
   timed action, whose handler checks current state and reports *done* when there is nothing left to do;
   an error reschedules it forever.
8. **A decision that needs a model is an agent; a fixed sequence is a workflow.** Give agents read-only
   tools where possible; a writing tool calls an entity command so the entity's rules still apply. Put
   multi-agent coordination in a workflow when it costs money or takes minutes. Choose session ids for
   the memory you want (per chat, or per workflow instance). `references/concepts/designing-agents.md`
   has the full set of agent design questions.
9. **The edge is an endpoint with an ACL.** Endpoints are thin: domain validation lives in the entity,
   whose refusal becomes the HTTP status with no mapping. Cross-entity checks that only catch mistakes
   belong in the endpoint; checks that must hold belong in an entity or workflow. Different audiences
   get different endpoints, because each endpoint has one ACL.
10. **Service boundaries were decided first**, in "One service, or several", and written in the context
    map. Start with fewer, larger services; splitting later means publishing what was internal. Across
    services there is no component client, only declared topics with contracts and routes, and
    everything is eventually consistent. Each service owns its database. Publish a stable message type
    from a consumer, never the entity's own events.

## Does the design need a protocol model

Answer this for every design, after the component table and before any code, and write the answer in
the design in one line either way. `references/build/protocol-models.md` has the whole procedure and a
worked model.

Go through the table's rows looking for a rule that no single entity enforces. For each, a protocol
model is needed when **all three** are true:

1. **More than one party acts** on it: a workflow and a timer, a consumer and an endpoint, two
   services, a service and an external system, two installations of a replicated entity.
2. **They hold state no single step changes together**: two entities, an entity and what a provider
   holds, a workflow's state and the entity it coordinates.
3. **Something between them can be late, repeated or lost**: an at-least-once delivery, a timer that
   fires after the situation changed, a step that acts twice, a call that timed out and still happened,
   a view that lags.

And the design can say in one sentence what must never happen ("a customer is never charged for a
cancelled order"). If it cannot, the design is not finished; ask for the sentence, do not invent it.

Signs in the requirements: *eventually*, *until*, *while it waits*, *at most once*, *exactly one*,
*unless it has already*, a state table with more than one actor, a rule checked at one moment and
relied on at a later one.

No model when: one entity and its own state; one workflow whose steps touch nothing another party
changes; a question of shape (a codec, a route, a schema); a question of time or load; what an agent's
model will say. Write "No protocol: <which of these>" and move on. Do not write a model to look
thorough.

When one is needed:

- Write it before the components, from the design's words, as `models/<name>.qnt` beside the design.
- Write each guarantee as weakly as ankka gives it, by the table in
  `references/build/protocol-models.md`: an entity command is one atomic action, a step that calls out
  is two actions and may act twice, a delivery stays in its set, a timer may fire at any moment.
- Keep it small, name what each action stands for, and keep the design that fails as a module of its
  own so the model is known to see the fault.
- Run it: `quint run` to find a fault, `quint verify --backend tlc` for the design that must hold. Say
  the bounds wherever the result is quoted, and never say the model proves the code.
- A counterexample is a finding, not a fix. Replay it against the design by hand first. When it has
  more than one fix, put the options and what each costs to the person; the model can check each and
  says nothing about which is wanted.
- Each counterexample becomes a row or a state in the component table, a scenario, and a test that
  fails without the fix.

## Consistency, stated precisely

- One entity, one writer, one command at a time. Within an entity, no races.
- A reply is sent after the events are persisted; a view catches up afterwards with no bound. Read your
  own write from the entity. Never make a decision that must be exact on view data.
- Views over an entity's events are exactly once; consumers, key value sources and topics are at least
  once. Ordering holds per source id only.
- A timed-out call may still have happened. A retried command must be safe to receive twice.
- Wire names, component ids, manifests and JSON field names are protocol. Add fields and event cases;
  never rename or remove what a journal already holds. During a rolling update two versions run at once.

## Replicating an entity across installations

Replicate an event sourced entity when readers at several installations need it locally, and one
installation at a time is the right writer (`references/concepts/replicated-entities.md`).

- **Put the home where the writes are.** Every write goes to the home; one reaching a follower is
  forwarded, so a home far from its writers makes every write a round trip. Hand the home over when the
  thing the entity models moves: a vehicle built at a factory and sold at a dealership.
- **Keep the replication set to the installations that read it.** Each installation in it copies the whole history.
  Add an installation with `replicateTo` when it starts needing the entity; remove it with
  `stopReplicatingTo` when it stops, and it keeps what it has.
- **A read at a follower is behind the home** by up to one poll. A decision that must see the latest
  state is a command, which runs at the home.
- **Ids must be issued by one installation.** Creation is local, so one id created at two installations
  is a conflict that refuses writes. A vehicle's identification number, issued by its factory, is the
  model.
- **While the home cannot be reached, nothing writes the entity.** There is no forced takeover. If an
  installation must keep writing through a partition, it needs an entity of its own.
- **Publish once.** A consumer that publishes is given only local changes by default, so each change is
  published by the installation that wrote it; `mirroredChanges` publishes at every installation.
- Key value entities and workflows do not replicate, and the transport between installations on a
  network is the licensed `ankka-replication`.

## Reviewing a design

Refuse a design that has any of these, and say which rule it breaks:

- An entity handler that calls another component, reads a clock into the fold, or holds a growing list.
- A rule enforced by reading a view, or a "check then act" across two entities outside a workflow.
- A rule that several parties must keep between them, with a timer, a retry or a redelivery in reach
  of it, and neither a protocol model nor a line saying why none is needed.
- A protocol model quoted as proof of the code, quoted without its bounds, or with no design in it
  that fails.
- A consumer or timed action whose reaction is not safe to repeat, or that errors on "nothing to do".
- A workflow step with retries on a call that is not idempotent, or a failover step that expects an input.
- Two services sharing a database, or one service reading another's tables or events.
- A crossing that is neither a declared topic with a contract nor a route of an endpoint, or a topic
  between services that carries no contract.
- A synchronous call cycle between services: each calls a route of the other.
- Two services that must be deployed together, which are one service.
- An endpoint with domain validation in it, or an `AllowAll` ACL nobody chose deliberately.
- An agent whose tools write to storage directly, or a shared session id that several unrelated features
  address.
- A stored type renamed, a field removed, or a wire name changed on a service that has been deployed.

Before proposing anything ankka does not do, read `references/reference/limitations.md`.

## Reference files

Open the one a task needs; each is one topic and stands alone.

### Concepts

- `references/concepts/architecture.md` — The parts of ankka and how they fit together — components and the runtime inside a service, the control plane and operator that deploy it, the sidecar for other languages, and where every piece of state lives.
- `references/concepts/effects.md` — Why every ankka handler returns a description of what should happen instead of doing it, what each component's effects look like, and why a refusal is a returned value rather than an exception.
- `references/concepts/components.md` — The component kinds an ankka service is built from, what each is for, how the runtime hosts it, and how to choose between them.
- `references/concepts/designing-services.md` — The concepts that shape an ankka system — consistency boundaries, events, read models, reactions, processes, time, agents, the edge and service boundaries — with a worked example mapping a checkout onto components.
- `references/concepts/projects.md` — When an application is several services rather than one, how their boundaries are drawn and recorded in a context map, what may cross them, and why each service is still deployed on its own.
- `references/concepts/wire-names.md` — How ankka names components, handlers and stored types independently of your code's names, why those names are a versioning boundary, and which renames are safe in a running system.
- `references/concepts/consistency.md` — The guarantees ankka gives — strong consistency per entity, eventually consistent views, exactly-once and at-least-once delivery, ordering, timeouts and timers — and what each means for the code you write.
- `references/concepts/replicated-entities.md` — An event sourced entity held at several installations and written at one, its home — followers, the replication set, the handover, forwarded writes, stale reads, conflicts, and the replication transport.
- `references/concepts/designing-agents.md` — Decide when an agent is the right component, design its tools, sessions, guardrails and model choice, plan for failure and cost, put a person in the loop, and combine agents with workflows and entities.
- `references/concepts/clustering.md` — How a service's instances form one cluster, how entities are spread across it, how nodes find each other locally and in Kubernetes, and what that means for rollouts, failures and instance counts.
- `references/concepts/observability.md` — What ankka records about every request — spans, traces, unattributed time, a service's topology of declared connections and observed calls, token usage — where you can read it locally and in a cluster, and what it deliberately does not do.

### Build

- `references/build/calling-services.md` — Call another service's routes as your own service — from an endpoint, a workflow step, a consumer, a timed action or an agent's tool, in any of the six languages — so that service's access rules can admit yours by name.
- `references/build/component-client.md` — Call entities, workflows and agents through the component client — blocking or asynchronous, with typed refusals and timeouts — and query views through the view client.
- `references/build/topics.md` — Read views and consumers from a Kafka topic and publish to one — start positions, groups, contracts, a topic on another broker, parallel partitions, rebuilding by version, headers, ordering, and testing without a broker.
- `references/build/serialization.md` — How ankka encodes state, events, arguments and messages as JSON under a named manifest, what the JSON looks like in every language, and how to change a stored type without breaking a journal.
- `references/build/protocol-models.md` — Decide whether a design needs a protocol model, write one in Quint from the design's own words, search every order its steps can happen in, and turn each order that breaks a rule into a scenario and a test.

### Reference

- `references/reference/limitations.md` — What ankka does not do yet, stated plainly and grouped — the platform, networking and security, observability, components, and SDKs and releases — so you can plan around a gap before you reach it.
