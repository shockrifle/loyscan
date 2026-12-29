# Card usage

A card counts as used once its screen has stayed open for 2 s. The card screen ([[card-detail]]) says how often and when
under the note and photos, and the user can reset it, there for one card or on My cards ([[card-list]]) for the selected
ones, each with Undo (#292). The count and the date feed the list's *Most used* and *Recently used* sorts and the
launcher's shortcuts ([[launcher-shortcuts]]).

**Entry points** (under `app/src/main/java/app/bdaniel/loyscan/`): `DetailViewModel.kt` (`onResumed`, `onPaused`, `usage`,
`resetUsage`, `undoReset`, `forgetUndo`), `UsageRow` in `DetailScreen.kt`; `CardListViewModel.kt` (`canResetUsage`,
`resetSelectionUsage`, `undoReset`, `forgetUndo`); `domain/LastUse.kt`, `domain/CardUsage.kt`; the writes in
`LoyaltyCardRepository` (`recordUse`, `resetUsage`, `restoreUsage`, `resetUsages`, `restoreUsages`).

## Behaviour

- **A card left open counts a use** (#292; except right after adding or editing it, `Detail.countUse = false`,
  [[add-card]], [[edit-card]]): once the card screen has been resumed for 2 s in a row (`DetailViewModel.USE_DELAY`),
  `DetailViewModel` calls `LoyaltyCardRepository.recordUse(cardId)`, which adds 1 to `useCount` and sets `lastUsedAt` to
  now in one `UPDATE` (`LoyaltyCardDao.recordUse`). A misclick, or a card opened only to look at it, isn't a use at a
  till. `DetailScreen` drives it with `LifecycleResumeEffect` (`onResumed` starts the 2 s, `onPaused` cancels them), so
  it follows the `NavBackStackEntry` as full brightness does: it starts once the enter transition has finished, and a
  pause (Edit's form on top, Home, another app, a rotation) before 2 s counts nothing, and the next resume starts 2 s
  afresh. Back, a widget tap on another card (which closes this one, [[card-widget]]) and Delete (from its confirm, even
  while the screen stays resumed) end it; a delete that fails leaves the card, so the 2 s start again (at once if the
  screen is resumed, else on its next resume). A use that can't be written is logged with Timber rather than crashing
  the card, as a failed delete is (#49), and isn't tried again. Scan mode, the photo viewer and the delete dialog are
  part of the screen: the 2 s run on. Once per ViewModel, which outlives a rotation; the flag is set before the write,
  which runs `NonCancellable`, so a pause during the write can't count it twice (a restore after process death counts
  again). `updatedAt` is left alone: a use isn't an edit of the card. These fields feed the list's "most / recently
  used" sort (#7). Tests: `DetailViewModelTest.aUse_isCountedOnlyOnceTheScreenHasBeenResumedFor2s_onTheRoutedCardOnly`,
  `pausedBefore2s_countsNothing_andTheReturnStartsAFresh2s`, `closedBefore2s_countsNothing`,
  `deletedBefore2s_countsNothing_whileTheDeleteRuns`, `aDeleteThatFails_before2s_letsTheOpeningCountAfterAFresh2s`,
  `aDeleteThatFails_whileTheScreenIsPaused_waitsForTheNextResume`, `aUseThatCantBeWritten_doesNotCrashTheScreen`,
  `aSecond2s_afterAPauseAndAReturn_countsNothingMore`, `aPauseWhileTheUseIsBeingWritten_doesNotCountItAgain` (the fake's
  `recordUseGate` holds the call after its write), `aCardJustAddedOrEdited_countsNoUse_howeverLongItIsResumed`;
  `DetailScreenTest.aUse_isCountedOnceTheScreenHasBeenResumedFor2s`,
  `pausedBefore2s_countsNoUse_andTheReturnStartsAFresh2s`, `withScanModeOpen_the2sRunOn`,
  `withThePhotoViewerOpen_the2sRunOn`, `withTheDeleteDialogOpen_the2sRunOn` (time moves with the main looper:
  `idleFor`); end to end `AppNavigationTest.aCardLeftOpenFor2s_countsOneUse`,
  `editingACardAtOnce_countsNoUseWhileTheFormIsOpen_andBackStartsAFresh2s`,
  `aCardTurnedAfterItsUseCounted_countsNoSecondUse`.
- **The usage row** (#292): under the note and photos, above Share card (`UsageRow`, `USAGE_ROW_TAG`), the usage line in
  `bodySmall` at the start, wrapping when long, and **Reset usage** at the end. The line, from `DetailViewModel.usage`
  (`null`, so no row, before the card has loaded and once it is gone): "Not used yet" while `useCount` is 0 (also when
  an imported archive left a `lastUsedAt`), else "Used 3 times · last yesterday" ("Used once · …"), or "Used 3 times"
  alone for uses without a date (an archive). *last …* is `lastUse(at, now, zone)` (`domain/LastUse.kt`) by calendar day
  in the phone's zone, the `ZoneId` from `ClockModule` (the `Clock` stays UTC): "today", "yesterday", "2 days ago" … "6
  days ago", then the short localised date (`FormatStyle.SHORT`: "11/25/26", "2026. 11. 25."); a use after now reads
  "today". It is worked out when the card emits, so it doesn't turn at midnight while the screen is open. TalkBack reads
  the line without its dot ("Used 3 times, last yesterday", the `_spoken` plurals). Being under the number, it moves
  neither the barcode nor the number. Scan mode, an overlay over the sheet, doesn't show it. Tests: `LastUseTest` (each
  pair of days on both sides of local midnight, winter and summer time);
  `DetailViewModelTest.usage_isNullBeforeTheCardHasLoaded_andOnceItIsGone`,
  `usage_withUsesAndADate_saysWhenInThePhonesZone`, `usage_withUsesButNoDate_hasNoWhen`,
  `usage_ofNoUsesWithAStrayDate_hasNoWhen_butIsResettable`;
  `DetailScreenTest.theUsageLine_saysHowOftenAndWhen_underTheNoteAndPhotos`,
  `theUsageLine_saysEachDay_onBothSidesOfLocalMidnight`, `inHungarian_theUsageLine_saysEachDay`,
  `aCardUsedOnce_saysOnce`, `aCardWithUsesButNoDate_saysOnlyHowOften`, `aCardWithNoUsesButAStrayDate_saysNotUsedYet`,
  `talkBack_readsTheUsageLine_withoutTheDot_andResetUsage_asAButton`,
  `theBarcode_keepsItsPlaceAndSize_asTheCardGetsUses`, `scanMode_showsNoUsageLine`,
  `beforeTheCardHasLoaded_thereIsNoUsageRow`, `aCardThatIsGone_hasNoUsageRow`,
  `atFontScale2_onANarrowScreen_inHungarian_theUsageRowFits`. The date literals are what the JVM's locale data gives.
- **Reset usage on the card** (#292), at the end of the usage row, is enabled while there is anything to reset
  (`useCount` > 0 or a `lastUsedAt`, so it also clears a stray date). `DetailViewModel.resetUsage` →
  `LoyaltyCardRepository.resetUsage`: one `UPDATE` to 0 and null that leaves `updatedAt` alone (a reset isn't an edit),
  returning the usage before. It settles this opening's use: one still pending is cancelled, one already being written
  (its 2 s just up) is waited for so the reset clears it too, and none counts for the rest of the screen's life, even if
  a delete then fails (`usageReset`, kept apart from the flag a failed delete gives back). A Long snackbar, "Usage
  reset" with **Undo**, puts back the usage before (`restoreUsage`: only the two columns, so an edit in between is
  kept). The Undo is a `UsageUndo` held in the ViewModel, so a rotation shows the snackbar again; it is forgotten when
  the snackbar ends, when the screen is left (Edit covers it: a `DisposableEffect` unless `isChangingConfigurations`), a
  reset still being written then included, or when another Reset replaces it. An earlier snackbar that ends while a
  second Reset is written ends only its own Undo, so the second still offers one (review of PR #307,
  `DetailViewModelTest.theFirstSnackbarEnding_whileASecondResetIsWritten_leavesTheSecondItsUndo`); while scan mode is
  open the snackbar waits, as "Card added" does. A failed reset or Undo is logged, not a crash (#49). The card then
  sorts as never used ([[card-list]]). Tests: `LoyaltyCardDaoTest.resetUsage_…`, `setUsage_…`;
  `RoomLoyaltyCardRepositoryTest.resetUsage_readsBackAsNeverUsed_andReturnsTheUsageBefore`,
  `restoreUsage_putsBackBothColumns_andKeepsAnEditMadeInBetween`;
  `DetailViewModelTest.resetUsage_zeroesTheCard_andOffersUndoOfTheUsageBefore`,
  `undoReset_putsBackTheUsageBefore_andEndsUndo`, `aSecondReset_replacesTheUndo_andTheFirstOnesEndingLeavesIt`,
  `forgettingUndo_endsIt_andAnUndoOfAForgottenResetDoesNothing`,
  `leavingTheScreen_forgetsUndo_evenOfAResetStillBeingWritten`,
  `aResetWhileTheUseIsPending_cancelsIt_forTheRestOfTheScreensLife`,
  `aResetWhileTheUseIsBeingWritten_waitsForIt_soTheCardEndsUnused`, `aResetDuringADeleteThatFails_stillLetsNoUseCount`,
  `aResetThatFails_doesNotCrash_andOffersNoUndo`, `anUndoThatFails_doesNotCrash`;
  `DetailScreenTest.resetUsage_zeroesTheCard_andTheSnackbarsUndoPutsItBack`, `theUndoSnackbarEnding_forgetsUndo`,
  `theUndoSnackbar_waitsWhileScanModeIsOpen`, `leavingTheScreen_forgetsUndo`,
  `inHungarian_resettingUsage_saysSoInHungarian`; end to end
  `AppNavigationTest.resetUsage_survivesARotation_andUndoStillPutsItBack`.
- **Reset usage for the selected cards** (#292), in My cards' multi-select (More options → "Reset usage", disabled when
  there is nothing to reset) sets every selected card's `useCount` to 0 and `lastUsedAt` to null in one write
  (`CardListViewModel.resetSelectionUsage` → `LoyaltyCardRepository.resetUsages(ids)`: one `UPDATE … WHERE id IN`,
  leaving `updatedAt` alone, as the card screen's reset does), and the selection ends. It is offered (`canResetUsage`)
  when a selected card has a use or a last-used date, so it also clears a stray date. The write finishes even if the
  list is cleared meanwhile, and a second Reset while it runs is ignored, so Undo keeps the usage from before the first.
  A failed write is logged, changes no card (the `UPDATE` is all or nothing) and keeps the selection, so it can be tried
  again; it offers no Undo. **Undo** (`CardListViewModel.undo`, a `UsagesUndo` holding each card's usage before; its own
  instance per reset) puts back each card's `useCount` and `lastUsedAt` in one transaction (`restoreUsages`): an edit
  made in between is kept, a card deleted in between is skipped, and the selection stays ended. It is offered only when
  a card was reset (selected cards all deleted elsewhere offer none), is replaced by another reset, and is ended by
  `forgetUndo` on leaving the list, even for a reset still being written; a snackbar that ends forgets only its own
  Undo, so a reset written meanwhile keeps its (review of PR #307,
  `CardListViewModelTest.theFirstSnackbarEnding_whileASecondResetIsWritten_leavesTheSecondItsUndo`). Tests:
  `CardListViewModelTest.canResetUsage_…`, `resettingUsage_…`, `undoReset_…`,
  `aSelectedCardDeletedElsewhere_isNotCounted_…`, `aFailedReset_…`, `aSecondResetWhileTheFirstIsBeingWritten_…`,
  `aResetStillRunningWhenTheListIsCleared_isStillDone`, `anotherReset_…`, `forgettingUndo_…`, `leavingTheList_…`,
  `aFailedUndo_…`; the writes: `LoyaltyCardDaoTest.resetUsages_…`, `setUsages_…`,
  `RoomLoyaltyCardRepositoryTest.resetUsages_…`, `restoreUsages_…`. On screen, a reset shows a Long snackbar, "Usage
  reset" for one card and "Usage reset for N cards" for several (`R.plurals.usage_reset_cards`), with **Undo**. The
  snackbar follows `CardListViewModel.undo`, so a rotation (screens 600dp or wider) shows it again; it is forgotten when
  the snackbar ends, and on leaving the list (a card opened, Edit, Settings, Add card: a `DisposableEffect` that skips
  `isChangingConfigurations`), as on the card screen. A reset that fails shows nothing and leaves the cards selected.
  Tests: `CardListScreenTest.resetUsage_isInMoreOptions_…`, `resetUsage_isEnabled_byASelectedCardWithOnlyAStrayDate`,
  `resetUsage_zeroesTheSelectedCards_…`, `resettingOneCard_saysUsageReset`,
  `aFailedReset_keepsTheSelection_andShowsNoSnackbar`, `theUndoSnackbarEnding_forgetsUndo`,
  `leavingTheList_forgetsUndo`; end to end
  `AppNavigationTest.resettingTheSelectedCardsUsage_survivesARotation_andUndoStillPutsItBack`,
  `leavingTheListForSettings_forgetsTheUsageResetsUndo`.
