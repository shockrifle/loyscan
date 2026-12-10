# Card photos

A card can carry photos of the physical card, front and back (#10). They are copied into app-private storage and
deleted with the card. Storage and deletion: [[2026-11-03-card-photos-as-private-files]].

**Entry points** (under `app/src/main/java/com/bdaniel/loyscan/`):
- `data/photos/CardPhotos.kt`: `CardPhotos` (`stage(uri)`, `stageLogo(uri)` for a store's logo, which takes an SVG too
  ([[androidsvg]], #211), `stagePhoto(name)`, `crop(name, crop)`, `delete(names)`, `newCapture()`),
  implemented by `FileCardPhotos` over `files/card_photos/` (`di/CardPhotosModule.kt`, which hands a capture to the
  camera app through the app's `FileProvider`).
- `data/photos/CardPhotoEncoding.kt`: `encodeCardPhoto` and `PhotoCrop`, how an imported picture is stored, framed to
  the card's ratio (#88, #10).
- `ui/PhotoCropScreen.kt`: `PhotoCropScreen`, the crop screen; `photoCrop`, `clampCropOffset`, `cropTransform`, `cropTransformFor`, its
  pure maths ([[2026-11-04-card-photos-interactive-crop]]).
- `DetailScreen.kt`: the photos under the note, `PhotoViewer`.
- `ui/PhotoCamera.kt`: `PhotoCamera`, `rememberPhotoCamera`, the system camera app and the camera permission it needs.
- `CardFormScreen.kt` (`PhotoSlot`, its Take photo / Choose from gallery menu, the crop overlay), `CardFormViewModel.kt`
  (`onPhotoPicked`, `startCapture`, `onPhotoTaken`, `confirmCrop`, `cancelCrop`, `removePhoto`, `onCleared`): adding,
  framing, replacing and removing photos while adding or editing a card.
- `ui/CardPhoto.kt`: `CardPhoto(name)`, the image model; `CardPhotoMapper` on the app's Coil loader
  (`di/ImageLoaderModule.kt`) maps it to its file; `CARD_ASPECT_RATIO`.
- `data/repository/RoomLoyaltyCardRepository.kt` (`update`, `delete`, `deleteAll`) and
  `data/repository/RoomStoreRepository.kt` (`delete`): delete the files whose names the row write dropped.

## Behaviour

- **In the card form** ([[add-card]], [[edit-card]]), under the note: a slot for the front and one for the back. An
  empty slot says "Add front photo" / "Add back photo". With a camera app on the phone it opens a menu: "Take photo"
  (the system camera app, below) or "Choose from gallery"; without one it opens the gallery at once. The gallery is the
  system photo picker (images only, no storage permission; the same `PicturePicker` as the scanner's "Scan from
  image", [[barcode-scanner]]). A slot with a photo shows it in the card's proportions (ID-1, cropped to fill) with
  Replace and Remove icons ("Replace front photo", "Remove front photo"); Replace opens the same menu. While a picture
  is copied in or framed, the slot shows a progress indicator, and neither Save nor another photo is possible. A picture that can't be copied (e.g. a cloud photo that won't download) says "The
  photo couldn't be added. Try again."; the next pick clears it. Once saving has started, photos can't be changed.
  These texts and the crop screen's are string resources, in Hungarian on a Hungarian phone ("Előoldali fotó
  hozzáadása", "Kivágás"); each side's label is a whole string, not "Add" + the side's name ([[add-a-string]], #72).
- **Framing a photo** ([[2026-11-04-card-photos-interactive-crop]]): every picked or taken picture opens full screen in
  the crop screen (`PhotoCropScreen`, `PHOTO_CROP_TAG`) behind a fixed card-ratio frame. Since #108 the frame is a card
  cut-out with a white `CardShape` outline (`PHOTO_CROP_FRAME_TAG`, [[design-system]]), as wide as the stage or as tall
  when the stage is short (`cropFrameSize`), and the picture shows dimmed around it: it is laid out at the size that
  covers the frame (`photoCoverSize`, the frame's own size until the picture's is known) and centred on it, so the pan
  and zoom maths keep their frame-relative contract. The stage is clipped, so a zoomed picture stays off the buttons.
  The user pans and pinch-zooms the picture anywhere on the stage (the frame stays covered; up to 8× zoom). **Crop**
  (full width, last) stores the framed part, **Use whole photo** stores all of it, **Cancel** drops it and adds nothing
  (both text buttons above Crop). The overlay's content keeps inside the system bars (`WindowInsets.safeDrawing`): the
  app draws edge to edge, and on a device Crop sat under the navigation bar (`theCropScreen_keepsItsButtonsAboveTheNavigationBar`,
  which sends the screen's view a navigation-bar inset). Tests: `CardFormScreenTest.theCropScreen_showsThePhotoAroundACardRatioFrame`,
  `theCropScreen_atFontScale2_…`, `PhotoCropTest`. The picture is requested at `MAX_PHOTO_SIDE` (not full size,
  which would OOM a camera photo); the crop frame is a normalised rectangle, applied to the stored file. What the user
  has framed survives a rotation and a process death (#100): the framed region is saved, and the zoom and pan are rebuilt
  from it for the frame as laid out again (`cropTransformFor`), for a logo's crop too
  ([[2026-11-04-card-photos-interactive-crop]]). Tests: `PhotoCropScreenTest`.
- **A store logo's crop** (#151) is the same screen with `aspectRatio = 1f` (a square frame, `cropFrameSize`) and
  `zoomOutToFit`: the picture can zoom out below covering the frame, down to `fitCropScale` where it fits whole, and then
  stays inside the frame (`clampCropOffset`); `photoCrop` then reaches past the picture, which the logo leaves
  transparent. `useWholeLabel` renames "Use whole photo". Tests: `PhotoCropTest.cropFrameSize_ofASquare_…`,
  `fitCropScale_…`, `cropTransform_withALowerMinimum_…`, `clampCropOffset_zoomedOut_…`, `photoCrop_zoomedOut_…`.
- **What is stored** (#88, #10): not the picked file itself but a JPEG at most 2048 px on its long side (a smaller
  picture keeps its size), cropped to the frame (or whole), turned the way its EXIF orientation says, a transparent
  picture on white, and with no EXIF (no location). A picked file that isn't a picture can't be added. Why:
  [[2026-11-03-card-photos-as-private-files]], [[2026-11-04-card-photos-interactive-crop]].
  The orientation is read with androidx's `ExifInterface` (`androidx.exifinterface`), not the platform's, which reads
  a PNG's or WebP's EXIF only from API 30: on Android 10 such a picture was stored unrotated (#92). Orientation of a
  HEIF picture is read through it too. Checked on a device (ASUS AI2302, Android 15, 2026-11-05, #93): a HEIC carrying
  an EXIF orientation tag (portrait, tag 6; landscape, tag 8) imports upright — the stored JPEG comes out 900×1200 /
  1600×900 with its EXIF stripped and the rotation baked into the pixels (pulled from `files/card_photos/` and
  inspected), so `ExifInterface` reads the HEIF EXIF and `BitmapFactory` leaves it unapplied, turning it once. Caveat:
  these test files put the rotation in EXIF; a HEIF that signals rotation only through the container `irot` box (as some
  phone cameras emit) was not exercised — confirm once with a phone-camera HEIC if that path matters.
- **What the form keeps.** A pick is copied in at once (the picker's read grant ends with the process) and staged for
  the crop screen; the staged name and its side go into the `SavedStateHandle` (keys `cropPhoto` / `cropSide`), so the
  crop screen survives process death as a capture does. Once framed, the stored photo's name goes into the
  `SavedStateHandle` (keys `frontPhoto` / `backPhoto`; `""` means removed). A photo staged for the crop screen but never
  framed is left to the sweep, like an abandoned pick (#95). Replacing or removing a photo picked in this form deletes that copy at once,
  unless a save was handed it: `save()` lists the picks it hands over in the saved state (key `savedPhotos`) before
  it starts, and a pick on that list may be named by a stored card, e.g. in a form restored after its save stored the
  card, so it stays until the form's own save drops it from the card (the repository deletes it then) or the sweep
  finds no card naming it (#141). A failed save takes back the names it added. The edited card's own photo stays
  until the edit is saved, then the repository deletes it. A form left with **Discard** (Back with changes asks first,
  #209) deletes the copies picked in it that no save was handed (`CardFormViewModel.discard`,
  [[2026-11-26-unsaved-changes-on-back]]). A form closed any other way without saving leaves the copies picked in
  it to the orphan sweep (Orphans): `onCleared` deletes nothing, because it also runs when the activity is destroyed
  with the form still on the back stack and its process alive ("Don't keep activities", a background kill), and the
  form restored from the same saved state still names those copies, so their files must survive (#95; the unanswered
  capture, below, has the same reason). Such a restored form saves the same card again, not a second one
  ([[2026-11-11-restored-form-saved-a-duplicate]], #99). A form closed while its save runs leaves them to the save; if that save then
  fails it keeps the picks too (for the same reason — the clear may be an activity destroy), and they go to the sweep.
  A form still open after its save failed deletes a pick it then replaces or removes at once, as before saving.
- **Taking a photo** opens the system camera app (`ACTION_IMAGE_CAPTURE` through `ActivityResultContracts.TakePicture`,
  `ui/PhotoCamera.kt`, `rememberPhotoCamera`), not a camera screen of LoyScan's own. Because the manifest declares the
  camera permission for the scanner, Android refuses that intent until the permission is granted, so "Take photo" asks
  for it first and opens the camera once it is allowed ([[2026-11-03-card-photos-from-the-system-camera-app]]) (the target waiting on the dialog is saved over a rotation). A
  denial says "LoyScan needs the camera to take a photo of your card."; one for good (told apart as the scanner does,
  `cameraPermissionStatus`) says "Camera access is turned off for LoyScan. You can allow it in the app's settings." with
  "Open settings". The next photo taken or picked clears either, and so does coming back to the form with the camera
  allowed, e.g. from the settings (a resume reads `PhotoCamera.allowed` afresh, #97). Whether there is a camera app is read with
  `resolveActivity`, which on Android 11+ sees it only through the manifest's `<queries>` ([[android-app]]).
- **A photo taken with the camera** goes through a capture file: `startCapture(side)` makes `<uuid>.jpg` in
  `files/card_photos/` (`CardPhotos.newCapture`) and returns its `content://<applicationId>.photos/…` Uri for the camera
  app to write. `onPhotoTaken(taken)` then opens the crop screen on the capture (it is a staged file already, so it is
  not copied again), which frames and stores it like a pick; a camera that took nothing deletes the capture. The
  capture's name, Uri and side are in the `SavedStateHandle` (`capture`, `captureUri`, `captureSide`), since the process
  may die while the camera app is in front. The form's `onCleared` leaves an unanswered capture alone: it also runs when
  the activity is destroyed behind the camera app while the process lives ("Don't keep activities"), and the restored
  form then opens the crop screen on it (`aPhotoTaken_opensTheCropScreen_whenTheFormWasClearedBehindTheCameraApp`). One
  never answered is swept (Orphans). The `.jpg` name gives the camera app an `image/jpeg` target. No capture starts
  while a photo is copied in or framed, or once saving has started (`startCapture` returns `null`).
- **"Show photo on My Cards"** (#184): a switch under the photo slots of the card form, new and edit, shown only while
  the card has a front photo (`CardFormScreen`, `CardFormState.showPhotoOnList`). Off for a new card, and for every card
  stored before schema v3 ([[database-schema-changes]]). The form keeps the choice in the `SavedStateHandle` (key
  `showPhotoOnList`, `null` until changed), so it survives process death. Removing the front photo turns it off, so a
  photo added after that starts off (the user's call); replacing the photo or removing the back one keeps it. The save
  stores it only with a front photo: a pick swept while the form waited is saved without its photo and with the setting
  off, and an edit whose swept pick falls back to the card's own photo keeps that photo's own setting, since the switch
  was set for the pick (review of #184). The whole row toggles, at least 48dp tall
  (`LocalMinimumInteractiveComponentSize`), since the `Switch` has no handler of its own. Tests: `CardFormViewModelTest.turningOnShowPhotoOnMyCards_savesItWithTheNewCard`,
  `aNewCardWithAFrontPhoto_startsNotShowingItOnTheList_andIsSavedSo`,
  `editingACard_startsWithItsShowPhotoSetting_andTurningItOffSavesThat`, `showPhotoOnMyCards_isRestoredAfterProcessDeath`,
  `removingTheFrontPhoto_turnsShowPhotoOnMyCardsOff_soANewPhotoStartsOff`, `aSweptFrontPick_isSavedNotShowingAPhotoOnTheList`,
  `anEditWhoseSweptFrontPickFallsBackToTheCardsPhoto_keepsThatPhotosSetting`;
  `CardFormScreenTest.addingAFrontPhoto_offersShowPhotoOnMyCards_off_andTurningItOnSavesIt`,
  `editingACardShowingItsPhoto_showsTheSwitchOn_andRemovingThePhotoHidesIt`, `aCardWithOnlyABackPhoto_offersNoShowPhotoOnMyCards`,
  `atFontScale2_onANarrowScreen_showPhotoOnMyCards_isNotClippedAndDoesNotOverlap`, `showPhotoOnMyCards_isAtLeastA48dpTouchTarget`.
- **"Show photo on widget"** (#185): a second switch, directly under the My Cards one, for the home-screen widget's tile
  ([[card-widget]]). The two are separate: either can be on alone (`CardFormState.showPhotoOnWidget`, the card's
  `showPhotoOnWidget`, schema v4, off for every card stored before it). It follows the My Cards switch's rules above
  (shown only with a front photo, off for a new card, `SavedStateHandle` key `showPhotoOnWidget`, turned off with the
  front photo, saved only with one, a swept pick's fallback keeps the card's own setting); both rows are one
  `PhotoSwitch` in `CardFormScreen.kt`. Tests: `CardFormViewModelTest.turningOnShowPhotoOnWidget_savesItWithTheNewCard_andLeavesMyCardsOff`,
  `editingACard_startsWithItsWidgetSetting_andTurningItOffKeepsMyCards`, `editingACard_keepsItsWidgetSetting_whenOtherFieldsChange`,
  `showPhotoOnWidget_isRestoredAfterProcessDeath`, `removingTheFrontPhoto_turnsShowPhotoOnWidgetOff_soANewPhotoStartsOff`,
  `aSweptFrontPick_isSavedNotShowingAPhotoOnTheWidget`, `anEditWhoseSweptFrontPickFallsBackToTheCardsPhoto_keepsThatPhotosWidgetSetting`;
  `CardFormScreenTest.addingAFrontPhoto_offersShowPhotoOnWidget_off_andTurningItOnSavesIt`,
  `editingACardShowingItsPhotoOnTheWidget_showsThatSwitchOn_andRemovingThePhotoHidesIt`, `showPhotoOnWidget_isAtLeastA48dpTouchTarget`,
  and the back-photo-only, font-scale and Hungarian tests above, which cover both rows.
- **On the list** ([[card-list]]): with "Show photo on My Cards" on, the front photo is the card's tile, with the label
  on a dark scrim; with it off (the default), the tile shows the store's logo, else the initials; a card with only
  a back photo, or a front photo that can't be loaded, shows its store's logo ([[store-logo]]), else the initials
  (`CardTileFace` in `app/src/main/java/com/bdaniel/loyscan/ui/CardTileFace.kt`).
- **On the widget** ([[card-widget]], #185): with "Show photo on widget" on, the front photo fills the card's widget
  tile, cut to the tile's shape around its middle, with the label on the widget's scrim; with it off, or a photo that
  can't be read, the tile shows the store's logo, else the initials (`WidgetPictures`, `CardWidgetContent`).
- **On the card** ([[card-detail]]): under the note, the photos it has, front first; a tap shows one full screen
  on black (`PhotoViewer`, `PHOTO_VIEWER_TAG`), and a tap or Back closes it.
- **Store logos live here too** (#151, [[2026-11-13-user-supplied-store-logos]]): `cropLogo` stores a staged picture
  as a store's logo, a PNG with transparency at most 512 px, in the same directory, so it is backed up and loaded as a
  photo is. Its crop may reach past the picture (transparent there); a card photo's may not (`crop` throws).
  `stagePhoto` copies a stored photo (a card's front photo) to a new staged file, through the same copy as `stage`, so
  `cropLogo`, which deletes its source, deletes the copy and the card keeps its photo. `logoPixels` reads a stored
  logo's pixels, sampled down to 128–255 px on its long side, for the contrast check when it is saved (#240,
  [[store-logo]]); `null` for a file that can't be read, so the logo is saved As is. For Remove background (#252),
  `readLogo` reads a stored logo whole as a `LogoPicture` (sampled down only above 1023 px, a logo restored from a
  backup as it was; `null` when it can't be read, out of memory too) and `storeLogo` writes a cut as a new logo's PNG,
  leaving nothing on a failure.
- **Orphans:** a process killed with a form open (swiped from Recents) skips `onCleared`. On every database open
  `CardPhotoSweepCallback` (`data/local/db/`, added in `di/DatabaseModule.kt`) deletes photo files that no card (and no
  store, as its logo) names and that are over a day old; newer ones may belong to a form still open or about to be restored.
  That includes a logo held by a new-store form that never came back (#188, [[store-logo]]). A save drops a
  picked photo whose file has gone since, and keeps the card's own photo for that side ([[2026-11-03-card-photos-as-private-files]]).
- **A photo whose file is missing** (its file was deleted or otherwise lost while the row still names it) is
  treated as no photo (#87), and a store logo whose file is missing as no logo (#151). `CardPhotos.withoutMissing(card)` (`data/photos/CardPhotos.kt`) drops such a name from
  the card `DetailViewModel` shows, from the cards `CardListViewModel` lists, and from the card `CardFormViewModel` edits. So
  the card screen shows no thumbnail or viewer for it, the tile shows the store's logo, else the initials (#89), and the form shows that side
  as "Add … photo". Saving the edit writes the side as `null`, which
  clears the name; until then the row keeps it.
- **Backup:** cloud backup carries no app data at all, the photos included, on every supported version; device-to-device
  transfer to a new phone carries them ([[2026-11-05-no-cloud-backup-in-v1]], [[android-app]],
  [[2026-11-03-card-photos-as-private-files]], #71). Opt-in cloud backup is #24.
- Images load through `hiltImageLoader()`, never Coil's default ([[coil-image-loading]]).
- **Files are deleted on every path:**
  - replacing or removing a photo in an edit ([[edit-card]]);
  - deleting a card from its screen ([[card-detail]]);
  - deleting cards by multi-select ([[card-list]]);
  - deleting a custom store with its cards ([[edit-store]]), its logo too;
  - replacing or removing a store's logo (`StoreRepository.setLogo`);
  - an import that refuses the archive, fails or is cancelled, or skips the card or logo a copied file belongs to
    (`RoomBackup.import`, [[2026-12-03-card-backup-archive]]).

  A catalogue store can't be deleted, so its cards' photos stay.

## Tests

- `DetailScreenTest`: `aCardWithPhotos_showsThemUnderTheNumber`, `aCardWithOnlyABackPhoto_showsOnlyThat`,
  `aCardWithoutPhotos_showsNone`, `tappingAPhoto_showsItFullScreen_andATapOrBackClosesIt`,
  `aPhotoWhoseFileIsMissing_showsNoThumbnail` (the thumbnail is the viewer's only way in), `aCardWhosePhotoFilesAreAllMissing_showsNoPhotos` (#87),
  `theOpenPhoto_staysOpenWhenThePhoneTurns`. End to end: `AppNavigationTest.aCardsPhoto_isShownOnTheCard`,
  `deletingACardFromTheList_deletesItsPhotoFiles`.
- `CardFormViewModelTest`: `aPickedFrontPhoto_…` (pick → frame → store), `editingACard_startsWithItsPhotos_…`,
  `removingACardsPhoto_…`, `aPhotoPickedInTheForm_isDeleted_whenAnotherReplacesIt_orItIsRemoved`,
  `aFormClosedWithoutSaving_leavesItsPicksToTheSweep_…`, `aFormClearedWithoutClosing_keepsItsPicks_…` (#95),
  `aPhotoStagedForTheCropScreen_isRestoredAfterProcessDeath`, `cancellingTheCropScreen_dropsTheStagedPhoto_andAddsNone`,
  `aSavedForm_keepsItsPhotos_…`, `aSaveStillRunningWhenTheFormCloses_keepsItsPhoto`,
  `aSaveThatFailsAfterTheFormClosed_leavesItsPickToTheSweep_…` (#95), `aFailedSave_keepsThePhotos_…`, `whileAPhotoIsCopiedIn_…`,
  `aPictureThatCantBeCopiedIn_…`, `aCancelledPick_…`, `noPhotoCanBePickedOrRemoved_onceSavingHasStarted`,
  `aPickedPhoto_isRestoredAfterProcessDeath`. Camera captures: `aPhotoTaken_opensTheCropScreen_andIsStoredFramed_…`,
  `aCameraThatTookNoPhoto_…`, `aPhotoTakenThatCantBeStored_…`, `aPhotoTaken_opensTheCropScreen_afterProcessDeathWhileTheCameraWasOpen`,
  `noCaptureStarts_…`, `aPhotoTaken_opensTheCropScreen_whenTheFormWasClearedBehindTheCameraApp`. `CardFormScreenTest`: `addingAFrontPhoto_…`,
  `theCropScreen_framesAPhoto_toTheCardRatio` (a real staged file, so Crop runs over a loaded picture),
  `theCropScreen_canBeCancelled_withoutAddingAPhoto`, `editingACard_showsItsPhoto_whichCanBeReplacedOrRemoved`,
  `aPictureThatCantBeCopiedIn_saysSo`; the camera:
  `withACameraApp_addingAPhoto_offersTheCameraOrTheGallery`, `withoutACameraApp_addingAPhoto_opensTheGalleryAtOnce`,
  `takingAPhoto_opensTheCameraAppOnACapture_andShowsThePhotoTaken`, `replacingAPhoto_offersTheCameraToo`,
  `aCameraDenied_saysWhyItIsNeeded_untilTheNextPhoto`, `aCameraDeniedForGood_offersTheSettings`,
  `aCameraDeniedForGood_isCleared_onAResumeWithTheCameraAllowed`, `aCameraDenied_isCleared_onAResumeWithTheCameraAllowed`,
  `aCameraDeniedForGood_staysOnAResume_whileTheCameraIsStillNotAllowed` (#97).
- The crop maths: `ui/PhotoCropTest` (`photoCrop`, `clampCropOffset`, `cropTransform`) — the framed rectangle, the pan
  limits and the zoom clamp, pure. The gesture → crop path over a loaded picture:
  `CardFormScreenTest.theCropScreen_zoomAndPan_storeACardRatioPartOfThePicture` (two pointers through `performTouchInput`).
- `ui/PhotoCameraTest` (the real glue, a test `ActivityResultRegistry` answering the dialog and the camera app):
  allowed → the camera app on the target; `allowed` reads a grant made since, on the same object
  (`allowed_readsThePermissionAfresh_soAGrantInTheSettingsIsSeen`, #97); asked first, then opened; a denial, then one for good; a dialog answered
  after a rotation still opens the camera; available only with an `IMAGE_CAPTURE` activity. Checked on a device
  (ASUS AI2302, Android 15, 2026-11-05, #96): the system camera app stores the photo upright in the slot; a capture
  taken with "Don't keep activities" on still lands back in the form; a denial shows the reason and a denial for good
  offers "Open settings", which opens LoyScan's app settings.
- A missing file (#87): `DetailViewModelTest.aPhotoWhoseFileIsMissing_isLeftOffTheCard`,
  `CardFormViewModelTest.editingACardWhosePhotoFileIsMissing_startsWithThatSideEmpty_andSavingClearsItsName`,
  `CardFormScreenTest.editingACardWhosePhotoFileIsMissing_offersToAddThatPhoto`.
- `ui/CardPhotoTest`: the app's loader maps a `CardPhoto` to its file.
- The list tile: `CardListScreenTest.aCardWithAFrontPhoto_showsItOnItsTile_inPlaceOfTheInitials`,
  `aCardWithOnlyABackPhoto_showsTheInitialsOnItsTile`, `aTileWhoseFrontPhotoFileIsMissing_showsTheInitials`,
  `aFrontPhotoThatCantBeLoaded_showsTheInitials`,
  `CardListViewModelTest.aFrontPhotoWhoseFileIsMissing_isLeftOffTheTile` (#89). End to end:
  `AppNavigationTest.aCardsFrontPhoto_isLoadedOntoItsTile_byTheAppsImageLoader`.
- Logos: `FileCardPhotosTest.cropLogo_…` (PNG in the photo directory, the 512 px limit, transparency, the framed part,
  upright, a frame past the picture, no metadata, a failure leaves no file), `crop_ofAFrameReachingPastThePicture_throws_…`;
  `stagePhoto_…` (a copy, the original kept; a missing file, a non-picture or a bad name leaves nothing),
  `cropLogo_ofAStagedPhotoCopy_keepsTheCardsPhoto`; `logoPixels_areAStoredLogosColours_withTheirOpacity`,
  `logoPixels_ofALargeLogo_areSampledDown`, `logoPixels_ofAMissingOrUnreadableFile_areNull` (#240);
  `readLogo_givesAStoredLogosPixels_atItsFullSize`, `readLogo_ofALogoLargerThanALogoIs_isSampledDown`,
  `readLogo_ofAMissingOrUnreadableFile_isNull`, `storeLogo_writesAPng_inThePhotoDirectory_thatReadsBackAsThePicture`,
  `storeLogo_whereItCantBeWritten_throws` (#252);
  `RoomStoreRepositoryTest.setLogo_…`, `delete_deletesTheStoresLogo`, `delete_ofACatalogueStore_keepsItsLogo`;
  `CardPhotoSweepCallbackTest.reopen_keepsAnOldLogoAStoreNames`.
- `CardPhotoSweepCallbackTest` (on-disk database, closed and reopened), `DatabaseModuleTest.opening_sweepsAnOldPhotoNoCardNames`,
  `FileCardPhotosTest.deleteUnnamed_…`, `exists_…` (a name that isn't a photo name is `false`, not a throw, #87), `delete_skipsANameThatIsntAPhotoName_…`; `CardFormViewModelTest.aPickedPhotoWhoseFileIsGone_isNotSaved`.
- A backup archive (#19): `CardPhotos.importFile` copies an archive's file in as it is, under a new name, and
  `exportFile` writes one out (`FileCardPhotosTest.importFile_…`, `exportFile_…`: a failure or cancel leaves no file).
  `RoomBackupTest` checks the files an import leaves: one per added photo and applied logo, none after a refusal.
- `BackupRulesTest`: cloud backup excludes every domain and includes nothing (Android 12+); the 10–11 rules are
  include-only with every include gated to device-to-device transfer, which carries every domain, the photos included.
- `data/photos/FileCardPhotosTest` (native graphics, real pixels, #88). A stored photo goes through `stage` then `crop`
  (`importWhole` helper): `stored_dropsTheLocationAndTheOtherExif` (a fixture JPEG with GPS, make and date tags),
  `stored_scalesALargePictureDown_toItsLongSideLimit`, `stored_keepsTheSizeOfASmallerPicture`,
  `stored_turnsThePictureTheWayItsExifOrientationSays` (all eight orientations),
  `stored_onAndroid10_turnsAPngOrWebpTheWayItsExifOrientationSays` (`@Config(sdk = [29])`, #92),
  `stored_putsATransparentPictureOnWhite`. Cropping (#10): `crop_storesOnlyTheFramedPartOfTheUprightPicture_andDeletesTheStagedSource`,
  `crop_isInTheUprightPicture_evenWhenTheSourceIsRotated`, `crop_ofAStagedCapture_storesIt_andDeletesTheCapture`,
  `crop_ofANonPictureStagedFile_throws_andLeavesNoFile`. Staging: `stage_storesTheRawPickedBytes_…`,
  `stage_ofAFileThatIsntAPicture_…`, `stage_ofAPictureThatCantBeRead_…`, `stage_cancelledWhileCopying_…`,
  `stage_ofAPictureThatFailsPartway_…`. `newCapture_isAFileInThePhotoDirectory_…`, `aCapture_isDeletedByItsName`;
  through the real `FileProvider`: `di/CardPhotosModuleTest` (the write runs on CI only, see [[tdd]]).
  Also: delete skips missing names, discard deletes in the background, a name can't leave the directory.
- `RoomLoyaltyCardRepositoryTest`: `update_deletesAReplacedOrRemovedPhoto_andKeepsTheOthers`,
  `update_keepingThePhotos_deletesNone`, `delete_deletesTheCardsPhotos`, `deleteAll_deletesThoseCardsPhotos_only`.
  `RoomStoreRepositoryTest.delete_deletesThePhotosOfTheStoresCards`, `delete_ofACatalogueStore_keepsItsCardsPhotos`.
  `LoyaltyCardDaoTest.updateReturningDroppedPhotos_…`, `deleteReturningPhotos_…`.

## Not implemented

The photos now stay out of cloud backup and travel on device-to-device transfer on every supported version
([[2026-11-05-no-cloud-backup-in-v1]], #71), which was the last code piece of #10's backup criterion; opt-in cloud
backup of the app's data is #24, after v1. Cropping to the card's ratio is done (interactive crop screen,
[[2026-11-04-card-photos-interactive-crop]]).
