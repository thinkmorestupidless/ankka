---
name: ankka-workflows
description: Write, change or test an ankka workflow (a durable multi-step process with commands, steps, transitions, pauses, timeouts, retries and compensation) or a timer and timed action (a named, database-backed call made later) in Scala, Java, Kotlin, Python, TypeScript, Go or Rust. Use when the task names a workflow, a step, stepEffects, transitionTo, thenPause, RecoverStrategy, a saga or compensation, a timer, a recurring timer, TimerScheduler, a timed action, a deadline such as "cancel after thirty minutes", waiting for a workflow's end (awaitEnd, thenAwaitEnd, await_end), or a workflow and a timer, consumer or second workflow that can change the same entity between its steps.
---

# ankka workflows and timers

A workflow is a durable process: an instance has an id, a state of your type and a current step, and
every transition is journalled before the next step runs, so a crash resumes at the step it reached. A
timer is a call the platform makes later, stored in the database under a name, retried until its handler
reports success. Both exist because a chain of calls from an endpoint dies with the request.

## Rules for workflows

1. **Commands decide and transition; steps do the work.** A command (called through the component
   client) sets state and starts or redirects the workflow: `effects.updateState(s).transitionTo(step)
   .thenReply(r)`. A step (run by the runtime, never called) does calls through `context.componentClient`
   and returns `stepEffects.updateState(s).thenTransitionTo(next)`, `.thenPause()`, `.thenEnd` or
   `.thenFail(message)`. Queries are read-only commands.
2. **Guard the start.** A command that transitions a running workflow redirects it. Check the state and
   refuse with `Conflict` when a second start is a mistake, so a double click cannot start two payments.
   Make the workflow id the id of the thing it processes (the order id) so a repeat addresses the same
   instance.
3. **Every step may run more than once.** A step that acted and crashed before its transition was
   journalled runs again. Make each call idempotent: pass the workflow id as the idempotency key to an
   external provider; call entities that refuse a duplicate.
4. **`thenFail` is a decision; a throw or a timeout is a fault.** Only faults get recovery. Recovery is
   declared in settings (`defaultStepTimeout` 30s, `stepTimeout(step, d)`, `defaultRecovery`,
   `stepRecovery(step, RecoverStrategy.maxRetries(n).failoverTo(step))`), because the runtime enforces
   it and a step cannot enforce it on itself.
5. **Retries default to zero.** Give a step retries only when running it again is harmless or the target
   refuses a duplicate. A step that exhausts its retries with no failover fails the workflow.
6. **A failover step takes no input.** Compensation reads what the workflow recorded in its state, so
   record what each step did (`updateState`) in the same transition, and keep the state to what the
   process needs, not copies of the entities it coordinates.
7. **Size timeouts to the slowest call.** A step calling an agent needs far more than 30 seconds; declare
   a step timeout to match and await the call with an explicit timeout
   (`ComponentClient.await(future, 90.seconds)`). `timeout` on the whole workflow is a ceiling from its
   start, after which it fails.
8. **Pausing is how a workflow waits.** `thenPause()` waits for a command to transition it;
   `thenPause(after, onTimeout)` gives up on its own. Use it for approvals and for deadlines that belong
   to this instance; use a timer for deadlines on things that are not workflows.
9. **The domain state does not say whether the engine is running.** A state that reads "consulting" looks
   the same in flight and failed an hour ago. In Scala every workflow answers the runtime's lifecycle
   query (`forWorkflow(id).lifecycle(Companion)`: `Running`, `Paused`, `Completed`, `Failed`, the pending
   step, retries, the failure reason). Handler names beginning `ankka:` are reserved.
11. **A caller that needs a workflow's result waits for its end; it does not poll.**
    `forWorkflow(id).awaitEnd(Companion, timeout)`, or `call(start).thenAwaitEnd(timeout).invoke(input)` to
    start and wait as one call (`await_end` / `then_await_end` in Python, `awaitEnd` / `thenAwaitEnd` in
    TypeScript, `await_end` / `invoke_then_await_end` in Rust). The timeout is required and the caller's.
    A failed or deleted workflow answers `WorkflowFailed` with the step and the reason in its details; a
    paused one has not ended. Serve a wait longer than the idle timeout as server-sent events
    (`EndpointClients.awaitEnd` in Scala). Wait from an endpoint or a step, not a consumer.
10. **Step names are wire names.** `step("deposit")(_.depositStep)`: renaming the method is safe; renaming
    the string breaks every instance in flight. A step with an input needs a `given Serializer` for it in
    the companion, declared before the step.

## Rules for timers

1. **A timer is at least once, and "nothing to do" is success.** The handler runs once, or again after
   a failure, possibly after the situation changed. Check current state through the component client and
   return `effects.done()` when the work no longer applies. Returning `effects.error` for stale work
   reschedules it with backoff (3s doubling to 30s) forever. This is the sharpest edge in the API.
2. **The name is the identity.** Scheduling again under one name replaces the schedule, so "extend the
   deadline" is one call. Build names from the subject (`expire-<orderId>`) so the code that confirms the
   order can `delete` the timer by name without having stored anything. Cancelling a missing timer is not
   an error.
3. **Pass an id, not the data.** A timer's argument is limited to 1024 bytes. The handler reads what it
   needs when it fires.
4. **Order the extensions.** `TimerRuntime` provides `timerScheduler` once started; add it before
   `HttpServer` so an endpoint can be handed the scheduler when it is built. Asking earlier throws.
5. **Timers live in the service's database.** They outlive restarts and redeploys, and the sweeper is a
   cluster singleton polling once a second, which bounds lateness. Two services must never share a
   database: each deletes timers whose component it does not recognise.
6. **Something run again and again is a recurring timer, not a handler that sets itself again.**
   `createRecurringTimer(name, delay, period, call)` (Python `schedule_recurring`, TypeScript
   `scheduleRecurring`, Rust `schedule_recurring`). Each next due is the previous due plus the period;
   due times missed during an outage fire once, not once each. Set it where the service starts: set again
   for the same handler and period it keeps its next due. A handler is told the due time it is run for
   (`dueTime`, `due_time`, `ctx.due()`), the same on a retry, which is the key to make a repeat harmless.
   A period is a length of time; for a time of day, work out the first delay.

## When another party can act between the steps

Before writing or changing a workflow or a timed action, ask whether anything else can change what it
reads while it runs. A workflow's steps run one at a time, so a workflow alone has no orders to search
and its test kit is enough. That stops being true when **all three** hold:

1. **Another party acts on the same thing**: a timer that cancels what the workflow is paying for, a
   consumer, an endpoint, a second workflow, another service, an external provider.
2. **A step relies on an answer an earlier step or command was given**: the order was placed, the seat
   was free, the balance was enough.
3. **Something can be late or repeated between them**: the timer fires at any moment, the step acts
   twice, a call timed out and still happened.

Then the workflow is one side of a protocol, and the rule it keeps with the other side ("a customer is
never charged for a cancelled order") is checked with a protocol model before the steps are written:
`references/build/protocol-models.md` has the procedure and this very case worked through. In the
model a step that calls out is two actions, it acts and its transition is recorded, and a timer is an
action that may happen at any moment; a model that writes either more strongly passes while the service
fails.

If the design already has a model of this protocol (a `.qnt` file beside it), read it before changing
the workflow or the timed action, and change the model first when the change adds a step, a state or a
party, or moves a check from one step to another. If the answer is no, say so in one line ("No
protocol: nothing else writes what these steps read") and write the workflow. Do not write a model for
a workflow that has no other party.

## Coordinating agents from a workflow

Sequential steps for dependent calls, one journalled transition each. `invokeAsync` for independent
agents, collected with one `await` per result, so the step takes as long as the slowest. A selector
agent with `MemoryProvider.none` for dynamic routing, with the workflow validating the names it returns.
All agents on one session, the workflow's id. Let a workflow finish before a test ends, or it keeps
consuming the scripted model and starves the next test.

## Rust differences

A workflow implements `Workflow`: `handlers()` (`WorkflowHandlers::new().command(..).query(..)`), `steps()`
(`Steps::new().step("reserve", Self::reserve)`, each `fn(&State, Input, &Context) -> StepEffect<State>`) and
optionally `settings()` (`WorkflowSettings::new().default_step_timeout(d).step_recovery("charge",
Recovery::retries(1).failover_to("compensate"))`). Commands use `workflow::update_state(s)
.transition_to("step").then_reply_value(r)`; steps `step_effects::update_state(s).then_transition_to(..)`,
`.then_pause_for(d, "step")`, `.then_end()`, or `step_effects::fail(CommandError::new(..))`. A step that
panics is retried and failed over; a step runs on an instance of the module of its own, so blocking on
`ctx.client()` there is fine. A timed action implements `TimedAction` with
`Actions::new().action(name, f)`; timers are `ctx.client().schedule(id, Duration::of_seconds(n), Component,
None, "name", input)` and `cancel(id)`. `WorkflowTestKit` and `TimedActionTestKit` run them natively.

## Java differences

A workflow extends `Workflow<S>` with `@ComponentId`. Commands are `@Command("start")` methods returning
`effects().updateState(s).transitionTo(Checkout::reserve).thenReply(r)`; steps are `@Step("reserve")`
methods, one parameter or none, returning `stepEffects().updateState(s).thenTransitionTo(Checkout::charge)`,
`.thenPause(d, Checkout::charge)` (that step at `d`), `.thenPause()`,
`.thenEnd()` or `.thenFail(msg)`. Steps are named by method reference, never by a lambda, and the
`@Step` string is the name the journal records. `settings()` returns `WorkflowSettings.builder()
.defaultStepTimeout(d).stepRecovery(Checkout::charge, RecoverStrategy.maxRetries(1)
.failoverTo(Checkout::compensate)).build()`. A step that throws is retried and failed over; a step blocks
on `context().componentClient()` freely, on a virtual thread. Callers use
`componentClient().forWorkflow(id).call(Checkout::start).invoke(input)` and wait with
`awaitEnd(Checkout.class, timeout)`. A timed action extends `TimedAction` with `@Action("remind")`
methods returning `effects().done()`; `timers().schedule(name, delay, Reminder::remind, input)`,
`cancel(name)` and `exists(name)` from an endpoint or a timed action's `context()`.
`WorkflowTestKit.of(Checkout.class)` (`call`, `timeOut()`, `state()`, `lifecycle()`, `failedStep()`) runs
a workflow with no runtime; `AnkkaTestKit`'s `timerRuns()` shows what fired.

## Kotlin differences

The Java classes, with `effects { }` and `stepEffects { }` blocks and the infix forms
`updateState(s) thenTransitionTo Checkout::ship` and `effects { updateState(s).transitionTo(Checkout::reserve)
.thenDone() }`. A step may be a `suspend fun`: it waits on `invokeSuspending()` holding no thread, and is
named through the Kotlin overloads (`stepRef(Checkout::charge)`, or the DSL's `transitionTo` and
`thenTransitionTo`), which hand the SDK what a Java method reference would. Stay on the step's own thread:
switching dispatcher loses the call's context. Test with `workflowTestKit(Checkout::class)`.

## Go differences

A workflow is `ankka.Workflow[S](id, empty, parts...)` with `ankka.WorkflowCommand(wire, f)` (`f` answers
`ankka.WorkflowEffect[S, R]`: `ankka.WorkflowUpdate[S, R](s).ThenTransitionTo("reserve",
input).ThenReplyValue(r)`), `ankka.Query`, and `ankka.Step(name, f)`, each `func(ctx, S, I)
(ankka.StepEffect[S], error)`: `ankka.StepUpdate(s).ThenTransitionTo(..)`,
`.ThenPause(ankka.PauseOptions{After: d, OnTimeout: "step"})`, `.ThenEnd()`, `.ThenFail(code, msg)`.
Settings are parts too: `ankka.StepTimeout(d)`, `ankka.StepRecovery(ankka.Recovery{MaxRetries: 1,
FailoverTo: "compensate"})`, `ankka.ForStep("charge", …)`, `ankka.WorkflowTimeout(d)`. A step that returns
an error or panics is retried and failed over; `ThenFail` ends the workflow. A step runs on a goroutine of
its own, and secrets and other services are a step's, never a command's. Wait for an end with
`ankka.AwaitEnd[R](ctx, workflowID, id, within)` or `ankka.SendAndAwait[R]`. A timed action is
`ankka.TimedAction(id, ankka.Action(wire, f))` answering `ankka.ActionDone()` or `ActionFail`; timers are
`ankka.Schedule(ctx, timerID, delay, ankka.TimerTarget{ComponentID, EntityID, Handler}, input)`,
`ankka.ScheduleRecurring` and `ankka.Cancel(ctx, timerID)`, and `ankka.TimerFrom(ctx)` says which timer
fired. `testkit.Workflow` (`Command`, `RunStep`, `RunUntilPause`, `Resume`) and `testkit.TimedAction` run
them in process.

## Testing

Scala workflows and timers are tested through `AnkkaTestKit`, because transitions, recovery, timeouts and
firing are the runtime's behaviour; register `TimerRuntime` with a short poll interval to keep timer
tests fast. Python and TypeScript have `WorkflowTestKit` and `TimedActionTestKit`, which run commands, steps and handlers
by hand with no sidecar. Assert on the lifecycle and the state, not on timing. Ask of every test whether
it could pass while the behaviour is broken (`references/build/testing.md`, "A test must be able to
fail"); a compensation test, for one, must make the step fail and then see what was released.

## Mistakes to check for

- Work done in a command handler instead of a step, or a step that a caller tries to invoke.
- A retry on a step that charges a card, or a failover step that expects an argument.
- A 30-second default step timeout on a step that calls a model.
- A timed action that errors when the order is already confirmed.
- A test that reads the domain state to decide the workflow is finished; read the lifecycle, or wait for
  the end.
- An `eventually` or a loop over the lifecycle where `awaitEnd` would do, or a second route a client polls
  for a result one request could have answered.
- A step that acts on what an earlier step read from an entity a timer, a consumer or another workflow
  can change in between, with no protocol model of the two and no line saying why none is needed.
- A change to a step or a timed action that a protocol model describes, made without opening the model.
- A wait for a workflow whose commands only update its state: it never ends, and every wait times out.

## Calling another service from a step

A step, a consumer, a timed action and an agent's tool call another service as this service through
their context's `services`; a workflow's command handler is refused, as for the secret store. See
`references/build/calling-services.md`.

## Reference files

Open the one a task needs; each is one topic and stands alone.

### Concepts

- `references/concepts/wire-names.md` — How ankka names components, handlers and stored types independently of your code's names, why those names are a versioning boundary, and which renames are safe in a running system.
- `references/concepts/consistency.md` — The guarantees ankka gives — strong consistency per entity, eventually consistent views, exactly-once and at-least-once delivery, ordering, timeouts and timers — and what each means for the code you write.

### Build

- `references/build/workflows.md` — Build a durable multi-step process in Scala, Java, Kotlin, Python, TypeScript, Rust or Go — commands, steps, transitions, pauses, timeouts, retries and compensation — that resumes where it stopped after a crash.
- `references/build/timers.md` — Schedule a call for later with a timed action, cancel or replace it by name, and handle retries — timers are stored in the database and outlive the process that set them.
- `references/build/secrets.md` — Keep a credential a person gives your service in its secret store — its own database, encrypted, or Google Secret Manager; never a journal or a view — read it back by name, and find every read afterwards.
- `references/build/object-storage.md` — Keep photos, documents and exports in a service's buckets — put, get, list, stat and delete by name, sign a URL a browser uploads or downloads with, give a public address, and run the same code with no object store.
- `references/build/multi-agent-orchestration.md` — Coordinate several agents from a workflow — sequentially, in parallel, or chosen dynamically by another agent — sharing one session, and test the coordination with a scripted model.
- `references/build/calling-services.md` — Call another service's routes as your own service — from an endpoint, a workflow step, a consumer, a timed action or an agent's tool, in any of the six languages — so that service's access rules can admit yours by name.
- `references/build/component-client.md` — Call entities, workflows and agents through the component client — blocking or asynchronous, with typed refusals and timeouts — and query views through the view client.
- `references/build/testing.md` — Test ankka components at two levels in every language, with unit test kits that run one component and nothing else, integration test kits that run the whole service against a real database, and scripted models.
- `references/build/protocol-models.md` — Decide whether a design needs a protocol model, write one in Quint from the design's own words, search every order its steps can happen in, and turn each order that breaks a rule into a scenario and a test.
