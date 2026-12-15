// $name;format="norm"$ — an ankka service.
//
// ankka's libraries come from maven.ankka.cloud (or ~/.ivy2/local while the platform is being
// developed); everything else from Maven Central. The same version is declared in service.json as `runtime`: change both together
// when upgrading — see README.md, "Upgrading ankka".
val ankkaVersion = "$ankka_version$"

// The service name is also the image name, the descriptor's name, and — once exposed — the first
// label of the hostname, so it has to be one Kubernetes and DNS accept. Checked here so that a
// name the template's normalisation could not fix fails at the first `sbt` invocation, with the
// rule, rather than at `ankka services apply`.
val serviceName = "$name;format="norm"$"
// (Top-level statements in an sbt build must be settings or vals, hence the val.)
val serviceNameChecked: String = {
  val valid = serviceName.matches("[a-z]([-a-z0-9]{0,61}[a-z0-9])?")
  if (!valid)
    sys.error(
      s"'\$serviceName' is not a valid service name: lowercase letters, digits and hyphens, " +
        "starting with a letter, not ending with a hyphen, at most 63 characters"
    )
  serviceName
}

// For the whole build, so a subproject added beside the service — the generated code of a gRPC
// service definition, say — is built with the same Scala version.
ThisBuild / scalaVersion := "3.9.0"
ThisBuild / resolvers    += "ankka" at "https://maven.ankka.cloud"

lazy val root = project
  .in(file("."))
  .enablePlugins(JavaAppPackaging, DockerPlugin)
  .settings(
    name         := serviceNameChecked,
    scalacOptions ++= Seq("-deprecation", "-feature", "-Wunused:all"),
    libraryDependencies ++= Seq(
      "cloud.ankka" %% "ankka-sdk"     % ankkaVersion,
      "cloud.ankka" %% "ankka-runtime" % ankkaVersion,
      "cloud.ankka" %% "ankka-http"    % ankkaVersion,
      // Exports this service's traces and metrics to the collector the installation names; with
      // none named it starts nothing. Nothing in the code names it.
      "cloud.ankka" %% "ankka-telemetry-otlp" % ankkaVersion,
      // "cloud.ankka" %% "ankka-agent" % ankkaVersion,   // agents: uncomment
      // "cloud.ankka" %% "ankka-auth-oidc" % ankkaVersion,   // your users' tokens: uncomment
      // "cloud.ankka" %% "ankka-mcp" % ankkaVersion,   // MCP endpoints: uncomment
      "cloud.ankka" %% "ankka-testkit" % ankkaVersion % Test,
      "org.scalameta"           %% "munit"         % "1.3.6"      % Test
    ),
    // The test kit starts a throwaway Postgres in Docker; a forked JVM keeps its lifecycle out of
    // sbt's own process.
    Test / fork := true,

    // The version the image is tagged with. Locally sbt's own default; in CI the tag being
    // released, or the commit for a manual run — see .github/workflows/deploy.yml.
    version := sys.env.getOrElse("SERVICE_VERSION", "0.1.0-SNAPSHOT"),

    // The image the descriptor names: <name>:<version> and <name>:latest, built into the local
    // Docker daemon by `sbt Docker/publishLocal`. No registry is assumed; `kind load docker-image`
    // puts it where a local cluster can see it.
    // docs:start image
    Docker / packageName := serviceName,
    // Unset, the image is tagged unqualified, which is what `kind load docker-image` wants. Set,
    // the image is tagged for that registry and `sbt Docker/publish` pushes there — which is how
    // the deploy workflow gets the image somewhere the cluster can pull from.
    Docker / dockerRepository := sys.env.get("DOCKER_REPOSITORY"),
    // Which architectures the image is built for. Unset, this machine's, which is what `kind load`
    // wants and all `Docker/publishLocal` can do. Set, `Docker/publish` follows its ordinary build
    // with `docker buildx build --platform <list> --push`, so one tag serves a cluster of either
    // architecture; the deploy workflow sets both. Building for the architecture this machine is not
    // needs buildx and QEMU (Docker Desktop and OrbStack have both).
    dockerBuildxPlatforms := sys.env.get("ANKKA_IMAGE_PLATFORMS").toSeq.flatMap(_.split(',')).map(_.trim).filter(_.nonEmpty),
    dockerBaseImage      := "eclipse-temurin:21-jre",
    dockerUpdateLatest   := true,
    dockerExposedPorts   := Seq(9000),
    // A Docker tag may not contain '+'; a git-derived snapshot version might.
    Docker / version     := version.value.replace('+', '-')
    // docs:end image
  )

// The platform's database schema, taken out of the ankka-runtime artifact into target/ddl, where
// docker-compose.yml mounts it as Postgres' init directory. One copy of the schema — the
// runtime's — and nothing to keep in step: `sbt schema` after every ankka upgrade.
lazy val schema = taskKey[File]("Writes ankka's database schema from the runtime artifact into target/ddl")
schema := {
  val log = streams.value.log
  val jar = (Compile / dependencyClasspath).value
    .map(_.data)
    .find(f => f.getName.startsWith("ankka-runtime_") && f.getName.endsWith(".jar"))
    .getOrElse(sys.error("ankka-runtime is not on the classpath — is ankkaVersion published?"))
  val out = target.value / "ddl"
  IO.delete(out)
  IO.createDirectory(out)
  IO.unzip(jar, out, (entry: String) => entry.startsWith("ankka/ddl/") && entry.endsWith(".sql"))
  val files = (out / "ankka" / "ddl").listFiles().toList.sortBy(_.getName)
  files.foreach(f => IO.move(f, out / f.getName))
  IO.delete(out / "ankka")
  log.info(s"schema: \${files.map(_.getName).mkString(", ")} -> \$out")
  out
}
