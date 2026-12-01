# The JVM tests run in one JVM: parallel forks didn't pay

**Status:** Active · **Date:** 2026-12-01 · **Issue:** #264 (closed without the change)

`testDebugUnitTest` keeps Gradle's default of one test JVM (`maxParallelForks` unset). Running the classes in several
JVMs was measured on 2026-12-01 and saved no time, and the extra load made timing-sensitive tests fail more often.

## Context

The tests are the longest step of the gate: about 225 s on CI and on the dev machine ([[ci]]). #264 proposed forks of
half the processors: 6 JVMs on the dev machine (12 logical cores), 2 on CI's runner (4). Tests write only to JUnit
temporary folders, Robolectric's per-test app directories, or a file of their own class under `app/build/`
(`StoreIconTest`, `CardWidgetRenderTest`), so forks were safe on disk.

## Measurements

CI's own test step (`./gradlew --continue testDebugUnitTest koverVerify koverHtmlReportDebug koverXmlReportDebug`,
tests forced to rerun), on the dev machine (6 physical cores, 12 logical), 2026-12-01:

| Test JVMs | Wall time |
|---|---|
| 1 | 233 s, 207 s, 224 s |
| 2 | 228 s |
| 3 | 228 s |
| 6 | 208 s, 240 s |

Kover counted the same lines every time (83 missed, 4,559 covered), so coverage merges across JVMs; that wasn't the
problem. With 6 JVMs a class ran several times slower than alone (`AppNavigationTest` about 132 s against about 25 s).

## Why it didn't pay

*(inferred from the measurements; not profiled further)*
- One test JVM already keeps about 2 cores busy (1.96 on average over 30 s, sampled during a one-JVM run), so a few
  JVMs fill the machine's 6 physical cores.
- Every JVM starts its own Robolectric environments, one per SDK a test pins (32, 34 and the target SDK), and pays that
  start-up again.

CI's runner has 4 logical cores, likely 2 physical, so it would gain even less.

## Consequences

- To make the tests faster, make the slow classes cheaper instead ([[tdd]]; `CardWidgetRenderTest`, #265), or run
  CI's checks in parallel jobs (#267).
- Timing-sensitive tests failed under the sustained load of back-to-back runs, also with one JVM:
  `CardWidgetContentTest` (Glance's `runGlanceAppWidgetUnitTest` gives a test 2 s by default; `WaitTimeoutsTest` covers
  only `waitUntil*` waits) and `ShareToLoyScanTest.aSharedPictureWithoutABarcode_saysSo_andTheNumberCanBeTypedForAPickedStore`.
  More JVMs make that load more likely. Not filed as of 2026-12-01.
- Revisit on a machine with more physical cores per JVM, or if the suite's Robolectric start-up shrinks; repeat the
  table above with the same command.
