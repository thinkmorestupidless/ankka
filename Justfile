# Shortcuts for the things this repository asks you to do more than once.
#
# Deliberately thin: every recipe is one command, or a call to the script that already owns the
# logic. Nothing here knows *how* to deploy — `kustomization/deploy-local.sh` does, and it holds
# the guards (it refuses a kubectl context that is not this kind cluster, and a cluster that does
# not publish the gateway's ports). A Justfile that reimplemented any of that would be a second
# copy to keep in step, and the README already documents the underlying commands for anyone
# without `just`.

cluster := env_var_or_default("ANKKA_KIND_CLUSTER", "ankka")

# List the recipes.
default:
    @just --list --unsorted

# ── The local cluster ───────────────────────────────────────────────────────

# Create the kind cluster, with the gateway's ports published on the host.
cluster-create:
    kind create cluster --name {{cluster}} --config kustomization/kind.yaml

# Delete the kind cluster and everything in it.
cluster-delete:
    kind delete cluster --name {{cluster}}

# Is there a cluster, and is anything running in it?
cluster-status:
    @kind get clusters 2>/dev/null | grep -qx {{cluster}} \
        && echo "cluster '{{cluster}}' exists" \
        || echo "no cluster named '{{cluster}}' — 'just cluster-create'"
    @kubectl --context kind-{{cluster}} get pods -A 2>/dev/null \
        | grep -E 'ankka|cnpg|cert-manager|envoy' || true

# Build the images, load them into the cluster and apply every manifest.
deploy:
    ./kustomization/deploy-local.sh

# The same, with the installation's model server: Ollama and its keeper, serving qwen3:0.6b.
deploy-models:
    ANKKA_LOCAL_MODELS=on ./kustomization/deploy-local.sh

# Create the cluster if it is not there, then deploy. The whole thing, from nothing.
up:
    @kind get clusters 2>/dev/null | grep -qx {{cluster}} || just cluster-create
    @kubectl config use-context kind-{{cluster}} >/dev/null
    @just deploy

# Delete the cluster and stop the local database — back to nothing.
down:
    -kind delete cluster --name {{cluster}}
    -docker compose down

# Render an overlay without applying it — `just render remote` before touching a real cluster.
render overlay="local":
    kubectl kustomize kustomization/overlays/{{overlay}}

# ── Running a service on this machine ───────────────────────────────────────

# Postgres for the samples: journal, views, timers, offsets.
db-up:
    docker compose up -d

db-down:
    docker compose down

# The shopping cart sample, on :9000. Needs `just db-up`.
run:
    sbt shoppingCart/run

# Build the CLI to cli/target/universal/stage/bin/ankka.
cli:
    sbt cli/stage

# The local console, over whatever services are running on this machine.
console: cli
    cli/target/universal/stage/bin/ankka local console

# ── Building and testing ────────────────────────────────────────────────────

# Everything except the suites that start a Kubernetes cluster. About a minute.
test:
    sbt -Dankka.cluster.tests=off test

# Everything, including the k3s suites and the console. An hour, so hold the machine awake.
test-all: test-console
    caffeinate -i sbt test

# The installation's console: install, build the package and the host.
build-console:
    cd console && npm ci && npm run build

# The console's type check, unit tests and Playwright suite against in-process fakes. Needs
# Playwright's Chromium once: `cd console && npx playwright install chromium`.
test-console:
    cd console && npm ci && npm run typecheck && npm test && npm run e2e

# The console's Playwright suite against the real stack: needs `docker compose up -d`,
# `ANKKA_AUTH_ISSUER=http://localhost:8081/realms/ankka sbt controlPlane/run` and the console itself
# (`cd console && npm run dev`) already running. It checks all three first and names any that is not.
test-console-compose:
    cd console && CONSOLE_E2E_TARGET=compose npm run e2e

fmt:
    sbt scalafmtAll scalafmtSbt

# Refuse unformatted commits before CI does; once per clone. Needs `cs install scalafmt` to be fast.
hooks:
    git config core.hooksPath .githooks

# The operator, the control plane and the sample, into the local Docker daemon.
images:
    sbt docker:publishLocal

# ── Documentation ───────────────────────────────────────────────────────────

# Check every page, then build the site, llms.txt, llms-full.txt and docs-index.json.
docs:
    uv run --project tools/docs docs build

# Refresh included samples, generated tables and the rendered skill from their sources.
docs-sync:
    uv run --project tools/docs docs sync

# The site with live reload, while writing.
docs-serve:
    uv run --project tools/docs docs serve

# The living features, the glossary and the specs that name their scenarios, checked against each other.
features:
    .github/features-check.sh

# Every Quint model under models/, checked as its header says. Once: npm ci --prefix models.
models:
    python3 models/check.py

# Whether this checkout's change may merge without a person: the answer its pull request will get.
gate *ARGS:
    python3 .specify/extensions/design-build/scripts/gate.py check {{ARGS}}

# Sign off the design of the change at hand, under a declared signer's key.
sign-off *ARGS:
    python3 .specify/extensions/design-build/scripts/gate.py sign-off {{ARGS}}

# The documentation tool's own tests, against a repository that is not ankka.
docs-test:
    uv run --project tools/docs pytest tools/docs

# Rewrite the reference pages the JVM generates: the CLI's commands, the control plane's routes and
# the model presets.
docs-reference:
    sbt -Dankka.docs.update=true -Dankka.template.tests=off 'cli/testOnly *CliReferenceSuite' 'controlPlane/testOnly *ControlPlaneRoutesReferenceSuite' 'agent/testOnly *ModelPresetsReferenceSuite'

# `ankka init --language java` rendered, built and tested with its own wrapper against this commit's SDK.
template-java:
    sbt -Dankka.cluster.tests=off -Dankka.template.tests=java 'cli/testOnly *JavaTemplateSuite'

# The Kotlin SDK's build (sdks/kotlin) against this commit's Java SDK: `just kotlin check`.
kotlin *args='check':
    sdks/kotlin/gradlew-this-commit.sh {{args}}

# The conformance suite against the Kotlin reference, hosted in the suite's process.
kotlin-conformance:
    sdks/kotlin/gradlew-this-commit.sh :samples:reference:conformance

# `ankka init --language kotlin` rendered, built and tested with its own wrapper against this commit's SDK.
template-kotlin:
    sbt -Dankka.cluster.tests=off -Dankka.template.tests=kotlin 'cli/testOnly *KotlinTemplateSuite'
