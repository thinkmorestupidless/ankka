#!/usr/bin/env python3
"""The gate: whether a change may merge without a person, under the repository's merge policy.

Decides from the tree alone, with no model and no network, and gives the same answer for the same
tree wherever it runs. The merge policy, the protected paths and the signers are read from
`.specify/merge-policy.json` as the default branch states them, never as the change states them.

Subcommands:
  check     the answer, every reason, and what removes each; exit 0 passed, 1 held, 2 undecided
  sign-off  record a signed sign-off of the design in the change's directory
  digest    the parts of the design and their digests
  reasons   the ten reasons the gate holds a change for

Standard library only; it runs `git` and `ssh-keygen`.
"""

import argparse
import json
import os
import re
import subprocess
import sys
from dataclasses import dataclass, field
from typing import Optional

SETTINGS = ".specify/merge-policy.json"
POLICIES = ("reviewed", "gated")

# The ten reasons, in the order the gate names them: the id, what the page says, and what removes
# it or how a person takes it on. `reasons` prints the first two; the documentation is held to them.
REASONS = [
    (
        "no-change-directory",
        "the change adds no change's directory under specs/, or more than one",
        "a person reads the pull request and marks it read",
    ),
    (
        "not-signed-off",
        "the design has no sign-off",
        "a signer signs off the design: /speckit-design --from sign-off",
    ),
    (
        "design-changed",
        "the design differs from the one signed off",
        "a signer signs off the design again: /speckit-design --from sign-off",
    ),
    (
        "signature",
        "the sign-off's signature is missing, does not verify, or is not a declared signer's",
        "a signer the default branch declares signs off the design: /speckit-design --from sign-off",
    ),
    (
        "work-item-not-done",
        "a work item is not done",
        "the build finishes the work item: /speckit-build",
    ),
    (
        "review-missing",
        "the review is missing, or a finding has no resolution",
        "the review runs to its end: /speckit-build",
    ),
    (
        "finding-not-fixed",
        "a blocking or should-fix finding was declined, answered or left rather than fixed",
        "the finding is fixed, or a person reads the pull request and marks it read",
    ),
    (
        "protected-path",
        "the change adds, alters, renames or removes a file under a protected path",
        "a person reads the pull request and marks it read",
    ),
    (
        "settings-altered",
        "the change alters the merge policy, the protected paths or the signers",
        "a person reads the pull request and marks it read",
    ),
    (
        "base-not-default",
        "the pull request targets a branch other than the default branch",
        "the base's own pull request merges, and this one is based on the default branch",
    ),
]
REMOVES = {rid: removes for rid, _, removes in REASONS}


class Undecided(Exception):
    """The gate cannot decide: exit 2, never read as passed."""


@dataclass
class Reason:
    id: str
    subject: str


@dataclass
class Settings:
    policy: str  # as stated; `reviewed` when nothing is stated
    known: bool
    protected_paths: list = field(default_factory=list)
    signers: list = field(default_factory=list)  # [{"name": ..., "key": ...}]


@dataclass
class Changed:
    path: str
    how: str  # adds, alters, renames, removes


def git(cwd: str, *args: str, check: bool = True) -> subprocess.CompletedProcess:
    try:
        ran = subprocess.run(["git", *args], cwd=cwd, capture_output=True, text=True)
    except FileNotFoundError:
        raise Undecided("git is not on PATH")
    if check and ran.returncode != 0:
        raise Undecided(f"git {' '.join(args)} failed: {ran.stderr.strip()}")
    return ran


def toplevel(start: str) -> str:
    ran = git(start, "rev-parse", "--show-toplevel", check=False)
    if ran.returncode != 0:
        raise Undecided(f"{start} is not inside a git repository")
    return ran.stdout.strip()


def default_branch(top: str) -> str:
    """The event's default branch on a pull request; otherwise origin/HEAD without `origin/`, or main."""
    event = os.environ.get("GITHUB_EVENT_PATH")
    if event and os.path.isfile(event):
        try:
            with open(event, encoding="utf-8") as f:
                payload = json.load(f)
        except ValueError as e:
            raise Undecided(f"the event payload is not JSON: {e}")
        if not isinstance(payload, dict):
            raise Undecided("the event payload is not a JSON object")
        name = (payload.get("repository") or {}).get("default_branch")
        if name:
            return name
    ran = git(top, "symbolic-ref", "--short", "refs/remotes/origin/HEAD", check=False)
    if ran.returncode == 0 and ran.stdout.strip().startswith("origin/"):
        return ran.stdout.strip()[len("origin/") :]
    return "main"


def read_settings(top: str, ref: str) -> Settings:
    """The settings as the default branch's commit `ref` states them; never the working tree's copy."""
    if git(top, "rev-parse", "--verify", "--quiet", ref, check=False).returncode != 0:
        raise Undecided(f"{ref} is not known here: fetch the default branch first")
    if git(top, "cat-file", "-e", f"{ref}:{SETTINGS}", check=False).returncode != 0:
        return Settings("reviewed", True)
    text = git(top, "show", f"{ref}:{SETTINGS}").stdout
    try:
        data = json.loads(text)
    except json.JSONDecodeError as e:
        raise Undecided(f"{SETTINGS} on {ref} is not JSON: {e}")
    if not isinstance(data, dict):
        raise Undecided(f"{SETTINGS} on {ref} is not a JSON object")
    stated = data.get("merge-policy", "reviewed")
    paths = data.get("protected-paths", [])
    signers = data.get("signers", [])
    if not isinstance(paths, list):
        raise Undecided(f"{SETTINGS}: protected-paths must be a list of strings")
    if not isinstance(signers, list):
        raise Undecided(f"{SETTINGS}: signers must be a list")
    if not all(isinstance(p, str) for p in paths):
        raise Undecided(f"{SETTINGS}: protected-paths must be a list of strings")
    if not all(isinstance(s, dict) and isinstance(s.get("name"), str) and isinstance(s.get("key"), str) for s in signers):
        raise Undecided(f"{SETTINGS}: each signer must have a name and a key")
    policy = stated if isinstance(stated, str) else json.dumps(stated)
    return Settings(policy, policy in POLICIES, paths, signers)


def glob_regex(glob: str) -> "re.Pattern[str]":
    """A glob as `.github/ci-coverage.py` reads one: `**` spans directories, `*` stays within one."""
    out, i = "", 0
    while i < len(glob):
        if glob.startswith("**/", i):
            out, i = out + "(?:.*/)?", i + 3
        elif glob.startswith("**", i):
            out, i = out + ".*", i + 2
        elif glob[i] == "*":
            out, i = out + "[^/]*", i + 1
        elif glob[i] == "?":
            out, i = out + "[^/]", i + 1
        else:
            out, i = out + re.escape(glob[i]), i + 1
    return re.compile(out + r"\Z")


def merge_base(top: str, ref: str) -> str:
    ran = git(top, "merge-base", "HEAD", ref, check=False)
    if ran.returncode != 0:
        raise Undecided(f"HEAD has no merge base with {ref}")
    return ran.stdout.strip()


PINNED = "refs/gate/default"


def pinned_default(here: str, head: str, default: str) -> str:
    """The default branch of the checkout the gate runs from, fetched into `head` as `PINNED`.

    A pull request's head may come from a fork, whose `origin` is the fork: its own default branch
    would state the settings the change is judged by. So the settings and the merge base are read
    from the repository the gate's own script came from, never from the head's remotes.
    """
    ref = f"refs/remotes/origin/{default}"
    if git(here, "rev-parse", "--verify", "--quiet", ref, check=False).returncode != 0:
        raise Undecided(f"origin/{default} is not known here: fetch the default branch first")
    fetched = git(head, "fetch", "--quiet", "--no-tags", "--no-recurse-submodules", here, f"+{ref}:{PINNED}", check=False)
    if fetched.returncode != 0:
        why = fetched.stderr.strip() or "the gate's own checkout must hold the default branch's full history"
        raise Undecided(f"the default branch could not be read into {head}: {why}")
    if git(head, "rev-parse", "--verify", "--quiet", PINNED, check=False).returncode != 0:
        raise Undecided(f"the default branch could not be read into {head}: the gate's own checkout must hold its full history")
    return PINNED


def changes(top: str, base: str) -> list:
    """What the change touches relative to `base`: committed, uncommitted and untracked files.

    A rename counts under both its names.
    """
    found = []
    out = git(top, "diff", "--name-status", "-M", "-z", base).stdout.split("\0")
    i = 0
    while i < len(out) and out[i]:
        status = out[i]
        if status[0] in "RC":
            old, new = out[i + 1], out[i + 2]
            if status[0] == "R":
                found += [Changed(old, "renames"), Changed(new, "renames")]
            else:
                found.append(Changed(new, "adds"))
            i += 3
        else:
            how = {"A": "adds", "D": "removes"}.get(status[0], "alters")
            found.append(Changed(out[i + 1], how))
            i += 2
    untracked = git(top, "ls-files", "--others", "--exclude-standard", "-z").stdout.split("\0")
    found += [Changed(p, "adds") for p in untracked if p]
    return found


def change_directories(top: str, base: str, changed: list) -> list:
    """The directories under specs/ the change adds: ones with no file at the merge base."""
    dirs = set()
    for c in changed:
        parts = c.path.split("/")
        if len(parts) >= 3 and parts[0] == "specs" and c.how != "removes":
            dirs.add("/".join(parts[:2]))
    return sorted(d for d in dirs if git(top, "cat-file", "-e", f"{base}:{d}", check=False).returncode != 0)


def the_directory(top: str, default: str, explicit: Optional[str]) -> str:
    """The change's directory: `--dir` when given, else the one directory under specs/ the change adds."""
    if explicit:
        path = os.path.relpath(os.path.abspath(explicit), top)
        if not os.path.isfile(os.path.join(top, path, "spec.md")):
            raise Undecided(f"{explicit} holds no spec.md")
        return path
    mb = merge_base(top, f"origin/{default}")
    found = change_directories(top, mb, changes(top, mb))
    if len(found) != 1:
        named = ", ".join(found) or "none"
        raise Undecided(f"the change adds {len(found)} directories under specs/ ({named}): name one with --dir")
    return found[0]


# The parts of a design. A sign-off records each one's digest; the design is any change to them.

REFERENCE = re.compile(r"^\s*-\s+(?:(added|changed|removed)\s+)?`([^`]+\.feature)`:\s*(.+?)\s*$")
SCENARIO_LINE = re.compile(r"^\s*(?:Scenario Outline|Scenario Template|Scenario|Example):\s*(.*?)\s*$")
BOUNDARY = re.compile(r"^\s*(?:Scenario Outline|Scenario Template|Scenario|Example|Background|Rule|Feature):|^\s*@")
CHECKED = re.compile(r"^(\s*- )\[[xX]\]", re.MULTILINE)


def sha256(data: bytes) -> str:
    import hashlib

    return "sha256:" + hashlib.sha256(data).hexdigest()


def read_text(top: str, path: str) -> Optional[str]:
    full = os.path.join(top, path)
    if not os.path.isfile(full):
        return None
    with open(full, encoding="utf-8") as f:
        return f.read()


def named_scenarios(spec: str) -> list:
    """The scenarios a spec names, as (feature file, scenario name); a `removed` one is not named."""
    named = []
    for line in spec.splitlines():
        m = REFERENCE.match(line)
        if m and m.group(1) != "removed":
            named.append((m.group(2), m.group(3)))
    return named


def scenario_text(feature: str, name: str) -> Optional[str]:
    """One scenario's text, from its line to the next scenario, with its file's Background."""
    lines = feature.splitlines()

    def block(start: int) -> list:
        out = [lines[start]]
        for line in lines[start + 1 :]:
            if BOUNDARY.match(line):
                break
            out.append(line)
        return out

    background = []
    for i, line in enumerate(lines):
        if re.match(r"^\s*Background:", line):
            background = block(i)
            break
    for i, line in enumerate(lines):
        m = SCENARIO_LINE.match(line)
        if m and m.group(1) == name:
            return "\n".join(background + block(i)) + "\n"
    return None


def design_parts(top: str, directory: str) -> dict:
    """Each part of the design and its digest; a part that should exist and does not is `missing`."""
    parts = {}
    for name in ("spec.md", "plan.md"):
        text = read_text(top, f"{directory}/{name}")
        parts[name] = sha256(text.encode()) if text is not None else "missing"
    tasks = read_text(top, f"{directory}/tasks.md")
    # Marking a work item done is the build's work, not a change to what was signed.
    parts["tasks.md"] = sha256(CHECKED.sub(r"\1[ ]", tasks).encode()) if tasks is not None else "missing"
    contracts = os.path.join(top, directory, "contracts")
    if os.path.isdir(contracts):
        for dirpath, _, files in os.walk(contracts):
            for f in files:
                full = os.path.join(dirpath, f)
                with open(full, "rb") as fh:
                    parts[os.path.relpath(full, os.path.join(top, directory))] = sha256(fh.read())
    for feature_file, name in named_scenarios(read_text(top, f"{directory}/spec.md") or ""):
        feature = read_text(top, feature_file)
        text = scenario_text(feature, name) if feature is not None else None
        parts[f"{feature_file}#{name}"] = sha256(text.encode()) if text is not None else "missing"
    return dict(sorted(parts.items()))


def design_digest(parts: dict) -> str:
    return sha256("".join(f"{k}\t{v}\n" for k, v in sorted(parts.items())).encode())


def digest(args: argparse.Namespace) -> int:
    top = toplevel(os.getcwd())
    directory = the_directory(top, default_branch(top), args.dir)
    parts = design_parts(top, directory)
    for k, v in parts.items():
        print(f"{k} {v}")
    print(f"design {design_digest(parts)}")
    return 0


# The sign-off: who signed, when, and which design, under a declared signer's key.

NAMESPACE = "sign-off@design-build"
RECORD = "sign-off.json"


def key_material(line: str) -> str:
    """An OpenSSH public key line without its comment: its type and its base64."""
    return " ".join(line.split()[:2])


def public_key_of(path: str) -> str:
    """The public half of a key: the file itself when it is one, its `.pub`, or what ssh-keygen derives."""
    with open(path, encoding="utf-8", errors="replace") as f:
        first = f.readline().strip()
    if first.startswith(("ssh-", "ecdsa-", "sk-")):
        return key_material(first)
    if os.path.isfile(path + ".pub"):
        with open(path + ".pub", encoding="utf-8") as f:
            return key_material(f.read().strip())
    ran = subprocess.run(["ssh-keygen", "-y", "-f", path], capture_output=True, text=True, stdin=subprocess.DEVNULL)
    if ran.returncode != 0:
        raise SignOffRefused(f"the public half of {path} cannot be read: {ran.stderr.strip()}")
    return key_material(ran.stdout.strip())


class SignOffRefused(Exception):
    """No sign-off is recorded: exit 2, saying why."""


def sign_off(args: argparse.Namespace) -> int:
    import datetime

    top = toplevel(os.getcwd())
    default = default_branch(top)
    settings = read_settings(top, f"origin/{default}")
    try:
        if not settings.signers:
            raise SignOffRefused(f"this repository declares no signers (in {SETTINGS} on origin/{default})")
        key = args.key or git(top, "config", "--get", "user.signingkey", check=False).stdout.strip()
        if not key:
            raise SignOffRefused("no key: pass --key, or set git config user.signingkey")
        if key.startswith("key::"):
            raise SignOffRefused("user.signingkey is a literal key: pass the key's file with --key")
        key = os.path.expanduser(key)
        if not os.path.isfile(key):
            raise SignOffRefused(f"the key {key} is not there")
        public = public_key_of(key)
        signer = next((s["name"] for s in settings.signers if key_material(s["key"]) == public), None)
        if signer is None:
            raise SignOffRefused(f"the key {key} is not a signer's: origin/{default} declares " + ", ".join(s["name"] for s in settings.signers))
        directory = the_directory(top, default, args.dir)
        parts = design_parts(top, directory)
        record = {
            "signer": signer,
            "signed-at": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
            "design": {"digest": design_digest(parts), "parts": parts},
        }
        path = os.path.join(top, directory, RECORD)
        for stale in (path, path + ".sig"):
            if os.path.exists(stale):
                os.remove(stale)
        with open(path, "w", encoding="utf-8") as f:
            f.write(json.dumps(record, indent=2, ensure_ascii=False) + "\n")
        try:
            ran = subprocess.run(["ssh-keygen", "-Y", "sign", "-n", NAMESPACE, "-f", key, path], capture_output=True, text=True)
        except FileNotFoundError:
            ran = None
        if ran is None or ran.returncode != 0 or not os.path.isfile(path + ".sig"):
            for written in (path, path + ".sig"):
                if os.path.exists(written):
                    os.remove(written)
            raise SignOffRefused("the signature could not be made: " + (ran.stderr.strip() if ran else "ssh-keygen is not on PATH"))
    except SignOffRefused as e:
        print(f"no sign-off recorded: {e}", file=sys.stderr)
        return 2
    print(f"signed off by {signer} at {record['signed-at']}")
    print(f"design {record['design']['digest']}")
    print(f"recorded in {directory}/{RECORD} and {directory}/{RECORD}.sig; commit both")
    return 0


@dataclass
class Judged:
    """What `decide` found: everything the reasons and `check` need to say it."""

    top: str
    default: str
    base: str
    settings: Settings
    merge_base: str
    changed: list
    directories: list


def judge(head: Optional[str], base: Optional[str]) -> Judged:
    top = toplevel(head or os.getcwd())
    here = toplevel(os.getcwd())
    if head and os.path.realpath(here) != os.path.realpath(top):
        default = default_branch(here)
        ref = pinned_default(here, top, default)
    else:
        default = default_branch(top)
        ref = f"origin/{default}"
    settings = read_settings(top, ref)
    target = base or os.environ.get("GITHUB_BASE_REF") or default
    if not settings.known or settings.policy == "reviewed":
        return Judged(top, default, target, settings, "", [], [])
    mb = merge_base(top, ref)
    changed = changes(top, mb)
    return Judged(top, default, target, settings, mb, changed, change_directories(top, mb, changed))


def verify(top: str, directory: str, record: dict, signers: list) -> Optional[str]:
    """Why the sign-off's signature does not hold, or None when it does.

    Each declared signer is written under a principal of its position, `signer-<n>`: a principal is
    a pattern, and a name such as `*` would otherwise match every key.
    """
    import tempfile

    path = os.path.join(top, directory, RECORD)
    if not os.path.isfile(path + ".sig"):
        return f"{directory}/{RECORD} carries no signature"
    name = record.get("signer")
    index = next((i for i, s in enumerate(signers) if s["name"] == name), None)
    if index is None:
        return f"the sign-off names {json.dumps(name)}, who is not a signer the default branch declares"
    with tempfile.TemporaryDirectory() as tmp:
        allowed = os.path.join(tmp, "allowed_signers")
        with open(allowed, "w", encoding="utf-8") as f:
            f.write(f"signer-{index} {key_material(signers[index]['key'])}\n")
        try:
            with open(path, "rb") as message:
                ran = subprocess.run(
                    ["ssh-keygen", "-Y", "verify", "-f", allowed, "-I", f"signer-{index}", "-n", NAMESPACE, "-s", path + ".sig"],
                    stdin=message,
                    capture_output=True,
                    text=True,
                )
        except FileNotFoundError:
            raise Undecided("ssh-keygen is not on PATH")
    if ran.returncode != 0:
        return f"the signature on {directory}/{RECORD} does not verify as {name}'s"
    return None


FINDING_KINDS = {"blocking", "should fix", "nits", "questions"}
# A resolution line, plain or as a nested bullet: `Resolved: …`, `  - Declined: …`, and the split
# form `Resolved for one part: … Declined for another: …`. The worst outcome a line names stands.
RESOLUTION_LINE = re.compile(r"^\s*(?:-\s+)?(Resolved|Declined|Answered|Left)\b[^:\n]*:")
OUTCOME = re.compile(r"\b(Resolved|Declined|Answered|Left)(?: for [^:\n]+)?:")
WORST_FIRST = ("Left", "Declined", "Answered", "Resolved")


def findings(review: str) -> list:
    """Each finding of a review as (kind, first line, resolution or None), in every round.

    A finding is a top-level bullet under a Blocking, Should fix, Nits or Questions heading; its
    resolution is the first line under it that starts Resolved:, Declined:, Answered: or Left:.
    """
    found, kind, current = [], None, None
    for line in review.splitlines():
        if line.startswith("#"):
            heading = line.lstrip("#").strip().lower()
            kind = heading if heading in FINDING_KINDS else None
            current = None
        elif kind and line.startswith("- "):
            current = [kind, line[2:].strip(), None]
            found.append(current)
        elif current is not None and current[2] is None and RESOLUTION_LINE.match(line):
            named = set(OUTCOME.findall(line))
            current[2] = next(o for o in WORST_FIRST if o in named)
    return [tuple(f) for f in found]


UNDONE = re.compile(r"^\s*- \[ \]\s+(\S+)", re.MULTILINE)


def short(text: str, n: int = 100) -> str:
    return text if len(text) <= n else text[: n - 1] + "…"


def decide(j: Judged) -> list:
    """Every reason the change is held for, in the order of REASONS; one entry per reason."""
    found = {}

    def hold(rid: str, subject: str) -> None:
        found.setdefault(rid, []).append(subject)

    if len(j.directories) != 1:
        named = ", ".join(j.directories)
        hold("no-change-directory", f"the change adds {len(j.directories)} directories under specs/" + (f" ({named})" if named else ""))
    else:
        d = j.directories[0]
        text = read_text(j.top, f"{d}/{RECORD}")
        if text is None:
            hold("not-signed-off", f"{d} has no sign-off")
        else:
            try:
                record = json.loads(text)
                recorded = record["design"]["parts"]
                if not isinstance(recorded, dict):
                    raise ValueError
            except (ValueError, KeyError, TypeError):
                record, recorded = None, None
                hold("signature", f"{d}/{RECORD} is not a sign-off the gate can read")
            if record is not None:
                now = design_parts(j.top, d)
                differ = sorted(k for k in set(now) | set(recorded) if now.get(k) != recorded.get(k))
                if differ:
                    hold("design-changed", "changed since the sign-off: " + ", ".join(differ))
                why = verify(j.top, d, record, j.settings.signers)
                if why:
                    hold("signature", why)
        tasks = read_text(j.top, f"{d}/tasks.md")
        if tasks is None:
            hold("work-item-not-done", f"{d} holds no tasks.md")
        else:
            for item in UNDONE.findall(tasks):
                hold("work-item-not-done", f"{item} is not done")
        review = read_text(j.top, f"{d}/review.md")
        if review is None:
            hold("review-missing", f"{d} holds no review.md")
        else:
            for kind, first, resolution in findings(review):
                if resolution is None:
                    hold("review-missing", f"no resolution: {short(first)}")
                elif kind in ("blocking", "should fix") and resolution in ("Declined", "Answered", "Left"):
                    hold("finding-not-fixed", f"{kind}, {resolution.lower()}: {short(first)}")
    for c in j.changed:
        for pattern in j.settings.protected_paths:
            if glob_regex(pattern).match(c.path):
                hold("protected-path", f"{c.path} ({c.how}) is under {pattern}")
        if c.path == SETTINGS:
            hold("settings-altered", f"{SETTINGS} ({c.how})")
    if j.base != j.default:
        hold("base-not-default", f"the base is {j.base}, not {j.default}")
    return [Reason(rid, "; ".join(found[rid])) for rid, _, _ in REASONS if rid in found]


READ_LABEL = "read-by-a-person"
COLLABORATORS = {"OWNER", "MEMBER", "COLLABORATOR"}


def gh_lines(*args: str) -> list:
    try:
        ran = subprocess.run(["gh", "api", "--paginate", *args], capture_output=True, text=True)
    except FileNotFoundError:
        raise Undecided("gh is not on PATH: the pull request's labels and reviews cannot be read")
    if ran.returncode != 0:
        raise Undecided(f"gh api {args[0]} failed: {ran.stderr.strip()}")
    return [line for line in ran.stdout.splitlines() if line.strip()]


def marked_read() -> Optional[str]:
    """Who marked the pull request read, and how; None when nobody has. Reads, never writes.

    Marked read is the label `read-by-a-person`, or an approval of the head commit as the latest
    review of a collaborator who is not the pull request's author. An approval of an earlier commit
    read what was there then, so a commit pushed since it is unread. The label stands until removed.
    """
    event = os.environ.get("GITHUB_EVENT_PATH")
    if not event or not os.path.isfile(event):
        raise Undecided("--pull-request needs GITHUB_EVENT_PATH: it is for the gate's job on GitHub")
    try:
        with open(event, encoding="utf-8") as f:
            payload = json.load(f)
    except ValueError as e:
        raise Undecided(f"the event payload is not JSON: {e}")
    if not isinstance(payload, dict):
        raise Undecided("the event payload is not a JSON object")
    pr = payload.get("pull_request") or {}
    repo = (payload.get("repository") or {}).get("full_name")
    number, author = pr.get("number"), (pr.get("user") or {}).get("login")
    head = (pr.get("head") or {}).get("sha")
    if not repo or not number:
        raise Undecided("the event names no pull request")
    labels = gh_lines(f"repos/{repo}/issues/{number}/labels", "--jq", ".[].name")
    if READ_LABEL in labels:
        events = gh_lines(
            f"repos/{repo}/issues/{number}/events",
            "--jq",
            f'.[] | select(.event == "labeled" and .label.name == "{READ_LABEL}") | .actor.login',
        )
        return f"marked read by {events[-1] if events else 'a person'} (label {READ_LABEL})"
    latest = {}
    for line in gh_lines(
        f"repos/{repo}/pulls/{number}/reviews",
        "--jq",
        ".[] | {login: .user.login, state: .state, association: .author_association, commit: .commit_id}",
    ):
        review = json.loads(line)
        if review["state"] in ("APPROVED", "CHANGES_REQUESTED", "DISMISSED"):
            latest[review["login"]] = review
    for login, review in latest.items():
        on_head = review.get("commit") == head
        if login != author and review["association"] in COLLABORATORS and review["state"] == "APPROVED" and on_head:
            return f"marked read by {login} (approving review)"
    return None


def check(args: argparse.Namespace) -> int:
    j = judge(args.head, args.base)
    lines = []
    if not j.settings.known:
        lines.append(f'"{j.settings.policy}" is not a merge policy; treated as reviewed')
    if j.settings.policy != "gated":
        lines += ["merge policy: reviewed", "passed"]
        return say(lines, 0)
    lines.append("merge policy: gated")
    reasons = decide(j)
    if not reasons:
        return say(lines + ["passed"], 0)
    lines.append(f"held for a person: {len(reasons)} reason{'s' if len(reasons) > 1 else ''}")
    for r in reasons:
        lines.append(f"- {r.id}: {r.subject}")
        lines.append(f"  {'taken on' if REMOVES[r.id].startswith('a person') else 'removes it'}: {REMOVES[r.id]}")
    if args.pull_request:
        # Marking read changes nothing the tree decides: the reasons stand, and the build, which
        # runs the gate on a checkout, still sees the change held and never asks for its merge.
        who = marked_read()
        if who:
            return say(lines + [who], 0)
    return say(lines, 1)


def say(lines: list, code: int) -> int:
    """Print the answer, and add it to the job's summary on GitHub."""
    text = "\n".join(lines)
    print(text)
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as f:
            f.write("## The gate\n\n```text\n" + text + "\n```\n")
    return code


def main(argv: list) -> int:
    parser = argparse.ArgumentParser(prog="gate.py", description=__doc__.splitlines()[0])
    sub = parser.add_subparsers(dest="command", required=True)

    p_check = sub.add_parser("check", help="whether the change may merge without a person")
    p_check.add_argument("--base", help="the branch the change merges into (default: the default branch)")
    p_check.add_argument("--head", help="the checkout to judge, when not this one")
    p_check.add_argument("--pull-request", action="store_true", help="when held, ask GitHub whether a person marked it read")

    p_sign = sub.add_parser("sign-off", help="sign off the design, under a declared signer's key")
    p_sign.add_argument("--key", help="the private key to sign with (default: git config user.signingkey)")
    p_sign.add_argument("--dir", help="the change's directory, when it cannot be found")

    p_digest = sub.add_parser("digest", help="the parts of the design and their digests")
    p_digest.add_argument("--dir", help="the change's directory, when it cannot be found")

    sub.add_parser("reasons", help="the reasons the gate holds a change for")

    args = parser.parse_args(argv)
    try:
        if args.command == "reasons":
            for rid, says, _ in REASONS:
                print(f"{rid}\t{says}")
            return 0
        if args.command == "check":
            return check(args)
        if args.command == "digest":
            return digest(args)
        return sign_off(args)
    except Undecided as e:
        print(f"the gate cannot decide: {e}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
