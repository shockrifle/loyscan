# Continuous integration (GitHub Actions)

Every pull request into `master`, and every push to it (a merged PR), runs the unit tests, the Kover coverage
gate and lint on GitHub Actions, unless the run's first step finds it needs no gate: a PR that changes only wiki pages
(which runs only `PublicSafeRepoTest`, `WikiReferencesTest` and `OldAppIdTest`), or a push to `master` of a tree a green
PR run already tested (below, #199). A PR is merged only when its run is green ([[code-review]]). A red run on `master`
means `master` is broken, so fix it before merging anything else. Workflow: `.github/workflows/tests.yml` (added for
#29). GitHub enforces the gate: `master` is protected and requires the job's check, `test` (the job name, not the
workflow name `Tests`), on a branch up to date with `master`, for admins too, and takes changes only through a pull
request ([[2026-11-23-public-repository]]).

How long a run takes: [[ci-runtime]]. How Dependabot's PRs are handled: [[dependabot]].

## What runs

Jobs on `ubuntu-latest`, those that run Gradle with JDK 21 (Temurin), since #267 in parallel
([[2026-12-01-parallel-ci-jobs]]):
- **decide**: the checkout and the **Decide** step (below); its outputs `run`, `wiki`, `marker` and `tree` feed the rest.
- **unit-tests**, **lint**, **release-build**, **debug-build** and **script-checks**, side by side, when `run == 'true'`.
- **wiki-checks**, when `wiki == 'true'` (a wiki-only PR).
- **test**, the required check: it needs every other job and runs unless the run was cancelled. Its first step fails
  when any of them failed or was cancelled; a job the decision skipped counts as fine. Then it records the tested tree.

The workflow starts:
- on every push to `master`
- on every pull request into `master`, on the PR's merge commit (GitHub's merge of the PR's head into the
  current `master`), when the PR opens and on each push to its branch
- by hand from the Actions tab, or `gh workflow run tests.yml --ref master`

Which runs cancel which (#119):
- **A pull request's runs:** a newer push to the PR's branch cancels that PR's run that is still going; only its
  latest commit matters. Their concurrency group is `tests-refs/pull/<n>/merge`, one per PR.
- **Runs on `master` (a merged PR) and manual runs:** never cancelled. Each has a group of its own (keyed by its run
  id), so two merges in quick succession get one run each. These runs can overlap: when watching `master` after a
  merge, pick the run for the merged head's SHA, not just the latest run. A run that skipped the gate is green in
  under a minute; its Decide step's log (job **decide**) names the PR run that tested the tree.

### The decision

**Decide** comes first, right after the checkout (`fetch-depth: 2`): `.github/scripts/ci-gate.sh` writes `run=true` or
`run=false` and `wiki=true` or `wiki=false`, and each checking job has `needs.decide.outputs.run == 'true'` (or
`wiki == 'true'` for **wiki-checks**) as its job `if:`. `steps.gate` is readable only inside **decide**; elsewhere it
is empty and a condition on it is silently false. The `test` job runs whatever was skipped, so the required check
reports green on a skip, not "skipped" ([[2026-11-23-ci-run-trims]]):
- **A pull request** whose changed files (`git diff --no-renames --name-only HEAD^1 HEAD`: the checkout is GitHub's merge
  commit and its first parent the base) are all under `wiki/` → `run=false`, `wiki=true`: the run sets up Gradle and
  runs only the three tests that read every wiki page: `PublicSafeRepoTest` (a personal path or email address),
  `WikiReferencesTest` (a line number, or a path or a test method that doesn't exist, #222) and `OldAppIdTest` (the
  app's old ID, [[2026-12-18-app-id-from-our-own-domain]], #323). Not when one of the files is a page another test reads
  (`wiki/integrations/google-play.md`, read by `StoreListingTest` and `PrivacyPolicyTest`), nor when the list is empty or
  the base can't be read. A file moved into `wiki/` counts by its old path too.
  Every other PR runs the gate. It also writes `marker=true`, unless a changed file is one the cache keys are made of
  (`*.gradle*`, `gradle.properties`, anything under `gradle/` or `buildSrc/`, `versions.properties`, `tests.yml`,
  `ci-gate.sh`, `robolectric-jars.sh`, anything under `.github/actions/`).
- **A push to `master`** → `run=false` when a green PR run of this workflow already tested the same tree. The PR run's
  `test` job, which runs after every other job, has a step **Record the tested tree** that uploads an artifact named
  `tested-tree-<git tree SHA>` (kept 14 days, `continue-on-error`) when every job is green, `marker=true` and **Save
  Robolectric jars** (in **unit-tests**, passed on as that job's output `robolectric-save`) was skipped. The push looks
  that name up (`gh api repos/<repo>/actions/artifacts?name=tested-tree-<tree>`, with `jq`; the job's token has
  `actions: read` and `contents: read` only) and skips only for an unexpired artifact whose run is a completed,
  successful `pull_request` run of `.github/workflows/tests.yml` with its head in this repository (not a fork). A
  rebase-merge of a PR that was up to date with `master` lands exactly the tree its run tested, and `master` requires
  PRs to be up to date, so a merged PR's push normally skips. An API error or anything unexpected → `run=true`.
- **A manual run** (and any other event) → `run=true`.

`.github/scripts/check-ci-gate.sh` checks those rules case by case in throwaway repos (step **CI gate checks**, job
**script-checks**), and `TestsWorkflowTest` (in the gate) checks the workflow's wiring ([[test-harnesses-repo]]).

### The jobs

**unit-tests** runs:

```sh
./gradlew --continue testDebugUnitTest koverVerify koverHtmlReportDebug koverXmlReportDebug
```

`--continue` makes Gradle still write the coverage report when the gate fails (a failing test skips it).

**lint** runs `./gradlew lintDebug`. A lint error fails the run, warnings don't (#126).

**debug-build** runs **Debug build**, `./gradlew assembleDebug`. An agent runs it locally only once per PR, before the
first push, so CI builds it on every push (#262). Then **Room schemas unchanged by the build** fails the run when
`git status --porcelain --untracked-files=all -- app/schemas` lists anything: Room exports its schemas whenever the app
compiles, so an entity changed without a version bump rewrites a committed `app/schemas` file, and a bump whose export
wasn't committed adds one ([[database-schema-changes]]). It prints the files and their diff. Every variant exports to
the same `app/schemas`, so only this job checks it.

**release-build** runs three steps:
- **Minified release build**, `./gradlew assembleRelease compileSmokeAndroidTestKotlin`. R8 must succeed on release, and
  the on-device smoke test must compile. The smoke test itself doesn't run on CI
  ([[2026-11-05-r8-smoke-test-on-a-device]], #73).
- **Release build checks**, `.github/scripts/check-release-build.sh` (#74, #322): the version scheme, the built APK's ID,
  name and version, and the signing with a throwaway key.
- **Release wizard checks**, `.github/scripts/check-release-wizard.sh` (#74): the release-signing wizard run with piped
  answers in a sandbox `HOME`.

What the two scripts check, case by case: [[test-harnesses-repo]]. Both run locally in Git Bash too.

**script-checks** (no JDK or Gradle) runs **CI gate checks** (above) and **Shellcheck**, which lints
`.github/scripts/*.sh`, the wizards in `scripts/` and the `wizard` skill's template (shellcheck is preinstalled on
`ubuntu-latest`; it isn't part of the local gate).

**Release workflow** (`.github/workflows/release.yml`, #74): a separate workflow, run by pushing a `vX.Y.Z` tag. It
builds the signed AAB from scratch, with no Gradle cache, and puts it with `mapping.txt` on a draft GitHub release.
`ReleaseWorkflowTest` (in the gate) checks its rules. What it does and how to cut a release: [[release]].

## Caches

The JDK, Gradle and their caches come from one local composite action, `.github/actions/gradle-setup/action.yml`
(#267): `setup-java` (Temurin 21), `setup-gradle` (basic cache, with a `cache-read-only` input), the wrapper
distribution's cache, and a **Gradle distribution** step that runs `./gradlew --version`, up to three times, 30 seconds
apart. A change to the action counts as a cache input in `ci-gate.sh`, since it forms the wrapper cache key.

- **Gradle user home**, through `gradle/actions/setup-gradle` (which also validates the wrapper). Its key is a hash of
  every Gradle file, `gradle/libs.versions.toml` included, and it matches exactly. A PR that changes one of
  them (every Dependabot Gradle PR) restores nothing and starts cold. Only runs on `master` save an entry; a PR run
  reads it (setup-gradle's default; the setup action's `cache-read-only` input keeps that default, since an explicit
  `false` would make every PR run save a 1 GB entry of its own, #267). The key names no job
  (`setup-java-Linux-x64-gradle-<hash>`: the basic provider uses `setup-java`'s strategy) and `actions/cache` never
  overwrites an entry, so with parallel jobs the first job to finish would save its own part of the home. Only
  **unit-tests** saves it; the other Gradle jobs pass `cache-read-only: true` to the setup action, restore the same
  entry and download what it lacks (lint's jars, R8) on every run (#267, [[2026-12-01-parallel-ci-jobs]]).
  - The provider is `cache-provider: basic`: `setup-gradle` v6 defaults to a proprietary "enhanced" cache, which is a
    free preview for private repos with pricing announced for later. The basic provider is MIT and uses `actions/cache`.
- **The Gradle distribution** (`~/.gradle/wrapper/dists`), keyed on `gradle/wrapper/gradle-wrapper.properties` only, so
  a PR that leaves the wrapper alone restores it (seen in PR run 52484161534, 2026-12-29), even one that misses the
  Gradle home's cache. Before it had a cache of its own, two cold Dependabot runs failed on the download itself, before
  any build (a read timeout and an HTTP 504, 2026-11-09, #116): the wrapper tries only once. A wrapper bump still misses
  this cache, and the retry step is all it has.
- **Robolectric's downloaded `android-all` jars** (`~/.m2/repository/org/robolectric`), one per SDK the tests run on:
  `targetSdk` and each SDK a test pins with `@Config(sdk = [N])`. The key is `robolectric-jars-<hash of
  gradle/libs.versions.toml>-<hash of the jar list>`, made by `.github/scripts/robolectric-jars.sh` (#94): with the
  toml hash alone, `actions/cache` would save nothing on a key hit, and a jar for a newly pinned SDK would be downloaded
  on every run. **Restore Robolectric jars** takes the newest entry for this toml hash, and **Robolectric jars before
  the tests** prints what it restored. A test that needs a jar the entry lacks downloads it, **Robolectric jars after
  the tests** lists it, and **Save Robolectric jars** stores the new set under its own key; when the two lists match,
  the save step is skipped.
  - Saved only after green tests, so a jar cut short by a failing run is never stored. Restore takes the newest entry for
    the toml hash, not the largest, so a PR-scope entry can hide a newer one on `master` and the run downloads and saves
    again. A toml change starts this cache cold: no fallback to an older toml's entries, so jars of an old Robolectric
    version don't pile up. The cost: one entry (about 450 MB) per new set and scope, and a jar a test no longer pins
    stays in the set until the toml changes.
- **Not cached:** Gradle's configuration cache (`.gradle/configuration-cache/` in the checkout, on since #266). Each job
  starts with an empty one, stores an entry and never reuses it, which costs a few seconds per job
  ([[2026-12-01-gradle-caches]]). The build cache is off.

**They stay fresh across a skipped push:** the PR changed nothing a key is made of and saved no new Robolectric jars, so
the entries `master` already has are the ones the next PR run asks for. A PR that changes a key's inputs (every Dependabot
Gradle PR) leaves no marker, so its push runs in full and saves the new entries.

## Runtime

A full run takes about 5–8 minutes with warm caches and 6½–8½ cold; a run with nothing to gate is green in under a
minute. The jobs run in parallel and the slowest, usually `release-build`, sets the wall time. The measurements, and how
many runs a change costs: [[ci-runtime]].

## Where the reports are

On the run's page (Actions → Tests → the run), under **Artifacts**, kept for 14 days:
- `coverage-report`: Kover HTML (`htmlDebug/index.html`) and XML. Uploaded on every gate run, including failed ones.
- `test-reports`: the Gradle test HTML report and the JUnit XML, from **unit-tests**. Uploaded only when that job fails.
- `lint-report`: lint's report (`lint-results-debug.html`, also `.txt`, `.xml`, `.sarif`), when **lint** fails.
- `wiki-test-reports`: the test reports of **wiki-checks**, when it fails.

Each upload has a name of its own: two jobs uploading under one name fail the second upload (#267).

With `gh`:
- `gh run list --limit 5`
- `gh run view <id> --log-failed`
- `gh run download <id> -n coverage-report`

## Reproduce a failure locally

Run the gate (root `CLAUDE.md`; the JDK: [[build-and-run]]). CI uses Temurin 21 on Linux, while a local build may run
on a newer JDK and on Windows, so a failure that only CI shows can come from either difference.

A test that passes locally but fails only in CI usually depends on the platform: path separators, line endings
(`core.autocrlf` gives Windows checkouts CRLF), the default time zone or locale, or timing in Robolectric/Compose tests.
Read the `test-reports` artifact for the failing assertion before changing the test.

It goes the other way too: a test that reads a checked-in file's text passes on CI and fails on Windows if the file
comes out with CRLF. `.gitattributes` pins LF for the files whose text a test or bash reads (`*.sh`, the workflows, the
Play texts, …). Until 2026-11-17 the workflows had no rule, and `ReleaseWorkflowTest` failed only in the local gate, with
*"line contents match, but line-break characters differ"* (#170). A new test that reads a file's text needs the same rule
for that file, or a test that normalises `\r\n`. After adding a rule, delete the files and check them out again
(`git checkout -- <path>`), since git doesn't rewrite a clean working copy.

## Choices and constraints

- **No emulator job.** Every test runs on the JVM via Robolectric ([[2026-10-12-tdd-and-coverage]]), except the
  minified build's smoke test, which runs by hand on a device ([[2026-11-05-r8-smoke-test-on-a-device]]). An emulator
  job would take several times as long as the others. Add one only for a test that needs a real device (e.g. camera, #4),
  and run it only when that code changes. (Until 2026-11-23 the repo was private and Actions minutes were capped; public
  repos' minutes are free.)
- **Pull requests from forks wait for approval.** A workflow run on an outside contributor's PR starts only after a
  maintainer approves it (`approval_policy: all_external_contributors`, set 2026-11-23). Fork PRs get no secrets either
  way.
- **`master` runs are never cancelled** (#119). Until 2026-11-10 every run shared the group `tests-<ref>` with
  `cancel-in-progress: true`, so a second merge cancelled the first merge's run on `master`, and that commit was never
  checked there. `cancel-in-progress: false` alone wouldn't do: a group holds one running and one pending run, and a
  newer run replaces the pending one, so a third quick merge would still cancel the second's run. Hence a unique group
  per non-PR run. The cost: overlapping `master` runs may both try to save the same cache key, which `actions/cache`
  only warns about.
- **Lint runs on CI, `lintDebug` only** (#126). Until 2026-11-11 CI ran no lint, and `./gradlew check` failed on
  `master` with a lint error nobody saw (`LocalContextGetResourceValueCall`, `DetailScreen.kt`). The step fails on
  errors only. One variant: `lintRelease` and `lintSmoke` lint the same sources and reported the same single error, and
  each variant costs about a minute. It is also in the local gate ([[tdd]]). A dependency bump (AGP, androidx) can add
  an error-level check, so a Dependabot PR can turn red on lint and need a code fix before it merges.
- **`gradlew` is executable in git** (`git update-index --chmod=+x gradlew`). On Windows the bit isn't visible,
  but the Linux runner needs it.
- **Action versions are pinned to major tags** (`checkout@v7`). Dependabot proposes new majors.

## Dependabot

Dependabot opens grouped update PRs once a month and never rebases them on its own; `/dependency-pr` reviews, merges,
holds or rebases each. The groups, the outcomes and the reasons: [[dependabot]]. The versions that must move together:
[[dependency-versions]].
