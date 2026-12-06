# Contributing to ankka

Contributions are welcome: a bug report, a fix, a documentation correction, a new language SDK.
This page says how one reaches `main`.

A vulnerability is not reported here. See [`SECURITY.md`](SECURITY.md).

## Before you write code

- **A bug or a small fix**: open an issue, or go straight to a pull request when the fix is its own
  explanation.
- **Anything that adds or changes behaviour**: open an issue first and wait for an answer. A feature
  lands as a specification under `specs/` before its code, and the design is the maintainers' to
  agree. A pull request that arrives with an undiscussed feature is likely to be declined, however
  good the code.
- Read [`docs/reference/limitations.md`](docs/reference/limitations.md). What it lists is known, and
  some of it is deliberate.

## Set up

Docker is required: the integration suites start Postgres and Kafka in containers. JDK 21 and sbt
build the platform; the language SDKs each need their own toolchain, and only when you touch them.

```bash
git config core.hooksPath .githooks       # once per clone: formatting and commit message checks
sbt -Dankka.cluster.tests=off test        # everything but the Kubernetes suites; about a minute
sbt scalafmtAll scalafmtSbt               # format
just docs                                 # check every documentation page and build the site
just features                             # check the living features, the glossary and the specs
```

[`CLAUDE.md`](CLAUDE.md) has every command, the architecture and the rules that hold anywhere in the
tree. Each area has a file of its own traps under [`.claude/rules/`](.claude/rules): read the one for
the area before changing it. Both are written for a coding agent and read as well by a person.
Documentation has its own page, [Writing documentation](docs/contributing/documentation.md), and so
does [Adding a language SDK](docs/contributing/language-sdks.md).

## The change

- One concern per pull request. A refactor that a fix does not need is a second pull request.
- A change in behaviour comes with a test that fails without it.
- The build is warning-free by construction (`-Werror`), and tests are serialised on purpose.
- A wire name, a stored event, a column or a protocol message is a compatibility boundary. Say in
  the pull request when you touch one.
- Public documentation under `docs/` follows the
  [documentation rules](docs/reference/documentation-rules.md).

## Commits

Every commit message is a [Conventional Commit](https://www.conventionalcommits.org/en/v1.0.0/):
`<type>(<scope>): <description>`, under 72 characters, the description in lower case with no
trailing period. The scope is the area (`fix(operator): ...`, `docs: ...`). The commit hook refuses
anything else and says what to write.

## Sign your work

ankka takes contributions under the
[Developer Certificate of Origin](https://developercertificate.org/), version 1.1. There is no
contributor licence agreement to sign. Instead, every commit in your pull request carries a line
that says you have the right to submit it under the repository's licence:

```text
Signed-off-by: Your Name <you@example.com>
```

`git commit -s` adds it from your git identity. Use your real name and an address you can be
reached at. By adding the line you certify the four statements of the certificate for that commit,
whoever or whatever wrote the code. A pull request with an unsigned commit is not merged;
`git rebase --signoff main` signs every commit of a branch.

Your contribution is licensed under [Apache 2.0](LICENSE.md), as the rest of the repository is,
and you keep its copyright.

## The pull request

- The title is a Conventional Commits header: it becomes the one commit on `main`, since pull
  requests are squashed.
- The body follows the [template](.github/pull_request_template.md): why, what changed, what was
  left out, how it is tested, the risk.
- CI runs the jobs for the parts of the tree you touched. The suites that need a Kubernetes cluster
  do not run on a pull request; a maintainer runs them on your branch when the change calls for it.
- A maintainer reviews and merges. Expect questions about the reason before the code.
