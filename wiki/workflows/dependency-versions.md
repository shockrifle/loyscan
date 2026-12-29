# Dependency versions that depend on each other

All versions live in `gradle/libs.versions.toml`. This page holds the constraints between them that have bitten before:
read it before bumping one. Dependabot's PRs, and what happens when a bump can't go alone: [[dependabot]].

## Kotlin, KSP, Hilt, AGP, Gradle and compileSdk

- **Kotlin `2.4.21`, KSP `2.3.13`.** KSP 2.3.x is versioned independently of Kotlin; `2.3.3` built with Kotlin
  2.2.21 and 2.3.21 alike. After a Kotlin bump, run the full build and bump KSP only if it fails
  ([[2025-12-08-ksp-instead-of-kapt]]). `2.3.13` came with Dependabot's Kotlin group in #115 and is what was tested
  with AGP 9's built-in Kotlin; `2.3.3` wasn't tried there. Kotlin is at least 2.3.20 because zxing-cpp 3.1.x is
  built on that stdlib ([[zxing-cpp]]).
- The `kotlinSerialization` plugin version is pinned to the Kotlin version (`2.4.21`). It's needed for the
  type-safe navigation routes.
- **Kotlin, Hilt, the Android Gradle plugin, Gradle and compileSdk move together.** Upgraded as one set in #115
  (2026-11-10): Kotlin 2.4.21, Hilt 2.60.1, AGP 9.5.1, Gradle 9.8.2 (9.9.0 since #114, which AGP 9.5.1 builds on; 9.9.1
  since PR #164), compileSdk 37 (targetSdk stays 36). Each failed alone on Dependabot's first PRs, 2026-11-09:
  - **A Kotlin minor needs a Hilt that knows it.** Kotlin 2.4.21 (PR #110) doesn't compile with Hilt 2.57.2:
    *"[Hilt] Provided Metadata instance has version 2.4.0, while maximum supported version is 2.3.0"*. Hilt's
    annotation processor reads Kotlin metadata.
  - **Hilt 2.60 needs AGP 9** (inferred). Hilt 2.60.1 alone (PR #112) fails to apply its Gradle plugin
    (`com.google.dagger.hilt.android`) with AGP 8.13.1 and Gradle 8.13; the log doesn't say why. It applies with
    AGP 9.5.1.
  - **AGP 8 runs on Gradle 9.5 at most.** Gradle 9.8.2 alone (PR #114) fails to apply AGP 8.13.1
    (`com.android.application`): AGP 8.x uses `org.gradle.api.problems.internal.InternalProblems`, a Gradle internal
    API removed in Gradle 9.6 (Gradle's upgrade guide, `upgrading_version_9.html#agp_8x_incompatible`).
  - **The androidx group needs AGP 9.1 and compileSdk 37.** Dependabot's androidx PR (#111): `hilt-navigation-compose`
    1.4.0, `navigation-compose` 2.10.2 and others fail `checkDebugAarMetadata`, requiring AGP 9.1.0 or newer and
    compileSdk 37 (AGP 8.13.1 recommends 36 at most). The AAR metadata check catches it, so CI does.

## What AGP 9 changed in this build

From #115:
- **Built-in Kotlin.** AGP 9 compiles Kotlin itself, and applying `org.jetbrains.kotlin.android` fails (*"Failed to
  apply plugin 'org.jetbrains.kotlin.android'"*), so that plugin is gone. The Compose compiler, serialization, KSP,
  Hilt and Kover plugins stay. The JVM target follows `compileOptions` (21): [[build-and-run]].
- **Unit tests only for `testBuildType`.** AGP 9 creates unit tests only for the tested build type, here `smoke`
  (the instrumented smoke test runs on the minified build), so `testDebugUnitTest` didn't exist.
  `android.onlyEnableUnitTestForTheTestedBuildType=false` in `gradle.properties` turns them on for every variant.
- **Compose Preview tasks need unit tests on every variant.** AGP 9 adds `generate<Variant>ComposePreviewRunfiles`.
  With the release and smoke unit tests disabled in `androidComponents.beforeVariants` (the setup before #115),
  creating those tasks failed (*"Compose Preview requires unit tests…"*), e.g. in `./gradlew tasks --all`. So the
  test tasks now exist on every variant, and the non-debug ones are switched off (`enabled = false`). A bare
  `./gradlew test` still compiles the release and smoke unit-test sources; the gate runs `testDebugUnitTest` only.

## Libraries

- Compose libraries come from the Compose BOM. The BOM bump in `d0d171a` removed the transitive Material
  icons — [[2025-12-08-hand-rolled-icons]].
- **`work-runtime` is pinned above what Glance would resolve** (2.7.1, whose R8 rule breaks the release widget, #331):
  [[2026-12-18-release-widget-input-merger]].
- **kotlinx-serialization-json 1.12 wrapped constructor exceptions; 1.13 reverted it.** In 1.12 an exception thrown in
  a `@Serializable` class's constructor while decoding (a `require` in an `init` block, as in `CardNumberRule` and the
  catalogue entries) arrived as the cause of a `JsonException`, a `SerializationException` (its 1.12.0 release notes,
  "Exceptions rework"; seen in #115). 1.13.0 rolled that back ("Exceptions rework rollback"), so the `require`'s
  `IllegalArgumentException` comes out as it is again (PR #163). Either way the parsers throw
  `IllegalArgumentException`s (`SerializationException` is one), so callers didn't change. Tests that tell a rule check
  from a JSON error look at `rootCause` ([[test-doubles]]), which works under both behaviours.
- `coroutinesTest` must match the `kotlinx-coroutines-core` version the app actually resolves (check with
  `./gradlew :app:dependencies --configuration debugRuntimeClasspath`); a newer one silently upgrades core.
- DataStore (`datastore`, [[2026-10-28-datastore-for-user-preferences]]) pulls `kotlinx-coroutines-core` 1.8.1, which
  resolves to the app's 1.9.0; recheck after a bump (still 1.9.0 with DataStore 1.3.0, #115).
- Robolectric on SDK 36 needs `--add-exports=java.base/jdk.internal.access=ALL-UNNAMED` on the test JVM
  (`app/build.gradle.kts`, `testOptions`). Without it every Robolectric test fails with *"Failed to interact with
  raw FileDescriptor internals"*. Seen with Robolectric 4.17 on JDK 21, 2026-10-09.
