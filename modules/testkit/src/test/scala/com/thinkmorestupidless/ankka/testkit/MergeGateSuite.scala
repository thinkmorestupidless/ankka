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

  /** Each test's repositories and keys are removed when it ends. */
  private val repoFixture = FunFixture[Repo](
    _ => makeRepo(),
    repo =>
      val base = repo.dir.getParent
      Files.walk(base).sorted(java.util.Comparator.reverseOrder()).forEach(p => Files.delete(p))
  )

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

  // features/design-and-build/gate.feature, under the gated policy: each reason alone, then together.

  /**
   * A gated repository whose change is signed off, done and reviewed: the gate passes it.
   * `guarded/` holds a file on the default branch, for the protected-path cases.
   */
  private def ready(repo: Repo, protectedPaths: Seq[String] = Nil): Key =
    repo.write("guarded/a.txt", "guarded\n").commit("a guarded file").push()
    val key    = gatedWithSigner(repo, protectedPaths)
    val signed = signOff(repo, key)
    assert(signed.passed, signed.out)
    repo.commit("signed off")
    key

  private def heldFor(ran: Ran, ids: String*): Unit =
    assert(ran.held, s"not held:\n${ran.out}")
    for id <- ids do assert(ran.out.contains(s"- $id: "), s"$id not named:\n${ran.out}")

  repoFixture.test(
    "a nit that was declined and a question that was answered do not hold the change"
  ) { repo =>
    ready(repo)
    val ran = repo.gate("check")
    assert(ran.passed, ran.out)
    assert(ran.out.contains("merge policy: gated"), ran.out)
  }

  repoFixture.test("a change with no sign-off is held") { repo =>
    gatedWithSigner(repo)
    heldFor(repo.gate("check"), "not-signed-off")
  }

  repoFixture.test("a change whose design changed after its sign-off is held") { repo =>
    ready(repo)
    repo.write("specs/070-thing/plan.md", "# Plan\n\nDo another thing.\n").commit("plan changed")
    val ran = repo.gate("check")
    heldFor(ran, "design-changed")
    assert(ran.out.contains("plan.md"), ran.out)
  }

  repoFixture.test("a sign-off whose signature does not hold is held") { repo =>
    ready(repo)
    val stranger                         = repo.key("stranger")
    val record                           = "specs/070-thing/sign-off.json"
    val rows: Seq[(String, Repo => Any)] = Seq(
      "carries no signature"                     -> (_.delete(s"$record.sig")),
      "carries a signature that does not verify" -> (r =>
        r.write(
          record,
          r.read(record).replaceFirst("\"signed-at\": \"\\d{4}", "\"signed-at\": \"1999")
        )
      ),
      "carries the signature of a person who is not a signer" -> { r =>
        r.delete(s"$record.sig")
        must(
          r.dir,
          "ssh-keygen",
          "-Y",
          "sign",
          "-n",
          "sign-off@design-build",
          "-f",
          stranger.path.toString,
          record
        )
      }
    )
    for (row, edit) <- rows do
      edit(repo)
      val ran = repo.gate("check")
      heldFor(ran, "signature")
      assert(!ran.out.contains("- design-changed: "), s"$row:\n${ran.out}")
      repo.git("checkout", "--", ".")
      repo.git("clean", "-fdq")
  }

  repoFixture.test("the gate reads the signers as the default branch states them") { repo =>
    ready(repo)
    val stranger = repo.key("stranger")
    val record   = "specs/070-thing/sign-off.json"
    repo.write(".specify/merge-policy.json", settings("gated", Nil, Seq("Stranger" -> stranger)))
    repo
      .write(record, repo.read(record).replace("\"Some One\"", "\"Stranger\""))
      .delete(s"$record.sig")
    must(
      repo.dir,
      "ssh-keygen",
      "-Y",
      "sign",
      "-n",
      "sign-off@design-build",
      "-f",
      stranger.path.toString,
      record
    )
    repo.commit("a signer of my own")
    heldFor(repo.gate("check"), "signature", "settings-altered")
  }

  repoFixture.test("a change with a work item not done is held") { repo =>
    ready(repo)
    val tasks = "specs/070-thing/tasks.md"
    repo.write(tasks, repo.read(tasks).replace("- [X] T002", "- [ ] T002")).commit("T002 undone")
    val ran = repo.gate("check")
    heldFor(ran, "work-item-not-done")
    assert(ran.out.contains("T002"), ran.out)
    assert(!ran.out.contains("- design-changed: "), ran.out)
  }

  repoFixture.test("a change with no review is held") { repo =>
    ready(repo)
    repo.delete("specs/070-thing/review.md").commit("no review")
    heldFor(repo.gate("check"), "review-missing")
  }

  repoFixture.test("a finding with no resolution is held as an unfinished review") { repo =>
    ready(repo)
    val path = "specs/070-thing/review.md"
    repo.write(path, repo.read(path).replace("  Answered: because\n", "")).commit("unanswered")
    heldFor(repo.gate("check"), "review-missing")
  }

  repoFixture.test(
    "a blocking or should-fix finding that was declined, answered or left holds the change"
  ) { repo =>
    ready(repo)
    val path = "specs/070-thing/review.md"
    val rows = Seq(
      ("blocking", "declined", "Resolved: fixed, abc123", "Declined: not this time"),
      ("blocking", "left", "Resolved: fixed, abc123", "Left: for later"),
      ("should fix", "declined", "Resolved: fixed, abc124", "Declined: not this time"),
      ("should fix", "left", "Resolved: fixed, abc124", "Left: for later"),
      // An answer is how a question is settled; under a finding that needed a fix it is no fix.
      ("blocking", "answered", "Resolved: fixed, abc123", "Answered: it is fine"),
      ("should fix", "answered", "Resolved: fixed, abc124", "Answered: it is fine")
    )
    for (kind, outcome, from, to) <- rows do
      repo.write(path, review.replace(from, to))
      val ran = repo.gate("check")
      heldFor(ran, "finding-not-fixed")
      assert(
        ran.out.contains(s"a.scala:${if kind == "blocking" then 1 else 2}"),
        s"$kind $outcome:\n${ran.out}"
      )
      repo.git("checkout", "--", path)
  }

  repoFixture.test("a change that touches a protected path is held") { repo =>
    ready(repo, Seq("guarded/**"))
    val rows: Seq[(String, Repo => Repo)] = Seq(
      "adds"    -> (_.write("guarded/b.txt", "new\n")),
      "alters"  -> (_.write("guarded/a.txt", "changed\n")),
      "renames" -> (r => { r.git("mv", "guarded/a.txt", "elsewhere.txt"); r }),
      "removes" -> (_.delete("guarded/a.txt"))
    )
    for (how, edit) <- rows do
      edit(repo).commit(s"$how guarded")
      val ran = repo.gate("check")
      heldFor(ran, "protected-path")
      assert(ran.out.contains("guarded/**"), s"$how:\n${ran.out}")
      assert(ran.out.contains(s"($how)"), s"$how:\n${ran.out}")
      repo.git("reset", "-q", "--hard", "HEAD~1")
  }

  repoFixture.test(
    "a change that alters the merge policy, the protected paths or the signers is held"
  ) { repo =>
    val key  = ready(repo, Seq("guarded/**"))
    val rows = Seq(
      "the merge policy"    -> settings("reviewed", Seq("guarded/**"), Seq("Some One" -> key)),
      "the protected paths" -> settings("gated", Nil, Seq("Some One" -> key)),
      "the signers" -> settings("gated", Seq("guarded/**"), Seq("Some One" -> key, "Two" -> key))
    )
    for (what, text) <- rows do
      repo.write(".specify/merge-policy.json", text).commit(s"alter $what")
      val ran = repo.gate("check")
      heldFor(ran, "settings-altered")
      assert(ran.out.contains("merge policy: gated"), s"$what:\n${ran.out}")
      repo.git("reset", "-q", "--hard", "HEAD~1")
  }

  repoFixture.test("a pull request that targets a branch other than the default branch is held") {
    repo =>
      ready(repo)
      heldFor(repo.gate("check", "--base", "069-another-thing"), "base-not-default")
  }

  repoFixture.test("a change with several reasons is held with every reason named") { repo =>
    repo.write("guarded/a.txt", "guarded\n").commit("a guarded file").push()
    gatedWithSigner(repo, Seq("guarded/**"))
    repo.write("guarded/a.txt", "changed\n").commit("guarded too")
    val ran = repo.gate("check")
    heldFor(ran, "not-signed-off", "protected-path")
    assert(ran.out.contains("held for a person: 2 reasons"), ran.out)
    assertEquals(
      ran.out.linesIterator.count(l =>
        l.startsWith("  removes it: ") || l.startsWith("  taken on: ")
      ),
      2,
      ran.out
    )
  }

  repoFixture.test("the gate reads the protected paths as the default branch states them") { repo =>
    val key = ready(repo, Seq("guarded/**"))
    repo
      .write(".specify/merge-policy.json", settings("gated", Nil, Seq("Some One" -> key)))
      .write("guarded/a.txt", "changed\n")
      .commit("unguard and change")
    heldFor(repo.gate("check"), "protected-path", "settings-altered")
  }

  repoFixture.test("the gate gives the same answer on a checkout as on the pull request") { repo =>
    ready(repo)
    repo.write("specs/070-thing/plan.md", "# Plan\n\nUncommitted.\n")
    val uncommitted = repo.gate("check")
    heldFor(uncommitted, "design-changed")
    repo.commit("committed")
    val committed = repo.gate("check")
    assertEquals(committed.code, uncommitted.code)
    assertEquals(committed.out, uncommitted.out)
  }

  repoFixture.test("a pull request with no change's directory is held under the gated policy") {
    repo =>
      val key = repo.key("signer")
      onMain(repo, settings("gated", Nil, Seq("Some One" -> key)))
      repo.branch("dependabot").write("src/a.scala", "object A // bumped\n").commit("bump")
      val ran = repo.gate("check")
      heldFor(ran, "no-change-directory")
      assert(!ran.out.contains("- not-signed-off: "), ran.out)
  }

  repoFixture.test("the gate reads every review the build has written") { repo =>
    ready(repo)
    val reviews =
      Files
        .list(root.resolve("specs"))
        .iterator
        .asScala
        .map(_.resolve("review.md"))
        .filter(Files.isRegularFile(_))
        .toList
    assert(reviews.size >= 9, s"only ${reviews.size} reviews under specs/")
    for real <- reviews do
      repo.write("specs/070-thing/review.md", Files.readString(real))
      val ran = repo.gate("check")
      assert(!ran.out.contains("- review-missing: "), s"$real reads as unfinished:\n${ran.out}")
    repo.git("checkout", "--", "specs/070-thing/review.md")
  }

  repoFixture.test("a finding resolved in part and declined in part holds the change") { repo =>
    ready(repo)
    val path = "specs/070-thing/review.md"
    repo.write(
      path,
      review.replace(
        "  Resolved: fixed, abc124",
        "  - Resolved for one half: fixed, abc124. Declined for the other: later"
      )
    )
    val ran = repo.gate("check")
    heldFor(ran, "finding-not-fixed")
    assert(ran.out.contains("should fix, declined"), ran.out)
  }

  // Marked read: the gate's check on a pull request, against a stand-in `gh` answering from files.

  /**
   * Runs `check --pull-request` as the gate's job does, with GitHub answering `labels` and
   * `reviews`.
   */
  private def onPullRequest(
      repo: Repo,
      labels: Seq[String],
      reviews: Seq[String],
      args: String*
  ): Ran =
    val stub = Files.createDirectories(repo.dir.getParent.resolve("stub"))
    Files.writeString(stub.resolve("labels"), labels.map(_ + "\n").mkString)
    Files.writeString(stub.resolve("events"), if labels.nonEmpty then "a-person\n" else "")
    val head = repo.git("rev-parse", "HEAD").trim
    Files.writeString(
      stub.resolve("reviews"),
      reviews.map(_.replace("\"commit\":\"head\"", s"\"commit\":\"$head\"") + "\n").mkString
    )
    val gh = stub.resolve("gh")
    Files.writeString(
      gh,
      """#!/bin/sh
        |case "$*" in
        |  *"/labels"*) cat "$GH_STUB/labels" ;;
        |  *"/events"*) cat "$GH_STUB/events" ;;
        |  *"/reviews"*) cat "$GH_STUB/reviews" ;;
        |  *) echo "unexpected: $*" >&2; exit 1 ;;
        |esac
        |""".stripMargin
    )
    gh.toFile.setExecutable(true)
    val event = stub.resolve("event.json")
    Files.writeString(
      event,
      s"""{ "pull_request": { "number": 7, "user": { "login": "the-author" }, "head": { "sha": "$head" } },
         |  "repository": { "full_name": "someone/thing", "default_branch": "main" } }
         |""".stripMargin
    )
    repo.gateWith(
      Map(
        "GH_STUB"           -> stub.toString,
        "PATH"              -> s"$stub:${System.getenv("PATH")}",
        "GITHUB_EVENT_PATH" -> event.toString,
        "GITHUB_BASE_REF"   -> "main"
      ),
      Seq("check", "--pull-request") ++ args*
    )

  /** A review as the stub serves it; `commit = "head"` is the pull request's head commit. */
  private def review(
      login: String,
      state: String,
      association: String = "COLLABORATOR",
      commit: String = "head"
  ): String =
    s"""{"login":"$login","state":"$state","association":"$association","commit":"$commit"}"""

  repoFixture.test(
    "a held pull request a person marked read passes the gate's check with its reasons named"
  ) { repo =>
    gatedWithSigner(repo)
    val byLabel = onPullRequest(repo, Seq("read-by-a-person"), Nil)
    assert(byLabel.passed, byLabel.out)
    assert(byLabel.out.contains("- not-signed-off: "), byLabel.out)
    assert(byLabel.out.contains("marked read by a-person (label read-by-a-person)"), byLabel.out)

    val byReview = onPullRequest(repo, Nil, Seq(review("a-reader", "APPROVED")))
    assert(byReview.passed, byReview.out)
    assert(byReview.out.contains("- not-signed-off: "), byReview.out)
    assert(byReview.out.contains("marked read by a-reader (approving review)"), byReview.out)

    val byAuthor = onPullRequest(repo, Nil, Seq(review("the-author", "APPROVED", "OWNER")))
    assert(byAuthor.held, s"the author's own approval marked it read:\n${byAuthor.out}")

    val withdrawn = onPullRequest(
      repo,
      Nil,
      Seq(review("a-reader", "APPROVED"), review("a-reader", "CHANGES_REQUESTED"))
    )
    assert(withdrawn.held, s"a withdrawn approval marked it read:\n${withdrawn.out}")

    val outsider = onPullRequest(repo, Nil, Seq(review("passer-by", "APPROVED", "NONE")))
    assert(outsider.held, s"an outsider's approval marked it read:\n${outsider.out}")

    val earlier = repo.git("rev-parse", "HEAD").trim
    repo.write("later.txt", "pushed after the approval\n").commit("later").push()
    val stale = onPullRequest(repo, Nil, Seq(review("a-reader", "APPROVED", commit = earlier)))
    assert(stale.held, s"an approval of an earlier commit marked it read:\n${stale.out}")
  }

  repoFixture.test(
    "a pull request from a fork is judged by the repository's settings, not the fork's"
  ) { repo =>
    onMain(repo, settings("gated", Seq(".github/**")))
    val parent = repo.dir.getParent
    must(parent, "git", "clone", "-q", "--bare", repo.origin.toString, "fork.git")
    must(parent, "git", "clone", "-q", parent.resolve("fork.git").toString, "fork")
    val fork = Repo(parent.resolve("fork"))
    fork
      .write(".specify/merge-policy.json", settings("reviewed"))
      .commit("the fork's own main")
      .push()
    fork.branch("feature").write(".github/x.yml", "changed\n").commit("a protected path").push()
    // As the gate's job lays it out: the repository's default branch, the head beneath it as data.
    must(repo.dir, "git", "clone", "-q", parent.resolve("fork.git").toString, "head")
    must(repo.dir.resolve("head"), "git", "checkout", "-q", "feature")
    val ran = repo.gate("check", "--head", "head")
    assert(ran.out.contains("merge policy: gated"), ran.out)
    heldFor(ran, "protected-path")
  }

  repoFixture.test("settings whose lists are not lists cannot be decided") { repo =>
    onMain(repo, """{ "merge-policy": "gated", "protected-paths": ".github/**", "signers": [] }""")
    val paths = repo.gate("check")
    assertEquals(paths.code, 2, paths.out)
    assert(paths.out.contains("protected-paths must be a list"), paths.out)
    onMain(repo, """{ "merge-policy": "gated", "signers": "someone" }""")
    val signers = repo.gate("check")
    assertEquals(signers.code, 2, signers.out)
    assert(signers.out.contains("signers must be a list"), signers.out)
  }

  repoFixture.test("an event payload that cannot be read cannot be decided") { repo =>
    gatedWithSigner(repo)
    val event = repo.dir.getParent.resolve("bad-event.json")
    for text <- Seq("{ not json", "[1, 2]") do
      Files.writeString(event, text)
      val ran = repo.gateWith(Map("GITHUB_EVENT_PATH" -> event.toString), "check", "--pull-request")
      assertEquals(ran.code, 2, s"$text:\n${ran.out}")
      assert(ran.out.contains("the event payload is not"), ran.out)
  }

  repoFixture.test("a pull request marked read is still held on a checkout") { repo =>
    gatedWithSigner(repo)
    val onGitHub = onPullRequest(repo, Seq("read-by-a-person"), Nil)
    assert(onGitHub.passed, onGitHub.out)
    val onCheckout = repo.gate("check")
    heldFor(onCheckout, "not-signed-off")
    assert(!onCheckout.out.contains("marked read"), onCheckout.out)
  }

  repoFixture.test("a passing pull request asks GitHub nothing") { repo =>
    ready(repo)
    val ran = onPullRequest(repo, Nil, Nil)
    assert(ran.passed, ran.out)
    assert(!ran.out.contains("marked read"), ran.out)
  }

  // The gate's workflow: the default branch's script, the head as data, a read-only token.

  test("the gate's workflow runs the default branch's script over the head as data") {
    val workflow = Files.readString(root.resolve(".github/workflows/gate.yml"))
    // Both checkouts in full: the head is judged against the default branch fetched from the first.
    assertEquals("fetch-depth: 0".r.findAllIn(workflow).size, 2, "a checkout is not in full")
    for line <- Seq(
        "pull_request_target:",
        "types: [opened, synchronize, reopened, edited, ready_for_review, labeled, unlabeled]",
        "contents: read",
        "pull-requests: read",
        "ref: ${{ github.event.repository.default_branch }}",
        "ref: ${{ github.event.pull_request.head.sha }}",
        "path: head",
        "persist-credentials: false",
        "run: python3 .specify/extensions/design-build/scripts/gate.py check --head head --pull-request"
      )
    do assert(workflow.contains(line), s"gate.yml lacks: $line")
    assert(
      !workflow.contains(": write") && !workflow.contains("write-all"),
      "gate.yml asks for a write permission"
    )
    val runs = workflow.linesIterator.map(_.trim).filter(_.startsWith("run:")).toList
    assertEquals(runs.size, 1, s"gate.yml runs more than the gate: $runs")
    assert(
      !workflow.linesIterator.exists(l => l.contains("head/") && !l.trim.startsWith("#")),
      "gate.yml uses a path under head/"
    )
  }

  // ankka's own merge policy: the file this repository states, as the gate reads it.

  test("ankka states a merge policy the gate knows, and every protected path names something") {
    val file = root.resolve(".specify/merge-policy.json")
    assert(Files.isRegularFile(file), "ankka states no merge policy")
    val text = Files.readString(file)
    assert(!text.contains("@"), "the merge policy holds an address")
    val ran = run(
      root,
      Map.empty,
      "python3",
      "-c",
      """
      |import json, re, subprocess, sys
      |sys.path.insert(0, ".specify/extensions/design-build/scripts")
      |import gate
      |s = json.load(open(".specify/merge-policy.json"))
      |assert s["merge-policy"] in gate.POLICIES, s["merge-policy"]
      |assert s["signers"] and all(set(x) == {"name", "key"} for x in s["signers"]), s["signers"]
      |tracked = subprocess.check_output(["git", "ls-files"], text=True).splitlines()
      |for p in s["protected-paths"]:
      |    r = gate.glob_regex(p)
      |    assert any(r.match(f) for f in tracked), "matches nothing: " + p
      |print("ok")
      |""".stripMargin
    )
    assertEquals(ran.code, 0, ran.out)
  }
