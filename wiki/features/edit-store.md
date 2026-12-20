# Edit store

A custom store ("Other card", [[add-card]]) has an Edit button in the store picker. It opens the custom-store form
for that store, which saves its new name and colour and returns to the picker. The
form's Delete action deletes the store and its cards after a confirmation that says how many cards go with it.
Catalogue stores have no Edit button and can't be renamed, recoloured or deleted; only their logo can be set
([[store-logo]]). Issue [#53](https://github.com/shockrifle/loyscan/issues/53).

**Entry points** (under `app/src/main/java/app/bdaniel/loyscan/`):
- `StorePickerScreen.kt`: the trailing Edit icon on a custom store's row ("Edit <name>") →
  `StorePickerDirections.toEditStore(storeId)` → `CustomStore(storeId)` (`Navigation.kt`).
- `CustomStoreViewModel.kt`, `CustomStoreScreen.kt`: the same form as creating, in edit mode
  (`CustomStoreState.editing`, title "Edit store", button "Save").
- `StoreRepository.update(store)` → `StoreDao.updateCustom(…)`; `StoreRepository.delete(id)` → `StoreDao.deleteCustomReturningCardPhotos(id)` (runs `deleteCustom` and returns the photo
  and logo names whose files then go)
  (`data/local/db/dao/StoreDao.kt`); the card count from `LoyaltyCardRepository.countForStore(storeId)` →
  `LoyaltyCardDao.countForStore`.

## Behaviour

- **The form starts as the store.** The ViewModel finds the routed id among the custom stores (`StoreRepository.getAll`).
  Until it has loaded, the form shows nothing (`CustomStoreState.ready`). The saved-state keys for the name and colour
  stay `null` until the user changes them, so a change survives process death and the store's own values aren't
  copied into them, as for [[edit-card]]. The name field's text is Compose state (`CustomStoreViewModel.name`, #60),
  seeded once from the store as loaded while its key is still `null`
  ([[2026-12-19-text-field-state-in-the-viewmodel]]; `CustomStoreViewModelTest.anUntouchedEdit_isRestoredAsTheStore`).
- **Saving writes only what the form edits:** the name (trimmed, required), colour and `updatedAt` (now, only when
  the name or colour written differs from the store as stored; an edit that changes nothing keeps it, #57:
  `CustomStoreViewModelTest.savingAnEditThatChangesNothing_keepsTheStoresUpdatedAt_andSaysItIsSaved`,
  `aColourChangedAndChangedBack_keepsTheStoresUpdatedAt`, `aColourOnlyChange_movesUpdatedAt`); the store's
  `defaultBarcodeFormat` is written back as it was (`CustomStoreViewModelTest.savingAnEdit_writesTheNewNameAndColour_keepsTheStoresType_andSaysItIsSaved`,
  `CustomStoreScreenTest.theEditStoreForm_asksForNoBarcodeType`). `StoreDao.updateCustom` is an `UPDATE … WHERE id = :id AND isCustom = 1`, so a catalogue store
  is never changed through it, whatever the caller passes; the catalogue loader owns those rows ([[store-catalogue]]).
  Then the form goes back to the picker (`CustomStoreDirections.toBack`), which lists the store under its new name.
- **No barcode type on the form** (#187, [[2026-11-20-barcode-type-per-card]]): each card's type is chosen on the
  card form ([[add-card]] → The type selector), and the store's `defaultBarcodeFormat` is only where its new typed cards
  start. Before #187 the form offered the 13 types of `BarcodeFormat.forCustomStores` as chips, and a new one redrew
  the store's typed cards. `StoreRepository.update` still writes the column, so a store's own type stays as it was
  (`RoomStoreRepositoryTest.aCustomStoresNewFormat_leavesItsCardsInTheTypesTheyWereSavedIn`).
- A failed save keeps the form open with "The store couldn't be saved. Try again.", as when creating.
- **Deleting.** The top bar's Delete icon (edit mode only, once the store has loaded) asks "Delete <name>?", naming
  the store as saved, not an unsaved rename in the field. The text says what goes with it: "It has no cards.", "Its
  card is deleted with it." or "Its N cards are deleted with it." (`CustomStoreState.cardCount`, live from
  `countForStore`). Delete removes the store with `DELETE … WHERE id = :id AND isCustom = 1`; the cards go through the
  foreign key's `ON DELETE CASCADE` ([[architecture]] → Worked example, step 1), in the same statement. Then the form
  goes back to the picker, which no longer lists the store. A failed delete says "The store couldn't be deleted. Try
  again." in the dialog, and Delete tries again; closing the dialog forgets the failure, and a delete under way or
  done isn't repeated. Room may re-emit the store list without the store before the delete returns, so a store gone
  while its delete is under way isn't reported as gone (found in review; `aStoreGoneBeforeItsDeleteReturns_…`). This
  is the same lifecycle as deleting a card ([[card-detail]]): both use the `Deletion` enum
  (`Deletion.kt`). This also removes a store abandoned before its first card ([[2026-10-22-custom-stores]]).
- The deleted cards' photo files are deleted too ([[card-photos]]), and the store's logo file.
- **Logo** (#151, [[store-logo]]): the edit form, once the store has loaded, has a "Logo" section: the store's tile
  preview (`LogoPreview` in `ui/LogoPreview.kt`, shared with the logo screen, #162) drawn with the form's name and
  colour as typed (the initials of the name, as a tile, `storeInitials`, #192), the store's
  logo on it (`CustomStoreState.logo`; a logo whose file is missing is none, checked once per store-list update) drawn
  as the user chose (`CustomStoreState.logoTreatment`, #240, test
  `CustomStoreViewModelTest.editingAStore_showsHowItsLogoIsDrawn`), and
  **Change logo**, which opens the store's logo screen over the form (`CustomStoreDirections.toStoreLogo`); Back
  returns to the form with its unsaved edits, and a logo set there shows at once. Save leaves the logo as it is
  (`updateCustom` doesn't write it; `RoomStoreRepositoryTest.update_keepsACustomStoresLogo`). The new-store form has a slot of its own, which holds the logo until Create (#188, [[store-logo]]), with Remove background and its Undo (#252).
- **Back with changes asks first** (#209), on the new-store form too: a name (trimmed) or colour that differs
  from the store as stored, or from a new store's opening values (the defaults, or a Wallet pass's name and nearest
  colour, [[wallet-pass-import]]), makes Back (system, gesture or the arrow) ask "Save
  changes?" (editing) or "Discard this store?" (creating), with **Discard** and **Save**, which is the form's Save or
  Create; with no name, **Discard** and **Keep editing**. An edited store's logo isn't part of it: the logo screen
  saves on crop and leaves without asking (`StoreLogoScreenTest.back_goesBack`). A new store's held logo is (#188):
  **Discard** deletes it ([[store-logo]]); a Wallet pass's own logo, untouched, isn't, and Discard keeps its file
  ([[wallet-pass-import]], #22 slice 3). Not once a save or delete has started (below). Why:
  [[2026-11-26-unsaved-changes-on-back]]. Tests: `CustomStoreViewModelTest.anUntouchedForm_hasNoChanges_creatingOrEditing`,
  `theNameOrColour_isAChange_whenItDiffersFromTheStoreOrTheDefaults`, `aValueChangedAndChangedBack_orOnlyPaddedWithSpaces_isNoChange`,
  `aChange_isStillAChange_afterProcessDeath`, `onceSavingHasStarted_orTheStoreIsDeleting_theFormHasNoChangesToAskAbout`;
  `CustomStoreScreenTest.editingAStore_systemBackWithAChange_asksToSaveChanges_andBackInTheDialogKeepsEditing`,
  `creatingAStore_theBackArrowWithAName_asksToDiscardTheStore_andDiscardLeavesWithoutSaving`,
  `theDialogsSave_createsTheStore_andOpensItsCardForm_asCreateDoes`, `theDialogsSave_onAnEdit_savesIt_andGoesBack_asSaveDoes`,
  `aStoreThatCantBeSaved_offersDiscardAndKeepEditing`, `aNameTypedAndDeleted_leavesWithoutAsking`,
  `inHungarian_theDialogOnANewStore_isTranslated`, `atFontScale2_onANarrowScreen_theDialogsTextsFit`.
- **Back during a save or delete** (#65): the user stays where Back took them, and the store is still created,
  saved or deleted. `customStoreDirections(entry)` navigates (to the card form, or back) only while the form's own
  back-stack entry is current, and the writes run in `withContext(NonCancellable)`, as the card form's do
  ([[2026-10-28-save-navigates-after-back]]). Tests: `AddCardDirectionsTest.aNewStoreSavedAfterBackFromItsForm_…`,
  `aStoreSavedOrDeletedAfterBackFromItsForm_…`; `CustomStoreViewModelTest.aNewStoreStillSavingWhenTheFormCloses_…`,
  `anEditStillSavingWhenTheFormCloses_…`, `aDeleteStillRunningWhenTheFormCloses_…`.
- **A store that isn't there** (deleted, or a catalogue store's id in the route): the form says "This store is no
  longer available." and can't be saved. The card form says the same for a deleted store ([[add-card]], #51).
- **The colours** (#340): `CustomStoreViewModel.COLORS`, blue (the default), red, green, orange, purple, teal, brown,
  grey, then white `#FFFFFF` and black `#000000` (`WHITE`, `BLACK`), appended so blue stays first; read out as "White"/"Black",
  "Fehér"/"Fekete" in Hungarian. Text on every colour meets 4.5:1: each surface draws black or white on it, whichever contrasts more
  (`contrastingTextColor`). Tests: `CustomStoreScreenTest.theColours_endWithWhiteAndBlack_andCreatingAStoreInBlackSavesIt`,
  `editingAStoreInWhite_showsWhiteChosen`, `inHungarian_theWhiteAndBlackSwatches_areNamed`;
  `BrandColorTest.textOnEveryStoreColour_meetsFourAndAHalfToOne` (a pin), and on white and black,
  `CardListScreenTest.onAWhiteOrBlackTile_theInitialsMeetFourAndAHalfToOne`, `StorePickerScreenTest.onAWhiteBadge_…`/`onABlackBadge_…`,
  `DetailScreenTest.onAWhiteBand_…`/`onABlackBand_…`, `onWhite_theStatusBarIconsAreDark`, `onBlack_theStatusBarIconsAreLight`
  (pixels through `testing/Contrast.kt`), `CardWidgetTilesTest.textColor_contrastsWithTheBackground`.
- **Colour swatches** (#246): a swatch whose colour blends into the form (white on a light theme, black on a dark one) has a thin outline ([[design-system]], #340); each is a 40dp circle centred in a 48dp touch target (the minimum interactive size),
  read out by its colour's name as a choice; `ColourSwatch` in `app/src/main/java/app/bdaniel/loyscan/ui/ColourSwatch.kt`,
  shared with the logo screen ([[store-logo]]). The targets are 4dp apart, so the circles stay 12dp apart
  (`CustomStoreScreenTest.everyColourSwatch_isAtLeast48dpSquare`). The target isn't clipped to a circle, since a clip
  also cuts its corners out of the hit test; the ripple is round on its own (`CustomStoreScreenTest.aTapInASwatchsCorner_choosesIt`).
- **Language** (#72): every text on the form and its delete dialog is a string resource, in English or Hungarian by
  the phone's language; the store's name is data. The card count is a plural (`one`, `other`), with its own string for
  no cards, since English and Hungarian say 0 with `other`. The colour swatches' names come from the ViewModel as
  resource ids (`CustomStoreViewModel.Swatch.name`). Tests: `CustomStoreScreenTest.inHungarian_…` (the
  new form with a failed create, the edit form with its delete dialog and a failed delete, one card, no cards, a store
  that is gone).

## Tests

- `CustomStoreViewModelTest` (Robolectric, since it reads its route): `editingAStore_startsAsTheStore`,
  `savingAnEdit_…`, `aFailedEdit_…`, `editingAStoreThatIsGone_…`, `aCatalogueStore_cantBeEdited`,
  `anEdit_isRestoredAfterProcessDeath`, `editingAStore_saysHowManyCardsItHas`, `delete_…`,
  `aSecondDeleteWhileTheFirstIsDeleting_deletesOnce`, `aFailedDelete_…`, `aNewStore_orOneThatIsGone_isNotDeleted`;
  the logo tests are listed on [[store-logo]].
  `CustomStoreScreenTest`: `editingAStore_…`, `editingAStoreThatIsGone_…`, `deletingAStore…` (the three card-count
  texts, Cancel), `theDeleteDialog_namesTheStoreAsSaved_…`, `aDeleteThatFails_…`, `aNewStore_hasNoDeleteAction`.
- `RoomStoreRepositoryTest`: `update_savesACustomStoresNameColourAndFormat`, `update_leavesACatalogueStoreAsItIs`,
  `aCustomStoresNewFormat_leavesItsCardsInTheTypesTheyWereSavedIn`, `delete_removesACustomStore_andItsCards`,
  `delete_leavesACatalogueStoreAndItsCards`; `RoomLoyaltyCardRepositoryTest.countForStore_…`.
- `StorePickerScreenTest.aCustomStoresEditButton_…`; `AddCardDirectionsTest.editingACustomStore_opensItsFormOverThePicker`.
- A store's format not reaching its cards (#187): `DetailViewModelTest.aStoreFormatChange_redrawsNeitherATypedCardNorAScannedOne`.
  The end-to-end test that changed it on this form went with the form's chips; the type picked on the card form is
  tested end to end by `AppNavigationTest.aTypePickedOnTheCardForm_ofANewCustomStore_isTheTypeTheCardIsSavedIn`.
- `AppNavigationTest.editingACustomStore_fromThePicker_renamesItForItsCards`,
  `deletingACustomStore_fromThePicker_deletesItsCardsToo`.
