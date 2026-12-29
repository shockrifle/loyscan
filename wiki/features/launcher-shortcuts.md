# Launcher shortcuts

Long-pressing LoyScan's launcher icon shows the user's three most-used cards; tapping one opens that card over My
cards, as a widget tile does (#23). A shortcut dragged to the home screen (pinned) follows its card's edits, and is
greyed out once the card is deleted. The why of each choice:
[[2026-12-20-launcher-shortcuts]].

All paths are under `app/src/main/java/app/bdaniel/loyscan/` unless written in full.

## What it shows

- **Which cards** (`shortcuts/CardShortcuts.kt`, `toRankedShortcuts()`): the cards used at least once, most uses
  first, ties broken as My cards' *Most used* sort breaks them (`sortedBy(CardSort.MOST_USED)`, [[card-list]]), at most
  `MAX_CARD_SHORTCUTS` (3), fewer when the launcher allows fewer (`ShortcutManagerCompat.getMaxShortcutCountPerActivity`).
  A card never used gets none, so a new user's menu has no cards until one has been open for 2 s ([[card-detail]],
  #292). Reset usage takes a card out; its Undo puts it back.
- **Text** (`toCardShortcut()`): the short label is the card's label, or its store's name when it has none (a blank
  label counts as none: Android refuses an empty one); the long label is "store, label", or the store alone
  (`cardFullName`, `domain/LoyaltyCard.kt`, what TalkBack reads for a widget tile, [[card-widget]]).
- **Icon** (`shortcuts/CardShortcutIcon.kt`, `cardShortcutBitmap`): the full 108dp layer of an adaptive icon in the
  store's brand colour, or the widget's grey for an empty or malformed one (`toTileColor()`, `ui/BrandColor.kt`), with
  the store's initials in bold in the contrasting colour (`contrastingTextColor()`), as a plain widget tile. Initials too
  wide are made smaller until they fit the 66dp circle every launcher mask shows, less 4dp. Published as
  `IconCompat.createWithAdaptiveBitmap`, so the launcher masks it to its own shape. No store logo or card photo.
- They stay while the app lock is on, as the widget does ([[app-lock]]).
- There is no setting to turn them off.

## Staying in step

`shortcuts/CardShortcutUpdater.kt` follows `LoyaltyCardRepository.getAllWithStore()` while a LoyScan activity is
started (`MainActivity.onCreate`, `repeatOnLifecycle(STARTED)`; `ShareActivity` inherits it). Every change to the cards
is made on a LoyScan screen, so that sees them all: a use counted, an edit, a delete, Reset usage and its Undo, a backup
import; a change written just after the screen stopped is published on the next start. Each emission is mapped to every
card's shortcut and the ranked ones, and an equal one is skipped (`distinctUntilChanged`), so an edit the shortcuts
don't show (a note, a number) does nothing. A sync, on the computation dispatcher under a `Mutex`:

1. a disabled pinned shortcut whose card exists again (e.g. imported from a backup) is enabled first, since Android
   refuses to change a disabled one;
2. the long-press menu is set only when its shortcuts differ from those last set;
3. a pinned shortcut whose card's shortcut differs from what was last published for it is updated (a pinned card
   outside the top 3 too), keeping its place in the menu ([[2026-12-29-pinned-update-reordered-the-menu]]);
4. a pinned shortcut whose card is gone is disabled with `card_gone` ("This card is no longer available."),
   which the launcher may replace with its own text (Checked on a device).

What was last published is kept in the `@Singleton`, so it survives the activity stopping, not the process: after a
restart the first sync publishes again. A publish Android refuses (`false`, its rate limit) isn't recorded, so the next
change shown on a shortcut, or the next start, tries it again. A failure is logged, not thrown, and the cards are still followed. The publisher builds each
shortcut on its own: one Android refuses to build (an empty label) is left out, not the rest.

The seam is `shortcuts/CardShortcutPublisher` (`maxCount`, `pinned`, `setDynamic`, `update`, `enable`, `disable`),
bound in `di/ShortcutsModule.kt` to `ShortcutManagerCardShortcutPublisher`, over `ShortcutManagerCompat`.

## Opening a card — through a trampoline

A launcher starts a shortcut's intent with `FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_CLEAR_TASK`. Aimed at `MainActivity`,
it would close a running LoyScan, losing a half-filled form, and the new activity would start locked
([[app-lock]]). So the shortcut's intent (`cardShortcutIntent`, `MainActivity.kt`: the action `ACTION_OPEN_CARD`, which
a shortcut needs, and the widget's card extras) goes to `shortcuts/OpenCardShortcutActivity`, declared not exported,
with no task affinity, no history, out of recents and `Theme.NoDisplay` (`AndroidManifest.xml`). It hands the card on
with the widget's `openCardIntent` plus `FLAG_ACTIVITY_NEW_TASK`, which brings LoyScan's task forward and reaches a
running `MainActivity`'s `onNewIntent` (`SINGLE_TOP`), and finishes. From there it is a widget tap ([[card-widget]] →
Opening a card): the card opens over My cards, Back returns to the list (#213), and with the lock on, the lock shows
first. With no card in its intent it opens LoyScan as it is. Not exported: a launcher starts a shortcut as the app that
published it (seen on a device, #344).

## Tests

- `shortcuts/CardShortcutsTest` (plain JUnit) — the ranking (the issue's E, B, C, A, D example), unused cards left out,
  the labels, a blank label.
- `shortcuts/CardShortcutIconTest` (`@GraphicsMode(NATIVE)`) — the size at a density, the brand colour and the grey
  fallback, white initials on a dark colour and black on a light one, every initials pixel inside the safe zone (seen
  red with the fit turned off).
- `shortcuts/CardShortcutUpdaterTest` (`FakeLoyaltyCardRepository`, `FakeCardShortcutPublisher`) — what is published
  for each change above, at most three and fewer when the launcher allows fewer, nothing for a change the shortcuts
  don't show or a second start with nothing changed (seen red with both guards removed), pinned shortcuts updated,
  disabled and enabled again, a refused publish retried, a throwing publisher logged.
- `shortcuts/ShortcutManagerCardShortcutPublisherTest` — on Robolectric's `ShortcutManager`: ids, ranks, labels, the
  intent and its action, an update that keeps the menu's order, the adaptive icon, the launcher's
  limit, a shortcut that can't be built left out; a disable's
  message and an enable through `RecordingShortcutManager`, since Robolectric doesn't model a pinned shortcut's state
  ([[tdd]]).
- `shortcuts/OpenCardShortcutActivityTest` — the trampoline hands the card on to `MainActivity` (`NEW_TASK`,
  `SINGLE_TOP`) and closes; without a card it opens LoyScan; its manifest flags.
- `OpenCardIntentTest` — the shortcut intent's action, target and card.
- `WidgetTapOpensCardTest.aShortcutTap_opensItsCardOverTheList_fromADeadProcess` and
  `aShortcutTap_opensItsCard_inTheRunningApp`; `AppLockFlowTest.aShortcutTapWhileLocked_opensItsCardOnceUnlocked` and
  `theShortcuts_arePublished_whileTheLockIsOn`.
- `shortcuts/AppShortcutsTest` (`@HiltAndroidTest`) — opening LoyScan publishes the used card; a use and a delete while
  open change them; a delete while it is in the background is published when it is back.
- `RoomLoyaltyCardRepositoryTest.getAllWithStore_emitsAgain_onAUse_aResetAndItsUndo_anEdit_andADelete` — the real card
  flow emits on each write the updater relies on (it passed at once: it pins Room's behaviour, not new code).

## Checked on a device

2026-12-29, on an Android 16 emulator with its Pixel Launcher, debug build, in English (#344):
- **Menu:** the three most-used cards in order, a tie broken by name, with their long labels and brand-colour icons.
  Pinning a card could change the order, now fixed ([[2026-12-29-pinned-update-reordered-the-menu]]).
- **Tap:** opens its card, and Back returns to My cards, from a cold start and with LoyScan running (the same activity
  stays). With the app lock on, the lock came first on a cold start and on a return after its 30 seconds.
- **Pinned:** opens its card, takes a new label, and goes grey when the card is deleted. Tapped then, Pixel Launcher says
  "Shortcut isn't available", also after a restart of the launcher, although Android has our text (`dumpsys shortcut`).

No other launcher was checked, so whether another one shows our text isn't known.
