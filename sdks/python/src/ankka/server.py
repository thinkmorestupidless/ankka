"""The gRPC server the sidecar dials: discovery, one conversation per loaded instance, forwarded
HTTP requests. Bound to loopback only.

Per stream, one asyncio task owns the instance's state and handles messages strictly in order,
so one command runs at a time and replies never reorder. When the stream ends — the sidecar
passivated the instance, or went away — the state is released. The two cannot be told apart at
that moment (research item 4), and both mean the same thing here.
"""

from __future__ import annotations

import asyncio
import json
import logging
import os
import traceback
from collections.abc import AsyncIterator
from types import MappingProxyType
from typing import Any

import grpc
import grpc.aio

from ankka._proto.ankka.protocol.v1 import (
    agent_pb2,
    agent_pb2_grpc,
    consumer_pb2,
    consumer_pb2_grpc,
    discovery_pb2,
    discovery_pb2_grpc,
    endpoint_pb2,
    erasure_pb2_grpc,
    endpoint_pb2_grpc,
    event_sourced_pb2,
    event_sourced_pb2_grpc,
    key_value_pb2,
    key_value_pb2_grpc,
    mcp_pb2,
    mcp_pb2_grpc,
    payload_pb2,
    timed_action_pb2,
    timed_action_pb2_grpc,
    view_pb2,
    view_pb2_grpc,
    workflow_pb2,
    workflow_pb2_grpc,
)
from ankka import contract, keyring, start_from
from ankka.erasure import ErasureServicer
from ankka.personal import PERSONAL_SINCE
from ankka.agent import Agent
from ankka.autonomous import AutonomousAgent, Malformed
from ankka.client import CommandError, ComponentClient, SidecarRows
from ankka.effects import keyed_view as keyed_effects
from ankka.client_keys import ClientKeys
from ankka.mcp_endpoint import MCP_SINCE, RouteRefused, answer_of
from ankka.secrets import Secrets
from ankka.storage import STORAGE_ENDPOINT_ID, STORAGE_SINCE, Buckets, DirectoryBuckets, from_environment, storage_endpoint
from ankka.services import Services
from ankka.context import Caller, CommandContext, EventContext, Gateway, LocalCaller, MachineCaller, Metadata, Principal, RequestContext, ServiceCaller
from ankka.effects.event_sourced import HandOver, SetChange
from ankka.codec import default_codec_for
from ankka.effects import consumer as consumer_effects
from ankka.effects import timed_action as timed_effects
from ankka.effects import view as view_effects
from ankka.effects.common import Fail, NoReply, Reply, retention_to_pb
from ankka.effects.workflow import End, Pause, StepFail, StepRef, TransitionTo
from ankka.endpoint import HttpProblem, Socket, SocketClosed, SseEvent
from ankka.event_sourced_entity import EventSourcedEntity
from ankka.key_value_entity import KeyValueEntity
from ankka.service import PROTOCOL_VERSION, Registry
from ankka.standing import WORKFLOW_SOURCE_PROTOCOL, Standing
from ankka.view import DECLARED_QUERY_PROTOCOL, declares_queries, declares_watched
from ankka.views import VIEW_STREAMS_PROTOCOL
from ankka.workflow import Workflow

log = logging.getLogger("ankka")

# What a sidecar told this process through ReportError, for a service that wants to show it.
PROBLEMS: list[str] = []


def _failure(command_id: int, message: str, code: Any = payload_pb2.INTERNAL) -> payload_pb2.Failure:
    return payload_pb2.Failure(command_id=command_id, error=payload_pb2.Error(message=message, code=code))


class DiscoveryServicer(discovery_pb2_grpc.DiscoveryServicer):
    def __init__(
        self,
        registry: Registry,
        storage: Buckets | None = None,
        on_personal: Any = None,
    ) -> None:
        self.registry = registry
        self.storage = storage
        # Called once a runtime that hands out subject keys has discovered a service that needs them.
        self.on_personal = on_personal

    async def Discover(self, request: discovery_pb2.SidecarInfo, context: Any) -> discovery_pb2.Spec:
        log.info("sidecar %s (protocol %s) discovering", request.runtime_version, request.protocol_version)
        refusal = (
            self.refusal(request.protocol_version)
            or socket_refusal(self.registry, request.protocol_version)
            or grants_refusal(self.registry, request.protocol_version)
            or replication_refusal(self.registry, request.protocol_version)
            or mcp_refusal(self.registry, request.protocol_version)
            or personal_refusal(self.registry, request.protocol_version)
        )
        if refusal is not None:
            log.error(refusal)
            PROBLEMS.append(refusal)
            await context.abort(grpc.StatusCode.FAILED_PRECONDITION, refusal)
        # Discovered, by a sidecar that may be new: one that stopped before it handed on a notice
        # hands it never again, and this process may not yet have seen the old notice stream end.
        # Every key held is forgotten, so an erased subject is asked for again and reads as erased.
        keyring.current().drop_all()
        spec = self.registry.spec()
        if isinstance(self.storage, DirectoryBuckets):
            # The directory store's signed URLs and public addresses point at the sidecar's port,
            # under /_ankka/storage: this process answers them there. A sidecar before 1.21 refuses
            # that prefix, so it is told nothing, and the URLs go unanswered.
            if start_from.older_than(request.protocol_version, STORAGE_SINCE):
                log.warning(
                    "the sidecar speaks protocol %s, and serves no directory store's URLs before 1.21: "
                    "the URLs this process signs will not be answered",
                    request.protocol_version,
                )
            else:
                spec.endpoints.append(storage_endpoint())
        if self.on_personal is not None and self.registry.personal_components():
            self.on_personal()
        return spec

    def refusal(self, sidecar_protocol: str) -> str | None:
        """A sidecar older than 1.7 would ignore where a topic source starts and its version: a
        consumer declared ``latest`` would read everything, and a raised version would rebuild nothing.
        One older than 1.13 would not know a view's declared queries, which would be missing at their
        first asking. One older than 1.14 would ignore a contract, a broker, parallel partitions and a
        publication's contract: a service checked against nothing, reading the wrong broker. Refused,
        naming what declares them, rather than served wrong. One older than 1.16 would not read a
        workflow as a source, and a view or consumer that did would be handed nothing. One older than
        1.17 would not know a watched query."""
        if start_from.older_than(sidecar_protocol, WORKFLOW_SOURCE_PROTOCOL):
            reading = [
                cls.__name__
                for cls in (
                    *self.registry.views.values(),
                    *self.registry.keyed_views.values(),
                    *self.registry.consumers.values(),
                )
                if reads_workflow(cls)
            ]
            if reading:
                return (
                    f"{', '.join(reading)} read a workflow, which the sidecar does not know: it speaks protocol "
                    f"{sidecar_protocol}, and this SDK {PROTOCOL_VERSION}. Run a sidecar speaking 1.16 or later."
                )
        if start_from.older_than(sidecar_protocol, VIEW_STREAMS_PROTOCOL):
            watching = [
                cls.__name__
                for cls in (*self.registry.views.values(), *self.registry.keyed_views.values())
                if declares_watched(cls)
            ]
            if watching:
                return (
                    f"{', '.join(watching)} declare a watched query, which the sidecar does not know: it speaks "
                    f"protocol {sidecar_protocol}, and this SDK {PROTOCOL_VERSION}. "
                    "Run a sidecar speaking 1.17 or later."
                )
        if start_from.older_than(sidecar_protocol, contract.CONTRACT_PROTOCOL):
            stating = [
                cls.__name__
                for cls in (*self.registry.views.values(), *self.registry.consumers.values())
                if contract.declares_any(cls)
            ]
            if stating:
                return (
                    f"{', '.join(stating)} declare a contract, a broker, parallel partitions or a publication, which "
                    f"the sidecar ignores: it speaks protocol {sidecar_protocol}, and this SDK {PROTOCOL_VERSION}. "
                    "Run a sidecar speaking 1.14 or later."
                )
        if start_from.older_than(sidecar_protocol, DECLARED_QUERY_PROTOCOL):
            asking = [cls.__name__ for cls in self.registry.views.values() if declares_queries(cls)]
            # A keyed view, and a version on a view that reads an entity, are 1.13's too: an older
            # sidecar would refuse the one and misread the other.
            asking += [cls.__name__ for cls in self.registry.keyed_views.values()]
            asking += [
                cls.__name__
                for cls in self.registry.views.values()
                if cls.version is not None and cls.source is not None and cls.__name__ not in asking
            ]
            if asking:
                return (
                    f"{', '.join(asking)} declare queries, keyed sources or a version over an entity, which the "
                    f"sidecar does not know: it speaks protocol {sidecar_protocol}, and this SDK {PROTOCOL_VERSION}. "
                    "Run a sidecar speaking 1.13 or later."
                )
        if not start_from.older_than_start_positions(sidecar_protocol):
            return None
        declaring = [
            cls.__name__
            for cls in (*self.registry.views.values(), *self.registry.consumers.values())
            if start_from.declares_any(cls)
        ]
        if not declaring:
            return None
        return (
            f"{', '.join(declaring)} declare where a topic source starts or its version, which the sidecar "
            f"ignores: it speaks protocol {sidecar_protocol}, and this SDK {PROTOCOL_VERSION}. Run a sidecar "
            "speaking 1.7 or later."
        )

    async def ReportError(self, request: discovery_pb2.Problem, context: Any) -> payload_pb2.Empty:
        log.error("the sidecar refused this service:\n%s", request.message)
        PROBLEMS.append(request.message)
        return payload_pb2.Empty()


class EventSourcedServicer(event_sourced_pb2_grpc.EventSourcedServicer):
    def __init__(self, registry: Registry, client: ComponentClient) -> None:
        self.registry = registry
        self.client = client

    async def Handle(
        self, request_iterator: AsyncIterator[event_sourced_pb2.EventSourcedIn], context: Any
    ) -> AsyncIterator[event_sourced_pb2.EventSourcedOut]:
        entity: EventSourcedEntity[Any, Any] | None = None
        state: Any = None
        sequence = 0
        entity_id = ""
        # This installation, for a replicated entity (1.19): None on a service that names none.
        here: str | None = None
        # The entity's home as its records have named it so far (FR-032): Init.home, then each folded
        # event's installation, then Command.home. Its personal fields' keys are that installation's.
        home: str | None = None

        def keys_at() -> str:
            return "" if home is None or home == here else home

        async for message in request_iterator:
            kind = message.WhichOneof("message")
            if kind == "init":
                here = message.init.installation or None
                home = message.init.home or None
            elif kind == "event" and message.event.installation:
                # A record from before replication names no installation, and reads as written at the home.
                home = message.event.installation
            elif kind == "command" and message.command.home:
                home = message.command.home
            # A command's input is its caller's, sealed with this installation's keys; a snapshot and
            # an event are the record's, sealed with its home's.
            with keyring.at_home("" if kind == "command" else keys_at()):
                unopened = await _opened(message)
            if unopened is not None:
                if kind == "command":
                    yield event_sourced_pb2.EventSourcedOut(failure=_refused(message.command.id, unopened))
                    continue
                # A recovery the keyring cannot serve ends here, never with a field read as erased.
                yield event_sourced_pb2.EventSourcedOut(failure=_refused(0, unopened))
                return
            if kind == "init":
                cls = self.registry.entities.get(message.init.component_id)
                if cls is None:
                    yield event_sourced_pb2.EventSourcedOut(
                        failure=_failure(0, f"unknown component {message.init.component_id!r}", payload_pb2.NOT_FOUND)
                    )
                    return
                entity = cls()
                entity_id = message.init.entity_id
                entity._bind(entity_id)
                if message.init.HasField("snapshot"):
                    with keyring.at_home(keys_at()):
                        state = cls.state_codec.decode(message.init.snapshot.payload.data)
                    sequence = message.init.snapshot.sequence
                else:
                    state = entity.empty_state()
                    sequence = 0
            elif kind == "event":
                assert entity is not None
                written = message.event.installation or here
                with keyring.at_home(keys_at()):
                    event = type(entity).event_codec.decode(message.event.payload.data)
                state = entity._apply(
                    state,
                    event,
                    EventContext(
                        written,
                        written == here,
                        message.event.sequence,
                        message.event.attribution or None,
                        message.event.forwarded_from or None,
                    ),
                )
                sequence = message.event.sequence
            elif kind == "command":
                assert entity is not None
                cmd = message.command
                spec = type(entity).handlers().get(cmd.name)
                if spec is None:
                    yield event_sourced_pb2.EventSourcedOut(
                        failure=_failure(cmd.id, f"no handler {cmd.name!r} on {type(entity).component_id!r}", payload_pb2.NOT_FOUND)
                    )
                    continue
                metadata = Metadata.from_pb(cmd.metadata)
                ctx = CommandContext(
                    entity_id=entity_id,
                    component_id=type(entity).component_id,
                    metadata=metadata,
                    sequence_number=sequence,
                    client=self.client.with_metadata(metadata),
                    installation=cmd.installation or None,
                    is_home=cmd.at_home,
                    attribution=cmd.attribution or None,
                    forwarded_from=cmd.forwarded_from or None,
                )
                try:
                    effect = await entity._run(spec, state, cmd.payload.data, ctx)
                except Exception as e:
                    log.warning("%s/%s %s raised: %s", type(entity).component_id, entity_id, cmd.name, e)
                    log.debug("%s", traceback.format_exc())
                    yield event_sourced_pb2.EventSourcedOut(failure=_failure(cmd.id, str(e) or type(e).__name__))
                    continue
                codec = type(entity).event_codec
                # Fold locally so the reply can be computed from the post-events state, and so this
                # instance's state stays in step with what the sidecar journals.
                new_state = state
                if not isinstance(effect.outcome, Fail):
                    for i, ev in enumerate(effect.events, start=1):
                        new_state = entity._apply(
                            new_state,
                            ev,
                            EventContext(here, True, sequence + i, ctx.attribution, ctx.forwarded_from),
                        )
                reply = event_sourced_pb2.EventSourcedOut.Reply(command_id=cmd.id)
                if not isinstance(effect.outcome, Fail):
                    with keyring.at_home(keys_at()):
                        unsealable = await _sealable(effect.events, new_state if cmd.snapshot_requested else None)
                    if unsealable is not None:
                        # Nothing is written: the reply is the refusal, and the state stays.
                        reply.outcome.error.CopyFrom(unsealable)
                        yield event_sourced_pb2.EventSourcedOut(reply=reply)
                        continue
                if effect.replication is not None and not isinstance(effect.outcome, Fail):
                    reply.replication.CopyFrom(replication_to_pb(effect.replication))
                if isinstance(effect.outcome, Fail):
                    reply.outcome.error.CopyFrom(effect.outcome.error.to_pb())
                elif isinstance(effect.outcome, NoReply):
                    reply.outcome.no_reply.SetInParent()
                    with keyring.at_home(keys_at()):
                        reply.events.extend(
                            payload_pb2.Payload(content_type=codec.content_type, manifest=codec.manifest, data=codec.encode(ev))
                            for ev in effect.events
                        )
                else:
                    assert isinstance(effect.outcome, Reply)
                    try:
                        value = effect.outcome.compute(new_state)
                        # A reply's personal fields are sealed as the entity's records are: with its
                        # home's keys, so an erasure at the home reaches them too (#214).
                        with keyring.at_home(keys_at()):
                            unsealable = await _sealable([value], None)
                            if unsealable is not None:
                                reply.outcome.error.CopyFrom(unsealable)
                                yield event_sourced_pb2.EventSourcedOut(reply=reply)
                                continue
                            encoded = spec.reply_codec.encode(value)
                    except Exception as e:
                        yield event_sourced_pb2.EventSourcedOut(failure=_failure(cmd.id, f"computing the reply failed: {e}"))
                        continue
                    reply.outcome.reply.payload.CopyFrom(
                        payload_pb2.Payload(content_type=spec.reply_codec.content_type, manifest=spec.reply_codec.manifest, data=encoded)
                    )
                    reply.outcome.reply.metadata.CopyFrom(effect.outcome.metadata.to_pb())
                    with keyring.at_home(keys_at()):
                        reply.events.extend(
                            payload_pb2.Payload(content_type=codec.content_type, manifest=codec.manifest, data=codec.encode(ev))
                            for ev in effect.events
                        )
                retention = retention_to_pb(effect.retention) if not isinstance(effect.outcome, Fail) else None
                if retention is not None:
                    reply.retention.CopyFrom(retention)
                if cmd.snapshot_requested and not isinstance(effect.outcome, Fail):
                    sc = type(entity).state_codec
                    with keyring.at_home(keys_at()):
                        data = sc.encode(new_state)
                    reply.snapshot.CopyFrom(payload_pb2.Payload(content_type=sc.content_type, manifest=sc.manifest, data=data))
                if not isinstance(effect.outcome, Fail):
                    state = new_state
                    sequence += len(effect.events)
                yield event_sourced_pb2.EventSourcedOut(reply=reply)
        # The stream ended: passivation or the sidecar went away. Either way the state is released.
        entity = None
        state = None


def _payload_of(codec: Any, value: Any) -> payload_pb2.Payload:
    return payload_pb2.Payload(content_type=codec.content_type, manifest=codec.manifest, data=codec.encode(value))


def _step_ref(ref: StepRef) -> workflow_pb2.StepRef:
    pb = workflow_pb2.StepRef(step=ref.step)
    if ref.input is not None:
        pb.input.CopyFrom(_payload_of(default_codec_for(type(ref.input)), ref.input))
    return pb


class KeyValueServicer(key_value_pb2_grpc.KeyValueServicer):
    def __init__(self, registry: Registry, client: ComponentClient) -> None:
        self.registry = registry
        self.client = client

    async def Handle(
        self, request_iterator: AsyncIterator[key_value_pb2.KeyValueIn], context: Any
    ) -> AsyncIterator[key_value_pb2.KeyValueOut]:
        entity: KeyValueEntity[Any] | None = None
        state: Any = None
        entity_id = ""
        async for message in request_iterator:
            kind = message.WhichOneof("message")
            unopened = await _opened(message)
            if unopened is not None:
                if kind == "command":
                    yield key_value_pb2.KeyValueOut(failure=_refused(message.command.id, unopened))
                    continue
                yield key_value_pb2.KeyValueOut(failure=_refused(0, unopened))
                return
            if kind == "init":
                cls = self.registry.key_values.get(message.init.component_id)
                if cls is None:
                    yield key_value_pb2.KeyValueOut(failure=_failure(0, f"unknown component {message.init.component_id!r}", payload_pb2.NOT_FOUND))
                    return
                entity = cls()
                entity_id = message.init.entity_id
                entity._bind(entity_id)
                state = cls.state_codec.decode(message.init.state.data) if message.init.HasField("state") else entity.empty_state()
            elif kind == "command":
                assert entity is not None
                cmd = message.command
                spec = type(entity).handlers().get(cmd.name)
                if spec is None:
                    yield key_value_pb2.KeyValueOut(failure=_failure(cmd.id, f"no handler {cmd.name!r}", payload_pb2.NOT_FOUND))
                    continue
                metadata = Metadata.from_pb(cmd.metadata)
                ctx = CommandContext(entity_id, type(entity).component_id, metadata, 0, self.client.with_metadata(metadata))
                try:
                    effect = await entity._run(spec, state, cmd.payload.data, ctx)
                except Exception as e:
                    log.warning("%s/%s %s raised: %s", type(entity).component_id, entity_id, cmd.name, e)
                    yield key_value_pb2.KeyValueOut(failure=_failure(cmd.id, str(e) or type(e).__name__))
                    continue
                reply = key_value_pb2.KeyValueOut.Reply(command_id=cmd.id)
                new_state = state if effect.new_state is None else effect.new_state
                if isinstance(effect.outcome, Fail):
                    reply.outcome.error.CopyFrom(effect.outcome.error.to_pb())
                    yield key_value_pb2.KeyValueOut(reply=reply)
                    continue
                unsealable = await _sealable(effect.new_state)
                if unsealable is not None:
                    reply.outcome.error.CopyFrom(unsealable)
                    yield key_value_pb2.KeyValueOut(reply=reply)
                    continue
                if effect.new_state is not None:
                    reply.new_state.CopyFrom(_payload_of(type(entity).state_codec, effect.new_state))
                retention = retention_to_pb(effect.retention)
                if retention is not None:
                    reply.retention.CopyFrom(retention)
                if isinstance(effect.outcome, NoReply):
                    reply.outcome.no_reply.SetInParent()
                else:
                    assert isinstance(effect.outcome, Reply)
                    try:
                        value = effect.outcome.compute(new_state)
                        reply.outcome.reply.payload.CopyFrom(_payload_of(spec.reply_codec, value))
                        reply.outcome.reply.metadata.CopyFrom(effect.outcome.metadata.to_pb())
                    except Exception as e:
                        yield key_value_pb2.KeyValueOut(failure=_failure(cmd.id, f"computing the reply failed: {e}"))
                        continue
                state = new_state
                yield key_value_pb2.KeyValueOut(reply=reply)


class _WorkflowStream:
    """One loaded workflow instance: its state, and the step running for it, if any. A command
    arriving while a step runs is answered from the state before the step; the step's new state
    applies when it replies, as the sidecar's engine journals it."""

    def __init__(self, workflow: Workflow[Any], state: Any, client: ComponentClient, storage: Buckets | None = None) -> None:
        self.workflow = workflow
        self.state = state
        self.client = client
        self.storage = storage
        if storage is not None:
            workflow.storage = storage
        self.step_task: asyncio.Task[None] | None = None

    async def command(self, cmd: workflow_pb2.WorkflowIn.Command) -> workflow_pb2.WorkflowOut:
        workflow = self.workflow
        spec = type(workflow).handlers().get(cmd.name)
        if spec is None:
            return workflow_pb2.WorkflowOut(failure=_failure(cmd.id, f"no handler {cmd.name!r}", payload_pb2.NOT_FOUND))
        metadata = Metadata.from_pb(cmd.metadata)
        ctx = CommandContext(workflow.entity_id, type(workflow).component_id, metadata, 0, self.client.with_metadata(metadata))
        try:
            effect = await workflow._run(spec, self.state, cmd.payload.data, ctx)
        except Exception as e:
            log.warning("%s/%s %s raised: %s", type(workflow).component_id, workflow.entity_id, cmd.name, e)
            return workflow_pb2.WorkflowOut(failure=_failure(cmd.id, str(e) or type(e).__name__))
        reply = workflow_pb2.WorkflowOut.Reply(command_id=cmd.id)
        new_state = self.state if effect.new_state is None else effect.new_state
        if isinstance(effect.outcome, Fail):
            reply.outcome.error.CopyFrom(effect.outcome.error.to_pb())
            return workflow_pb2.WorkflowOut(reply=reply)
        unsealable = await _sealable(effect.new_state, effect.transition)
        if unsealable is not None:
            reply.outcome.error.CopyFrom(unsealable)
            return workflow_pb2.WorkflowOut(reply=reply)
        if effect.new_state is not None:
            reply.new_state.CopyFrom(_payload_of(type(workflow).state_codec, effect.new_state))
        if effect.transition is not None:
            reply.transition.CopyFrom(_step_ref(effect.transition))
        if isinstance(effect.outcome, NoReply):
            reply.outcome.no_reply.SetInParent()
        else:
            assert isinstance(effect.outcome, Reply)
            value = effect.outcome.compute(new_state)
            reply.outcome.reply.payload.CopyFrom(_payload_of(spec.reply_codec, value))
            reply.outcome.reply.metadata.CopyFrom(effect.outcome.metadata.to_pb())
        self.state = new_state
        return workflow_pb2.WorkflowOut(reply=reply)

    async def step(self, run: workflow_pb2.WorkflowIn.RunStep) -> workflow_pb2.WorkflowOut:
        # A fresh instance per step, as the sidecar's engine does: the step runs while commands
        # keep arriving on the stream's instance, and the two must not share a context slot.
        workflow = type(self.workflow)()
        workflow._bind(self.workflow.entity_id)
        if self.storage is not None:
            workflow.storage = self.storage
        step_spec = type(workflow).steps().get(run.step)
        if step_spec is None:
            return workflow_pb2.WorkflowOut(failure=_failure(run.id, f"no step {run.step!r}", payload_pb2.NOT_FOUND))
        # What the sidecar says about this step: its trace, and the step as the caller of whatever it
        # calls. Carried on the step's calls as a command's is; a sidecar before 1.3 sends none.
        metadata = Metadata.from_pb(run.metadata) if run.HasField("metadata") else Metadata()
        ctx = CommandContext(workflow.entity_id, type(workflow).component_id, metadata, 0, self.client.with_metadata(metadata))
        try:
            step_effect = await workflow._run_step(step_spec, self.state, run.input.data if run.HasField("input") else None, ctx)
        except Exception as e:
            log.warning("%s/%s step %s raised: %s", type(workflow).component_id, workflow.entity_id, run.step, e)
            return workflow_pb2.WorkflowOut(failure=_failure(run.id, str(e) or type(e).__name__))
        unsealable = await _sealable(step_effect)
        if unsealable is not None:
            # Thrown, not failed: the engine applies the step's recovery to a fault.
            return workflow_pb2.WorkflowOut(failure=_refused(run.id, unsealable))
        step_reply = workflow_pb2.WorkflowOut.StepReply(command_id=run.id)
        if step_effect.new_state is not None:
            step_reply.new_state.CopyFrom(_payload_of(type(workflow).state_codec, step_effect.new_state))
            self.state = step_effect.new_state
        nxt = step_effect.next
        if isinstance(nxt, TransitionTo):
            step_reply.next.transition_to.CopyFrom(_step_ref(nxt.ref))
        elif isinstance(nxt, Pause):
            step_reply.next.pause.SetInParent()
            if nxt.after is not None:
                step_reply.next.pause.after_millis = int(nxt.after.total_seconds() * 1000)
            if nxt.on_timeout is not None:
                step_reply.next.pause.on_timeout.CopyFrom(_step_ref(nxt.on_timeout))
        elif isinstance(nxt, StepFail):
            step_reply.next.fail.CopyFrom(nxt.error.to_pb())
        else:
            assert isinstance(nxt, End)
            step_reply.next.end.SetInParent()
        return workflow_pb2.WorkflowOut(step_reply=step_reply)


class WorkflowServicer(workflow_pb2_grpc.WorkflowServicer):
    def __init__(self, registry: Registry, client: ComponentClient, storage: Buckets | None = None) -> None:
        self.registry = registry
        self.client = client
        self.storage = storage

    async def Handle(
        self, request_iterator: AsyncIterator[workflow_pb2.WorkflowIn], context: Any
    ) -> AsyncIterator[workflow_pb2.WorkflowOut]:
        # Replies leave through one queue: commands are answered inline by the reader, steps by
        # their own task, so a command arriving mid-step is not stuck behind it.
        out: asyncio.Queue[workflow_pb2.WorkflowOut | None] = asyncio.Queue()
        stream: _WorkflowStream | None = None

        async def run_step(s: _WorkflowStream, run: workflow_pb2.WorkflowIn.RunStep) -> None:
            await out.put(await s.step(run))
            s.step_task = None

        async def read() -> None:
            nonlocal stream
            try:
                async for message in request_iterator:
                    kind = message.WhichOneof("message")
                    unopened = await _opened(message)
                    if unopened is not None:
                        which = message.command.id if kind == "command" else message.run_step.id if kind == "run_step" else 0
                        await out.put(workflow_pb2.WorkflowOut(failure=_refused(which, unopened)))
                        if kind == "init":
                            return
                        continue
                    if kind == "init":
                        cls = self.registry.workflows.get(message.init.component_id)
                        if cls is None:
                            await out.put(workflow_pb2.WorkflowOut(failure=_failure(0, f"unknown component {message.init.component_id!r}", payload_pb2.NOT_FOUND)))
                            return
                        workflow = cls()
                        workflow._bind(message.init.entity_id)
                        state = cls.state_codec.decode(message.init.state.data) if message.init.HasField("state") else workflow.empty_state()
                        stream = _WorkflowStream(workflow, state, self.client, self.storage)
                    elif kind == "command":
                        assert stream is not None
                        await out.put(await stream.command(message.command))
                    elif kind == "run_step":
                        assert stream is not None
                        if stream.step_task is not None and not stream.step_task.done():
                            await out.put(workflow_pb2.WorkflowOut(failure=_failure(message.run_step.id, "a step is already running", payload_pb2.INTERNAL)))
                            continue
                        stream.step_task = asyncio.create_task(run_step(stream, message.run_step))
            finally:
                if stream is not None and stream.step_task is not None:
                    stream.step_task.cancel()
                await out.put(None)

        reader = asyncio.create_task(read())
        try:
            while True:
                message = await out.get()
                if message is None:
                    return
                yield message
        finally:
            reader.cancel()


class ViewServicer(view_pb2_grpc.ViewServicer):
    def __init__(self, registry: Registry, client: ComponentClient | None = None) -> None:
        self.registry = registry
        # A plain view reads nothing; a keyed view reads its own rows through the sidecar.
        self.client = client or ComponentClient()

    async def Handle(self, request: view_pb2.ViewRequest, context: Any) -> view_pb2.ViewEffect:
        if request.HasField("source_id"):
            return await self._keyed(request, context)
        cls = self.registry.views.get(request.component_id)
        if cls is None:
            await context.abort(grpc.StatusCode.NOT_FOUND, f"unknown view {request.component_id!r}")
        assert cls is not None
        await _ready_or_abort(context, await _opened(request))
        view = cls()
        effect = await view._handle(
            None if request.deleted else request.event.data,
            request.row.data if request.HasField("row") else None,
            Metadata.from_pb(request.metadata),
            Standing.from_pb(request.standing) if request.HasField("standing") else None,
        )
        await _ready_or_abort(context, await _sealable(effect))
        if isinstance(effect, view_effects.UpdateRow):
            return view_pb2.ViewEffect(update_row=_payload_of(cls.row_codec, effect.row))
        if isinstance(effect, view_effects.DeleteRow):
            return view_pb2.ViewEffect(delete_row=payload_pb2.Empty())
        return view_pb2.ViewEffect(ignore=payload_pb2.Empty())

    async def _keyed(self, request: view_pb2.ViewRequest, context: Any) -> view_pb2.ViewEffect:
        """A keyed view's change, sent with the component it came from: answered with the rows to
        write and delete by key, in the order the handler named them."""
        cls = self.registry.keyed_views.get(request.component_id)
        if cls is None:
            await context.abort(grpc.StatusCode.NOT_FOUND, f"unknown keyed view {request.component_id!r}")
        assert cls is not None
        await _ready_or_abort(context, await _opened(request))
        metadata = Metadata.from_pb(request.metadata)
        reader = SidecarRows(self.client.with_metadata(metadata).views)
        effect = await cls()._handle(
            request.source_id,
            None if request.deleted else request.event.data,
            metadata,
            reader,
            Standing.from_pb(request.standing) if request.HasField("standing") else None,
        )
        await _ready_or_abort(context, await _sealable(effect))
        changes = [
            view_pb2.RowChange(key=c.key, upsert=_payload_of(cls.row_codec, c.row))
            if isinstance(c, keyed_effects.Upsert)
            else view_pb2.RowChange(key=c.key, delete=payload_pb2.Empty())
            for c in effect.changes
        ]
        return view_pb2.ViewEffect(rows=view_pb2.RowChanges(changes=changes))


class ConsumerServicer(consumer_pb2_grpc.ConsumerServicer):
    def __init__(self, registry: Registry, client: ComponentClient, storage: Buckets | None = None) -> None:
        self.registry = registry
        self.client = client
        self.storage = storage

    async def Handle(self, request: consumer_pb2.ConsumerRequest, context: Any) -> consumer_pb2.ConsumerEffect:
        cls = self.registry.consumers.get(request.component_id)
        if cls is None:
            await context.abort(grpc.StatusCode.NOT_FOUND, f"unknown consumer {request.component_id!r}")
        assert cls is not None
        await _ready_or_abort(context, await _opened(request))
        metadata = Metadata.from_pb(request.metadata)
        consumer = cls(self.client.with_metadata(metadata))
        if self.storage is not None:
            consumer.storage = self.storage
        effect = await consumer._handle(
            None if request.deleted else request.message.data,
            metadata,
            Standing.from_pb(request.standing) if request.HasField("standing") else None,
        )
        await _ready_or_abort(context, await _sealable(effect))
        refusal = several_refusal(effect, metadata)
        if refusal is not None:
            # Failed, not answered: a runtime that does not know `produce_all` would read it as no
            # effect and record the change as handled with nothing published.
            await context.abort(grpc.StatusCode.FAILED_PRECONDITION, refusal)
        return consumer_effect_pb(effect, cls.out_codec)


async def _ready_or_abort(context: Any, refused: payload_pb2.Error | None) -> None:
    """A change whose personal fields cannot be opened or sealed fails, to be delivered again."""
    if refused is not None:
        status = grpc.StatusCode.UNAVAILABLE if refused.code == payload_pb2.UNAVAILABLE else grpc.StatusCode.FAILED_PRECONDITION
        await context.abort(status, refused.message)


def reads_workflow(cls: Any) -> bool:
    """Whether a view, keyed view or consumer declares a workflow as a source."""
    component = cls.to_component()
    if component.HasField("view"):
        sources = [component.view.source, *component.view.sources] if component.view.HasField("source") else list(
            component.view.sources
        )
    else:
        sources = [component.consumer.source]
    return any(s.HasField("component") and s.component.kind == discovery_pb2.WORKFLOW for s in sources)


REPLICATION_SINCE = (1, 19)
"""The protocol version whose runtimes replicate an entity across installations."""


def replication_refusal(registry: Registry, sidecar_protocol: str) -> str | None:
    """A runtime before 1.19 would host a replicated entity at one installation and say nothing:
    refused, naming the version, rather than served as something it is not."""
    if not start_from.older_than(sidecar_protocol, REPLICATION_SINCE):
        return None
    replicated = [cls.__name__ for cls in registry.entities.values() if cls.replicated]
    if not replicated:
        return None
    return (
        f"{', '.join(replicated)} declare replication, which needs protocol 1.19: the sidecar speaks protocol "
        f"{sidecar_protocol}, and this SDK {PROTOCOL_VERSION}. Run a sidecar speaking 1.19 or later."
    )


def mcp_refusal(registry: Registry, sidecar_protocol: str) -> str | None:
    """A runtime before 1.20 would read an MCP endpoint as nothing and serve no tool: refused,
    naming the version, rather than started without the endpoint."""
    if not start_from.older_than(sidecar_protocol, MCP_SINCE) or not registry.mcp_endpoints:
        return None
    paths = ", ".join(cls.path for cls in registry.mcp_endpoints.values())
    return (
        f"MCP endpoint {paths} needs protocol 1.20: the sidecar speaks protocol {sidecar_protocol}, and this SDK "
        f"{PROTOCOL_VERSION}. Run a sidecar speaking 1.20 or later."
    )


def personal_refusal(registry: Registry, sidecar_protocol: str) -> str | None:
    """A runtime before 1.23 hands a process no subject keys and runs no erasure handler: a service
    with a personal field or a handler is refused, naming the version, rather than started to fail
    at its first write or never erase what the handler keeps."""
    if not start_from.older_than(sidecar_protocol, PERSONAL_SINCE):
        return None
    naming = registry.personal_components()
    if registry.erasure_handler is not None:
        naming.append("the erasure handler")
    if not naming:
        return None
    return (
        f"personal fields need protocol 1.23 ({', '.join(naming)}): the sidecar speaks protocol "
        f"{sidecar_protocol}, and this SDK {PROTOCOL_VERSION}. Run a sidecar speaking 1.23 or later."
    )


async def _opened(message: Any) -> payload_pb2.Error | None:
    """Fetches the key of every sealed envelope a request carries, before any codec reads it; the
    refusal when the keyring cannot answer."""
    try:
        await keyring.current().prefetch_message(message)
    except CommandError as refused:
        return refused.error.to_pb()
    return None


async def _sealable(*values: Any) -> payload_pb2.Error | None:
    """Fetches the key of every data subject a value about to be written names, before any codec
    seals it; the refusal for an erased subject, or when the keyring cannot answer."""
    try:
        await keyring.current().prefetch_values(values)
    except CommandError as refused:
        return refused.error.to_pb()
    return None


def _refused(command_id: int, error: payload_pb2.Error) -> payload_pb2.Failure:
    return payload_pb2.Failure(command_id=command_id, error=error)


def replication_to_pb(change: Any) -> event_sourced_pb2.ReplicationChange:
    """A handler's handover or change to the replication set, as the reply carries it."""
    if isinstance(change, HandOver):
        return event_sourced_pb2.ReplicationChange(hand_over_to=change.to)
    assert isinstance(change, SetChange)
    return event_sourced_pb2.ReplicationChange(
        set=event_sourced_pb2.ReplicationChange.SetChange(add=sorted(change.add), remove=sorted(change.remove))
    )


SOCKETS_SINCE = (1, 9)
"""The protocol version whose runtimes serve socket routes."""


def socket_refusal(registry: Registry, runtime_protocol: str) -> str | None:
    """Why this service cannot be declared to a runtime speaking ``runtime_protocol``, or None. A
    runtime before 1.9 does not know a socket route, and would serve it as a plain GET."""
    routes = [
        f"{cls.endpoint_id()}.{spec.id}" for cls in registry.endpoints.values() for spec in cls.routes().values() if spec.socket
    ]
    if not routes:
        return None
    try:
        major, minor = (int(part) for part in runtime_protocol.split(".")[:2])
    except ValueError:
        major, minor = 0, 0
    if (major, minor) >= SOCKETS_SINCE:
        return None
    return f"this runtime speaks protocol {runtime_protocol or 'unknown'}; a socket route needs 1.9 ({', '.join(routes)})"


GRANTS_SINCE = (1, 15)
"""The protocol version whose runtimes admit granted callers."""


def grants_refusal(registry: Registry, runtime_protocol: str) -> str | None:
    """Why this service cannot be declared to a runtime speaking ``runtime_protocol``, or None. A
    runtime before 1.15 does not know ``Callers.granted``, and would admit nobody by it."""
    endpoints = [
        cls.endpoint_id()
        for cls in registry.endpoints.values()
        if any(
            acl is not None and any(m.kind == "granted" for m in acl.callers)
            for acl in [getattr(cls, "acl", None), *(spec.acl for spec in cls.routes().values())]
        )
    ]
    # Another project's topic is 1.15's too: an older runtime would read it as this project's.
    endpoints += [
        cls.__name__
        for cls in (*registry.views.values(), *registry.consumers.values())
        if contract.declares_cross_project(cls)
    ]
    if not endpoints:
        return None
    try:
        major, minor = (int(part) for part in runtime_protocol.split(".")[:2])
    except ValueError:
        major, minor = 0, 0
    if (major, minor) >= GRANTS_SINCE:
        return None
    return (
        f"this runtime speaks protocol {runtime_protocol or 'unknown'}; granted callers and another "
        "project's topics need 1.15 "
        f"({', '.join(endpoints)})"
    )


SEVERAL_SINCE = (1, 3)
"""The protocol version whose runtimes accept several messages for one change, and a record key."""


def _protocol_of(metadata: Metadata) -> tuple[int, int] | None:
    declared = metadata.protocol
    if declared is None:
        return None
    try:
        major, minor = declared.split(".")[:2]
        return int(major), int(minor)
    except ValueError:
        return None


def _needs_several(effect: consumer_effects.ConsumerEffect) -> bool:
    """Whether the reply has to be `produce_all`: more than one message, or one under a key."""
    if not isinstance(effect, consumer_effects.ProduceAll):
        return False
    return len(effect.messages) > 1 or any(m.key is not None for m in effect.messages)


def several_refusal(effect: consumer_effects.ConsumerEffect, metadata: Metadata) -> str | None:
    """Why this effect cannot be answered to the runtime that sent the request, or None. The
    runtime says what it speaks in the request's ``ankka.protocol``; one that says nothing is 1.2
    or earlier."""
    if not _needs_several(effect):
        return None
    speaks = _protocol_of(metadata)
    if speaks is not None and speaks >= SEVERAL_SINCE:
        return None
    declared = metadata.protocol if speaks is not None else "1.2 or earlier"
    return f"this runtime speaks protocol {declared}; several messages or a record key need 1.3"


def consumer_effect_pb(effect: consumer_effects.ConsumerEffect, out_codec: Any) -> consumer_pb2.ConsumerEffect:
    """A consumer's effect as the wire carries it. One message with no key is `produce`, as it has
    always been; no messages is `done`; anything else is `produce_all`."""
    if isinstance(effect, consumer_effects.ProduceAll):
        if not effect.messages:
            return consumer_pb2.ConsumerEffect(done=payload_pb2.Empty())
        assert out_codec is not None
        if not _needs_several(effect):
            only = effect.messages[0]
            return consumer_pb2.ConsumerEffect(
                produce=consumer_pb2.ConsumerEffect.Produce(payload=_payload_of(out_codec, only.payload), metadata=only.metadata.to_pb())
            )
        return consumer_pb2.ConsumerEffect(
            produce_all=consumer_pb2.ConsumerEffect.ProduceAll(
                messages=[
                    consumer_pb2.ConsumerEffect.Message(payload=_payload_of(out_codec, m.payload), metadata=m.metadata.to_pb(), key=m.key)
                    for m in effect.messages
                ]
            )
        )
    if isinstance(effect, consumer_effects.Produce):
        assert out_codec is not None
        return consumer_pb2.ConsumerEffect(
            produce=consumer_pb2.ConsumerEffect.Produce(payload=_payload_of(out_codec, effect.payload), metadata=effect.metadata.to_pb())
        )
    if isinstance(effect, consumer_effects.Done):
        return consumer_pb2.ConsumerEffect(done=payload_pb2.Empty())
    return consumer_pb2.ConsumerEffect(ignore=payload_pb2.Empty())


class TimedActionServicer(timed_action_pb2_grpc.TimedActionServicer):
    def __init__(self, registry: Registry, client: ComponentClient, storage: Buckets | None = None) -> None:
        self.registry = registry
        self.client = client
        self.storage = storage

    async def Invoke(self, request: timed_action_pb2.TimedActionRequest, context: Any) -> timed_action_pb2.TimedActionEffect:
        cls = self.registry.timed_actions.get(request.component_id)
        spec = cls.handlers().get(request.name) if cls else None
        if cls is None or spec is None:
            await context.abort(grpc.StatusCode.NOT_FOUND, f"unknown timed action {request.component_id}/{request.name}")
        assert cls is not None and spec is not None
        unopened = await _opened(request)
        if unopened is not None:
            return timed_action_pb2.TimedActionEffect(fail=unopened)
        metadata = Metadata.from_pb(request.metadata)
        action = cls(self.client.with_metadata(metadata))
        if self.storage is not None:
            action.storage = self.storage
        try:
            effect = await action._run(spec, request.payload.data, metadata)
        except Exception as e:
            return timed_action_pb2.TimedActionEffect(fail=payload_pb2.Error(message=str(e) or type(e).__name__, code=payload_pb2.INTERNAL))
        if isinstance(effect, timed_effects.Failed):
            return timed_action_pb2.TimedActionEffect(fail=effect.error.to_pb())
        return timed_action_pb2.TimedActionEffect(done=payload_pb2.Empty())


class AgentServicer(agent_pb2_grpc.AgentServicer):
    """The three things the sidecar's loop asks a process for: a plan, a tool's result, a
    guardrail's verdict. The loop, the model and the memory are the sidecar's."""

    def __init__(self, registry: Registry, client: ComponentClient, storage: Buckets | None = None) -> None:
        self.registry = registry
        self.client = client
        self.storage = storage

    def _agent(self, component_id: str, session_id: str, metadata: Metadata | None = None) -> Agent | AutonomousAgent | None:
        cls: type[Agent] | type[AutonomousAgent] | None = self.registry.agents.get(component_id) or self.registry.autonomous.get(component_id)
        if cls is None:
            return None
        scoped = self.client.with_metadata(metadata) if metadata is not None else self.client
        agent = cls(scoped)
        if self.storage is not None:
            agent.storage = self.storage
        return agent

    async def Plan(self, request: agent_pb2.PlanRequest, context: Any) -> agent_pb2.PlanReply:
        metadata = Metadata.from_pb(request.metadata)
        agent = self._agent(request.component_id, request.session_id, metadata)
        spec = type(agent).handlers().get(request.name) if isinstance(agent, Agent) else None
        if agent is None or spec is None:
            return agent_pb2.PlanReply(failure=_failure(0, f"unknown agent handler {request.component_id}/{request.name}", payload_pb2.NOT_FOUND))
        assert isinstance(agent, Agent)
        try:
            effect = await agent._plan(spec, request.payload.data, request.session_id, metadata)
        except Exception as e:
            log.warning("%s/%s %s raised: %s", request.component_id, request.session_id, request.name, e)
            return agent_pb2.PlanReply(failure=_failure(0, str(e) or type(e).__name__))
        return agent_pb2.PlanReply(plan=effect.to_pb())

    async def InvokeTool(self, request: agent_pb2.ToolRequest, context: Any) -> agent_pb2.ToolResult:
        # What the sidecar says about the tool's run: its trace, and the agent's handler as the caller of
        # whatever the tool calls. A sidecar before 1.3 sends none.
        agent = self._agent(request.component_id, request.session_id, Metadata.from_pb(request.metadata))
        if agent is None or request.tool not in type(agent).tools:
            return agent_pb2.ToolResult(error=f"no tool named {request.tool!r} on {request.component_id!r}")
        try:
            return agent_pb2.ToolResult(ok=await agent._invoke_tool(request.tool, request.arguments_json, request.session_id))
        except Exception as e:  # a message for the model, as FunctionTool.invoke answers
            return agent_pb2.ToolResult(error=str(e) or type(e).__name__)

    async def CheckGuardrail(self, request: agent_pb2.GuardrailRequest, context: Any) -> agent_pb2.GuardrailResult:
        # What the sidecar says about the check: its trace, and the agent's handler as the caller of
        # whatever the guardrail calls. A sidecar before 1.3 sends none.
        told = Metadata.from_pb(request.metadata) if request.HasField("metadata") else None
        agent = self._agent(request.component_id, request.session_id, told)
        # RESULT (1.11): what an MCP server's tool answered, checked by one of the agent's result
        # guardrails, which are declared apart from its other guardrails.
        result = request.stage == agent_pb2.GuardrailRequest.RESULT
        declared = (type(agent).result_guardrails if result else type(agent).guardrails) if agent is not None else {}
        if agent is None or request.guardrail not in declared:
            await context.abort(grpc.StatusCode.NOT_FOUND, f"unknown guardrail {request.component_id}/{request.guardrail}")
        assert agent is not None
        if result:
            reason = await agent._check_tool_result(request.guardrail, request.tool, request.text, request.session_id)
        else:
            stage = "input" if request.stage == agent_pb2.GuardrailRequest.INPUT else "output"
            reason = await agent._check_guardrail(request.guardrail, stage, request.text, request.session_id)
        if reason is None:
            passed = agent_pb2.GuardrailResult()
            getattr(passed, "pass").SetInParent()  # `pass` is a keyword, so the field is reached by name
            return passed
        return agent_pb2.GuardrailResult(block=reason)

    async def CheckTaskResult(self, request: agent_pb2.TaskResultRequest, context: Any) -> agent_pb2.TaskResultVerdict:
        """An autonomous agent's result: decoded as its task type's, then put through its rules. A
        rule that raises is answered as an error, which the sidecar takes as a failed iteration and
        tries again — never as a verdict, since nothing was decided."""
        cls = self.registry.autonomous.get(request.component_id)
        if cls is None:
            await context.abort(grpc.StatusCode.NOT_FOUND, f"unknown autonomous agent {request.component_id}")
        assert cls is not None
        try:
            # What the sidecar says about the check: its trace, and the agent's handler as the caller of
            # whatever a rule calls. A sidecar before 1.3 sends none.
            scoped = self.client.with_metadata(Metadata.from_pb(request.metadata)) if request.HasField("metadata") else self.client
            checking = cls(scoped)
            if self.storage is not None:
                checking.storage = self.storage
            verdict = await checking._check_result(request.task_type, request.result_json, request.task_id)
        except LookupError as e:
            await context.abort(grpc.StatusCode.NOT_FOUND, str(e))
            raise
        except Exception as e:
            log.warning("%s result check on task %s raised: %s", request.component_id, request.task_id, e)
            await context.abort(grpc.StatusCode.INTERNAL, f"a rule raised: {e}")
            raise
        if verdict is None:
            accepted = agent_pb2.TaskResultVerdict()
            accepted.accept.SetInParent()
            return accepted
        if isinstance(verdict, Malformed):
            return agent_pb2.TaskResultVerdict(malformed=verdict.problem)
        rule, reason = verdict
        return agent_pb2.TaskResultVerdict(reject=agent_pb2.TaskResultVerdict.Rejection(rule=rule, reason=reason))


def _request_metadata() -> Metadata:
    """The metadata of the request the current task is handling, or none outside one."""
    from ankka.endpoint import _current

    ctx = _current.get()
    return ctx.metadata if ctx is not None else Metadata()


class HttpServicer(endpoint_pb2_grpc.HttpServicer):
    def __init__(self, registry: Registry, client: ComponentClient, storage: Buckets | None = None) -> None:
        self.registry = registry
        self.client = client
        self.storage = storage
        self.instances: dict[str, Any] = {}

    def _instance(self, endpoint_id: str) -> Any:
        if endpoint_id not in self.instances:
            cls = self.registry.endpoints[endpoint_id]
            instance = cls(self.client) if _takes_client(cls) else cls()  # type: ignore[call-arg]
            # Every endpoint has the store, whether or not it takes the client: it is reached
            # through the same sidecar.
            instance.secrets = Secrets(self.client)
            if self.storage is not None:
                instance.storage = self.storage
            # And the client for other services, carrying the request's own metadata: an endpoint is
            # built once with the unscoped client, so each call reads the request it is part of.
            instance.services = Services(self.client, _request_metadata)
            instance.client_keys = ClientKeys(self.client, _request_metadata)
            self.instances[endpoint_id] = instance
        return self.instances[endpoint_id]

    def _context(self, request: endpoint_pb2.HttpRequest) -> RequestContext:
        principal = _principal(request.principal) if request.HasField("principal") else None
        return RequestContext(
            query=tuple((q.name, q.value) for q in request.query),
            headers=tuple((h.name, h.value) for h in request.headers),
            principal=principal,
            metadata=Metadata.from_pb(request.metadata),
            caller=_caller(request),
        )

    async def Handle(self, request: endpoint_pb2.HttpRequest, context: Any) -> endpoint_pb2.HttpReply:
        if request.endpoint_id == STORAGE_ENDPOINT_ID and isinstance(self.storage, DirectoryBuckets):
            # The directory store's URLs: answered with the object's own content type, which no
            # declared route's codec could give. The route says the method: `read` or `keep`.
            headers = {h.name.lower(): h.value for h in request.headers}
            status, content_type, body = await self.storage.answer(
                {"read": "GET", "keep": "PUT"}.get(request.route_id, request.route_id),
                list(request.path_args),
                [(q.name, q.value) for q in request.query],
                request.content_type or headers.get("content-type"),
                request.body,
            )
            return endpoint_pb2.HttpReply(response=endpoint_pb2.HttpResponse(status=status, content_type=content_type, body=body))
        cls = self.registry.endpoints.get(request.endpoint_id)
        spec = cls.routes().get(request.route_id) if cls else None
        if cls is None or spec is None:
            return endpoint_pb2.HttpReply(failure=_failure(0, f"unknown route {request.endpoint_id}/{request.route_id}", payload_pb2.NOT_FOUND))
        if spec.socket:
            return endpoint_pb2.HttpReply(failure=_failure(0, "a socket route needs protocol 1.9; this runtime asked for a request"))
        instance = self._instance(request.endpoint_id)
        ctx = self._context(request)
        try:
            status, content_type, body = await instance._handle(spec, list(request.path_args), request.body, ctx)
        except HttpProblem as p:
            return endpoint_pb2.HttpReply(
                response=endpoint_pb2.HttpResponse(status=p.status, content_type="text/plain", body=p.message.encode("utf-8"))
            )
        except CommandError as refused:
            # A refusal from a component the handler called: the caller's problem, with the code's
            # status, exactly as a Scala endpoint answers a CommandError.
            return endpoint_pb2.HttpReply(
                response=endpoint_pb2.HttpResponse(
                    status=refused.error.code.http_status, content_type="text/plain", body=refused.error.message.encode("utf-8")
                )
            )
        except Exception as e:
            log.warning("%s/%s raised: %s", request.endpoint_id, request.route_id, e)
            log.debug("%s", traceback.format_exc())
            return endpoint_pb2.HttpReply(failure=_failure(0, str(e) or type(e).__name__))
        return endpoint_pb2.HttpReply(response=endpoint_pb2.HttpResponse(status=status, content_type=content_type, body=body))

    async def HandleStream(self, request: endpoint_pb2.HttpRequest, context: Any) -> AsyncIterator[endpoint_pb2.StreamFrame]:
        cls = self.registry.endpoints.get(request.endpoint_id)
        spec = cls.routes().get(request.route_id) if cls else None
        if cls is None or spec is None:
            yield endpoint_pb2.StreamFrame(failed=payload_pb2.Error(message="unknown route", code=payload_pb2.NOT_FOUND))
            return
        instance = self._instance(request.endpoint_id)
        ctx = self._context(request)
        try:
            async for frame in instance._handle_stream(spec, list(request.path_args), request.body, ctx):
                if isinstance(frame, SseEvent):
                    yield endpoint_pb2.StreamFrame(event=endpoint_pb2.SseEvent(name=frame.name, data=frame.data()))
                else:
                    yield endpoint_pb2.StreamFrame(text=frame)
            yield endpoint_pb2.StreamFrame(completed=payload_pb2.Empty())
        except Exception as e:
            yield endpoint_pb2.StreamFrame(failed=payload_pb2.Error(message=str(e) or type(e).__name__, code=payload_pb2.INTERNAL))


    async def HandleSocket(
        self, request_iterator: AsyncIterator[endpoint_pb2.SocketIn], context: Any
    ) -> AsyncIterator[endpoint_pb2.SocketOut]:
        """An open socket: ``open`` first, then frames until ``closed``. The request stream is read only
        when the handler asks for a frame, so a handler that does not read is not read for, and the
        sidecar's flow control holds the client back."""
        incoming = request_iterator.__aiter__()
        first = await anext(incoming, None)
        if first is None or first.WhichOneof("message") != "open":
            yield endpoint_pb2.SocketOut(failed=payload_pb2.Error(message="a socket opens with open", code=payload_pb2.INTERNAL))
            return
        request = first.open
        cls = self.registry.endpoints.get(request.endpoint_id)
        spec = cls.routes().get(request.route_id) if cls else None
        if cls is None or spec is None or not spec.socket:
            yield endpoint_pb2.SocketOut(failed=payload_pb2.Error(message="unknown socket route", code=payload_pb2.NOT_FOUND))
            return
        instance = self._instance(request.endpoint_id)
        ctx = self._context(request)
        outgoing: asyncio.Queue[endpoint_pb2.SocketOut | None] = asyncio.Queue()
        closed = False

        async def receive() -> str | None:
            nonlocal closed
            if closed:
                return None
            message = await anext(incoming, None)
            kind = message.WhichOneof("message") if message is not None else None
            if kind == "frame" and message is not None and message.frame.WhichOneof("kind") == "text":
                return message.frame.text
            closed = True  # closed, the stream's end, or a kind this SDK does not know
            return None

        async def send(text: str) -> None:
            if closed or context.done():
                raise SocketClosed("the socket is closed")
            await outgoing.put(endpoint_pb2.SocketOut(frame=endpoint_pb2.SocketFrame(text=text)))

        async def run() -> None:
            try:
                await instance._handle_socket(spec, list(request.path_args), Socket(receive, send), ctx)
                await outgoing.put(endpoint_pb2.SocketOut(completed=payload_pb2.Empty()))
            except SocketClosed:
                await outgoing.put(endpoint_pb2.SocketOut(completed=payload_pb2.Empty()))
            except Exception as e:
                log.warning("%s/%s raised: %s", request.endpoint_id, request.route_id, e)
                await outgoing.put(
                    endpoint_pb2.SocketOut(failed=payload_pb2.Error(message=str(e) or type(e).__name__, code=payload_pb2.INTERNAL))
                )
            finally:
                await outgoing.put(None)

        task = asyncio.create_task(run())
        try:
            while (message := await outgoing.get()) is not None:
                yield message
        finally:
            if not task.done():
                task.cancel()


class McpServicer(mcp_pb2_grpc.McpServicer):
    """Runs a tool of one of the process's MCP endpoints. The sidecar has answered the protocol,
    applied the ACL and checked the arguments' types; this decodes them, runs the tool with the
    principal and caller as its request, and answers what it returned, a tool error, or a failure."""

    def __init__(self, registry: Registry, client: ComponentClient, http: HttpServicer) -> None:
        self.registry = registry
        self.client = client
        self.http = http
        self.instances: dict[str, Any] = {}

    def _instance(self, endpoint_id: str) -> Any:
        if endpoint_id not in self.instances:
            cls = self.registry.mcp_endpoints[endpoint_id]
            instance = cls(self.client) if _takes_client(cls) else cls()
            if getattr(instance, "client", None) is None:
                instance.client = self.client
            instance.secrets = Secrets(self.client)
            instance.services = Services(self.client, _request_metadata)
            instance.client_keys = ClientKeys(self.client, _request_metadata)
            instance._endpoints = self.http._instance
            self.instances[endpoint_id] = instance
        return self.instances[endpoint_id]

    async def InvokeTool(self, request: mcp_pb2.McpToolRequest, context: Any) -> mcp_pb2.McpToolReply:
        cls = self.registry.mcp_endpoints.get(request.endpoint_id)
        spec = self.registry.tools_of(request.endpoint_id).get(request.tool) if cls else None
        if cls is None or spec is None:
            return mcp_pb2.McpToolReply(
                failure=_failure(0, f"unknown tool {request.endpoint_id}/{request.tool}", payload_pb2.NOT_FOUND)
            )
        try:
            arguments = json.loads(request.arguments_json or "{}")
        except ValueError as e:
            return mcp_pb2.McpToolReply(failure=_failure(0, f"the arguments are not JSON: {e}"))
        if not isinstance(arguments, dict):
            return mcp_pb2.McpToolReply(failure=_failure(0, "the arguments are not a JSON object"))
        ctx = RequestContext(
            principal=_principal(request.principal) if request.HasField("principal") else None,
            metadata=Metadata.from_pb(request.metadata),
            caller=_caller(request),
        )
        instance = self._instance(request.endpoint_id)
        try:
            result = await instance._run(spec, arguments, ctx)
        except CommandError as refused:
            return mcp_pb2.McpToolReply(error=refused.error.message)
        except HttpProblem as p:
            return mcp_pb2.McpToolReply(error=p.message)
        except RouteRefused as r:
            return mcp_pb2.McpToolReply(error=str(r))
        except Exception as e:
            log.warning("MCP tool %s/%s raised: %s", request.endpoint_id, request.tool, e)
            log.debug("%s", traceback.format_exc())
            return mcp_pb2.McpToolReply(error=str(e) or type(e).__name__)
        answer = answer_of(result)
        ok = mcp_pb2.McpToolAnswer(text=answer.text)
        if answer.structured_json is not None:
            ok.structured_json = answer.structured_json
        return mcp_pb2.McpToolReply(ok=ok)


def _principal(p: Any) -> Principal:
    return Principal(
        p.subject,
        p.name if p.HasField("name") else None,
        p.email if p.HasField("email") else None,
        p.email_verified,
        frozenset(p.roles),
        MappingProxyType(dict(p.claims)),
        p.issuer if p.HasField("issuer") else None,
    )


def _takes_client(cls: type) -> bool:
    import inspect

    # A class that defines no constructor inherits object's, whose `*args, **kwargs` are not a
    # parameter for the client: counting them handed a client to every such endpoint and failed
    # its first request with "takes no arguments".
    if cls.__init__ is object.__init__:  # type: ignore[misc]
        return False
    try:
        params = [
            p
            for p in inspect.signature(cls.__init__).parameters.values()  # type: ignore[misc]
            if p.name != "self" and p.kind not in (p.VAR_POSITIONAL, p.VAR_KEYWORD)
        ]
    except (TypeError, ValueError):
        return False
    return len(params) >= 1


class Server:
    """The process's gRPC server. ``start`` binds loopback; ``wait`` runs until stopped."""

    def __init__(
        self,
        registry: Registry,
        client: ComponentClient | None = None,
        storage: Buckets | None = None,
        *,
        descriptor_directory: str | os.PathLike[str] | None = None,
    ) -> None:
        """``storage`` is the service's buckets; omitted, they are chosen from the environment
        (``ankka.storage.from_environment``), reading the ``service.json`` in
        ``descriptor_directory`` (the working directory) for the buckets a directory or memory store
        holds. A setting the client cannot use fails here, naming it."""
        self.registry = registry
        self.client = client or ComponentClient()
        self.storage: Buckets = storage if storage is not None else from_environment(descriptor_directory=descriptor_directory)
        self._server: grpc.aio.Server | None = None
        self.port = 0
        # The process's subject keys, from the sidecar (protocol 1.23): what its codecs seal with.
        self.keyring = keyring.SidecarKeyring(self.client)
        keyring.install(self.keyring)

    def _follow_notices(self) -> None:
        self.keyring.follow_notices()

    def add_servicers(self, server: grpc.aio.Server) -> None:
        discovery_pb2_grpc.add_DiscoveryServicer_to_server(DiscoveryServicer(self.registry, self.storage, self._follow_notices), server)  # type: ignore[no-untyped-call]
        event_sourced_pb2_grpc.add_EventSourcedServicer_to_server(EventSourcedServicer(self.registry, self.client), server)  # type: ignore[no-untyped-call]
        key_value_pb2_grpc.add_KeyValueServicer_to_server(KeyValueServicer(self.registry, self.client), server)  # type: ignore[no-untyped-call]
        workflow_pb2_grpc.add_WorkflowServicer_to_server(WorkflowServicer(self.registry, self.client, self.storage), server)  # type: ignore[no-untyped-call]
        view_pb2_grpc.add_ViewServicer_to_server(ViewServicer(self.registry, self.client), server)  # type: ignore[no-untyped-call]
        consumer_pb2_grpc.add_ConsumerServicer_to_server(ConsumerServicer(self.registry, self.client, self.storage), server)  # type: ignore[no-untyped-call]
        timed_action_pb2_grpc.add_TimedActionServicer_to_server(TimedActionServicer(self.registry, self.client, self.storage), server)  # type: ignore[no-untyped-call]
        http = HttpServicer(self.registry, self.client, self.storage)
        endpoint_pb2_grpc.add_HttpServicer_to_server(http, server)  # type: ignore[no-untyped-call]
        mcp_pb2_grpc.add_McpServicer_to_server(McpServicer(self.registry, self.client, http), server)  # type: ignore[no-untyped-call]
        agent_pb2_grpc.add_AgentServicer_to_server(AgentServicer(self.registry, self.client, self.storage), server)  # type: ignore[no-untyped-call]
        erasure_pb2_grpc.add_ErasureServicer_to_server(  # type: ignore[no-untyped-call]
            ErasureServicer(self.registry.erasure_handler, self.client, self.storage), server
        )

    async def start(self, host: str = "127.0.0.1", port: int = 0) -> int:
        if host not in ("127.0.0.1", "localhost", "::1", "0.0.0.0"):
            raise ValueError("the process server binds loopback only")
        # A request is as large as the sidecar admitted it: a route's body up to its HTTP bound,
        # which a body to keep in a bucket may exceed gRPC's default of 4 MiB. The sidecar is the
        # one caller and holds the bound, so this server sets none of its own.
        server = grpc.aio.server(options=[("grpc.max_receive_message_length", -1)])
        self.add_servicers(server)
        self.port = server.add_insecure_port(f"{host}:{port}")
        await server.start()
        self._server = server
        log.info("ankka process listening on %s:%s", host, self.port)
        return self.port

    async def wait(self) -> None:
        assert self._server is not None
        await self._server.wait_for_termination()

    async def stop(self, grace: float | None = None) -> None:
        await self.keyring.stop()
        if self._server is not None:
            await self._server.stop(grace)
            self._server = None
        await self.client.close()


def _caller(request: Any) -> Caller:
    """The caller the sidecar established; a sidecar that predates protocol 1.1 sends none."""
    if not request.HasField("caller"):
        return LocalCaller()
    which = request.caller.WhichOneof("kind")
    if which == "gateway":
        return Gateway()
    if which == "service":
        return ServiceCaller(request.caller.service.project, request.caller.service.name)
    if which == "machine":
        return MachineCaller(request.caller.machine.organization, request.caller.machine.name)
    return LocalCaller()
