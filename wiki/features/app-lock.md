# App lock

An optional lock on LoyScan (off by default): with it on, LoyScan shows a lock screen instead of the app until the
phone recognises its owner, by a fingerprint or face or by the screen lock's PIN, pattern or password. It locks on a
fresh start and on a return after the chosen time away, never on a rotation. While it is on, recents shows no LoyScan
content and screenshots are blocked (`FLAG_SECURE`). Issue
[#20](https://github.com/shockrifle/loyscan/issues/20), delivered in slices. The choices and why:
[[2026-12-04-app-lock]].

**Entry points** (under `app/src/main/java/app/bdaniel/loyscan/`):
- `MainActivity.kt`: `setContent` puts the whole app (`SharedTransitionLayout { AppNavigation(…) }`) inside
  `AppLockGate`; `onStart` / `onStop` report to the activity's `AppLockViewModel`, with whether the phone can
  authenticate and whether the stop is a rotation's (`isChangingConfigurations`). `ShareActivity` inherits all of it,
  so a share's task has its own lock. `onCreate` follows `AppLockViewModel.hidesWindow` to add or clear `FLAG_SECURE`.
- `lock/AppLockViewModel.kt`: when to lock (`LockState`: `UNDECIDED`, `LOCKED`, `UNLOCKED`).
- `lock/AppLockGate.kt`: the app, the lock screen, or nothing.
- `lock/Authenticator.kt`: the phone's prompt behind an interface; `lock/BiometricAuthenticator.kt` is the real one.
- `lock/ElapsedTime.kt`: time away, on the phone's boot clock.
- The setting: `UserPreferencesRepository.appLock` and `relockAfter` (`RelockDelay`, `domain/RelockDelay.kt`), shown
  and changed on [[settings]] (`SettingsScreen.kt`, `AppLockRows`; `SettingsViewModel.appLock`, `setAppLock`,
  `setRelockAfter`). `MainActivity` provides its `Authenticator` to the app as `LocalAuthenticator`.

## Behavior

- **On Settings**, the "App lock" switch asks the phone first ("Confirm it's you") and changes only for a recognised
  user, on or off; a cancel leaves it. While it is on and the phone can authenticate, a second line under the switch
  says "LoyScan is hidden in recent apps and screenshots are blocked". While it is on, "Lock after" shows the time and
  opens a dialog of the four. On a phone that can't authenticate the switch is off and disabled, saying "Set a screen lock on your phone to use this";
  if the lock is on there, it says "Your phone has no screen lock, so LoyScan opens unlocked" and turns off without
  asking. Whether the phone can authenticate is read again each time Settings resumes. A setting that fails to save
  stays as it was.
- **Nothing shows until the setting is read** (`UNDECIDED`), so a cold start with the lock on never flashes a card.
- **A fresh start** (a new activity: the launcher, a widget tap with LoyScan closed, a share's own task) is locked when
  the lock is on and the phone can authenticate. A phone that can't opens unlocked.
- **The lock screen** says "LoyScan is locked", with an "Unlock" button. It opens the prompt ("Unlock LoyScan") by
  itself once for each time it locks; after a cancel it waits for "Unlock", so a cancel can't loop, and the app stays
  open. A rotation while locked opens no second prompt, and the prompt opened before it still unlocks.
- **A return** after LoyScan was stopped for at least the chosen time (`RelockDelay`: Immediately, 30 seconds, 1 minute,
  5 minutes; 30 seconds by default) locks again. A rotation's stop doesn't count. A trip LoyScan starts itself (the
  camera app, a picker, the browser: `MainActivity.startActivityForResult` / `startIntentSenderForResult` tell the lock)
  may last 5 minutes, or the chosen time if longer. A clock that went back counts as long enough.
- **While locked the app isn't composed.** No card, dialog or keyboard can show or take Back. Its state (the back stack,
  a half-filled form) is kept by a `SaveableStateHolder` and comes back on unlock, as do its screens' ViewModels.
  A widget tap or a share that arrives meanwhile waits in `MainActivity`'s channels, which `AppNavigation` reads once it
  is composed again. One still waiting when Android recreates the activity (a rotation, or the app killed in the
  background) is kept in the activity's saved state and opens after the unlock (`MainActivity.onSaveInstanceState`,
  `restoreWaiting`, #364); one already opened has left its channel, so it isn't opened again. The items themselves are
  kept, rather than the intent read again: a widget tap that reached the running activity isn't in its intent, and an
  intent reopened from recents is ignored.
- **Recents and screenshots.** While the lock is on and the phone can authenticate, locked or not, the window has
  `FLAG_SECURE` (`MainActivity` and `ShareActivity`): recents shows a blank picture and screenshots and screen recording
  are blocked, on every Android version. Turning the lock on or off on Settings sets or clears it at once. With the lock
  off, or on a phone that can't authenticate (as of the activity's last start), the flag is clear.
- **The home-screen widget** isn't affected: it still shows the cards' names ([[card-widget]]). Nor are the launcher
  shortcuts: they stay published, showing the most-used cards' names, and a tap waits behind the lock as a widget tap
  does ([[launcher-shortcuts]], #23).
- Texts are string resources in English and Hungarian (`app_lock_locked`, `app_lock_unlock`, `app_lock_prompt_title`;
  [[add-a-string]]), and on Settings `app_lock`, `app_lock_note`, `app_lock_hides`, `app_lock_unavailable`, `app_lock_not_working`,
  `app_lock_confirm_title`, `lock_after` and the `relock_*` times.

## Tests

- `lock/AppLockViewModelTest`: undecided until the setting is read; off, on, and on with nothing to authenticate with;
  the prompt opens by itself once per lock; a return sooner or as long as the chosen time; Immediately; a rotation, also
  long after an early return; a clock that went back; the lock turned off meanwhile; a phone that can no longer
  authenticate; a trip LoyScan starts itself (under 5 minutes, 5 minutes, the chosen time when longer), and that its
  mark is dropped once LoyScan resumes or the start fails; when the window is hidden (lock on and the phone able, not
  before the activity starts, followed at once when the setting changes, and dropped at a start that can't
  authenticate).
- `lock/AppLockGateTest`: the lock screen and none of the app, the prompt at once; recognised → the app; a cancel leaves
  the lock screen and Unlock asks again; the app keeps its state across a lock; 2× font; Hungarian.
- `lock/AuthenticatorTest`: what the prompt accepts and which phone status means it can authenticate.
- `lock/PendingAnswerTest`: the prompt's answer reaches its caller once, across a rotation's new activity.
- `AppLockFlowTest` (end to end, real Hilt, navigation and Room): a fresh start, a cancel, lock off, a phone that
  can't authenticate, a return after and before the chosen time (the open card is back after unlocking), a rotation
  unlocked and locked, a widget tap and a share that arrive while locked, also when the activity is then recreated or the
  app killed (each kind of share, and a tap; none opens twice, #364), a trip to the browser and to a picker (not
  time away), and one that failed to start (the next time away locks); `FLAG_SECURE` with the lock on (`MainActivity`
  and `ShareActivity`), clear with it off and on a phone that can't authenticate, and set and cleared at once by the
  switch on Settings.
- `data/repository/DataStoreUserPreferencesRepositoryTest`: the defaults, the stored values, an unknown delay.
- `SettingsScreenTest` (the app lock's rows): off with no "Lock after" until turned on; on and off each ask first, a
  cancel changes nothing; the dialog stores the pick; the hidden-in-recents line with the lock on, not with it off nor on
  a phone that can't authenticate; a phone that can't authenticate, with the lock off and on; 2× font with the dialog
  and with the lock on; Hungarian. `SettingsViewModelTest`: the setting read, stored, and a failed save. End to end:
  `AppLockFlowTest.theAppLockSwitchInSettings_asksThePhone_thenTurnsTheLockOn`.
- On a phone (Android 15, fingerprint and screen lock, 2026-12-07, #20): the real prompt from the switch, on a fresh start,
  on a return with Immediately and from "Unlock" after a cancel; recents blank and a screenshot black with the lock on, both
  back to normal with it off.
- On an Android 16 emulator (2026-12-29, #364, debug build, a PIN as the screen lock): a picture shared from Google
  Photos, the phone turned on the lock screen, unlocked → the store picker; Back and turned again → still the card list.
  The same picture with Home, the process killed (`am kill`) and a return through Recents → the picker with the picture's
  barcode, so its read grant outlives the process. A launcher shortcut's tap, turned while locked → its card. A logo
  share after a kill opened its own flow, but its picture couldn't be read: it was sent with adb, whose pictures LoyScan
  couldn't read without a kill either (#354). A Wallet pass, a card link and the widget itself weren't tried there.
