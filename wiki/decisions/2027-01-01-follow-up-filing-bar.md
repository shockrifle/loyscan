# Follow-ups need to meet a bar, a bug fix sweeps its class, and device checks are one list

**Status:** Active · **Date:** 2027-01-01

Three rules keep a finished issue from leaving new ones behind. They live in [[CLAUDE]] ("GitHub Issues vs this wiki",
the filing bar), [[tdd]] ("Sweep the class") and [[device-checks]]; the commands point there.

## Context

On 2027-01-01 the backlog was counted, each issue's origin assigned by hand from its text, comments and dates, so the
numbers are approximate. Of the 182 issues filed after the first 30, about 125 were follow-ups of another issue, and
about 40 of those were follow-ups of a follow-up. They took 59 of 142 merged PRs. Three causes:

- **No bar.** The review reported every "true but out-of-scope" problem and `/next-task` offered each as an issue. #229
  calls itself "chasing perfection".
- **One instance at a time.** #64, #65, #66, #68 and #69 are one pattern, a screen acting after the user has left it,
  found screen by screen in two days. Waits in tests went the same way: #56, #59, #62, #118, #123, #217.
- **A ticket per device check.** About 15 follow-ups were labelled `needs-field-check`, which `/next-task` skips.

## Options considered

- **Keep filing everything and prune now and then.** Nothing is forgotten, but every item costs a triage, and a filed
  issue tends to get done because it is there.
- **File nothing from a review.** Loses real finds: #95 (photos lost) and #99 (a duplicate card) came from reviews.
- **A bar on consequences** (chosen): data, a main flow, or the release.
- Device checks: one issue per release, or **a wiki page run at each release** (chosen). An entry lands in the PR that
  needs it, with no issue to create, and a check that can break again stays for the next release.

## Decision

The user chose the three rules on 2027-01-01. Ranking issues without a milestone below `Later`, and closing old
follow-ups, were proposed with them and not taken up.

## Why

The bar asks what happens if nobody fixes it, which a reviewer can answer from the code, unlike "is it important". Writing
the rest down in the PR keeps the finding searchable without putting it in a queue. A sweep costs one search while the cause is
fresh; finding the next instance later costs an issue, a plan, a review and a merge.

## Consequences

- Some true, minor defects stay in the app, recorded only in a merged PR.
- Bug-fix PRs get larger, and the reviewer repeats the sweep's search.
- An issue can close with its device check still to run; the release waits for it, or the owner lets it go.
- Issues filed before this date keep their place. #80, #104 and #347 are linked from [[device-checks]] and still open.
