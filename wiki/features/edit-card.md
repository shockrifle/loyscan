# Edit card

The detail screen's Edit icon, or Edit on the list with one card selected ([[card-list]] → Multi-select), opens the
[[card-form]] for that card: its label and number, checked live against the store's rule, its barcode type, its note, its
photos ([[card-photos]]), and its store, which "Change store" replaces with any other. Saving writes the edit and opens the
card again. Issue [#8](https://github.com/shockrifle/loyscan/issues/8). Deleting a card is on [[card-detail]]. This page is
what differs from adding a card.

**Entry points** (under `app/src/main/java/app/bdaniel/loyscan/`):
- `DetailScreen.kt`: the Edit icon → `DetailDirections.toEdit(cardId, storeId)` → `CardForm(storeId, cardId = cardId)`
  (`Navigation.kt`). The icon is disabled until the card has loaded.
- `CardListScreen.kt`: Edit in the `SelectionBar` → `CardListDirections.toEditCard(id, storeId)` → the same route, over the
  list.
- `CardFormViewModel.kt`, `CardFormScreen.kt`, in edit mode (`CardFormState.editing`, title "Edit card").
- `LoyaltyCardRepository.update(card)` → `LoyaltyCardDao.updateReturningDroppedPhotos(LoyaltyCardEdit)` (the partial
  `update` plus the photo names it dropped, whose files the repository deletes), mapped with `LoyaltyCard.toEdit()`
  (`data/mapper/LoyaltyCardMapper.kt`).
- `StoreList.kt`: `StoreChooser`, the full-screen dialog "Change store" opens, over `StoreSearchList`, the search field
  and list it shares with the [[store-picker]].

## Behaviour

- **The form starts as the card.** The ViewModel loads the card by `CardForm.cardId`. A typed card shows its number as
  typed, a scanned card its untouched scan, as after scanning it ([[card-form]] → Number). The saved-state keys for the
  label, note and number stay `null` until the user changes them, so the card's values aren't copied into them and a
  change survives process death; how the fields are seeded: [[2026-12-19-text-field-state-in-the-viewmodel]].
- **Editing a scanned card's number by hand** makes it a typed number, so the barcode is built from it, not drawn verbatim;
  its type then starts as for any edited scan ([[card-form]] → The card's type). Changing only the label keeps the scan
  as it is.
- **A typed card keeps its type** (#187, [[2026-11-20-barcode-type-per-card]]): it opens and is saved in the type it was
  saved in, even when its store now starts new cards at another, and also when it is moved to another store (the owner's
  choice, 2026-11-27). In a type other than the store rule's, the rule doesn't apply. The type can be changed in the
  selector.
- **Change store** (next to the store's name, only while editing): a full-screen dialog, "Choose store", lists every
  other store (`CardFormState.otherStores`, by name), catalogue and custom, with the picker's search over names and
  aliases. Tapping one makes the form that store's through `CardFormViewModel.switchStore`, as a suggested store does: the
  label and the number, typed or an untouched scan, stay and are checked against the new store's rule, so a number it
  rejects needs "Save anyway". Close (or system Back) keeps the store. "Other card" isn't listed, so a card can't be moved
  to a store that doesn't exist yet. Adding a card doesn't offer it: Back returns to the picker there. Once saving has
  started the store can't be switched (#70), so the card opens in the colour of the store it was saved in.
- **Saving writes only what the form edits:** the store, label, number, scanned format, barcode type, note, photos,
  whether the front photo shows on My Cards (`showPhotoOnList`, #184) and on the widget (`showPhotoOnWidget`, #185,
  [[card-photos]]) and `updatedAt` (now). Room's partial `@Update(entity = LoyaltyCardEntity::class)` with
  `LoyaltyCardEdit` writes those columns and no others, so `createdAt`, the use count and `lastUsedAt` stay as stored even
  if they changed after the form loaded the card. A photo the edit replaces or removes is deleted, and one whose file is
  missing starts as no photo, so the save clears its name ([[card-photos]], #87).
- **After saving**, `CardFormDirections.toCard` opens the card in place of the card and its form
  (`popUpTo<CardList>()`, `Detail.countUse = false`), the same direction as after adding. The new `Detail` route carries
  the store's current colour, which matters when the store was switched. Back returns to the list.
- **Back with changes** asks "Save changes?" (#209; adding asks "Discard this card?", [[card-form]] → Saving): a change is a
  value that differs from the card as stored (label and note trimmed; the "Show photo on …" switches count), so an edit
  typed and undone isn't one. A failed save and Back during a save work as when adding.
- A card that no longer exists (deleted, or a stale route) leaves the form empty and it can't be saved.

## Tests

The edit cases are in the classes [[card-form]] lists, and: the columns written in
`LoyaltyCardDaoTest.updateEdit_writesTheEditedColumns_andLeavesTheRestAsStored` and `RoomLoyaltyCardRepositoryTest`;
end to end `AppNavigationTest.editingACardsLabel_savesIt_showsTheCard_andBackReturnsToTheList`,
`movingACardToAnotherStore_savesIt_andTheCardShowsThatStore` and
`backFromAnEditedCardForm_asksToSaveChanges_andDiscardReturnsToTheCardAsItWas`.
