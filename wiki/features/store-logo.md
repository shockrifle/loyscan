# Store logo

The user gives a store a logo of their own, and every card of that store shows it on the brand colour: on its tile
(unless the card shows its front photo there, a per-card choice since #184, [[card-photos]]) and in the card screen's band (#210); the store's row in the store picker and the
card form's "Change store" dialog shows it too, in a round badge ([[add-card]], #186). A home-screen widget tile of the store shows it as well
([[card-widget]], #181). The app ships no logos and holds no links to
logo files ([[2026-11-12-no-bundled-store-logos]]); why it is stored the way it is:
[[2026-11-13-user-supplied-store-logos]]. Issue [#151](https://github.com/shockrifle/loyscan/issues/151).

A store's logo screen is reached from the store picker for a catalogue store and from the edit form's logo slot for a
custom store ([[edit-store]]). The new-store form has a slot of its own (#188, below): the logo screen needs a saved store. The logo comes from an image on the
device, a crop of the front photo of one of the store's cards, or a picture shared to LoyScan through "Set as store
logo". Done in four slices, 2026-11-13 to 2026-11-16.

**Entry points** (under `app/src/main/java/app/bdaniel/loyscan/`):
- `StorePickerScreen.kt`: a catalogue store's row has a trailing image icon, "Logo of <name>", in every section
  (Suggested, Frequently added, All stores) → `StorePickerDirections.toStoreLogo(storeId)` → `StoreLogo(storeId)`
  (`Navigation.kt`). A custom store's row keeps its Edit button ([[edit-store]]) and has no logo button: its edit
  form's **Change logo** → `CustomStoreDirections.toStoreLogo(storeId)` → the same `StoreLogo(storeId)`, over the form.
- Share → "Set as store logo": the `.ShareAsStoreLogo` activity-alias in `app/src/main/AndroidManifest.xml`,
  `Intent.sharesAsStoreLogo()` and the `sharedLogos` channel in `MainActivity.kt`; `SharedLogoScreen.kt`,
  `SharedLogoViewModel.kt`; `SharedLogo(uri)`, `openSharedLogo`, `sharedLogoDirections` in `Navigation.kt`; then the
  store picker's logo mode ([[add-card]]) and `StoreLogo(storeId, picture)`.
- `StoreLogoScreen.kt`, `StoreLogoViewModel.kt`: the screen and its state. Its preview, `LogoPreview`, is in
  `ui/LogoPreview.kt` and draws the list tile's face, `ui/CardTileFace.kt` (#192, #162), shared with the custom store form's logo slot.
- `ui/LogoSearch.kt`: "Find a logo online".
- How the logo is drawn (#240, [[2026-11-26-logo-treatments]]): `LogoStyleControls` and `LOGO_COLOURS` in
  `StoreLogoScreen.kt`, `StoreLogoViewModel.onLogoStyle` / `onLogoTint` / `onLogoOutline`, `StoreRepository.setLogoTreatment`; drawn by
  `ui/StoreLogoImage.kt` and `ui/LogoTreatments.kt` (`inSingleColour`, `recoloured`, `outlined`), and on the widget by `WidgetPictures`.
- `data/repository/StoreRepository.kt` (`setLogo`), `data/photos/CardPhotos.kt` (`cropLogo`, `logoPixels`): storage, see the decision.
- The contrast check on a new logo (#240): `StoreLogoViewModel.confirmCrop`, `preselectedTreatment` in `ui/LogoTreatments.kt`.
- Remove background (#252, [[2026-12-07-remove-logo-background]]): the panel `ui/BackgroundRemovalScreen.kt`; the cut
  `backgroundCut` in `ui/LogoBackground.kt`; `StoreLogoViewModel.openRemoveBackground` / `onCutTolerance` /
  `cancelRemoveBackground` / `applyRemoveBackground` / `undoRemoveBackground` / `leave`; `CardPhotos.readLogo` /
  `storeLogo` ([[card-photos]]); the cut runs on the `@ComputationDispatcher` (`di/DispatchersModule.kt`).

## Behaviour

- **The screen** ("Store logo"): a preview of the store's unlabelled tile, drawn by the My cards tile's own code
  (`CardTileFace`, #192), so the two can't drift apart: the logo at 60% of its height, centred, on the brand colour, or
  the store's initials when it has none or the logo can't load; never the store name, which a tile doesn't draw since
  #183 ([[card-list]]). It is full width, so the initials, which stop growing at a tile's size, look smaller on it than
  on a tile. TalkBack reads it as the store's name, as it reads a tile; "Every card of this store shows this logo."; **Choose image**,
  **Use a card's photo** while a card of the store has a front photo, **Find a logo online**, and while it has a logo
  **Remove background** (#252, below), **Undo remove background** after it, and **Remove logo**.
- **Choose image** opens the system photo picker (images only, no permission; the same `PicturePicker` as the card
  photos, [[card-photos]]). The pick is copied in at once (staged) and the crop screen opens on it with a square frame
  (`PhotoCropScreen(aspectRatio = 1f, zoomOutToFit = true)`). The picture can be zoomed out until it fits the square
  whole, so a wide wordmark is kept whole and the rest of the square is transparent; **Use whole image** keeps it
  uncropped; **Cancel** drops it. **Crop** stores the logo (`cropLogo`, a PNG) and sets it in one non-cancellable step,
  so leaving the screen meanwhile still sets it; the logo it replaces is deleted.
- **An SVG** (#211), where the picker offers one or shared through "Set as store logo", is drawn once as it is copied
  in (`CardPhotos.stageLogo`): a transparent PNG, 512 px on its long side, which the crop then frames like any picture.
  One that can't be drawn, or one over 5 MiB, says the picture couldn't be used. Nothing outside the file is read.
  How: [[androidsvg]]. No picker is pushed to list SVGs (the photo picker usually doesn't), and a card photo still
  can't be one.
- While a picture is copied in or stored, or the logo saved or removed, a progress bar shows and the buttons wait. A
  picture that can't be copied in or stored, or a logo that can't be saved or removed, says "The picture couldn't be
  used. Try again."; a logo stored but not saved is deleted. The staged picture's name is in the `SavedStateHandle`
  (`cropLogo`), so the crop screen survives process death; one never framed is swept with the photo orphans.
- **Use a card's photo** lists the front photos of the store's cards whose files are there (`StoreLogoState.cardPhotos`,
  each titled with the card's label, or its number). With one, the button opens the crop on it at once; with several,
  "Which card's photo?" lists them with a thumbnail, and the one tapped opens the crop; **Cancel** closes it. The photo
  is copied in (`CardPhotos.stagePhoto`), so the crop works on the copy and the card keeps its own photo. The dialog
  closes when its list empties meanwhile; a photo no longer on the list, or one that can't be copied, says "The
  picture couldn't be used. Try again.". Its open state is `rememberSaveable`, and it closes for an empty list only once
  the list has loaded (`cardPhotosLoaded`), so after process death it doesn't close before the cards come.
- **Find a logo online** opens a Google Images search for "<store name> logo" in the browser (`logoSearchUri`), the
  user's choice on 2026-11-13; a setting for the search engine is not implemented. With no app to open it, a toast
  says "No app can open the web search.". The user saves an image there and picks it with Choose image.
- **A picture in the route** (`StoreLogo.picture`, a staged name; for a picture shared to LoyScan, chosen for a store in
  the store picker's logo mode, [[add-card]]): the screen opens
  the square crop on it once (`routePictureTaken` in the `SavedStateHandle`), so Cancel, Crop or process death
  doesn't bring it back. For a store that is gone it is discarded; one whose file is no longer there opens nothing; a
  picture the user picks while its file is checked keeps the crop, and the route's is discarded (PR #165 review).
- **A picture shared to LoyScan** (#151): the share sheet lists two LoyScan targets for one image, LoyScan itself
  (adds a card, [[add-card]], unchanged) and **Set as store logo**, an `activity-alias` of `ShareActivity` (#189) with the
  same `SEND image/*` filter, the owner's choice on 2026-11-16. The alias is the intent's component
  (`sharesAsStoreLogo`); a share forwarded to a LoyScan of its own (#83) keeps it. `SharedLogo(uri)` opens over the
  list ("Copying the picture…") and copies the picture in at once (`CardPhotos.stage`), while the share's read grant
  is surely held; the copy's name is in the `SavedStateHandle`, so it isn't made again after process death. A picture
  that can't be copied says "The picture couldn't be used.". The copy then goes to the store picker in logo mode,
  "Logo for which store?", any store, in place of `SharedLogo`; the store tapped opens its logo screen with the crop on
  the copy, in place of the picker, so Back returns to the list. A copy abandoned on the way (Back from the picker or
  the crop) stays in the photos' directory, which backup carries, until the photo orphan sweep deletes it, more than a
  day later ([[card-photos]]). Checked on an Android 14 device (2026-11-25, #189): the share sheet groups both targets
  under one "LoyScan" tile, which offers "LoyScan" and "Set as store logo" (a target used before also shows on its own
  in the direct row); the alias starts in a task of its own, and Back after the crop returns to the list, then to the
  sender. Its task is in Recents until the crop is saved or cancelled, and while anything started there since is
  unfinished ([[2026-12-28-share-task-listed-while-unfinished]], #85).
- **How the logo is drawn** (#240): under the preview while the store has a logo, "How the logo is drawn"
  offers **As is** / **Single colour** / **Recolour** (segmented buttons), and unless As is, "Logo colour": a row of swatches, white,
  black, then the rest of the custom store palette, each colour once (`LOGO_COLOURS`; white and black are store colours since #340), each read out by its colour's name as a choice, outlined, in a 48dp touch target
  (`ColourSwatch`, as the custom store form's, [[edit-store]]; `StoreLogoScreenTest.everyLogoColourSwatch_isAtLeast48dpSquare`, #246); then an **Outline** switch
  ("Körvonal"), with any style, the whole row read out as a switch, on or off. Every tap is saved at once
  (`StoreRepository.setLogoTreatment`) and shows in the preview, the tiles, the card screen's band, the picker's badge,
  the custom store form's logo slot and the widget. Single colour and Recolour start in white or black, whichever contrasts more
  with the brand colour; As is keeps the Outline. Single colour draws every pixel in the colour,
  its opacity from its brightness, the solid end following the logo (dark parts of a mostly dark logo, light parts of a
  mostly light one), so the detail inside it stays visible ([[2026-11-26-logo-treatments]]). Recolour draws the pixels
  near the brand colour (CIE76 ΔE ≤ 25 in CIELAB: its shades, not another hue) in the colour, at their own opacity, and
  leaves the other colours alone; it compares with the colour the logo is drawn on, so a new brand colour redraws it. A change that can't be
  saved says "Couldn't save how the logo is drawn. Try again.". Removing the logo draws it As is again; editing a
  custom store's colour keeps the choice, and the colour chosen with it. The Outline is a ring around the logo's shape,
  4% of its longer side wide, in white or black, whichever contrasts more with the brand colour, so it follows a new
  one; an outlined logo draws about 8% smaller in its box, to fit its ring. A new logo has none.
- **A new logo is checked** (#240) as Crop saves it, in the same non-cancellable step: when more than half of it,
  each pixel weighed by its opacity and judged as it shows on the brand colour, has less than 3:1 contrast with the
  brand colour, it is saved Recoloured in white or black (whichever contrasts more), or in Single colour in that colour
  when the recoloured logo still blends in; As is otherwise. The screen then shows the saved choice. A logo whose
  pixels can't be read, or a brand colour that isn't one, is saved As is. Logos saved before are not checked again.
- **Remove logo** clears it; the initials on colour come back and its file is deleted.
- **Remove background** (#252, [[2026-12-07-remove-logo-background]]) cuts a plain background (a white box) away from
  the logo. It is enabled whenever the store has a logo (slice 2 dropped slice 1's "already transparent" rule, the
  owner's choice): a logo already on transparency is cut from its own edge colour, so a single-colour one is cut to
  nothing, and that can be applied (Undo brings it back); a logo that can't be read, or is all clear, opens the panel
  with no preview and Apply disabled. It opens a full-screen panel over the screen, like the crop: "Remove
  background", a square preview of the cut on the brand colour (drawn As is, each pixel sharp), "Move the slider until
  only the logo is left.", a **Tolerance** slider (CIE76 ΔE 0–40, starting at 10; TalkBack reads "Tolerance" and the
  value as a number) that re-cuts the preview as it moves, **Cancel** (or Back), which writes nothing, and **Apply**.
  The preview takes the room the controls leave, so Apply is always on screen. The panel and its tolerance are in the
  `SavedStateHandle` (`cutTolerance`), so they survive process death. The cut: the background colour is the most common
  one among the opaque pixels along that box's edge (even without a majority); the pixels within the tolerance of it,
  connected to the edge through such pixels or clear ones, turn clear, so a white letter inside the logo stays and the
  clear bars of a logo framed zoomed out are passed through; the ring of pixels next to that region, within
  tolerance + 10, keep part of their opacity, rising linearly, their colour un-mixed from the background's, so no pale
  fringe shows on a dark tile. **Apply** (a progress bar in the panel, its controls waiting; one step that isn't
  cancelled) keeps a copy of the logo (`CardPhotos.stagePhoto`), stores the cut as a new logo file (`storeLogo`) and
  sets it, drawn as the contrast check (#240) chooses for it, without an Outline, as a new logo; the repository deletes
  the original. A failure closes the panel, says "The picture couldn't be used. Try again." on the screen, leaves the
  logo as it was and deletes what it wrote; a new try reopens the panel at 10. **Undo remove background** then sets the copy back, drawn as the logo was (the keys `undoLogo`, `undoCut`,
  `undoStyle`, `undoTint`, `undoOutline`, so it survives process death), while the store's logo is still that cut and the
  copy is there; style, colour and Outline taps don't end it. A new crop, Remove logo, or leaving the screen (its Back
  arrow, or system Back while a copy is kept, `keepsUndoCopy`, also once Undo isn't offered, the store gone; review of
  PR #301) ends it and deletes the copy; a second Apply keeps only the latest step.
  `onCleared` deletes nothing (#95): an Apply finishing after the screen is gone deletes its copy, and a process killed
  with one kept leaves it to the photo orphan sweep ([[card-photos]]). The new-store form's slot offers it too (below).
- **The new-store form's slot** (#188, [[2026-11-20-other-card-scan-first]]; `CustomStoreScreen`'s `NewStoreLogoSlot`,
  `CustomStoreViewModel.onLogoPicked` / `confirmLogoCrop` / `cancelLogoCrop` / `removeLogo` / `discard`): the tile
  as typed (name, colour, logo), **Choose image** (the same picker, SVG too, and the same square crop, over the form),
  **Find a logo online** (a search for "<name> logo", so it waits for a name to be typed), and while one is held
  **Remove background** (below), **Undo remove background** after it, and **Remove logo**; no "Use a card's photo", as there are no cards yet. The cropped logo is a temporary file in the photos'
  directory, named in the form's `SavedStateHandle` (`newLogo`, and the picture under the crop as `cropLogo`), so it
  survives process death; one whose file is gone by then (swept) is no logo. Create saves it with the store
  (`StoreRepository.add`), drawn as the contrast check (#240, below) chooses for the colour the store is saved with;
  the preview shows that choice as the colour changes. Create waits while a picture is copied in or the crop is open.
  The logo is deleted at once when a new crop replaces it (once the new one is held: a failed crop keeps it), on
  Remove, on Use <store> (the store used keeps its own logo), and on Back: a held logo is a change, so Back asks
  "Discard this store?" first ([[2026-11-26-unsaved-changes-on-back]]) and **Discard** deletes it. Nothing is deleted
  once Create has been handed it (`handedLogo`, written before the save starts), even on a form restored while that
  Create ran (#99); a crop still being stored when the form is left, by Discard, Use <store> or a Back that has
  nothing to ask about, is deleted when it is done (`onCleared` marks the form gone). `onCleared` deletes
  nothing (#95); a process killed with a logo held leaves it to the photo orphan sweep ([[card-photos]] → Orphans).
  A held logo whose file is gone is no change; a form restored while its Create ran offers no logo change.
  **Remove background** (#252 slice 2; `CustomStoreViewModel.openRemoveBackground` / `onCutTolerance` /
  `cancelRemoveBackground` / `applyRemoveBackground` / `undoRemoveBackground`, the cut read by `logoCuts` /
  `cutPictures` in `BackgroundCuts.kt`, shared with the logo screen) is offered while a logo is held (its file there), whatever the
  logo, and opens the same panel on the form's current colour (`cutTolerance` in the form's saved state). **Apply**
  holds the cut instead (drawn as the contrast check chooses, as any held logo) and keeps the held file itself as the
  original (`undoLogo`; no copy, as the form owns the file); **Undo remove background** holds it again and deletes the
  cut. Undo is offered while that original's file is there and Create neither runs nor has been handed the logo; a
  Create that fails brings it back. The original is deleted when Create saves the store with the cut, on Discard, Use
  <store>, Remove logo (with the cut), a new crop once it is held (a failed crop keeps Undo), and by a second Apply
  (one step back only). With the panel open or an Apply running, Create and the logo buttons wait; Back closes the
  panel and writes nothing. A failed Apply closes the panel, says "The picture couldn't be used. Try again.", keeps the
  held logo and deletes what it wrote; an Apply finishing once the form is gone deletes the cut, which nothing names
  (the original stays named in the saved state for a restored form, else the orphan sweep takes it). A form restored
  while its Create ran offers no Undo and deletes nothing.
  The edit form keeps its own slot and **Change logo** ([[edit-store]]). The strings are the logo screen's.
- **A store that is gone** says "This store is no longer available." and offers nothing.
- **A logo whose file is missing** is no logo, here, on the tiles and in the card screen's band, which show the initials (`CardPhotos.withoutMissing`). The
  store picker's badge isn't checked that way: a missing file fails to load, and the badge shows the initials (#186).
- **Language:** every text is a string resource in English and Hungarian ("Bolt logója", "Kép kiválasztása",
  "Logó keresése az interneten", "Az egész kép"; for #252 "Háttér eltávolítása", "Tűrés", "Alkalmaz", "Háttér
  visszaállítása").

## Tests

- `StoreLogoViewModelTest`: starts as the store with its logo; a missing file is no logo; a store that is gone; pick →
  crop → logo; a cancelled pick; cancelling the crop; working while copying in; a copy, a crop or a save that fails
  (the stored logo deleted); a save still running when the screen closes; the crop restored after process death;
  removing, and a failed remove; another store left alone; the card photos offered (this store's front photos only, a
  missing file left out, a card's number for one without a label); a card's photo → a copy → crop → logo; a photo
  not on the list refused; a copy that fails; working while copying it; a picture in the route → the crop → the logo,
  cancelled and not offered again, still in the crop after process death, not offered again once cropped, discarded
  for a store that is gone, nothing for a missing file, a pick made meanwhile kept; a picked SVG
  (`aPickedSvg_opensTheCrop_andTheCropBecomesTheStoresLogo`, #211).
- The SVG drawing (#211): the `stageLogo_` tests in `FileCardPhotosTest` (the size, a viewBox only, no size at all, a very thin one,
  unreadable files, the size limit, a linked image not drawn beside an embedded one that is, entities drawn, an entity
  from another file, nested entities and the same in UTF-16 refused, a gzipped one drawn and checked unpacked, the IO dispatcher's thread),
  `cropLogo_ofAStagedSvg_storesTheUsualPng`, `stage_ofAnSvg_throws_andLeavesNoFile`;
  `SharedLogoViewModelTest.aSharedSvg_isCopiedIn_asALogo`, `CardFormViewModelTest.aPickedSvg_isNotACardPhoto_andSaysSo`;
  end to end `ShareToLoyScanTest.sharingAnSvgAsAStoreLogo_theCropMakesItItsLogo`.
- `StoreLogoScreenTest`: the preview with and without a logo (initials, not the name; no text with a logo; a logo that
  can't load shows the initials; the logo centred at 3/5 of its height; read out as the store's name; rounded corners,
  pixels, #192); Choose image → a square frame → Crop sets it; a wide
  picture (`writeWidePng`, 2×1) pinched out is cropped whole (`top` −0.5, `bottom` 1.5); Use whole image and Cancel;
  Find a logo online; Remove logo; a failure; the buttons waiting; a store that is gone; Back; Hungarian (the "Which
  card's photo?" dialog open); font scale 2 (the screen with the card photo button; the dialog's own layout isn't
  measured, as `assertTextFitsAndDoesNotOverlap` reads one window). Use a card's photo: no button without one; one card →
  straight to the square crop; several → the dialog, the choice cropped; Cancel; the dialog closing when the list empties;
  the dialog still open after process death when the store loads before the cards (`StateRestorationTester`); a
  picture in the route opens the square crop.
- The shared picture: `ShareIntentTest` (the alias resolves for one image and not for text; its intent shares as a
  store logo, the plain one doesn't; a forwarded one stays one), `SharedLogoViewModelTest` (copied once; nothing
  staged while copying; a failure; kept after process death without a second copy), `SharedLogoScreenTest` (copying,
  handed on once, a failure, Back, Hungarian), `AddCardDirectionsTest.aSharedLogo_…`, `aSharedLogoCopiedAfterBack_…`,
  its time in Recents (`StoreLogoViewModelTest.aPictureInTheRoute_cancelled_isFinished_untilAnotherIsPicked`,
  `ShareToLoyScanTest.aStoreLogoShare_isOutOfRecents_onceItsCropIsCancelled`, #85),
  end to end `ShareToLoyScanTest.sharingAPictureAsAStoreLogo_asksWhichStore_andTheCropMakesItItsLogo` and
  `recreatingTheActivity_keepsTheStoreQuestion_withoutCopyingThePictureAgain` (a real PNG served with
  `ShadowContentResolver.registerInputStream`, `@GraphicsMode(NATIVE)` on those methods only).
- From a custom store's form: `CustomStoreViewModelTest` (`editingAStore_showsItsLogo`, `aLogoWhoseFileIsMissing_…`,
  `aLogoSetWhileTheFormIsOpen_isShown`, `aNewStore_hasNoLogo`, `savingAnEdit_keepsTheStoresLogo`),
  `CustomStoreScreenTest` (the slot with and without a logo, Change logo, none for a store
  that is gone, Hungarian, font scale 2), `AddCardDirectionsTest.aCustomStoresLogoButton_…`,
  `aSecondTapOnTheFormsLogoButton_…`, `AppNavigationTest.aCustomStoresLogoScreen_opensFromItsForm_…`.
- The new-store form's slot (#188): `CustomStoreViewModelTest` (`aPickedPicture_opensTheSquareCrop_andTheCropIsHeldAsTheNewStoresLogo`,
  `aPickedSvg_isStagedAsALogo`, `aCancelledPick_opensNothing`, `aPictureThatCantBeCopiedIn_orCropped_saysSo`,
  `whileAPictureIsCopiedIn_aSecondPickAndCreateWait`, `theHeldLogo_andAnOpenCrop_areBackAfterProcessDeath`,
  `aHeldLogoWhoseFileIsGone_isNoLogo_andIsNotSaved`, `creatingTheStore_savesItWithTheHeldLogo`,
  `theLogo_isCheckedAgainstTheColour_asTheFormShowsIt_andAsCreateSavesIt` (contrast ratios worked out by hand),
  `aFailedCreate_keepsTheLogoHeld_forTheNextTry`, `theEditForm_holdsNoNewLogo`, `aNewCrop_deletesTheLogoItReplaces_onceTheNewOneIsHeld`,
  `aCropThatFails_keepsTheLogoItWouldHaveReplaced`, `cancellingTheCrop_deletesTheStagedPicture_andKeepsTheHeldLogo`,
  `removingTheHeldLogo_deletesIt`, `aHeldLogo_isAChange`, `discard_deletesTheHeldLogo_andAStagedCropPicture`,
  `aCropFinishingAfterADiscard_isDeletedToo`, `aCropFinishingAfterTheFormIsLeft_withoutADiscard_isDeleted`, `aDiscard_whileCreateRuns_orAfterIt_leavesTheStoresLogo`,
  `aFormRestoredWhileItsCreateRan_doesntDeleteTheLogoHandedToIt`), `CustomStoreScreenTest`
  (`theNewStoreForm_hasALogoSlot_withChooseImageAndFindALogoOnline`, `chooseImage_opensASquareCrop_cropHoldsTheLogo_andRemoveDeletesIt`,
  `aPictureThatCantBeUsed_saysSo`, `findALogoOnline_searchesForTheTypedName_andWaitsForAName`,
  `thePreview_drawsTheHeldLogo_asCreateWillSaveIt_forTheColourChosen` (pixels), `backWithALogoHeld_asksFirst_andDiscardDeletesIt`,
  `backWithTheCropOpen_cancelsTheCrop_andDeletesThePicture`, `useStore_withALogoHeld_deletesIt`,
  `inHungarian_theNewStoresLogoSlot_isTranslated`, `atFontScale2_onANarrowScreen_theNewStoresLogoSlot_fits`); end to
  end `AppNavigationTest.aNewStoreWithALogo_isCreatedWithIt_andItsCardsTileShowsIt` and
  `backFromANewStoreWithALogo_andDiscard_deletesTheLogoFile` (the system photo picker answered with Robolectric's
  `ShadowActivity.receiveResult`, the picture served with `ShadowContentResolver.registerInputStream`, real files).
- Remove background on the new-store form (#252 slice 2): `CustomStoreViewModelTest`
  (`aHeldLogo_offersRemoveBackground_andItOpensOnTheCutAtTolerance10`, `aHeldLogoWhoseFileIsGone_offersNoRemoveBackground`,
  `theEditForm_hasNoRemoveBackground`,
  `aHeldLogoThatCantBeRead_opensThePanel_withNothingToApply`, `theSliderRecutsWithin0And40_andCancelClosesThePanel_writingNothing`,
  `theOpenPanel_andItsTolerance_areBackAfterProcessDeath`,
  `applying_holdsTheCut_drawnAsTheContrastCheckChooses_andKeepsTheOriginalForUndo`, `undo_bringsTheHeldLogoBack_andDeletesTheCut`,
  `undo_isBackAfterProcessDeath`, `anOriginalWhoseFileIsGone_offersNoUndo`, `aSecondApply_keepsOnlyTheLatestStep`,
  `aNewCrop_endsUndo_onceItIsHeld_andAFailedOneKeepsIt`, `removingTheLogo_deletesTheCut_andTheOriginal`,
  `discard_deletesTheCut_andTheOriginal`, `anApplyFinishingAfterADiscard_orAfterTheFormIsCleared_deletesTheCut`,
  `create_withACut_savesTheStoreWithIt_andDeletesTheOriginal`, `whileCreateRuns_thereIsNoUndo_andACreateThatFailsKeepsIt`,
  `aFormRestoredWhileItsCreateRan_offersNoUndo_andDeletesNothing`,
  `withThePanelOpen_orAnApplyRunning_createAndTheLogoButtonsWait_butThePanelWorks`,
  `anApplyThatFails_keepsTheHeldLogo_saysSo_andLeavesNoFile`), `CustomStoreScreenTest`
  (`aHeldLogo_offersRemoveBackground_andApplyThenUndoBringsItBack`, `removeBackground_opensThePanel_onTheFormsColour`
  (pixels), `systemBack_inThePanel_closesIt_withoutAskingToDiscard`, `inHungarian_theRemoveBackgroundPanel_andUndo_areTranslated`,
  `atFontScale2_onANarrowScreen_thePanel_andTheSlotWithUndo_fit`).
- `StorePickerScreenTest.aCatalogueStoresLogoButton_…`, `aFrequentlyAddedStore_hasItsLogoButtonInItsSectionToo`;
  `AddCardDirectionsTest.aStoresLogoButton_opensItsLogoScreenOverThePicker_andBackReturnsToIt`;
  end to end `AppNavigationTest.aCatalogueStoresLogoScreen_opensFromThePicker_andBackReturnsToIt`.
- How the logo is drawn (#240): `StoreLogoViewModelTest` (Single colour white on a dark brand colour, black on a light
  one; a colour; As is keeping the outline; the Outline on and off, with a style and As is; a colour while As is, and a
  style or an Outline without a logo, not saved; a save that fails), `StoreLogoScreenTest` (`withoutALogo_offersNoWayToDrawIt`, `withALogo_drawnAsIs_offersTheStyles_butNoColours`,
  `choosingSingleColour_drawsTheLogoWhiteOnADarkColour_andOffersTheColours` (the swatches in order, read out as choices),
  `choosingRecolour_drawsItsBrandColouredPartWhiteOnADarkColour_andOffersTheColours`, `choosingAColour_drawsTheLogoInIt`, `choosingAsIs_hidesTheColours`, `aStyleThatCantBeSaved_saysSo`,
  `thePreview_drawsTheLogoAsChosen` (pixels), `withALogo_offersAnOutlineSwitch_readOutAsASwitch_off`,
  `turningOnTheOutline_savesIt_withAnyStyle`, `thePreview_drawsTheOutline` (its ring's pixel), and the Hungarian test), `ui/LogoTreatmentsTest` (the pixels, worked out by
  hand), `ui/LogoTreatmentBitmapTest`; storage in `RoomStoreRepositoryTest` and `CatalogueDatabaseCallbackTest`.
- The contrast check (#240): `ui/LogoTreatmentsTest` (`aLogoLegibleOnItsBrandColour_isDrawnAsIs`,
  `aLogoMostlyInItsBrandColour_isRecoloured_inTheContrastingColour`, `aLogoMostlyInAnotherColourJustAsDark_isInSingleColour`,
  `aLogoExactlyHalfInItsBrandColour_isDrawnAsIs`, `theCheck_weighsEachPixelByItsOpacity`,
  `aHalfClearWhitePixel_isJudgedAsItShowsOnTheBrandColour`, contrast ratios worked out by hand), `StoreLogoViewModelTest`
  (`aNewLogoInItsBrandColour_isSavedRecoloured`, `aNewLogoThatBlendsIn_evenRecoloured_isSavedInSingleColour`,
  `aNewLogoThatShows_replacingOneDrawnAnotherWay_isSavedAsIs`, `aNewLogoWhosePixelsCantBeRead_orOnABrandColourThatIsNotOne_isSavedAsIs`),
  `StoreLogoScreenTest.aNewLogoInTheBrandColour_isShownRecoloured`, `RoomStoreRepositoryTest.setLogo_aNewLogoWithATreatment_savesBoth`,
  `setLogo_aTreatmentForNoLogo_orForTheSameLogoAgain_isNotSaved`, and the `logoPixels_` tests ([[card-photos]]).
- Remove background (#252): `ui/LogoBackgroundTest` (the cut on literal pictures, ΔE and the ramp worked out by hand);
  `StoreLogoViewModelTest` (`aLogoOnAPlainBackground_canHaveItRemoved`, `anyLogo_canHaveItsBackgroundRemoved_evenOneAlreadyTransparent_orUnreadable`,
  `aLogoThatCantBeRead_orHasNoVisiblePixel_opensThePanel_withNothingToApply`, `aLogoAlreadyOnTransparency_isCutToNothing_andThatCanBeApplied`,
  `openingRemoveBackground_showsTheCutAtTolerance10`, `movingTheTolerance_recutsThePreview`, `theTolerance_staysWithin0And40`,
  `cancellingRemoveBackground_closesThePanel_andChangesNothing`, `theOpenPanel_andItsTolerance_areBackAfterProcessDeath`,
  `applying_savesTheCutAsTheLogo_drawnAsTheContrastCheckChooses_withoutTheOutline`, `applying_replacesTheOriginal_withACopyKeptForUndo`,
  `undo_bringsTheLogoBack_drawnAsItWas`, `undo_isBackAfterProcessDeath`, `aKeptCopyThatIsGone_offersNoUndo`, `aStyleTap_keepsUndo`,
  `aNewLogo_endsUndo_andDeletesTheKeptCopy`, `removingTheLogo_endsUndo_andDeletesTheKeptCopy`, `aLogoChangedElsewhere_endsUndo`,
  `leaving_deletesTheKeptCopy`, `clearingTheViewModel_deletesNothing`, `anApplyFinishingAfterTheScreenIsLeft_deletesTheCopy`,
  `whileApplying_thePanelWorks_andNothingElseStarts`, `anApplyThatFails_keepsTheLogo_andLeavesNoFile`,
  `anApplyThatCantBeSaved_keepsTheLogo_andLeavesNoFile`, `anUndoThatFails_saysSo_andKeepsUndo`), `StoreLogoScreenTest`
  (`aLogoOnAPlainBackground_offersRemoveBackground`, `aLogoAlreadyOnTransparency_offersRemoveBackground_enabled`,
  `aLogoThatCantBeRead_opensThePanel_withApplyDisabled`,
  `withoutALogo_thereIsNoRemoveBackground`, `removeBackground_opensThePanel_showingTheCutLogoOnTheBrandColour` (pixels,
  seen red with the preview uncut), `theTolerance_isASlider_readOutWithItsValue_andMovingItRecuts`,
  `cancel_closesThePanel_andKeepsTheLogo`, `systemBack_inThePanel_cancelsIt`, `apply_savesTheCutAsTheLogo_andUndoBringsTheLogoBack`,
  `whileApplying_thePanelShowsProgress_andItsButtonsWait`, `afterApply_backDeletesTheCopyKeptForUndo`,
  `afterApply_systemBackDeletesTheCopyKeptForUndo`, `afterApply_systemBackOnceTheStoreIsGone_stillDeletesTheCopyKeptForUndo`, `inHungarian_theRemoveBackgroundPanel_andUndo_areTranslated`,
  `atFontScale2_onANarrowScreen_thePanelsTextsFit`); the files in `FileCardPhotosTest` ([[card-photos]]).
- `ui/LogoSearchTest`; the storage, sync, tile and band tests are listed on [[card-photos]], [[store-catalogue]],
  [[card-list]] and [[card-detail]].
