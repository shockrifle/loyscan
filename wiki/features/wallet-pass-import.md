# Wallet pass import

An Apple Wallet pass (`.pkpass`) opened with LoyScan, or shared to it, starts adding a card; a bundle of passes
(`.pkpasses`) lists them first. LoyScan says "Reading the pass…", reads the pass's barcode, and opens the store picker
holding it as a scan, as a shared picture does ([[share-picture]]). The user picks a store, or "Other card",
and saves the card on the card form. The pass's name, colour and logo pre-fill "Other card"'s new store, and its
description the card's label. Issue [#22](https://github.com/shockrifle/loyscan/issues/22). The choices and why, slice by
slice: [[2026-12-19-wallet-pass-import]].

**Entry points** (under `app/src/main/java/app/bdaniel/loyscan/`):
- `app/src/main/AndroidManifest.xml`: two filters on `ShareActivity` (not on the "Set as store logo" alias), `VIEW`
  and `SEND` of `application/vnd.apple.pkpass` and `application/vnd.apple.pkpasses` (a bundle).
- `MainActivity.kt`: `Intent.sharedPass()` and the `sharedPasses` channel (`onCreate`; `onNewIntent` passes a pass on
  to a task of its own with `forwardToATaskOfItsOwn`, as a picture, #83); `AppNavigation` opens it.
- `data/pass/WalletPass.kt`: `readPassFile`, `PassScan` (a bundle's `PassScan.Bundle` of `BundledPass`es), the caps.
  `data/pass/PassReader.kt`: `PassReader`, `ContentPassReader` (bound in `di/PassReaderModule.kt`).
- `SharedPassScreen.kt`, `SharedPassViewModel.kt`; route `SharedPass(uri)`, `openSharedPass` and `sharedPassDirections`
  in `Navigation.kt`. The layout is the shared picture's (`SharedFileScreen`); `SharedPassDirections` also hands on the
  pass's `PassDetails`, which the store picker holds as `passName`, `passColor`, `passLabel` and
  `passLogo`; "Other card" hands them on to `CustomStore`, a picked store only the label. A bundle's list is
  on the same screen (`PassBundleList`, in the shared `SharedFileScaffold`), and `toBundledPass` opens the picker for
  a pass picked from it.

## Behaviour

- **What reaches LoyScan.** Opening a file of type `application/vnd.apple.pkpass` (`VIEW`; its data, with or without
  a type in the intent) or sharing one (`SEND`; its stream). Only a `content://` URI is taken, and an intent reopened
  from recents or a recreated activity doesn't start the flow again; a pass still waiting behind the app lock is opened
  after the unlock all the same ([[app-lock]], #364). A bundle (`application/vnd.apple.pkpasses`) reaches
  it the same ways (below); `application/octet-stream` doesn't. Tests:
  `ShareIntentTest.openingOrSharingAPass_resolvesToTheShareActivity_only`, `anOctetStreamFile_doesNotResolveToLoyScan`, `anOpenedPass_isItsData_withOrWithoutAType`,
  `aSharedPass_isItsStream`, `aPassIsNoPicture_andAPictureIsNoPass`, `aPassAtAFileUri_isNoPass`,
  `aPassReopenedFromRecents_isNoPass`, `anOpenedPassForwardedToALoyScanOfItsOwn_isTheSamePass_withTheReadGrantPassedOn`;
  `ShareToLoyScanTest.aPassReachingTheOpenLoyScan_keepsItsForm_andOpensInALoyScanOfItsOwn`,
  `aPass_afterTheActivityIsRecreated_keepsItsPicker_andIsNotReadAgain`.
- **The barcode.** The first of `pass.json`'s `barcodes` whose format is QR, PDF417, Aztec or Code 128 and whose
  `message` isn't blank nor over 4,296 characters (`MAX_PASS_MESSAGE_LENGTH`: a version 40 QR code's alphanumeric
  capacity; a longer one would travel in the routes and saved state, found in review), else the legacy `barcode`; the message as written, whatever `messageEncoding` says. Tests:
  `data/pass/WalletPassTest` (`theFirstBarcode_isTheScan`, `eachWalletFormat_mapsToItsBarcodeFormat`,
  `aBarcodeOfUnknownFormat_isSkippedForTheNext`, `aBlankMessage_isSkippedForTheNext`,
  `aMessageLongerThanTheLargestQrCode_isSkippedForTheNext`,
  `withoutBarcodes_theLegacyBarcodeIsUsed`, `barcodes_winOverTheLegacyBarcode`,
  `anAccentedMessage_isKeptAsWritten_whateverItsMessageEncoding`, `aPassJsonStartingWithAByteOrderMark_isRead`).
- **The flow.** `SharedPass(uri)` opens over the card list, in place of anything above it. Its barcode replaces it with
  the store picker holding the scan (`StorePicker(scannedContent, scannedFormat)`), so Back from the picker returns
  to the list; the picker's "Suggested" stores and the card form after it work as after a shared picture. The result
  is kept in the entry's `SavedStateHandle`, so the pass isn't read again after process death (a read still running
  then is read again). Tests: `AddCardDirectionsTest.aPass_opensOverTheList_whateverWasOpen`,
  `aPassScan_replacesThePassWithThePickerHoldingTheScan`, `backFromAPass_returnsToTheList_andAScanReadAfterIt_leavesTheUserThere`;
  `SharedPassViewModelTest`; `ShareToLoyScanTest.openingAPass_opensThePickerHoldingItsBarcode_withTheStoresItsRuleReads_andBackReturnsToTheList`.
- **Problems.** Each says so with "Enter the number by hand", which opens the picker for a number typed by hand
  (`StorePicker(manualEntry = true)`): a pass with no barcode LoyScan can show; a file that isn't a pass (not a zip,
  cut off, over 10 MiB, inflating past 10 MiB, or without a top-level `pass.json` object of at most 1 MiB); one that
  can't be opened (missing, the grant gone, the provider failing midway); one that takes longer than 30 s to open and
  read. Tests: `SharedPassScreenTest`, `AddCardDirectionsTest.enterByHandOnAPass_replacesItWithThePickerForANumberTypedByHand`,
  `ShareToLoyScanTest.aFileThatIsNotAPass_saysSo_andTheNumberCanBeTypedForAPickedStore`, `data/pass/WalletPassTest`
  (the `…_isNotAPass` tests, `aReadFailingMidway_isAnIOException_notANotAPass`), `data/pass/ContentPassReaderTest`.
- **Name, colour and label** ([[2026-12-19-wallet-pass-import]] → Slice 2). `readPassFile` also returns
  `PassDetails`: `organizationName` and `description`, each looked up as a key in the pass's
  `<lang>.lproj/pass.strings` (`parsePassStrings`, UTF-8 or UTF-16) for the phone's languages (`LocaleListCompat`, not
  LoyScan's own; per language the full tag, then each shorter prefix; the first language whose file has the key), else
  as written; trimmed, blank as none, cut to 100 and 500 UTF-16 units without splitting a character; and
  `backgroundColor` `rgb(r, g, b)` as `#RRGGBB`. They travel with the barcode, and with "Enter the number by hand" after
  a pass without one (not after a file that gave no pass): `StorePicker.passName`/`passColor`/`passLabel`, then
  `CustomStore`'s same three, and `CardForm.passLabel` (not `label`, which is the form's own saved-state key). "Other
  card" opens the new-store form with the name and the custom-store hue nearest the pass's in Lab
  (`CustomStoreViewModel.nearestColor`, over `lab` in `ui/LogoTreatments.kt`; white and black aren't in that search,
  `nearestColor_isTheCustomStoreColourNearestInLab`). A neutral colour (Lab chroma under 5) is white from L* 90, black
  up to L* 20, and the default blue between (#340: `aNeutralPassColour_isWhiteOrBlackByItsLightness_orTheDefaultBetween`,
  `createUntouched_forAWhitePass_savesAWhiteStore`); a picked or suggested store keeps its
  own. The card form opens with the label whichever way the store was reached. Untouched, these are the forms' opening
  values, so Back doesn't ask ([[2026-11-26-unsaved-changes-on-back]]). Tests: `data/pass/PassStringsTest`;
  `data/pass/WalletPassTest` (`theNameColourAndLabel_areRead_asWritten`, `theTexts_areLookedUpInThePhonesLanguage`,
  `thePhonesLanguages_areTriedInOrder_untilAFileHasTheKey`, `aFullTag_winsOverItsBareLanguage`,
  `theName_isCutTo100Characters_andTheLabelTo500`, `aCut_doesNotSplitACharacterInTwo`,
  `aRgbBackgroundColour_isItsHex_andAnythingElseIsAbsent`, `aPassWithoutAUsableBarcode_stillHasItsDetails`, …);
  `data/pass/ContentPassReaderTest.theAppsReader_readsInThePhonesLanguages`;
  `SharedPassScreenTest.enterByHand_afterAPassWithoutABarcode_handsOnItsDetails`,
  `enterByHand_afterAFileThatIsNotAPass_handsOnNoDetails`;
  `SharedPassViewModelTest.afterProcessDeath_aPassesDetailsAreKept_withItsBarcode_orWithoutOne`;
  `AddCardDirectionsTest.aPassScan_withDetails_givesThePickerTheirNameColourLabelAndLogo`,
  `pickingAStore_forAPass_givesTheCardFormItsLabel_withTheScanOrByHand`,
  `otherCard_forAPass_givesTheNewStoreFormItsNameColourLabelAndLogo_withTheScanOrByHand`,
  `createOrUseStore_onAPassesNewStoreForm_givesTheCardFormItsLabel`;
  `CustomStoreViewModelTest.nearestColor_isTheCustomStoreColourNearestInLab`,
  `aPassesNameAndColour_openTheNewStoreForm_fromItsFirstState`, `createUntouched_savesThePassesNameAndNearestColour`,
  `anUntouchedPassNameAndColour_areNoChange_butAnEditIs`; `CardFormViewModelTest.aPassesLabel_isTheNewCardsLabel_andIsSaved`,
  `anUntouchedPassLabel_isNoChange_butAnEditIs`;
  `ShareToLoyScanTest.aPassesNameColourAndLabel_preFillOtherCard_andTheCardIsSavedWithTheLabel`.
- **Logo** ([[2026-12-19-wallet-pass-import]] → Slice 3). `readPassFile` also returns the pass's top-level
  `logo@3x.png`, `logo@2x.png` and `logo.png`, in that order (`.lproj` folders and other folders ignored, one over
  `MAX_PASS_LOGO_BYTES`, 1 MiB, left out), and `ContentPassReader` stores the first that is a picture with
  `CardPhotos.storePassLogo`: whole in the middle of a transparent square, at most 512 px a side, decoded sampled down
  (`encodeSquareLogo` in `app/src/main/java/app/bdaniel/loyscan/data/photos/CardPhotoEncoding.kt`). Its name is
  `PassDetails.logo`, kept with the other details after process death; a pass whose logos aren't pictures has none and
  is still read. Tests: `data/pass/WalletPassTest` (`theLogos_areTheTopLevelLogoFiles_largestScaleFirst`,
  `aLogoInALanguageFolderOrAnotherFolder_isIgnored`, `aLogoOverItsCap_isIgnoredForTheNext_andThePassStillRead`,
  `aFileThatIsNotAPass_hasNoLogos`); `data/pass/ContentPassReaderTest` (`theFirstLogoThatStores_isTheDetailsLogo`,
  `aPassWhoseLogosDontStore_hasNoLogo_andIsStillRead`, `aPassWithoutABarcode_stillGetsItsLogo`,
  `aFileThatIsNotAPass_storesNoLogo`, `theAppsReader_storesThePassesLogo_asASquareLogo`);
  `data/photos/FileCardPhotosTest` (`storePassLogo_storesAWideLogoWhole_inTheMiddleOfATransparentSquare`,
  `storePassLogo_padsATallLogo_leftAndRight`, `storePassLogo_ofALargePicture_decodesItSampledDown_notWhole`,
  `storePassLogo_ofBytesThatAreNotAPicture_throws_andLeavesNoFile`);
  `SharedPassViewModelTest.afterProcessDeath_aPassesDetailsAreKept_withItsBarcode_orWithoutOne`.
  "Other card" opens the new-store form holding it as its logo (`CustomStore.passLogo`, put in the form's held logo once,
  `PASS_LOGO_HELD`), so Remove logo, a picked picture and Remove background with Undo work on it as on any held logo;
  untouched, it is no change for Back. The form doesn't own the file (`CustomStoreViewModel.discardOwned`): Discard,
  "Use <store>", a replacement or a second cut leave it, so "Other card" again from the same pass still has it, and
  Create gives the store a copy (`CardPhotos.stagePhoto`; a failed Create deletes the copy). A picked store keeps its own
  logo. Tests: `AddCardDirectionsTest.otherCard_forAPass_givesTheNewStoreFormItsNameColourLabelAndLogo_withTheScanOrByHand`;
  `CustomStoreViewModelTest` (`aPassesLogo_opensTheNewStoreForm_inItsLogoSlot`,
  `createUntouched_savesACopyOfThePassesLogo_withItsTreatment`, `aPickedLogo_replacesThePassesLogo_withoutDeletingIt`,
  `removeLogo_dropsThePassesLogo_withoutDeletingIt_evenAfterProcessDeath`,
  `anUntouchedPassLogo_isNoChange_butRemovingOrCuttingItIs`,
  `aCutOfThePassesLogo_thenCreateDiscardOrASecondCut_keepsThePassesLogoFile`,
  `discard_keepsThePassesLogo_andASecondNewStoreFormFromThePassStillHasIt`,
  `aSweptPassLogo_opensTheFormWithNoLogo_andCreateSavesNone`,
  `aFailedCreate_deletesItsCopy_andKeepsThePassesLogo_forTheNextTry`);
  `ShareToLoyScanTest.aPassesLogo_isTheNewStoresLogo_afterOtherCardAndCreate_andThePassKeepsItsOwn`,
  `aPickedStore_keepsItsOwnLogo_afterAPassWithALogo`.
- **Bundles** ([[2026-12-19-wallet-pass-import]] → Slice 4). The reader tells a bundle from a pass by what
  it holds, not by its type: a file without a top-level `pass.json` whose top-level `*.pkpass` entries (any letter
  case) are passes. Each is read by the rules above, one level deep (`BundleEntry`); entries that aren't passes, a
  bundle inside it and other entries are skipped; its first 20 passes (`MAX_BUNDLED_PASSES`) count. The whole bundle
  shares the file caps (10 MiB, 10 MiB inflated, every entry drained through the count) and the 30 s, and any failure
  of its own file makes it "not a pass"; at most 10 MiB of logos (`MAX_BUNDLE_LOGO_BYTES`) are kept while it is read.
  Each listed pass's logo is stored as a single pass's. A bundle of one is that pass all the way; one of none is "not a
  pass". Two or more are listed on the pass screen: name over description, one alone, or "Pass N" ("Wallet-kártya N").
  A tapped one opens the store picker above the list (`toBundledPass`), with its barcode or for a number typed by hand,
  and its details as a single pass's, so Back returns to the list. The list is kept in the saved state as one string
  list a field (`bundle.contents`, …), not read again. Tests: `data/pass/WalletPassTest` (`aBundle_isItsPasses_inTheZipsOrder`,
  `onlyTopLevelPkpassEntriesThatArePasses_areABundlesPasses_inAnyLetterCase`,
  `aBundle_listsItsFirst20Passes_countingOnlyPasses`, `aBundleOfOnePass_isThatPass_withItsLogos`,
  `aBundleWithoutAPass_isNotAPass`, `aBundlesLogos_keptPast10MiB_areDropped_andThePassStillListed`,
  `aBundlesPasses_inflatingPast10MiBTogether_isNotAPass_thoughEachIsUnderItsCaps`,
  `aBundledEntryWithATailInflatingPast10MiB_isNotAPass`, `aBundleWhoseLastEntryEndsJustPastTheInflateCap_isNotAPass`, `aBundleCutOffInsideAPass_isNotAPass`,
  `aBundleOver10MiB_isNotAPass_evenWhenItsLastPassCrossesTheCap`, …); `data/pass/ContentPassReaderTest`
  (`eachOfABundlesPasses_getsItsOwnLogo`, `aBundleWhosePassesTakeOver30SecondsTogether_isTimedOut`);
  `SharedPassViewModelTest` (`afterProcessDeath_aBundlesPassesAreKept_andTheBundleIsNotReadAgain`,
  `aBundleOf20PassesAtTheirCaps_savesUnder256KiB`); `SharedPassScreenTest`
  (`aBundle_listsItsPasses_nameOverDescription_oneAlone_orPassN`, `tappingABundledPass_handsItOn_withABarcodeOrWithout`,
  `inHungarian_aBundlesList_isTranslated`, `atFontScale2_onANarrowScreen_theLongestBundledPassesFit`);
  `AddCardDirectionsTest.aBundledPass_opensThePickerAboveTheBundlesList_withItsScanOrByHand_andBackReturnsToTheList`;
  `ShareIntentTest` (`openingOrSharingAPassBundle_resolvesToTheShareActivity_only`,
  `anOpenedOrSharedBundle_isItsUri_butNotAtAFileUri_norFromRecents`,
  `aSharedBundleForwardedToALoyScanOfItsOwn_isTheSameBundle_withTheReadGrantPassedOn`); `ShareToLoyScanTest`
  (`aBundle_listsItsPasses_theTappedOneOpensThePicker_andBackReturnsToTheList_thenTheCards`,
  `aBundle_afterTheActivityIsRecreated_onItsListOrItsPicker_keepsBoth_andIsNotReadAgain`,
  `aBundleOfOnePass_opensStraightOnThePicker_andBackReturnsToTheCards`).
- **Language.** Every text is in English and Hungarian ("Wallet-kártya" for a pass): `SharedPassScreenTest.inHungarian_…`.
- **Privacy.** The pass is read once from the URI granted with it, held in memory while it is read, and not copied or
  sent; only its barcode, its issuer's name, its colour, its description (with their translations) and its logo are
  used, and only on the forms the user saves. The logo is the one part kept: stored as a temporary logo file in the
  app's own storage when the pass is read, it becomes a store's logo only through "Other card" and Create;
  one no store names is deleted by the sweep a day later (`CardPhotoSweepCallback`).

## Not implemented

- Whether real mail, browser and file apps hand passes and bundles over with the `application/vnd.apple.pkpass` and
  `application/vnd.apple.pkpasses` types hasn't been checked on a phone.
