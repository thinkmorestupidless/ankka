Feature: The merge report
  After a gated merge nobody has read the code, so the build writes what landed on the merged pull
  request: the change, who signed off its design, the review's outcome, and the evidence for every
  scenario the spec names. It is read afterwards and nothing waits on it.

  Background:
    Given a repository whose merge policy is "gated"

  Scenario: a gated merge is followed by a merge report on its pull request
    Given the build is waiting for a pull request to merge
    When the pull request is merged
    Then the build writes a merge report on the pull request

  Scenario: the merge report names the change, who signed off its design, the commit and the review's outcome
    Given a gated merge
    When a developer reads its merge report
    Then the merge report names the change and its spec
    And the merge report names who signed off the design and when
    And the merge report names the commit on the default branch
    And the merge report gives the review's outcome and the result of every check

  Scenario: the merge report gives the evidence for every scenario the spec names
    Given a gated merge of a change whose spec names scenarios
    When a developer reads its merge report
    Then every scenario the spec names is listed with the test that runs it and the result of the check that ran that test

  Scenario: a scenario with no evidence is listed as having none
    Given a gated merge of a change whose spec names a scenario that no test runs
    When a developer reads its merge report
    Then that scenario is listed as having no evidence

  Scenario: a scenario whose test no check ran is listed as not run
    Given a gated merge of a change whose spec names a scenario whose test no check on the pull request ran
    When a developer reads its merge report
    Then that scenario is listed with the test that runs it
    And the merge report says the test was not run on the pull request

  Scenario: every gated merge can be listed with one question to the host
    Given a repository with gated merges and pull requests a person merged
    When a developer asks GitHub for the repository's gated merges
    Then every gated merge is listed
    And no pull request a person merged is listed

  Scenario: a merge report that cannot be written is said and undoes nothing
    Given a gated merge
    When the build cannot write the merge report
    Then the developer is told the merge report was not written
    And the pull request stays merged

  Scenario: a build started again after a gated merge with no merge report writes it
    Given a gated merge whose build ended before the merge report was written
    When the developer starts the build
    Then the build writes the merge report on the pull request
    And nothing else is done

  Scenario: a pull request a person merged gets no merge report
    Given a pull request held for a person
    When a person merges it
    Then no merge report is written
    And it is not listed among the gated merges
