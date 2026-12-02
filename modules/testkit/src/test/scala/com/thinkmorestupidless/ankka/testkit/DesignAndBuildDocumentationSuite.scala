package com.thinkmorestupidless.ankka.testkit

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

/**
 * `features/documentation/design-and-build.feature`: the statements the published documentation
 * must make about designing and building a change, held to the pages. One test per scenario, named
 * after it, and one more holding the page's skill names to the skills' own.
 */
class DesignAndBuildDocumentationSuite extends munit.FunSuite:

  private lazy val root: Path =
    var dir = Path.of("").toAbsolutePath
    while !Files.isDirectory(dir.resolve("docs/reference")) do dir = dir.getParent
    dir

  private val pagePath = "get-started/design-and-build.md"

  private def read(path: String): String = Files.readString(root.resolve(path))

  private def page(path: String): String = read(s"docs/$path").replaceAll("\\s+", " ")

  private def says(path: String, statements: String*): Unit =
    val text = page(path)
    for statement <- statements do
      assert(text.contains(statement), s"$path does not say: $statement")

  /** The entries of `mkdocs.yml`'s `Get started` section, in order. */
  private def getStarted: List[String] =
    val lines = read("mkdocs.yml").linesIterator.toList
    val start = lines.indexWhere(_.trim == "- Get started:")
    assert(start >= 0, "mkdocs.yml has no Get started section")
    val section = lines.drop(start + 1).takeWhile(_.startsWith("      - "))
    section.map(_.trim.stripPrefix("- ").split(": ").last.trim)

  test("the opening page points first to the page that presents the design and then the build") {
    val index = read("docs/index.md")
    val where = index.linesIterator.dropWhile(_ != "## Where to start").drop(1)
    val first = where.dropWhile(_.trim.isEmpty).next()
    assert(first.contains(s"]($pagePath)"), s"the first bullet of Where to start is: $first")
    val nav = getStarted
    assertEquals(nav.headOption, Some(pagePath), s"Get started opens with ${nav.headOption}")
    assert(
      nav.indexOf(pagePath) < nav.indexOf("get-started/coding-agents.md"),
      "the page does not come before the page on skills and the MCP server"
    )
    says(
      pagePath,
      "# Design, then build",
      "This is how you build with ankka",
      "](coding-agents.md)"
    )
  }

  test("the page says what the design and the build produce and where the developer is asked") {
    says(
      pagePath,
      "## What the design produces",
      "`spec.md`",
      "`plan.md`",
      "`tasks.md`",
      "## Where you are asked",
      "You are not asked about",
      "## Build it",
      "a pull request marked ready for review",
      "It never tags, publishes or deploys",
      "](#how-the-pull-request-merges)",
      "## Two models",
      "the deeper-thinking model",
      "a cheaper one",
      "`model:`"
    )
  }

  test(
    "the page says how design and build is installed and what the spec, the living features and the glossary are"
  ) {
    says(
      pagePath,
      "## Install",
      "made from the ankka template",
      "does not yet carry",
      "as in any other project",
      "uv tool install specify-cli",
      "specify init --here --ai claude --ai-skills",
      "speckit-bdd",
      "/plugin install pr-review@ankka",
      "`specs/NNN-name/`",
      "living features",
      "`GLOSSARY.md`"
    )
  }

  test(
    "the page passes the documentation check and names the design and the build as a developer starts them"
  ) {
    val raw = read(s"docs/$pagePath")
    assert(
      raw.startsWith("---\ntitle: Design, then build\n"),
      "the page's frontmatter is not first"
    )
    val skills = Files
      .list(root.resolve(".claude/skills"))
      .iterator
      .asScala
      .map(_.resolve("SKILL.md"))
      .filter(Files.isRegularFile(_))
      .flatMap(f =>
        Files
          .readAllLines(f)
          .asScala
          .find(_.startsWith("name: "))
          .map(_.stripPrefix("name: ").trim.stripPrefix("\"").stripSuffix("\""))
      )
      .toSet
    // A command as a developer types it: a slash not inside a path or a web address.
    val named = "(?<![\\w./])/speckit-[a-z-]+".r.findAllIn(raw).map(_.stripPrefix("/")).toSet
    assert(
      named.contains("speckit-design") && named.contains("speckit-build"),
      s"the page names $named"
    )
    val unknown = named -- skills
    assert(
      unknown.isEmpty,
      s"the page names commands no skill is called: ${unknown.mkString(", ")}"
    )
  }

  // The merge policies (feature 069).

  /** The lines `gate.py reasons` prints: a reason's id and its sentence, tab-separated. */
  private def reasons: List[(String, String)] =
    val process = new ProcessBuilder(
      "python3",
      root.resolve(".specify/extensions/design-build/scripts/gate.py").toString,
      "reasons"
    ).redirectErrorStream(true).start()
    val out = String(process.getInputStream.readAllBytes())
    assertEquals(process.waitFor(), 0, out)
    out.linesIterator.filter(_.nonEmpty).map(_.split("\t", 2)).map(a => a(0) -> a(1)).toList

  test("the page says what the two merge policies are and what the developer does under each") {
    says(
      pagePath,
      "## How the pull request merges",
      "| `reviewed` |",
      "| `gated` |",
      "### The sign-off",
      "who signed it off, when, and which design",
      "under the signer's key",
      "/speckit-design --from sign-off",
      "### Reading the merge reports",
      "gh pr list --state merged --label gated-merge"
    )
  }

  test(
    "the page says every reason a gated pull request is held and how protected paths are declared"
  ) {
    val text  = page(pagePath)
    val found = reasons
    assertEquals(found.size, 10, found.toString)
    for (id, sentence) <- found do
      assert(text.contains(s"- `$id`: $sentence"), s"the page does not list: $id: $sentence")
    val gate   = text.substring(text.indexOf("### The gate"), text.indexOf("### Held for a person"))
    val listed = "- `([a-z-]+)`: ".r.findAllMatchIn(gate).map(_.group(1)).toSet
    assertEquals(listed, found.map(_._1).toSet, "the page's reasons are not the gate's")
    says(
      pagePath,
      "\"protected-paths\"",
      "\"signers\"",
      "the label `read-by-a-person`",
      "an approving review"
    )
  }

  test("the page says what the host must require for the gated policy to take effect") {
    says(
      pagePath,
      "the `gate` check among the checks the default branch requires",
      "allow pull requests to merge when their checks pass"
    )
  }

  test("the page says what the gated policy gives up") {
    says(
      pagePath,
      "### What `gated` gives up",
      "nobody has read the code",
      "as trustworthy as the signer's key",
      "a key that signs without its owner present does not show that a person signed"
    )
  }
