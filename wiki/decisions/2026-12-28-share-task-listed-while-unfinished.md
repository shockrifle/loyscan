# A share's task is in Recents only while its flow is unfinished

**Status:** Active · **Date:** 2026-12-28 · **Commits:** see `git log --grep "#85"` and `--grep "#354"` · Amends
[[2026-11-03-share-in-standard-launch-mode]] (Consequences)

A share runs in a LoyScan task of its own ([[2026-11-25-launcher-stacked-on-a-share-task]], #189). That task is listed in
Recents while the user is in the middle of something in it, and left out once its card is saved or the user is back on
the card list, or its store logo is set. Before #85 every share left open stayed there until it was closed with Back.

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
| The logo screen "Set as store logo" opened | only while something there is neither saved nor given up |
| Every other one: reading the file, the store picker, the new-store form, the scanner, the card form | yes |
| Settings and About | yes: an import may be running in Settings, and leaving could strand it |

"Add another", an edit, or adding from the list therefore lists the task again until that flow is saved or left. LoyScan's
own task is always listed. On the shared logo's screen (`StoreLogoState.unfinished`), a picture waiting for its crop, the
open crop, the open Remove background panel, running work and a failed picture or save (the logo's style included) are unfinished; a crop saved or
cancelled is finished, since nothing unsaved is left. The same screen opened from the store picker or a store's form always
counts as unfinished, because that flow is still beneath it.

`NavBackStackEntry.holdsAnUnfinishedFlow` in `app/src/main/java/app/bdaniel/loyscan/Navigation.kt` is the rule.
`AppNavigation` tells the activity on every screen opened, and only `ShareActivity` (`onUnfinishedFlow` in
`app/src/main/java/app/bdaniel/loyscan/MainActivity.kt`) acts on it, with `ActivityManager.AppTask.setExcludeFromRecents` on
its own task.

A share that is closed leaves Recents whatever screen it was closed on: `android:autoRemoveFromRecents="true"` on
`ShareActivity` (#354, 2026-12-29).

## Why

A finished share has nothing to return to that LoyScan's own task doesn't show too. A half-filled form does, and Recents
is the only way back to it. Deciding by the screen, rather than by "saved" events, needs no state of its own: a rotation, process
death or a second flow all end on a screen that gives the answer.

## Consequences

- **Android still shows an excluded task while it is the one in front.** Recents opened straight from the saved card
  shows it; after Home, or after switching to another app, it is gone. Accepted by the product owner on 2026-12-28 (Device
  check).
- **A closed share needs the manifest attribute as well as the rule.** Without it Android keeps a closed share's task in its
  list, empty (`Activities=[]`, `autoRemoveRecents=false` in `dumpsys activity recents`), and only the card list's flag hid
  it. A share closed on the app lock's screen never reaches the list, so its entry stayed, and tapping it opened the card
  list without the picture (#354, Device check).
- A saved card in a share's task can't be returned to through Recents. It is in LoyScan's own list.
- After a finished logo share, "Choose image" and "Find a logo online" open the system picker and the browser while the task
  is still out of Recents. It is listed again once a picture is picked. Back from the browser returns to the logo screen
  (seen with Chrome on 2026-11-25, [[2026-11-25-launcher-stacked-on-a-share-task]]), but Recents doesn't: a user who opened Recents there gets to the store's logo screen from LoyScan's own task, or shares the
  picture they found.
- While the app lock is shown the app isn't composed, so the task keeps its last state: listed, for a new share. Left there with
  Home, it can be returned to; closed there, it is gone. If the activity is recreated before the unlock (a rotation;
  inferred for process death), the entry stays but the share is lost: the card list opens ([#364](https://github.com/shockrifle/loyscan/issues/364)).
- A save that ends after the user left the app opens the card only when they return, so the task stays listed until then.
- Tests: `ShareToLoyScanTest.anUnfinishedShare_isInRecents_onEveryScreenOfItsFlow`,
  `ShareToLoyScanTest.savingASharedPicturesCard_takesTheShareOutOfRecents_andBackTwiceLeavesIt`,
  `ShareToLoyScanTest.addingAnotherCardAfterAShare_isInRecents_untilItIsLeft`,
  `ShareToLoyScanTest.aStoreLogoShare_isInRecents_untilItsCropIsSaved`,
  `ShareToLoyScanTest.aStoresLogoScreen_openedFromASharesPicker_isInRecents`,
  `StoreLogoViewModelTest.aPictureInTheRoute_isUnfinished_beforeAndInTheCrop_andNotOnceSaved`,
  `AppNavigationTest.loyScansOwnTask_staysInRecents_onTheListAndOnACard`,
  `ShareIntentTest.aClosedShare_leavesNoEntryInRecents_whicheverTargetItCameThrough` (the attribute). What Recents
  shows is a device check: Robolectric keeps the flag, not the list.

## Device check

2026-12-28, Android 16 emulator, stock launcher, debug build, shared from Google Photos' own share sheet; the Recents
screen itself, and the task's `FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS` in `adb shell dumpsys activity recents`.

| Step | The share's task |
|---|---|
| New-store form half filled, Home, Recents | listed; tapping it returned to the form, the typed name kept |
| Card saved, Recents opened straight from the card | still shown, as the task in front |
| Card saved, Home, Recents | gone; LoyScan's own task and Photos were there |
| "Add another", then Back to the card | listed, then left out |
| Back twice from the saved card | the card list, then Google Photos |
| "Set as store logo": store question, crop, Crop | listed, listed, then left out; Back twice returned to Google Photos |

**With the app lock on** (#354): 2026-12-29, the same kind of emulator, launcher and build, with a PIN. The first Back on the
lock screen cancels the prompt, the second closes the share.

| Step | Shared with | Before the fix | With it |
|---|---|---|---|
| Picture, closed with Back on the lock screen | adb | stays, empty; tapping it and unlocking opens the card list, no picture | gone |
| The same, and "Set as store logo" | Photos' share sheet | not run | gone; Back returned to Photos |
| Left with Home on the lock screen, tapped in Recents | Photos' share sheet | listed (shared with adb; not tapped) | listed; unlocking opened the share's flow |
| New-store form half filled, Home, process killed | adb | not run | listed; tapping it returned to the form, the typed name kept |
| Card saved, Back twice | Photos' share sheet | the table above | the card list, then Photos; no entry |

Not checked: other launchers, a real phone, or Android versions before 16.
