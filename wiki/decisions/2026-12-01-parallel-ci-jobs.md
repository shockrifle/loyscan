# CI's checks run as parallel jobs behind one required `test` job

**Status:** Active · **Date:** 2026-12-01 · **Issue:** #267

The Tests workflow ([[ci]]) runs its checks as parallel jobs: `unit-tests`, `lint`, `release-build`, `debug-build` and
`script-checks` (or `wiki-checks` for a wiki-only PR), after a `decide` job. The required check is still `test`, now a
job that needs every other one. Only `unit-tests` saves the Gradle home cache.

## Context

Until #267 one job, `test`, ran every step in series. Its longest steps on 2026-11-30: tests and coverage 225 s,
minified build 105 s, release build checks 82 s, lint 58 s, debug build 45 s. A PR push took about 11 minutes once
the debug build was added (#262). An agent waits for that run before merging ([[2026-11-30-gate-the-head]]). Making the
tests themselves faster with parallel test JVMs didn't pay ([[2026-12-01-no-parallel-test-forks]]). Branch protection
requires the check named `test` ([[2026-11-23-public-repository]]).

## Options considered

- **One job, as before.** Simple, one Gradle setup, one compile of the debug code, but the wall time is the sum.
- **Parallel jobs, each required by branch protection.** A job skipped by the decision shows as "skipped", and the
  protection rule would need editing for every new job.
- **Parallel jobs behind one aggregating `test` job** (chosen). The protection rule stays as it is.

For the Gradle home cache (setup-gradle's basic provider, one entry per hash of the Gradle files, no job in the key):
- **Every job saves**: on `master` the first job to finish saves its own part of the home, and `actions/cache` never
  overwrites it, so the entry could lack the tests' dependencies.
- **Only `unit-tests` saves** (chosen): the job on the critical path gets a full home; the others download what it lacks.
- **One cache per job** (`actions/cache` keyed by job): about 1 GB each against the repo's 10 GB cache limit, with the
  Robolectric entries (about 560 MB each) in the same space.

## Decision

- `decide` runs `ci-gate.sh` and passes `run`, `wiki`, `marker` and `tree` on as job outputs. Each checking job has
  `needs: decide` and its output as its job `if:`.
- `test` needs every other job and has `if: ${{ !cancelled() }}`. Its first step fails when any needed job's result
  is `failure` or `cancelled`. A job the decision skipped is fine. If `decide` fails, the others are skipped and its
  own failure counts. Then `test` records the tested tree, so the tree is recorded only after every job passed.
- The JDK and Gradle setup is one local composite action, `.github/actions/gradle-setup`, with a `cache-read-only`
  input that every Gradle job but `unit-tests` sets to `true`. Its default is setup-gradle's own (save on the default
  branch only), so `unit-tests` saves on `master` and never on a PR: an explicit `false` there would save about 1 GB
  per PR whose Gradle files changed, in a cache already near its 10 GB limit (found in review).
- The Room schema check runs only in `debug-build`: every variant exports to the same `app/schemas`, so one build's
  export is the check.

## Why

*(the owner chose the cache policy on 2026-12-01, over doing the cache issue #266 first)*
- The wall time is the longest job plus the setup, not the sum of the steps.
- One aggregating job keeps the required check's name and its "green on a skip" behaviour from
  [[2026-11-23-ci-run-trims]], and a new job needs only `needs:` (which `TestsWorkflowTest` checks lists every job),
  not a branch-protection change.
- `!cancelled()`, not `always()`: a PR run cancelled by a newer push shouldn't post a red `test` on the old commit.

## Consequences

- Each job sets up the JDK and Gradle and compiles what it needs on its own: more runner minutes per run (free on a
  public repo), less wall time.
- `lint`, `release-build`, `debug-build` and `wiki-checks` download, on every run, the dependencies `unit-tests` doesn't
  use. #266 can revisit this.
- `steps.gate` is readable only inside `decide`. A condition on it elsewhere is silently false, so
  `TestsWorkflowTest` fails on one.
- Artifact names must be unique across the jobs (`test-reports`, `lint-report`, `wiki-test-reports`).
- Dependabot bumps the actions in the composite action only because its folder is listed under `directories:`.
- Wall time before and after: [[ci]] → Runtime.
