# An issue's readiness is assessed when it is picked, by a subagent, in a separate `/refine` skill

**Status:** Active · **Date:** 2026-12-03 · **Issue:** #289

`/next-task` step 2 runs `/refine` on the issue it picked: the read-only `issue-assessor` subagent reports open
decisions, untestable criteria, blockers and size, the user settles the open decisions through `grilling`, and the
issue body is rewritten before planning starts. Nothing records readiness; every pick is assessed again.
How it runs: [[agent-skills]], [[code-review]].

## Context

Ideas are filed as issues before they are thought through: #19–#23 are one-line stubs with no criteria, and a shaped
issue can still leave a decision inside a criterion (#236, before `/refine` rewrote it on 2026-12-03: "the shape
between 120dp and the card ratio is agreed before coding"). `/next-task` step 2 said only "ask me" when a criterion wasn't testable or a decision was open; the
agent about to implement the issue is the one least inclined to notice, and the plan critic sees the issue only next
to a plan already built on it. `grilling` and `/to-tickets` existed but nothing decided when an issue needed them.
`/next-task` was 186 lines and growing.

## Options considered

- **An inline readiness step in `/next-task`.** One flow, about 30 more lines in a command that was already long.
- **A separate `/refine` skill that `/next-task` points at** (chosen). `/next-task` grows by one bullet; `/refine`
  also runs alone on an issue just filed.
- **Refine only when tickets are filed** (`/to-tickets`). Leaves the open stubs as they are, and `/next-task` would
  trust a backlog it can't check.
- Recording readiness: a `needs-refinement` label (skipped at pick, like `needs-field-check`), a `ready` label (only
  labelled issues are picked), or **no label, assess on every pick** (chosen). A label goes stale as the code moves and
  has to be kept up; assessing each pick costs a subagent run but reads the issue against the code as it is.
- An unready pick: **refine, then continue in the same session** (chosen), or stop and have the user run `/refine`
  first. One command per task; the grill spends context before implementation.
- Who assesses: **a read-only subagent** (chosen), or the main session inline. The subagent gets only the issue, so
  it can't fill gaps with the plan the main session is already forming, the same reason as the plan critic's
  ([[code-review]]).

## Decision

The four choices above, made by the user on 2026-12-03. The assessor's verdicts are READY, NEEDS DECISIONS, TOO BIG
and BLOCKED; a READY issue goes straight to planning, a TOO BIG one to a slice or `/to-tickets`.

## Why

The open decision is cheapest to settle before a plan exists: after the plan, the critic flags it and the plan is
redone; after the code, the reviewer flags it and the code is. Keeping the steps in their own skill holds `/next-task`
to the loop it runs, and lets an idea be refined as soon as it is filed.

## Consequences

- Every `/next-task` run spends one Sonnet subagent call on the assessment, READY issues included.
- `issue-assessor`'s model is not checked with [[reviewer-model]]; a wrong model costs a weaker assessment, which
  the plan critic still backs up. (The plan critic's own advisory check was dropped on 2026-12-18, [[code-review]].)
- `/refine` edits the issue body only after the user's yes, as `/next-task` requires for any issue edit.
