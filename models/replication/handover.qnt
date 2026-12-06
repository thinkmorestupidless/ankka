// -*- mode: Bluespec; -*-
// A model of a replicated entity (feature 051): one entity held at three installations, its home,
// its followers, the replication set and the handover.
//
// Every copy is its journal and nothing else: the mode, the home, the set and the pending handover
// are folded from it, as `EventSourcedEntityHost.onEvent` folds `Stored`. What is in flight between
// installations is two sets of messages, each of which may be delivered late or never; a record may
// be fetched again, so it may also arrive twice.
//
// What each action stands for in the code:
//   write          a persisting command at the home
//   handOver       effects.handOverTo(target): HostReplication.records writes kind 5
//   addToSet,
//   removeFromSet  a set change: HostReplication.records writes kind 4
//   abandon        onHandoverTimedOut: kind 6 (only where a service holds writes)
//   fetch          the puller: transport.records(home, …, position + 1) emits a record
//   mirror         onReplicate and HostReplication.mirror
//   report         HostReplication.reportIfTarget (after a mirrored record, and on recovery)
//   reported       onReported through HostReplication.confirms: kind 3
//
// What the model leaves out: a copy that joins late and asks where the entity lives (locate), a
// conflict between two histories, held writes, and anything a handler's own events mean.
//
// The code each action stands for, by region; `models/check.py` fails when one changes.
// mirrors: handover.mode in modules/runtime/src/main/scala/com/thinkmorestupidless/ankka/runtime/replication/Replication.scala f4d7ad2a5644
// mirrors: handover.fold in modules/runtime/src/main/scala/com/thinkmorestupidless/ankka/runtime/EventSourcedEntityHost.scala 3994b56be5df
// mirrors: handover.fold-remote in modules/runtime/src/main/scala/com/thinkmorestupidless/ankka/runtime/remote/RemoteEventSourcedHost.scala 1e1ee36d34a7
// mirrors: handover.source in modules/runtime/src/main/scala/com/thinkmorestupidless/ankka/runtime/replication/HostReplication.scala 69d2996243c6
// mirrors: handover.report in modules/runtime/src/main/scala/com/thinkmorestupidless/ankka/runtime/replication/HostReplication.scala a9e245e1ab39
// mirrors: handover.confirms in modules/runtime/src/main/scala/com/thinkmorestupidless/ankka/runtime/replication/HostReplication.scala 61f2ad5c7bb8
// mirrors: handover.mirror in modules/runtime/src/main/scala/com/thinkmorestupidless/ankka/runtime/replication/HostReplication.scala e19081a84b36
// mirrors: handover.records in modules/runtime/src/main/scala/com/thinkmorestupidless/ankka/runtime/replication/HostReplication.scala 6d7b532f743a
//
// check: asBuilt holds safe
// check: confirmsAlone holds safe
// check: before311 violates safe
module handover {
  const MAX_LEN: int
  // A set change that removes the pending target is refused (issue #311).
  const REFUSES_REMOVING_TARGET: bool
  // A report records a handover only for a target still in the replication set (issue #311).
  const CONFIRMS_READS_SET: bool

  pure val INST = Set("a", "b", "c")

  type Kind =
    | Event
    | Home(str)
    | SetIs(Set[str])
    | Pending(str)
    | Abandoned(str)
  type Entry = { writer: str, kind: Kind }
  type Copy = { home: str, set: Set[str], pending: str }

  type Replicate = { to: str, src: str, seq: int, rec: Entry }
  type Report = { to: str, from: str, position: int }

  var journals: str -> List[Entry]
  var replicates: Set[Replicate]
  var reports: Set[Report]

  pure def stateOf(j: List[Entry]): Copy =
    j.foldl({ home: "", set: Set(), pending: "" }, (s, r) => match r.kind {
      | Event => s
      | Home(h) => { ...s, home: h, pending: "" }
      | SetIs(x) => { ...s, set: x }
      | Pending(t) => { ...s, pending: t }
      | Abandoned(_) => { ...s, pending: "" }
    })

  // Mode.of
  pure def modeOf(me: str, s: Copy): str =
    if (s.home == "") "Unknown"
    else if (s.home == me) "Home"
    else if (s.set.contains(me)) "Follower"
    else "Outside"

  def copy(i: str): Copy = stateOf(journals.get(i))
  def mode(i: str): str = modeOf(i, copy(i))
  def last(i: str): int = journals.get(i).length()

  // The entity was created at "a" with all three in its set, and every copy holds that much.
  pure val created: List[Entry] = [
    { writer: "a", kind: Home("a") },
    { writer: "a", kind: SetIs(INST) },
  ]

  action init = all {
    journals' = INST.mapBy(_ => created),
    replicates' = Set(),
    reports' = Set(),
  }

  action persist(i: str, kind: Kind): bool = all {
    last(i) < MAX_LEN,
    journals' = journals.set(i, journals.get(i).append({ writer: i, kind: kind })),
    replicates' = replicates,
    reports' = reports,
  }

  action write(i: str): bool = all {
    mode(i) == "Home",
    persist(i, Event),
  }

  action handOver(i: str, t: str): bool = all {
    mode(i) == "Home",
    t != i,
    copy(i).set.contains(t),
    copy(i).pending == "",
    persist(i, Pending(t)),
  }

  action addToSet(i: str, x: str): bool = all {
    mode(i) == "Home",
    not(copy(i).set.contains(x)),
    persist(i, SetIs(copy(i).set.union(Set(x)))),
  }

  action removeFromSet(i: str, x: str): bool = all {
    mode(i) == "Home",
    x != i,
    copy(i).set.contains(x),
    not(REFUSES_REMOVING_TARGET and copy(i).pending == x),
    persist(i, SetIs(copy(i).set.exclude(Set(x)))),
  }

  action abandon(i: str): bool = all {
    mode(i) == "Home",
    copy(i).pending != "",
    persist(i, Abandoned(copy(i).pending)),
  }

  /// A follower's puller reads the next record from the installation its own journal names as the
  /// home, whatever that installation is by now.
  action fetch(i: str): bool = {
    val src = copy(i).home
    all {
      mode(i) == "Follower",
      journals.get(src).length() > last(i),
      replicates' = replicates.union(Set({
        to: i, src: src, seq: last(i) + 1, rec: journals.get(src)[last(i)]
      })),
      journals' = journals,
      reports' = reports,
    }
  }

  /// onReplicate and HostReplication.mirror: already held is acknowledged; a home refuses; not the
  /// next is refused; not written by the home this copy knows is refused; else persisted unchanged.
  action mirror(m: Replicate): bool = {
    val accepted = and {
      m.seq == last(m.to) + 1,
      mode(m.to) != "Home",
      m.rec.writer == copy(m.to).home,
    }
    all {
      replicates' = replicates.exclude(Set(m)),
      journals' = if (accepted) journals.set(m.to, journals.get(m.to).append(m.rec)) else journals,
      reports' = reports,
    }
  }

  /// reportIfTarget: the pending target tells the home its own journal names how much it holds.
  action report(i: str): bool = all {
    copy(i).pending == i,
    copy(i).home != "",
    reports' = reports.union(Set({ to: copy(i).home, from: i, position: last(i) })),
    journals' = journals,
    replicates' = replicates,
  }

  /// HostReplication.confirms, then kind 3: the home records the handover once the target holds
  /// everything it has written.
  action reported(r: Report): bool = {
    val confirms = and {
      mode(r.to) == "Home",
      copy(r.to).pending == r.from,
      not(CONFIRMS_READS_SET) or copy(r.to).set.contains(r.from),
      r.position >= last(r.to),
      last(r.to) < MAX_LEN,
    }
    all {
      reports' = reports.exclude(Set(r)),
      journals' =
        if (confirms)
          journals.set(r.to, journals.get(r.to).append({ writer: r.to, kind: Home(r.from) }))
        else journals,
      replicates' = replicates,
    }
  }

  action step = {
    nondet i = INST.oneOf()
    nondet x = INST.oneOf()
    any {
      write(i),
      handOver(i, x),
      addToSet(i, x),
      removeFromSet(i, x),
      abandon(i),
      fetch(i),
      report(i),
      all { replicates != Set(), nondet m = replicates.oneOf() mirror(m) },
      all { reports != Set(), nondet r = reports.oneOf() reported(r) },
    }
  }

  // ── properties ────────────────────────────────────────────────────────────
  // Each names the scenario or suite that holds the running code to it.

  /// FR-004: never two homes at once.
  /// features/replication/home.feature; handover.feature "the old home forwards a write it is sent
  /// after the handover".
  val atMostOneHome = INST.filter(i => mode(i) == "Home").size() <= 1

  /// FR-005, SC-001: every journal is the same history as far as it goes.
  /// handover.feature "a copy that lagged through a handover holds every change in the home's order".
  val oneHistory = INST.forall(i => INST.forall(j => {
    val n = if (last(i) < last(j)) last(i) else last(j)
    0.to(n - 1).forall(k => journals.get(i)[k] == journals.get(j)[k])
  }))

  /// FR-012: every record was written by the installation that was the home at that point of the
  /// history, so no copy holds a newer home's record before an older home's.
  /// handover.feature "a handover is recorded in the entity's own history".
  val writtenByItsHome = INST.forall(i => {
    val j = journals.get(i)
    j.indices().forall(k => k == 0 or j[k].writer == stateOf(j.slice(0, k)).home)
  })

  /// FR-009: no history names a home outside its own replication set.
  /// handover.feature "an installation a handover is waiting on is not removed from the
  /// replication set".
  val homeInItsSet = INST.forall(i => copy(i).set.contains(copy(i).home))

  val safe = and { atMostOneHome, oneHistory, writtenByItsHome, homeInItsSet }
}

// The runtime as it is.
module asBuilt {
  import handover(MAX_LEN = 6, REFUSES_REMOVING_TARGET = true, CONFIRMS_READS_SET = true).*
}

// A journal written before the refusal existed can hold a pending target outside the set; the
// check when the handover is recorded holds the properties on its own.
module confirmsAlone {
  import handover(MAX_LEN = 6, REFUSES_REMOVING_TARGET = false, CONFIRMS_READS_SET = true).*
}

// The runtime before issue #311 was fixed. Kept so that the model is known to see the fault: a
// check that could not fail here would prove nothing above.
module before311 {
  import handover(MAX_LEN = 8, REFUSES_REMOVING_TARGET = false, CONFIRMS_READS_SET = false).*
}
