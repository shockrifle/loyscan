# Launcher shortcuts: the three most-used cards, kept in step while LoyScan is open, opened through a trampoline

**Status:** Active · **Date:** 2026-12-20 · **Issue:** [#23](https://github.com/shockrifle/loyscan/issues/23)

## Context
#23 asked for dynamic app shortcuts for "the top few cards by usage, opening the card directly". The issue was one
sentence; its owner settled the open points in a grilling session on 2026-12-20, and two more while the plan was
reviewed. The feature: [[launcher-shortcuts]].

## Options considered
- **Which cards.** Most uses first, ties by name, as My cards' *Most used* (chosen); most recently used; My cards'
  chosen sort, as the widget follows ([[card-widget]]), which by default is by name, not usage.
- **A card never used.** Left out, so a new user's menu has no cards (chosen); used cards first, then the rest by name.
- **How many.** 3 (chosen); 4; as many as the launcher allows.
- **The text.** The label, else the store; the long label "store, label" (chosen); always the store.
- **The icon.** The brand colour with the store's initials (chosen); the store's logo when it has one; LoyScan's icon.
- **When they are brought up to date.** Following the cards (chosen); when LoyScan goes to the background; only when a
  use is counted, which misses deletes, edits, resets and imports.
- **For how long they are followed.** While a LoyScan activity is started (chosen); the process's whole life, as the
  widget's updater does.
- **Back from a card a shortcut opened.** To My cards, as a widget tap (chosen); out of LoyScan.
- **A tap while LoyScan is open.** A trampoline activity that hands the card on as a widget tap does (chosen); the
  shortcut aimed at `MainActivity`, which the launcher's cleared task would restart.
- **While the app lock is on.** Kept (chosen); removed.
- **A pinned shortcut whose card is deleted.** Disabled, saying the card is no longer available (chosen); left to open
  the card screen's "gone" state (#67).
- **A setting to turn them off.** None (chosen); a switch in Settings.

## Decision
The cards used at least once, most uses first, ties by name, at most 3 or the launcher's limit if lower; text the label,
else the store; an icon in the brand colour with the initials. Followed while a LoyScan activity is started; a pinned
shortcut is updated with its card, disabled when it is deleted and enabled if it comes back. A shortcut opens
`OpenCardShortcutActivity`, which hands the card on to the running or a new LoyScan as a widget tap. Kept while
locked; no setting.

## Why
- **Most used, not most recent:** the title says "most-used", and one stray open shouldn't push a regular card out.
  Not the list's sort: its default, Name, isn't usage at all. Ties by name, so the order is the one My cards shows.
- **Unused cards left out:** "most-used" of a card never used isn't true; the menu fills as the cards are used.
- **3:** the owner's choice over 4 (2026-12-20). Fewer if the launcher allows fewer.
- **Label, else store:** the label is how the user tells two cards of one store apart, as on My cards (#183); the long
  label adds the store where the launcher has room.
- **Colour and initials:** cheap and distinct per store; a logo needs the widget's decoding and its treatments (#240).
- **Following the cards:** it sees every path that writes, as the widget's updater does (`CardWidgetUpdater`).
- **While started:** every change to the cards is made on a LoyScan screen, so nothing is missed; a change written
  just after the screen stopped is published on the next start. Android doesn't rate-limit a foreground app's
  shortcut calls. Started from `MainActivity`, not `LoyScanApplication.onCreate`, the observation stops with the
  activity, so a test that boots the app leaves no collector on a closed test database behind (the owner chose this
  over the widget's process-long scope while the plan was reviewed, 2026-12-20).
- **The trampoline:** the platform starts a shortcut's intent with `FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_CLEAR_TASK`
  (`ShortcutInfo.Builder.setIntents` documentation). Aimed at `MainActivity`, a tap while LoyScan is open would close it
  and start it again: a half-filled form lost, and the app lock asked again, since a new activity starts locked
  ([[2026-12-04-app-lock]]). The trampoline takes the cleared task, a task of its own with no affinity, and hands the
  card on as a widget tap does, so a running LoyScan opens it over its list and keeps its state. Raised by the plan's
  review; chosen by the owner, 2026-12-20.
- **Kept while locked:** as the widget: the lock guards the cards' numbers; their names are already on the home screen
  ([[2026-12-04-app-lock]]). A tap while locked waits behind the lock.
- **Disabling a deleted card's pinned shortcut:** a dead icon on the home screen that opens "card gone" is worse than a
  greyed one that can say why (whether it does is the launcher's choice, below).
- **No setting:** nothing in the issue asked for one; a user who wants no card shortcuts can reset the cards' usage.

## Consequences
- A new user sees no card shortcuts until a card has been open for 2 s.
- The shortcuts are as fresh as the last time LoyScan was on screen; Android's backup restore (#24) writes cards with
  LoyScan closed, and the shortcuts catch up on its next start.
- The menu, the icons and the taps were checked on a device in #344: [[launcher-shortcuts]] → Checked on a device.
- The trampoline is one more manifest entry, not exported; a launcher may start it, since the platform
  starts a shortcut as the app that published it (seen on a device, #344).
- LoyScan gives Android the text for a deleted card's shortcut, but the launcher decides what to show: Pixel Launcher
  shows its own. Accepted by the owner, 2026-12-29 (#344).
