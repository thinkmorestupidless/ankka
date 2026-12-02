# Specification Quality Checklist: Merge policy

**Purpose**: Validate specification completeness and quality before proceeding to planning
**Created**: 2026-12-02
**Feature**: [spec.md](../spec.md)

## Content Quality

- [x] No implementation details (languages, frameworks, APIs)
- [x] Focused on user value and business needs
- [x] Written for non-technical stakeholders
- [x] All mandatory sections completed

## Requirement Completeness

- [x] No [NEEDS CLARIFICATION] markers remain
- [x] Requirements are testable and unambiguous
- [x] Success criteria are measurable
- [x] Success criteria are technology-agnostic (no implementation details)
- [x] All acceptance scenarios are defined
- [x] Edge cases are identified
- [x] Scope is clearly bounded
- [x] Dependencies and assumptions identified

## Feature Readiness

- [x] All functional requirements have clear acceptance criteria
- [x] User scenarios cover primary flows
- [x] Feature meets measurable outcomes defined in Success Criteria
- [x] No implementation details leak into specification

## Notes

- Three questions were settled with the person before the spec was written (Clarifications,
  session 2026-12-02): the gate is a required check, the rollout is every family repository, and
  ankka itself turns `gated`.
- The spec names the host (GitHub) and the extension (`design-build`) in Assumptions and FR-033,
  as spec 061 does: they are the feature's subject, not a choice of implementation.
- "Approval" and "digest" are glossary terms in other senses; the spec says "sign-off" and "merge
  report". The glossary entries are written by the `bdd` hook and settled at clarify.
- Left for clarify: whether a sign-off must be a signed commit in ankka; whether a decision the
  person answers during the build should count as a fresh sign-off (the spec says it holds the pull
  request until they sign off again); ankka's own list of protected paths; the eight proposed
  glossary terms.
