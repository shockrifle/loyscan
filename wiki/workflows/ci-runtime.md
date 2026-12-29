# CI runtime

How long a Tests run takes, measured: **about 5–8 minutes for a full run with warm caches, 6½–8½ cold**, and under a
minute when there is nothing to gate. What the jobs do and what is cached: [[ci]].

**Latest look, 2026-12-29:** the 19 green PR runs from 2026-12-18 to 2026-12-29 whose push to `master` was then skipped
(so they changed no cache key's inputs) took 355–486 s, median 461 s, against the warm median of 365 s below. Wall
times only (`gh run list`'s `startedAt` to `updatedAt`); the jobs weren't compared, so which one grew isn't known. The
skipped runs on `master` in that time took 17–39 s.

**Measured 2026-12-10** (#135). The sample is every full run (all four Gradle jobs ran) that succeeded on its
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

## History, superseded by the figures above

The runs cited before 2026-11-23 were deleted that day, before the repo
went public; their IDs remain as records.
- 2026-10-12: about 2 minutes warm and 5 cold, before lint and the minified build.
- 2026-11-11 and 2026-11-12, one job running every step in series: 10–14 minutes warm (587–851 s over six runs, e.g.
  43191093845, 43189465936, 43051061277). The unit tests and coverage gate took 4–5½ minutes, lint 1½–2¼ and the
  minified release build 3½–6. The last cold runs, on 2026-11-10 before lint was added, took 685–854 s (42783746385,
  42785399324, 42785742119). Cold with lint was estimated at roughly 13–17 minutes and never measured in that layout.
  Run 45176725551 (2026-11-23, `master`, Gradle home not restored) took 12½ minutes.
- The split into parallel jobs (#267, 2026-12-01; wall time from the run's start to its end, warm caches): a full PR run
  took **660 s** before, as one job (run 46407111257, PR #262's head, the last full PR run before the split), and
  **350–401 s** after: run 46605179403 (PR #270, 401 s; `unit-tests` 361 s, `release-build` 238 s, `lint` 125 s,
  `debug-build` 89 s, `script-checks` 9 s) and run 46604439301 (a manual run on a throwaway branch, 350 s). Then
  `unit-tests` set the wall time. A skipped run took 13 s (46604444214). The issue's estimate of 9½ minutes before was
  the sum of the steps; the 660 s includes each step's setup.

## Runs per change

Full runs a change costs, since #199. A wiki-only PR's run sets up Gradle and compiles the tests for its three test
classes ([[ci]] → What runs): a few minutes, not measured.
- A PR: one full run per push to its branch (a newer push cancels the older run), plus a skipped run on `master` after
  the merge. Before #199 the `master` run was a second full run.
- A wiki-only PR: a wiki-checks-only run per push, plus one full run on `master` after the merge (nothing recorded its
  tree).
- A PR changing a cache key's inputs (a dependency bump): its runs, plus a full run on `master`, as before.
