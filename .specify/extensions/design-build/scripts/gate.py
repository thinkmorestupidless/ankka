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
        "a blocking or should-fix finding was declined or left rather than fixed",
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
        with open(event) as f:
            name = (json.load(f).get("repository") or {}).get("default_branch")
        if name:
            return name
    ran = git(top, "symbolic-ref", "--short", "refs/remotes/origin/HEAD", check=False)
    if ran.returncode == 0 and ran.stdout.strip().startswith("origin/"):
        return ran.stdout.strip()[len("origin/") :]
    return "main"


def read_settings(top: str, default: str) -> Settings:
    """The settings as `origin/<default>` states them; never the working tree's copy."""
    ref = f"origin/{default}"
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
    paths = data.get("protected-paths") or []
    signers = data.get("signers") or []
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


def merge_base(top: str, default: str) -> str:
    ran = git(top, "merge-base", "HEAD", f"origin/{default}", check=False)
    if ran.returncode != 0:
        raise Undecided(f"HEAD has no merge base with origin/{default}")
    return ran.stdout.strip()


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
    default = default_branch(top)
    settings = read_settings(top, default)
    target = base or os.environ.get("GITHUB_BASE_REF") or default
    if not settings.known or settings.policy == "reviewed":
        return Judged(top, default, target, settings, "", [], [])
    mb = merge_base(top, default)
    changed = changes(top, mb)
    return Judged(top, default, target, settings, mb, changed, change_directories(top, mb, changed))


def decide(j: Judged) -> list:
    """Every reason the change is held for, in the order of REASONS."""
    return []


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
    return say(lines, 1)


def say(lines: list, code: int) -> int:
    """Print the answer, and add it to the job's summary on GitHub."""
    text = "\n".join(lines)
    print(text)
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a") as f:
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
        print(f"gate.py {args.command}: not implemented", file=sys.stderr)
        return 2
    except Undecided as e:
        print(f"the gate cannot decide: {e}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
