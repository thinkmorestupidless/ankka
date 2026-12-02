Feature: The sign-off
  Under the "gated" merge policy the developer signs off the design by name, and that sign-off
  stands in place of a person's review of the pull request. It names who signed, when and which
  design, so a design that changed afterwards is no longer signed off. Only a person signs off.

  Scenario: a design that ends under the gated policy asks the developer to sign it off
    Given a repository whose merge policy is "gated"
    And the design is running
    When the "analyze" stage has run to its end
    Then the developer is shown the spec, the plan, the work list and the scenarios the spec names
    And the developer is asked to sign off the design

  Scenario: a sign-off records who signed, when, and the design they signed
    Given a design the developer is asked to sign off
    When the developer signs off
    Then the change's directory holds a sign-off
    And the sign-off names the developer, the time and the design that was signed

  Scenario: a developer who declines to sign off ends the design with the change not signed off
    Given a design the developer is asked to sign off
    When the developer declines
    Then the design ends by saying it is ready and that the design is not signed off
    And the developer is told its pull request will be held for a person

  Scenario: a design under the reviewed policy asks for no sign-off
    Given a repository whose merge policy is "reviewed"
    And the design is running
    When the "analyze" stage has run to its end
    Then the developer is not asked to sign off the design

  Scenario Outline: a design that changed after its sign-off is no longer signed off
    Given a design that is signed off
    When <part> changes
    Then the design is not signed off

    Examples:
      | part                           |
      | the spec                       |
      | the plan                       |
      | a contract the plan names      |
      | a scenario the spec names      |
      | the wording of a work item     |
      | the number of work items       |

  Scenario: a work item marked done does not change the design that was signed off
    Given a design that is signed off
    When the build marks a work item done
    Then the design is still signed off

  Scenario: a developer signs off a changed design again without the earlier stages running
    Given a design that changed after its sign-off
    When the developer starts the design from the sign-off
    Then the developer is asked to sign off the design as it now is
    And no earlier stage runs

  Scenario: a design that cannot ask the developer records no sign-off
    Given a repository whose merge policy is "gated"
    And a coding agent that cannot ask the developer anything
    When the design is started from the sign-off
    Then the design says it needs a developer to ask
    And no sign-off is recorded

  Scenario: the build never writes or alters a sign-off
    Given a change whose design is not signed off
    When the build runs to its end
    Then the change's directory holds no sign-off the build wrote
    And a sign-off that was there is as it was
