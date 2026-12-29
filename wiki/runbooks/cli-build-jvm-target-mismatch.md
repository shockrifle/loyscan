# CLI build fails: "Inconsistent JVM Target Compatibility"

**Status:** No longer applies since #115 (2026-11-10). AGP 9 compiles Kotlin itself and takes the JVM target from
`compileOptions`, so a terminal build on JDK 19 works ([[build-and-run]]). Kept for building commits before #115.

**Use when** `./gradlew …` from a terminal fails at `:app:compileDebugKotlin` with:

```
Inconsistent JVM-target compatibility detected for tasks 'compileDebugJavaWithJavac' (21) and 'compileDebugKotlin' (19).
```

while the same project builds fine in Android Studio. Found 2026-10-08.

## Cause

`app/build.gradle.kts` sets Java `sourceCompatibility/targetCompatibility = 21` but sets no Kotlin `jvmTarget` or
`jvmToolchain`. The `kotlinOptions { jvmTarget = "11" }` block was removed in `d0d171a`. Kotlin therefore targets
the JDK that runs Gradle. Android Studio runs Gradle on its bundled JBR 21 (`.idea/gradle.xml` →
`#GRADLE_LOCAL_JAVA_HOME`), so the two targets match there. A terminal uses `JAVA_HOME`/`PATH`; where
this was found that was JDK 19.0.1, so they didn't.

## Steps

```sh
# Git Bash: run Gradle on a JDK 21 (only 21 works before #115; Android Studio's bundled JDK may be newer)
export JAVA_HOME="<JDK 21 folder>"
./gradlew assembleDebug        # verified passing 2026-10-08
```

PowerShell: `$env:JAVA_HOME = "<JDK 21 folder>"; .\gradlew.bat assembleDebug`

## Permanent fix (not applied)

Add `kotlin { jvmToolchain(21) }` to `app/build.gradle.kts` (Gradle can auto-provision the JDK), or set
`org.gradle.java.home` in a machine-local `gradle.properties`. If applied, update this page and
[[build-and-run]].
