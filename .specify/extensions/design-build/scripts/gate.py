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
import sys


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(prog="gate.py", description=__doc__.splitlines()[0])
    sub = parser.add_subparsers(dest="command", required=True)

    check = sub.add_parser("check", help="whether the change may merge without a person")
    check.add_argument("--base", help="the branch the change merges into (default: the default branch)")
    check.add_argument("--head", help="the checkout to judge, when not this one")
    check.add_argument("--pull-request", action="store_true", help="when held, ask GitHub whether a person marked it read")

    sign = sub.add_parser("sign-off", help="sign off the design, under a declared signer's key")
    sign.add_argument("--key", help="the private key to sign with (default: git config user.signingkey)")
    sign.add_argument("--dir", help="the change's directory, when it cannot be found")

    digest = sub.add_parser("digest", help="the parts of the design and their digests")
    digest.add_argument("--dir", help="the change's directory, when it cannot be found")

    sub.add_parser("reasons", help="the reasons the gate holds a change for")

    args = parser.parse_args(argv)
    print(f"gate.py {args.command}: not implemented", file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
