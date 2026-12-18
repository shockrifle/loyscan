# Only the PR head is gated; the full gate runs locally once per PR

**Status:** Active · **Date:** 2026-11-30 · **Issue:** #262

The full gate (root `CLAUDE.md`) and `assembleDebug` run locally once per PR, before its first push. CI gates the PR's
head on every push. A commit before the head compiles and passes its own tests, not the full gate. Amends
[[2026-10-12-tdd-and-coverage]] (point 5) and [[2026-11-09-pull-request-workflow]] (each commit passing the gate).

## Context

Until 2026-11-30 the gate ran before every commit, and `/next-task` ran it again and again: in step 3 before each
commit, in the reviewer's `/review-changes` in every round, in `/review-fix`, at the merge, and after a rebase. That
made 3–5 full local runs per task, each several minutes long, on top of CI, which runs the same gate on every push to the
PR. The last eight green PR runs before this decision took 461–706 s each. One run on 2026-11-30 broke down as
225 s of tests and coverage, 58 s of lint, 105 s for the minified build and 82 s of release build checks. Every local run
also put Gradle's output into an agent's context: an agent spent tokens on it, and the user waited on it.

Two findings on the same day (#262):
- Gradle's console showed a failing test only as `FAILED` and the exception's class with its file and line, never
  the message, so an agent opened the XML report or ran the class again. `testLogging` in `app/build.gradle.kts` now
  prints the message, with no stack trace (`TestLoggingTest`, [[tdd]]). Since #280 a test listener prints it on one
  line, its line breaks shown as ` ⏎ `, since the filter below keeps only the first indented line under `FAILED`.
- Some agent shells rewrite `./gradlew …` to an output filter that prints only the result and the failures, and
  `rtk` is one of them. Such a hook skips a command with an inline env prefix (`JAVA_HOME=… ./gradlew`), a pipe
  (`| tail`), or several commands and a heredoc in one call. The habits the docs taught (set `JAVA_HOME` inline, pipe
  into `grep`/`tail`) therefore got the full output.
  `rtk gradlew` didn't hang in 15 runs, 10 of them under `sh -c` ([[gradlew-hangs-in-git-bash]]).

## Options considered

- **Keep the gate before every commit.** Every commit on `master` passes the gate, so `git bisect` never stops on a
  commit that fails it. Costs the runs above.
- **Gate the head, once locally and on CI** (chosen). One full local run before the first push, CI on every push.
- **CI only.** No local full run at all. That would also drop Windows: CI is Linux on JDK 21, and the dev machine is
  Windows on JDK 25, where CRLF and path-separator bugs show up first ([[ci]] → Reproduce a failure locally).

## Decision

- During TDD, run the test class you're working on. Before each commit, run that commit's own tests, with
  `WikiReferencesTest`, `PublicSafeRepoTest` and `OldAppIdTest` when it changes the wiki, so the commit compiles and they pass.
- Before a PR's first push, run the full gate and `./gradlew assembleDebug` locally, and raise the Kover `minBound`
  from that run's number ([[2026-10-09-coverage-gate-kover]]).
- CI gates every push. It builds `assembleDebug` and checks that the build left `app/schemas/` untouched (#262), which
  used to be caught only by the reviewer's local build ([[ci]]).
- The reviewer reads CI's result for the head SHA instead of running the gate: the run's conclusion, the
  `coverage-report` artifact and compiler warnings from the run's log. It runs the gate locally only when CI has no
  finished run for that SHA (an unpushed branch, uncommitted changes) ([[code-review]]).
- The merge needs green CI on the PR's exact head SHA and a clean tree, with no local rerun. The main session waits on
  CI as a background command that notifies it on exit, then rechecks the run's status, since the watch can exit before
  the run has finished (#268). A red run is read with `gh run view <id> --log-failed`.
- An agent runs Gradle as a plain `./gradlew …` in the Bash tool, alone in its call: no inline env prefix, no pipe.
  `JAVA_HOME` is set per machine ([[build-and-run]]).

## Why

- **The user's call** (2026-11-30), after weighing what fewer runs give up (below). The head being gated was
  accepted. The alternative was to keep every commit green for bisect.
- CI already runs the gate on the PR's head, on a clean checkout. A local rerun of the same tree adds no
  independence; a run that passes because of an untracked file can only happen locally.
- The one local run before the first push keeps Windows in the loop, and finds most failures before the first CI wait.

## Consequences

- **A commit before the head can fail the full gate.** `git bisect` may stop on one; `git bisect skip` it. Each
  commit still compiles, and its own tests pass.
- **Windows sees only the tree of the first push.** Fix commits after a review and a rebase run on CI (Linux) only. A
  Windows-only failure in them shows up at the next local full run.
- **The coverage ratchet uses the local (Windows) number** from the run before the first push. CI's Linux number can
  differ (tests in two classes are skipped on Windows); raising `minBound` again from CI's report is allowed, never lowering it.
- **CI waits come at a different point.** The reviewer may find CI still running and reports that, and the main
  session holds the merge until the head's run is green.
