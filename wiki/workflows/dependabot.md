# Dependabot's update PRs

Dependabot opens grouped update PRs once a month, and the agent reviews and merges them with `/dependency-pr [PR #n]`
(`.claude/commands/dependency-pr.md`). This page says how the PRs are grouped, what becomes of each, and why the command
sometimes rebases a branch itself. Which versions must move together: [[dependency-versions]].

## What it opens

`.github/dependabot.yml` opens update PRs once a month (weekly until #199), at most 5 open at a time for Gradle, and
doesn't rebase them on its own (`rebase-strategy: disabled`); `DependabotConfigTest` checks both, and that Kotlin and
KSP stay in one group:
- **Gradle** (`gradle/libs.versions.toml`). Kotlin, the serialization plugin and KSP come as one grouped PR, because
  their versions are coupled ([[dependency-versions]]); all `androidx.*` libraries come as another. Hilt,
  AGP and the Gradle wrapper come one PR each, though a Kotlin minor needs a Hilt release that reads its metadata
  and new androidx releases can need a newer AGP and compileSdk; such a PR fails alone and waits (below).
  `kotlinx-coroutines-test` is ignored: it must match the coroutines version the app resolves transitively, which
  Dependabot can't see, so bump it by hand when that changes.
- **GitHub Actions** (the `uses:` versions in the workflows and in `.github/actions/gradle-setup`, whose folder is listed
  under `directories:`: Dependabot reads a local action only from its own folder, #267), all in one PR.

Each PR runs the Tests workflow. A Gradle bump changes setup-gradle's cache key and the toml part of the Robolectric
one, so its run starts cold ([[ci-runtime]]); the Gradle distribution still comes from its own cache unless the wrapper
itself is bumped ([[ci]] → Caches). Its `master` run after the merge runs in full too (it changed a cache key's inputs),
which saves the new caches.

Until #199 Dependabot rebased its open PRs by itself: on 2026-11-23 it force-pushed all five within minutes of a merge
to `master` (#197 at 12:44 after the 12:41 merge), and each push started a cold run. Now a PR stays as it was opened
until `/dependency-pr` merges it, and the command rebases only that PR (`BEHIND` → `@dependabot rebase`), so a batch of
five costs about two runs a PR (its first and the one after its rebase) rather than one per PR per merge. A month's
updates: roughly one Gradle batch and one Actions PR.

## Handling them

Decided 2026-11-09 ([[2026-11-09-pull-request-workflow]]): each PR ends up in one of these.
- **Merged** (rebase) when CI is green and the review finds no blocker or major. The review reads the release notes for
  changes that touch how LoyScan uses the library, checks the coupling rules in [[dependency-versions]], and greps the
  wiki for the old version. A page that names it is updated in a commit pushed onto the Dependabot branch before the
  merge.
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
  reason. The fix goes through its own issue and PR.

Dependabot labels its PRs `dependencies`, a label outside the issue vocabulary in [[CLAUDE]]; it applies to PRs only.

## Rebasing a Dependabot branch ourselves

Since 2026-11-10 `/dependency-pr` may rebase a Dependabot branch onto
`master` and `git push --force-with-lease` it, in two cases: Dependabot ignored a `recreate` (above), or the PR
conflicts with `master`. The second comes from a wiki commit pushed onto the branch: GitHub's merge ignores the
`merge=union` driver for `wiki/_log.md` (`.gitattributes`), so a branch with a `_log` line conflicts as soon as
`master` adds one, and CI no longer runs on it (#114). Dependabot doesn't rebase a branch someone else pushed to, so
the command rebases it and finishes the PR in the same run, review included. Locally the union driver merges
`_log.md` without stopping but puts `master`'s new lines first, so the branch's newer line is moved back to the
top.
