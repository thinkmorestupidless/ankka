import Dependencies.*
import com.typesafe.sbt.packager.docker.DockerPlugin
import com.typesafe.sbt.packager.archetypes.JavaAppPackaging

ThisBuild / scalaVersion := V.scala
ThisBuild / organization := "cloud.ankka"
// No `ThisBuild / version`: sbt-dynver derives it from the nearest tag (`v0.2.0` → `0.2.0`; a
// commit past it → `0.2.0+3-abc1234-SNAPSHOT`; a dirty tree → `…+<timestamp>-SNAPSHOT`). Setting the
// version anywhere silently overrides the tag, which is the one thing a release must not do.
ThisBuild / versionScheme := Some("early-semver")
ThisBuild / homepage      := Some(url("https://github.com/ankka-cloud/ankka"))
ThisBuild / licenses   := List("Apache-2.0" -> url("https://www.apache.org/licenses/LICENSE-2.0"))
ThisBuild / developers := List(
  Developer(
    "ankka-cloud",
    "Trevor Burton-McCreadie",
    "",
    url("https://github.com/ankka-cloud")
  )
)
// `-Dankka.release.local=<dir>` points `publishSigned` at a directory in the Maven layout instead of the
// Central Portal. A release is built into one and published from there to maven.ankka.cloud
// (.github/maven-publish.sh), and the same path is proven on a laptop with a throwaway key.
ThisBuild / publishTo := sys.props
  .get("ankka.release.local")
  .map(dir =>
    Resolver.file("local-release", file(dir))(Patterns(true, Resolver.mavenStyleBasePattern))
  )
  .orElse((ThisBuild / publishTo).value)

/**
 * Integration suites each start their own Postgres container and run real projections. Letting
 * several of those overlap does not make the build faster — measured at 147s for a suite that takes
 * 6s on its own, because the containers contend for Docker and the connection pools contend for
 * CPU. One test suite at a time.
 */
Global / concurrentRestrictions += Tags.limit(Tags.Test, 1)

/**
 * Docker image settings for the processes that actually run in a cluster: the operator, the control
 * plane and, since feature 009, the sidecar. Nothing else gets an image — samples run under
 * `sbt run` (the shopping cart also has one, for the cluster suites), and the CLI is a local
 * binary.
 *
 * `dockerRepository` is unset until a registry exists — sbt-native-packager then tags the image
 * unqualified (`ankka-operator:0.1.0-SNAPSHOT`), which is exactly what a local cluster needs and
 * exactly wrong for anywhere images have to be pulled from a registry. Setting `DOCKER_REPOSITORY`
 * is the one-line change that flips it over once that need exists.
 *
 * `dockerUpdateLatest` also tags `latest`, which combined with `imagePullPolicy: IfNotPresent` in
 * the install manifests is what makes `sbt operator/docker:publishLocal` followed by deleting the
 * pod the whole local iteration loop — no image tag to bump in any YAML.
 */
/*
 * The template names the platform version it was released with, and that value is written by the
 * release workflow's `template` job, not by this build.
 *
 * There was a `templateVersion` task here that rewrote ankka.g8's default.properties from
 * `version.value`, hung off core's `publish` and `publishLocal`. It broke every release. It only
 * writes for a non-SNAPSHOT version, so it never fired locally and always fired on a tag — and
 * writing to a tracked file makes the tree dirty, which makes sbt-dynver append a timestamp and
 * -SNAPSHOT, which makes ci-release (which reloads the build before publishing) take the snapshot
 * path. A tag published a snapshot, to an endpoint this namespace is not entitled to use, and
 * answered 403. The write was pointless besides: the `template` job checks the repository out
 * afresh, so a file this job modified never reached the template that is pushed.
 */

lazy val templateArtifacts =
  taskKey[Unit](
    "Publishes the eight service libraries locally for TemplateSuite, unless template tests are off"
  )

lazy val sampleImageForClusterTests =
  taskKey[Unit](
    "Builds the sample image SampleDeploymentClusterSuite deploys, unless cluster tests are off"
  )

lazy val sidecarImageForClusterTests =
  taskKey[Unit](
    "Builds the sidecar image SidecarClusterSuite deploys, unless cluster tests are off"
  )

/*
 * The platforms an image is published for. `ANKKA_IMAGE_PLATFORMS=linux/amd64,linux/arm64` is set by
 * the release workflow's `images` job and by nothing else: with it set, sbt-native-packager's
 * `Docker/publish` runs the ordinary single-platform `publishLocal` first (the host's architecture,
 * with `docker build`) and then `docker buildx build --platform=<list> --push` with every alias, so
 * the version tag and `latest` both become one manifest list for both platforms (DockerPlugin.scala
 * in 1.11.7, `publishTask`). `publishLocal` never reads the setting, so `sbt docker:publishLocal`,
 * `kind load` and every suite's image build are untouched by it — a multi-platform image cannot be
 * loaded into a local daemon anyway. The same variable is read by the template's build, so a
 * developer's deploy workflow says the same thing (docs/deploy/images.md).
 */
lazy val imagePlatforms: Seq[String] =
  sys.env
    .get("ANKKA_IMAGE_PLATFORMS")
    .toSeq
    .flatMap(_.split(',').toSeq)
    .map(_.trim)
    .filter(_.nonEmpty)

/*
 * A multi-platform build can only push, and with no registry it would push to nowhere — which is
 * exactly a developer's laptop, where the variable has no business being set. Refused up front,
 * naming both variables, rather than failing inside buildx with "insufficient_scope". A `val`
 * because a top-level `require` is not an sbt DSL entry (.claude/rules/build-and-release.md).
 */
lazy val imagePlatformsNeedARegistry: Unit =
  if (imagePlatforms.nonEmpty && sys.env.get("DOCKER_REPOSITORY").forall(_.isEmpty))
    sys.error(
      s"ANKKA_IMAGE_PLATFORMS is set (${imagePlatforms.mkString(",")}) but DOCKER_REPOSITORY is not: " +
        "a multi-platform image is built by buildx and pushed, never loaded; unset the platforms for a " +
        "local build, or name the registry to publish to"
    )

lazy val dockerSettings = Seq(
  dockerBaseImage       := "eclipse-temurin:21-jre",
  dockerUpdateLatest    := true,
  dockerRepository      := sys.env.get("DOCKER_REPOSITORY"),
  dockerBuildxPlatforms := { imagePlatformsNeedARegistry; imagePlatforms },
  // GitHub Container Registry links a package to the repository its image names as its source, and
  // only a linked package can be published by that repository's workflow token.
  // The title and description replace the base image's, which ghcr.io would otherwise show as this
  // package's: "ubuntu", and a paragraph about Ubuntu.
  dockerLabels ++= Map(
    "org.opencontainers.image.source"   -> "https://github.com/ankka-cloud/ankka",
    "org.opencontainers.image.licenses" -> "Apache-2.0",
    "org.opencontainers.image.title"    -> (Docker / packageName).value,
    "org.opencontainers.image.description" -> s"${(Docker / packageName).value}, part of ankka: https://docs.ankka.cloud/"
  ),
  // A Docker tag may not contain '+', and a dynver snapshot version does (`0.2.0+3-sha-SNAPSHOT`).
  // A release version has no '+', so a released image is tagged exactly with its version.
  Docker / version := version.value.replace('+', '-')
)

/**
 * Keycloak, the platform's identity provider (feature 008). Pinned by exact release like CNPG and
 * cert-manager; bump here, in kustomization/components/keycloak/kustomization.yaml (the operator
 * reference), keycloak.yaml is versioned by the operator, and docker-compose.yml — the overlay
 * suite checks they agree.
 */
val keycloakVersion = "26.7.4"

lazy val commonSettings = Seq(
  scalacOptions ++= Seq(
    "-deprecation",
    "-feature",
    "-unchecked",
    "-encoding",
    "UTF-8",
    "-language:implicitConversions",
    "-Wunused:all",
    "-Wvalue-discard",
    "-source:3.7"
  ),
  // Warnings are errors when compiling, so `sbt compile` stays warning-free by construction rather
  // than by attention. Scoped to `compile`, not `doc`: scaladoc reports its own link warnings, and
  // a release's `publishSigned` builds docs.
  Compile / compile / scalacOptions += "-Werror",
  Test / compile / scalacOptions += "-Werror",
  // A Scala module's -javadoc.jar is published empty: Maven Central asks for one to exist, scaladoc was
  // more than half of what a release weighs, and an editor reads the documentation from -sources.jar.
  // The Java SDK, which carries no `_3`, keeps its javadoc.
  Compile / doc / sources := {
    val all = (Compile / doc / sources).value
    if (crossPaths.value) Nil else all
  },
  javacOptions ++= Seq("--release", "21"),
  libraryDependencies ++= commonTest,
  dependencyOverrides ++= pekkoHttpFamily,
  Test / fork              := true,
  Test / parallelExecution := false,
  // Virtual threads carry ComponentClient.invoke; keep the surface honest under test too.
  Test / javaOptions ++= Seq("-XX:+EnableDynamicAgentLoading"),
  // Tests fork, and a forked JVM does not inherit sbt's own -D properties — so without this,
  // `sbt -Dankka.cluster.tests=off test` set the switch in a JVM that runs no tests and the k3s
  // suites ran regardless. It was a documented no-op from feature 001 until feature 003 noticed
  // the "skipped" suites taking seven minutes.
  // Every test switch needs the same forwarding; TemplateSuite ran under `template.tests=off` until
  // its switch was added here too.
  Test / javaOptions ++= Seq(
    "ankka.cluster.tests",
    "ankka.template.tests",
    // LocalUpSuite (feature 066): `on` runs it and fails without Docker, `off` skips it.
    "ankka.local.tests",
    // `ankka init --project` runs spec-kit's installer when it is on PATH; `off` keeps a suite from
    // downloading spec-kit (feature 062).
    "ankka.init.specify",
    "ankka.benchmarks",
    // MultiNodeClusterSuite's cold-start rounds: five by default, twenty in the nightly run. It was
    // read by the suite and never forwarded, so `-Dankka.coldstarts=3` ran twenty all the same.
    "ankka.coldstarts",
    // The scenarios a GherkinSuite run is held to: how the cluster workflow runs a long suite as
    // several jobs (`.github/cluster-suites.py`).
    "ankka.features.only",
    // Feature 041's k3s suites stop at their first failing scenario unless this is `on`.
    "ankka.backups.keep-going",
    // Throwaway spikes that answer a design question against a real database (feature 013's
    // research "verify at implementation" list). Off by default: they measure, they do not assert.
    "ankka.spikes",
    // A real MCP server for McpServerSpike (feature 029): the one check of the platform's MCP
    // client that was not written beside it.
    "ankka.mcp.spike.url",
    // The conformance suite's target (feature 009): a process speaking the sidecar protocol.
    "ankka.conformance.target",
    // Which in-process reference the conformance suite drives (feature 058): `scala` by default,
    // `java`, or `classpath:<file>:<class>` for the Kotlin reference built outside sbt.
    "ankka.conformance.reference",
    // FacadeCostSuite asserts the 10% bound only on a machine that asks it to (feature 058, R13).
    "ankka.cost.assert",
    // The Kotlin cart FacadeCostSuite measures: the Kotlin reference's class path listing.
    "ankka.cost.kotlin",
    // The guest shape a module target is run in (feature 016): `stateless` or `stateful`. Without
    // it here the second run of `sdks/rust/conformance.sh` was a second stateless one.
    "ankka.conformance.shape",
    // The secret backend the conformance suite's secret cases run on (feature 038): `postgres`, or
    // `secret-manager` against the test kit's Secret Manager fake.
    "ankka.conformance.secrets",
    // The store the conformance suite's storage cases run on (feature 055): memory by default, or
    // `garage` against a Garage the suite starts, for the in-process and module targets.
    "ankka.conformance.storage",
    // Reference pages the JVM generates (the CLI's commands, the control plane's routes): with
    // `true` the suites rewrite the page instead of failing on a stale one.
    "ankka.docs.update",
    // The operator's rendering record (RenderingGoldenSuite): with `true` it is rewritten instead
    // of compared, which is only ever right for a change meant to alter what a service renders.
    "ankka.golden.update",
    // The operator's rendering as it was before web hosting (feature 021): with `true`,
    // `RenderingUnchangedSuite` rewrites its fixtures. Its own switch, so that nothing else repins it.
    "ankka.rendering.pin",
    // The fixture suites (contract fingerprints, graph deltas) rewrite their files instead of
    // refusing a difference, which is only ever right for a change meant to alter them.
    "ankka.fixtures.regenerate",
    // GcsCompatibilitySuite (feature 039): `on` makes it fail rather than skip when its bucket's
    // variables are missing, which is how the `gcs` workflow asks for it.
    "ankka.gcs.tests",
    // A kubeconfig naming a cluster that runs a real cloud provider (feature 044):
    // CloudProviderClusterFeatures then starts no k3s and no scripted provider and runs its
    // scenarios against that cluster instead.
    "ankka.cloud.external"
  )
    .flatMap { key =>
      sys.props.get(key).map(v => s"-D$key=$v")
    },
  // The one place the Keycloak version is written for code: the suites read it from here, so no
  // test names the image by a literal tag (feature 006's lesson). The manifests and compose carry
  // the same string, and RemoteOverlaySuite asserts they agree with this one.
  Test / javaOptions += s"-Dankka.keycloak.version=$keycloakVersion",
  testFrameworks += new TestFramework("munit.Framework")
)

/** Effects, identifiers, codecs, component descriptors. No Pekko, no I/O. */
lazy val core = project
  .in(file("modules/core"))
  .enablePlugins(BuildInfoPlugin)
  .settings(commonSettings)
  .settings(
    name := "ankka-core",
    libraryDependencies ++= Seq(
      jsoniterCore,
      jsoniterMacros,
      jsonSchemaValidator % Test,
      munitScalacheck     % Test
    ) ++ jacksonForSchemas.map(_ % Test),
    // ankka.core.BuildInfo.version — the one version everything published from a tag shares.
    // `imageTag` is what `Docker / version` produces (`+` → `-`), so a suite that deploys the
    // sidecar or the sample names the image this sbt session built, never a literal tag.
    buildInfoKeys := Seq[BuildInfoKey](
      version,
      BuildInfoKey("imageTag", version.value.replace('+', '-'))
    ),
    buildInfoPackage := "ankka.core",
    buildInfoObject  := "BuildInfo"
  )

/**
 * Test support that mints certificates: a root CA, leaves with any SANs and lifetime, PEM files in
 * the layout cert-manager writes (feature 014, research R13). Its own project, depending on nothing
 * of ankka's, so the operator's tests can use it without the operator's build seeing the runtime.
 * Never published; every consumer takes it `% Test`.
 */
lazy val testPki = project
  .in(file("modules/test-pki"))
  .settings(commonSettings)
  .settings(
    name           := "ankka-test-pki",
    publish / skip := true,
    libraryDependencies ++= Seq(bcpkix, munit)
  )

/** The user-facing component API: entities, views, workflows, consumers, timers. */
lazy val sdk = project
  .in(file("modules/sdk"))
  .dependsOn(core)
  .settings(commonSettings)
  .settings(name := "ankka-sdk")

/**
 * Interprets the effects the SDK describes: sharding hosts, persistence, ComponentClient,
 * projections. Depends on `sdk` because a runtime that cannot see a component's descriptor has
 * nothing to host.
 */
lazy val runtime = project
  .in(file("modules/runtime"))
  .dependsOn(core, sdk, testPki % Test)
  .settings(commonSettings)
  .settings(
    name := "ankka-runtime",
    // The Pekko HTTP family as *direct* dependencies, not only the build-wide
    // `dependencyOverrides` in commonSettings: an override never reaches a POM, so an application
    // resolving the published ankka-runtime would still get pekko-http-spray-json 1.1.0 from
    // pekko-management beside pekko-http 1.4.2 — and Pekko HTTP refuses to start on a mixed
    // family. Found by the first build outside this repository (feature 006). A direct dependency
    // at the family version is what a consumer's eviction honours.
    libraryDependencies ++= pekkoHttpFamily.filterNot(_.name == "pekko-http-testkit"),
    libraryDependencies ++= Seq(
      pekkoActorTyped,
      pekkoStream,
      pekkoSlf4j,
      pekkoClusterTyped,
      pekkoClusterShardingTyped,
      pekkoPersistenceTyped,
      pekkoPersistenceQuery,
      pekkoDiscovery,
      pekkoManagement,
      pekkoManagementClusterHttp,
      pekkoManagementBootstrap,
      pekkoDiscoveryKubernetesApi,
      pekkoR2dbc,
      r2dbcPostgres,
      pekkoProjection,
      pekkoProjectionEs,
      pekkoProjectionR2dbc,
      pekkoSerializationJackson,
      pekkoKafka,
      jsqlparser,
      logback,
      pekkoPersistenceTestkit % Test,
      // DatabaseTlsSuite: a real Postgres with TLS and certificate authentication (feature 014).
      testcontainersPg % Test
    )
  )

/** HTTP endpoint DSL and server. */
lazy val http = project
  .in(file("modules/http"))
  .dependsOn(core, sdk, runtime, testPki % Test)
  .settings(commonSettings)
  .settings(
    name := "ankka-http",
    libraryDependencies ++= Seq(
      pekkoHttp,
      pekkoHttpTestkit    % Test,
      jsonSchemaValidator % Test,
      swaggerParser       % Test
    ) ++ jacksonForSchemas.map(_ % Test),
    // StreamedBodySuite passes bodies of 2 GiB through an endpoint (feature 055): with a heap of
    // 512 MiB, a body held whole anywhere fails the run instead of passing it.
    Test / javaOptions += "-Xmx512m"
  )

/**
 * gRPC endpoints (feature 020): a second kind of endpoint, served by grpc-java on its own port.
 *
 * Above `http`, whose `Acl`, `Caller`, `Principal` and `EndpointClients` it uses unchanged, so one
 * authenticator serves both kinds of endpoint. Written against grpc-java's descriptors, so ScalaPB
 * is the developer's build's and not this library's: its POM names grpc-java and nothing that
 * generates code. A service that serves no gRPC does not depend on it and carries none of it.
 */
lazy val grpc = project
  .in(file("modules/grpc"))
  .dependsOn(core, sdk, runtime, http, grpcFixtures % Test, testkit % Test, testPki % Test)
  .settings(commonSettings)
  .settings(
    name := "ankka-grpc",
    libraryDependencies ++= Seq(grpcNettyShaded, grpcStub, grpcProtobuf, grpcServices)
  )

/**
 * The service definitions `grpc`'s own tests serve, generated by ScalaPB. A project of its own for
 * the reason `protocol` is one: generated code does not compile cleanly under `-Wunused:all` and
 * `-source:3.7`, and relaxing them for a suite's sources would relax them for the suite too.
 */
lazy val grpcFixtures = project
  .in(file("modules/grpc-fixtures"))
  .settings(commonSettings)
  .settings(
    name                 := "ankka-grpc-fixtures",
    publish / skip       := true,
    scalacOptions        := Seq("-encoding", "UTF-8", "-source:3.3"),
    Compile / PB.targets := Seq(
      scalapb.gen(grpc = true) -> (Compile / sourceManaged).value / "scalapb"
    ),
    libraryDependencies ++= Seq(
      scalapbRuntime % "protobuf",
      scalapbRuntime,
      scalapbRuntimeGrpc,
      grpcStub,
      grpcProtobuf
    )
  )

/**
 * Verifying a service's users' tokens: an `Acl.Authenticate` built from issuers the service lists
 * (feature 022). A module of its own so that nimbus reaches a service only when it asks for it; the
 * control plane and the sidecar depend on it, and the template does not.
 */
lazy val authOidc = project
  .in(file("modules/auth-oidc"))
  .dependsOn(http, testPki % Test)
  .settings(commonSettings)
  .settings(
    name := "ankka-auth-oidc",
    libraryDependencies += nimbusJoseJwt
  )

/** Agents: model providers, session memory, function tools, the tool loop. */
lazy val agent = project
  .in(file("modules/agent"))
  // The installation model's provider is tested against a stand-in model server behind mutual TLS.
  .dependsOn(core, sdk, runtime, testPki % Test, testOllama % Test)
  .settings(commonSettings)
  .settings(
    name := "ankka-agent",
    libraryDependencies ++= Seq(anthropicJava, openaiJava, pekkoHttp, pekkoStreamTyped)
  )

/**
 * MCP endpoints (feature 054): a service's tools served over the Model Context Protocol, client
 * keys scoped to a caller, the resource metadata a signing-in client reads, and brokered sign-in.
 *
 * A module of its own because the endpoint needs both `http` (it is an endpoint) and `agent` (its
 * tools are described with the agent's schema types, and its tests drive it with the agent's MCP
 * client), and neither may see the other: the direction `grpc` took for the same reason. It takes
 * `auth-oidc` because the sign-in broker verifies the issuer's token with the verifier the platform
 * already has, so nimbus reaches a service that adds an MCP endpoint (research R12).
 */
lazy val mcp = project
  .in(file("modules/mcp"))
  .dependsOn(core, sdk, runtime, http, agent, authOidc % "compile;test->test", testkit % Test)
  .settings(commonSettings)
  .settings(
    name := "ankka-mcp"
  )

/**
 * Telemetry export (feature 026): the recorder's spans and the runtime's invocation totals sent to
 * an OpenTelemetry collector over OTLP. A module of its own so that the OpenTelemetry SDK reaches a
 * service only through this dependency: `runtime` records with no library at all. A service names
 * it in its build and nowhere else, because the runtime finds its extension through a declared
 * provider (`RuntimeExtensionProvider`); with no collector configured it starts nothing.
 */
lazy val telemetryOtlp = project
  .in(file("modules/telemetry-otlp"))
  .dependsOn(runtime, testPki % Test, http % Test, grpc % Test, grpcFixtures % Test, testkit % Test)
  .settings(commonSettings)
  .settings(
    name := "ankka-telemetry-otlp",
    libraryDependencies ++= Seq(otelExporterOtlp, otelSenderJdk, testcontainersPg % Test)
  )

/**
 * The graph sink (feature 037): a consumer that keeps a `GraphStore` in step with a delta topic
 * under the contract's rules, with the in-memory reference store. A store over a database lives
 * outside the platform: ankka-contrib holds the Neo4j one and the `ankka-graph-sink-neo4j` image.
 */
lazy val graphSink = project
  .in(file("modules/graph-sink"))
  .dependsOn(sdk, runtime, testkit % Test)
  .settings(commonSettings)
  .settings(name := "ankka-graph-sink")

/** Unit and integration test support, plus TestModelProvider. */
lazy val testkit = project
  .in(file("modules/testkit"))
  .dependsOn(core, sdk, runtime, http, agent, testPki % Test)
  .settings(commonSettings)
  .settings(
    name := "ankka-testkit",
    libraryDependencies ++= Seq(
      munit,
      gherkin,
      cucumberExpressions,
      pekkoActorTestkit,
      pekkoStreamTestkit,
      pekkoHttpTestkit,
      pekkoPersistenceTestkit,
      testcontainersPg,
      testcontainersKafka,
      jsonSchemaValidator,
      swaggerParser % Test
    ) ++ jacksonForSchemas
  )

/**
 * Wire types shared by the control plane and the CLI.
 *
 * Deliberately depends on nothing but a JSON codec: the CLI needs to know what a service descriptor
 * looks like, and should not drag Pekko, a Postgres driver and a Kubernetes client onto its
 * classpath to find out.
 *
 * Published — the seventh library, and the only one that is not for a *service* (feature 011). It
 * is for a client of the control plane outside this repository: the hosted product's provisioner is
 * the first. A client that redefined the wire types by hand would drift from them, which is exactly
 * the disagreement `CliEndToEndSuite` exists to catch for the CLI.
 */
lazy val controlPlaneApi = project
  .in(file("controlplane-api"))
  .dependsOn(core)
  .settings(commonSettings)
  .settings(name := "ankka-controlplane-api")

/**
 * The `AnkkaService` custom resource: the contract between the control plane and the operator.
 *
 * Depends on no ankka module, by the same reasoning that keeps `controlplane-api` free of Pekko. It
 * is a wire format, and both ends have to hold it without inheriting the other's world — the
 * control plane drags in Pekko and a Postgres driver, the operator must not.
 */
lazy val crd = project
  .in(file("crd"))
  .settings(commonSettings)
  .settings(
    name           := "ankka-crd",
    publish / skip := true,
    libraryDependencies ++= Seq(fabric8, jacksonScala)
  )

/**
 * The Kubernetes operator.
 *
 * Deliberately not an ankka application. It has no entities, no journal, no sharding and no views,
 * so hosting it on ankka would give it a cluster to form and a database not to use — and a process
 * whose whole job is to keep working while other things are broken should depend on as little as
 * possible. Its only ankka dependency is the resource contract.
 */
lazy val operator = project
  .in(file("operator"))
  .dependsOn(crd, testPki % Test)
  .enablePlugins(JavaAppPackaging, DockerPlugin)
  .settings(commonSettings)
  .settings(dockerSettings)
  .settings(
    name           := "ankka-operator",
    publish / skip := true,
    // Explicit rather than auto-discovered: sbt-native-packager needs exactly one entry
    // point, and leaving it to discovery is one new `@main` away from an ambiguous-main
    // build failure that has nothing to do with what changed.
    Compile / mainClass := Some("ankka.operator.Main"),
    libraryDependencies ++= Seq(fabric8, logback, testcontainersK3s % Test, awsS3 % Test),
    // The one declaration of which variables are the platform's lives in `core`, read there by the
    // control plane and the sidecar. The operator compiles the same file rather than depending on
    // `core`, so "its only ankka dependency is the resource contract" stays a build-level fact. The
    // file imports nothing outside the standard library; `PlatformDeclarationSuite` holds both.
    Compile / unmanagedSources += (core / Compile / scalaSource).value /
      "ankka/core/PlatformVariables.scala",
    // The one derivation of a secret's id in Secret Manager (feature 038), the same way: the operator
    // asks the cloud provider for access by the prefixes the runtime names its secrets under.
    Compile / unmanagedSources += (core / Compile / scalaSource).value /
      "ankka/core/secrets/DerivedIds.scala",
    // The model server's status document (feature 053), the same way: the keeper writes it and the
    // operator reads it to decide whether a service's installation model is served.
    Compile / unmanagedSources += (core / Compile / scalaSource).value /
      "ankka/core/ModelServerDocument.scala",
    // Named, not discovered: the control plane and the sidecar take this module's test classes, and
    // a logback-test.xml here would be a second one beside ankka-testkit's in both.
    Test / javaOptions += "-Dlogback.configurationFile=logback-operator-test.xml",
    // The sample OperatorClusterSuite deploys, by the tag `sampleImageForClusterTests` builds: this
    // project cannot see `core`'s BuildInfo, and `:latest` is whatever any session built last.
    Test / javaOptions += s"-Dankka.sample.image=sample-shopping-cart:${version.value.replace('+', '-')}",
    // As for controlPlane below: OperatorClusterSuite deploys the real sample since feature 004,
    // because only a real ankka image can be Ready now that readiness is cluster membership.
    sampleImageForClusterTests := Def.taskDyn {
      if (sys.props.get("ankka.cluster.tests").contains("off")) Def.task(())
      else Def.task { val _ = (shoppingCart / Docker / publishLocal).value }
    }.value,
    // Both, as for templateArtifacts: `testOnly` is how one k3s suite is run, and since the suites
    // name the sample by the build's own version tag, an image from an earlier sbt session (a
    // different dynver timestamp on a dirty tree) is not the one they ask for.
    Test / test     := (Test / test).dependsOn(sampleImageForClusterTests).value,
    Test / testOnly := (Test / testOnly).dependsOn(sampleImageForClusterTests).evaluated
  )

/**
 * The control plane, built as an ankka application.
 *
 * Tenancy is entities, listings are views, and desired state is projected into an `AnkkaService`
 * resource for the operator to act on — the control plane itself never writes a workload.
 *
 * A perpetual reconcile loop is deliberately *not* modelled as a workflow: a workflow writes a step
 * transition per cycle, so a steady-state service would grow its journal forever — the failure the
 * "refuse an identical observation" guard already exists to prevent.
 *
 * `operator % Test` is there for the same reason as `cli % Test`: a custom resource is a wire
 * format with two ends, and only a test running both of them catches the two disagreeing.
 */
lazy val controlPlane = project
  .in(file("controlplane"))
  .dependsOn(
    controlPlaneApi,
    crd,
    sdk,
    runtime,
    http,
    // The control plane is an ankka service: it exports its telemetry as any service does.
    telemetryOtlp,
    // test->test as well: the control plane's suites mint tokens with the module's test issuer, so
    // there is one test issuer as there is one verifier.
    authOidc % "compile;test->test",
    cli      % Test,
    // test->test as well: the cluster suites share the image-import helper, and since feature
    // 004 both modules' suites must deploy a real ankka image to see a service go Ready.
    operator % "test->test;test->compile",
    testkit  % Test,
    testPki  % Test,
    // ErasureKeyringFeatures runs the keyring's server in the suite's JVM (feature 042).
    keyring % Test,
    // GrpcClusterSuite calls the deployed sample over gRPC from the host, through the gateway.
    grpc            % Test,
    shoppingCartApi % Test
  )
  .enablePlugins(JavaAppPackaging, DockerPlugin)
  .settings(commonSettings)
  .settings(dockerSettings)
  .settings(
    name                := "ankka-controlplane",
    publish / skip      := true,
    Compile / mainClass := Some("ankka.controlplane.runControlPlane"),
    dockerExposedPorts  := Seq(9000),
    libraryDependencies ++= Seq(fabric8, testcontainersK3s % Test, awsS3 % Test),
    // SampleDeploymentClusterSuite deploys the *real* shopping cart, so something has to build its
    // image before the suite starts, and `sbt test` has to keep working with no preparatory step.
    //
    // A build-level task dependency, NOT a classpath one: controlPlane gains no dependency on
    // shoppingCart in any compilation scope, and the module graph is unchanged.
    //
    // The taskDyn is on a helper and not on `Test / test` itself on purpose. A reference to
    // `Test / test` inside its own taskDyn resolves against the *final* settings at run time, not
    // the previous definition — that is a cycle, not an override.
    sampleImageForClusterTests := Def.taskDyn {
      // Read in sbt's own JVM, at task-graph time. A switch that skips the suite but still spends
      // a minute building an image it will not use is not skipping it.
      if (sys.props.get("ankka.cluster.tests").contains("off")) Def.task(())
      else
        Def.task {
          // ControlPlaneClusterSuite (feature 004) deploys the control plane itself into k3s.
          (shoppingCart / Docker / publishLocal).value
          (Docker / publishLocal).value // this project's own image, unscoped to avoid self-reference
          // The proxy the operator runs beside every web-hosted process (feature 021).
          (proxy / Docker / publishLocal).value
          // The mover a move of a bucket runs as a Job (feature 039).
          (storageMover / Docker / publishLocal).value
          // The keeper beside the installation's model server (feature 053).
          (modelKeeper / Docker / publishLocal).value
          // The installation's keyring (feature 042).
          (keyring / Docker / publishLocal).value
          // The console (feature 017), deployed beside it: a Node image Docker builds, not sbt.
          val console = (ThisBuild / baseDirectory).value / "console"
          val built   = scala.sys.process
            .Process(Seq("docker", "build", "-q", "-t", "ankka-console:latest", console.getPath))
            .!
          if (built != 0) sys.error(s"docker build of $console failed ($built)")
          // The shopping cart's interface (feature 021): a Node image Docker builds, under this
          // build's tag, as a suite names every image.
          val web      = (ThisBuild / baseDirectory).value / "samples" / "shopping-cart-web"
          val tag      = version.value.replace('+', '-')
          val webBuilt = scala.sys.process
            .Process(
              Seq("docker", "build", "-q", "-t", s"sample-shopping-cart-web:$tag", web.getPath)
            )
            .!
          if (webBuilt != 0) sys.error(s"docker build of $web failed ($webBuilt)")
          ()
        }
    }.value,
    // Both, as for templateArtifacts: `testOnly` is how one k3s suite is run, and since the suites
    // name the sample by the build's own version tag, an image from an earlier sbt session (a
    // different dynver timestamp on a dirty tree) is not the one they ask for.
    Test / test     := (Test / test).dependsOn(sampleImageForClusterTests).value,
    Test / testOnly := (Test / testOnly).dependsOn(sampleImageForClusterTests).evaluated
  )

/**
 * The sidecar protocol (feature 009): protobuf messages and gRPC service stubs.
 *
 * Depends on nothing of ankka's and nothing published depends on it — the `.proto` files, the
 * encoding document and the fixtures under `protocol/` are the artifact an SDK consumes, not this
 * jar. Generated code is not warning-free under `-Wunused`, so this project has its own flags.
 */
lazy val protocol = project
  .in(file("protocol"))
  .settings(commonSettings)
  .settings(
    name           := "ankka-protocol",
    publish / skip := true,
    // Generated code only: no `-source:3.7` (it warns on every `_` wildcard ScalaPB emits) and no
    // `-Wunused`. The one promise kept is that `sbt compile` stays warning-free.
    scalacOptions        := Seq("-encoding", "UTF-8", "-source:3.3"),
    Compile / PB.targets := Seq(
      scalapb.gen(grpc = true) -> (Compile / sourceManaged).value / "scalapb"
    ),
    libraryDependencies ++= Seq(
      scalapbRuntime % "protobuf",
      scalapbRuntime,
      scalapbRuntimeGrpc,
      grpcStub,
      // Declared, not left to scalapb-runtime-grpc, which brings it at the plugin's own grpc-java.
      grpcProtobuf,
      grpcNettyShaded
    )
  )

/**
 * The sidecar (feature 009): ankka's runtime with a `main` that boots from a discovery handshake
 * with a developer's process in another language, instead of from a Scala builder.
 *
 * An application, beside the operator and control plane, because it needs `http` and `agent` and
 * `runtime` must not. It is the thing that gets an image; the remote descriptors and the
 * conversation seam it implements live in `runtime`.
 */
lazy val sidecar = project
  .in(file("sidecar"))
  // operator test->test for ClusterImages and the k3s helpers, and test->compile for the
  // Operator itself: SidecarClusterSuite runs the real operator against k3s with a process-hosted
  // service, the same way the control plane's cluster suites do.
  .dependsOn(
    runtime,
    http,
    // test->test: the conformance suite mints tokens with the module's test issuer.
    authOidc % "compile;test->test",
    agent,
    // An MCP endpoint a process declares is served by the sidecar (feature 054).
    mcp,
    protocol,
    // The image every process-hosted and module-hosted service runs: it exports for them, so their
    // developers write no telemetry code. test->test for the fake collector.
    telemetryOtlp % "compile;test->test",
    testkit       % Test,
    // The conformance suite hosts a reference written through the Java SDK, or through the Kotlin
    // one over it, whose class path then holds only what Kotlin adds (feature 058).
    sdkJava    % "test->test",
    agentJava  % "test->test",
    operator   % "test->test;test->compile",
    testPki    % Test,
    testOllama % Test
  )
  .enablePlugins(JavaAppPackaging, DockerPlugin)
  .settings(commonSettings)
  .settings(dockerSettings)
  .settings(
    name                := "ankka-sidecar",
    publish / skip      := true,
    Compile / mainClass := Some("ankka.sidecar.Main"),
    dockerExposedPorts  := Seq(9000),
    // A module's directory store on a developer's machine (feature 055): the working directory,
    // /opt/docker, is not the image user's to write, and a store it cannot write stops the start. A
    // mounted ANKKA_STORAGE_DIR replaces it; in a cluster the store is S3 and this is never read.
    dockerEnvVars := Map("ANKKA_STORAGE_DIR" -> "/tmp/ankka-storage"),
    // The heap is 30% of the container's memory, stated (2026-11-06, feature 042). Left to the JVM
    // it was a quarter, 128 MiB at the default 512Mi, and Chicory's compile of a module is the
    // peak: the Rust conformance reference needs about 110 MiB for it alone (97 to 104 before
    // 042's cases), so the wasm pod ran out of heap during start and was never ready. Half was too
    // much the other way: once compiled, the JVM commits about 130 MiB beside the heap (metaspace,
    // code, symbols, arenas) before threads, direct buffers and libc, and a pod at its limit stalls
    // for a minute at a time and is killed. 35% still failed a rolling restart: the last old pod's
    // shutdown stalled ten seconds and its peers' requests with it, which main at a quarter never
    // did; 30% passed. An exhausted heap ends the process, so the kubelet
    // restarts it and the reason reaches the service's status, rather than leaving the thread it
    // hit dead.
    Universal / javaOptions ++= Seq(
      "-J-XX:MaxRAMPercentage=30",
      "-J-XX:MinRAMPercentage=30",
      "-J-XX:+ExitOnOutOfMemoryError"
    ),
    // The schema, as files, at /opt/docker/ddl: the Python integration testkit starts its own
    // Postgres and copies the DDL out of this image, so a test can never pass against a schema
    // the platform does not have — the same rule as AnkkaTestKit, from the other side.
    Universal / mappings ++= {
      val ddl = (runtime / Compile / resourceDirectory).value / "ankka" / "ddl"
      (ddl * "*.sql").get.map(f => f -> s"ddl/${f.getName}")
    },
    libraryDependencies ++= Seq(
      logback,
      testcontainersK3s % Test,
      chicoryRuntime,
      chicoryCompiler,
      // Assembles the small text modules WasmHostSuite needs to show each refusal.
      chicoryWabt % Test
    ),
    // Named, not discovered: ankka-testkit, a test dependency, ships a logback-test.xml of its own.
    Test / javaOptions += "-Dlogback.configurationFile=logback-sidecar-test.xml",
    // SidecarClusterSuite deploys this project's own image by the build's version tag, so the
    // image has to come from this sbt session — as sampleImageForClusterTests for the operator's
    // suites. On both test and testOnly, for the same reason as there. A full `buildAll` found it
    // missing: the sidecar tests ran before any image had been built.
    sidecarImageForClusterTests := Def.taskDyn {
      if (sys.props.get("ankka.cluster.tests").contains("off")) Def.task(())
      else Def.task { val _ = (Docker / publishLocal).value }
    }.value,
    // And the Scala sample's: SidecarClusterSuite deploys it beside a Python service, which calls one
    // of its routes as itself (feature 025). A task dependency only — the sidecar's classpath gains
    // nothing of the sample's.
    sampleImageForClusterTests := Def.taskDyn {
      if (sys.props.get("ankka.cluster.tests").contains("off")) Def.task(())
      else Def.task { val _ = (shoppingCart / Docker / publishLocal).value }
    }.value,
    Test / test := (Test / test)
      .dependsOn(sidecarImageForClusterTests, sampleImageForClusterTests)
      .value,
    Test / testOnly := (Test / testOnly)
      .dependsOn(sidecarImageForClusterTests, sampleImageForClusterTests)
      .evaluated
  )

/**
 * The rules of a web-hosted service's proxy (feature 021): who is admitted, what a process is told,
 * where a mount or a call goes, and the engine that applies them over the JDK's own HTTP server and
 * client. It depends on nothing of ankka's and nothing of Pekko's, so the CLI's native image can
 * carry it: `ankka local web` and the proxy in a cluster are the same code, as a build fact.
 */
lazy val proxyCore = project
  .in(file("proxy-core"))
  .settings(commonSettings)
  .settings(
    name                        := "ankka-proxy-core",
    publish / skip              := true,
    libraryDependencies += munit % Test,
    // The JDK's client reads its restricted-header list once, when its classes load, so the proxy's
    // `Host` is allowed by an option every JVM that runs the engine is started with.
    Test / javaOptions += "-Djdk.httpclient.allowRestrictedHeaders=host"
  )

/**
 * The proxy beside a web-hosted service's process (feature 021): `proxy-core`'s engine with the
 * cluster's half, mutual TLS from `RotatingTls` and the caller from `Caller.fromCertificate`. An
 * image, `ankka-proxy`, that the operator runs in every web-hosted pod; never published.
 */
lazy val proxy = project
  .in(file("proxy"))
  // proxyCore test->test for the stand-in process its engine suite drives; http test->test for
  // PreFeatureCaller, the frozen reading of a certificate the features use.
  .dependsOn(
    proxyCore % "compile->compile;test->test",
    runtime,
    http    % "compile->compile;test->test",
    testPki % Test,
    testkit % Test
  )
  .enablePlugins(JavaAppPackaging, DockerPlugin)
  .settings(commonSettings)
  .settings(dockerSettings)
  .settings(
    name                := "ankka-proxy",
    publish / skip      := true,
    Compile / mainClass := Some("ankka.proxy.Main"),
    dockerExposedPorts  := Seq(9000, 7627),
    libraryDependencies += logback,
    Universal / javaOptions ++= Seq(
      "-Djdk.httpclient.allowRestrictedHeaders=host",
      // A small fixed allotment (research R19): one GC thread, the C1 compiler alone and a JVM that
      // sees one processor start faster and use less memory, and the proxy is I/O bound.
      "-J-XX:+UseSerialGC",
      "-J-XX:TieredStopAtLevel=1",
      "-J-XX:ActiveProcessorCount=1"
    ),
    Test / javaOptions += "-Djdk.httpclient.allowRestrictedHeaders=host",
    // Named, not discovered: ankka-testkit and http's tests both ship a logback-test.xml here.
    Test / javaOptions += "-Dlogback.configurationFile=logback-proxy-test.xml"
  )

/**
 * The storage mover (feature 039): copies one service's objects from its bucket in Garage to its
 * bucket in Google Cloud Storage, and checks every object on both sides. The operator runs it as a
 * Job, holding the service's two storage credentials and nothing else. Its own module and image
 * because the operator may carry no S3 client; it depends on nothing of ankka's.
 */
lazy val storageMover = project
  .in(file("storage-mover"))
  .enablePlugins(JavaAppPackaging, DockerPlugin)
  .settings(commonSettings)
  .settings(dockerSettings)
  .settings(
    name                 := "ankka-storage-mover",
    publish / skip       := true,
    Docker / packageName := "ankka-storage-mover",
    Compile / mainClass  := Some("ankka.mover.Main"),
    libraryDependencies ++= Seq(awsS3, logback, testcontainers % Test)
  )

/**
 * The model server's keeper (feature 053): the program beside Ollama in the installation's model
 * server pod. It is the mutual-TLS door only a service of the installation can open, the loop that
 * fetches, loads and removes the declared models, the status document the operator and the control
 * plane read, and the probe. Its own module and image because nothing that exists can run in that
 * pod: the sidecar needs a cluster and a database, and the proxy admits under one service's
 * identity. Nothing depends on it.
 */
lazy val modelKeeper = project
  .in(file("model-keeper"))
  .dependsOn(
    proxy,
    runtime,
    telemetryOtlp,
    testPki    % Test,
    testOllama % Test,
    testkit    % Test
  )
  .enablePlugins(JavaAppPackaging, DockerPlugin)
  .settings(commonSettings)
  .settings(dockerSettings)
  .settings(
    name                 := "ankka-model-keeper",
    publish / skip       := true,
    Docker / packageName := "ankka-model-keeper",
    Compile / mainClass  := Some("ankka.modelkeeper.Main"),
    dockerExposedPorts   := Seq(8443, 8080, 7627),
    libraryDependencies ++= Seq(logback, testcontainers % Test),
    // The proxy's allotment (research R19 of feature 021): the keeper is I/O bound too.
    Universal / javaOptions ++= Seq(
      "-Djdk.httpclient.allowRestrictedHeaders=host",
      "-J-XX:+UseSerialGC",
      "-J-XX:TieredStopAtLevel=1",
      "-J-XX:ActiveProcessorCount=1"
    ),
    Test / javaOptions += "-Djdk.httpclient.allowRestrictedHeaders=host",
    // Named, not discovered, as the proxy's is: testkit ships a logback-test.xml.
    Test / javaOptions += "-Dlogback.configurationFile=logback-keeper-test.xml",
    // One processor, as the image has: one carrier for every virtual thread (MainSuite).
    Test / javaOptions += "-XX:ActiveProcessorCount=1"
  )

/**
 * The installation's keyring (feature 042): every data subject's key, wrapped by its project's key
 * and the installation's root key, in a database of its own where destroying a key leaves nothing
 * behind. Not an ankka application, as the operator is not: an application's journal is
 * append-only, the one store a destroyed key must never be in. It serves the platform's programs
 * over mutual TLS as `ankka://platform/keyring`, by pekko-http (routes, and one WebSocket per
 * instance for notices).
 */
lazy val keyring = project
  .in(file("keyring"))
  .dependsOn(http, authOidc, telemetryOtlp, testPki % Test, testkit % Test)
  .enablePlugins(JavaAppPackaging, DockerPlugin)
  .settings(commonSettings)
  .settings(dockerSettings)
  .settings(
    name                 := "ankka-keyring",
    publish / skip       := true,
    Docker / packageName := "ankka-keyring",
    Compile / mainClass  := Some("ankka.keyring.Main"),
    dockerExposedPorts   := Seq(8443, 7627),
    libraryDependencies ++= Seq(logback, r2dbcPostgres, testcontainers % Test)
  )

/**
 * A stand-in Ollama on loopback with a scriptable catalogue (feature 053), for the keeper's suites
 * and the sidecar's. A test helper like `testPki`: never published, no ankka dependency.
 */
lazy val testOllama = project
  .in(file("modules/test-ollama"))
  .settings(commonSettings)
  .settings(
    name           := "ankka-test-ollama",
    publish / skip := true
  )

/** The `ankka` command-line client. */
lazy val cli = project
  .in(file("cli"))
  .dependsOn(controlPlaneApi, proxyCore)
  .settings(commonSettings)
  .enablePlugins(JavaAppPackaging, GraalVMNativeImagePlugin)
  .settings(
    name := "ankka-cli",
    // `sbt cli/GraalVMNativeImage/packageBin` is the CLI as one executable with no JVM to install:
    // cli/target/graalvm-native-image/ankka. It needs a GraalVM's `native-image` on PATH or named
    // by GRAALVM_HOME. What the image must carry (the docs, the console's files) is declared in the
    // jar itself, under META-INF/native-image, so any native build of this jar gets it right.
    GraalVMNativeImage / name := "ankka",
    graalVMNativeImageCommand := sys.env
      .get("GRAALVM_HOME")
      .map(home => s"$home/bin/native-image")
      .getOrElse("native-image"),
    publish / skip := true,
    // `sbt cli/stage` is how the CLI is run as a program: target/universal/stage/bin/ankka.
    executableScriptName := "ankka",
    // JavaAppPackaging drags DockerPlugin in, and root's `docker:publishLocal` aggregates to every
    // project that has the task. The CLI is a local binary, never an image: make the task a no-op
    // here rather than let it build one.
    Docker / publishLocal := {},
    Docker / publish      := {},
    libraryDependencies ++= Seq(decline, munit % Test, swaggerParser % Test) ++
      jacksonForSchemas.map(_ % Test),
    // `ankka local web` runs the proxy's engine; see proxyCore.
    Test / javaOptions += "-Djdk.httpclient.allowRestrictedHeaders=host",
    // The documentation this CLI's version was built with, for `ankka mcp` to serve: every public
    // page under docs/ onto the classpath at ankka/docs/, with an index, because a directory inside a
    // jar cannot be listed. Every form docs/release-patterns.txt lists names the CLI's release (its
    // version on a tag, the last release before it otherwise), written to release.txt beside the
    // pages, so a page tells the model to install the release it is talking to.
    Compile / resourceGenerators += Def.task {
      val docs = (ThisBuild / baseDirectory).value / "docs"
      ReleasePatterns.bundle(
        docs,
        (Compile / resourceManaged).value / "ankka" / "docs",
        ReleasePatterns.release(version.value, isSnapshot.value, previousStableVersion.value),
        ReleasePatterns.read(docs / "release-patterns.txt")
      )
    }.taskValue,
    // The same bundling over a fixture page that names an old release in a release form, which `docs
    // sync` never moves: `DocsBundleSuite` reads it, so a bundle made without the rewrite fails there
    // even while docs/ already names the release the bundle would.
    Test / resourceGenerators += Def.task {
      ReleasePatterns.bundle(
        (Test / sourceDirectory).value / "release-fixture",
        (Test / resourceManaged).value / "ankka" / "release-fixture",
        ReleasePatterns.release(version.value, isSnapshot.value, previousStableVersion.value),
        ReleasePatterns.read((ThisBuild / baseDirectory).value / "docs" / "release-patterns.txt")
      )
    }.taskValue,
    // The Python, TypeScript and Rust templates `ankka init --language` renders (Scaffold): each language's
    // own files from cli/src/main/templates/<language>, the files every language shares from
    // common/ (and every service's from common-service/), and the agent skills a project carries, from the rendered copy in marketplace/ — the
    // same skills the Scala template carries. Onto the classpath at ankka/templates/<language>/ with
    // an index, because a directory inside a jar cannot be listed. Walked by hand rather than through
    // unmanagedResources, whose default filter drops hidden files, and a template is mostly
    // .github/, .claude/ and .gitignore.
    Compile / resourceGenerators += Def.task {
      val root      = (ThisBuild / baseDirectory).value
      val templates = (Compile / sourceDirectory).value / "templates"
      val skills    = root / "marketplace" / "plugins" / "ankka" / "skills"
      val out       = (Compile / resourceManaged).value / "ankka" / "templates"
      // A machine's litter is not part of a template: it would land in every project made from it.
      val litter: File => Boolean = f =>
        f.getName == ".DS_Store" || f.getPath.contains("__pycache__") || f.getPath
          .contains("node_modules")
      def filesUnder(dir: File): Seq[(String, File)] =
        (dir ** AllPassFilter).get
          .filter(f => f.isFile && !litter(f))
          .flatMap(f => IO.relativize(dir, f).map(_ -> f))
      IO.delete(out)
      // Java and Kotlin are hosted in the runtime's own process, so they carry a compose file of
      // their own (Postgres only) in place of common-service's, which starts the sidecar.
      val embedded = Set("java", "kotlin")
      // A project of several services (feature 062) carries common/, its own files, the rendered
      // skills, and the family's spec-kit extensions with the skills their commands and hooks run;
      // spec-kit's own files are its installer's. A Scala service inside a project carries only
      // its skeleton: the project owns the build, the workflows and everything else.
      val specKit: Seq[(String, File)] =
        Seq("bdd", "review", "design-build").flatMap { ext =>
          filesUnder(root / ".specify" / "extensions" / ext).map { case (relative, f) =>
            s".specify/extensions/$ext/$relative" -> f
          }
        } ++ Seq(
          "speckit-bdd-check",
          "speckit-bdd-features",
          "speckit-review",
          "speckit-design",
          "speckit-build"
        )
          .flatMap { skill =>
            filesUnder(root / ".claude" / "skills" / skill).map { case (relative, f) =>
              s".claude/skills/$skill/$relative" -> f
            }
          }
      Seq(
        "python",
        "typescript",
        "rust",
        "go",
        "web",
        "java",
        "kotlin",
        "project",
        "project-service-scala"
      ).flatMap { language =>
        // common/ is every template's; common-service/ (the compose file that starts the sidecar)
        // only a process service's, which a web-hosted interface and an embedded one are not.
        // `.scaffold-modes` beside a template's root names its binary and executable files; the one
        // in common/ (the git hooks) applies to every template.
        def modesIn(modesFile: File): Map[String, String] =
          if (!modesFile.exists) Map.empty
          else
            IO.readLines(modesFile)
              .map(_.trim)
              .filter(l => l.nonEmpty && !l.startsWith("#"))
              .map { line =>
                line.split("\\s+") match {
                  case Array(path, mode) if mode == "binary" || mode == "exec" => path -> mode
                  case _ => sys.error(s"$modesFile: '$line' is not 'path binary' or 'path exec'")
                }
              }
              .toMap
        val modesFile = templates / language / ".scaffold-modes"
        val modes     =
          (if (language == "project-service-scala") Map.empty[String, String]
           else modesIn(templates / "common" / ".scaffold-modes")) ++ modesIn(modesFile)
        val own   = filesUnder(templates / language).filterNot(_._1 == ".scaffold-modes")
        val files = (language match {
          case "project-service-scala" => own
          case "project"               =>
            filesUnder(templates / "common").filterNot(_._1 == ".scaffold-modes") ++ own ++
              filesUnder(skills).map { case (relative, f) => s".claude/skills/$relative" -> f } ++
              specKit
          case _ =>
            filesUnder(templates / "common").filterNot(_._1 == ".scaffold-modes") ++
              (if (language == "web" || embedded(language)) Nil
               else filesUnder(templates / "common-service")) ++ own ++
              filesUnder(skills).map { case (relative, f) => s".claude/skills/$relative" -> f }
        }).sortBy(_._1)
        val duplicated =
          files.groupBy(_._1).collect { case (path, copies) if copies.size > 1 => path }
        if (duplicated.nonEmpty)
          sys.error(s"the $language template has ${duplicated.mkString(", ")} more than once")
        val copied = files.map { case (relative, file) =>
          val target = out / language / relative
          IO.copyFile(file, target)
          target
        }
        val unlisted = modes.keySet -- files.map(_._1)
        if (unlisted.nonEmpty)
          sys.error(s"$modesFile names ${unlisted.mkString(", ")}, which the template lacks")
        val index = out / language / "index.txt"
        IO.write(
          index,
          files
            .map { case (relative, _) => modes.get(relative).fold(relative)(m => s"$relative  $m") }
            .mkString("", "\n", "\n")
        )
        index +: copied
      }
    }.taskValue,
    // The schema every runtime version applies (feature 066): `ankka local up` gives a service's
    // database the schema of the CLI's own version from this copy, so a project made from the
    // template pulls no sidecar image for it. Every file of the canonical directory, by glob, onto
    // the classpath at ankka/ddl/ with an index, as the templates are.
    Compile / resourceGenerators += Def.task {
      val ddl =
        (ThisBuild / baseDirectory).value / "kustomization" / "components" / "postgres" / "ddl"
      val out   = (Compile / resourceManaged).value / "ankka" / "ddl"
      val files = (ddl * "*.sql").get.sortBy(_.getName)
      if (files.isEmpty) sys.error(s"$ddl holds no schema file")
      IO.delete(out)
      val copied = files.map { f =>
        val target = out / f.getName
        IO.copyFile(f, target)
        target
      }
      val index = out / "index.txt"
      IO.write(index, files.map(_.getName).mkString("", "\n", "\n"))
      index +: copied
    }.taskValue,
    // TemplateSuite expands the template into a build outside this one, which resolves ankka from
    // ~/.ivy2/local — so the artifacts have to be there first. A build-level task dependency, the
    // same shape as sampleImageForClusterTests; off with -Dankka.template.tests=off, or with a
    // list that does not name scala (`=python`). On both `test` and `testOnly`: the second is how a
    // single suite is run, and it does not go through the first.
    templateArtifacts := Def.taskDyn {
      // The switch also takes a list of languages (TemplateSwitch); `scala` needs the Ivy publish,
      // `java` and `kotlin` the Maven one (their builds resolve from ~/.m2), nothing else either.
      val selected = sys.props.get("ankka.template.tests")
      val named    = selected.toSeq.flatMap(_.split(',').map(_.trim))
      val jvm      = named.exists(l => l == "java" || l == "kotlin")
      if (jvm)
        // Everything ankka-java, ankka-java-agent and ankka-java-testkit reach, as POMs and jars
        // in ~/.m2/repository, so `./mvnw` and `./gradlew` resolve this commit's SDK.
        Def.task {
          (core / publishM2).value
          (sdk / publishM2).value
          (runtime / publishM2).value
          (http / publishM2).value
          (grpc / publishM2).value
          (telemetryOtlp / publishM2).value
          (agent / publishM2).value
          (authOidc / publishM2).value
          (mcp / publishM2).value
          (testkit / publishM2).value
          (sdkJava / publishM2).value
          (agentJava / publishM2).value
          (testkitJava / publishM2).value
          // The Kotlin SDK is Gradle's to build: published beside the Java one, at its version.
          val v   = (sdkJava / version).value
          val dir = (ThisBuild / baseDirectory).value / "sdks" / "kotlin"
          if (named.contains("kotlin")) {
            val gradle = Seq(
              "./gradlew",
              "--no-daemon",
              "-q",
              s"-PankkaVersion=$v",
              s"-Pversion=$v",
              "publishToMavenLocal"
            )
            if (scala.sys.process.Process(gradle, dir).! != 0)
              sys.error(s"${gradle.mkString(" ")} failed in $dir")
          }
          ()
        }
      else if (
        selected.exists(s => s == "off" || !(named.contains("scala") || named.contains("project")))
      )
        Def.task(())
      else
        // Eight of the ten by name: a task dependency on the root's publishLocal runs only the
        // root's own (skipped) publish — aggregation is how the command line fans out, not the task
        // graph. controlPlaneApi is a client's library; the template is a service.
        // `grpc` is here for the suite's last case, which adds a gRPC endpoint to the expansion as
        // the documentation says to.
        // authOidc is for a service with users of its own, and the template has none.
        Def.task {
          (core / publishLocal).value
          (sdk / publishLocal).value
          (runtime / publishLocal).value
          (http / publishLocal).value
          (grpc / publishLocal).value
          (agent / publishLocal).value
          (testkit / publishLocal).value
          // The template's build names the exporter, so a project it makes exports when deployed.
          (telemetryOtlp / publishLocal).value
          ()
        }
    }.value,
    Test / test     := (Test / test).dependsOn(templateArtifacts).value,
    Test / testOnly := (Test / testOnly).dependsOn(templateArtifacts).evaluated
  )

/**
 * The one sample packaged as an image, because it is the one that can prove the platform end to end
 * with no credentials: `multiAgentPlanner` needs a model API key to do anything at all.
 */
lazy val shoppingCart = project
  .in(file("samples/shopping-cart"))
  // `agent` because the cart carries an assistant, as the Python and TypeScript carts do — the three
  // samples are one service written three times, and a component missing from one makes its
  // documentation page unable to show all three.
  .dependsOn(
    sdk,
    runtime,
    http,
    grpc,
    authOidc,
    shoppingCartApi,
    agent,
    mcp,
    telemetryOtlp,
    testkit % Test
  )
  .enablePlugins(JavaAppPackaging, DockerPlugin)
  .settings(commonSettings)
  .settings(dockerSettings)
  .settings(
    name           := "sample-shopping-cart",
    publish / skip := true,
    // `@main def runShoppingCart()` compiles to a top-level class of exactly this name. Explicit
    // for the reason on the operator's setting: discovery is one new @main from an ambiguous-main
    // failure unrelated to whatever changed.
    Compile / mainClass := Some("runShoppingCart"),
    dockerExposedPorts  := Seq(9000, 9090),
    // Feature 067: the sample's document is read as OpenAPI 3.1 by its own suite.
    libraryDependencies += swaggerParser % Test
  )

/**
 * The shopping cart's service definition and the code ScalaPB generates from it — a project of its
 * own, as a service's should be, because generated code does not compile cleanly under the flags
 * the cart's own code is held to. The documentation's gRPC page tells a developer to do the same.
 */
lazy val shoppingCartApi = project
  .in(file("samples/shopping-cart-api"))
  .settings(commonSettings)
  .settings(
    name                 := "sample-shopping-cart-api",
    publish / skip       := true,
    scalacOptions        := Seq("-encoding", "UTF-8", "-source:3.3"),
    Compile / PB.targets := Seq(
      scalapb.gen(grpc = true) -> (Compile / sourceManaged).value / "scalapb"
    ),
    libraryDependencies ++= Seq(
      scalapbRuntime % "protobuf",
      scalapbRuntime,
      scalapbRuntimeGrpc,
      grpcStub,
      grpcProtobuf
    )
  )

lazy val multiAgentPlanner = project
  .in(file("samples/multi-agent-planner"))
  .dependsOn(sdk, runtime, http, agent, testkit % Test)
  .settings(commonSettings)
  .settings(name := "sample-multi-agent-planner", publish / skip := true)

/**
 * The research digest: two scheduled blueprints, a daily watch and a weekly digest, composing
 * through the service's own records. Offline in its tests; live, it needs a model key, a judgment
 * provider and the literature sources.
 */
lazy val researchDigest = project
  .in(file("samples/research-digest"))
  .dependsOn(sdk, runtime, http, agent, testkit % Test)
  .settings(commonSettings)
  .settings(name := "sample-research-digest", publish / skip := true)

/**
 * The whole build, one command: `sbt buildAll`.
 *
 * Format check first because it is nearly free and should fail before anything slower runs;
 * `docker:publishLocal` last because it only does useful work once compilation and tests have
 * already passed. Root aggregation means this needs no per-module wiring — `docker:publishLocal` at
 * root builds the image of every project with `DockerPlugin` enabled and skips every other project,
 * the same way `compile` and `test` already do.
 */
/**
 * The Java SDK (feature 058): a Java API with nothing of Scala on its surface, and a Scala bridge
 * beside it that builds the Scala SDK's descriptors from annotated Java classes, read once at
 * start. Java and Scala sources compile together (sbt's mixed order), so the bridge can reach the
 * SDK's `private[ankka]` hooks and the Java API can call the bridge. No `_3` suffix: a Java
 * developer's build names `ankka-java`. `SurfaceSuite` holds the surface to Java types.
 */
lazy val javaSdkSettings = Seq(
  crossPaths := false,
  // Lint the Java a developer reads, as `-Werror` holds the Scala. Scoped to `compile` so javadoc
  // never receives it. `serial` is off: method references are Serializable by design (R2).
  Compile / compile / javacOptions ++= Seq(
    "-Xlint:all,-serial,-processing,-this-escape",
    "-Werror"
  ),
  // Handlers' parameter names are read when a route binds a parameter by name.
  Compile / compile / javacOptions += "-parameters",
  Test / compile / javacOptions += "-parameters",
  // javadoc refuses a module with no class in it ("No public or protected classes found"), which
  // a module holding only its package-info is; its doc jar is then empty rather than a failure.
  Compile / doc / sources := {
    val all = (Compile / doc / sources).value
    if (all.forall(_.getName == "package-info.java")) Nil else all
  }
)

lazy val sdkJava = project
  .in(file("modules/sdk-java"))
  .dependsOn(
    core,
    sdk,
    runtime,
    http,
    grpc,
    mcp,
    telemetryOtlp,
    testkit      % Test,
    grpcFixtures % Test
  )
  .settings(commonSettings)
  .settings(javaSdkSettings)
  .settings(
    name := "ankka-java",
    libraryDependencies ++= Seq(jspecify, testcontainersPg % Test)
  )

/** Agents, autonomous agents, judgments, blueprints and MCP endpoints in Java (feature 058). */
lazy val agentJava = project
  .in(file("modules/agent-java"))
  .dependsOn(sdkJava % "compile;test->test", agent, mcp, testkit % Test)
  .settings(commonSettings)
  .settings(javaSdkSettings)
  .settings(name := "ankka-java-agent")

/** The Java test kits over the Scala ones, sharing their reduction (feature 058). */
lazy val testkitJava = project
  .in(file("modules/testkit-java"))
  .dependsOn(
    sdkJava % "compile;test->test",
    agentJava,
    testkit,
    mcp      % "test->test",
    authOidc % "test->test"
  )
  .settings(commonSettings)
  .settings(javaSdkSettings)
  .settings(name := "ankka-java-testkit")

/** The shopping cart written in Java, held to the sample's own features (feature 058). */
lazy val shoppingCartJava = project
  .in(file("samples/shopping-cart-java"))
  .dependsOn(sdkJava % "compile;test->test", agentJava, testkitJava % Test, shoppingCart % Test)
  .settings(commonSettings)
  .settings(
    name           := "sample-shopping-cart-java",
    publish / skip := true,
    Compile / compile / javacOptions += "-parameters",
    Compile / mainClass := Some("shoppingcart.javasdk.Main")
  )

addCommandAlias(
  "buildAll",
  "; scalafmtCheckAll ; scalafmtSbtCheck ; compile ; test ; docker:publishLocal"
)

lazy val root = project
  .in(file("."))
  .aggregate(
    core,
    testPki,
    sdk,
    runtime,
    http,
    grpc,
    grpcFixtures,
    authOidc,
    agent,
    mcp,
    testkit,
    telemetryOtlp,
    graphSink,
    controlPlaneApi,
    crd,
    operator,
    controlPlane,
    cli,
    protocol,
    sidecar,
    proxyCore,
    proxy,
    storageMover,
    modelKeeper,
    keyring,
    testOllama,
    shoppingCart,
    shoppingCartApi,
    multiAgentPlanner,
    researchDigest,
    sdkJava,
    agentJava,
    testkitJava,
    shoppingCartJava
  )
  .settings(
    name           := "ankka",
    publish / skip := true
  )
