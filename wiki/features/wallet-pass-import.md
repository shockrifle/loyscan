# Wallet pass import

An Apple Wallet pass (`.pkpass`) opened with LoyScan, or shared to it, starts adding a card. LoyScan says "Reading the
pass…", reads the pass's barcode, and opens the store picker holding it as a scan, as a shared picture does
([[add-card]] → Share → LoyScan). The user picks a store, or "Other card", and saves the card on the card form. Issue
[#22](https://github.com/shockrifle/loyscan/issues/22), built in slices; slice 1 (this page) landed 2026-12-19. The
choices and why: [[2026-12-19-wallet-pass-import]].

**Entry points** (under `app/src/main/java/app/bdaniel/loyscan/`):
- `app/src/main/AndroidManifest.xml`: two filters on `ShareActivity` (not on the "Set as store logo" alias), `VIEW`
  and `SEND` of `application/vnd.apple.pkpass`.
- `MainActivity.kt`: `Intent.sharedPass()` and the `sharedPasses` channel (`onCreate`; `onNewIntent` passes a pass on
  to a task of its own with `forwardToATaskOfItsOwn`, as a picture, #83); `AppNavigation` opens it.
- `data/pass/WalletPass.kt`: `readPass`, `PassScan`, the caps. `data/pass/PassReader.kt`: `PassReader`,
  `ContentPassReader` (bound in `di/PassReaderModule.kt`).
- `SharedPassScreen.kt`, `SharedPassViewModel.kt`; route `SharedPass(uri)`, `openSharedPass` and `sharedPassDirections`
  in `Navigation.kt`. The layout is the shared picture's (`SharedFileScreen`); `SharedPassDirections` also hands on the
  pass's `PassDetails`, which the store picker holds as `passName`, `passColor` and `passLabel` (slice 2).

## Behaviour

- **What reaches LoyScan.** Opening a file of type `application/vnd.apple.pkpass` (`VIEW`; its data, with or without
  a type in the intent) or sharing one (`SEND`; its stream). Only a `content://` URI is taken, and an intent reopened
  from recents or a recreated activity doesn't start the flow again. `application/octet-stream` and `.pkpasses`
  bundles don't reach LoyScan. Tests: `ShareIntentTest.openingOrSharingAPass_resolvesToTheShareActivity_only`,
  `anOctetStreamFile_orAPassBundle_doesNotResolveToLoyScan`, `anOpenedPass_isItsData_withOrWithoutAType`,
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
- **Language.** Every text is in English and Hungarian ("Wallet-kártya" for a pass): `SharedPassScreenTest.inHungarian_…`.
- **Privacy.** The pass is read once from the URI granted with it, held in memory while it is read, and not copied,
  stored or sent; nothing but its barcode is used.

## Not implemented

- The issuer's name and colour on "Other card"'s new-store form, the pass's `description` as the card's label, its
  logo, and `.pkpasses` bundles: later slices of #22.
- Whether real mail, browser and file apps hand passes over with the `application/vnd.apple.pkpass` type hasn't been
  checked on a phone.
