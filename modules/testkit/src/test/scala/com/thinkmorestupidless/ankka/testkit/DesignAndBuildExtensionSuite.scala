package com.thinkmorestupidless.ankka.testkit

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

/**
 * `features/design-and-build/installing.feature` and `features/design-and-build/models.feature`:
 * what the `design-build` spec-kit extension and its two skills must be, held to the files. One
 * test per scenario a file read can prove, named after it, and one for the rule that keeps the
 * command files and the skills from drifting: their bodies are the same text.
 *
 * What a coding agent does when it runs the skills is not a file: the scenarios about it (the bdd
 * hooks firing inside the design, the review inside the build, each command's whole run on its
 * model, an edited line changing one model) are proven by the recorded runs of quickstart §4 and
 * §5. The tests here name the file facts those runs rely on, not the scenarios.
 */
class DesignAndBuildExtensionSuite extends munit.FunSuite:

  private lazy val root: Path =
    var dir = Path.of("").toAbsolutePath
    while !Files.isDirectory(dir.resolve(".specify")) do dir = dir.getParent
    dir

  private def read(path: String): String =
    val file = root.resolve(path)
    assert(Files.isRegularFile(file), s"$path does not exist")
    Files.readString(file)

  private val extensionDir  = ".specify/extensions/design-build"
  private val designSkill   = ".claude/skills/speckit-design/SKILL.md"
  private val buildSkill    = ".claude/skills/speckit-build/SKILL.md"
  private val designCommand = s"$extensionDir/commands/speckit.design.md"
  private val buildCommand  = s"$extensionDir/commands/speckit.build.md"

  /** The frontmatter's lines and the body after it. */
  private def split(text: String): (List[String], String) =
    val lines = text.linesIterator.toList
    assert(lines.headOption.contains("---"), "no frontmatter")
    val end = lines.indexWhere(_ == "---", 1)
    assert(end > 0, "the frontmatter is not closed")
    (lines.slice(1, end), lines.drop(end + 1).mkString("\n"))

  private def field(path: String, key: String): Option[String] =
    split(read(path))._1.collectFirst {
      case line if line.startsWith(s"$key:") =>
        line.stripPrefix(s"$key:").trim.stripPrefix("\"").stripSuffix("\"")
    }

  private def modelOf(path: String): String =
    field(path, "model").getOrElse(fail(s"$path has no model: line in its frontmatter"))

  /** The registered extensions, from the `installed:` list of `.specify/extensions.yml`. */
  private def installed: List[String] =
    read(".specify/extensions.yml").linesIterator
      .dropWhile(_ != "installed:")
      .drop(1)
      .takeWhile(_.startsWith("- "))
      .map(_.stripPrefix("- ").trim)
      .toList

  /** The `hooks:` block of `.specify/extensions.yml`, as text. */
  private def hooks: String =
    read(".specify/extensions.yml").linesIterator.dropWhile(_ != "hooks:").mkString("\n")

  // Claude Code's aliases, deepest-thinking first.
  private val depth = List("fable", "opus", "sonnet", "haiku")

  test("design and build copied into a repository and registered can be started there") {
    assert(installed.contains("design-build"), s"design-build is not installed: $installed")
    assertEquals(field(designSkill, "name"), Some("speckit-design"))
    assertEquals(field(buildSkill, "name"), Some("speckit-build"))
    for prerequisite <- Seq("bdd", "review") do
      assert(installed.contains(prerequisite), s"$prerequisite is not installed beside it")
    assert(
      Files.isRegularFile(root.resolve(s"$extensionDir/scripts/gate.py")),
      "the extension carries no gate"
    )
  }

  test("a repository given the merge policy stays reviewed until it states otherwise") {
    // A copy of the extension brings no settings: the file lives at `.specify/merge-policy.json`,
    // outside the extension's directory, so a repository that copies the directory states nothing.
    val settings = Files
      .walk(root.resolve(extensionDir))
      .iterator
      .asScala
      .filter(p => p.getFileName.toString == "merge-policy.json")
      .toList
    assertEquals(settings, Nil, "the extension carries a settings file")
    says(built, "No file, or no field: `reviewed`.")
  }

  test("the design runs specify and clarify, whose bdd hooks are registered") {
    val (_, body) = split(read(designSkill))
    for stage <- Seq("/speckit-specify", "/speckit-clarify") do
      assert(body.contains(stage), s"the design does not run $stage")
    assert(hooks.contains("after_specify:") && hooks.contains("command: speckit.bdd.features"))
    assert(hooks.contains("before_clarify:") && hooks.contains("command: speckit.bdd.check"))
  }

  test("the build runs implement, whose review hook is registered") {
    val (_, body) = split(read(buildSkill))
    assert(body.contains("/speckit-implement"), "the build does not run /speckit-implement")
    assert(hooks.contains("after_implement:") && hooks.contains("command: speckit.review"))
  }

  test("design and build registers no hook and requires bdd and review") {
    val manifest = read(s"$extensionDir/extension.yml")
    assert(!manifest.linesIterator.exists(_.startsWith("hooks:")), "the extension registers hooks")
    assert(!hooks.contains("extension: design-build"), "extensions.yml carries a design-build hook")
    assert(
      manifest.contains("- bdd") && manifest.contains("- review"),
      "the manifest does not require bdd and review"
    )
  }

  test("a stage can still be run alone to repair it") {
    for stage <- Seq("specify", "clarify", "plan", "tasks", "analyze", "implement", "review") do
      assertEquals(
        field(s".claude/skills/speckit-$stage/SKILL.md", "name"),
        Some(s"speckit-$stage")
      )
  }

  test("the description of design and build says what it needs and what it is for") {
    val readme = read(s"$extensionDir/README.md")
    for needed <- Seq("`bdd`", "`review`", "`pr-review`") do
      assert(readme.contains(needed), s"the README does not say $needed is needed")
    for stage <- Seq("specify", "clarify", "plan", "tasks", "analyze", "implement", "review") do
      assert(readme.contains(s"/speckit-$stage"), s"the README does not name /speckit-$stage")
    assert(read(s"$extensionDir/extension.yml").contains("Requires the bdd and review extensions"))
  }

  test("each command names its model and asks only through AskUserQuestion") {
    for skill <- Seq(designSkill, buildSkill) do
      modelOf(skill)
      val body = split(read(skill))._2.toLowerCase
      assert(body.contains("askuserquestion"), s"$skill does not ask through AskUserQuestion")
      assert(body.contains("never end the turn to ask"), s"$skill does not forbid ending the turn")
  }

  test("as shipped, the design model thinks deeper than the build model") {
    val design = modelOf(designSkill)
    val build  = modelOf(buildSkill)
    assert(depth.contains(design) && depth.contains(build), s"unknown alias: $design, $build")
    assert(
      depth.indexOf(design) < depth.indexOf(build),
      s"the design model ($design) does not think deeper than the build model ($build)"
    )
  }

  test("each definition holds exactly one model line of its own") {
    for skill <- Seq(designSkill, buildSkill) do
      val lines = split(read(skill))._1.filter(_.startsWith("model:"))
      assertEquals(lines.size, 1, s"$skill has ${lines.size} model lines")
  }

  test("the model lines are the only record of the models, and the reason is beside them") {
    val elsewhere =
      Seq(
        root.resolve(extensionDir),
        root.resolve(".claude/skills/speckit-design"),
        root.resolve(".claude/skills/speckit-build")
      )
        .flatMap(dir => Files.walk(dir).iterator.asScala.filter(Files.isRegularFile(_)))
        // Python's bytecode cache beside the gate script is the machine's, as git and the
        // template's packer both treat it.
        .filterNot(_.toString.contains("__pycache__"))
        .filterNot(file => Set(designSkill, buildSkill).map(root.resolve).contains(file))
        .filter(file => Files.readString(file).linesIterator.exists(_.trim.startsWith("model:")))
    assert(
      elsewhere.isEmpty,
      s"a model is named outside the two skills: ${elsewhere.mkString(", ")}"
    )
    val readme = read(s"$extensionDir/README.md")
    assert(
      readme.contains(designSkill) && readme.contains(buildSkill),
      "the README does not say where the lines are"
    )
    assert(readme.contains("deeper-thinking"), "the README does not say why the halves differ")
  }

  test(
    "a coding agent started on another model runs the design on the design model and returns after"
  ) {
    // Claude Code applies a skill's `model:` for the turn it is invoked in, and reads it only from
    // the frontmatter; a line in the body would be prose.
    for skill <- Seq(designSkill, buildSkill) do
      assert(
        split(read(skill))._1.exists(_.startsWith("model:")),
        s"$skill's model is not in its frontmatter"
      )
  }

  test("each command file's body is its skill's body") {
    for (command, skill) <- Seq(designCommand -> designSkill, buildCommand -> buildSkill) do
      assertEquals(split(read(command))._2, split(read(skill))._2, s"$command and $skill differ")
  }

  // features/design-and-build/merge-policy.feature and build.feature: what the build's procedure
  // says it does under each merge policy. What it does when run is the recorded runs' (quickstart §4).

  private def buildBody: String = split(read(buildSkill))._2

  /** The text of one `## ` section of a body, its heading excluded. */
  private def section(body: String, heading: String): String =
    val lines = body.linesIterator.toList
    val start = lines.indexWhere(_ == s"## $heading")
    assert(start >= 0, s"no section '## $heading'")
    lines.drop(start + 1).takeWhile(!_.startsWith("## ")).mkString("\n")

  test("a repository that states no merge policy is reviewed (the build)") {
    val policy = section(buildBody, "The merge policy")
    assert(policy.contains("No file, or no field: `reviewed`."), policy)
  }

  test(
    "the merge policy is read as the default branch states it, not as the change states it (the build)"
  ) {
    val policy = section(buildBody, "The merge policy")
    assert(policy.contains("git show origin/<default>:.specify/merge-policy.json"), policy)
    assert(policy.contains("never as this branch does"), policy)
    assert(policy.contains("The working tree's copy of the file is never what is\nread."), policy)
  }

  test("a merge policy the build does not know is said and treated as reviewed (the build)") {
    val policy = section(buildBody, "The merge policy")
    assert(policy.contains("is not a merge policy`, and go on as `reviewed`"), policy)
  }

  test("the build tells the developer which merge policy it ran under") {
    val end = section(buildBody, "The end")
    assert(end.contains("the merge policy the build ran under (`merge policy: reviewed`"), end)
  }

  test(
    "under the reviewed policy the build ends with a pull request ready for review and never merges"
  ) {
    val policy = section(buildBody, "The merge policy")
    assert(policy.contains("`reviewed`: everything below runs as written"), policy)
    val end = section(buildBody, "The end")
    assert(end.contains("under `reviewed`, to review, approve and merge"), end)
    assert(
      end.contains("Never merge, except by asking GitHub to merge, under the gated merge\npolicy"),
      end
    )
  }

  test("the build neither merges, tags, publishes nor deploys") {
    val end = section(buildBody, "The end")
    assert(end.contains("Never tag, publish or deploy."), end)
    assert(end.contains("never set aside or change a rule of GitHub"), end)
  }

  // features/design-and-build/sign-off.feature: what the design's procedure says about the
  // sign-off. What the record holds is MergeGateSuite's; what an agent does is the recorded runs'.

  /** Text with every run of whitespace as one space, so a rewrapped line reads the same. */
  private def flat(text: String): String = text.replaceAll("\\s+", " ")

  private def designBody: String = flat(split(read(designSkill))._2)

  private def says(body: String, phrases: String*): Unit =
    for phrase <- phrases do
      assert(body.contains(flat(phrase)), s"the procedure does not say: $phrase")

  test("a design that ends under the gated policy asks the developer to sign it off") {
    says(
      designBody,
      "| `sign-off` | `## Design finished` in `research.md`; the default branch stating `gated` |",
      "### sign-off Under the gated merge policy only, after `## Design finished` is committed",
      "Print the paths of the feature's `spec.md`, `plan.md` and `tasks.md`, and the scenarios the spec names",
      "ask through AskUserQuestion, header \"Sign-off\"",
      "**\"Sign off\"**",
      "On \"Sign off\", run `python3 .specify/extensions/design-build/scripts/gate.py sign-off`",
      "Only that script writes a sign-off, and only after the person's \"Sign off\""
    )
  }

  test("a design under the reviewed policy asks for no sign-off") {
    says(
      designBody,
      "git show origin/<default>:.specify/merge-policy.json",
      "No file, or no field: `reviewed`.",
      "Under `reviewed` the `sign-off` stage does not run and nothing else in this procedure changes."
    )
  }

  test("a developer who declines to sign off ends the design with the change not signed off") {
    says(
      designBody,
      "**\"Not now\"**: \"End the design without a sign-off. The pull request will be held for a person",
      "On \"Not now\", record nothing.",
      "`Not signed off: the pull request will be held for a person`"
    )
  }

  test("a developer signs off a changed design again without the earlier stages running") {
    says(designBody, "`--from sign-off` runs that stage alone, and no earlier one")
  }

  test("a design that cannot ask the developer records no sign-off") {
    says(
      designBody,
      "**AskUserQuestion is not among this session's tools**",
      "never sign off in a session that cannot ask"
    )
  }

  test("the build never writes or alters a sign-off") {
    val lines = split(read(buildSkill))._2.linesIterator.toList
    for (line, i) <- lines.zipWithIndex if line.contains("gate.py sign-off") do
      val around = flat(lines.slice(i - 1, i + 2).mkString(" ")).toLowerCase
      assert(
        around.contains("never"),
        s"the build names gate.py sign-off without forbidding it: $line"
      )
    // The build reads the record at the merge commit, for the merge report, and names it nowhere else.
    val body  = flat(split(read(buildSkill))._2)
    val named = "sign-off\\.json".r.findAllMatchIn(body).map(m => body.substring(m.start)).toList
    assert(
      named.forall(_.startsWith("sign-off.json` at that commit")),
      s"the build names the record other than to read it: ${named.map(_.take(40))}"
    )
  }

  // features/design-and-build/gated-merge.feature: what the build's procedure says under the gated
  // policy. What GitHub does with it is the recorded runs' (research.md).

  private def built: String = flat(split(read(buildSkill))._2)

  private def gatedSteps: String =
    built.substring(built.indexOf("### Under the gated merge policy"))

  test(
    "a repository that states the gated policy without the gate among its checks is told and treated as reviewed"
  ) {
    says(
      gatedSteps,
      "**The gate missing.** When the checks have appeared and none is named `gate`, say the gate is not among the checks",
      "as under `reviewed`, to the end."
    )
  }

  test("a signed-off change whose checks and gate are green merges without a person") {
    says(
      gatedSteps,
      "**It passes and every check is green: asking.** `gh pr ready`",
      "`gh pr edit --add-label gated-merge`",
      "`gh pr merge --auto --squash`",
      "**Merged**: `merged into <default> at <commit>`"
    )
  }

  test(
    "the build asks for the merge only after the review is finished and the pull request is raised"
  ) {
    val asking  = built.indexOf("gh pr merge --auto --squash")
    val review  = built.indexOf("## Reviewing")
    val raising = built.indexOf("## Raising the pull request")
    assert(
      review >= 0 && raising > review && asking > raising,
      "the merge is asked for before the review or the pull request"
    )
    says(
      built,
      "| under the gated merge policy: an open pull request, its checks green, the gate passing, no merge asked for | asking |"
    )
  }

  test("a gated pull request does not merge while a check is still running") {
    says(gatedSteps, "These steps replace steps 3 to 5 above; step 1 and step 2 run as written.")
    says(
      built,
      "**Wait for every check to finish**: `gh pr checks --watch`",
      "3. **The gate's answer.** When every check has finished"
    )
  }

  test(
    "a gated pull request with a red check does not merge, whatever the default branch also fails"
  ) {
    says(
      gatedSteps,
      "A red check the default branch shares is shown in the body with its evidence, as in step 3, and is **not** excused: the merge is not asked for"
    )
  }

  test("a red check the branch causes is fixed and the pull request then merges") {
    says(
      gatedSteps,
      "Fix one the branch causes on the branch, as in step 3 above, and go back to step 1 there."
    )
  }

  test(
    "a host that requires a person's approval leaves the pull request ready and the developer told why"
  ) {
    says(
      gatedSteps,
      "A refusal: remove the label, leave the pull request ready, say which rule refused it in GitHub's own words, and end.",
      "A `reviewDecision` of `REVIEW_REQUIRED` or `CHANGES_REQUESTED`: GitHub accepted the request but requires a person's review, which no wait brings; withdraw the request (`gh pr merge --disable-auto`), remove the label, leave the pull request ready"
    )
  }

  test("the build merges only by the host's own rules and bypasses none of them") {
    says(gatedSteps, "Never `--admin`.")
    says(built, "never set aside or change a rule of GitHub")
    for line <- built.split("(?<=\\.) ") if line.contains("--admin") do
      assert(line.contains("Never"), s"the build names --admin without forbidding it: $line")
  }

  test(
    "a build cut short while a gated pull request waits to merge resumes there when started again"
  ) {
    says(
      built,
      "| under the gated merge policy: an open pull request whose merge the build asked for | waiting to merge |",
      "one whose `autoMergeRequest` is set is waiting to merge",
      "| a merged pull request labelled `gated-merge` with no merge report | reporting |"
    )
  }

  test(
    "a gated pull request that falls behind the default branch is brought up to date by the build"
  ) {
    says(
      gatedSteps,
      "Behind the default branch: `git fetch origin <default>`, `git merge origin/<default>`, push, and go back to step 1 of \"Watching the checks\", then run the gate again."
    )
  }

  test(
    "a gated pull request that conflicts with the default branch is left ready and the developer told"
  ) {
    says(
      gatedSteps,
      "A conflict is never resolved by the build",
      "withdraw the request (`gh pr merge --disable-auto`), remove the label, leave the pull request ready, say the branches conflict, and end."
    )
  }

  test("after a gated merge the build neither tags, publishes nor deploys") {
    says(built, "Never tag, publish or deploy.")
  }

  test("a held pull request is marked ready with its reasons and the developer told") {
    says(
      gatedSteps,
      "**It holds, or the `gate` check is red: held.** Mark the pull request ready (`gh pr ready`) when every other check is green.",
      "Put the script's reasons in the body under `## Held for a person`.",
      "Tell the person that reading it, marking it read and merging it are theirs"
    )
  }

  test("the build never merges a held pull request") {
    says(
      gatedSteps,
      "Never change anything in the branch to make the gate pass, never apply the label `read-by-a-person`, and never ask for the merge, whatever colour the check becomes."
    )
  }

  test("a held pull request whose reason is removed merges on the next start of the build") {
    says(
      built,
      "| under the gated merge policy: an open pull request, its checks finished, the gate holding | held |",
      "remove a reason (a sign-off again) and start the build again"
    )
    // The state is read from the tree and GitHub each start, so the gate is asked again.
    says(built, "The state is read from the tree every time the command starts, never remembered")
  }

  // features/design-and-build/merge-report.feature: what the build's procedure says about the report.

  private def report: String =
    val from = built.indexOf("## The merge report")
    built.substring(from, built.indexOf("## The end", from))

  test("a gated merge is followed by a merge report on its pull request") {
    says(
      report,
      "after GitHub merged a pull request on the build's request: the pull request carries `gated-merge`",
      "`gh pr comment --body-file <file>`",
      "Its first line is exactly `## Merge report`"
    )
  }

  test(
    "the merge report names the change, who signed off its design, the commit and the review's outcome"
  ) {
    says(
      report,
      "**Change**: <the feature directory's name>",
      "**Merged**: <the commit on the default branch>",
      "**Signed off**: <signer> at <signed-at>, design <first 12 characters of the digest>",
      "**Review**: <the review's verdict line>; <n> findings",
      "| <every check on the merged head> | <its conclusion> |"
    )
  }

  test("the merge report gives the evidence for every scenario the spec names") {
    says(
      report,
      "one row for every scenario the spec names with `added`, `changed` or no marker; none is left out",
      "The result beside a test is its check's, not the test's own."
    )
  }

  test("a scenario with no evidence is listed as having none") {
    says(report, "No test found: `no evidence found`")
  }

  test("a scenario whose test no check ran is listed as not run") {
    says(
      report,
      "A test whose check was skipped, or does not run on pull requests: `not run on this pull request`"
    )
  }

  test("every gated merge can be listed with one question to the host") {
    says(report, "`gh pr list --state merged --label gated-merge`")
  }

  test("a merge report that cannot be written is said and undoes nothing") {
    says(
      report,
      "is said, with why, and changes nothing: the merge stands, and nothing is undone or reverted"
    )
  }

  test("a build started again after a gated merge with no merge report writes it") {
    says(report, "writes the report and does nothing else")
    says(
      built,
      "| a merged pull request labelled `gated-merge` with no merge report | reporting | write the merge report |"
    )
  }

  test("a pull request a person merged gets no merge report") {
    says(
      report,
      "A pull request the build did not ask to merge (one held for a person, merged by them), or one without the label, gets none."
    )
  }
