# Bugs (postmortems)

One postmortem per notable bug: `YYYY-MM-DD-<slug>.md` (date = when it was fixed). Skeleton: Symptom / Root
cause / Fix / Lessons — see [[CLAUDE]]. Only for surprising root causes or bug classes likely to recur; skip
anything the diff fully explains.

## Open (understood but not yet fixed)

_(none — suspected issues live in [[tech-debt/_index|tech-debt]] until confirmed)_

## Resolved

- [[2026-12-30-restore-beside-an-old-write-ahead-file]] — a restore over existing data could show no cards: Android doesn't clear an app that
  has its own backup agent, and the old write-ahead file was applied to the restored database (#319)
- [[2026-12-29-pinned-update-reordered-the-menu]] — after a card was pinned, the launcher shortcuts' menu could lose its
  order: an update gave each shortcut its place in the update's list as its rank; it keeps its rank now (#344)
- [[2026-12-18-release-widget-input-merger]] — a release widget kept its loading spinner: Glance's WorkManager 2.7.1
  kept its input merger but not the constructor under R8's full mode, so no worker ran; WorkManager 2.12.0 is declared directly (#331)
- [[2026-12-18-accented-keystore-path-not-found]] — the release-signing wizard wrote a keystore path with an "á" as
  UTF-8 into `gradle.properties`, which Gradle reads as ISO-8859-1; it writes `\uXXXX` escapes now (#322)
- [[2026-12-18-smoke-share-hit-the-resolver]] — the smoke test's share named only the package, so since the
  "Set as store logo" alias Android's resolver opened in front of it; the share names `ShareActivity` now (#325)
- [[2026-11-25-launcher-stacked-on-a-share-task]] — after a share left open, the launcher stacked a second LoyScan on
  the share's task and Back walked its flow; shares now run in `ShareActivity`, a task of their own (#189)
- [[2026-11-24-widget-tap-reused-the-open-card]] — a widget tap over another card's screen showed that card again:
  `launchSingleTop` kept its entry and view model and only updated the arguments (#213)
- [[2026-11-11-restored-form-saved-a-duplicate]] — a card form restored after its activity was destroyed mid-save
  could add the card a second time; the new card's id is now kept in the saved state from the start (#99)
- [[2026-11-10-uiautomator-read-a-stale-tree]] — after a delete, UiAutomator 2.3.0 missed drawn top-bar nodes: it read a
  stale accessibility cache, which 2.4 clears; TalkBack reached them when checked (#106)
- [[2026-10-28-save-navigates-after-back]] — a card save that ended after Back still opened the card, and leaving the
  form could cancel the write (#64)
- [[2026-10-19-zxing-cpp-3-0-databar]] — zxing-cpp 3.0.2 threw for every DataBar result; the scanner swallowed it
  per frame (#5)
- [[2026-10-09-missing-card-throws-from-room]] — a non-null single-row Room query threw for a missing card
  instead of emitting `null` (#30)
- [[2025-12-12-detail-color-flash-on-transition]] — async ViewModel state made the transition's first frames
  colorless (`45a33e1`)
