package com.thinkmorestupidless.ankka.cli

import com.thinkmorestupidless.ankka.controlplane.api.ServiceDescriptor

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

/** The language a new service is written in. */
enum Language(val id: String):
  case Scala      extends Language("scala")
  case Python     extends Language("python")
  case TypeScript extends Language("typescript")
  case Rust       extends Language("rust")
  case Java       extends Language("java")
  case Kotlin     extends Language("kotlin")
  case Go         extends Language("go")

  /** Not a language a service is written in: a user interface, deployed as a web-hosted service. */
  case Web extends Language("web")

object Language:
  def parse(text: String): Either[String, Language] = text.toLowerCase match
    case "scala"             => Right(Scala)
    case "python" | "py"     => Right(Python)
    case "typescript" | "ts" => Right(TypeScript)
    case "rust" | "rs"       => Right(Rust)
    case "java"              => Right(Java)
    case "kotlin" | "kt"     => Right(Kotlin)
    case "go" | "golang"     => Right(Go)
    case "web"               => Right(Web)
    case other               =>
      Left(
        s"unknown language '$other'; one of scala, java, kotlin, python, typescript, rust, go, web"
      )

/**
 * `ankka init <name>`: a new service from the platform's template.
 *
 * For Scala it runs `sbt new` — Giter8, the way every Scala framework's template is expanded — with
 * the same template `sbt new thinkmorestupidless/ankka.g8` uses; the CLI carries no Scala template
 * and no template engine, so the two front doors cannot drift. For Python, TypeScript, Rust and Go
 * the template is this CLI's own and `Scaffold` renders it (see there for why). Either way the
 * version handed to the template is this CLI's own: the CLI you run is the version you get.
 */
object Init:

  val DefaultTemplate: String = "thinkmorestupidless/ankka.g8"

  final case class Request(
      name: String,
      template: Option[String] = None,
      pkg: Option[String] = None,
      directory: Path = Path.of("."),
      language: Language = Language.Scala
  ):
    def templateRef: String = template.getOrElse(DefaultTemplate)

  /**
   * The `sbt` invocation, as a value — so the argument shape is tested without a process.
   *
   * `new` and each of its arguments are separate arguments, never one quoted command string. sbt's
   * launcher recognises `new` only as an argument of its own, and runs it outside any build; handed
   * `"new … --name=…"` as one string, the sbt 2 launcher sends it through its thin client, which
   * appends commands of its own (`sbtCompleteExec <id>`, `shell`) that giter8 then rejects as
   * unknown template arguments — so `ankka init` failed for every sbt 2 user, whatever the
   * template.
   */
  def command(
      request: Request,
      version: String = com.thinkmorestupidless.ankka.core.BuildInfo.version
  ): Vector[String] =
    Vector("sbt", "--allow-empty", "-batch") ++ newArguments(request, version)

  def newArguments(request: Request, version: String): Vector[String] =
    Vector(
      "new",
      request.templateRef,
      s"--name=${request.name}",
      s"--ankka_version=$version"
    ) ++ request.pkg.map(p => s"--package=$p")

  /** Everything that can be wrong before a process is started; empty means go. */
  def problems(request: Request): Vector[String] =
    val name     = ServiceDescriptor.nameProblems(request.name)
    val target   = request.directory.resolve(request.name)
    val occupied =
      if Files.isDirectory(target) && Files.list(target).iterator().asScala.nonEmpty then
        Vector(s"$target already exists and is not empty")
      else Vector.empty
    val options = request.language match
      case Language.Scala  => Vector.empty
      case Language.Python => template(request) ++ Scaffold.moduleProblems(Scaffold.module(request))
      case Language.Java | Language.Kotlin =>
        template(request) ++ Scaffold.packageProblems(
          Scaffold.jvmPackage(request),
          request.language
        )
      case Language.TypeScript =>
        template(request) ++ request.pkg
          .map(_ => "--package applies to scala, java, kotlin and python only")
          .toVector
      case Language.Rust =>
        template(request) ++ request.pkg
          .map(_ => "--package applies to scala, java, kotlin and python only")
          .toVector ++ Scaffold.crateProblems(request.name)
      case Language.Go =>
        template(request) ++ request.pkg
          .map(_ => "--package applies to scala and python only")
          .toVector
      case Language.Web =>
        template(request) ++ request.pkg
          .map(_ => "--package applies to scala, java, kotlin and python only")
          .toVector
    name ++ occupied ++ options

  private def template(request: Request): Vector[String] =
    request.template.map(_ => "--template applies to scala only; its template is sbt's").toVector

  def sbtOnPath(env: Map[String, String] = sys.env): Boolean =
    val path = env.getOrElse("PATH", "")
    path
      .split(java.io.File.pathSeparator)
      .exists(dir => Files.isExecutable(Path.of(dir).resolve("sbt")))

  /**
   * What `sbt new` writes that says nothing about the template or its expansion: Giter8 brings an
   * SLF4J API and no logger, so every run opens with three `SLF4J:` lines about a class it failed
   * to load, and a first-time user reads them as a failed `ankka init`.
   */
  val NoisePrefix: String = "SLF4J:"

  /**
   * Copies `from` to `to` without the lines that start with `NoisePrefix`.
   *
   * Byte by byte, not line by line: a line is held back only while it could still be noise — its
   * first few bytes — and from the first byte that differs everything is passed straight through,
   * so a prompt or a progress line that ends in no newline still appears when it is written.
   */
  def relayWithoutNoise(from: java.io.InputStream, to: java.io.OutputStream): Unit =
    val prefix  = NoisePrefix.getBytes(java.nio.charset.StandardCharsets.US_ASCII)
    var matched = 0 // bytes of the prefix seen at the start of this line, while undecided
    var state   = 0 // 0 undecided, at a line's start; 1 passing the line through; 2 dropping it
    var byte    = from.read()
    while byte != -1 do
      state match
        case 0 if byte == prefix(matched) =>
          matched += 1
          if matched == prefix.length then
            matched = 0
            state = 2
        case 0 =>
          to.write(prefix, 0, matched)
          to.write(byte)
          matched = 0
          state = if byte == '\n' then 0 else 1
        case 1 =>
          to.write(byte)
          if byte == '\n' then state = 0
        case _ =>
          if byte == '\n' then state = 0
      if matched == 0 && from.available() == 0 then to.flush()
      byte = from.read()
    to.write(prefix, 0, matched)
    to.flush()

  /** Runs the expansion; the exit code is `sbt new`'s. */
  def run(
      request: Request,
      version: String = com.thinkmorestupidless.ankka.core.BuildInfo.version
  ): Int =
    runWithoutNoise(command(request, version), request.directory, System.err)

  /**
   * Runs a command with this process's input and output, and its error output through
   * `relayWithoutNoise`. The relay is finished before the exit code is returned, so nothing the
   * command wrote arrives after what the caller prints next.
   */
  def runWithoutNoise(command: Vector[String], directory: Path, err: java.io.OutputStream): Int =
    val process = new ProcessBuilder(command*)
      .directory(directory.toFile)
      .redirectInput(ProcessBuilder.Redirect.INHERIT)
      .redirectOutput(ProcessBuilder.Redirect.INHERIT)
      .start()
    val relay = Thread.ofVirtual().start(() => relayWithoutNoise(process.getErrorStream, err))
    val code  = process.waitFor()
    relay.join()
    code
