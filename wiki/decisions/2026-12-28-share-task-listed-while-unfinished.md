# A share's task is in Recents only while its flow is unfinished

**Status:** Active · **Date:** 2026-12-28 · **Commits:** see `git log --grep "#85"` · Amends
[[2026-11-03-share-in-standard-launch-mode]] (Consequences)

A share runs in a LoyScan task of its own ([[2026-11-25-launcher-stacked-on-a-share-task]], #189). That task is listed in
Recents while the user is in the middle of something in it, and left out once its card is saved or the user is back on
the card list. Before #85 every share left open stayed there until it was closed with Back.

## Context

Backing out of a share's task closes it. After a save the user is on the new card, inside the share's task, and switching
apps there left one more LoyScan entry in Recents per share. The launcher and the widget no longer reach such a task
(#189), so the entries were clutter, not a trap.

## Options considered

- **Exclude the task from the moment nothing in it is unfinished**, and list it again when something is (chosen).
- **Close the share right after the save**: leaves no task, but the user doesn't see the card and loses "Add another".
- **Remove the task when the user leaves it after the save**: `onStop` also runs when the screen turns off, so a card shown
  at a till could close.
- **`android:excludeFromRecents` on `ShareActivity`**: one attribute, but a half-filled form couldn't be returned to after
  switching apps.
- For Back from the flow's first screen, returning straight to the sending app: it would reverse #77, where Back shows the
  card list.

## Decision

Chosen by the product owner on 2026-12-28. The screen in front decides, for every kind of share:

| Screen in a share's task | In Recents |
|---|---|
| The card list, a card | no |
| Every other one: reading the file, the store picker, the new-store form, the scanner, the card form, a store's logo | yes |
| Settings and About | yes: an import may be running in Settings, and leaving could strand it |

"Add another", an edit, or adding from the list therefore lists the task again until that flow is saved or left. LoyScan's
own task is always listed.

`NavBackStackEntry.holdsAnUnfinishedFlow` in `app/src/main/java/app/bdaniel/loyscan/Navigation.kt` is the rule.
`AppNavigation` tells the activity on every screen opened, and only `ShareActivity` (`onUnfinishedFlow` in
`app/src/main/java/app/bdaniel/loyscan/MainActivity.kt`) acts on it, with `ActivityManager.AppTask.setExcludeFromRecents` on
its own task.

## Why

A finished share has nothing to return to that LoyScan's own task doesn't show too. A half-filled form does, and Recents
is the only way back to it. Deciding by the screen, rather than by "saved" events, needs no state of its own: a rotation, process
death or a second flow all end on a screen that gives the answer.

## Consequences

- **Android still shows an excluded task while it is the one in front.** Recents opened straight from the saved card
  shows it; after Home, or after switching to another app, it is gone. Seen on an Android 16 emulator with the stock
  launcher, 2026-12-28, and accepted by the product owner the same day.
- A saved card in a share's task can't be returned to through Recents. It is in LoyScan's own list.
- While the app lock is shown the app isn't composed, so the task keeps its last state: listed, for a new share.
- A save that ends after the user left the app opens the card only when they return, so the task stays listed until then.
- Tests: `ShareToLoyScanTest.anUnfinishedShare_isInRecents_onEveryScreenOfItsFlow`,
  `ShareToLoyScanTest.savingASharedPicturesCard_takesTheShareOutOfRecents_andBackTwiceLeavesIt`,
  `ShareToLoyScanTest.addingAnotherCardAfterAShare_isInRecents_untilItIsLeft`,
  `AppNavigationTest.loyScansOwnTask_staysInRecents_onTheListAndOnACard`. What Recents shows is a device check: Robolectric
  keeps the flag, not the list.
