# Workflows

How things get done in day-to-day development: build, run, change the schema, manage dependencies. Each page is
a procedure with real commands, plus the constraints that have bitten before.

- [[tdd]] — test-first loop, which test per layer, fixtures and fakes, reading coverage
- [[test-doubles]] — the fakes, Hilt test modules and wait/file/Back helpers in `testing/`, and their traps
- Test harnesses, per layer, with the traps: [[test-harnesses-data]], [[test-harnesses-ui]], [[test-harnesses-launcher]], [[test-harnesses-repo]]
- [[testing-seams]] — what each kind of untestable thing goes through in a test: the parameter or interface, and its fake
- [[build-and-run]] — Gradle commands, tests and logs
- [[dependency-versions]] — versions that must move together (Kotlin, KSP, Hilt, AGP, Gradle, compileSdk), and what AGP 9 changed
- [[database-schema-changes]] — bump the Room version, export the schema, update the raw-row mappers
- [[add-a-string]] — a UI string in English and Hungarian (`values/`, `values-hu/`), plurals, messages from a ViewModel
- [[add-a-catalogue-store]] — sourcing rules, entry format and test vector for a catalogue store
- [[test-backup-on-a-device]] — simulate a device-to-device transfer (or a cloud backup) of the smoke build on one phone with `bmgr`, and its traps
- [[ci]] — GitHub Actions: tests + coverage gate on every PR and on `master` (a wiki-only PR runs only the three tests that read the wiki; a tested tree isn't re-run on `master`), caches, where the reports are
- [[ci-runtime]] — how long a CI run takes, measured, and how many runs a change costs
- [[dependabot]] — how update PRs are grouped, and merged, held or rebased with `/dependency-pr`
- [[code-review]] — changes land through PRs: `/review-changes`, then `/review-fix`; `/next-task` runs issue → refine (assessor, grill) → plan critic → PR → independent review → merge end to end
- [[release]] — cut a release: bump `loyscan.versionName`, tag `vX.Y.Z` on `master`, the Release workflow signs the AAB onto a draft GitHub release, upload to Play by hand; where release files are kept (#74)
- [[device-checks]] — what only a device can show, run as one pass before each release; a PR adds its check here instead of filing an issue
- [[public-safe-sweep]] — check history, issues, PRs and Actions logs for secrets and personal details (`PublicSafeRepoTest` covers the tracked files)
- [[agent-skills]] — the project skills in `.claude/skills/` (`diagnosing-bugs`, `writing-for-agents`, `grilling`, `refine`, `retro`, `to-tickets`, `wizard`): what each is for, what was adapted, how to change one
