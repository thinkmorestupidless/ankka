"""Check every model under models/ against what its own header says of it.

A model is a Quint file. Its header carries two kinds of line.

    // check: <module> holds <invariant>
    // check: <module> violates <invariant>

`holds` is an exhaustive search of every state the instance can reach (TLC), so it is complete for
the bounds the instance sets and for nothing larger. `violates` is a random simulation from a fixed
seed that must find a counterexample: it is there so that a model is known to see the fault it was
written for, since a model that cannot fail proves nothing by passing.

    // mirrors: <region> in <path> <digest>
    // mirrors: nothing yet, <why>

A region is the code between `// model:start <region>` and `// model:end <region>` in <path>: the
code an action of the model stands for. The digest is of that code with its comments and layout
taken out, so it moves when the code does and not when it is reformatted. A digest that no longer
matches fails here, which is the whole point: someone changed code a model describes, and the model
has to be read beside the change before the digest is recorded again (`--record`). Recording is a
statement that the model was read, so it is never run to make a check pass.

Usage, from the repository root:

    python3 models/check.py             everything; needs `npm ci --prefix models`, Node and a JDK
    python3 models/check.py --mirrors   the mirrors alone; needs Python and nothing else
    python3 models/check.py --record    write each region's digest as it is now into its model

A model with no check line or no mirrors line fails, and so does a run that found no model, so none
of them can read as green.
"""

import hashlib
import pathlib
import re
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent
REPO = ROOT.parent
QUINT = ROOT / "node_modules" / ".bin" / "quint"
CHECK = re.compile(r"^// check: (\w+) (holds|violates) (\w+)\s*$")
MIRROR = re.compile(r"^// mirrors: (\S+) in (\S+)(?: ([0-9a-f]{12}))?\s*$")
UNBUILT = re.compile(r"^// mirrors: nothing yet, \S.*$")
# Quint numbers its own errors (`error: [QNT516] Release v0.8.0 not found: ...`): the tool stopped
# before it decided anything, which is neither a violation nor its absence.
TOOL_ERROR = re.compile(r"^\s*error: \[QNT\d+\].*$", re.MULTILINE)
SAMPLES, STEPS, SEED = "30000", "40", "51"


def run(*args: str) -> subprocess.CompletedProcess[str]:
    # In models/, so that what the search leaves behind (`_apalache-out/`) lands where it is ignored.
    return subprocess.run([str(QUINT), *args], capture_output=True, text=True, cwd=ROOT)


def digest(path: str, region: str) -> str | None:
    """The digest of a region's code, or None when the file or the region is not there."""
    source = REPO / path
    if not source.is_file():
        return None
    inside, code, found = False, [], False
    for raw in source.read_text().splitlines():
        line = raw.strip()
        if line == f"// model:start {region}":
            inside, found = True, True
        elif line == f"// model:end {region}":
            inside = False
        elif inside and line and not line.startswith(("//", "/*", "*")):
            code.append(line)
    if not found or inside or not code:
        return None
    return hashlib.sha256("\n".join(code).encode()).hexdigest()[:12]


def mirrors(model: pathlib.Path, record: bool) -> list[str]:
    name = model.relative_to(ROOT)
    lines = model.read_text().splitlines()
    problems, seen, rewritten = [], 0, []
    for line in lines:
        match = MIRROR.match(line)
        if UNBUILT.match(line):
            seen += 1
        if not match:
            rewritten.append(line)
            continue
        seen += 1
        region, path, recorded = match.groups()
        now = digest(path, region)
        if now is None:
            problems.append(
                f"{name}: no code between `// model:start {region}` and `// model:end {region}` in {path}"
            )
            rewritten.append(line)
        elif record:
            if now != recorded:
                print(f"recorded {name}: {region} {recorded or 'unrecorded'} -> {now}")
            rewritten.append(f"// mirrors: {region} in {path} {now}")
        else:
            if now != recorded:
                problems.append(
                    f"{name}: the code of `{region}` in {path} changed since the model was last read "
                    f"beside it ({recorded or 'never recorded'} -> {now}).\n"
                    f"  Read the region and the action of the model it stands for. If what the code "
                    f"does changed, change the model and run `just models`.\n"
                    f"  Then, and only then, `python3 models/check.py --record`. See .claude/rules/models.md."
                )
            rewritten.append(line)
    if seen == 0:
        problems.append(f"{name}: no `// mirrors:` line, so nothing ties this model to the code")
    if record and rewritten != lines:
        model.write_text("\n".join(rewritten) + "\n")
    return problems


def tool_error(result: subprocess.CompletedProcess[str]) -> str | None:
    """Quint's own error, when it stopped before the search or the simulation said anything."""
    match = TOOL_ERROR.search(result.stdout + result.stderr)
    return match.group(0).strip() if match else None


def searches(model: pathlib.Path) -> list[str]:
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
        if not ok and (error := tool_error(result)):
            said = f"quint did not run it, so nothing was decided: {error}"
        print(f"{'ok  ' if ok else 'FAIL'} {name}: {module} {verb} {invariant}: {said}")
        if not ok:
            problems.append(f"{name}: {module} {verb} {invariant}\n{result.stdout[-3000:]}{result.stderr[-2000:]}")
    return problems


def main(args: list[str]) -> int:
    unknown = [a for a in args if a not in ("--mirrors", "--record")]
    if unknown:
        print(f"unknown argument {unknown[0]}; see the top of models/check.py")
        return 1
    record, only_mirrors = "--record" in args, "--mirrors" in args or "--record" in args
    models = sorted(p for p in ROOT.rglob("*.qnt") if "node_modules" not in p.parts)
    if not models:
        print("found no model under models/; has the directory moved?")
        return 1
    if not only_mirrors and not QUINT.exists():
        print("models/node_modules has no quint; run `npm ci --prefix models` first")
        return 1
    problems = [p for model in models for p in mirrors(model, record)]
    if not only_mirrors:
        problems += [p for model in models for p in searches(model)]
    for problem in problems:
        print(f"\n{problem}")
    what = "mirrors of" if only_mirrors else ""
    print(f"\n{what} {len(models)} model(s) checked, {len(problems)} problem(s)".strip())
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
