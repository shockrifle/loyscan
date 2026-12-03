---
name: refine
description: Assess whether a GitHub issue is ready to implement, grill the user on its open decisions, and rewrite its acceptance criteria as testable statements.
disable-model-invocation: true
argument-hint: "<issue #n> [notes]"
---

Bring one issue to **ready**: an agent can plan and implement it test-first, in one PR, with no decision left for
it to guess. Issue / notes: `$ARGUMENTS`. `/next-task` step 2 runs these steps on the issue it picked; it continues
with planning when step 4 ends.

## 1. Assess

- `gh issue view <n>`, then `gh issue view <n> --comments`: outside a terminal the second prints only the comments,
  and `--comments` doesn't combine with `--json`.
- Spawn the `issue-assessor` agent (Agent tool, `subagent_type: "issue-assessor"`; its definition sets the model
  and its read-only tools). Its prompt is the issue (title, labels, milestone, body, comments), verbatim, and nothing
  else, so it reads the issue as written rather than as you'd fill it in. When it reports, stop it if it is still running
  (TaskStop with its agent ID).
- Verify each finding against the files it cites: drop one a recorded decision or the code already settles, and
  keep a one-line reason.

## 2. Act on the verdict

- **READY**: say so in one line, with any note worth keeping. Done; skip to step 4.
- **BLOCKED**: name the blocker and stop. Under `/next-task` with an issue it picked, offer the next candidate
  instead; with an issue you were given, stop and report.
- **TOO BIG**: offer (AskUserQuestion) the assessor's first slice, refined in this run, or splitting it with
  `/to-tickets <n>`, which the user starts. A slice carries on to step 3 with only its own findings; the rest of
  the scope stays in the body, under a heading of its own, for a later run or `/to-tickets`.
- **NEEDS DECISIONS**: step 3.

## 3. Grill

Invoke the `grilling` skill on the issue. Its first frontier is the verified findings: each open decision as a
question with the assessor's alternatives, each untestable criterion with its proposed rewrite to accept or change.
The grill is done when every finding is decided or the user dismissed it, and nothing it opened is left unasked.
Skip grilling's "Writing it down": step 4 writes the outcome.

## 4. Write it back

- Rewrite the issue body in its existing style: what it delivers, the acceptance criteria as testable statements
  with the decisions folded in, `Blocked by` if any. A decision with real alternatives gets its wiki page in the
  implementing PR, so it goes into the body as a documentation criterion, naming any decision it amends.
- Show the new body, and on the user's yes, `gh issue edit <n> --body-file -`. Public-safe (`wiki/CLAUDE.md`).
- A READY issue's body stays as it is.
