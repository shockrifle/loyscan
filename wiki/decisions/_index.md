# Decisions

One page per architectural or design decision: `YYYY-MM-DD-<slug>.md` (date = when the decision landed).
Skeleton: Context / Options considered / Decision / **Why** / Consequences — see [[CLAUDE]]. Write one only when
the why isn't obvious from the diff. Commit messages are terse and, until 2026-11-09, there were no PRs, so label
inferred whys as inferred.

## Active

- [[2025-12-08-ksp-instead-of-kapt]] — KSP for Hilt + Room; KSP 2.3.x is versioned apart from Kotlin (corrected 2026-10-19)
- [[2025-12-08-hand-rolled-icons]] — own `ImageVector` icons after Material icons dropped out of the BOM
- [[2025-12-09-type-safe-navigation-directions]] — `@Serializable` routes + Directions objects
- [[2025-12-12-singleton-image-loader]] — one Hilt-provided Coil loader via an EntryPoint
- [[2025-12-12-brand-color-in-route]] — first-frame data goes in the route
- [[2026-10-09-card-number-rule-engine]] — own card-number rule engine; rules are JSON data
- [[2026-10-09-coverage-gate-kover]] — Kover line-coverage gate starting at the baseline, only ever raised
- [[2026-10-12-tdd-and-coverage]] — test-first by default, JVM-first, fakes over mocks, regression test before a fix (gate timing amended by [[2026-11-30-gate-the-head]])
- [[2026-10-12-data-model-v2]] — stores and cards with string ids; barcode content and display number derived; lists and rules as JSON
- [[2026-10-13-curated-store-catalogue]] — own curated store list (no logos, slug ids), synced into Room on every open; demo cards debug-only (removed in #55)
- [[2026-10-16-zxing-cpp-for-scanning]] — zxing-cpp 3.1.1 + CameraX for scanning: reads all DataBar, no Play Services; not ML Kit
- [[2026-10-21-gs1-scans-shown-as-hri]] — a GS1 scan no rule matches is shown as `(01)…(10)…`; other control characters as a space
- [[2026-10-21-gs1-mark-as-barcode-format]] — a GS1 Data Matrix or QR scan is stored as `GS1_DATA_MATRIX` / `GS1_QR_CODE`, not a flag; GS1 data falls back to GS1-128, then GS1 QR
- [[2026-10-22-custom-stores]] — "Other card" saves a custom store on its own screen, with the barcode format for its typed numbers (no longer asked since #187); the picker offers the 13 formats ZXing core writes as themselves, no GS1 or DataBar
- [[2026-10-22-store-suggestion-trigger]] — the card form offers other stores for a scan the picked store rejects, reads only by symbology, or has no rule for; exact format ranks first
- [[2026-10-28-datastore-for-user-preferences]] — user preferences (the card list's sort) in one DataStore Preferences file behind `UserPreferencesRepository`; unknown values read as the default
- [[2026-10-28-portrait-on-phones]] — on a phone every screen but the card is held in portrait; screens 600dp or wider rotate freely (#63)
- [[2026-10-30-frequently-added-stores]] — "frequently added" is a curated catalogue flag; the country is the SIM's, then the network's, then the locale's; added to schema v2 in place
- [[2026-11-03-share-in-standard-launch-mode]] — `MainActivity` is `standard`; a share that reaches an open LoyScan (`onNewIntent`) is passed on to a new task, so a chooser, `NEW_TASK` or `SINGLE_TOP` share doesn't replace an open card form (#83)
- [[2026-11-03-card-photos-as-private-files]] — card photos are files in `files/card_photos/`, named (not pathed) in the row, copied on pick; the repositories delete them on every write that drops them, the custom store's cascade included (#10)
- [[2026-11-03-card-photos-from-the-system-camera-app]] — "Take photo" opens the system camera app, not a CameraX screen of our own (#10)
- [[2026-11-04-card-photos-interactive-crop]] — a picked or taken photo is framed to the card's ratio in an interactive crop screen (pan/zoom, or keep the whole picture), staged so it survives process death (#10)
- [[2026-11-04-home-screen-widget]] — a Glance widget; it opens a card via an intent extra `MainActivity` reads (not a URI deep link); brand-colour tiles, no photo, in the first slice (#11)
- [[2026-11-05-no-cloud-backup-in-v1]] — cloud backup carries no app data; device-to-device transfer carries all of it; `allowBackup` stays `true` so D2D survives (#71; the cloud half amended by [[2026-12-16-opt-in-google-backup]])
- [[2026-11-05-r8-smoke-test-on-a-device]] — release runs R8; a debug-signed `smoke` copy is tested on a device by a UiAutomator test, run by hand (not CI); one app keep rule, for the enum route argument, pinned by `RouteKeepRulesTest` (#73)
- [[2026-11-05-room-schema-frozen-from-v2]] — v2 is the first released schema; every change is a version bump with a migration, no destructive fallback; pinned hashes and a v2-database open test enforce it (#12)
- [[2026-11-09-ui-language]] — English default UI with a Hungarian translation (informal register); tests stay in English
- [[2026-11-09-pull-request-workflow]] — every change lands through a PR, rebase-merged by the agent after review and green CI; a plan critic and the user's confirmation before code; Dependabot PRs reviewed and merged by `/dependency-pr` (#116)
- [[2026-11-09-adapted-third-party-skills]] — four of Matt Pocock's MIT skills (`diagnosing-bugs`, `writing-for-agents`, `grilling`, `retro`; later `to-tickets` and, with #74, `wizard`) copied into `.claude/skills/` and adapted; no plugin install, nothing from unlicensed `ai-utils`
- [[2026-11-12-no-bundled-store-logos]] — no bundled or fetched retailer logos (Play's IP policy asks for permission; 23 retailers checked, none practical); names and brand colours stay; a non-affiliation note in the app and Play listing before release (#109)
- [[2026-11-12-design-tokens-and-card-shape]] — a plain `Spacing` object shared with the widget, M3 default `Shapes`, one ID-1-proportional `CardShape` (6%) for every depiction of the card; a visual-only scanner viewfinder; card-ratio widget tiles in 1–2 columns, square corners on API 29–30 (#108)
- [[2026-11-13-user-supplied-store-logos]] — a store's logo is the user's own picture, a PNG with transparency in the card photos' directory named by the existing `logo` column; the catalogue sync never touches it (#151)
- [[2026-11-17-release-versioning]] — semver `loyscan.versionName` in `gradle.properties`; `versionCode = X*10000 + Y*100 + Z`, derived and checked by the build (#74)
- [[2026-11-17-release-signing-on-ci]] — Play App Signing; the upload key (PKCS12, one password) is read from Gradle properties or `LOYSCAN_UPLOAD_*` variables, never a repo file; half set up stops the build; CI signs on a tag (#74)
- [[2026-11-18-launcher-icon]] — launcher icon: two fanned cards, the front card's barcode a heart, on plum; chosen against 154 Play icons, away from Google Wallet's and the Hearts card games' look (#75)
- [[2026-11-20-barcode-type-per-card]] — a typed number's barcode type is saved on every card and chosen on the card form; another type than the rule's turns the rule off; custom-store forms stop asking (#187)
- [[2026-11-20-other-card-scan-first]] — "Other card": scan → new-store form with a logo slot, scan and duplicate-name suggestions → card form, each step replacing the last (#188)
- [[2026-11-23-public-repository]] — the repo goes public under GPL-3.0-or-later after a sweep; author email accepted, old Actions runs deleted (#200)
- [[2026-11-23-ci-run-trims]] — the Tests workflow's first step decides whether the run needs the gate; a wiki-only PR runs only the public-safe test, a merged PR's tested tree isn't re-run on `master`, Dependabot monthly (#199)
- [[2026-11-24-detail-header-band]] — the card screen's top bar and logo header become one brand-colour band, a 128dp logo or the initials between the buttons; no title (#210)
- [[2026-11-25-widget-tile-height-from-its-real-width]] — a widget tile's height comes from its real width (a sizer `ImageView` with `adjustViewBounds` in a layout of our own), not from the width of the layout the launcher picked; square below 120dp of tile width (#216); its shape rule and layout sizes amended by [[2026-12-16-widget-tile-shape-from-its-real-width]]
- [[2026-11-26-logo-treatments]] — how a store's logo is drawn on its brand colour (As is, Single colour, Recolour, pre-selected by a contrast check on a new logo, plus an Outline), stored on the store, applied to the decoded bitmap on every surface; Single colour's solid end follows the logo (#240)
- [[2026-11-26-unsaved-changes-on-back]] — Back from a changed form asks first; "changed" compares with an opening state derived from the route and the repository, not saved; Discard deletes the form's own picks (#209)
- [[2026-11-30-gate-the-head]] — the full gate runs locally once per PR, before its first push; CI gates the head on every push; each commit runs its own tests (#262)
- [[2026-12-01-no-parallel-test-forks]] — the JVM tests stay in one JVM: 2, 3 and 6 forks were no faster on the dev machine (about 225 s); why 2 and 3 weren't is unexplained (#264)
- [[2026-12-01-faster-widget-render-test]] — `CardWidgetRenderTest` shows the switch points and a 30dp grid instead of every 5th dp, through the platform's collection adapter, on the default SDK: about 69 s → 16 s of a suite run (#265)
- [[2026-12-01-gradle-caches]] — Gradle's configuration cache on, its build cache off: the build cache slowed the edited-test loop and would skip Room's schema export and cached tests (#266)
- [[2026-12-01-parallel-ci-jobs]] — CI's checks run as parallel jobs after a `decide` job; the required `test` job needs them all and records the tree; only `unit-tests` saves the Gradle cache (#267)
- [[2026-12-03-landscape-card-band]] — on a phone in landscape the card screen's band is one slim 48dp row with a 40dp logo, so the barcode and number fit (#234)
- [[2026-12-03-linear-barcode-width-limit]] — a 1D barcode wider than 592 modules (one pixel a module on a small phone's card screen) counts as one its format can't hold, so the encoder falls back to Code 128, then QR (#285)
- [[2026-12-03-card-backup-archive]] — a backup is one zip (versioned `cards.json` + photo and logo files, lossless, no preferences, unencrypted); import skips ids already here, a logo only where none, an unknown catalogue store → a custom store; all or nothing (#19)
- [[2026-12-03-assess-issue-readiness-on-pick]] — `/next-task` runs `/refine` on the issue it picks: an assessor subagent finds open decisions, the user settles them before planning; no readiness label (#289)
- [[2026-12-04-app-lock]] — the app lock locks on a fresh start and after a time away the user picks (never on a rotation), with the app not composed while locked; widget unchanged; it accepts a weak biometric or the screen lock (`BIOMETRIC_WEAK | DEVICE_CREDENTIAL`); a phone that can't authenticate opens LoyScan unlocked; while it is on (and the phone can authenticate) `FLAG_SECURE` hides LoyScan in recents and blocks screenshots; stable `androidx.biometric` 1.1.0, so `MainActivity` is a `FragmentActivity` (#20)
- [[2026-12-07-remove-logo-background]] — Remove background saves the cut as a new logo file (Undo until the screen is left), not a draw-time column; the edge is the box around the non-clear pixels, any logo is cut (the "already transparent" rule dropped in slice 2); a tolerance slider ΔE 0–40 from 10 with a one-ring soft edge (#252)
- [[2026-12-08-play-app-content]] — Play's App content answers: no user data collected or shared (nothing leaves the phone through LoyScan), target audience 13 and over, category Tools, a content rating with every question "no"; written in `play/app-content.md`, each answer citing the privacy policy's bullets (#75)
- [[2026-12-16-widget-tile-shape-from-its-real-width]] — a widget tile's shape comes from its real width too: two stacked sizers make it square up to 120dp, then 120dp tall, then card-shaped from about 190dp; the layouts (110, 240dp) pick only the columns (#236)
- [[2026-12-16-opt-in-google-backup]] — Android's Auto Backup behind our own agent: off until the user opts in, the cards first under 25 MB, the copy replaced after turning it off (#24)
- [[2026-12-18-debug-installs-beside-release]] — debug is `app.bdaniel.loyscan.debug`, "LoyScan Debug", a teal icon and `X.Y.Z-debug`, so it installs beside the release; smoke keeps `.smoke`, release the plain ID; name and icon through manifest placeholders, so the tests keep the shipped ones (#322)
- [[2026-12-18-app-id-from-our-own-domain]] — the app ID, namespace and packages are `app.bdaniel.loyscan`, from the project's own domain, before the first Play upload makes the ID permanent; `OldAppIdTest` keeps the old one out (#323)
- [[2026-12-19-text-field-state-in-the-viewmodel]] — a text field's text is a `MutableState` in its ViewModel, written through to its `SavedStateHandle` key, whose flow drives the rest; not `saveable`, `snapshotFlow` or `TextFieldState` (#60: the searches, the store name, the card's label, note and number)
- [[2026-12-19-wallet-pass-import]] — a Wallet pass's barcode opens the store picker as a scan, as a shared picture does; any pass type, the first known barcode, `messageEncoding` ignored; no signature check, 10 MiB / 1 MiB caps; `.pkpass` and `.pkpasses` bundles (told by content, read once, 20 passes) (#22)
- [[2026-12-20-launcher-shortcuts]] — launcher shortcuts for the 3 most-used cards (used at least once, ties by name), label else store, brand colour and initials; followed while a LoyScan activity is started; a trampoline hands the tap on as a widget tap; kept while locked, no setting (#23)
- [[2026-12-20-widget-picker-preview]] — the widget picker's preview: two made-up tiles in one column, drawn by hand after the widget; a vector before Android 12
- [[2026-12-24-shared-card-link]] — a shared card is a `https://bdaniel.app/loyscan/add#…` link, the card versioned JSON in base64url in its fragment, its store with name, colour and rule; strict, capped and id-checked on reading (#25)
- [[2026-12-28-share-task-listed-while-unfinished]] — a share's task is in Recents only while its flow is unfinished: out once its card is saved or Back reaches the list, in again for "Add another" or an edit (#85); a closed one is never listed (#354)
- [[2026-12-30-restricted-backup-mode-stays]] — the widget's updater starts with a LoyScan screen or the widget, not the process, so a backup in the full app's process leaves the database alone (#319); its manifest property went with #367
- [[2027-01-01-restore-beside-the-database-in-use]] — a restored database waits in a folder of its own and takes the old one's place on LoyScan's next start, so a widget that opens the database during a restore costs nothing; the restricted backup mode is gone from the manifest (#367)
- [[2027-01-01-follow-up-filing-bar]] — a find becomes an issue only if it can lose data, break a main flow or block a release; a bug fix sweeps its pattern; device checks are one list per release

## Superseded

- [[2025-12-09-seed-db-from-sql-asset]] — demo data from a `.sql` asset in `Callback.onCreate`; superseded by
  [[2026-10-13-curated-store-catalogue]]
- [[2026-11-03-share-into-the-sharing-apps-task]] — `MainActivity` was `singleTop` so a share could reach an open LoyScan; on a device chooser shares never did, and a `NEW_TASK` share dropped an open form (#77, #84); superseded by [[2026-11-03-share-in-standard-launch-mode]]
