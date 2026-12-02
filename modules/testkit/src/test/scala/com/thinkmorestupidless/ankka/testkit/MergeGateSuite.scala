package com.thinkmorestupidless.ankka.testkit

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.util.concurrent.TimeUnit
import scala.jdk.CollectionConverters.*

/**
 * `features/design-and-build/gate.feature` and the scenarios of
 * `features/design-and-build/sign-off.feature` that files can prove: the gate script of the
 * `design-build` extension, run as a developer runs it, against throwaway git repositories with a
 * bare `origin` and keys made for the test. One test per scenario, named after it.
 *
 * A missing `python3`, `git` or `ssh-keygen` fails the suite rather than skipping it: a gate that
 * was never run has proven nothing.
 */
class MergeGateSuite extends munit.FunSuite:

  private lazy val root: Path =
    var dir = Path.of("").toAbsolutePath
    while !Files.isDirectory(dir.resolve(".specify")) do dir = dir.getParent
    dir

  private lazy val script: Path =
    root.resolve(".specify/extensions/design-build/scripts/gate.py")

  /** Exit code and output (stdout and stderr together) of one command. */
  final case class Ran(code: Int, out: String):
    def passed: Boolean = code == 0
    def held: Boolean   = code == 1

  private def run(dir: Path, env: Map[String, String], command: String*): Ran =
    val builder = new ProcessBuilder(command*).directory(dir.toFile).redirectErrorStream(true)
    builder.environment().keySet().removeIf(_.startsWith("GITHUB_"))
    builder.environment().putAll(env.asJava)
    val process = builder.start()
    val out     = new String(process.getInputStream.readAllBytes(), UTF_8)
    assert(process.waitFor(60, TimeUnit.SECONDS), s"${command.mkString(" ")} did not finish")
    Ran(process.exitValue(), out)

  private def must(dir: Path, command: String*): String =
    val ran = run(dir, Map.empty, command*)
    assertEquals(ran.code, 0, s"${command.mkString(" ")} failed:\n${ran.out}")
    ran.out

  override def beforeAll(): Unit =
    for tool <- Seq("python3", "git", "ssh-keygen") do
      val found = run(Path.of("."), Map.empty, "sh", "-c", s"command -v $tool")
      assert(found.passed, s"$tool is not on PATH: the gate cannot be proven without it")

  /** A key pair made for a test: the private key's path and the public key's one line. */
  final case class Key(path: Path, publicKey: String)

  /**
   * A clone of a bare `origin` whose default branch is `main`. Every git call names its own
   * identity and turns commit signing off, so a developer's own git config changes nothing.
   */
  final class Repo(val dir: Path):
    val origin: Path = dir.getParent.resolve("origin.git")

    def git(args: String*): String =
      must(
        dir,
        Seq(
          "git",
          "-c",
          "user.name=Gate Test",
          "-c",
          "user.email=gate@example.invalid",
          "-c",
          "commit.gpgsign=false"
        ) ++ args*
      )

    def write(path: String, text: String): Repo =
      val file = dir.resolve(path)
      Files.createDirectories(file.getParent)
      Files.writeString(file, text)
      this

    def read(path: String): String = Files.readString(dir.resolve(path))

    def delete(path: String): Repo =
      Files.delete(dir.resolve(path))
      this

    def commit(message: String): Repo =
      git("add", "-A")
      git("commit", "-q", "--allow-empty", "-m", message)
      this

    def push(): Repo =
      git("push", "-q", "-u", "origin", "HEAD")
      git("fetch", "-q", "origin")
      this

    def branch(name: String): Repo =
      git("switch", "-q", "-c", name)
      this

    def switch(name: String): Repo =
      git("switch", "-q", name)
      this

    /**
     * The gate script, run in this clone; `env` adds to an environment with no `GITHUB_` variables.
     */
    def gate(args: String*): Ran = gateWith(Map.empty, args*)

    def gateWith(env: Map[String, String], args: String*): Ran =
      run(dir, env, Seq("python3", script.toString) ++ args*)

    def key(name: String): Key =
      val path = dir.getParent.resolve(s"key-$name")
      must(dir, "ssh-keygen", "-q", "-t", "ed25519", "-N", "", "-C", name, "-f", path.toString)
      Key(path, Files.readString(Path.of(s"$path.pub")).trim)

  private def makeRepo(): Repo =
    val base = Files.createTempDirectory("merge-gate")
    must(base, "git", "init", "-q", "--bare", "-b", "main", "origin.git")
    must(base, "git", "clone", "-q", base.resolve("origin.git").toString, "clone")
    val repo = Repo(base.resolve("clone"))
    repo.git("switch", "-q", "-c", "main")
    repo.write("README.md", "a repository\n").commit("initial").push()
    repo.git("remote", "set-head", "origin", "main")
    repo

  private val repoFixture = FunFixture[Repo](_ => makeRepo(), _ => ())

  /** The settings file's text: a policy, protected paths and signers. */
  def settings(
      policy: String,
      protectedPaths: Seq[String] = Nil,
      signers: Seq[(String, Key)] = Nil
  ): String =
    def quoted(s: String) = "\"" + s + "\""
    val paths             = protectedPaths.map(quoted).mkString(", ")
    val people            =
      signers
        .map((name, key) => s"""{ "name": ${quoted(name)}, "key": ${quoted(key.publicKey)} }""")
        .mkString(", ")
    s"""{ "merge-policy": ${quoted(policy)}, "protected-paths": [$paths], "signers": [$people] }
       |""".stripMargin

  /** The default branch states these settings. */
  private def onMain(repo: Repo, text: String): Repo =
    repo.switch("main").write(".specify/merge-policy.json", text).commit("settings").push()

  private val feature =
    """Feature: Things
      |  Background:
      |    Given a thing
      |
      |  Scenario: a thing is done
      |    When it is done
      |    Then it is done
      |
      |  Scenario: another thing is done
      |    When it is done again
      |    Then it is done again
      |""".stripMargin

  private val review =
    """# Review: Thing (070)
      |
      |**Verdict:** Approve
      |
      |## Blocking
      |
      |- `a.scala:1` — issue (blocking): a thing.
      |  Resolved: fixed, abc123
      |
      |## Should fix
      |
      |- `a.scala:2` — issue (should fix): another thing.
      |  Resolved: fixed, abc124
      |
      |## Nits
      |
      |- `a.scala:3` — nit: a small thing.
      |  Declined: it reads better as it is
      |
      |## Questions
      |
      |- `a.scala:4` — question: why?
      |  Answered: because
      |""".stripMargin

  /**
   * A change's directory, `specs/070-thing`, on a branch of its own: a spec naming one scenario, a
   * plan, a contract, two work items done, and a finished review.
   */
  private def change(repo: Repo, branch: String = "070-thing"): Repo =
    repo
      .switch("main")
      .branch(branch)
      .write("features/things/things.feature", feature)
      .write(
        "specs/070-thing/spec.md",
        """# Feature Specification: Thing
          |
          |**Acceptance Scenarios**:
          |
          |- added `features/things/things.feature`: a thing is done
          |""".stripMargin
      )
      .write("specs/070-thing/plan.md", "# Plan\n\nDo the thing.\n")
      .write("specs/070-thing/contracts/a.md", "# Contract\n\nThe thing's shape.\n")
      .write(
        "specs/070-thing/tasks.md",
        """# Tasks
          |
          |- [X] T001 Do the first thing in a.scala
          |- [X] T002 Do the second thing in b.scala
          |""".stripMargin
      )
      .write("specs/070-thing/review.md", review)
      .write("src/a.scala", "object A\n")
      .commit("the thing")

  repoFixture.test("the fixture's repository has an origin and a default branch") { repo =>
    assertEquals(
      repo.git("symbolic-ref", "--short", "refs/remotes/origin/HEAD").trim,
      "origin/main"
    )
    val key = repo.key("someone")
    assert(key.publicKey.startsWith("ssh-ed25519 "), key.publicKey)
    onMain(repo, settings("gated", Seq(".github/**"), Seq("Some One" -> key)))
    val stated = repo.git("show", "origin/main:.specify/merge-policy.json")
    assert(stated.contains("\"gated\"") && stated.contains(key.publicKey), stated)
    change(repo)
    assert(repo.read("specs/070-thing/tasks.md").contains("T002"))
  }

  /** A change that has every reason a gated repository would hold it for. */
  private def everyReason(repo: Repo): Repo =
    change(repo)
      .write("specs/070-thing/tasks.md", "- [ ] T001 Do the first thing in a.scala\n")
      .delete("specs/070-thing/review.md")
      .write(".github/workflows/ci.yml", "name: ci\n")
      .write(".specify/merge-policy.json", settings("reviewed"))
      .commit("everything a person would want to see")

  // features/design-and-build/gate.feature

  repoFixture.test("the gate passes a pull request under the reviewed policy without reading it") {
    repo =>
      onMain(repo, settings("reviewed", Seq(".github/**")))
      everyReason(repo)
      val ran = repo.gate("check")
      assert(ran.passed, ran.out)
      assert(ran.out.contains("merge policy: reviewed"), ran.out)
      assert(!ran.out.contains("held"), ran.out)
  }

  repoFixture.test("a repository that states no merge policy is reviewed") { repo =>
    everyReason(repo)
    val ran = repo.gate("check")
    assert(ran.passed, ran.out)
    assert(ran.out.contains("merge policy: reviewed"), ran.out)
  }

  // features/design-and-build/merge-policy.feature

  repoFixture.test("a merge policy the build does not know is said and treated as reviewed") {
    repo =>
      onMain(repo, settings("trunk"))
      everyReason(repo)
      val ran = repo.gate("check")
      assert(ran.passed, ran.out)
      assert(ran.out.contains("\"trunk\" is not a merge policy"), ran.out)
      assert(ran.out.contains("merge policy: reviewed"), ran.out)
  }

  repoFixture.test(
    "the merge policy is read as the default branch states it, not as the change states it"
  ) { repo =>
    onMain(repo, settings("reviewed"))
    change(repo).write(".specify/merge-policy.json", settings("gated")).commit("turn gated")
    val ran = repo.gate("check")
    assert(ran.passed, ran.out)
    assert(ran.out.contains("merge policy: reviewed"), ran.out)
  }

  repoFixture.test("the gate cannot decide without the default branch, and never passes then") {
    repo =>
      repo.git("update-ref", "-d", "refs/remotes/origin/main")
      val ran = repo.gate("check")
      assertEquals(ran.code, 2, ran.out)
  }

  // features/design-and-build/sign-off.feature: what the record holds and when one is made.

  /** A gated repository with one declared signer, and a change on its branch. */
  private def gatedWithSigner(repo: Repo, protectedPaths: Seq[String] = Nil): Key =
    val key = repo.key("signer")
    onMain(repo, settings("gated", protectedPaths, Seq("Some One" -> key)))
    change(repo)
    key

  /** The design's digest, as `gate.py digest` prints it on its last line. */
  private def designDigest(repo: Repo): String =
    val ran = repo.gate("digest")
    assert(ran.passed, ran.out)
    val line = ran.out.linesIterator.find(_.startsWith("design ")).getOrElse(fail(ran.out))
    line.stripPrefix("design ").trim

  /** The design's digest as the sign-off recorded it. */
  private def recordedDigest(repo: Repo): String =
    val text = repo.read("specs/070-thing/sign-off.json")
    "\"digest\"\\s*:\\s*\"([^\"]+)\"".r.findFirstMatchIn(text).getOrElse(fail(text)).group(1)

  private def signOff(repo: Repo, key: Key): Ran =
    repo.gate("sign-off", "--key", key.path.toString)

  repoFixture.test("a sign-off records who signed, when, and the design they signed") { repo =>
    val key = gatedWithSigner(repo)
    val ran = signOff(repo, key)
    assert(ran.passed, ran.out)
    val record = repo.read("specs/070-thing/sign-off.json")
    assert(record.contains("\"signer\": \"Some One\""), record)
    assert(
      "\"signed-at\": \"\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\dZ\"".r
        .findFirstIn(record)
        .isDefined,
      record
    )
    for part <- Seq(
        "spec.md",
        "plan.md",
        "tasks.md",
        "contracts/a.md",
        "features/things/things.feature#a thing is done"
      )
    do assert(record.contains(s"\"$part\""), s"$part is not a part of the design:\n$record")
    assert(!record.contains("another thing is done"), "a scenario the spec does not name is a part")
    assert(!record.contains("review.md"), "the review is a part of the design")
    assertEquals(recordedDigest(repo), designDigest(repo))
  }

  repoFixture.test("a sign-off carries the signature of the developer who signed") { repo =>
    val key = gatedWithSigner(repo)
    assert(signOff(repo, key).passed)
    val allowed = repo.dir.getParent.resolve("allowed")
    Files.writeString(allowed, s"tester ${key.publicKey}\n")
    val verified = run(
      repo.dir,
      Map.empty,
      "sh",
      "-c",
      s"ssh-keygen -Y verify -f $allowed -I tester -n sign-off@design-build " +
        "-s specs/070-thing/sign-off.json.sig < specs/070-thing/sign-off.json"
    )
    assert(verified.passed, verified.out)
  }

  repoFixture.test("a developer whose signature cannot be made records no sign-off") { repo =>
    val signer   = repo.key("signer")
    val stranger = repo.key("stranger")
    val cases    = Seq(
      ("no signers are declared", settings("gated"), signer.path.toString, "declares no signers"),
      (
        "a key that is no signer's",
        settings("gated", Nil, Seq("Some One" -> signer)),
        stranger.path.toString,
        "is not a signer's"
      ),
      (
        "a key that is not there",
        settings("gated", Nil, Seq("Some One" -> signer)),
        repo.dir.getParent.resolve("nowhere").toString,
        "nowhere"
      )
    )
    for (name, stated, keyPath, says) <- cases do
      onMain(repo, stated)
      change(repo, s"070-thing-${name.hashCode.abs}")
      val ran = repo.gate("sign-off", "--key", keyPath)
      assertEquals(ran.code, 2, s"$name:\n${ran.out}")
      assert(ran.out.contains(says), s"$name:\n${ran.out}")
      assert(!Files.exists(repo.dir.resolve("specs/070-thing/sign-off.json")), name)
      assert(!Files.exists(repo.dir.resolve("specs/070-thing/sign-off.json.sig")), name)
  }

  repoFixture.test("a design that changed after its sign-off is no longer signed off") { repo =>
    val key = gatedWithSigner(repo)
    assert(signOff(repo, key).passed)
    repo.commit("signed off")
    val signed                             = recordedDigest(repo)
    val parts: Seq[(String, Repo => Repo)] = Seq(
      "the spec" -> (_.write(
        "specs/070-thing/spec.md",
        repo.read("specs/070-thing/spec.md") + "\nMore.\n"
      )),
      "the plan" -> (_.write("specs/070-thing/plan.md", "# Plan\n\nDo another thing.\n")),
      "a contract the plan names" -> (_.write(
        "specs/070-thing/contracts/a.md",
        "# Contract\n\nAnother shape.\n"
      )),
      "a scenario the spec names" -> (_.write(
        "features/things/things.feature",
        feature.replace("Then it is done\n", "Then it is done twice\n")
      )),
      "the wording of a work item" -> (_.write(
        "specs/070-thing/tasks.md",
        repo.read("specs/070-thing/tasks.md").replace("first thing", "first things")
      )),
      "the number of work items" -> (_.write(
        "specs/070-thing/tasks.md",
        repo.read("specs/070-thing/tasks.md") + "- [ ] T003 Do a third thing in c.scala\n"
      ))
    )
    for (part, edit) <- parts do
      edit(repo)
      assertNotEquals(designDigest(repo), signed, s"$part changed and the design did not")
      repo.git("checkout", "--", ".")
    assertEquals(designDigest(repo), signed, "the design moved with nothing changed")
  }

  repoFixture.test("a work item marked done does not change the design that was signed off") {
    repo =>
      val key = gatedWithSigner(repo)
      repo.write(
        "specs/070-thing/tasks.md",
        "- [ ] T001 Do the first thing in a.scala\n- [ ] T002 Two\n"
      )
      assert(signOff(repo, key).passed)
      val signed = recordedDigest(repo)
      repo.write(
        "specs/070-thing/tasks.md",
        "- [X] T001 Do the first thing in a.scala\n- [x] T002 Two\n"
      )
      assertEquals(designDigest(repo), signed)
  }

  repoFixture.test("a scenario a feature file does not hold is a part that cannot match") { repo =>
    gatedWithSigner(repo)
    repo.write(
      "specs/070-thing/spec.md",
      repo.read("specs/070-thing/spec.md") +
        "- added `features/things/things.feature`: a thing nobody wrote\n" +
        "- removed `features/things/things.feature`: an old thing\n"
    )
    val ran = repo.gate("digest")
    assert(ran.passed, ran.out)
    assert(ran.out.contains("features/things/things.feature#a thing nobody wrote missing"), ran.out)
    assert(!ran.out.contains("an old thing"), ran.out)
  }
