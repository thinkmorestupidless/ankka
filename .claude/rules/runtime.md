---
paths:
  - "modules/core/**"
  - "modules/sdk/**"
  - "modules/runtime/**"
  - "modules/http/**"
  - "modules/testkit/**"
  - "samples/**"
---

# The runtime: Pekko, entities, workflows and endpoints

## Endpoints receive `EndpointClients`, not a `ComponentClient`

`HttpServer.of` / `.at` take `EndpointClients => HttpEndpoint`, bundling `componentClient`
and `viewClient` — an endpoint that lists things needs the read side too. Registration is
an explicit lambda:

```scala
HttpServer.of(clients => ShoppingCartEndpoint(clients.componentClient))
```

The lambda cannot be shortened to `ShoppingCartEndpoint(_.componentClient)`: the
placeholder binds to the *inner* application, so that parses as passing a function where
a `ComponentClient` is expected. A bundle was chosen over an overload because two
factory shapes would break lambda parameter inference at every call site.

A handler's return value decides the response through `ToResponse`, which since feature 011
also carries headers: `Respond(body, status, headers)` wraps any body with a status and
headers of the handler's choosing, `Respond.redirect` is a 303 with a `Location`, `Html` is a
page and `Bytes` names its own content type. That is the whole of what a website (`ankka-cloud`)
needs from the module beyond a JSON API — `Set-Cookie` and `Location` — and it is deliberately
not a template engine, a session store or a cookie API: those belong to the application.

**A route's OpenAPI description is a scope, not a method on the route** (2026-11-18, feature 067).
Route builders answer `Unit` (they register as a side effect of the endpoint's constructor), so there
is no value to chain `.summary(…)` onto: `described(d) { routes }` records `d` for every route
declared inside it, nested scopes adding to the outer one, and Kotlin's `described({ … }) { }` and
the Java annotations end at the same `Description`. A description adds to what the types say and
never changes how a route answers; one that contradicts a type is a problem, not a merge.

**A hand-written codec in a companion needs a `ShapeOf` beside it** (2026-11-18). A type's shape is
derived from what `Codecs.make` writes, and a companion `JsonValueCodec` written by hand (a
status-word enum, as `ShapeOf`'s own example shows) writes something the derivation cannot see. A
route whose body or answer contains such a type still compiles (FR-037): it is marked
`x-ankka-incomplete`, quietly. The compile error comes only where a shape is asked for by name (an
explicit `ShapeOf.derived`, or `described(_.answers[A])` / `.body[A]`), and it names both fixes:
`given ShapeOf[A] = ShapeOf.derived` beside a codec that is `Codecs.make`, or
`ShapeOf.of(<JSON Schema>)` beside one written by hand. A route that is incomplete for no visible
reason is usually this.

**`ankka.document` is read before anything starts** (2026-11-18). `ServiceBuilder.start` checks it
first, before any check that needs the environment and before an actor system exists: endpoints are
built with no service, the document is written beside `ankka.document.out` and moved over it, and the
JVM ends. Nothing is bound, formed or connected, which is why `ankka openapi` needs no Docker; a
check moved above it would make the command need whatever that check needs.

## Every component but an entity and a view calls another service, through one client

`AnkkaService.services` is the one `HttpServiceClients`, made before the components (lazily — it reads
the certificate on first call) and handed to endpoints, workflow steps, consumers, timed actions and
agents (feature 025). An entity's and a view's contexts have no `services`; a workflow's is
`StepScope.stepsOnly`, as its secret store is. A Python or TypeScript process asks its sidecar with
`Client.Request` (protocol 1.8) — a module through its `request` import (1.10, `.claude/rules/wasm.md`) —
and `ClientLogic.request` makes the call with the same client, as the
handler the forwarded `ankka-caller` names — believed only when declared, so it can refuse an entity's
handler and a workflow's command handler. What every door shares is the client's, not the sidecar's:
`ServiceUnanswered` for no answer, `ankka.service-client.timeout` (`ANKKA_SERVICE_CLIENT_TIMEOUT`, a
platform setting), the header rule (`OutboundHeaders`, held to the proxy's list by
`OutboundHeadersSuite`) and a span per call (`Observability.calling`). `ScriptedService` (a stand-in on
loopback) and `ScriptedServices` (a unit double) are the test kit's; `AnkkaTestKit.start(…,
localServices = …)` sets `ankka.local-services` for one service rather than the whole JVM.

## A granted caller is admitted by a matcher, from a file the platform writes

Feature 040. `Callers.granted` admits a service of another project, or a registered machine
(`Caller.Machine`, from a token `MachineTokens` verifies against the control plane's keys), on a route or
gRPC method only while the project's grants name that caller on it. The grants are `Grants`, read by
`GrantsFile` from `grants.json` beside the project declarations and re-read on an interval; a service
without the file admits no granted caller. `Caller.Machine` is a new case of `Caller`, so a match over
`Caller` that was exhaustive is not any more. A topic of another project is `TopicAddress`
(`<project>/<name>`), carried to `KafkaConnection.qualified` as `<project>.<name>`; a project's own
broker and another project's topic together are refused at start (`ProjectionRuntime.crossProjectProblems`).

## Timers: one row each, and the sweeper changes only the row it read

A timer is a row of `ankka_timers` (feature 032). One that fires once has a finite `due_at`; a recurring
one has `due_at = 'infinity'`, its next run in `fire_at`, its period in `period_millis`, and the due a run
is for in `due_for`, which a handler is told (`TimedActionContext.dueTime`, `ankka.due`). `Cadence.next`
is the one place a next due is worked out — the due just run plus a period, or the first cadence point
still to come when that has passed — and `TimerStore` holds every statement. A recurring timer set again
for the same handler and period keeps its next due, in one upsert, so a service sets its timers at start.
A recurring timer whose handler this instance lacks is deferred, not dropped: an older version of the
service may hold the sweeper during a deploy that adds the handler. `TimerProbe` (testkit) is what a test
reads due times from.

## A wait for a workflow's end is a reserved method, a hold and a re-ask

Feature 048. `forWorkflow(id).awaitEnd(Companion, timeout)` and `call(cmd).thenAwaitEnd(timeout)` send an
`Invoke` of the reserved `ankka:await-end` (`WorkflowLifecycle.AwaitEnd`) whose payload is the millis the
caller has left. `WorkflowEngine` answers at once when the run has ended or is `deleted`, otherwise holds a
`Waiter` for at most half `ankka.ask-timeout` (`holdBound`, read by `WorkflowHost.behavior`) and answers
`NotYet`; every journalled end — `Ended`, `Failed` from all five sites, `Deleted` — answers every waiter in
the `thenRun` after the persist (`ended`, `answerWaiters`), and `PostStop` answers them `NotYet`.
`ShardingTransport.awaitEnd` loops on `NotYet` and on an unanswered ask until the caller's deadline, as one
`Client` span (`reserve`/`record`) counted once. Nothing about a wait is journalled. A failure records its
step (`Event.Failed(_, step)`, `WorkflowRecord.step`, `WorkflowSnapshot.failedStep`) and answers
`WorkflowFailed` with `details`; a completed state carries its manifest and content type as reply metadata
for the sidecar. `EndpointClients.awaitEnd` is the SSE form, its heartbeat `Heartbeat.interval`: the one
reader of `ankka.http.sse.heartbeat` (047's), which every SSE route's keep-alive and the sidecar's wait
stream also take, so the interval cannot differ between them.

## A replicated entity has one home, and its followers mirror the home's journal

Feature 051. An event sourced entity declared `replicated` is held at several installations and
written only at its **home**; every other installation in its **replication set** is a **follower**
whose journal is the home's, record for record: the same persistence id, the same sequence numbers,
the same bytes (`Mirrored(record)` is persisted unchanged; only a record from before replication, with
no `installation`, is stamped with its source). The platform's facts are journal records of their own
(`JournalRecord` kinds 3 home, 4 replication set, 5 handover, 6 handover abandoned, 7 conflict), so
the mode is always read from the copy's state (`CopyState`), never from actor memory, and a restart
loses nothing. `replication/HostReplication.scala` holds the mode, the gate, the forward, locate and
the conflict check for both hosts, in process and remote, so the two cannot disagree. Every answer
from the transport comes back to the actor through `pipeToSelf`; the follower's sequence check
(`Replicate(seq, …)` must be the next) is the whole ordering argument. `ReplicationTransport` is the
seam the private `ankka-replication` fills; the runtime's own, `DatabaseReplicationTransport`, reads
sibling journals from their databases. A service names `ankka.replication.installation` and at least
one other installation, or it does not replicate at all: an unreplicated service pays for nothing.

**Attribution is the metadata key `ankka-attribution`** (spec 057): stamped on a component call's
outgoing metadata from `Trace.Working` when an endpoint handler authenticated a principal, carried
unchanged by a forward, read by both event sourced hosts into `CommandContext` and onto each persisted
`JournalRecord` (`NON_ABSENT`), and never the credential. **A home admits a forward only from an
installation in its own `ankka.replication.installations`** (`HostReplication`, before any handler),
answering `Forbidden` naming both installations, which the forwarder returns unchanged.

## Traps

- **A codec reads `Keyring.current`, and its default is the last service installed** (2026-11-04,
  feature 042). The personal codec cannot be handed a keyring, so every place that encodes or decodes
  a service's values binds the service's own (`Keyring.binding`, `ServiceKeyring.binding(system)`):
  the entity hosts' adapters, the snapshot adapters, the projections' handlers, and the event
  handler, where a follower decodes a record it mirrors live (`Journaled.Mirrored`). Each missing
  binding was found only with two services in one JVM, where the default is the other one: a
  projection published its own events erased, and a follower read a replicated field as erased.
  A new place a serializer runs binds the keyring, or two kits in one JVM will disagree.
- **A key value write seals before it persists, or an outage times out instead of refusing**
  (2026-11-04, feature 042). The entity's state is encoded by Pekko's adapter after the command
  handler's effect is accepted; a keyring that could not be reached then failed the persist and the
  caller waited out the ask timeout. `KeyValueEntityHost` encodes the new state under the keyring
  while interpreting the effect (`sealRefusal`) and answers the refusal there, as the event sourced
  host does for its events.
- **A journal row is CBOR around the event's JSON** (2026-11-04). A test that reads `event_payload`
  as text to find a personal envelope finds the JSON inside binary framing; match the envelope
  (`\{"\$personal"[^{}]*\}`) rather than parsing the row as JSON.
- **A replicated entity's keys are its home's** (2026-11-04, feature 042, R17). A follower binds
  `RoutedKeyring`, which follows the home its journal has named so far and asks the home's keyring
  through `KeyringRelay`; its own keyring never makes a key for it. Without a relay on the classpath
  a follower's fetch is `Unavailable` and its recovery is retried, never read as erased.
- **An actor timer re-armed on recovery is not durable when nothing wakes the entity** (2026-10-23).
  A pause's deadline was journalled and `onRecovered` re-armed its timer, but sharding passivates an
  entity idle for `idle-entity.timeout` (120s) and a timer's message to self is not traffic: a workflow
  paused longer stopped with its timer and stayed paused until some other call reached it, found
  running a product's provisioning on kind. A pause with a deadline is now also a timer row,
  `PauseWake.timerName`, written by `PauseWakes` off the actor after the persist, one write after
  another; the sweeper calls the reserved `ankka:pause-wake` (`PauseWake.Method`) with the deadline,
  and the engine ends the pause only when it is still paused on that deadline. Leaving the pause any
  way removes the row (`syncWake`). `Ankka.host` adds a `TimerRuntime` to a service with a workflow
  that declared none, since only its sweeper runs the row. `WorkflowPauseWakeSuite` (testkit) runs at
  a one-second idle timeout and reads a side channel rather than the workflow: a query would start
  the stopped entity and hide the fault. A workflow hosted for a process or a module is a
  `remote.RemoteWorkflowDescriptor` in the registry, not a `WorkflowDescriptor`, though it runs on
  the same engine and writes the same row: `TimerRuntime.workflowsOf` names both (#255), or its row
  is retried as a timed action that does not exist and the pause never ends after passivation.
- **A pause's deadline and its wake row read one clock: the timer runtime's** (2026-11-10, #201).
  The engine set deadlines by `System.currentTimeMillis()` and wrote the row through a scheduler on
  `Clock.systemUTC()`, while the sweeper compared due times with the `TimerRuntime`'s clock, so a test
  could not move a pause and a `MovableClock` near the wall clock ended one by accident. `Ankka.host`
  passes the declared `TimerRuntime`'s clock (else `systemUTC`) to `WorkflowHost.behavior`, and the
  engine, `PauseWakes` and its `DatabaseTimerScheduler` all read it. The actor timer stays on real
  time as the backstop while awake; under a moved clock the row ends the pause, awake or not. A test
  of this starts its `MovableClock` years from the wall clock, or the old mix passes it. The workflow's
  own `timeout` (`startedAtMillis`, stamped in the fold) is still on the wall clock.
- **A recurring timer's `due_at` is `'infinity'` on purpose.** A runtime from before recurring timers
  selects `due_at <= now` and deletes by name after a run, so a finite `due_at` is fired once and deleted
  by the old sweeper — which during a rolling update is the one running, on the oldest pod. Never "tidy" it
  into a nullable column. One row per name is also what keeps a name to one timer while old and new
  instances both write it. `LegacyTimers` (testkit tests) is `v0.10.0`'s statements verbatim and
  `TimerUpgradeFeatures` holds the table to them; never update it to match `TimerStore`.
- **The sweeper changes only the row it read.** Every statement after a handler returns is matched on the
  due time it read, not the name alone: a handler that set its own timer again, cancelled it or replaced
  it rewrote that row first, and a delete by name deleted what the handler had just set — the only way to
  recur, before feature 032, removed its own next run, and no test had a handler that set its own timer.
- **A local database keeps the timers table its volume was created with.** On one from before recurring
  timers the new due query fails with SQLSTATE `42703`; the sweeper and the scheduler fall back to the
  previous release's statements (`TimerStore.legacy*`), so timers that fire once keep working and only a
  recurring timer is refused. Found by a run by hand: as first built, every timer stopped there.

- **A journal record's new field changes every record's bytes unless it is `@JsonInclude(NON_ABSENT)`.**
  `JournalRecord.installation` and `StateRecord`'s four replication fields carry it, and
  `JournalRecordCompatibilitySuite` reads `journal-record.txt` and `remote-state-record.txt`, pinned
  before the fields existed. Never regenerate those fixtures to make a change pass.
- **An installation alone is not replicating.** `ReplicationSettings.enabled` needs this installation
  and another; a command at a lone installation is told no installation. The conformance targets run
  at `a` beside a `b` no transport reaches for this reason.
- **A follower can mirror the home record (kind 3) before the set (kind 4).** Read on its own, that
  copy is `Outside` and stops pulling. A home with no set known reads as `Unknown` (locate again),
  and a copy that locate placed in the set follows the located home until its own journal says the
  same ("joining"), or a late joiner stops at the first old set that does not name it.
- **A command that only changes the set writes something.** Creation with `replicateTo` and no event
  wrote nothing until the "writes" test included `effect.replication`; the home and set records are
  written with the first record whatever it is.
- **The home is handed only to an installation in its replication set.** `handOverTo` elsewhere is
  `BadRequest`, before anything is written.
- **A rule checked when a handover is asked for must still hold when it is recorded** (2026-12-02,
  issue #311). "The target is in the replication set" was checked by `handOverTo` and not again, so a
  set change while the handover waited removed the target, which stopped mirroring but still reported
  its position; the home recorded it, the target never held the record, and every write at every
  installation was refused for good. A set change that removes the pending target is refused, and
  `HostReplication.confirms`, the one check both hosts record a handover through, reads the set
  again. Found by the model in `models/replication/handover.qnt`, not by a suite: every scenario
  changed the set or handed over, none did both.
- **A view at a follower is behind the home's by one poll at least.** The home's own view took about
  2.3s in the suite, so a bound on a follower's view is stated relative to the home's, never absolute.

- **The JDK's HTTP client sends a `GET` or a `HEAD` twice when its connection closes before any answer.**
  It reads the closed connection as an expired pooled one and retries an idempotent-by-name method once;
  no setting turns that off (`jdk.httpclient.disableRetryConnect` covers only a refused connection). A
  `POST`, `PUT`, `DELETE` or `PATCH` is sent once. `ServiceClientSuite` pins both counts, and the service
  client's documentation says it; "no retries" means none of ankka's.

- **`Sink.last`, not `Sink.head`, on r2dbc connection publishers.** `head` cancels
  upstream on the first element; cancelling mid-handover means the pool never gets the
  connection back, and a few queries drain it.
- **Do not tune `pekko.persistence.r2dbc.behind-current-time` down.** It guards against
  reading events whose commit timestamp is still in flight. Setting it to zero made a
  suite 15× *slower*, not faster.
- **Guard global timeouts on `startedAtMillis > 0`.** A workflow that has not started has
  no start time, and treating `0` as one makes `elapsed` the whole Unix epoch — firing
  the timeout instantly and failing the workflow before its first step runs.
- **Never touch `ActorContext` (including `ctx.log`, `ctx.system`) from a `Future`
  callback.** It is not thread-safe. Doing so in the timer sweeper made every reschedule
  throw, silently turning "retry with backoff" into "retry immediately, forever, with the
  attempt counter stuck at zero". Capture what async work needs while inside the actor.
- **SSE payloads must be JSON-encoded.** Raw text in a `data:` field loses a leading
  space to the protocol's own rules, and a newline inside a token splits the frame — both
  silent corruptions that only appear on text a model happened to generate.
- **Literal route segments outrank parameters.** Without explicit specificity ordering,
  `/chat/{session}` swallows `/chat/awkward` purely by declaration order.
- **A `CommandError` thrown from a workflow command handler left the caller unanswered** until it timed
  out: the engine replied only to returned effects. It is now answered as the refusal it is. An entity
  handler that throws still fails the command differently — prefer returning `effects.error`.
- **An extension looked up in a constructor breaks every suite that builds the class without a system.**
  `ViewQueries` read `Observability(system)` eagerly, and `ControlPlaneRoutesReferenceSuite` builds the
  endpoints with no actor system to list their routes, so it failed with a `NullPointerException` deep in
  `OrganizationEndpoint`. A lookup that is only needed when a query runs is a `lazy val`.
- **A key value deletion is a persisted state, never a row delete.** `Stored(empty, deleted = true)`
  at the next revision. Removing the row (`PekkoEffect.delete`) is what it did before: the plugin
  emits nothing for it, so no view's row was removed and no consumer's deletion handler ran, and
  after a restart the revision began again from one — an entity created again looked older than
  its own deletion. `KeyValueDeletionSuite` showed five of its eight cases failing on that code.
  A deleted record is never decoded: a remote host writes one with no payload.
- **`testkit` depends on `agent`,** so a suite that needs `EventSourcedTestKit`, `TestTransport` or
  `AnkkaTestKit` for an agent-module type lives in `testkit/src/test`. `EntityRouter` there routes real
  calls to real entity test kits by id, which is how client-side orderings are tested without a runtime.
- **Two sharded kinds may not share a component id.** Sharding keys by the id alone, so an agent and an
  autonomous agent both named `helper` would share one region; `ComponentRegistry` refuses it.
- **On SIGTERM every JVM shutdown hook runs at once, and Pekko's terminates the actor system.**
  A service's own hook calling `terminate()` raced Pekko's coordinated shutdown: a gRPC stream
  still inside the server's shutdown grace lost its materializer and ended `INTERNAL` instead of
  `UNAVAILABLE`, on some k3s runs and not others. Coordinated shutdown now *starts* stopping the
  extensions in its first phase and *waits* for them in its last (`AnkkaService.registerShutdown`;
  the stop runs once, whoever asks first), that phase's timeout raised to 20s in `reference.conf`;
  `ShutdownOrderSuite` (testkit) runs only coordinated shutdown and fails without it. **Do not make
  the first phase wait**: holding the cluster leave and shard handoff until every extension had
  stopped made `ExposureClusterSuite`'s rolling restart under load time out, every run.
- **The in-process event sourced host resurrected deleted state**, found by the conformance suite's
  `es.delete-then-fresh`: the fold applied the first event after a deletion marker onto the kept
  old value while the handler had been shown `emptyState`, so a deleted entity written to again
  answered with both lives' events. The fold now starts from `emptyState` after a deletion or an
  expiry. The remote host never had the bug: it drops the session and re-opens with no snapshot.
- **A Pekko stash is dropped when the actor stops**, and a remote entity waiting on its process is
  exactly the actor that stops mid-command in a hand-off: every stashed caller would time out with
  no answer. The remote hosts keep an explicit queue in the actor's state and answer it
  `Unavailable` from `PostStop`; the client service retries `Unavailable` briefly.
- **Sharding drops a call that reaches a leaving region after its shard's hand-off began.**
  `ShardRegion` on `HandOff` discards what it buffered for the shard "to avoid re-ordering" and logs
  `Dropping [n] buffered messages to shard [s] during hand off`; the caller gets no answer at all and
  times out at `ankka.ask-timeout`. It cost the sidecar's rolling-restart cases about one call in five
  hundred, on half the runs, JVM services being exposed exactly the same way. A query goes through
  `CallTransport.askQuery`, which `ShardingTransport` sends again every `ankka.query-resend-after` within
  the one ask timeout (`QueryResendSuite`); a command is never sent again, since a dropped command and a
  slow one look alike, and `docs/reference/limitations.md` says so. Retrying `Unavailable` longer does
  not help: nothing comes back to retry.
- **`snapshotWhen` sees the state *before* the event it is asked about**, and Pekko may snapshot at
  a sequence the host did not expect. `RemoteStateRecord` carries absolute positions and the
  predicate accepts the process's snapshot at its own sequence or the next one — which is why a
  process target's snapshot row sits at 3 *or* 4 where the in-process one sits at 3.
- **pekko-http's public WebSocket API can send two close codes.** A handler's stream completing closes
  1000 and failing closes 1011 "internal error"; nothing chooses another. "Going away", "too large",
  "unread" and "not text" go through `AnkkaSocketUpgrade`, the one file in `modules/http` that lives in
  pekko's `impl.engine.ws` package to reach `private[http]` frame-level upgrade. It uses five internal
  names and rewrites only the close frame ankka's side sends; `SocketSuite` (testkit) asserts every code
  on the wire, so a pekko-http upgrade that breaks it is red. Keep the internals in that file.
- **pekko-http ends a connection idle for sixty seconds, upgraded or not.** A socket nobody writes to is
  cut off after a minute on a laptop, gateway or no gateway, unless it is pinged. The shim builds pekko's
  message stack itself, so the keep-alive is the `WebSocketSettings` handed to it — setting it on the
  server binding does nothing — and a keep-alive not shorter than the idle timeout fails startup.
- **A count per "not yet" grows with the wait.** The engine counts a waiter `handled` once, when it is
  answered with the end, never when it is told `NotYet`; the transport counts `unanswered` once, at the
  caller's deadline, never per ask. `awaiting.feature`'s topology scenario waits across a hold and goes red
  when either is counted per ask.
- **An old instance is known by its words.** A runtime from before waiting answers `ankka:await-end` as an
  unknown handler; `ShardingTransport.fromBeforeAwaiting` matches `WorkflowEngine.noHandler`'s text, and
  `AwaitTransportSuite` holds the two together. Rewording that message without the matcher makes a wait
  across a rolling update hang for its whole timeout.
- **pekko writes `infinite` for an idle timeout Scala's `Duration` cannot parse.** `Heartbeat.interval`
  reads the idle timeout as pekko does; `Duration(config.getString(...))` threw `NumberFormatException` on it.
- **A span begun and held open is lost.** The recorder skips a slot still in flight and reuses it once
  enough newer spans exist, so a socket's span is recorded whole when it closes (`Recorder.reserve` and
  `record`), and while it is open its handler's calls sit in a trace whose root is not there yet.
- **The pool must replace a dead connection before a caller sees it** (feature 041, R18): after a
  failover every pooled connection to the old primary is dead, and the plugin's defaults hand one to the
  next caller. `validation-query = "SELECT 1"` and `acquire-retry = 20` on the connection factory, and
  `TCP_KEEPALIVE` from `DatabaseTls`.
- **`HistoryLines` records the database's line at start, before any projection publishes**, and a
  database without the table keeps random message ids rather than failing the start. On the platform the
  line is the cluster `ANKKA_DB_HOST` names (`ankka-db-rw`), since naming it on the pod would roll every
  service on upgrade; a switched service is given `ANKKA_DB_LINE`.
- **`statement_timeout` bounds each fetch of a portal, not the stream.** A row stream fetched
  `ankka.view.fetch-size` rows at a time is one `Execute` per fetch, so a long export runs past the
  timeout — and a reader that stops reading holds the cursor with nothing to end it. `Database.stream`
  adds `backpressureTimeout` at the same timeout and fails `Database.NotRead`; `DatabaseStreamSuite`
  holds both halves.
- **Pekko's eager `++` pulls one element early from its next part.** A bounded stage placed *ahead* of a
  concatenation lets that element past its bound; `KeyedBuffer` is therefore a watch's last stage, passing
  the rows now through with backpressure and going live at the caught-up marker. Found when an unread
  bound of ten gave eleven rows.
- **A `BroadcastHub` attaches a consumer asynchronously.** Anything that must hear every event from a
  moment on registers synchronously instead (`ViewListener`'s callback set); the gap is exactly where a
  watch reads its rows now.
- **pekko-http learns that a reader of server-sent events left only when it next writes.** The SSE
  heartbeat (`ankka.http.sse.heartbeat`, or half the idle timeout when sooner) is what ends a quiet
  watch whose page closed; a test reading a watch over SSE closes its own socket and runs a short
  heartbeat. The JDK's HTTP client does not close the connection when its body stream is closed.
- **A `given` in a test suite is a lazy val bound to the first actor system.** After
  `kit.restartService` a `given Materializer = Materializer(kit.service.system)` is the dead system's;
  `inline given` re-evaluates. A watch on a peer runs on the peer's own materializer, or restarting the
  first instance kills it.

- **An S3 put streams with its declared length, and an empty one has no publisher** (2026-10-19,
  feature 055). `S3Bucket.put` wraps the stream in `BodyPublishers.fromPublisher(ofInputStream(…),
  length)` so the request carries a `Content-Length`, signed `UNSIGNED-PAYLOAD`, which Garage accepts
  (`S3BucketSuite`'s first three cases, R3); hashing the payload would read the stream twice. The JDK
  refuses `fromPublisher` with a length of zero, so an empty object is `noBody()`. A stream that ends
  before its length is `shortBody` and nothing is kept.
- **A response body read as an `InputStream` holds its connection until it is read to the end or
  closed.** A 404 or a refusal from the store is closed or read (at most 4096 bytes, for the detail)
  before the client answers; a `StoredObject` handed to the caller holds the connection until the
  caller closes it, which is why it is `AutoCloseable` and the getBytes form uses `Using`.
- **The directory store's URLs need the port the service bound, which may be `0` until it starts.**
  `Ankka` gives the store an address function that reads the started service's `boundAddresses`
  when a URL is made, never at build time; a service that serves no HTTP is answered `Unavailable`
  naming it. The runtime serves `/_ankka/storage` only for its own directory store; otherwise the
  path is 404 unless a process declared it (`sidecar.md`).
- **An erasure notice heard before the handler's singleton has started waits for it** (2026-11-05,
  feature 042). Only the instance holding `ErasureHandlerHost`'s singleton runs the handler; before
  it starts anywhere every instance would answer "no handler", and the first completion would
  record no run. An instance not holding it asks the singleton's proxy first, which keeps the ask
  until it is up (at most 30s). `ErasureHandlerHostSuite` holds a notice across the cluster's join.
- **Never decode a stored value inside an r2dbc row mapper** (2026-11-05, feature 042). The mapper
  runs on the Postgres driver's event loop, which every connection in the JVM shares, one loop per
  core. Decoding a personal field there can fetch a key, and the fetch blocks for up to
  `fetch-timeout`. While it waits, every database on that loop stalls, the keyring server's own
  included, and that is how a fetch came to wait on itself for exactly 10s. It struck only when rows
  arrived before the stream asked for them: 5 of 242 fetches in a full `controlPlane/test`, and more
  often on 4-core CI. Map a row to its payload; decode with `ServiceKeyring.decoding(system)`, which
  also binds the service's keyring, something the event loop never saw. `KeyringClient` now refuses
  a fetch on a non-blocking thread at once, naming the cause (`KeyringClientSuite`,
  `ServiceKeyringSuite`).
