"""Check every model under models/ against what its own header says of it.

A model is a Quint file. Its header carries one line for each instance it is checked as:

    // check: <module> holds <invariant>
    // check: <module> violates <invariant>

`holds` is an exhaustive search of every state the instance can reach (TLC), so it is complete for
the bounds the instance sets and for nothing larger. `violates` is a random simulation from a fixed
seed that must find a counterexample: it is there so that a model is known to see the fault it was
written for, since a model that cannot fail proves nothing by passing.

A model with no check line fails, and so does a run that found no model, so neither can read as
green. Run from the repository root after `npm ci --prefix models`; needs Node and a JDK.
"""

import pathlib
import re
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent
QUINT = ROOT / "node_modules" / ".bin" / "quint"
CHECK = re.compile(r"^// check: (\w+) (holds|violates) (\w+)\s*$")
SAMPLES, STEPS, SEED = "30000", "40", "51"


def run(*args: str) -> subprocess.CompletedProcess[str]:
    # In models/, so that what the search leaves behind (`_apalache-out/`) lands where it is ignored.
    return subprocess.run([str(QUINT), *args], capture_output=True, text=True, cwd=ROOT)


def check(model: pathlib.Path) -> list[str]:
    name = model.relative_to(ROOT)
    typed = run("typecheck", str(model))
    if typed.returncode != 0:
        return [f"{name}: does not typecheck\n{typed.stdout}{typed.stderr}"]
    wanted = [m.groups() for line in model.read_text().splitlines() if (m := CHECK.match(line))]
    if not wanted:
        return [f"{name}: no `// check:` line, so nothing says what this model shows"]
    problems = []
    for module, verb, invariant in wanted:
        if verb == "holds":
            result = run("verify", str(model), "--main", module, "--invariant", invariant, "--backend", "tlc")
            ok = result.returncode == 0 and "No violation found" in result.stdout
            said = "no violation in every reachable state" if ok else "a violation, or the search did not finish"
        else:
            result = run(
                "run", str(model), "--main", module, "--invariant", invariant,
                "--max-samples", SAMPLES, "--max-steps", STEPS, "--seed", SEED,
            )
            ok = result.returncode != 0 and "Invariant violated" in result.stdout + result.stderr
            said = "the violation it is kept to find" if ok else "no violation, so the model no longer sees the fault"
        print(f"{'ok  ' if ok else 'FAIL'} {name}: {module} {verb} {invariant}: {said}")
        if not ok:
            problems.append(f"{name}: {module} {verb} {invariant}\n{result.stdout[-3000:]}{result.stderr[-2000:]}")
    return problems


def main() -> int:
    if not QUINT.exists():
        print("models/node_modules has no quint; run `npm ci --prefix models` first")
        return 1
    models = sorted(p for p in ROOT.rglob("*.qnt") if "node_modules" not in p.parts)
    if not models:
        print("found no model under models/; has the directory moved?")
        return 1
    problems = [p for model in models for p in check(model)]
    for problem in problems:
        print(f"\n{problem}")
    print(f"\n{len(models)} model(s) checked, {len(problems)} problem(s)")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
