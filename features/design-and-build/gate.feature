Feature: The gate
  The gate is the check that decides, from the tree alone, whether a pull request under the "gated"
  merge policy may merge without a person. It holds a pull request for a person when it finds a
  reason one is needed, names every reason, and gives the same answer wherever it runs.

  Background:
    Given a repository whose merge policy is "gated"

  Scenario: a change with no sign-off is held
    Given a change whose design has no sign-off
    When the gate runs on its pull request
    Then the pull request is held for a person
    And the gate says the design is not signed off

  Scenario: a change whose design changed after its sign-off is held
    Given a change whose design changed after its sign-off
    When the gate runs on its pull request
    Then the pull request is held for a person
    And the gate says the design differs from the one signed off

  Scenario Outline: a sign-off whose signature does not hold is held
    Given a change whose sign-off <has a signature that does not hold>
    When the gate runs on its pull request
    Then the pull request is held for a person
    And the gate says the sign-off's signature does not hold, and why

    Examples:
      | has a signature that does not hold                         |
      | carries no signature                                       |
      | carries a signature that does not verify                   |
      | carries the signature of a person who is not a signer      |

  Scenario: the gate reads the signers as the default branch states them
    Given a repository whose default branch declares its signers
    And a change that adds a signer and whose sign-off carries that person's signature
    When the gate runs on its pull request
    Then the pull request is held for a person
    And the gate says the sign-off's signature does not hold, and why

  Scenario: a change with a work item not done is held
    Given a signed-off change whose work list has a work item not done
    When the gate runs on its pull request
    Then the pull request is held for a person
    And the gate names the work item

  Scenario: a change with no review is held
    Given a signed-off change whose change's directory holds no review
    When the gate runs on its pull request
    Then the pull request is held for a person
    And the gate says the review is missing

  Scenario Outline: a blocking or should-fix finding that was declined, answered or left holds the change
    Given a signed-off change whose review has a <kind> finding that was <outcome>
    When the gate runs on its pull request
    Then the pull request is held for a person
    And the gate names the finding

    Examples:
      | kind       | outcome  |
      | blocking   | declined |
      | blocking   | left     |
      | should fix | declined |
      | should fix | left     |
      | blocking   | answered |
      | should fix | answered |

  Scenario: a nit that was declined and a question that was answered do not hold the change
    Given a signed-off change whose review has a nit that was declined and a question that was answered
    And every other finding of the review was fixed
    When the gate runs on its pull request
    Then the gate passes

  Scenario Outline: a change that touches a protected path is held
    Given a repository that declares a protected path
    And a signed-off change that <touches> something under it
    When the gate runs on its pull request
    Then the pull request is held for a person
    And the gate names the protected path and what the change touched

    Examples:
      | touches |
      | adds    |
      | alters  |
      | renames |
      | removes |

  Scenario Outline: a change that alters the merge policy, the protected paths or the signers is held
    Given a signed-off change that alters <what the repository states>
    When the gate runs on its pull request
    Then the pull request is held for a person
    And the gate says a change may not alter what it is judged by

    Examples:
      | what the repository states |
      | the merge policy           |
      | the protected paths        |
      | the signers                |

  Scenario: a pull request that targets a branch other than the default branch is held
    Given a signed-off change whose pull request has another change's branch as its base
    When the gate runs on its pull request
    Then the pull request is held for a person
    And the gate says the base is not the default branch

  Scenario: a change with several reasons is held with every reason named
    Given a change whose design has no sign-off and that touches something under a protected path
    When the gate runs on its pull request
    Then the pull request is held for a person
    And the gate names both reasons, each with what would remove it

  Scenario: the gate reads the protected paths as the default branch states them
    Given a repository whose default branch declares a protected path
    And a signed-off change that touches something under it
    When the gate runs on the change's branch
    Then the pull request is held for a person

  Scenario: the gate gives the same answer on a checkout as on the pull request
    Given a change the gate holds on its pull request
    When a developer runs the gate on a checkout of the change's branch
    Then the gate holds it there for the same reasons

  Scenario: a held pull request a person marked read passes the gate's check with its reasons named
    Given a pull request held for a person
    When a person marks it read
    Then the gate's check on the pull request passes
    And the gate still names every reason it found
    And the build does not merge it

  Scenario: a pull request marked read is still held on a checkout
    Given a pull request held for a person that a person marked read
    When a developer runs the gate on a checkout of the change's branch
    Then the gate holds it there for the same reasons

  Scenario: the gate passes a pull request under the reviewed policy without reading it
    Given a repository whose merge policy is "reviewed"
    When the gate runs on a pull request
    Then the gate passes
    And the gate says the merge policy is "reviewed"

  Scenario: a pull request with no change's directory is held under the gated policy
    Given a pull request the build did not raise, with no change's directory
    When the gate runs on it
    Then the pull request is held for a person
    And the gate says it found no change's directory
