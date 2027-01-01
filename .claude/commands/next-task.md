---
description: Pick the next GitHub issue, settle its open decisions, plan it with a plan critic, implement it test-first on a branch, get the PR reviewed by an independent Sonnet subagent, fix the findings, merge after green CI and update the issue
argument-hint: "[issue #n] [notes]"
---

Take the next LoyScan task from GitHub Issues all the way to a merged, reviewed pull request. Target / notes:
`$ARGUMENTS`

The loop is: **pick → refine (assessor, my decisions) → plan (critic, my confirmation) → implement on a branch → PR
→ independent review → fix with the reviewer → merge after green CI → update the issue.** Running this command authorizes, for this task only:
creating the branch, pushing it (including `--force-with-lease` after a rebase onto `master`), opening the PR and
keeping its body up to date, merging it when every gate in step 7 is green, and the issue comment at the end. Anything else that is
outward-facing (new issues, editing an issue's scope or labels, touching other PRs) needs my go-ahead. Why the flow
looks like this: `wiki/workflows/code-review.md`.

Stop and ask me (AskUserQuestion) when a decision is genuinely mine: product intent, a trade-off nothing in the
issue or wiki settles, a reviewer finding we disagree on. Otherwise keep going.

## 0. Preflight

- `git fetch origin`. You must be on `master`, the working tree clean, and `master` neither behind
  `origin/master` (`git pull --ff-only` if it is) nor ahead of it. Local commits on `master` or uncommitted
  changes → stop and ask: they would end up in this task's PR.
- Check the push run for `master`'s head (`gh run list --branch master --event push --commit $(git rev-parse HEAD)`);
  runs on `master` can overlap, so the newest run isn't always the head's. If that run is still going, use the
  latest finished push run. If it is red, that is the task (`wiki/workflows/ci.md`: a red `master` comes first).
  Tell me and work on it instead.

## 1. Pick the task

If an issue number was given, use it and skip to step 2.

Otherwise list open issues (`gh issue list --state open --limit 100 --json number,title,labels,milestone,body`)
and open PRs (`gh pr list --state open`), and rank the issues:

1. Milestone order: `v1 – extras`, then `v1 – release`, then no milestone, then `Later`. Skip issues labelled
   `needs-field-check` (they need a real card or a till test, not code) and issues an open PR already works on.
2. Dependencies: skip an issue whose body names another open issue it depends on / is blocked by / builds on,
   or that obviously needs another open issue first (e.g. a UI on a data model that doesn't exist yet). Check
   the code, not only the text.
3. Bugs and `hack` / `tech-debt` items that are cheap and unblock feature work rank up.
4. Size: prefer issues that fit one focused change. A large issue (e.g. one with sub-issues or many criteria)
   is fine if it can be done in a slice; propose the slice.

If one candidate is clearly best, say which and why in one line and continue. If two to four are close, offer
them with AskUserQuestion: the recommended one first, each with a one-line reason and rough size.

## 2. Understand and plan

- **Readiness.** Follow `.claude/skills/refine/SKILL.md` (`/refine`) for the issue: an assessor subagent checks it,
  and I settle its open decisions before you plan. Plan from the issue as it stands afterwards.
- `gh issue view <n>` and `gh issue view <n> --comments` (outside a terminal it prints only the comments). Read the
  root `CLAUDE.md`, `wiki/CLAUDE.md`, `wiki/architecture.md` (the
  worked example is the template for new features), `wiki/workflows/tdd.md`, and the wiki pages for the area
  (from `wiki/index.md`), including the Open items in `wiki/hacks/_index.md` and `wiki/tech-debt/_index.md`.
- List the acceptance criteria. A question that still comes up while planning is mine: ask me before writing code.
- Write the plan: each criterion → the test that proves it → **the seam that test goes through** (`wiki/workflows/tdd.md`,
  "Seams") → the files and layers that change → the wiki pages from the "When to update" checklist → how it
  splits into commits. For a bug, also the pattern behind it and every other place that has it
  (`wiki/workflows/tdd.md`, "Sweep the class"); if the cause is still unknown, the sweep follows once it is found, and
  places beyond the confirmed plan are shown to me before they are fixed.
- **Plan critic.** Spawn the `plan-critic` agent (Agent tool, `subagent_type: "plan-critic"`; its definition in
  `.claude/agents/plan-critic.md` sets the model and its read-only tools). Its prompt is the issue (title, body,
  comments) and the plan, verbatim, and nothing else. Once it reports, stop it (TaskStop with its agent ID): its report is
  its whole job, and a background task of its own would keep it running. Work through its findings: revise the
  plan for the ones that hold; for the ones you reject, keep a one-line reason.
- Show me the revised plan in a few lines, with the seam of every test, plus the critic's findings you rejected
  and why, and ask me to confirm it (AskUserQuestion). Implement only the plan I confirmed.

## 3. Implement test-first, on a branch

- `git switch -c <n>-<short-slug> origin/master` (e.g. `116-pull-request-workflow`).
- Follow `wiki/workflows/tdd.md`: for each criterion write the failing test, run it and see it fail for the right
  reason, then make it pass. Run Gradle as root `CLAUDE.md` says ("Running Gradle as an agent").
- Commit on the branch: one focused commit per logical change, the repo's message style, wiki updates and the
  `wiki/_log.md` line in the same commit as the code. Before each commit, run that commit's own test classes
  (`--tests`), plus `WikiReferencesTest`, `PublicSafeRepoTest` and `OldAppIdTest` when it touches the wiki: each commit compiles and
  its tests pass. The PR's head passes the full gate (`wiki/decisions/2026-11-30-gate-the-head.md`). The commit that
  completes the issue says `Fixes #<n>`; earlier ones and a partial slice say `Refs #<n>`.
- Once the last commit is in, before the first push: the gate (root `CLAUDE.md`) and `./gradlew assembleDebug` pass
  locally, once; raise the Kover `minBound` if coverage rose (in the commit it belongs to, or a commit of its own).
  Then `git status --porcelain` is empty: a build that rewrote or added a file under `app/schemas/` is a schema
  change without its version bump (`wiki/workflows/database-schema-changes.md`).

## 4. Open the PR

- `git push -u origin HEAD`, then `gh pr create --base master --title "<issue title>" --body-file -`. The body:
  `Fixes #<n>` (`Refs #<n>` for a slice), what changed in a few lines, each acceptance criterion with its
  test, and for a bug the sweep's result. What only a device can show is checked now on an emulator if it can show it;
  otherwise it goes on `wiki/workflows/device-checks.md` in this PR. Public-safe (`wiki/CLAUDE.md`), no
  design rationale beyond a link to the wiki.
- CI starts on the PR (`wiki/workflows/ci.md`). Let it run while the review goes on, and wait for it the way
  "Waiting on CI" below says.

**Waiting on CI** (this step, step 6 and step 7). The run for a commit is picked by its SHA: `gh run list --workflow
tests.yml --event pull_request --commit $(git rev-parse HEAD) --json databaseId,status,conclusion` (retry an empty
list: the run takes a few seconds to appear). Wait with `gh run watch <id> --exit-status > /dev/null` as a background
command (`run_in_background`), which notifies me when it exits, and keep working meanwhile. When it exits, read the
run itself (`gh run view <id> --json status,conclusion`): the watch can exit, even with 0, while the run is still
`in_progress` (it did on 2026-12-01). While `status` isn't `completed`, start the watch again; after three such exits,
stop and tell me. The result is the `conclusion`, not the watch's exit code: only `success` is green. A `cancelled` run
was usually replaced by a newer push: pick the run for the current head again. Don't poll it and don't
stream `gh pr checks --watch` into the conversation. A red run: `gh run view <id> --log-failed` shows the failing step.
**Before every push to the branch, stop the watch that is still running on it** (TaskStop with its task ID), then push
and watch the new head's run: the push cancels the old run, and a watch left on it wakes me for nothing. If the push
fails, watch the old run again.

## 5. Independent review (Sonnet subagent)

Spawn a reviewer with the Agent tool: `subagent_type: "general-purpose"`, `model: "sonnet"`, `effort: "high"`, not a
fork. It must not inherit my reasoning, so its prompt is only this, filled in:

> You are reviewing a change in this repository with fresh eyes. Read `.claude/commands/review-changes.md` and
> follow it exactly, with `$ARGUMENTS` = `issue #<n>`. Review the commits on the checked-out branch
> `<branch>` that are not on `master` (`origin/master..HEAD`); they are open as PR #<p>. Be candid: report real
> defects bluntly, don't soften them, and don't pad the list with nits. The wiki explains the project's rules and
> past decisions. A recorded decision is not proof that the code is right, so challenge it if the code shows it
> to be wrong. Return the full report as described in that file.

Don't add my plan, my rationale or my view of the code. Keep the agent ID: the reviewer is continued with
SendMessage below, so it keeps its context.

## 6. Fix the findings with the reviewer

Work through the report using the method in `.claude/commands/review-fix.md` steps 1–3 (verify every claim and
every proposed fix, give verdicts, plan the fixes), with these changes to its approval rules:

- **Valid / partly valid, fix is in scope:** fix it without waiting for me, test-first (a regression test that
  fails before the fix; if it passes before the fix, the claim was wrong, so treat it as disputed).
- **Invalid (I disagree):** send the reviewer my rebuttal with the evidence (`path:line`, wiki page, test) via
  SendMessage and ask it to concede or hold, with its reason. If it concedes, drop it. If it holds after one
  exchange, it is a **dispute**: ask me, with both positions side by side.
- **Unclear** (needs product intent) → ask me.
- **Out of scope** → apply the filing bar (`wiki/CLAUDE.md`, "GitHub Issues vs this wiki"): meets it → a follow-up for
  step 8; a small fix → fix it in this PR, test-first; the rest → a line with the reason under **Left as is** in the
  PR's body (`gh pr edit <p> --body-file -` replaces the whole body, so send the current one with the line added).
- A blocker I cannot fix inside this issue's scope → stop and ask me. Don't merge.

Commit the fixes as in step 3 (each fix commit runs its own tests; no full local gate) and push the branch; CI gates
the new head (step 4, "Waiting on CI"). Then send the reviewer the new commits (`git log` range) and
the claim → verdict → what changed table, and ask it to re-review **those fixes and the disputed points only**,
with the same candour. Repeat until it reports no blockers or majors, at most 3 rounds; after that, stop and show
me what is still open.

## 7. Merge

Gates, all required:
- the reviewer's last round has no blocker or major findings (or I accepted the ones that remain)
- the reviewer really ran on Sonnet at high effort
  (`python -I .claude/scripts/reviewer_model.py <agent id> --expect claude-sonnet- --effort high` exits 0; if
  not, stop and show me its output)
- the full gate and `./gradlew assembleDebug` passed locally before the first push (step 3), and the working tree
  is clean; no local rerun
- every commit follows the "Public-safe" rule in `wiki/CLAUDE.md`
- the branch is pushed, contains `origin/master`, and the Tests run for the PR's head SHA
  (`gh pr view <p> --json headRefOid`, equal to `git rev-parse HEAD`) finished green ("Waiting on CI", step 4)
- the coverage ratchet holds on that run. `gh run download <id> -n coverage-report -D <dir>`; the coverage is
  100 × covered / (covered + missed) of the last `LINE` counter in `<dir>/reportDebug.xml` (the report's total; the
  ones before it are per class and package):
  `grep -o '<counter type="LINE"[^>]*>' <dir>/reportDebug.xml | tail -1 | sed -E 's/.*missed="([0-9]+)" covered="([0-9]+)".*/\1 \2/' | awk '{p=100*$2/($1+$2); printf "%.4f (whole: %d)\n", p, p}'`
  (`%d` truncates; a rounding format would print 98.996 as 99). Compare its whole-number part with `minBound` in `app/build.gradle.kts`. Equal holds (98.28 against 98). Higher
  (99.4 against 98) → raise `minBound` to it (99) in a fix commit and wait for CI again (the reviewer may have seen CI
  pending and not checked). A run whose Decide step skipped the gate (a wiki-only PR) has no coverage report, and
  this gate doesn't apply

If `origin/master` moved after `git fetch origin`: `git rebase origin/master`, run the tests of the files the
rebase touched, push with `git push --force-with-lease`, wait for CI on the new head, and tell me. A red PR run:
investigate and report before adding fix commits.

Once every gate has passed, stop the reviewer (TaskStop with its agent ID): its rounds are over, and a background
task it started (a CI watch, a local gate) would keep it running after the merge. Then
`gh pr merge <p> --rebase --delete-branch`. Switch back: `git switch master`, `git pull --ff-only`, and
delete the local branch. The merge rewrites the commits, so their SHAs on `master` differ from the branch's.
Watch the CI run on `master` for the merged head, picked by its SHA, not the newest run (`gh run list --branch master
--event push --commit $(git rev-parse HEAD)`, then wait as in step 4, "Waiting on CI"; the run can take a few
seconds to appear, so retry an empty list). A run whose `Decide` step found a green PR run had tested the same tree skips the gate and is
green in under a minute (`wiki/workflows/ci.md`, "What runs"). If it fails, `master` is red: investigate and
report, don't pile on fixes without telling me.

## 8. Update the issue

- If the work is complete, `Fixes #<n>` closes the issue on merge; check it did (`gh issue view <n>`). If only a
  slice is done, the issue stays open.
- Comment on the issue (`gh issue comment <n> --body-file -`), public-safe and factual: the PR and the commit SHAs
  on `master`, each acceptance criterion with the test that covers it, the wiki pages added or changed (full
  `https://github.com/shockrifle/loyscan/blob/master/wiki/...` URLs), what the review changed in one or two lines,
  and for a slice, what is still open. No design rationale beyond a link to the wiki.
- Follow-ups that meet the filing bar: offer them with AskUserQuestion (multi-select; title, label and which part of
  the bar each meets) and create only the ones I pick, with the right label and a milestone. None is the usual result.

## 9. Report

Finish with: the issue and what was done, the PR and the commits on `master`, the plan critic's findings (taken /
rejected), the review rounds (findings fixed / rebutted and conceded / disputed and how I decided), the CI results
(PR and `master`), the issue's state, any follow-ups created, and what was left as is.
