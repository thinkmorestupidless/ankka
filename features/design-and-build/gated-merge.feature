Feature: The gated merge
  Under the "gated" merge policy the build raises the pull request as it always has, and when every
  check on it is green, the gate among them, asks GitHub to merge it by GitHub's own rules. A pull
  request the gate holds is left ready for a person, with its reasons, and the build never merges
  it.

  Background:
    Given a repository whose merge policy is "gated"

  Scenario: a signed-off change whose checks and gate are green merges without a person
    Given the build has raised the pull request of a signed-off change
    When every check on it is green and the gate passes
    Then the pull request is merged into the default branch
    And no person reviewed it
    And the developer is told it merged and where

  Scenario: the build asks for the merge only after the review is finished and the pull request is raised
    Given the build is running on a signed-off change
    When the build asks GitHub to merge the pull request
    Then every work item is done, the review is finished and the pull request is raised

  Scenario: a gated pull request does not merge while a check is still running
    Given the build has raised the pull request of a signed-off change
    When the gate passes and another check is still running
    Then the pull request is not merged

  Scenario: a gated pull request with a red check does not merge, whatever the default branch also fails
    Given the build has raised the pull request of a signed-off change
    When a check on it is red and a run of the default branch fails the same way
    Then the pull request says so, with the default branch's run as evidence
    And the pull request is not merged
    And the developer is told which check and that the merge is theirs

  Scenario: a red check the branch causes is fixed and the pull request then merges
    Given the build has raised the pull request of a signed-off change
    When a check on it is red and the default branch passes that check
    Then the build fixes the check on the branch
    And the pull request is merged once every check is green and the gate passes

  Scenario: a host that requires a person's approval leaves the pull request ready and the developer told why
    Given GitHub requires a person's review before the default branch takes a pull request
    And the build has raised the pull request of a signed-off change
    When every check on it is green and the gate passes
    Then the pull request is marked ready and not merged
    And the developer is told which rule of GitHub stands in the way

  Scenario: the build merges only by the host's own rules and bypasses none of them
    Given the build has raised the pull request of a signed-off change
    When GitHub will not merge the pull request
    Then the build does not merge it another way
    And no rule of GitHub is changed

  Scenario: a build cut short while a gated pull request waits to merge resumes there when started again
    Given a pull request the build asked GitHub to merge, and a build that ended before it merged
    When the developer starts the build
    Then the build waits for the pull request to merge
    And no work item, review or pull request is made again

  Scenario: a gated pull request that falls behind the default branch is brought up to date by the build
    Given a pull request the build asked GitHub to merge
    And GitHub requires a pull request to hold everything the default branch holds
    When another pull request is merged into the default branch first
    Then the build merges the default branch into the change's branch
    And the pull request is merged once every check is green and the gate passes
    And the design is still signed off

  Scenario: a gated pull request that conflicts with the default branch is left ready and the developer told
    Given a pull request the build asked GitHub to merge
    When the default branch moves and cannot be merged into the change's branch with every check green
    Then the pull request is marked ready and not merged
    And the developer is told the change's branch conflicts with the default branch

  Scenario: after a gated merge the build neither tags, publishes nor deploys
    Given a gated merge
    When the build ends
    Then the build has not tagged, published or deployed

  Scenario: a held pull request is marked ready with its reasons and the developer told
    Given the build has raised a pull request the gate holds
    When every other check on it is green
    Then the build marks the pull request ready
    And the pull request says every reason the gate gave
    And the developer is told that reading it, marking it read and merging it are theirs

  Scenario: the build never merges a held pull request
    Given the build has raised a pull request the gate holds
    When the build ends
    Then the pull request is not merged
    And the build changed nothing in the change so that the gate would pass

  Scenario: a held pull request whose reason is removed merges on the next start of the build
    Given a pull request held for a person because its design changed after its sign-off
    And the developer has signed off the design again
    When the developer starts the build
    Then the gate passes
    And the pull request is merged once every check is green
