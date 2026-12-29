# A keystore path with an accent wasn't found by Gradle

**Fixed in:** a8729da, 3966e05 ([#322](https://github.com/shockrifle/loyscan/issues/322)) · **Date:** 2026-12-18 · **Area:** [[release]]

## Symptom

`./gradlew installRelease` on the owner's machine failed with *"Keystore file '…' not found for signing config
'upload'"*, the path's user folder garbled where it has an "á" (printed as `├â┬í`). It was the first locally signed
build since the release-signing wizard (#74) wrote `~/.gradle/gradle.properties`; CI passes the keystore in an
environment variable and was never affected.

## Root cause

Gradle reads `gradle.properties` as `java.util.Properties.load(InputStream)` does, in ISO-8859-1. The wizard
(`scripts/release-signing-setup.sh`, `write_property`) wrote the path as UTF-8, so the two bytes of "á" were read as
the two characters "Ã¡", a path that doesn't exist. (The console then printed that UTF-8 string through code page 437,
hence `├â┬í`.) The password was never at risk: the wizard already accepts only ASCII there.

## Fix

The wizard writes every value through `properties_encode`: a backslash as `\\`, every non-ASCII character as a
`\uXXXX` escape (a UTF-16 pair above U+FFFF), as Java's own `Properties.store` would, so the file is plain ASCII.
`_existing` reads values back through `properties_decode`, so a re-run offers the real path and recognises it as the
saved keystore. Both work on UTF-8 bytes in the C locale: Git Bash and Linux bash count characters in a UTF-8 locale
differently (UTF-16 units on Git Bash).

`.github/scripts/check-release-wizard.sh` runs the wizard with a keystore under a `José` folder and reads the
written file back with Java's `Properties.load` (a single-file Java program), which must return the path; a re-run
must keep the path and the saved password. A file written before the fix is mended by re-running the wizard and
pressing Enter at the path: its raw UTF-8 reads back unchanged and is written escaped.

## Lessons

- A `.properties` file that Java or Gradle reads is ISO-8859-1: anything that writes one writes non-ASCII as `\uXXXX`.
- A Windows user folder is often not ASCII; a path test with only ASCII folders doesn't cover the owner's machine.
