# Card detail

Shows one card at the checkout: a band in the store's brand color with Back, Edit and Delete and, between them, the
store's logo (or initials), then a `Card` with the card's label, the store name, the barcode on white, the display number in large
type and the card's note. The screen runs at full brightness; a double-tap on the barcode opens a full-screen scan mode.

**Entry points:** `DetailScreen` (`app/src/main/java/app/bdaniel/loyscan/DetailScreen.kt`);
`DetailViewModel` (`app/src/main/java/app/bdaniel/loyscan/DetailViewModel.kt`); route
`Detail(cardId, color, countUse, added)` (`app/src/main/java/app/bdaniel/loyscan/Navigation.kt`), where `cardId` is the card's
UUID string.

## Behavior

- **Two data sources, on purpose:** the brand `color` comes from the navigation route until the card has loaded
  (the first frames, so the transition starts on the right colour); from then on it is the loaded card's
  `store.color`, so a store colour edited while the card was on the back stack shows on return (#226, e.g. card →
  "Add another" → picker → Edit store). Everything else comes from `DetailViewModel.card`, which starts as `LoyaltyCard.EMPTY` and fills in
  when Room emits. Why: [[2025-12-12-brand-color-in-route]].
- **A card that is gone** (#67): once Room has no card with the route's id (deleted elsewhere, or a stale route such
  as a widget tile for a deleted card), `DetailViewModel.gone` is true and the screen says "This card is no longer
  available." ("Ez a kártya már nem létezik.", `card_gone`) in place of the sheet. The band stays, with Back only: no
  Edit or Delete. It keeps the last card's store (colour, logo or initials), or for a card never found the route's
  colour and no logo. A delete dialog, scan mode or photo viewer open over it closes, and doesn't come back if the
  card does (an import). The screen doesn't close by itself, as the custom store form doesn't ([[edit-store]]). It
  isn't gone before Room's first answer, nor while the screen's own delete runs or once it is done (see Delete
  below), the guard `CustomStoreViewModel.storeGone` has. Until #67 the screen stayed on `LoyaltyCard.EMPTY`, or on the
  last card it showed, with Edit and Delete. A missing card doesn't crash: [[2026-10-09-missing-card-throws-from-room]].
  Tests: `DetailViewModelTest.aCardDeletedElsewhere_isGone_andKeepsItsLastCard`, `aCardThatIsNeverFound_isGone`,
  `beforeTheRepositoryAnswers_theCardIsNotGone`, `whileItsOwnDeleteRuns_orOnceDone_theCardIsNotGone`,
  `afterAFailedOwnDelete_theCardIsNotGone`, `anOwnDeleteThatFailsAfterTheRowWentAway_isGone` (the row is gone, so there is nothing to retry); `DetailScreenTest.aCardDeletedElsewhere_saysItIsNoLongerAvailable_withOnlyBackInItsBand`,
  `aStaleRoute_saysTheCardIsNoLongerAvailable_inTheRoutesColour`, `beforeTheCardHasLoaded_itIsNotSaidToBeGone`,
  `inHungarian_aCardThatIsGone_saysSoInHungarian`, `aCardGoneWhileTheDeleteDialogIsOpen_closesIt_forGood`,
  `aCardGoneInScanMode_closesScanMode_forGood`, `aCardGoneWhileItsPhotoIsOpen_closesThePhotoViewer_forGood`. The
  screen tests' "before the card has loaded" hold the fake's first answer back (`cardLoadGate`).
- **The band** (#210, [[2026-11-24-detail-header-band]]): no top bar and no title. `StoreBand` (`STORE_HEADER_TAG`) is
  one brand-colour band from the top of the screen, the status bar's area included, and keeps clear of the system bars
  as a top app bar does (`TopAppBarDefaults.windowInsets`). Back sits in its start corner, Edit and Delete in its end
  one, in a 48dp row. Between them, centred across the band with the same inset on both sides
  (`BAND_LOGO_SIDE_INSET`, the end corner's two buttons), is a `BAND_LOGO_HEIGHT` (128dp) box whose top lines up with
  the icons' top (12dp into the row) and 16dp of band below it: the band is the status bar plus 156dp, about 180dp on a
  phone. On a phone in landscape (#234, [[2026-12-03-landscape-card-band]]) the band is only the 48dp row: the box is
  `SLIM_BAND_LOGO_HEIGHT` (40dp) tall, centred in the row (`isPhoneInLandscape()`, `ui/ScreenEffects.kt`; a short
  portrait window keeps the full band). Tests: `onAPhoneInLandscape_theBandIsOneSlimRow_withA40dpLogoCentredBetweenTheButtons`,
  `onAPhoneInLandscape_aStoreWithoutALogo_showsItsInitialsInTheSlimBand`, `aShortPortraitWindow_keepsTheFullBand`, `aTabletInLandscape_keepsTheFullBand_andTheTitleOnTwoLines`. There the sheet's label and store name share one line, label first, each
  cut short with "…" rather than wrapped (`OneLine`: neither is cut below half the line while the other leaves it room;
  `onAPhoneInLandscape_aLongStoreName_takesTheRoomAShortLabelLeaves_onOneLine`), and the barcode's surface sits 16dp (`Spacing.l`) below them, not 24dp: on a
  360dp-tall phone with its status and navigation bars, a 1D barcode and the number are on screen without a scroll
  (`onAPhoneInLandscape_theLabelAndStoresName_shareOneLine_labelFirst_16dpAboveTheBarcode`,
  `onAShortPhoneInLandscape_a1dBarcodeAndTheNumber_areAboveTheNavigationBar`, both with real text measuring: Robolectric's
  default fonts make each line about 12dp taller than a device's). The box holds the store's logo when the user gave it one (#151,
  [[2026-11-13-user-supplied-store-logos]]): a `CardPhoto` file through `hiltImageLoader()` ([[coil-image-loading]]),
  `STORE_LOGO_TAG`, drawn the way the user chose for the store (`StoreLogoImage`, #240, [[store-logo]]; test:
  `DetailScreenTest.aLogoInSingleColour_isDrawnInItsColour_inTheBand`, `aRecolouredLogo_isDrawnInItsColour_inTheBand`,
  `anOutlinedLogo_isDrawnInARing_inTheBand`; Recolour and the Outline's colour follow the stored store's colour, which the band shows once the card has loaded). A store without a logo, or whose logo can't be loaded or whose file is missing
  (`CardPhotos.withoutMissing` in `DetailViewModel`), shows its initials as its tile draws them (`StoreInitials` in
  `ui/CardTileFace.kt`, shared with `CardTileFace`), never its name. The sheet keeps the label and the store's name
  above the barcode. TalkBack reads the logo or initials as one heading with the store's name; the initials are kept
  out of it (`clearAndSetSemantics`, as the store picker's badge does), so it never spells them out. Before the card
  loads, and for a card that is gone without ever loading, the name is empty and there is no heading. Tests: `DetailScreenTest.underAShortStatusBar_theBand_holdsItsButtonsInTheTopCorners_andA128dpLogoCentredBetweenThem`,
  `underATallStatusBar_theBand_holdsItsButtonsInTheTopCorners_andA128dpLogoCentredBetweenThem`,
  `thereIsNoTopBarTitle_theStoresNameIsShownOnlyOnTheSheet`, `aStoresLogo_isShownInTheBand_inPlaceOfItsInitials`,
  `aStoreWithoutALogo_showsItsInitialsInTheBand_notItsName`, `aLogoThatCantBeLoaded_showsTheStoresInitials`,
  `aLogoWhoseFileIsMissing_showsTheStoresInitials`, `talkBack_readsTheBand_asAHeadingWithTheStoresName_overItsInitials`,
  `talkBack_readsTheBand_asAHeadingWithTheStoresName_overItsLogo`, `beforeTheCardHasLoaded_theBandIsNoEmptyHeading`,
  `theBarcode_isAGroupOfItsOwn_insetFromTheSheet` (the sheet's order). Until 2026-11-25 (#210) a 64dp top bar titled
  with the store's name sat over a 200dp header with the logo or the name.
- The brand colour is parsed with `toBrandColorOrNull()`. An empty or malformed colour falls back to `surfaceVariant`
  instead of crashing ([[empty-brand-color-crash]], resolved). Tests: `DetailScreenTest.anEmptyStoredColour_fallsBackToSurfaceVariant`,
  `aMalformedStoredColour_fallsBackToSurfaceVariant` (the stored colour); `emptyStoreColor_doesNotCrash` and
  `malformedStoreColor_doesNotCrash` (the route's, which is drawn only before the card loads). The colour's source:
  `beforeTheCardHasLoaded_theBand_isInTheRoutesColour`,
  `aStoresNewColour_isShownOnTheOpenCard_inTheBand`; end to end
  `AppNavigationTest.aCustomStoresNewColour_isShownOnItsOpenCard_onReturnFromThePicker`.
- The band's initials and its Back, Edit and Delete icons: black or white, whichever contrasts more with the brand
  color (`contrastingTextColor()`, the tile's rule, [[card-list]]). Until 2026-10-28 the header's text was white below
  a luminance of 0.5, which put white on mid tones where black reads better; until #210 the top bar drew its icons in
  `onSurfaceVariant`. Tests: `DetailScreenTest.onADarkBrandColour_theBandsButtonsAreWhite`,
  `onALightBrandColour_theBandsButtonsAreBlack`.
- **Status bar icons** (#233): the band runs behind the status bar, so its clock and battery icons follow the same rule:
  dark on a light brand colour, light on a dark one, in light and dark mode alike (`StatusBarIcons(dark)` in
  `app/src/main/java/app/bdaniel/loyscan/ui/ScreenEffects.kt`, through `WindowCompat.getInsetsController`). It follows
  the colour the band shows (the route's, then the stored one). Scan mode draws them dark on its white, the photo
  viewer light on its black; closing either gives the card's back. Like full brightness it holds while the destination
  is resumed: the icons change once the enter transition has finished, and the window's own appearance (the theme's,
  from `enableEdgeToEdge()` in `MainActivity`) comes back as soon as the card is paused (Back, Edit, home), while the
  band is still sliding away. Until #233 they followed the app theme, so a yellow band in dark mode had light icons.
  Tests: `DetailScreenTest.onALightBrandColour_theStatusBarIconsAreDark`, `onADarkBrandColour_theStatusBarIconsAreLight`,
  `aStoresNewColour_setsTheStatusBarIcons`, `scanMode_drawsDarkStatusBarIconsOnItsWhite_andClosingGivesTheCardsBack`,
  `thePhotoViewer_drawsLightStatusBarIconsOnItsBlack_andClosingGivesTheCardsBack`; `ScreenEffectsTest.statusBarIcons_…`;
  end to end `AppNavigationTest.inDarkMode_aLightCard_drawsDarkStatusBarIcons_andBackGivesTheAppsLightOnesBack`,
  `inLightMode_aDarkCard_drawsLightStatusBarIcons_andBackGivesTheAppsDarkOnesBack`.
- The number shown is `LoyaltyCard.displayNumber`: the number formatted by the store's card-number rule (for a
  scanned card, the core the rule recovers from the scan), or the raw number when there is no rule or no match
  ([[2026-10-12-data-model-v2]]). A GS1 scan (`BarcodeFormat.isGs1`: the `GS1_` formats, DataBar) with no matching rule is shown as printed under
  GS1 barcodes, `(01)09501101020917(10)12AB`; any other scanned content shows each run of control characters as a
  space ([[2026-10-21-gs1-scans-shown-as-hri]], #42).
- **A card left open counts a use** (#292; except right after adding or editing it, `Detail.countUse = false`, [[add-card]], [[edit-card]]):
  once the card screen has been resumed for 2 s in a row (`DetailViewModel.USE_DELAY`), `DetailViewModel` calls
  `LoyaltyCardRepository.recordUse(cardId)`, which adds 1 to `useCount` and sets `lastUsedAt` to now in one `UPDATE`
  (`LoyaltyCardDao.recordUse`). A misclick, or a card opened only to look at it, isn't a use at a till: until #292 the
  `init` counted every opening. `DetailScreen` drives it with `LifecycleResumeEffect` (`onResumed` starts the 2 s,
  `onPaused` cancels them), so it follows the `NavBackStackEntry` as full brightness does: it starts once the enter
  transition has finished, and a pause (Edit's form on top, Home, another app, a rotation) before 2 s counts nothing,
  and the next resume starts 2 s afresh. Back, a widget tap on another card (which closes this one, [[card-widget]]) and
  Delete (from its confirm, even while the screen stays resumed) end it; a delete that fails leaves the card, so the 2 s
  start again (at once if the screen is resumed, else on its next resume). A use that can't be written is logged with
  Timber rather than crashing the card, as a failed delete is (#49), and isn't tried again. Scan mode, the photo viewer and the delete
  dialog are part of the screen: the 2 s run on. Once per ViewModel, which outlives a rotation; the flag is set before
  the write, which runs `NonCancellable`, so a pause during the write can't count it twice (a restore after process
  death counts again). `updatedAt` is left alone: a use isn't an edit of the card. These fields feed the list's
  "most / recently used" sort (#7). Tests: `DetailViewModelTest.aUse_isCountedOnlyOnceTheScreenHasBeenResumedFor2s_onTheRoutedCardOnly`,
  `pausedBefore2s_countsNothing_andTheReturnStartsAFresh2s`, `closedBefore2s_countsNothing`,
  `deletedBefore2s_countsNothing_whileTheDeleteRuns`, `aDeleteThatFails_before2s_letsTheOpeningCountAfterAFresh2s`,
  `aDeleteThatFails_whileTheScreenIsPaused_waitsForTheNextResume`, `aUseThatCantBeWritten_doesNotCrashTheScreen`, `aSecond2s_afterAPauseAndAReturn_countsNothingMore`,
  `aPauseWhileTheUseIsBeingWritten_doesNotCountItAgain` (the fake's `recordUseGate` holds the call after its write),
  `aCardJustAddedOrEdited_countsNoUse_howeverLongItIsResumed`; `DetailScreenTest.aUse_isCountedOnceTheScreenHasBeenResumedFor2s`,
  `pausedBefore2s_countsNoUse_andTheReturnStartsAFresh2s`, `withScanModeOpen_the2sRunOn`,
  `withThePhotoViewerOpen_the2sRunOn`, `withTheDeleteDialogOpen_the2sRunOn` (time moves with the main looper:
  `idleFor`); end to end `AppNavigationTest.aCardLeftOpenFor2s_countsOneUse`,
  `editingACardAtOnce_countsNoUseWhileTheFormIsOpen_andBackStartsAFresh2s`, `aCardTurnedAfterItsUseCounted_countsNoSecondUse`.
- **The usage row** (#292): under the note and photos, last on the sheet (`UsageRow`, `USAGE_ROW_TAG`), the usage line
  in `bodySmall` at the start, wrapping when long, and **Reset usage** at the end. The line, from
  `DetailViewModel.usage` (`null`, so no row, before the card has loaded and once it is gone): "Not used yet" while
  `useCount` is 0 (also when an imported archive left a `lastUsedAt`), else "Used 3 times · last yesterday" ("Used
  once · …"), or "Used 3 times" alone for uses without a date (an archive). *last …* is `lastUse(at, now, zone)`
  (`domain/LastUse.kt`) by calendar day in the phone's zone, the `ZoneId` from `ClockModule` (the `Clock` stays UTC):
  "today", "yesterday", "2 days ago" … "6 days ago", then the short localised date (`FormatStyle.SHORT`: "11/25/26",
  "2026. 11. 25."); a use after now reads "today". It is worked out when the card emits, so it doesn't turn at
  midnight while the screen is open. TalkBack reads the line without its dot ("Used 3 times, last yesterday", the
  `_spoken` plurals). Being under the number, it moves neither the barcode nor the number. Scan mode, an overlay over
  the sheet, doesn't show it. Tests: `LastUseTest` (each pair of days on both sides of local midnight, winter and
  summer time); `DetailViewModelTest.usage_isNullBeforeTheCardHasLoaded_andOnceItIsGone`,
  `usage_withUsesAndADate_saysWhenInThePhonesZone`, `usage_withUsesButNoDate_hasNoWhen`,
  `usage_ofNoUsesWithAStrayDate_hasNoWhen_butIsResettable`; `DetailScreenTest.theUsageLine_saysHowOftenAndWhen_underTheNoteAndPhotos`,
  `theUsageLine_saysEachDay_onBothSidesOfLocalMidnight`, `inHungarian_theUsageLine_saysEachDay`, `aCardUsedOnce_saysOnce`,
  `aCardWithUsesButNoDate_saysOnlyHowOften`, `aCardWithNoUsesButAStrayDate_saysNotUsedYet`,
  `talkBack_readsTheUsageLine_withoutTheDot_andResetUsage_asAButton`, `theBarcode_keepsItsPlaceAndSize_asTheCardGetsUses`,
  `scanMode_showsNoUsageLine`, `beforeTheCardHasLoaded_thereIsNoUsageRow`, `aCardThatIsGone_hasNoUsageRow`,
  `atFontScale2_onANarrowScreen_inHungarian_theUsageRowFits`. The date literals are what the JVM's locale data gives.
- **Reset usage** (#292), at the end of the usage row, is enabled while there is anything to reset (`useCount` > 0 or a
  `lastUsedAt`, so it also clears a stray date). `DetailViewModel.resetUsage` → `LoyaltyCardRepository.resetUsage`: one
  `UPDATE` to 0 and null that leaves `updatedAt` alone (a reset isn't an edit), returning the usage before. It settles
  this opening's use: one still pending is cancelled, one already being written (its 2 s just up) is waited for so the
  reset clears it too, and none counts for the rest of the screen's life, even if a delete then fails (`usageReset`, kept apart from the flag a failed delete gives back). A Long snackbar, "Usage
  reset" with **Undo**, puts back the usage before (`restoreUsage`: only the two columns, so an edit in between is
  kept). The Undo is a `UsageUndo` held in the ViewModel, so a rotation shows the snackbar again; it is forgotten when
  the snackbar ends, when the screen is left (Edit covers it: a `DisposableEffect` unless
  `isChangingConfigurations`), a reset still being written then included, or when another Reset replaces it. An
  earlier snackbar that ends while a second Reset is written ends only its own Undo, so the second still offers one
  (review of PR #307, `DetailViewModelTest.theFirstSnackbarEnding_whileASecondResetIsWritten_leavesTheSecondItsUndo`); while
  scan mode is open the snackbar waits, as "Card added" does. A failed reset or Undo is logged, not a crash (#49).
  The card then sorts as never used ([[card-list]]). The same reset, for several cards at once, is in My cards'
  multi-select (More options → Reset usage, [[card-list]]). Tests: `LoyaltyCardDaoTest.resetUsage_…`, `setUsage_…`;
  `RoomLoyaltyCardRepositoryTest.resetUsage_readsBackAsNeverUsed_andReturnsTheUsageBefore`,
  `restoreUsage_putsBackBothColumns_andKeepsAnEditMadeInBetween`; `DetailViewModelTest.resetUsage_zeroesTheCard_andOffersUndoOfTheUsageBefore`,
  `undoReset_putsBackTheUsageBefore_andEndsUndo`, `aSecondReset_replacesTheUndo_andTheFirstOnesEndingLeavesIt`,
  `forgettingUndo_endsIt_andAnUndoOfAForgottenResetDoesNothing`, `leavingTheScreen_forgetsUndo_evenOfAResetStillBeingWritten`,
  `aResetWhileTheUseIsPending_cancelsIt_forTheRestOfTheScreensLife`, `aResetWhileTheUseIsBeingWritten_waitsForIt_soTheCardEndsUnused`,
  `aResetDuringADeleteThatFails_stillLetsNoUseCount`,
  `aResetThatFails_doesNotCrash_andOffersNoUndo`, `anUndoThatFails_doesNotCrash`;
  `DetailScreenTest.resetUsage_zeroesTheCard_andTheSnackbarsUndoPutsItBack`, `theUndoSnackbarEnding_forgetsUndo`,
  `theUndoSnackbar_waitsWhileScanModeIsOpen`, `leavingTheScreen_forgetsUndo`, `inHungarian_resettingUsage_saysSoInHungarian`;
  end to end `AppNavigationTest.resetUsage_survivesARotation_andUndoStillPutsItBack`.
- **Share card** (#25 slice 1, [[2026-12-24-shared-card-link]]), a text button under the usage row, the last thing on
  the card: it opens Android's share sheet with "<store, label>: a LoyScan card. Whoever opens this link can add it to
  LoyScan and use the card, with its points or benefits." and, on the next line, the card's link (`CardLink.of`,
  `app/src/main/java/app/bdaniel/loyscan/data/share/CardLink.kt`). It is off until the card has loaded, and for a card
  over the link's caps, which says "This card is too long to share as a link." under it (#25 review: a label or store
  name the forms allow can be longer than a link carries). In the sheet rather than the band, so the band's logo keeps its width between two buttons a side
  (#210) (inferred; the owner didn't choose the place). The share goes through `CardShare` (`ui/CardShare.kt`; the real
  `rememberCardShare` starts `Intent.createChooser` of an `ACTION_SEND` of `text/plain`). Tests:
  `DetailScreenTest.shareCard_sharesTheWarningAndTheCardsLink`, `shareCard_isOff_beforeTheCardHasLoaded`,
  `shareCard_isOff_forACardTooBigForALink`, `inHungarian_theSharedWarning_isInHungarian`;
  `ui/CardShareTest.aShare_opensTheShareSheet_withTheTextAsPlainText`. Opening the link: [[share-card]].
- **Show as QR** (#25 slice 2), beside Share card (a `FlowRow`: under it when a large font leaves no room): a dialog
  with the same link as a QR code (`cardLinkQrCode`, `ui/barcode/CardLinkQrCode.kt`, error correction L), as large as
  the dialog allows, not the card's 160dp matrix-code cap (#212, sized for a till; this one is for a phone's camera):
  square, in the height the warning leaves, so a phone in landscape still shows the warning (#25 review), black on
  white with its quiet zone, "Whoever scans this code can add the card to LoyScan and use it, with its points or
  benefits." under it, and Close. The screen is at full brightness already. Kept through a rotation; closed for good
  when the card goes, as the other overlays. Off before the card loads and with no link; for a card with a link over a
  QR code's 2,953 bytes, off with "This card's link is too long for a QR code." under it, while Share card stays on.
  The link and its code are worked out once a card (`remember`). Tests:
  `DetailScreenTest.showAsQr_opensADialog_whoseCodeReadsAsTheCardsLink_withTheWarning` (the dialog's pixels decoded with
  ZXing against a link encoded by hand), `theQrDialog_onAPhoneInLandscape_showsTheWarning_andACodeThatStillReads`, `theQrDialog_closesBackToTheCard`,
  `theQrDialog_staysOpenThroughARotation`,
  `aCardGoneWhileTheQrDialogIsOpen_closesIt_forGood`,
  `showAsQr_isOff_forACardWhoseLinkIsTooLongForAQrCode_andSaysWhy_whileShareStaysOn`,
  `showAsQr_isOff_forACardTooBigForALink_withoutTheQrReason`, `showAsQr_isOff_beforeTheCardHasLoaded`,
  `inHungarian_theQrDialog_isInHungarian`, `inHungarian_theQrReason_isInHungarian`,
  `atFontScale2_onANarrowScreen_inHungarian_theShareButtonsAndTheQrReasonFit`,
  `atFontScale2_onANarrowScreen_inHungarian_theQrDialogsTextsFit`; the code itself
  `ui/barcode/CardLinkQrCodeTest`.
- **Barcode:** below the label and store name, a group of its own 24dp below them (16dp on a phone in landscape, #234) ([[design-system]], #108), on a white
  surface with the theme's medium corners and 16dp padding in both themes (`DetailScreenTest.theBarcode_isAGroupOfItsOwn_insetFromTheSheet`). The number
  follows 12dp under it, and the note and photos form the next group; the barcode
  carries its own quiet zone ([[zxing-core]]). `BarcodeEncoder` encodes `barcodeContent` in `barcodeFormat`, falling back to `CODE_128`, then QR (GS1 data: `GS1_128`, then GS1 QR)
  ([[zxing-core]]), and a 1D barcode wider than 592 modules counts as one the format can't hold
  ([[2026-12-03-linear-barcode-width-limit]]). When `encode` returns `null`, content too long even for QR (over 7089
  digits or 2953 bytes, #36, #285), the card shows "This number is too long to show as a barcode." where the barcode
  would be, and the number under it as usual; scan mode can't be opened. Empty content (a card not loaded yet) shows
  neither. Tests: `DetailScreenTest.contentTooLongForAnyBarcode_showsTheNumberAndSaysTheBarcodeCantBeShown`,
  `inHungarian_contentTooLongForAnyBarcode_saysSoInHungarian`, `cardWithNothingToEncode_showsNoBarcode`. 1D barcodes are 120dp high across the card; 2D ones keep
  their aspect ratio. A matrix code (`EncodedBarcode.isMatrixCode`: QR, Data Matrix, Aztec and their GS1 forms, of the
  format drawn, so a fallback to QR counts) is at most 160dp wide (`CARD_MATRIX_CODE_WIDTH`, about 25 mm), centred on
  the surface, or the available width on a narrower screen; PDF417, a stacked code, keeps the full width (#212). At
  full width (about 300dp on a phone) a till's scanner had to be held farther off to read a QR code. ZXing picks the
  smallest Data Matrix symbol, rectangular ones included, so a Data Matrix can be wider than high: the cap is on its
  width. The 160dp hasn't been tried at a till yet, nor with a long QR code (more modules, so smaller ones): #212.
  On a phone in landscape (#234, [[2026-12-03-landscape-card-band]]) a matrix code is smaller where 160dp wouldn't
  leave the number on screen: `landscapeCodeMaxSize` takes the sheet's visible height (a `BoxWithConstraints` around
  the sheet) less the rest of the landscape layout, line heights from the type scale, and keeps the result between
  `LANDSCAPE_CODE_MIN_SIZE` (96dp, about 15 mm) and 160dp. On a 360dp-tall phone that is about 128dp; at a
  large font or on a shorter screen it stops at 96dp and the number scrolls. No size under 160dp has been tried at a
  till, so a landscape QR code on a short phone is a device check. Tests:
  `onAShortPhoneInLandscape_aQrCodeShrinksToFit_andTheNumberIsAboveTheNavigationBar`,
  `onATallerPhoneInLandscape_aQrCodeKeepsItsFull160dp`, `onAVeryShortScreenInLandscape_aQrCodeStopsShrinkingAt96dp`.
  The same size caps a PDF417's height there (it keeps its proportions, so it is narrower than the surface), as at full
  width it would be far taller: `onAShortPhoneInLandscape_aPdf417IsKeptLowEnough_forTheNumberToBeAboveTheNavigationBar`.
  The sheet's 16dp bottom padding isn't counted, so on a 360dp-tall phone the number ends right above the navigation bar.
  Tests: `DetailScreenTest.aQrCode_isAtMost160dpWide_centredOnItsWhiteSurface`, `aDataMatrix_isAtMost160dpWide`,
  `onAScreenNarrowerThanTheCap_aQrCodeFitsTheWidth`, `aLinearBarcode_keepsTheSurfacesFullWidth`,
  `aPdf417_keepsTheSurfacesFullWidth`; `BarcodeEncoderTest.matrixCodes_areQrDataMatrixAndAztec_withTheirGs1Variants`,
  `aCardFallingBackToQr_isAMatrixCode`. Its content description is "Barcode".
- **Fallback note:** when the barcode is drawn in a format other than the card's `barcodeFormat`, a `bodySmall` line
  under it names the format drawn, e.g. a DataBar card shows "Shown as GS1-128" (#35, #45). The name is
  `barcodeFormatName(format)` (`ui/BarcodeFormatName.kt`): `BarcodeFormat.displayName`, with the QR names translated (#72). A card drawn in its own format shows no note. Tests:
  `DetailScreenTest.cardDrawnInAFallbackFormat_namesTheFormatDrawn`, `contentNotEvenCode128CanHold_namesQrAsTheFormatDrawn`,
  `cardDrawnInItsOwnFormat_showsNoFormatNote`.
- **Encoded number note** (#54): when the barcode holds other data than the card's `barcodeContent`, a `bodySmall`
  line under it says what it holds: "Barcode encodes 5901234123457" ("A vonalkód tartalma: …", `barcode_encodes`).
  Today that is only a typed EAN-13, EAN-8, UPC-A or UPC-E number one digit short (kept by "Save anyway", or from an
  import), which ZXing completes with the check digit it computes (`EncodedBarcode.content`, [[zxing-core]] → Quirks).
  The comparison is with the content, not the number shown: a rule's display pattern, GS1 `(01)…` text and GS1-128's
  FNC1 are no different number. A fallback encodes the content as it is, so the two notes never show together. Like
  the fallback note, the extra line isn't counted in the landscape barcode sizing (#234). Tests:
  `DetailScreenTest.aNumberOneDigitShort_namesTheNumberTheBarcodeEncodes`,
  `inHungarian_aNumberOneDigitShort_namesTheNumberInHungarian`, `aFullLengthEan13_showsNoEncodesNote`,
  `aNumberFormattedByTheStoresRule_showsNoEncodesNote`, `scannedGs1_128Card_isDrawnAsGs1_128_withNoFormatNote`
  (the rule-formatted and GS1-128 ones are guards, seen red against a comparison with `displayNumber`).
- **Scan mode shows no fallback note** (product choice, 2026-10-16, #37): it stays barcode and number only. The note
  is for the user, who has just seen it on the detail card they opened scan mode from. Whether tills accept a
  fallback barcode is unknown ([[zxing-core]]); if one rejects it, the cashier keys in the number shown below the
  barcode. The space goes to the barcode. Test:
  `DetailScreenTest.scanMode_forAFallbackCard_showsNoFormatNote`. Nor the encoded number note (#54):
  `scanMode_forAShortEanCard_showsNoEncodesNote`.
- **Number:** `displayNumber` in `headlineMedium` below the barcode. A tap copies it to the clipboard exactly as
  shown, rule spacing included (product choice, 2026-10-15). Android 13+ confirms the copy itself; on 10–12 a toast
  says "Number copied".
- **Note** (#9): the card's note, when it has one, in `bodyMedium` under the number, start-aligned and on as many
  lines as it has (`CARD_NOTE_TAG`). It is read-only here: it is written in the card form, through Edit ([[add-card]],
  [[edit-card]]; product choice, 2026-10-30: one way to change a card). Under the number so the barcode keeps its
  place at the top; scan mode doesn't show it. Tests: `DetailScreenTest.showsTheCardsNote_underTheNumber`,
  `aCardWithoutANote_showsNone`, `scanMode_showsNoNote`; end to end
  `AppNavigationTest.aNoteWrittenInTheCardForm_isShownOnTheCard_andKeptByTheNextEdit`.
- **Photos** (#10): under the note, the card's front and back photos, each half the card's width in the card's
  proportions (a single photo keeps that size). A tap ("Show full screen") lays `PhotoViewer` over the whole screen:
  the photo whole on black. A tap or Back closes it, and it stays open through a rotation (`rememberSaveable`). Scan
  mode doesn't show them. A photo whose file is missing (deleted or otherwise lost) isn't shown (#87, [[card-photos]]).
- The card's content scrolls vertically when it doesn't fit.
- **Rotation:** the only screen that turns with a phone; every other screen is held in portrait on a phone
  ([[2026-10-28-portrait-on-phones]], `AppNavigationTest.onAPhone_onlyTheCardRotates`).
- **Full brightness:** `FullBrightness()` (`app/src/main/java/app/bdaniel/loyscan/ui/ScreenEffects.kt`) sets the
  window's `screenBrightness` to `BRIGHTNESS_OVERRIDE_FULL` while the detail destination is resumed and puts the
  window's previous value back on pause (home, app switch) and when the screen leaves composition (back). It follows
  the `NavBackStackEntry`'s lifecycle, so it only brightens once the enter transition has finished. Tests:
  `ScreenEffectsTest`, `DetailScreenTest`, `AppNavigationTest.detailsFullBrightness_isRestoredOnBack`.
- **Scan mode:** a double-tap on the barcode (or the accessibility action "Show full screen") lays `ScanMode` over
  the whole screen, status bar included: white, the barcode as large as fits inside 24dp padding (a matrix code too,
  unlike its 160dp on the card, #212) with the number
  below it in black (no note). 2D: square modules, height-bound in landscape so the number keeps its room. 1D in
  landscape: full width, 200dp high. 1D in portrait (the overlay taller than wide, `BoxWithConstraints`), #34: the full
  width and all the height the number leaves, and `barcodeRects` runs the barcode down that long side, turned a quarter
  with its start at the top, whole-pixel modules and its quiet zone; the number stays horizontal under it. Tests:
  `DetailScreenTest.scanMode_inPortrait_runsA1dBarcodeAlongTheLongSide`, `scanMode_inLandscape_drawsA1dBarcodeAcrossTheWidth`,
  `scanMode_inPortrait_keepsA2dBarcodeSquare`, `scanMode_inLandscape_keepsTheNumberUnderA2dBarcode`, `BarcodeLayoutTest.linear_inATallArea_…`. It keeps the screen on (`KeepScreenOn()`, `FLAG_KEEP_SCREEN_ON`, same
  resumed-only rule as the brightness). A tap anywhere or back closes it. Its open state survives rotation
  (`rememberSaveable`).
  Its content, and the photo viewer's, keeps inside the system bars (`WindowInsets.safeDrawing`, #108): at a large font
  the number sat under the navigation bar (`DetailScreenTest.scanMode_andThePhotoViewer_stayAboveTheNavigationBar`).
- Back arrow → `directions.toBack()` → `navigateUp()`. The Edit icon opens the card form for this card
  (`directions.toEdit(cardId, storeId)`, [[edit-card]]); it is disabled until the card has loaded. Edit and Delete are
  not shown once the card is gone (#67).
- **Delete** (#8): the band's Delete icon asks "Delete this card?" ("It is removed from this phone for good.").
  "Cancel" or a tap outside closes the dialog. "Delete" calls `DetailViewModel.delete()` →
  `LoyaltyCardRepository.delete(id)` (`deleteAll` for one id: `LoyaltyCardDao.deleteReturningPhotos`, one transaction
  that reads the card's photo names and deletes the row, then the photo files go, [[card-photos]]), and once it is gone
  (`Deletion.DELETED`; the enum in `Deletion.kt` is shared with deleting a custom store, [[edit-store]]) the screen goes back (`directions.toBack()`, to the list). Until then the card stays on screen:
  the card flow skips the `null` a deleted card emits, and the card isn't reported as gone while its own delete runs
  or once it is done (#67). A failed delete (the repository throws) is logged with Timber,
  and the dialog says "The card couldn't be deleted. Try again."; "Delete" tries again (as a failed save does, #49).
  Closing the dialog forgets the failure (`dismissDeletion`), and a delete already under way or done isn't repeated.
  Tests: `DetailViewModelTest.delete_…`, `DetailScreenTest.deleteAction_…`, `confirmingDelete_…`,
  `aDeleteThatFails_…`, `AppNavigationTest.deletingACard_afterConfirming_returnsToTheListWithoutIt`.
  **Back during the delete** (#65): the card is still deleted (`withContext(NonCancellable)`), and `toBack` goes back
  only while the card's own back-stack entry is current (`detailDirections(entry)`), so it can't leave a card opened
  since ([[2026-10-28-save-navigates-after-back]]). Tests: `DetailViewModelTest.aDeleteStillRunningWhenTheCardCloses_…`,
  `AddCardDirectionsTest.aCardDeletedAfterBack_leavesACardOpenedSinceAsItIs`.
- **Right after adding** (`Detail.added`), a snackbar says "Card added" and offers "Add another", once
  ([[add-card]], #6).
- **Language** (#72): every text on the card screen, its dialogs, scan mode and the photo viewer is a string resource,
  in English or Hungarian by the phone's language; the card's own data isn't translated. The barcode format's name is
  ("Megjelenítve: QR-kód") only for the QR formats; the others are proper names ([[2026-11-09-ui-language]]). The delete dialog uses the list's plurals for one card. Tests:
  `DetailScreenTest.inHungarian_everyTextOnTheCard_isTranslated`, `onAndroid12OrOlder_copyingTheNumber_saysSo`,
  `inHungarian_copyingTheNumber_saysSoInHungarian`, `inHungarian_contentNotEvenCode128CanHold_namesQrInHungarian`,
  `ui/BarcodeFormatNameTest`.
- The whole `Scaffold` is the shared element `card/{id}` — [[card-transition]].

## Not implemented (as of 2026-10-30)

- (Corrected 2026-11-03: this listed deleting a card's photo files, done since in #10: [[card-photos]]. Corrected
  2026-10-30: it also listed picking another store and deleting several cards, done since in #8 and #7: [[edit-card]], [[card-list]].)

## Known issues

- [[shared-element-key-from-async-state]] (resolved, #16) — the shared key used the ViewModel's card id, which is
  empty until Room emits; it now comes from the route.
