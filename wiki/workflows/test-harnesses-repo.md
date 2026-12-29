# Test harnesses: the repo, the build and the release

How the tests that read the repo's own files, the CI and release scripts, and the device smoke test work, and what
each can't see. The table that picks a harness is in [[tdd]] → Which test for which layer; this page is its detail. A
JUnit test that reads a file outside its own sources declares it as an input of the test task
(`app/build.gradle.kts`), or an edited file doesn't rerun it. The rules take text, so each is tested on a literal
snippet before the real files.

## R8 keep rules the app needs

Plain JUnit that reads `proguard-rules.pro` (a declared test input) and checks it against the code. For example, every
enum argument of a `@Serializable` route in `Navigation.kt` (found by regex, its descriptor read with
`serializer(Class)`) needs a `-keepnames enum` rule ([[2026-11-05-r8-smoke-test-on-a-device]], #73).

## String resources (`res/values*/strings.xml`)

Plain JUnit that reads the default and Hungarian `strings.xml` from the module directory and compares them: every
translatable string and plural translated, same format arguments, Hungarian plurals with `one` and `other`. The
comparison (`testing/StringResources.kt`, `translationProblems`) takes the XML text, so each rule is tested on a
literal snippet before the real files are checked ([[add-a-string]], #72).

## Rules the tests themselves follow

Plain JUnit that reads the test sources (`src/test/java`, compiled inputs of the task already) and fails on a rule a
test breaks, naming `File:line`. Every `waitUntil*` call (`waitUntil`, `waitUntilAtLeastOneExists`, …) passes
`WAIT_TIMEOUT_MS`: their 1 s default timed out on CI (#56), and a wait left on it is the next flaky test (#59). The
check (`testing/Waits.kt`, `waitsOnTheDefaultTimeout`) takes a file's text and blanks its comments, strings and
imports first, so each case is tested on a literal snippet before the tree is checked, and the snippets in the test's
own strings don't count.

## Rules the app's sources follow

The same, over `src/main/java` (a declared input of the test task in `app/build.gradle.kts`, so an edited source
reruns it). Outside `ui/theme/`, a screen uses `Spacing`, `MaterialTheme.shapes` or `CardShape`, not a non-zero `.dp`
literal (unless it is a named constant, `val UPPER_CASE = 3.dp`) or a `RoundedCornerShape` ([[design-system]], #108).
The comment and string blanker is shared (`testing/SourceText.kt`).

## The release workflow's rules (`.github/workflows/release.yml`)

Plain JUnit that reads the workflow and `release-bundle.sh` (declared test inputs) line by line: every line naming
`secrets.` is an `env:` entry, no line echoes, traces (`set -x`) or runs Gradle with `--info`/`-d`, the trigger is a
`v*` tag and the tag must be on `master`, every `gh release` call makes a draft, and the release-signing wizard
(`scripts/release-signing-setup.sh`) sets exactly the secrets the workflow reads (`GITHUB_TOKEN` aside). Nothing else
can test it before the first real tag: a PR has no secrets (#74).

## The Tests workflow's wiring (`.github/workflows/tests.yml`)

Plain JUnit over the workflow's text (tracked, so a declared input through `PublicSafeRepoTest`'s file tree). No YAML
parser is on the classpath: `testing/Workflows.kt` reads the jobs, each job's `needs:` (both forms), `outputs:` and
`if:`, and splits a job into steps on `      - `, tested on a snippet first. Checks the triggers, the `decide` job
first with the `ci-gate.sh` step after the checkout, every checking job needing it with its own output as its `if:`
(`run`; `wiki` for the job running `PublicSafeRepoTest`, `WikiReferencesTest` and `OldAppIdTest`), `steps.gate` read
only in `decide`, and the required `test` job needing every other job, failing first on a failed or cancelled one, and
recording the tree ([[2026-11-23-ci-run-trims]], #199, #267); the shared setup action in every Gradle job, unique
artifact names, the **Debug build** and the **Room schemas unchanged by the build** check after it (#262).
`DependabotConfigTest` the same way over `.github/dependabot.yml`: monthly, no automatic rebases, Kotlin and KSP in
one group.

## What a CI script decides (`.github/scripts/ci-gate.sh`)

A shell script makes a throwaway git repo per case (the base as `HEAD^1`, the case's edits, deletions or renames as
`HEAD`), runs the script with the event in its environment and reads the `$GITHUB_OUTPUT` file it writes: that file is
the seam the workflow reads. The API is a fake `gh` first on the `PATH`, answering from JSON files shaped as GitHub's
real answers (copied on 2026-11-23) and logging its calls; the push cases need `jq`, so they fail on CI without it and
are skipped elsewhere. CI runs it ("CI gate checks"); locally in Git Bash, outside the gate (#199).

## What git keeps out of the repo

Plain JUnit that runs `git check-ignore --verbose --no-index` from the repo root on made-up paths (a keystore,
`keystore.properties`, a service-account key, an AAB, `mapping.txt`) and checks each is ignored by a rule in a
`.gitignore`: a rule in the clone's own `.git/info/exclude` doesn't count, since a fresh clone lacks it, nor does a
`!` exception (#352; the reading of git's answer is tested on literal lines first), with the project's own files as
the control that must not be. It asks git, so it tests what `git add` would do, not the text of `.gitignore` (a
declared test input). Needs `git` on the `PATH` (#74).

## How the build runs the tests (`app/build.gradle.kts`)

Plain JUnit over the build script's text, read with CRLF turned into LF and `//` comments removed, so a commented-out
setting doesn't pass; the block is found by its opening and its matching brace. Weaker than running Gradle (a setting
another block overrides would still pass), chosen over a CI script that runs a probe failing test because that costs
every PR run about 40 s; the settings' output was checked by hand on such a probe (#262). It checks that the failure
listener is registered and joins the message's lines, not the line it prints: that was checked by hand on throwaway
failing tests, see [[tdd]] → Running and reading coverage (#280). The helpers are tested on snippets first.

## Gradle's settings (`gradle.properties`)

Plain JUnit over `gradle.properties`, loaded as `java.util.Properties` the way Gradle reads it, so a repeated key's
last value wins and a commented-out one doesn't count; tested on a snippet first. Checks the configuration cache is on
and the build cache isn't (#266). Like `TestLoggingTest`, it reads the text, not what Gradle does; what Gradle does
was checked by hand ([[2026-12-01-gradle-caches]]).

## What the repo publishes (#200)

- Plain JUnit over the files `git ls-files` lists (run from the repo root; a filtered tree of the whole repo is a
  declared input of the test task, so an edited wiki page reruns it). The rules (`testing/PublicSafe.kt`:
  `publicSafeProblems`, `licenceProblems`) take text, so each is tested on a snippet first; the snippets are built
  from parts (`"C:" + BACKSLASH + "Users"…`) so the test's own source holds no match. Binary files (a NUL byte) are
  skipped. The `LICENSE` text is compared by SHA-256 with gnu.org's, after CRLF → LF
  ([[2026-11-23-public-repository]]).
- `OldAppIdTest` reads the same list (`testing/TrackedFiles.kt`) for the app's old ID in every path and text, outside
  the two pages allowed to name it; its rule (`testing/OldAppId.kt`, `oldAppIdProblems`) is tested on snippets first,
  and a check that both allowed pages are tracked keeps the list from going stale
  ([[2026-12-18-app-id-from-our-own-domain]], #323).

## What the wiki names in the code (#222)

Plain JUnit over the wiki pages `git ls-files` lists (not `_log.md` or `assets/`), through the same declared repo tree
as `PublicSafeRepoTest`. The extractors (`testing/WikiReferences.kt`: `lineCitations`, `repoPaths`, `testMembers`)
take text, so each is tested on a snippet first (a file with a line or a range is a line citation, a time, a SHA or a
host's port isn't; a path inside `~/.gradle/…`, a `<version>` placeholder, a name prefix and a build output aren't
paths). No page may cite a line number, each repo path a page names must be a tracked file or folder, each
`` `<Name>Test.member` `` declared in that test class; the files the wiki names as removed are a literal list in the
test. A check that the page list holds `wiki/CLAUDE.md` keeps the rules from passing on nothing. A wiki-only PR runs
it on CI ([[ci]]).

## Play's texts (`play/`): the listing, the privacy policy, App content

- Plain JUnit that reads each locale's three files (a declared test input, as is `stores.json`), with the locales as a
  literal list so a missing one fails. The rules (`testing/StoreListing.kt`, `listingProblems`) take the texts as
  strings, so each is tested on a literal snippet first: Play's limits in code points (a 30-letter accented Hungarian
  title passes), the app's own `about_not_affiliated` read by name from `strings.xml` (`stringValue`), no contact
  details, no catalogue retailer's name or alias. Expected limits and snippets are written by hand, never computed
  ([[google-play]], #75).
- The features the listing claims are `LISTING_CLAIMS`: each claim's English text with its tests as function
  references (`CardListScreenTest::class.tests(CardListScreenTest::aTile_isInItsStoresColour)`), so a deleted test
  fails to compile; the test checks every bullet has a claim and every named test is in [[google-play]]'s table, a
  declared test input (#178).
- The privacy policy (`play/privacy-policy/`) the same way: its bullets are `POLICY_CLAIMS`, its other lines are
  written out in the test, its headings per language, its bullets per heading equal across languages
  (`testing/PrivacyPolicy.kt`), and `personalDetails` (shared with the listing) finds no contact details; a claim
  about where data lives is backed by a module test of the path
  (`DatabaseModuleTest.theDatabase_isKeptInTheAppsPrivateStorage`), and one about backup by the manifest's attributes,
  read from `src/main/AndroidManifest.xml`
  (`BackupRulesTest.theManifest_allowsBackup_andPointsAndroidAtBothRulesFiles`) (#75).
- Play's App content answers (`play/app-content.md`) the same way: each answer an `AppContentAnswer` citing policy
  bullets word for word, its tests those bullets' `POLICY_CLAIMS` tests (read from `PrivacyPolicyTest`'s companion,
  not retyped) plus its own, and the answers no test can back written out as `READ_BY_HAND` (`testing/AppContent.kt`,
  `answerProblems`); a permission the answers rest on is checked absent from the merged manifest
  (`AppPermissionsTest.theApp_doesNotDeclareTheAdvertisingId`), seen red once through a throwaway `src/debug` manifest
  that is never committed.

## The release build (version scheme, signing)

A shell script, `.github/scripts/check-release-build.sh`, not a JUnit test: what it checks is Gradle's own configuration
and output. CI runs it ("Release build checks", [[ci]]); locally it runs in Git Bash, outside the gate (about 5 minutes,
2026-11-17).
- **The version scheme**, through what Gradle resolves (`./gradlew -q :app:printVersion -Ployscan.versionName=…`), with
  hand-worked values (1.2.3 → 10203, 0.9.1 → 901) and names the build must reject (`1.0`, `v1.0.0`, `1.100.0`, …),
  matching the error text ([[2026-11-17-release-versioning]]).
- **The built release APK** as Android reads it (#322): `aapt2 dump badging` on `app-release-unsigned.apk` must show
  package `app.bdaniel.loyscan`, the label `LoyScan` and `gradle.properties`' version name
  ([[2026-12-18-debug-installs-beside-release]]). `aapt2` is the newest in the SDK's `build-tools`, found through
  `ANDROID_HOME`, `ANDROID_SDK_ROOT` or `local.properties`.
- **Signing**, with a throwaway PKCS12 key made in a temp directory: with the key alias missing, the build must stop and
  name only `LOYSCAN_UPLOAD_KEY_ALIAS`; with all three set, the AAB must be one `jarsigner -verify` accepts, signed by
  exactly that key (`keytool -printcert -jarfile`, SHA-256), and the password, a marker, must appear in neither log. The
  AAB and the log are the seam: what Play and a CI log reader see ([[2026-11-17-release-signing-on-ci]]).
- It builds the AAB through `.github/scripts/release-bundle.sh`, the script the Release workflow runs, and first checks
  that it refuses a tag that isn't the build's version.

## An interactive wizard (`scripts/`)

A shell script, `.github/scripts/check-release-wizard.sh`, runs the release-signing wizard with one piped answer per
prompt, `HOME` set to a temp folder and a `PATH` with no browser or `gh`, then checks the files it left and greps its
output for the password. CI runs it; locally in Git Bash, outside the gate (#74).
- A first run must make a key the password opens and write the three properties without printing the password.
- A keystore path inside the repo must be refused.
- A new keystore path must ask for a new password rather than keep the saved one (a rotation, [[leaked-signing-secret]]).
- A keystore path with an "é" must be written as `\u00E9`, read back by Java's `Properties.load` as the path, and kept by
  a re-run ([[2026-12-18-accented-keystore-path-not-found]]).

## The minified (R8) app, end to end

- The only instrumented test, in `app/src/androidTest/`. It runs on a device against the `smoke` build type (release's
  R8 config, debug-signed, `.smoke` id), by hand: `./gradlew connectedSmokeAndroidTest`. UiAutomator drives the app by
  visible text and content descriptions (`By.text`, `By.desc`, text fields by `EditText` class in screen order), never
  through the app's classes; a text the app has as a string resource is looked up by name through the app's resources
  (`getIdentifier`, `string(name)`), so the test passes on a phone in Hungarian (#72), and
  `res/raw/smoke_test_keep.xml` keeps those names through resource shrinking: R8 has renamed them, and Compose test
  APIs would need Compose internals R8 stripped.
- **Keep UiAutomator at 2.4 or later.** 2.3.0 read a stale accessibility cache and missed nodes that were on screen (#106,
  [[2026-11-05-r8-smoke-test-on-a-device]] → Consequences). If a node that is drawn isn't found, call
  `uiAutomation.clearCache()` (Android 14+) and look again: found now means the test's copy was stale, not the app's tree.
- The camera permission is granted through `uiAutomation`, so the scanner opens the camera, and the test stays on it
  for 3 s of frames.
- A barcode to decode is a picture the test draws with `Bitmap`/`Canvas` (it can't call the app's renamed ZXing),
  writes into the smoke app's `card_photos/` and shares through the app's own FileProvider URI, addressed to
  `ShareActivity` by component (`setComponent`): with two share targets in the app, a package-only share opens
  Android's resolver instead (#105, [[2026-12-18-smoke-share-hit-the-resolver]], #325).
- Its first test checks the smoke app's own ID, name and version name through the package manager (#323, #322). CI
  only compiles it ([[build-and-run]]).

## A build type's identity (ID, name, icon, version name)

The debug row on the JVM: Robolectric's package manager is built from debug's merged manifest with the placeholders
filled in, so `AppIdTest` reads `context.packageName`, `BuildConfig`, `applicationInfo.loadLabel` / an activity's
`loadLabel`, and draws `applicationInfo.icon`'s background layer. Release's row is checked on its APK by
`check-release-build.sh`, smoke's on a device by `MinifiedAppSmokeTest` (#322,
[[2026-12-18-debug-installs-beside-release]]).
