# Continuous integration (GitHub Actions)

Every pull request into `master`, and every push to it (a merged PR), runs the unit tests, the Kover coverage
gate and lint on GitHub Actions, unless the run's first step finds it needs no gate: a PR that changes only wiki pages
(which runs only `PublicSafeRepoTest`, `WikiReferencesTest` and `OldAppIdTest`), or a push to `master` of a tree a green PR run already tested (below, #199). A PR is merged only when its run is green ([[code-review]]). A red run on `master` means
`master` is broken, so fix it before merging anything else. Workflow: `.github/workflows/tests.yml` (added for #29).
GitHub enforces the gate: `master` is protected and requires the job's check, `test` (the job name, not the workflow
name `Tests`), on a branch up to date with `master`, for admins too, and takes changes only through a pull request
([[2026-11-23-public-repository]]).

## What runs

Jobs on `ubuntu-latest`, those that run Gradle with JDK 21 (Temurin), since #267 in parallel
([[2026-12-01-parallel-ci-jobs]]):
- **decide**: the checkout and the **Decide** step (below); its outputs `run`, `wiki`, `marker` and `tree` feed the rest.
- **unit-tests**, **lint**, **release-build**, **debug-build** and **script-checks**, side by side, when `run == 'true'`.
- **wiki-checks**, when `wiki == 'true'` (a wiki-only PR).
- **test**, the required check: it needs every other job and runs unless the run was cancelled. Its first step fails
  when any of them failed or was cancelled; a job the decision skipped counts as fine. Then it records the tested tree.

Until #267 one job, `test`, ran every step in series. The workflow starts:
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

**Decide** comes first, right after the checkout (`fetch-depth: 2`): `.github/scripts/ci-gate.sh` writes `run=true` or
`run=false` and `wiki=true` or `wiki=false` (its `setup` output went with #267: no job read it), and each checking job has `needs.decide.outputs.run == 'true'` (or
`wiki == 'true'` for **wiki-checks**) as its job `if:`. `steps.gate` is readable only inside **decide**; elsewhere it
is empty and a condition on it is silently false. The `test` job runs whatever was skipped, so the required check
reports green on a skip, not "skipped" ([[2026-11-23-ci-run-trims]]):
- **A pull request** whose changed files (`git diff --no-renames --name-only HEAD^1 HEAD`: the checkout is GitHub's merge
  commit and its first parent the base) are all under `wiki/` → `run=false`, `wiki=true`: the run sets up Gradle and
  runs only `PublicSafeRepoTest`, which reads every tracked file, so a personal path or email address in a wiki page
  still fails the PR, and `WikiReferencesTest`, so a page citing a line number, or naming a path or a test method that doesn't exist, does too
  (#222), and `OldAppIdTest`, so a page naming the app's old ID does as well ([[2026-12-18-app-id-from-our-own-domain]], #323). Not when one of the files is a page another test reads (`wiki/integrations/google-play.md`, read
  by `StoreListingTest` and `PrivacyPolicyTest`), nor when the list is empty or the base can't be read. A file moved
  into `wiki/` counts by its old path too.
  Every other PR runs the gate. It also writes `marker=true`, unless a changed file is one the cache keys are made of
  (`*.gradle*`, `gradle.properties`, anything under `gradle/` or `buildSrc/`, `versions.properties`, `tests.yml`,
  `ci-gate.sh`, `robolectric-jars.sh`, anything under `.github/actions/`).
- **A push to `master`** → `run=false` when a green PR run of this workflow already tested the same tree. The PR run's
  `test` job, which runs after every other job, has a step **Record the tested tree** that uploads an artifact named `tested-tree-<git tree SHA>` (kept 14 days,
  `continue-on-error`) when every job is green, `marker=true` and **Save Robolectric jars** (in **unit-tests**, passed on as that
  job's output `robolectric-save`) was skipped. The file it uploads is written in that job from `decide`'s `tree`. The push looks
  that name up (`gh api repos/<repo>/actions/artifacts?name=tested-tree-<tree>`, with `jq`; the job's token has
  `actions: read` and `contents: read` only) and skips only for an unexpired artifact whose run is a completed,
  successful `pull_request` run of `.github/workflows/tests.yml` with its head in this repository (not a fork). A
  rebase-merge of a PR that was up to date with `master` lands exactly the tree its run tested, and `master` requires
  PRs to be up to date, so a merged PR's push normally skips. An API error or anything unexpected → `run=true`.
- **A manual run** (and any other event) → `run=true`.

Caches stay fresh across a skipped push: the PR changed nothing a key is made of and saved no new Robolectric jars, so
the entries `master` already has are the ones the next PR run asks for (Caches, below). A PR that changes a key's
inputs (every Dependabot Gradle PR) leaves no marker, so its push runs in full and saves the new entries.

`.github/scripts/check-ci-gate.sh` checks those rules case by case in throwaway repos (step **CI gate checks**, job
**script-checks**), and `TestsWorkflowTest` (in the gate) checks the wiring: the triggers, **decide** first with Decide
right after the checkout and its four outputs, every checking job needing **decide** with its own output as its `if:`,
`steps.gate` read only inside **decide**, `test` needing every other job with its failure check first, the shared setup
right after the checkout in every Gradle job (read-only but in **unit-tests**), the wiki-only job running only
`PublicSafeRepoTest`, `WikiReferencesTest` and `OldAppIdTest`, the record step's conditions, and unique artifact names.

**unit-tests** runs:

```sh
./gradlew --continue testDebugUnitTest koverVerify koverHtmlReportDebug koverXmlReportDebug
```

`--continue` makes Gradle still write the coverage report when the gate fails (a failing test skips it).

**lint** runs `./gradlew lintDebug`. A lint error fails the run, warnings don't (#126). **release-build** runs
**Minified release build**, `./gradlew assembleRelease compileSmokeAndroidTestKotlin`, then the release checks below.
R8 must succeed on release, and the on-device smoke test must compile. The smoke test itself doesn't run on CI
([[2026-11-05-r8-smoke-test-on-a-device]], #73).

**debug-build** runs **Debug build**, `./gradlew assembleDebug`. An agent runs it locally only once per PR, before the first push,
so CI builds it on every push (#262). Then **Room schemas unchanged by the build** fails
the run when `git status --porcelain --untracked-files=all -- app/schemas` lists anything: Room exports its schemas
whenever the app compiles, so an entity changed without a version bump rewrites a committed `app/schemas` file, and a
bump whose export wasn't committed adds one ([[database-schema-changes]]). It prints the files and their diff. Every
variant exports to the same `app/schemas`, so only this job checks it; the other jobs' builds export the same files.
`/review-changes` checks the same locally when it builds; CI now checks it on every push, fix commits after a review
included.

**Release build checks** runs `.github/scripts/check-release-build.sh` (#74): the version scheme through what Gradle
resolves (`./gradlew -q :app:printVersion -Ployscan.versionName=…`), hand-worked values (1.2.3 → 10203, 0.9.1 → 901)
and names the build must reject (`1.0`, `v1.0.0`, `1.100.0`) ([[2026-11-17-release-versioning]]). Then the built release
APK as Android reads it (#322): `aapt2 dump badging` on the unsigned `app-release-unsigned.apk` (the step before built it;
`aapt2` is the newest in the SDK's `build-tools`, found through `ANDROID_HOME`, `ANDROID_SDK_ROOT` or `local.properties`)
must show package `app.bdaniel.loyscan`, the label `LoyScan` and `gradle.properties`' version name
([[2026-12-18-debug-installs-beside-release]]). Then signing,
with a throwaway PKCS12 key made in a temp directory: with the key alias missing, the build must stop and name only
`LOYSCAN_UPLOAD_KEY_ALIAS`; with all three set, `bundleRelease` must make an AAB that `jarsigner -verify` accepts,
signed by exactly that key (SHA-256), and the password (a marker) must appear in neither log
([[2026-11-17-release-signing-on-ci]]). The signed `bundleRelease` reuses the R8 output of the step before; the
whole script took about 5 minutes locally (2026-11-17). It runs locally in
Git Bash too. **Release wizard checks** runs `.github/scripts/check-release-wizard.sh`: the release-signing wizard with its answers
piped in, in a sandbox `HOME`, with no browser or `gh` on its `PATH`. A first run must make a key the password opens
and write the three properties without printing the password; a keystore path inside the repo must be refused; a new
keystore path must ask for a new password rather than keep the saved one (a rotation, [[leaked-signing-secret]]); a
keystore path with an "é" must be written as `\u00E9`, read back by Java's `Properties.load` as the path, and kept by a
re-run ([[2026-12-18-accented-keystore-path-not-found]]).
**script-checks** (no JDK or Gradle) runs **CI gate checks** (above) and **Shellcheck**, which lints `.github/scripts/*.sh`, the wizards in `scripts/` and the `wizard` skill's template (shellcheck is preinstalled on `ubuntu-latest`; it isn't
part of the local gate).

`check-release-build.sh` builds the signed AAB through `.github/scripts/release-bundle.sh`, the script the Release
workflow runs, and first checks that it refuses a tag that isn't the build's version.

**Release workflow** (`.github/workflows/release.yml`, #74): a separate workflow, run by pushing a `vX.Y.Z` tag. It
checks the tagged commit is on `master` (a guard against mistakes, not a security boundary: [[release]] → Who can
reach the secrets), decodes the upload keystore from the Actions secrets into the runner's temp
directory, runs `release-bundle.sh X.Y.Z`, deletes the keystore, and creates a draft GitHub release with the AAB and
`mapping.txt`. No Gradle cache: a release builds from scratch. `ReleaseWorkflowTest` (in the gate) checks its rules:
secrets only as `env:` entries, nothing that echoes or traces, a `v*` trigger, a draft. How to cut a release:
[[release]].

The JDK, Gradle and their caches come from one local composite action, `.github/actions/gradle-setup/action.yml`
(#267): `setup-java` (Temurin 21), `setup-gradle` (basic cache, with a `cache-read-only` input), the wrapper
distribution's cache, and a **Gradle distribution** step that runs `./gradlew --version`, up to three times, 30 seconds
apart. The wrapper downloads the distribution on a cache miss and tries only once. A change to the action counts as a
cache input in `ci-gate.sh`, since it forms the wrapper cache key.

Caches:
- Gradle user home, through `gradle/actions/setup-gradle` (which also validates the wrapper). Its key is a hash of
  every Gradle file, `gradle/libs.versions.toml` included, and it matches exactly. A PR that changes one of
  them (every Dependabot Gradle PR) restores nothing and starts cold. Only runs on `master` save an entry; a PR run
  reads it (setup-gradle's default; the setup action's `cache-read-only` input keeps that default, since an explicit
  `false` would make every PR run save a 1 GB entry of its own, #267). The key names no job (`setup-java-Linux-x64-gradle-<hash>` in `gh cache list`, 2026-12-01: the basic
  provider uses `setup-java`'s strategy) and `actions/cache` never overwrites an entry, so with parallel jobs the first
  job to finish would save its own part of the home. Only **unit-tests** saves it; the other Gradle jobs pass
  `cache-read-only: true` to the setup action, restore the same entry and download what it lacks (lint's jars, R8)
  on every run (#267, [[2026-12-01-parallel-ci-jobs]]).
- Not cached: Gradle's configuration cache (`.gradle/configuration-cache/` in the checkout, on since #266). Each job
  starts with an empty one, stores an entry and never reuses it, which costs a few seconds per job
  ([[2026-12-01-gradle-caches]]). The build cache is off.
- The Gradle distribution (`~/.gradle/wrapper/dists`), keyed on `gradle/wrapper/gradle-wrapper.properties` only,
  so a PR that leaves the wrapper alone should restore it from `master`'s entry (a PR run can read caches saved
  on its base branch, by GitHub's cache scoping; not yet seen on a run here, #116). On 2026-11-09 all five Dependabot PR runs
  started cold and downloaded the distribution themselves. Two failed on that download, before any build: #113 on
  a read timeout (the wrapper's `networkTimeout` is 10 s, run 42583614640) and #111 on HTTP 504 from GitHub's
  release download (run 42583570631); recreated, #113 passed and #111 failed on the coupling too. The other three
  got Gradle and failed on the version coupling in #115. The `master` runs restored setup-gradle's cache and never
  downloaded it (#116). A wrapper bump (like #114) still misses this cache, and the retry step is all it has.
- Robolectric's downloaded `android-all` jars (`~/.m2/repository/org/robolectric`), one per SDK the tests run on:
  `targetSdk` and each SDK a test pins with `@Config(sdk = [N])`. The key is `robolectric-jars-<hash of
  gradle/libs.versions.toml>-<hash of the jar list>`, made by `.github/scripts/robolectric-jars.sh` (#94). **Restore
  Robolectric jars** takes the newest entry for this toml hash, and **Robolectric jars before the tests** prints what
  it restored. A test that needs a jar the entry lacks downloads it, **Robolectric jars after the tests** lists it, and
  **Save Robolectric jars** stores the new set under its own key; the next run restores it. When the two lists match,
  nothing was downloaded and the save step is skipped. A toml change (a Robolectric bump) starts this cache cold.

**Runtime** (#135, measured 2026-12-10). The sample is every full run (all four Gradle jobs ran) that succeeded on its
first attempt from #267's merge, 2026-12-01, to 2026-12-09: 38 runs. Wall time is from the run's `run_started_at` to its
`updated_at` (none of them queued), job time from `gh run view <id> --json jobs`. A run is **cold** when every Gradle
job's log says "Basic caching did not find an entry to restore" (setup-gradle's key changed), **warm** when none does.
A full run takes **about 5–8 minutes warm and 6½–8½ cold**; at the median a cold run is about 2 minutes slower. The jobs
run in parallel and the slowest sets the wall time: `release-build` in 32 of the 38 runs, `unit-tests` in the other six.
- **Warm**: **304–473 s**, median 365 s, over 29 runs (27 PR, 2 `master`). Jobs: `release-build` 250–441 s,
  `unit-tests` 219–345 s, `lint` 112–210 s, `debug-build` 81–179 s, `script-checks` 7–15 s, `decide` 4–12 s. Runs:
  - 2026-12-01: 46607366565 (`master`), 46620926260, 46621999357 (`master`), 46635297264, 46660809469;
  - 2026-12-02: 46826507615, 46827268217, 46857032060, 46860034780;
  - 2026-12-03: 47050788085, 47054281754, 47068434891, 47078650444, 47085538853, 47087127354, 47097911755,
    47098992497, 47123089077;
  - 2026-12-04: 47352591571;
  - 2026-12-07: 47769148724, 47807731753 (308 s), 47808924273, 47827082435, 47845385202, 47860940129;
  - 2026-12-08: 48008577048, 48082796637 (473 s);
  - 2026-12-09: 48310919522, 48323781421.
  The fastest is 47123089077 (304 s, 2026-12-03).
- **Cold**: **384–507 s**, median 478 s, over 9 runs (6 PR, 3 `master`). Jobs: `release-build` 365–490 s,
  `unit-tests` 291–464 s, `lint` 199–262 s, `debug-build` 172–251 s, `script-checks` 8–17 s, `decide` 5–8 s. All
  restored the Robolectric jars from an older entry by a restore key. A `master` run's jobs also save the new caches.
  - 2026-12-01, Dependabot PRs: 46607566497 (482 s, the Gradle wrapper bump: it also downloaded the Gradle
    distribution) and 46607521194 (467 s, the Kotlin bump);
  - 2026-12-03, PR #282 (changed `app/build.gradle.kts`): 47047732562 (476 s) and its `master` run 47048812358 (384 s);
  - 2026-12-04, PR #299 (changed `app/build.gradle.kts` and the toml): 47373202912 (428 s), 47375011544 (478 s) and
    its `master` run 47376592879 (507 s);
  - 2026-12-08, PR #308 (changed `app/build.gradle.kts`): 48056470699 (481 s) and its `master` run 48057906594 (495 s).
- **Skipped** (the decision found nothing to gate): 12–25 s on `master`, e.g. 48326497935 (16 s, 2026-12-09).

`release-build` has grown since the split: its **Minified release build** step took 143 s in 46605179403 (2026-12-01)
and 203–266 s in 48008577048 and 48323781421 (2026-12-08 and 2026-12-09), and its **Release build checks** step 71 s
against 94–134 s. Why has not been investigated.

**History, superseded by the figures above.** The runs cited before 2026-11-23 were deleted that day, before the repo
went public; their IDs remain as records.
- 2026-10-12: about 2 minutes warm and 5 cold, before lint and the minified build.
- 2026-11-11 and 2026-11-12, one job running every step in series: 10–14 minutes warm (587–851 s over six runs, e.g.
  43191093845, 43189465936, 43051061277). The unit tests and coverage gate took 4–5½ minutes, lint 1½–2¼ and the
  minified release build 3½–6. The last cold runs, on 2026-11-10 before lint was added, took 685–854 s (42783746385,
  42785399324, 42785742119). Cold with lint was estimated at roughly 13–17 minutes and never measured in that layout.
  Run 45176725551 (2026-11-23, `master`, Gradle home not restored) took 12½ minutes.
- The split into parallel jobs (#267, 2026-12-01; wall time from the run's start to its end, warm caches): a full
  PR run took **660 s** before, as one job (run 46407111257, PR #262's head, the last full PR run before the split),
  and **350–401 s** after: run 46605179403 (PR #270's head `bdd37f0`, 401 s; `unit-tests` 361 s, `release-build`
  238 s, `lint` 125 s, `debug-build` 89 s, `script-checks` 9 s) and run 46604439301 (a manual run on a throwaway branch,
  350 s). Then `unit-tests` set the wall time. A skipped run took 13 s (46604444214). The issue's estimate of 9½
  minutes before was the sum of the steps; the 660 s includes each step's setup.

**Minutes per change** (#199, estimates from the figures above; a skipped run on `master` is the checkout, the Decide
step and the job's setup, under a minute; a wiki-only PR's run also sets up Gradle and compiles the tests for
`PublicSafeRepoTest`, `WikiReferencesTest` and `OldAppIdTest`, a few minutes, not yet measured):
- A PR: one full run per push to its branch (a newer push cancels the older run), plus a skipped run on `master` after
  the merge. Before #199 the `master` run was a second full run.
- A wiki-only PR: a wiki-checks-only run per push, plus one full run on `master` after the merge (nothing recorded its
  tree).
- A PR changing a cache key's inputs (a dependency bump): its runs, plus a full run on `master`, as before.

## Where the reports are

On the run's page (Actions → Tests → the run), under **Artifacts**, kept for 14 days:
- `coverage-report`: Kover HTML (`htmlDebug/index.html`) and XML. Uploaded on every run, including failed ones.
- `test-reports`: the Gradle test HTML report and the JUnit XML, from **unit-tests**. Uploaded only when that job fails.
- `lint-report`: lint's report (`lint-results-debug.html`, also `.txt`, `.xml`, `.sarif`), when **lint** fails.
- `wiki-test-reports`: the test reports of **wiki-checks**, when it fails.
Each upload has a name of its own: two jobs uploading under one name fail the second upload (#267).

With `gh`:
- `gh run list --limit 5`
- `gh run view <id> --log-failed`
- `gh run download <id> -n coverage-report`

## Reproduce a failure locally

Run the gate (root `CLAUDE.md`) with `JAVA_HOME` set to Android Studio's JBR (see [[build-and-run]]). It is JDK 25
since 2026-11-18 while CI uses 21; a failure that only CI shows can also come from that difference.

CI uses Linux and Temurin, while local builds use Windows and the JBR. A test that passes locally but fails only
in CI usually depends on the platform: path separators, line endings (`core.autocrlf` gives Windows checkouts
CRLF), the default time zone or locale, or timing in Robolectric/Compose tests. Read the `test-reports` artifact
for the failing assertion before changing the test.

It goes the other way too: a test that reads a checked-in file's text passes on CI and fails on Windows if the file
comes out with CRLF. `.gitattributes` pins LF for `*.sh` (bash breaks on CRLF) and for `.github/workflows/*.yml`,
whose text `ReleaseWorkflowTest` compares with `\n`-only strings. Until 2026-11-17 the workflows had no rule, and that
test failed only in the local gate, with *"line contents match, but line-break characters differ"* (#170). A new
test that reads a file's text needs the same rule for that file, or a test that normalises `\r\n`. After adding a rule,
delete the files and check them out again (`git checkout -- <path>`), since git doesn't rewrite a clean working copy.

## Choices and constraints

- **No emulator job.** Every test runs on the JVM via Robolectric ([[2026-10-12-tdd-and-coverage]]), except the
  minified build's smoke test, which runs by hand on a device ([[2026-11-05-r8-smoke-test-on-a-device]]). An emulator job would take several times this
  job's time. (Until 2026-11-23 the repo was private and Actions minutes were capped; they ran out in November 2026,
  #199. Public repos' minutes are free.) Add one only for a test that needs a real device (e.g. camera, #4), and
  run it only when that code changes.
- **Pull requests from forks wait for approval.** A workflow run on an outside contributor's PR starts only after a
  maintainer approves it (`approval_policy: all_external_contributors`, set 2026-11-23). Fork PRs get no secrets either way.
- **Pull requests into `master`, and pushes to it.** Every change lands through a PR
  ([[2026-11-09-pull-request-workflow]]), and the PR's green run is a merge gate. The run on `master` after a merge
  checks the rebased commits on the `master` they landed on, unless a green PR run already tested that same tree
  (#199, [[2026-11-23-ci-run-trims]]). Until 2026-11-09 work was pushed straight to `master`,
  and CI ran only after the push. The `pull_request` trigger was added that day for Dependabot's PRs (`2fb04af`).
- **`master` runs are never cancelled** (#119). Until 2026-11-10 every run shared the group `tests-<ref>` with
  `cancel-in-progress: true`, so a second merge cancelled the first merge's run on `master` (runs 41074550651 and
  41406854925), and that commit was never checked there. `cancel-in-progress: false` alone wouldn't do: a group holds
  one running and one pending run, and a newer run replaces the pending one, so a third quick merge would still
  cancel the second's run. Hence a unique group per non-PR run. The cost: overlapping `master` runs use more Actions
  minutes, and both may try to save the same cache key, which `actions/cache` only warns about.
- **Lint runs on CI, `lintDebug` only** (#126). Until 2026-11-11 CI ran no lint, and `./gradlew check` failed on
  `master` with a lint error nobody saw (`LocalContextGetResourceValueCall`, `DetailScreen.kt`). The step fails on
  errors only; the 23 warnings at the time (unused resources, newer dependency versions, …) don't. One variant:
  `lintRelease` and `lintSmoke` lint the same sources and reported the same single error, and each variant costs
  about a minute. It runs in a job of its own, beside the tests (#267; until then after them, so a test failure was
  reported first). It is also in the local gate ([[tdd]]). The cost: about a minute per run, and a dependency bump (AGP, androidx) can add
  an error-level check, so a Dependabot PR can turn red on lint and need a code fix before it merges.
- **The Robolectric cache is keyed on its jars** (#94). Until 2026-11-11 the key was the toml hash alone, and
  `actions/cache` saves nothing on a key hit, so a jar for a newly pinned SDK was cached only once the toml next
  changed; until then every run downloaded it (SDK 29's jar, #92, was cached only because that commit also changed the
  toml). Now the key follows the set of jars, with restore and save as separate steps. Saved only after green tests,
  so a jar cut short by a failing run is never stored; the next green run saves it. Restore takes the newest entry
  for the toml hash, not the largest, so a PR-scope entry can hide a newer one on `master` and the run downloads and
  saves again. No fallback to an older toml's entries, so jars of an old Robolectric version don't pile up. The cost:
  one entry (about 450 MB) per new set and scope, and a jar a test no longer pins stays in the set until the toml
  changes.
- **Basic Gradle caching** (`cache-provider: basic`). `setup-gradle` v6 defaults to a proprietary "enhanced"
  cache, which is a free preview for private repos with pricing announced for later. The basic provider is MIT and
  uses `actions/cache`.
- **`gradlew` is executable in git** (`git update-index --chmod=+x gradlew`). On Windows the bit isn't visible,
  but the Linux runner needs it.
- Action versions are pinned to major tags (`checkout@v7`, `setup-java@v6`, `setup-gradle@v6`, `cache@v6`,
  `cache/restore@v6`, `cache/save@v6`, `upload-artifact@v7`). Dependabot proposes new majors (below).

## Dependabot

`.github/dependabot.yml` opens update PRs once a month (weekly until #199), at most 5 open at a time for Gradle, and
doesn't rebase them on its own (`rebase-strategy: disabled`); `DependabotConfigTest` checks both, and that Kotlin and
KSP stay in one group:
- **Gradle** (`gradle/libs.versions.toml`). Kotlin, the serialization plugin and KSP come as one grouped PR, because
  their versions are coupled ([[build-and-run]] → Dependencies); all `androidx.*` libraries come as another. Hilt,
  AGP and the Gradle wrapper come one PR each, though a Kotlin minor needs a Hilt release that reads its metadata
  and new androidx releases can need a newer AGP and compileSdk; such a PR fails alone and waits (below).
  `kotlinx-coroutines-test` is ignored: it must match the coroutines version the app resolves transitively, which
  Dependabot can't see, so bump it by hand when that changes.
- **GitHub Actions** (the `uses:` versions in the workflows and in `.github/actions/gradle-setup`, whose folder is listed
  under `directories:`: Dependabot reads a local action only from its own folder, #267), all in one PR.

Each PR runs the Tests workflow. A Gradle bump changes setup-gradle's cache key and the toml part of the Robolectric one, so its run
starts cold (about 8 minutes, some 2 minutes more than a warm run at the median: Runtime, above); the Gradle distribution still comes from its own cache unless the wrapper itself is
bumped (Caches, above). Its `master` run after the merge runs in full too (it changed a cache key's inputs), which saves
the new caches.

Until #199 Dependabot rebased its open PRs by itself: on 2026-11-23 it force-pushed all five within minutes of a merge
to `master` (#197 at 12:44 after the 12:41 merge), and each push started a cold run. Now a PR stays as it was opened
until `/dependency-pr` merges it, and the command rebases only that PR (`BEHIND` → `@dependabot rebase`), so a batch of
five costs about two runs a PR (its first and the one after its rebase) rather than one per PR per merge. A month's
updates: roughly one Gradle batch and one Actions PR.

**Handling them** (decided 2026-11-09, [[2026-11-09-pull-request-workflow]]): the agent reviews and merges them with
`/dependency-pr [PR #n]` (`.claude/commands/dependency-pr.md`). Each PR ends up in one of these:
- **Merged** (rebase) when CI is green and the review finds no blocker or major. The review reads the release notes
  for changes that touch how LoyScan uses the library, checks the coupling rules in [[build-and-run]] →
  Dependencies, and greps the wiki for the old version. A page that names it is updated in a commit pushed onto the
  Dependabot branch before the merge.
- **Waiting** when the bump fails because it needs other bumps at the same time (Kotlin, Hilt, AGP, Gradle and
  compileSdk: #110, #111, #112 and #114 waited for #115, which landed their versions). It stays open with a comment
  naming the joint-upgrade issue. Once that upgrade lands, Dependabot closes a PR whose version is already reached on
  its next run (Dependabot's documented behaviour, not yet seen here).
- **Rebased** (`@dependabot rebase`) when CI failed before the build ran, e.g. on the Gradle download. Dependabot
  rebuilds the branch on the current `master`, so the run uses `master`'s workflow; a rerun from the Actions tab
  would reuse the old merge commit. If Dependabot ignores it, `@dependabot recreate` (rebuilds the branch from
  scratch, dropping any pushed commits): on 2026-11-09 a `rebase` on #111 and #113 started no update job in 3 hours,
  and `recreate` started one within minutes (the cause wasn't visible). On 2026-11-10 a `recreate` on #114 was
  ignored too. An accepted command gets a 👍 reaction from Dependabot and an update job within seconds; the ignored
  ones got neither, and no GitHub incident covered those times. So when a `recreate` is ignored as well,
  `/dependency-pr` rebases the branch onto `master` itself and force-pushes it (below).
- **Left for the user** when the review finds a breaking change that needs code, or the build fails for another
  reason. The fix goes through its own issue and PR. Dependabot labels its PRs
`dependencies`, a label outside the issue vocabulary in [[CLAUDE]]; it applies to PRs only.

**Rebasing a Dependabot branch ourselves** (2026-11-10). `/dependency-pr` may rebase a Dependabot branch onto
`master` and `git push --force-with-lease` it, in two cases: Dependabot ignored a `recreate` (above), or the PR
conflicts with `master`. The second comes from a wiki commit pushed onto the branch: GitHub's merge ignores the
`merge=union` driver for `wiki/_log.md` (`.gitattributes`), so a branch with a `_log` line conflicts as soon as
`master` adds one, and CI no longer runs on it (#114). Dependabot doesn't rebase a branch someone else pushed to, so
the command rebases it and finishes the PR in the same run, review included. Locally the union driver merges
`_log.md` without stopping but puts `master`'s new lines first, so the branch's newer line is moved back to the
top.
