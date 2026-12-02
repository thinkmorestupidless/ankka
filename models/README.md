# Models

Executable models of the parts of ankka where several parties act on shared state with delay between
them, written in [Quint](https://quint-lang.org). A model is not the code and proves nothing about
it: it states a protocol small enough to search every order its steps can happen in, and the search
finds the orders nobody wrote a test for.

| Model | Covers | Found |
|---|---|---|
| `replication/handover.qnt` | a replicated entity's home, followers, replication set and handover | issue #311 |

## Running

```bash
npm ci --prefix models      # once: the pinned Quint
just models                 # every model, as its header says it is checked
```

Needs Node and a JDK. A model's header says how each of its instances is checked: `holds` is an
exhaustive search at the instance's bounds, `violates` is a simulation that must find a
counterexample, kept so the model is known to see the fault it was written for.

## Reading one

A model has state (`var`), actions that change it, and properties that must hold in every reachable
state. Each action's comment names the function in the runtime it stands for, and each property
names the scenario or suite that holds the running code to it. A counterexample is a list of states;
`npx --prefix models quint run <file> --main <module> --invariant <name>` prints one.
