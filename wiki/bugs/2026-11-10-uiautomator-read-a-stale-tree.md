# UiAutomator read a stale accessibility tree after a delete

**Fixed in:** `bec6a36` (UiAutomator 2.3.0 → 2.4.1; the cause was found later, in #106) · **Date:** 2026-11-10 ·
**Area:** [[2026-11-05-r8-smoke-test-on-a-device]], [[store-picker]], [[edit-store]]

## Symptom
After a card was deleted from its card screen, UiAutomator sometimes didn't find top-bar nodes on the next store picker
and Edit store screens: the title ("Choose store", "Edit store"), Back or Delete. They were drawn, and the rest of the
screen's nodes were found. Which ones were missing varied between runs; R8 made no difference.

## Root cause
The test read a stale copy. Android keeps a cache of the accessibility tree on the client's side, and UiAutomator 2.3.0
relied on it: each time nodes were missing, `UiAutomation.clearCache()` brought them back, so LoyScan's own tree held them.

Checked on 2026-12-29 on an Android 16 emulator, with a throwaway test that deleted a card and looked for those nodes on
both screens (`cffe39e` as a debug build, `d8c1820` as the smoke build):

| App | UiAutomator | Deletes followed by missing nodes |
|---|---|---|
| `cffe39e` (2026-11-05) | 2.3.0 | 3 of 6 |
| `cffe39e` | 2.4.1 | 0 of 6 |
| `d8c1820` (2026-12-29) | 2.3.0 | 5 of 9 |
| `d8c1820` | 2.4.1 | 0 of 22 |

**Not looked into:** why the cache goes stale after a delete. It may be the platform, or Compose or LoyScan not sending
the event that should refresh it.

## Fix
UiAutomator 2.4.0-alpha01 "reduced flakiness from accessibility node staleness on certain UIs by periodically
invalidating the accessibility cache" ([release notes](https://developer.android.com/jetpack/androidx/releases/test-uiautomator)).
That works around the staleness for the test only. The app didn't change.

**TalkBack** is an accessibility client with a cache of its own, so the fix says nothing about it. It was checked by hand
on 2026-12-29: Android 16 emulator, TalkBack 16.0, debug build of `d8c1820`. In three of three walks after a delete, swiping
reached Back and "Choose store" on the picker, and Back, "Edit store" and Delete on a custom store's Edit store. Those
walks are the only evidence that TalkBack is unaffected; how to repeat them: [[build-and-run]] → Device checks.

## Lessons
- A node that is drawn but not found: clear the client's cache and look again before blaming the app's tree.
- When an old build shows a bug and today's doesn't, compare the test's libraries too. Here the app looked fixed until
  today's app was run with the old UiAutomator.
- A report that TalkBack misses these nodes would reopen this: start with the event that should refresh the cache.
