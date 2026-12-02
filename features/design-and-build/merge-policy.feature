Feature: The merge policy
  A repository states how a change's pull request reaches the default branch: "reviewed", where a
  person reads and merges every one, or "gated", where a pull request whose design is signed off
  merges when its checks and the gate are green. A repository that states nothing is "reviewed",
  and under "reviewed" the build ends as it always has.

  Scenario: a repository that states no merge policy is reviewed
    Given a repository with design and build installed that states no merge policy
    When the developer starts the build on a designed change
    Then the build runs under the "reviewed" merge policy

  Scenario: under the reviewed policy the build ends with a pull request ready for review and never merges
    Given a repository whose merge policy is "reviewed"
    And the build has raised the pull request
    When every check on it is green
    Then the build marks the pull request ready
    And the developer is told a review is waiting
    And the pull request is not merged

  Scenario: a merge policy the build does not know is said and treated as reviewed
    Given a repository whose merge policy is stated as "trunk"
    When the developer starts the build on a designed change
    Then the build says "trunk" is not a merge policy
    And the build runs under the "reviewed" merge policy

  Scenario: the merge policy is read as the default branch states it, not as the change states it
    Given a repository whose default branch states the merge policy "reviewed"
    And a change whose branch states the merge policy "gated"
    When the developer starts the build on that change
    Then the build runs under the "reviewed" merge policy

  Scenario: the build tells the developer which merge policy it ran under
    Given a repository whose merge policy is "gated"
    When the build ends
    Then the developer is told the build ran under the "gated" merge policy

  Scenario: a repository given the merge policy stays reviewed until it states otherwise
    Given a repository whose pull requests a person merges
    When a developer copies design and build into it and registers it
    Then the repository states no merge policy
    And the build there runs under the "reviewed" merge policy

  Scenario: a repository that states the gated policy without the gate among its checks is told and treated as reviewed
    Given a repository whose merge policy is "gated"
    And the gate is not among the checks its pull requests run
    When the developer starts the build on a designed change
    Then the build says the gate is missing from the checks
    And the build runs under the "reviewed" merge policy
