# Edit card

The detail screen's Edit icon, or Edit on the list with one card selected ([[card-list]] → Multi-select), opens the card form ([[add-card]]) for that card: its label and number, checked live
against the store's rule as when adding it, its note (#9), its photos ([[card-photos]], #10), and its store, which "Change store" replaces with any other. Saving writes
the edit and opens the card again. Issue [#8](https://github.com/shockrifle/loyscan/issues/8): editing the label,
number and store of one card. Deleting a card is on [[card-detail]].

**Entry points** (under `app/src/main/java/app/bdaniel/loyscan/`):
- `DetailScreen.kt`: the Edit icon → `DetailDirections.toEdit(cardId, storeId)` → `CardForm(storeId, cardId = cardId)`
  (`Navigation.kt`). The icon is disabled until the card has loaded.
- `CardListScreen.kt`: Edit in the `SelectionBar` → `CardListDirections.toEditCard(id, storeId)` → the same route, over the list.
- `CardFormViewModel.kt`, `CardFormScreen.kt`: the same form as adding, in edit mode (`CardFormState.editing`, title
  "Edit card").
- `LoyaltyCardRepository.update(card)` → `LoyaltyCardDao.updateReturningDroppedPhotos(LoyaltyCardEdit)` (the partial
  `update` plus the photo names it dropped, whose files the repository deletes), mapped with `LoyaltyCard.toEdit()`
  (`data/mapper/LoyaltyCardMapper.kt`).
- `StoreList.kt`: `StoreChooser`, the full-screen dialog "Change store" opens, over `StoreSearchList`, the search field
  and list it shares with the store picker.

## Behaviour

- **The form starts as the card.** The ViewModel loads the card by `CardForm.cardId`. Until the label, the note or the number is
  changed, the form shows the card's own: a typed card's number as typed, a scanned card as its untouched scan
  ("Scanned · <format>", the number the rule recovers, read-only if it is shown as printed, with "Type the number
  instead"). The saved-state keys for the label, note and number stay `null` until the user changes them, so the card's
  values aren't copied into them and a change survives process death. The label and note fields read Compose state in
  the ViewModel, seeded once from the card when it loads, unless text was typed first. The number field's Compose state
  follows the shown number until the user types: it changes with a store switch that reads the scan differently, or
  the card changing elsewhere ([[2026-12-19-text-field-state-in-the-viewmodel]], #60).
- **Editing a scanned card's number by hand** makes it a typed number: `scannedFormat` is cleared, so the barcode is
  built from the typed number, not drawn verbatim ([[2026-10-12-data-model-v2]]). Its type starts at the rule's when the
  store's rule reads the scan, else at the scan's when the store offers it for a typed card, else at the store's
  starting type ([[add-card]] → The card's type, #187).
- **The card keeps its type** (#187, [[2026-11-20-barcode-type-per-card]]): a typed card opens and is saved in the type
  it was saved in, even when its store now starts new cards at another, and also when it is moved to another store (the
  owner's choice, 2026-11-27); in a type other than the store rule's, the rule doesn't apply. Tests:
  `CardFormViewModelTest.editingATypedCard_keepsTheTypeItWasSavedWith_notItsStoresDefault`,
  `aTypedCardInAnotherTypeThanItsStoresRule_isCheckedAsTyped_notByTheRule`, `movingATypedCardToAnotherStore_keepsItsType`,
  `editingAScansNumber_startsAtTheScansType_whenTheSelectorOffersIt`, `editingAGs1ScansNumber_startsAtTheStoresStartingType`. Changing only the
  label keeps the scan as it is. A typed card's type can be changed in the collapsed selector ([[add-card]] → The type
  selector); a card in a type its store doesn't offer has that type among the choices too
  (`CardFormViewModelTest.editingACardInATypeItsStoreDoesntOffer_listsThatTypeAmongTheChoices`).
- The live check, "Save anyway", "Shown as …" and the "It looks like a card from:" hints work as when adding
  ([[add-card]]). Switching to a suggested store moves the card to that store.
- **Change store** (next to the store's name, only while editing): a full-screen dialog, "Choose store", lists every
  other store (`CardFormState.otherStores`, by name) with the picker's search over names and aliases. Tapping one
  makes the form that store's through `CardFormViewModel.switchStore`, as a suggested store does: the label and the
  number, typed or an untouched scan, stay and are checked against the new store's rule, so a number it rejects needs
  "Save anyway". Close (or system Back) keeps the store. The chosen store is kept in the `SavedStateHandle`, so it
  survives process death. Once saving has started the store can't be switched (`switchStore` refuses, and "Change store" and the suggested
  stores are disabled, #70), so the card
  opens in the colour of the store it was saved in (found in review). Adding a card doesn't offer it: Back returns to
  the picker there. Catalogue and custom stores are both listed; "Other card" isn't, so a card can't be moved to a
  store that doesn't exist yet. Its texts are translated with the store picker's, and the form's own with the card
  form's ([[add-card]] → Language, #72; `CardFormScreenTest.inHungarian_editingACard_isTranslated`).
- **Saving writes only what the form edits:** the store, label, number, scanned format, barcode format (#187), note (#9), photos (#10),
  whether the front photo shows on My Cards (`showPhotoOnList`, #184) and on the widget (`showPhotoOnWidget`, #185, [[card-photos]]) and `updatedAt` (now). Room's partial `@Update(entity = LoyaltyCardEntity::class)` with `LoyaltyCardEdit` writes those
  columns and no others, so `createdAt`, the use count and `lastUsedAt` stay as stored even if they changed after the
  form loaded the card. A photo the edit replaces or removes is deleted, and one whose file is missing starts as no photo, so the save clears its name ([[card-photos]], #87). A blank label or note is saved as `null`; the note is trimmed.
- **After saving**, `CardFormDirections.toCard` opens the card in place of the card and its form
  (`popUpTo<CardList>()`, `Detail.countUse = false`), the same direction as after adding. The new `Detail` route carries
  the store's current colour, which matters when the store was switched. Back returns to the list.
- A failed save keeps the form open with "The card couldn't be saved. Try again.", as when adding (#49).
- Back during the save leaves the user on the card, and the edit is still saved, as when adding ([[add-card]], #64).
- Back with changes asks "Save changes?" (#209), as when adding ([[add-card]]): a change is a value that differs from
  the card as stored (label and note trimmed; the "Show photo on …" switches count), so an edit typed and undone isn't
  one. Its Save is the form's Save. Tests: `CardFormViewModelTest.everyValueTheFormSaves_isAChange_whenItDiffersFromTheEditedCard`,
  `aValueChangedAndChangedBack_orOnlyPaddedWithSpaces_isNoChange`, `onceSavingHasStarted_theFormHasNoChangesToAskAbout`,
  `discarding_deletesThePhotosPickedInTheForm_butNotTheCardsOwn`;
  `CardFormScreenTest.editingACard_systemBackWithAChange_asksToSaveChanges_andBackInTheDialogKeepsEditing`,
  `theDialogsSave_savesTheEdit_andOpensTheCard_asTheFormsSaveDoes`, `inHungarian_theDialogOnAnEditedCard_isTranslated`,
  `atFontScale2_onANarrowScreen_theDialogsTextsFit`;
  `AppNavigationTest.backFromAnEditedCardForm_asksToSaveChanges_andDiscardReturnsToTheCardAsItWas`.
- A card that no longer exists (deleted, or a stale route) leaves the form empty and it can't be saved.

## Tests

- Note (#9): `CardFormViewModelTest.editingATypedCard_startsWithItsStoreLabelNumberAndNote`, `editingTheNote_savesIt`,
  `aBlankNote_isSavedAsNull`, `anEdit_isRestoredAfterProcessDeath`; `CardFormScreenTest.editingACard_showsItsNote_andSavesTheChangedNote`;
  `LoyaltyCardDaoTest.updateEdit_…`, `RoomLoyaltyCardRepositoryTest.update_…`, `LoyaltyCardMapperTest.toEdit_…`.
- `CardFormViewModelTest`: `editingATypedCard_…`, `editingAScannedCard_…`, `savingAnEdit_…`,
  `editingAScannedCardsNumberByHand_…`, `savingAScannedCardWithOnlyItsLabelEdited_…`, `anEdit_isRestoredAfterProcessDeath`,
  `editingACardThatIsGone_cantBeSaved`, `aFailedEdit_…`. `CardFormScreenTest.editingACard_saysSo_andSavingOpensTheCard`.
- `LoyaltyCardDaoTest.updateEdit_writesTheEditedColumns_andLeavesTheRestAsStored`,
  `RoomLoyaltyCardRepositoryTest.update_…`, `LoyaltyCardMapperTest.toEdit_…`.
- `DetailScreenTest.editAction_opensTheCardsForm`; `AddCardDirectionsTest.editOnACard_…`, `savingAnEdit_…`,
  `anEditThatEndsAfterBackFromTheForm_…`; `CardFormViewModelTest.anEditStillSavingWhenTheFormCloses_isStillSaved`
  (#64).
- Change store: `CardFormViewModelTest.editingACard_offersEveryOtherStore_byName`, `addingACard_offersNoOtherStore`,
  `movingATypedCardToAnotherStore_checksItsNumberAgainstThatStoresRule_andSavesItThere`,
  `movingAScannedCardToAStoreWhoseRuleRejectsIt_…`, `theStoreCantBeSwitchedWhileTheCardIsSaving`;
  `CardFormScreenTest.editingACard_canMoveItToAnotherStore_foundBySearch`,
  `theStoreChooser_canBeClosedWithoutChangingTheStore`, `addingACard_saysAddCard_andDoesNotOfferToChangeTheStore`,
  `whileAnEditSaves_andOnceItIsSaved_changeStoreIsDisabled`.
- `AppNavigationTest.editingACardsLabel_savesIt_showsTheCard_andBackReturnsToTheList`,
  `movingACardToAnotherStore_savesIt_andTheCardShowsThatStore`.

## Not implemented

Nothing on the form itself. Out of scope here: deleting several cards is the list's multi-select ([[card-list]], #7).
