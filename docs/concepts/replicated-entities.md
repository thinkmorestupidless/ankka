---
title: Replicated entities
description: An event sourced entity held at several installations and written at one, its home — followers, the replication set, the handover, forwarded writes, stale reads, conflicts, and the replication transport.
kind: concept
languages: [scala, java, kotlin, python, typescript, rust, go]
components: [event-sourced-entity, consumer, view]
related: [build/protocol-models.md, build/event-sourced-entities.md, concepts/consistency.md, build/consumers.md, build/views.md, reference/limitations.md]
---

# Replicated entities

A replicated entity is an event sourced entity held at several installations of one service and written
at exactly one of them at a time. Every installation that holds it has the same journal for it: the same
records, in the same order, under the same sequence numbers. Each installation answers queries from its
own copy, so a reader near any installation reads locally, and every write still goes through one place,
so the entity keeps the guarantee every event sourced entity has: one command at a time, each decided on
the state the last one left.

An installation is one place a service runs: its own cluster and its own database, such as a factory, a
dealership or a region. A service names the installations it may replicate with in its configuration,
and an entity is replicated only when its companion declares it. Key value entities and workflows are
not replicated; a descriptor that declares one replicated is refused when the service starts.

## The home

The home is the one installation that writes the entity. It runs every command, persisting and read-only
alike, exactly as an unreplicated entity does. The installation where an entity is first written becomes
its home, and the entity's journal records it there: the home is a fact in the entity's own history, not
a setting.

A command handler can ask which installation it runs at and whether that is the home:
`commandContext.installation` and `commandContext.isHome` in Scala, `self.context.installation` and
`self.context.is_home` in Python, `this.context.installation` and `this.context.isHome` in TypeScript,
`ctx.installation()` and `ctx.is_home()` in Rust. A command that may persist runs only at the home, so
`isHome` is false only in a query a follower answers.

## Followers

A follower is an installation that holds a copy of the entity and does not write it. It reads the home's
journal by position, record after record, and persists each record unchanged, so its copy is the home's
history and nothing else. A follower answers every query from its own copy.

A command that may persist and reaches a follower is forwarded to the home, and the home's answer comes
back to the caller as if the follower had handled it. The caller does not choose where to send a write:
it calls the installation it is near, and the entity's home handles it. A reply carries the metadata
entry `ankka.handled-at`, naming the installation that handled the command. A forwarded command is never
forwarded again: when the installation it was forwarded to is no longer the home, the caller is answered
`NotHome` and may send it again.

A read at a follower may be behind the home. With the runtime's own transport a follower looks for new
records every `ankka.replication.poll`, one second by default, so a query there answers what the home
had written up to about one poll before; a write the caller made through the follower is forwarded and
then mirrored back, and a query sent straight after it may not see it yet. A caller that must read its
own write reads at the home.

A forwarded write reaches the home as a call by the installation that forwarded it, never by the caller:
the caller's credential does not travel. Who acted travels beside it as the command's **attribution**,
the subject of the principal who made the original call through an endpoint (a person's subject, a
deploy token's `token:<id>`, a machine's client id). At the home the handler reads both from its command
context: Scala's `commandContext.attribution` and `commandContext.forwardedFrom`, Python's
`context.attribution` and `context.forwarded_from`, TypeScript's `context.attribution` and
`context.forwardedFrom`, Rust's `ctx.attribution()` and `ctx.forwarded_from()`. Each event the command
persists is recorded with both, so an event handler reads them from its event context at every
installation and after every restart, and a view or consumer reading the journal sees who acted and
where the write came from. A command that was not forwarded carries its attribution all the same, and no
forwarding installation. The home authorizes the forwarding installation, never the attribution, which is
recorded as it was given.

The home admits a forwarded write only from an installation it names itself, under
`ankka.replication.installations`. A write forwarded from any other is refused `Forbidden` before any
handler runs, naming both installations (`installation 'vienna' is not admitted at 'leipzig'`), and the
installation that forwarded it answers its caller with that refusal as it is, which is distinct from the
`Timeout` of a home that could not be reached.

An event handler can tell where each event it applies was written. Scala's `eventContext`, Python's
`self.event_context`, TypeScript's third `applyEvent` argument and Rust's `apply_at` carry the
installation that wrote the event, whether that is this installation, and the event's sequence number,
the same at every installation. An event written before the entity was replicated reads as written at its
home.

## The replication set

The replication set is the list of installations that hold the entity: its home and its followers. A new
entity's set is its home alone. A handler adds an installation with `replicateTo` and removes one with
`stopReplicatingTo`, beside any events it persists:

/// tab | Scala

<!-- include: modules/testkit/src/test/scala/com/thinkmorestupidless/ankka/testkit/replication/FleetComponents.scala#replication-set -->
```scala
/** Allots the vehicle to a dealership, whose installation holds it from now on. */
def replicateTo(installation: String): Effect[Receipt] =
  effects.replicateTo(installation).thenReply(receipt("replicate-to"))

/** The factory no longer needs it: its installation keeps what it holds and mirrors no more. */
def stopReplicatingTo(installation: String): Effect[Receipt] =
  effects.stopReplicatingTo(installation).thenReply(receipt("stop-replicating-to"))
```

///

/// tab | Java

<!-- include: modules/testkit-java/src/test/java/com/thinkmorestupidless/ankka/javasdk/testkit/kinds/Ledger.java#replicated-effects -->
```java
/** Allots the ledger to an installation, which holds it from now on. */
@Command("share")
public Effect<Done> share(String installation) {
  return effects().replicateTo(installation).thenDone();
}

/** The installation keeps what it holds and mirrors no more. */
@Command("unshare")
public Effect<Done> unshare(String installation) {
  return effects().stopReplicatingTo(installation).thenDone();
}

/** Persists one more event, and then the home is the installation named from now on. */
@Command("enter-and-hand-over")
public Effect<Done> enterAndHandOver(String installation) {
  return effects().persist(new Entered("handing over")).handOverTo(installation).thenDone();
}

/** Its home is the installation named from now on. */
@Command("hand-over")
public Effect<Done> handOver(String installation) {
  return effects().handOverTo(installation).thenDone();
}
```

///

/// tab | Kotlin

<!-- include: sdks/kotlin/samples/shopping-cart/src/test/kotlin/shoppingcart/kotlin/samples/Fleet.kt#replicate-to -->
```kotlin
@Command("create")
fun create(input: CreateVehicle): Effect<Receipt> = effects {
    var persisting = persist(VehicleEvent.Created(context().entityId()))
    for (installation in input.replicateTo) persisting = persisting.replicateTo(installation)
    persisting thenReply receipt("create")
}
```

///

/// tab | Python

<!-- include: sdks/python/tests/test_replicated.py#replicate-to -->
```python
return self.effects.persist(StepAdded("allotted")).replicate_to(target).stop_replicating_to("factory").then_reply(
    lambda _: target
)
```

///

/// tab | TypeScript

<!-- include: sdks/typescript/examples/shopping-cart/fleet.ts#replicate-to -->
```ts
return this.effects.persist({ type: "Allotted", dealer }).replicateTo(dealer).thenReply(() => done)
```

///

/// tab | Rust

<!-- include: sdks/rust/examples/shopping-cart/src/conformance.rs#replicate-to -->
```rust
fn replicate_to(_: &VehicleRecord, target: String, _: &Context) -> Effect<StepAdded, String> {
    effects::replicate_to(target.clone()).then_reply_value(target)
}
```

///

/// tab | Go

<!-- include: sdks/go/examples/shopping-cart/conformance/components.go#replicated-effects -->
```go
ankka.Command("hand-over", replicate(func(t string) ankka.PersistBuilder[VehicleRecord, StepAdded, string] {
	return vehicle[string]().HandOverTo(t)
})),
ankka.Command("replicate-to", replicate(func(t string) ankka.PersistBuilder[VehicleRecord, StepAdded, string] {
	return vehicle[string]().ReplicateTo(t)
})),
ankka.Command("stop-replicating-to", replicate(func(t string) ankka.PersistBuilder[VehicleRecord, StepAdded, string] {
	return vehicle[string]().StopReplicatingTo(t)
})),
```

///

An installation added to the set copies the whole history from the first record and is a follower once
it has caught up. An installation removed from the set is no longer written to and keeps the copy it has.
It answers no query from that copy: a query there is refused `NotHome`, naming the home, and a write
there is still forwarded. The home cannot remove itself; it hands the home over first. An installation a
handover is waiting on cannot be removed either, until the handover has ended. A name the service's
configuration does not list is refused `BadRequest`, and so is one command that adds and removes the same
installation, or asks for a handover and a change to the set at once.

## The handover

A handover makes another installation in the replication set the home. A handler asks for it with
`handOverTo(installation)`, persisting events of its own beside it or none:

/// tab | Scala

<!-- include: modules/testkit/src/test/scala/com/thinkmorestupidless/ankka/testkit/replication/FleetComponents.scala#hand-over -->
```scala
/** Ships the vehicle: its home is the dealership's installation from now on. */
def handOver(installation: String): Effect[Receipt] =
  effects.handOverTo(installation).thenReply(receipt("hand-over"))
```

///

/// tab | Java

<!-- include: modules/testkit-java/src/test/java/com/thinkmorestupidless/ankka/javasdk/testkit/kinds/Ledger.java#replicated-effects -->
```java
/** Allots the ledger to an installation, which holds it from now on. */
@Command("share")
public Effect<Done> share(String installation) {
  return effects().replicateTo(installation).thenDone();
}

/** The installation keeps what it holds and mirrors no more. */
@Command("unshare")
public Effect<Done> unshare(String installation) {
  return effects().stopReplicatingTo(installation).thenDone();
}

/** Persists one more event, and then the home is the installation named from now on. */
@Command("enter-and-hand-over")
public Effect<Done> enterAndHandOver(String installation) {
  return effects().persist(new Entered("handing over")).handOverTo(installation).thenDone();
}

/** Its home is the installation named from now on. */
@Command("hand-over")
public Effect<Done> handOver(String installation) {
  return effects().handOverTo(installation).thenDone();
}
```

///

/// tab | Kotlin

<!-- include: sdks/kotlin/samples/shopping-cart/src/test/kotlin/shoppingcart/kotlin/samples/Fleet.kt#replicated-effects -->
```kotlin
/** Ships the vehicle: its home is the dealership's installation from now on. */
@Command("hand-over")
fun handOver(installation: String): Effect<Receipt> = effects {
    handOverTo(installation) thenReply receipt("hand-over")
}

/** Allots the vehicle to a dealership, whose installation holds it from now on. */
@Command("replicate-to")
fun replicateTo(installation: String): Effect<Receipt> = effects {
    replicateTo(installation) thenReply receipt("replicate-to")
}

/** The factory no longer needs it: its installation keeps what it holds and mirrors no more. */
@Command("stop-replicating-to")
fun stopReplicatingTo(installation: String): Effect<Receipt> = effects {
    stopReplicatingTo(installation) thenReply receipt("stop-replicating-to")
}
```

///

/// tab | Python

<!-- include: sdks/python/tests/test_replicated.py#hand-over -->
```python
return self.effects.hand_over_to(target).then_reply(lambda _: target)
```

///

/// tab | TypeScript

<!-- include: sdks/typescript/examples/shopping-cart/fleet.ts#hand-over -->
```ts
return this.effects.handOverTo(installation).thenReply(() => done)
```

///

/// tab | Rust

<!-- include: sdks/rust/examples/shopping-cart/src/conformance.rs#hand-over -->
```rust
fn hand_over(_: &VehicleRecord, target: String, _: &Context) -> Effect<StepAdded, String> {
    effects::hand_over_to(target.clone()).then_reply_value(target)
}
```

///

/// tab | Go

<!-- include: sdks/go/examples/shopping-cart/conformance/components.go#replicated-effects -->
```go
ankka.Command("hand-over", replicate(func(t string) ankka.PersistBuilder[VehicleRecord, StepAdded, string] {
	return vehicle[string]().HandOverTo(t)
})),
ankka.Command("replicate-to", replicate(func(t string) ankka.PersistBuilder[VehicleRecord, StepAdded, string] {
	return vehicle[string]().ReplicateTo(t)
})),
ankka.Command("stop-replicating-to", replicate(func(t string) ankka.PersistBuilder[VehicleRecord, StepAdded, string] {
	return vehicle[string]().StopReplicatingTo(t)
})),
```

///

The old home records in the entity's journal that a handover is waiting, and answers the caller then. By
default it goes on handling writes while the new home catches up, and completes the handover at the first
moment the new home holds everything it has written: it records the new home, and from that record on it
writes nothing more. The new home becomes the home once its own copy holds that record, and every
installation reads the new home from the same record, so no two installations are ever the home at the
same position. A handover to an installation outside the set is refused; add it first. One handover waits
at a time.

With `ankka.replication.handover.hold-writes = on` the old home instead holds every write from the
moment the handover is recorded until it completes, and abandons the handover, recording that it did,
after `ankka.replication.handover.timeout`, thirty seconds by default. The writes it held are then
forwarded to the new home, or handled at the old home when the handover was abandoned. Holding gives the
new home a journal that stops growing while it catches up, at the price of writes waiting; the default
never makes a write wait, and completes as soon as the new home keeps up.

A caller that needs the handover complete waits for it. In Scala,
`componentClient.forEventSourcedEntity(id).awaitHandover(Vehicles, "vienna", 30.seconds)`, asked at the
old home, returns once its copy names `vienna` as the home, and throws `Unavailable` when the handover was
abandoned or never asked for, or `Timeout` when it is still waiting.

## What the handover is checked for

The handover is described by a [protocol model](../build/protocol-models.md) that ankka's build
searches, and the code the model stands for is marked so that a change to it fails the build until the
model has been read beside it. The model is one entity at three installations whose journals hold up to
six records, with every record between them free to arrive late, twice or never, and with writes,
handovers, changes to the replication set and abandoned handovers happening in any order. In every
state that model can reach:

- no two installations are the home at once;
- every installation's journal is the same history as far as it goes;
- every record was written by the installation that was the home at that point of the history;
- no history names a home outside its own replication set.

That result is complete for three installations and six records, and says nothing of more. The model
leaves out an installation that joins late and asks where the entity lives, a conflict between two
histories, and held writes. It describes the protocol and not the code: scenarios and suites of the
runtime's own tests hold the running code to each of the four. The model is
[`models/replication/handover.qnt`](https://github.com/thinkmorestupidless/ankka/blob/main/models/replication/handover.qnt).

## How a copy stands

Any copy answers how it stands. In Scala, `componentClient.forEventSourcedEntity(id).replication(Vehicles)`
answers a `ReplicationStatus` from that installation's own journal: the home, the replication set, a
handover waiting to complete, a conflict, and the position its history reaches. Comparing the position
at the home and at a follower says how far behind the follower is.

## Changes at every installation

Views and consumers at every installation read the local journal, which is the same everywhere, so a view
at a follower holds the rows the home's view holds, in the home's order, behind it by what the follower's
copy is behind.

A change is a local change at the installation that wrote it and a mirrored change everywhere else. A
consumer that publishes to a topic, and a graph consumer, are given only local changes by default, so
each change is published once across installations, by the installation that wrote it. One that should
publish at every installation declares `mirroredChanges`. A consumer that publishes nothing is given
every change at every installation. A change's context names the installation that wrote it and whether
that was here: `installation` and `localOrigin` in Scala and TypeScript, `installation` and
`local_origin` in Python, `written_at()` and `local_origin()` in Rust.

## Conflict

Creation is local: the first write at an installation where no other installation holds the entity
creates it there, with that installation as its home. Two installations that each create the same id
before either has heard of the other hold two histories. When they meet, the entity is in conflict at
both: writes are refused `Conflict`, naming the other installation, reads are answered from each copy,
and the status names the conflict. Choose the ids of a replicated entity so that this cannot happen,
for example a vehicle's identification number, which one factory issues.

## When the home cannot be reached

A follower that cannot reach the home goes on answering queries from what it holds. A write there is
refused `NotHome`, naming the home, rather than queued: nothing writes the entity until the home can be reached again. There is no forced takeover:
a home is handed over only by the home itself, so a partition leaves the entity unwritable rather than
written in two places. A write forwarded to a home that did not
answer in time is answered `Timeout`, saying the write may or may not have happened.

## The replication transport

The replication transport is what carries an entity's records, forwarded commands and positions between
installations. The runtime defines it as a seam, `ReplicationTransport`, and ships one implementation:
each installation reads the other installations' journals from their databases, named under
`ankka.replication.installations`, and reaches them for a forwarded command through their local
endpoints. It serves installations on one machine and tests. The replication transport between
installations on a network is `ankka-replication`, licensed separately, which a service gains by having it
on its classpath. A service that names other installations and has no transport for them is refused at
start, naming what is missing.

A transport beside the runtime's own is found through a `ReplicationTransportProvider` on the classpath,
whose `transport(system, config, settings, replicated)` is given the set of the service's replicated
components, empty when none is declared, so it serves and tails those and no others. It carries a
command's metadata unchanged, attribution included. To complete a handover it delivers the new home's
report to the local copy of the entity through `ReplicationPeer.reported(system, componentId, entityId,
from, position)`, which completes when the copy has it and fails for a component that is not replicated
here. An installation such a transport reaches needs no database, so it is named by name alone:
`ANKKA_INSTALLATIONS=leipzig,bratislava` names both, and a name that also has a database named for it is
one installation with that database. In a Scala test, `AnkkaTestKit.installations(names*).using(factory)`
runs every installation of the group over the transport the test supplies, with the group's databases,
restarts and stop as before; the switches that pause and block the runtime's own transport refuse on such
a group.

An existing entity becomes replicated with no migration: declare it replicated and name the
installations, and its history stays where it is, read as written at the installation that held it, which
is its home.
