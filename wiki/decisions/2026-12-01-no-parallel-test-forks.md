# The JVM tests run in one JVM: parallel forks didn't pay

**Status:** Active · **Date:** 2026-12-01 · **Issue:** #264 (closed as not planned)

`testDebugUnitTest` keeps Gradle's default of one test JVM (`maxParallelForks` unset). Running the classes in 2, 3
and 6 JVMs was measured on the dev machine on 2026-12-01 and was no faster than one.

## Context

The tests are the longest step of the gate: 225 s in CI's "Tests and coverage gate" step on 2026-11-30
([[2026-11-30-gate-the-head]]), about the same on the dev machine. #264 proposed forks of half the processors: 6 JVMs
on the dev machine (12 logical cores), 2 on CI's runner (4). Tests write only to JUnit temporary folders,
Robolectric's per-test app directories, or a file of their own class under `app/build/` (`StoreIconTest`,
`CardWidgetRenderTest`), so forks were safe on disk.

## Options considered

- **Forks of half the processors** (#264 as filed).
- **A fixed, smaller number of forks** (2 or 3).
- **One JVM** (chosen): Gradle's default.

## Measurements

CI's own test step (`./gradlew --continue testDebugUnitTest koverVerify koverHtmlReportDebug koverXmlReportDebug`,
tests forced to rerun), on the dev machine (6 physical cores, 12 logical), 2026-12-01. One to three runs per row, so a
difference under about 10 % is within the noise:

| Test JVMs | Wall time | Failing tests per run |
|---|---|---|
| 1 | 233 s, 207 s, 224 s | 0, 0, 3 |
| 2 | 228 s | 2 |
| 3 | 228 s | 2 |
| 6 | 208 s, 240 s | 1, 1 |

The one-JVM runs with no failure came first; the later runs followed each other with no pause. Kover counted the same
lines every time (83 missed, 4,559 covered), so coverage merges across JVMs. With 6 JVMs a class ran several times
slower than alone (`AppNavigationTest` about 132 s against about 25 s). CI was not measured with forks: its runner has
4 logical cores (*inferred:* 2 physical), so it would likely gain less than the dev machine, not more.

## Decision

No forks. To make the tests faster, make the slow classes cheaper (`CardWidgetRenderTest`, #265) or run CI's checks in
parallel jobs (#267).

## Why

*(inferred from the measurements; not profiled further)*
- No count of JVMs was measurably faster than one, so forks add load and a setting for no gain.
- At 6 JVMs the machine is oversubscribed: one test JVM already keeps about 2 cores busy (1.96 on average over 30 s,
  sampled during a one-JVM run), and every JVM starts its own Robolectric environments, one per SDK a test pins (32, 34
  and the target SDK; 34 only until #265, see below).
- **Why 2 and 3 JVMs weren't faster is not explained.** Two JVMs at about 2 cores each should fit in 6 physical
  cores. Candidates not checked: a few long classes setting the critical path, the Robolectric start-up per JVM, the
  test JVMs' default heap, or the machine heating up over back-to-back runs.

## Consequences

- Timing-sensitive tests failed under the sustained load of back-to-back runs, with one JVM as well as with forks, and
  the runs with more JVMs didn't fail more often: `CardWidgetContentTest` (Glance's `runGlanceAppWidgetUnitTest` gives a
  test 2 s by default; `WaitTimeoutsTest` covers only `waitUntil*` waits) and
  `ShareToLoyScanTest.aSharedPictureWithoutABarcode_saysSo_andTheNumberCanBeTypedForAPickedStore`. Not filed as of
  2026-12-01. Correction (2026-12-02): most likely the race fixed by #217, a tap on a store row
  before the picker's rows had loaded (inferred from the test's code; the failure message wasn't kept).
- #265 brought `CardWidgetRenderTest` from about 69 s to about 16 s of a suite run and dropped its SDK 34 sandbox
  (2026-12-01, [[2026-12-01-faster-widget-render-test]]); the table above is from before it.
- Revisit on a machine with more physical cores, or with a per-class time breakdown that explains the
  2-JVM row; repeat the table above with the same command, two runs or more per row.
