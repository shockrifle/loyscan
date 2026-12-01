# Gradle's configuration cache is on, its build cache off

**Status:** Active · **Date:** 2026-12-01 · **Issue:** #266

`gradle.properties` sets `org.gradle.configuration-cache=true`: a run with the same tasks and arguments as an earlier
one reuses that run's configuration instead of configuring the build again. `org.gradle.caching` (the build cache) is
not set, so it stays off. `GradlePropertiesTest` pins both.

## Context

Every Gradle run printed "Consider enabling configuration cache". An agent's TDD loop runs the same filtered test
command many times (`./gradlew testDebugUnitTest --tests …`, [[tdd]]). #266 asked for both caches, expecting the
configuration cache to speed up that loop, and the build cache to reuse task outputs across branches and clean builds
and to make CI's parallel jobs ([[2026-12-01-parallel-ci-jobs]]) cheaper.

## Options considered

- **Both caches**, as #266 asked.
- **The configuration cache only** (chosen by the owner, 2026-12-01).
- **Neither.**

## Measurements

Dev machine, 2026-12-01, `./gradlew testDebugUnitTest --tests com.bdaniel.loyscan.TestLoggingTest`. The modes ran
interleaved, round by round, because the machine drifted by up to 40 % between back-to-back batches.

Probe with command-line flags (before any file changed):

| Run | No caches | Configuration cache | Both caches |
|---|---|---|---|
| After a one-line edit of the test file, 6 rounds | 8.4–10.1 s (about 9.2) | 7.8–9.5 s (about 8.6) | 9.6–11.5 s (about 10.4) |
| Unchanged, 3 rounds | 2.7–3.2 s | 2.0–2.4 s | 2.0–2.6 s |
| After `./gradlew clean`, with `assembleDebug`, 2 rounds | — | 71–102 s | 9–42 s |

With the setting in `gradle.properties`, against `--no-configuration-cache`, 6 rounds each:
- unchanged: 2.7–3.2 s before, 2.1–2.2 s after;
- after a one-line edit: 9.9–16.4 s before, 9.1–11.6 s after.

A repeated run of the gate reuses its entry and finishes in 1–3 s when nothing changed. A changed `--tests` filter,
task list or `-P` value is a new entry: the first run with it stores one, and the next identical run reuses it.

## Decision

The configuration cache only. The build cache stays off (the owner's choice over #266's criterion 2, which named both).

## Why

- The configuration cache saves about 0.5–0.8 s on every repeated run and had no problems. Every command CI runs and
  both release check scripts passed with it on, twice each (2026-12-01); a configuration-cache problem would fail the
  build, so CI keeps checking it.
- The build cache made the edited-test loop slower (about +1.8 s a run), because it stores the outputs of every task
  that runs. It pays off only after a `clean` or a branch switch, which happen once per task, not per test run.
- With the build cache, a task can come `FROM-CACHE` instead of running, which brings two problems:
  - Room's schema export is a side effect of KSP (`ksp { arg("room.schemaLocation", …) }` in `app/build.gradle.kts`),
    not a declared output. A `kspDebugKotlin` restored from the cache wouldn't export, and CI's "Room schemas unchanged
    by the build" check would pass without checking ([[database-schema-changes]]).
  - A test restored from the cache doesn't run, which the TDD red step and the forced reruns of
    [[2026-12-01-no-parallel-test-forks]] depend on.
- On CI the build cache would live in the Gradle-home cache entry. Only `unit-tests` saves that entry, on `master`, and
  only when none exists for the Gradle-files hash ([[ci]] → Caches). It would be a snapshot that goes stale as the
  code changes.

## Consequences

- Nothing changes on CI's speed: each job starts with an empty project `.gradle/`, so the configuration cache is
  stored and never reused there. That costs a few seconds per job.
- The configuration cache stores values the build reads while configuring, including the release-signing
  environment variables, in `.gradle/configuration-cache/` (git-ignored). Gradle encrypts the entries: a known
  `LOYSCAN_UPLOAD_STORE_PASSWORD` didn't appear in any file there (2026-12-01).
- A build script change that reads state Gradle can't track (a file read directly, `System.getenv`) fails the build with
  a configuration-cache problem. Read through `providers`, as `app/build.gradle.kts` does.
- To run without it once: `--no-configuration-cache`.
- Revisit the build cache if clean builds become common (for example, fresh worktrees per task), together with
  Room's Gradle plugin (`room { schemaDirectory(…) }`), which declares the schemas as task inputs and outputs.
