---
paths:
  - "build.sbt"
  - "project/**"
  - ".github/**"
  - "ankka.g8/**"
  - "homebrew/**"
  - "action/**"
  - "cli/src/main/templates/**"
  - "cli/native-smoke.sh"
  - "cli/src/main/resources/META-INF/**"
  - "sdks/*/package.json"
  - "sdks/python/pyproject.toml"
  - "sdks/rust/ankka/Cargo.toml"
  - "console/package/package.json"
---

# The build, the templates and publishing

## Publishing

Twelve modules are published as `cloud.ankka:ankka-<module>_3`. Eleven are libraries a
*service* depends on — `core`, `sdk`, `runtime`, `http`, `grpc`, `auth-oidc`, `agent`, `mcp`, `testkit`,
`telemetry-otlp`, and `graph-sink`, the graph sink a service registers to keep a `GraphStore` in step
with a delta topic, with the in-memory reference store (a store over a database, and a deployable
image, is ankka-contrib's: `neo4j-graph-store` and `ankka-graph-sink-neo4j`);
`ankka-grpc` names grpc-java directly in its POM and no ScalaPB, which is the developer's build's, and a
service adds `auth-oidc` only when it has users of its own whose tokens it verifies, which is why it is
a module and not part of `http` (feature 022), and `telemetry-otlp` is a module so that the
OpenTelemetry SDK reaches a service only through it (feature 026). `mcp` is a module because an MCP
endpoint needs `http` and `agent` and neither may see the other, the direction `grpc` took (feature
054); it brings `auth-oidc` with it, and the template carries it as a commented line beside
`auth-oidc`'s. The twelfth, `controlplane-api`, is for a *client of the
control plane*: the hosted product in `ankka-cloud` provisions organizations through it (feature 011),
and a client that redefined the wire types by hand would drift from them. It still depends on `core`
alone, and its POM's compile scope says so. `templateArtifacts` names eight, the template being a
service: its own template carries no gRPC, and the suite's last case adds a gRPC endpoint to the
expansion as the documentation says to (FR-040 of feature 020), so `ankka-grpc` must resolve locally
too, and the template names `telemetry-otlp`, so a project it makes exports when deployed. The template has no users, so `auth-oidc` is a commented line in it and is not among the eight. Everything else (`crd`,
`operator`, `controlplane`, `cli`, the samples, root) carries `publish / skip := true`: a
platform-side jar cannot reach a repository by accident, and "these are not libraries" is a build
fact rather than a note.

Three more are the **Java SDK** (feature 058): `ankka-java`, `ankka-java-agent`, `ankka-java-testkit`,
with no `_3` (`crossPaths := false`), published by the same `ci-release` as the twelve. The **Kotlin SDK**
(`ankka-kotlin`, `-agent`, `-testkit`) is a Gradle build in `sdks/kotlin`, not an sbt module, so it ships
from the release workflow's own `sdk-kotlin` job after `publish`: it publishes the JVM modules to `~/.m2`
at the tag's version (`cli/templateArtifacts`), writes the tag into `gradle.properties`' two `0.0.0`
lines in its checkout, runs `./gradlew check`, signs into `build/staging` with the same PGP key
(`ORG_GRADLE_PROJECT_signingKey`, the base64 of `PGP_SECRET` decoded) and publishes that directory with
`.github/maven-publish.sh`, as `publish` does sbt's. Its guard asks maven.ankka.cloud for
`ankka-kotlin/<version>.pom`. Locally, `sdks/kotlin/gradlew-this-commit.sh` (`just kotlin`) runs the
Gradle build against this commit's Java SDK; `publishToMavenLocal -Pversion=<v>` is what the Kotlin
template suite resolves.

```bash
sbt publishLocal                     # the development loop: ~/.ivy2/local, the twelve and the Java SDK
sbt 'show version'                   # sbt-dynver: 0.2.0 at tag v0.2.0; 0.2.0+3-sha-SNAPSHOT past it; dirty tree → -SNAPSHOT
sbt -Dankka.release.local=/tmp/repo publishSigned   # the release path against a directory, with a throwaway key
git tag v0.2.0 && git push --tags    # the only thing that publishes; the workflow stages it for approval
```

**Only a tag publishes anything.** The workflow no longer runs on pushes to `main`: the portal's
snapshot repository answers 403 for this namespace (claimed through legacy OSSRH in 2023, and
snapshot publishing there is a separate entitlement from releases), so every commit was a red
build — which is how a real failure goes unnoticed. Snapshots are `sbt publishLocal` now, which is
what the samples and `TemplateSuite` resolve anyway.

**Nothing in the build may write to a tracked file during `publish`.** A `templateVersion` task
used to rewrite `ankka.g8`'s `default.properties` from `version.value`, hung off `core`'s
`publish` and `publishLocal`. It only writes for a non-SNAPSHOT version, so it never fired locally
and always fired on a tag: it dirtied the tree, dynver appended a timestamp and `-SNAPSHOT`,
`ci-release` (which reloads the build before publishing) re-derived the version from the dirtied
tree, and the release went to the snapshot repository — 403, on a namespace with no snapshot
entitlement. Three tagged attempts failed that way. The write was useless besides: the `template`
job checks the repository out afresh, so the publish job's workspace never reached the template
that is pushed. The version is now written by that job, immediately before `git subtree split`.

**The libraries are published at `https://maven.ankka.cloud`** (2026-12-15): the files of
`ankka-cloud/maven`, served by GitHub Pages. `ci-release` signs the modules into a directory
(`-Dankka.release.local`, with `CI_SONATYPE_RELEASE: version` in place of the upload), and
`.github/maven-publish.sh` pushes that directory's new versions and waits until every file is served.
GitHub Packages was declined because it asks for a token to download a public package, so no
project `ankka init` writes would build on a machine without one. A bucket was declined because a
domain of one's own over HTTPS needs a load balancer in front of it, and build tools refuse plain HTTP.
Pages allows about 1 GB, so the Scala modules' `-javadoc.jar` is published empty.

**Maven Central is the second destination, off until the repository variable `PUBLISH_TO_CENTRAL` is
`true`.** Central limits what an organisation publishes in a calendar month (about 78 MB, 7 uploads and
1,167 files; a release was 38 MB, 2 uploads and 450 files). **An upload answered 201 is not a
release**: v0.20.1's run was green and no library of it ever appeared, for nine days unnoticed, because
the job asked only whether the bundle was accepted. `.github/central-upload.sh` asks for the
deployment's state and fails on `FAILED`; `maven-publish.sh` fails on any file not served. Nothing
published is ever changed or removed, in either place.

**A re-run of the tag finishes a release.** Both publishing jobs first ask whether the version is
served and build nothing when it is, and `maven-repository.py add` leaves a version that is there as it
is, so a run cut off between the two pushes publishes only what is missing. An upload to Maven Central
that failed is not made again by a re-run, because the version is served by then: run
`.github/central-upload.sh` by hand on the files of `ankka-cloud/maven`.

**There is no `ThisBuild / version`, and there must never be one.** The version comes from the
git tag through `sbt-dynver`; a version set in the build silently overrides the tag, which is the
one thing a release must not do. A *dirty tree* does the same thing quietly: dynver appends a
timestamp and `-SNAPSHOT`, and `ci-release` then takes the snapshot path, so a tag publishes a
snapshot and no release. That is what the first `v0.1.0` did — and the tree was not really dirty,
`git describe --dirty` was reporting stale index stat info after the runner's forced checkout.
The workflow runs `git update-index --refresh` and refuses to build from a tree that is still
dirty, rather than shipping a snapshot named like a release. `ankka.core.BuildInfo.version` carries the same value into code
— the CLI prints it, the control plane compares an application's declared runtime against it.

**The template** is `ankka.g8/` — a Giter8 template, tested by `cli`'s `TemplateSuite`, which
publishes locally, expands it into a temp directory through the real `ankka init`, and runs the
expansion's own `sbt test` and image build as subprocesses (`-Dankka.template.tests=off` skips
it; it needs `sbt` on `PATH` and Docker). CI runs it in its own `template-scala` job, once under
each sbt launcher line, because `sbt new` runs outside any build and the launcher is what expands
it. A template suite whose language is *named* in `-Dankka.template.tests` fails when its tools are
missing rather than skipping: a job that asked for it would otherwise report green having run
nothing (`TemplateSwitch.skip`). For Scala `ankka init` shells out to `sbt new` and carries
no template of its own; it passes its `BuildInfo.version` as `--ankka_version`. The directory is
named `ankka.g8` because sbt's Giter8 resolver only accepts `owner/repo.g8` and
`file://…/x.g8` — a template in a subdirectory of another repository cannot be reached by `sbt
new` at all, which is why the release workflow subtree-pushes it to `ankka-cloud/ankka.g8`.

**The Python, TypeScript and Rust templates are the CLI's own**, in `cli/src/main/templates/{python,
typescript,rust,common}`, rendered by `ankka init --language` (`Scaffold`). The Rust template's
`.cargo/config.toml` defines `cargo module` (the release build for `wasm32-unknown-unknown`) rather
than setting a build target, so a plain `cargo test` in the project still runs natively. Neither language has a template
tool its developers all have, so there is no second front door to drift from, and the template is
always the CLI's version. The build copies each language's files, `common/` (the compose file) and the
rendered skills from `marketplace/` onto the classpath with an `index.txt` — walked by hand, because
`unmanagedResources` drops hidden files and a template is mostly `.github/`, `.claude/` and
`.gitignore` — and the native image carries them by the `ankka/templates/**` glob, which
`native-smoke.sh` checks by rendering both. Rendering replaces exact tokens (`{{name}}`, `{{module}}`,
`{{ankka_version}}`, `{{protocol_version}}`) and nothing else, so `${{ … }}` in a workflow needs no
escaping — the opposite of the Giter8 trap. Two things a template must get right that no compiler
checks: **an event type starts as a union**, because the Python codec writes a lone dataclass with no
`type` field and a union's members with one, so a one-event service that later gains a second would
change the stored format of the events it already has; and **the schema comes out of the sidecar
image** (the compose file's `schema` service copies `/opt/docker/ddl`, as the testkits do), so a
project holds no DDL to fall out of step with its sidecar. `PythonTemplateSuite` and
`TypeScriptTemplateSuite` render through `Main.run`, assert the pin names the CLI's version, point it at
this repository's SDK, and run the project's own type check and tests — insisting nothing skipped. A
released SDK's testkit, and a generated project's compose file, start
`ghcr.io/ankka-cloud/ankka-sidecar:<version>`; an unreleased SDK (0.0.0) starts
`ankka-sidecar:latest`, so the suites and the SDK jobs test against the sidecar of the same commit. `-Dankka.template.tests` takes `off`, or a list of
languages (`python`, `typescript,scala`); only `scala` pays for the local publish, which is how each SDK
job in CI runs its own template's suite against the SDK and sidecar it just built. **A list naming
`java` or `kotlin` with `scala` publishes to Maven only** (2026-11-18): `templateArtifacts` takes the
Maven branch and skips the Ivy one, so `TemplateSuite`'s cases that build the expansion fail on
`Error downloading ankka-http_3:<version>`. Run the Scala template suite in an sbt run of its own.

**Every project `ankka init` makes carries a `.mcp.json`** naming `ankka mcp` by command (in `common/`
and in `ankka.g8/`), and `ankka mcp install` (`cli/mcp/McpInstall`) writes the same entry — the template
suites assert the two agree. Two choices there are deliberate. It never edits `~/.claude.json`: for
Claude Code in every project it runs `claude mcp add --scope user`, because that file is Claude Code's
to write, and its tests drive that branch through a scripted runner so they never touch the developer's
own. And no template pre-approves the project's server (`enabledMcpjsonServers`): Claude Code asks each
person once, and a repository that could start a program without asking could start any. Claude
Desktop's file is `-Dankka.claude.desktop.config`-overridable for the same reason `-Dankka.config` is.

**The CLI ships as a native executable per platform**, from the release workflow's `cli-native`
matrix: GraalVM's `native-image` over the same jar, one runner per platform because it cannot
cross-compile (`linux-x64`, `linux-arm64`, `macos-arm64`, `macos-x64`), each attached to the tag's
release as `ankka-cli-<version>-<platform>.tar.gz` with a `.sha256`. It waits for `cli`, which creates
the release and attaches the JVM build as a zip (`cli/Universal/packageBin`, a JDK 21 its only need) —
the install route for any platform without a native build. The Linux legs build on Ubuntu 22.04
because the binary links the build machine's glibc; none runs on musl. What the image must carry is
declared in the jar, in `cli/src/main/resources/META-INF/native-image/`, and **a missing resource is
not a build failure**: the first image built without the resource globs served `ankka mcp` with zero
pages and no error. So the job runs `cli/native-smoke.sh` on each binary, which asks it for the docs
and the console's files, and a new resource the CLI reads needs a glob there. **The `ci` workflow builds
and smoke-tests it too**, on `linux-x64` and `macos-arm64`, for any pull request touching the CLI, the
modules it is built from, or the docs and skills its jar carries (its `cli-native` job, behind a
`cli-native` summary), so a defect only the native image has fails the pull request, not the tag.

**The GitHub Action ships as its own repository.** `action/` is a composite action, subtree-pushed to
`ankka-cloud/ankka-action` by the release workflow's `action` job exactly as `ankka.g8/`,
`marketplace/` and `homebrew/` are pushed, and the job then moves the `v<version>` and `v<major>` tags
so `uses: ankka-cloud/ankka-action@v1` resolves. It installs the native build for the runner,
chosen from `RUNNER_OS`/`RUNNER_ARCH` (a Windows runner is refused before any download), and
**refuses to install without a published checksum** — an action that silently skipped verification when
the `.sha256` was missing would verify nothing on exactly the release where something went wrong. It
needs no Java. The job waits for `cli-native`, so no action is published pointing at assets that do
not exist yet.

**The CLI ships through Homebrew**, from `ankka-cloud/homebrew-tap` (`brew install
ankka-cloud/tap/ankka`). The formula is canonical in `homebrew/Formula/ankka.rb` with version
`0.0.0` and four checksums of zeros, one per platform in `on_macos`/`on_linux` × `on_arm`/`on_intel`
blocks, each line ending in a comment naming its platform — deliberate, like the plugin's `0.0.0`. The
release workflow's `homebrew` job waits for every leg of `cli-native`, reads each `.sha256` from the
release, writes the version and each checksum onto the line naming its platform, refuses to push if a
placeholder survives, then clones the tap, writes `Formula/ankka.rb` and the README, and pushes an
ordinary commit with one fetch-and-rebase retry — the way the marketplace goes, never a subtree
force-push: the tap holds other projects' formulae (ankka-flow's among them), and a force push would
erase them. `HomebrewFormulaSuite` pins the placeholders and the comments the job's `sed` matches.
The formula needs no JDK. `brew audit --strict` passes, and the proof of the whole thing is a throwaway
local tap (`brew tap-new`) pointed at a locally built tarball by `file://` URL — with the test formula
renamed and `keg_only` if a real `ankka` is installed, and `HOMEBREW_NO_AUTOREMOVE=1` on the uninstall:
removing a test formula once auto-removed the JDK an installed `ankka` from an untapped tap needed.

**The images ship through GitHub Container Registry**, public: `ghcr.io/ankka-cloud/<image>`
for the operator, the control plane, the sidecar, the proxy, the storage mover (feature 039), the
console and the shopping cart sample, from the release
workflow's `images` job, pushed with the workflow's own token (each image's
`org.opencontainers.image.source` label links its package to this repository). Public because a Python
or TypeScript developer runs the sidecar on their own machine. **A package ghcr.io has not seen before
is created private**, so the job asks ghcr.io for each image with no credential and fails, naming the
package's settings page, until it is made public — once per package. **The clusters do not pull from
ghcr.io**: they pull through `europe-west2-docker.pkg.dev/ankka-ops/ghcr`, an Artifact Registry remote
repository caching it (ankka-deployments, `modules/artifact-registry`), whose paths mirror ghcr.io's.
In-region, and a cached version is still served when ghcr.io is down — but a version is cached only
once something pulls it, so the job ends by pulling every image through the cache as the release
identity and comparing the digests. One registry is published to, so the two cannot drift. The
standard `ankka-ops/ankka` repository holds releases up to 0.6.4 and is written to no longer.

**Every image is published for both architectures under one tag** (feature 049): `linux/amd64` and
`linux/arm64`, one manifest list per tag. `ANKKA_IMAGE_PLATFORMS=linux/amd64,linux/arm64` is set by
the release workflow's `images` job and by nothing else, and `build.sbt`'s `imagePlatforms` feeds it
to sbt-native-packager's `dockerBuildxPlatforms`. In 1.11.7 `Docker/publish` runs the ordinary
single-platform `publishLocal` first and then `docker buildx build --platform … --push` with every
alias, and `publishLocal` never reads the setting — so `sbt docker:publishLocal`, `kind load` and the
suites' image builds are untouched, and a multi-platform image cannot be loaded into a daemon anyway.
A build with the variable set and no `DOCKER_REPOSITORY` refuses at load, naming both. The console is
built with the same buildx command, its build stage on `$BUILDPLATFORM` so `npm ci` runs natively
once. The job then reads each tag's manifest list back from ghcr.io and fails naming the platform an
image lacks (attestation entries show as `unknown/unknown` and are ignored), and warms the clusters'
cache once per platform, because a pull fetches the puller's architecture alone. The template's build
reads the same variable and its deploy workflow sets it. `WorkflowShapeSuite` pins all of this and the
cluster workflow's two legs. Traps: buildx's default `docker` driver cannot push a multi-platform
image (`docker/setup-buildx-action` makes a `docker-container` one; locally `docker buildx create
--use`); and `imagetools inspect --format` over `.Manifest.Manifests` is the read that sees platforms,
`docker manifest inspect` needs the image pulled first.

**The k3s suites run on both architectures** (`cluster.yml`): `.github/cluster-suites.py` lists each
suite once per architecture with its runner (`ubuntu-24.04`, `ubuntu-24.04-arm`), each leg builds its
own images natively, and a job is named `<Suite> (<arch>)`, or `<Suite>: <shard> (<arch>)` for a suite
the script's `SHARDS` runs as several jobs. `-f arch=arm64` narrows a run to one leg.

**The Python SDK ships through PyPI**, as the package `ankka`, from the release workflow's `sdk-python`
job. Its version is `__version__` in `sdks/python/src/ankka/__init__.py` — `0.0.0` in the tree, like the
formula and the plugin, and read by hatchling as the package version (`dynamic = ["version"]`) so there
is one placeholder for the job's `sed` to rewrite and one value the SDK reports to the sidecar in
discovery. The job generates the stubs from the tag's `protocol/`, builds with `uv build`, imports the
wheel from an isolated interpreter (`uv run --isolated --no-project --with dist/*.whl`) and uploads with
`pypa/gh-action-pypi-publish` under **trusted publishing** — no token, the same OIDC shape as the images
job. The one action outside the repository is registering the publisher on PyPI (project `ankka`,
workflow `release.yml`, environment `pypi`). The `ci` workflow builds and smoke-imports the wheel on every
commit, because the stubs under `src/ankka/_proto/` are gitignored and hatchling honours a project's
`.gitignore`: the wheel carries them only because `[tool.hatch.build] artifacts` names them. A version
on PyPI can never be re-uploaded, only superseded, same as Central.

**The TypeScript SDK ships through npm**, as the package `ankka`, from the release workflow's
`sdk-typescript` job. Its version is `version` in `sdks/typescript/package.json` — `0.0.0` in the tree, like
the other placeholders — and `npm run proto` writes `src/version.ts` from it, so the version the SDK reports
to the sidecar in discovery is the one on npm. The job writes the tag's version with `npm version`, generates
the stubs from the tag's `protocol/`, builds `dist/`, packs, installs the tarball into an empty directory and
imports both entry points, and publishes under **trusted publishing**, the PyPI job's OIDC shape, on Node 24
because trusted publishing needs npm 11.5.1 and Node 22 bundles 10. **npm cannot create a package this way**:
a trusted publisher is attached to an existing package, and a pending-publisher shape (npm/cli#8544) does
not exist. So the first release that carries the SDK publishes it **once by hand**, after that tag's `publish`
job is green:

```bash
git checkout vX.Y.Z && cd sdks/typescript
npm version X.Y.Z --no-git-tag-version && npm ci && npm run proto && npm run build
mkdir -p dist-pack && npm pack --pack-destination dist-pack && npm publish ./dist-pack/ankka-X.Y.Z.tgz --access public   # 2FA prompt
git checkout -- package.json package-lock.json src/version.ts   # all three are 0.0.0 in the tree; CI packs ankka-0.0.0.tgz
```

Then on npmjs.com, package settings → Trusted Publisher → GitHub Actions: owner `ankka-cloud`,
repository `ankka`, workflow `release.yml`, environment `npm`, with `npm publish` allowed (a new configuration
defaults to stage-only since September 2026); and "Require two-factor authentication and disallow tokens".
From the next tag the job publishes, and its `npm view` guard makes a re-run of a tag finish what a cancelled
run left without a second upload. The `npm` environment on the repository is where a required reviewer would
go, as `pypi` is for the Python SDK. The `ci` workflow's `sdk-typescript` job runs the fast tests on Node 22
and 24 (the floor and the documented line) and the Docker-backed tests and the conformance suite on 24.

**The Rust crate ships through crates.io**, as `ankka`, from the release workflow's `sdk-rust` job. Its
version is `version` in `sdks/rust/ankka/Cargo.toml` — `0.0.0` in the tree, like the other placeholders —
and the crate reports `env!("CARGO_PKG_VERSION")` in discovery, so the version a module declares is the
one on crates.io. The job writes the tag's version with `sed`, diffs the crate's protocol copy against
`protocol/`, tests, packages, builds the package alone for `wasm32-unknown-unknown`, and publishes under
**trusted publishing** (`rust-lang/crates-io-auth-action` exchanges the OIDC token for a short-lived one),
environment `crates-io`, beside `npm` and `pypi`. **crates.io, like npm, attaches a trusted publisher only
to a crate that exists**, so the first release that carries the crate publishes it once by hand, after
that tag's `publish` job is green:

```bash
git checkout vX.Y.Z && cd sdks/rust
sed -i '' 's/^version = "0.0.0"/version = "X.Y.Z"/' ankka/Cargo.toml
cargo publish -p ankka --allow-dirty          # a crates.io token with the publish-new scope
git checkout -- ankka/Cargo.toml Cargo.lock
```

Then on crates.io, the crate's settings → Trusted Publishing → GitHub: owner `ankka-cloud`,
repository `ankka`, workflow `release.yml`, environment `crates-io`. From the next tag the job publishes,
and its guard, which asks crates.io's API (`cargo info` inside the workspace answers from the local package, so it reported every version as published and v0.9.0 uploaded nothing), makes a re-run of a tag finish what a cancelled run left.

**The Go SDK ships as its own repository**, `ankka-cloud/ankka-go`, which is the module's path,
from the release workflow's `sdk-go` job. Go has no registry to upload to: a release is a tag on that
repository, and the module proxy fetches it the first time anyone asks. The job builds the module alone,
asks the mirror whether the tag is there (`git ls-remote --tags`; a re-run of a tag then finishes with
nothing pushed), `git subtree split --prefix sdks/go`s, force-pushes the split to the mirror's `main`
exactly as `ankka.g8` is pushed, and then pushes the tag **without `-f` and without `--force`**. It ends
by asking the proxy for the version from an empty module, six attempts a minute apart, and running a
program that must print the version from `Version()`. The module holds no placeholder: `Version()` reads
the version from the build's record of its dependencies, `0.0.0` in a development build. **A Go tag is
never moved and never deleted.** The checksum database records what the proxy first served for a version,
for ever, so a moved tag fails every later download with a checksum mismatch. A broken version is withdrawn
by a `retract` directive in a later release's `go.mod`. **Before the first tag that carries the SDK**,
create `ankka-cloud/ankka-go` (public, empty, default branch `main`) and give
`TEMPLATE_REPO_TOKEN` push access to it, as for `ankka.g8`, `ankka-action` and `homebrew-tap`. Until then
the job fails at its push and every other job of the release is unaffected.

**The console ships twice**: as the `ankka-console` image, beside the other images from the `images` job, and
as the `ankka-console` npm package from the `console-package` job, which a product builds its own host on. The
package's version is `0.0.0` in `console/package/package.json`, written from the tag like the SDK's, and its
first publish is by hand for the same reason, after that tag's `publish` job is green:

```bash
git checkout vX.Y.Z && cd console
npm version X.Y.Z --no-git-tag-version -w package && npm ci && npm run build -w package
cd package && mkdir -p dist-pack && npm pack --pack-destination dist-pack && npm publish ./dist-pack/ankka-console-X.Y.Z.tgz --access public
git checkout -- package.json ../package-lock.json
```

Then attach the trusted publisher to `ankka-console` exactly as for `ankka`.

**Compatibility** (`ankka.controlplane.api.Compatibility`): a descriptor's declared `runtime` is
checked against `BuildInfo.version` when the control plane *projects* the service — same major,
minor equal or one below — and an unsupported one takes the existing "cannot project" path as
`ClusterView.Refused` → `Unavailable` with both versions in the detail, before any resource is
written. Undeclared is unchecked. The rule lives in `controlplane-api` so the CLI can one day
print it without the control plane. **A consequence for DDL changes**: within a supported range
the schema is additive — a running application must never lose a table or column it needs.

**Dependency updates are pull requests from two bots.** Scala Steward (`.github/workflows/scala-steward.yml`,
weekly) owns the sbt build under `.scala-steward.conf`: Pekko in one group because its families
check versions at startup, fabric8 with jackson for the reason `V.jackson` gives, scalafmt alone
(Steward reformats the tree with it, about 300 files), the remaining minor and patch updates
together, and each other major update on its own; and pins that keep the whole Pekko group on 1.x
(core 2.0.0 is out, its satellites are not; a core-only bump fails resolution, #221), ScalaPB on
0.11 and sbt on 1.x. It signs in as a GitHub App because a pull
request opened with `GITHUB_TOKEN` triggers no workflow, so `ci` would never run on it. Dependabot
(`.github/dependabot.yml`) owns uv, npm, cargo and the workflows' actions. Neither touches the
templates' pins, which follow the CLI's version, nor the Docker base images, whose majors are
decisions. A Pekko bump merged here is then mirrored across the family (`ankka-brain/family.md`).

## Traps

- **`ankka <command> --help` writes to stderr and exits `2`** (2026-11-19, feature 067). decline treats
  help as a usage answer, so under `set -euo pipefail` a `"$bin" openapi --help | grep -q …` fails on
  the CLI's exit, not grep's. `native-smoke.sh` reported `ankka openapi --help does not list --check`
  above a help text that listed it, on both legs. Read help as `help=$("$bin" … --help 2>&1 || true)`,
  then `grep -q … <<<"$help"`.
- **A hosted runner image retires, and the tag's workflow keeps naming it** (2026-11-01). v0.15.0's
  `macos-arm64` leg was cancelled by GitHub's scheduled brownout of `macos-14` (retired 2026-11-02), so
  `homebrew` and `action` were skipped: both need every leg. A tag runs the workflow at the tagged commit, so
  the fix on `main` reaches only later tags; the tag's own run is finished by re-running its failed jobs
  outside a brownout window, or not at all. Watch actions/runner-images for the next retirement
  (`ubuntu-22.04` holds the Linux legs for the glibc reason above) and move the label before it bites a release.
- **The project template is the CLI's, and its sbt plugin is Scala 2.12** (2026-11-01, feature 062).
  `cli/src/main/templates/project/` and `project-service-scala/` are rendered by `Projects` through
  `Scaffold`, never by Giter8, so `${{ }}` needs no escape. The rendered build finds its services
  with `extraProjects` in `project/Services.scala` (one project per `services/<name>/src/main/scala`,
  root read from `user.dir`), which runs under sbt 1's Scala 2.12: `.scalafmt.conf` formats
  `templates/project/project/**` with the 2.12 dialect and no Scala 3 rewrites, which would break it.
  Native-packager 1.13's keys are `com.typesafe.sbt.packager.Keys`, except `Docker` and
  `dockerBuildxPlatforms`, which only `DockerPlugin.autoImport` has; importing both wholesale is
  ambiguous.
- **A project's services are versioned by their own tags** (2026-11-01). `versionOf` reads
  `SERVICE_VERSION` first (the deploy job sets it from the service tag), then
  `git describe --tags --long --match "<service>/v*"`: the release at a clean tag, `+<n>-<sha>-SNAPSHOT`
  past it, `0.0.0+<n>-<sha>-SNAPSHOT` with none. Never a plain `v*` match, which would hand one
  service another's version. `-Dankka.template.tests=project` runs `ProjectTemplateSuite` and makes
  `templateArtifacts` publish the Scala service libraries, as `scala` does.
- **A rendered project's `ankka.init.specify` is switched off in every test** (2026-11-01). `ankka init
  --project` runs `specify init` when it is on `PATH`; `InitSuite` and `ProjectTemplateSuite` set the
  property in `beforeAll` so a developer's own `specify` never runs in a temporary directory.

- **A Maven or Gradle build of an unreleased version needs every ankka module in `~/.m2`** (2026-10-23).
  `ankka-java`'s pom names `ankka-core_3`, `ankka-sdk_3`, `ankka-runtime_3` and the rest at compile scope,
  so `publishM2` of the three Java modules alone leaves a template build that cannot resolve; the
  template suites and `gradlew-this-commit.sh` publish the aggregate (`cli/templateArtifacts`). A
  `crossPaths := false` module with `_3` dependencies publishes correctly with no `pomPostProcess`.
- **The Java and Kotlin templates carry binary files** (2026-10-23): the Maven and Gradle wrappers' jars,
  and `mvnw` and `gradlew` must stay executable. `Scaffold` reads and writes text, so `index.txt` marks
  those entries `binary` (copied as they are) or `exec` (made executable); a new binary file in a template needs the same mark, or it is
  written corrupted and the build fails on the first `./mvnw`.
- **The Kotlin SDK's release runs after sbt's**, in the release workflow's own job. Both are proved
  before a tag with a throwaway key: stage each, then run `.github/maven-publish.sh` with `MAVEN_REPO_URL`
  naming a bare repository and `MAVEN_SITE` a local HTTP server over its checkout.

- **pekko-management pulls `pekko-http` 1.1.0, and eviction lifts only part of the family.**
  `pekko-http` goes to 1.4.0 but `pekko-http-spray-json` stays, and Pekko HTTP checks family
  versions at startup — every HTTP suite died in `beforeAll`. `dependencyOverrides ++=
  pekkoHttpFamily` in `commonSettings` pins all of them; add any new pekko-http artifact to that
  list, not only to `libraryDependencies`.
- **`dependencyOverrides` never reaches a POM.** Feature 004 pinned the Pekko HTTP family with an
  override in `commonSettings`; the first build *outside* this repository (feature 006) got
  `pekko-http-spray-json 1.1.0` from pekko-management beside `pekko-http 1.4.0` and Pekko HTTP
  refused to start. Anything a consumer must see is a direct `libraryDependencies` entry in the
  published module — `ankka-runtime` now declares the family.
- **A Docker tag may not contain `+`, and a dynver snapshot version does.** `docker:publishLocal`
  failed on every image the moment `ThisBuild / version` went: `invalid tag
  "ankka-operator:0.0.0+12-…"`. `dockerSettings` sets `Docker / version` with `+` → `-`; a
  release version has no `+` and tags exactly as itself. The template's build does the same.
- **`JavaAppPackaging` enables `DockerPlugin`**, so `sbt cli/stage` for the CLI also made root's
  `docker:publishLocal` build a CLI image. The CLI's `Docker / publishLocal` and `Docker / publish`
  are no-ops; the CLI is a local binary, never an image.
- **A task dependency on `root / publishLocal` publishes nothing.** Aggregation is how the
  *command line* fans a task out to the aggregated projects; in the task graph, `(root /
  publishLocal).value` runs the root's own — skipped — publish and returns in 0s. `templateArtifacts`
  names the six service modules. The same is true of `root / test` and `root / compile`.
- **`testOnly` does not go through `test`.** A dependency hung on `Test / test` is bypassed by
  `sbt module/testOnly X`, which is exactly how one suite is run; hook both.
- **A test must never name an image by a literal tag.** `EndToEndClusterSuite` said
  `sample-shopping-cart:0.1.0-SNAPSHOT` — the fixed version feature 006 deleted — and kept passing
  for two features on a stale image of that name in the Docker daemon, until the rename made that
  image one that reads environment variables the operator no longer sets: it started, was never
  `Ready`, and only the cases where it was the *only* pod timed out. The second tag is
  `BuildInfo.version` with `+` → `-` (what `Docker / version` produces), and `testOnly` builds the
  images too, so the tag a suite asks for is the one this sbt session made.
- **sbt's default heap is too small for a cold build on a GitHub runner.** A cluster job compiles
  every module the suite needs and writes their Scala API documentation at once; with no `.jvmopts`
  the launcher's default heap ran out (`OutOfMemoryError: Java heap space` in the compiler) on
  `ObjectStorageGcsClusterFeatures` twice in a row, before a test ran. `.jvmopts` sets `-Xmx4g` for
  the sbt JVM only; forked test JVMs take `Test / javaOptions`.
- **A top-level `require(...)` is not an sbt DSL entry** (`required: sbt.internal.DslEntry`); a
  check in a `build.sbt` is a `val` whose body calls `sys.error`.
- **Giter8 reads `default.properties` from `src/main/g8/`, not the template root** — at the root
  it is silently ignored ("Ignoring unrecognized parameter: name"). An empty directory needs
  `sbt --allow-empty`.
- **`sbt new` must be `new` and its arguments as separate arguments, never one command string.**
  sbt's launcher (1.x and 2.x) runs `new` outside any build only when it sees `new` as an argument of
  its own. `ankka init` used to run `sbt --allow-empty -batch "new <template> --name=…"`; the sbt 2
  launcher, not recognising that as `new`, sent it through its thin client (the default under sbt
  2), which appends `sbtCompleteExec <id>`, `resumeFromFailure` and `shell` — and giter8 refused them
  as `Unknown argument`, for every template. The Scala template suite did not run in CI then, so the
  first sign was a laptop with the sbt 2 launcher; the `template-scala` job now runs it under both
  launcher lines. `Init.command` builds the arguments; `InitSuite` refuses one that holds a space.
- **`sbt new` opens with three `SLF4J:` lines on stderr, whatever the template** (2026-12-02): Giter8
  carries an SLF4J API and no logger. `ankka init` used `inheritIO()`, so they were the first thing a
  new user saw. `Init.runWithoutNoise` now relays the child's stderr and drops lines starting
  `SLF4J:`; it relays byte by byte so a line with no newline (a prompt) is not held back. Stdin and
  stdout are still inherited.
- **Maven Central answers a hosted runner with HTTP 429, and a retry makes it worse** (2026-12-02).
  It limits requests per IP address and a GitHub runner shares its address with every other project.
  Five pull requests and the v0.20.0 release each lost jobs to it before sbt had started (`could not
  retrieve sbt 1.13.1`), and a job that hung on the same download ran to its timeout. Two things
  keep the build off it. Every sbt job runs `.github/actions/maven-central-mirror` after
  `sbt/setup-sbt`, which writes `~/.sbt/repositories` with Google's mirror first; Maven Central is
  second under the name `maven-central-itself`, because sbt moves a repository named
  `maven-central` (or `public`) to the front. And `dependency-cache.yml` resolves the build on a
  push to `main` that changes a build file, so `main` holds the `cache: sbt` cache a pull request
  and a tag can read; `setup-java`'s key has no fallback, so a pull request that changes
  `Dependencies.scala` still starts cold and relies on the mirror alone. Gradle and Maven steps do
  not go through the mirror.
- **`actions/checkout` hijacks pushes to any other GitHub repository.** It persists the workflow's
  token as `http.https://github.com/.extraheader`, which matches *every* github.com URL and beats
  the `x-access-token:<token>@host` credentials written into a push URL. The release's template
  job pushed to `ankka.g8` as `github-actions[bot]` and got "Permission to … denied", a 403 that
  reads exactly like a repository that does not exist — it did exist, and the token was never
  tried. `persist-credentials: false` on that checkout is the fix.
- **`${{` in a Giter8 template is `\${{` or it is gone.** Giter8 reads `$` as its own syntax, so an
  unescaped GitHub expression is *deleted*: the workflow still parses, the YAML is still valid, and the
  secret simply arrives empty. There is no syntax check that can see this, which is why `TemplateSuite`
  expands the template and asserts on the expanded files — no surviving `\$`, balanced `${{`/`}}`, and
  the expressions that must be there by name.
- **`docs/release-patterns.txt` has two readers, which must agree** (2026-11-09, feature 063). The docs
  tool (`tools/docs/src/ankka_docs/release.py`) rewrites the site's release forms to the release it
  builds, and `build.sbt`'s `ankka/docs/` generator (`project/ReleasePatterns.scala`, Scala 2.12) rewrites
  the pages the CLI carries to the CLI's release (`version` on a tag, `previousStableVersion` otherwise,
  written to `ankka/docs/release.txt`). Same file, same regex, two languages: a change to the rule is a
  change to both, and `DocsBundleSuite` matches the bundle against the file independently of either.
  The release workflow's `docs` job runs `docs build --release <tag>`, which also writes `latest.json`
  (what the CLI's notice reads); it and CI's `docs` job check out with `fetch-depth: 0`, because the
  check refuses a version equal to a release *tag*, and without tags it fails rather than check nothing.
- **`scalafmtSbt` formats `project/*.scala`, and the build's dialect is Scala 2.12** (2026-11-09).
  `.scalafmt.conf` sets `runner.dialect = scala3` with `convertToNewSyntax`, which turned a new
  `project/ReleasePatterns.scala` into `if … then` and `while … do`; sbt 1 compiles `project/` with
  2.12, so the build stopped loading, and a suite run before the format had passed. A `fileOverride`
  gives `**/project/*.scala` the 2.12 dialect and no rewrites, as the templates' `project/` has.
